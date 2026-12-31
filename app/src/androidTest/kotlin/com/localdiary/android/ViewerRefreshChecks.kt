package com.localdiary.android

import android.app.Instrumentation
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo as Node
import androidx.activity.compose.setContent
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.room.Room
import com.localdiary.android.data.*
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.runBlocking

internal fun Instrumentation.verifyViewerRefresh() = runBlocking {
    val dir=File(targetContext.cacheDir,"viewer-"+UUID.randomUUID()).apply { check(mkdirs()) }
    val context=object:ContextWrapper(targetContext) {
        override fun getFilesDir()=dir
        override fun getCacheDir()=dir
        override fun getSharedPreferences(name:String,mode:Int)=super.getSharedPreferences(dir.name,mode)
    }
    val photos=LocalPhotos(context)
    val db=Room.inMemoryDatabaseBuilder(context,DiaryDatabase::class.java).build()
    val screen=startActivitySync(Intent(targetContext,HealthDataNoticeActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as HealthDataNoticeActivity
    fun find(node:Node?,label:String?):Node? {
        if(node==null)return null
        if(label==null && node.isEditable)return node
        if(label!=null && (node.text?.toString()==label || node.contentDescription?.toString()==label))return node
        for(i in 0 until node.childCount)find(node.getChild(i),label)?.let{return it}
        return null
    }
    fun await(label:String?,click:Boolean=false):Node {
        repeat(200) {
            uiAutomation.clearCache()
            val root=uiAutomation.rootInActiveWindow?.takeIf { it.packageName?.toString()==targetContext.packageName }
            var node=find(root,label)
            if(click)while(node!=null && !node.isClickable)node=node.parent
            if(node!=null && (!click || node.isEnabled))return node
            SystemClock.sleep(75)
        }
        error("Missing album viewer control $label")
    }
    fun tap(label:String) { check(await(label,true).performAction(Node.ACTION_CLICK)) }
    suspend fun image(n:Int):RecordPhoto {
        val bitmap=Bitmap.createBitmap(60,80,Bitmap.Config.ARGB_8888)
        val bytes=ByteArrayOutputStream()
        try {
            bitmap.eraseColor(0xffaabbcc.toInt()-n*0x171717)
            check(bitmap.compress(Bitmap.CompressFormat.PNG,100,bytes))
        } finally { bitmap.recycle() }
        val ref=photos.importOriginal(bytes.toByteArray().inputStream())
        val row=DiaryEntry("image$n",20000L-n,0L,"","",photos=listOf(ref))
        db.diaries().save(row)
        return RecordPhoto(ref,LocalDate.ofEpochDay(row.epochDay),RecordKind.Diary,"diary/"+row.id)
    }
    try {
        val first=image(1)
        val second=image(2)
        val older=image(3)
        val newer=image(0)
        val replacement=second.copy(source="diary/other")
        db.diaries().save(DiaryEntry("other",second.day.toEpochDay(),0L,"","",photos=listOf(second.ref)))
        val batch=mutableStateOf<List<RecordPhoto>?>(listOf(first))
        val loading=mutableStateOf(true)
        val visible=mutableStateOf(true)
        val closed=mutableStateOf(false)
        var latest:ViewerPages?=null
        var source:RecordPhoto?=null
        runOnMainSync {
            screen.setContent { WarmTheme {
                CompositionLocalProvider(LocalAnnualDatabase provides db) {
                    val holder=rememberSaveableStateHolder()
                    if(closed.value) Text("已返回相册")
                    else if(!visible.value) Text("模拟切换")
                    else holder.SaveableStateProvider("album") {
                        val pages=rememberViewerPages(first,batch.value,loading.value)
                        SideEffect { latest=pages }
                        if(pages==null) Text("等待所选照片")
                        else AlbumViewer(photos,first,pages,onSource={source=it}){closed.value=true}
                    }
                }
            } }
        }
        await("翻到背面")
        val initial=checkNotNull(latest).pager
        runOnMainSync { batch.value=listOf(first,second) }
        await("1 / 2")
        runOnMainSync { initial.requestScrollToPage(1) }
        await("2 / 2")
        runOnMainSync { batch.value=listOf(first,second,older) }
        await("2 / 3")
        check(latest?.pager===initial)
        tap("翻到背面")
        val pending="这句只写给第二张"
        check(await(null).performAction(Node.ACTION_SET_TEXT,Bundle().apply {
            putCharSequence(Node.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,pending)
        }))
        await(pending)
        runOnMainSync { visible.value=false }
        await("模拟切换")
        runOnMainSync { batch.value=listOf(first); visible.value=true }
        await("等待所选照片")
        runOnMainSync { batch.value=listOf(newer,first,second,older); loading.value=false }
        await(pending)
        check(latest?.pager?.currentPage==2)

        // A fresh first batch must not replace the held page or lose its voice.
        // No audio is played. These synthetic paths are used only on the back.
        fun replace(rows:List<RecordPhoto>?,partial:Boolean=false) {
            runOnMainSync { batch.value=rows; loading.value=partial }
            SystemClock.sleep(300)
            await(pending)
        }
        val voice=UUID.randomUUID().toString()
        replace(listOf(first,second.copy(voice=voice),older))
        replace(null,true)
        replace(listOf(first),true)
        check(latest?.pager?.currentPage==1 && latest?.voices?.get(second.ref)==voice)
        replace(listOf(first,replacement.copy(voice=UUID.randomUUID().toString())))
        check(latest?.missing==true && latest?.byRef?.get(second.ref)?.source==second.source)
        replace(listOf(older,second,first))
        tap("保存留言")
        await("2 / 3")
        check(db.postcard(photos,second.ref,second.source)?.row?.note==pending)
        check(checkNotNull(db.postcard(photos,second.ref,replacement.source)).row==null)
        tap("查看原记录")
        runOnMainSync { batch.value=listOf(first,replacement) }
        await("已返回相册")
        check(source==second)

        // Search starts on the back. Turning to the front must pick the voice
        // of this diary only, even if another diary uses the same picture.
        val stored = checkNotNull(db.diaries().find("image2"))
        val sound = photos.importOriginal(silentPhotoSample(16000).inputStream())
        val layout = DiaryPhotoLayout.from("",stored.photos,stored.photoOffsets).withVoice(second.ref,sound)
        val voiced = stored.copy(markdown=layout.body,photos=layout.photos,photoOffsets=layout.offsets)
        db.diaries().save(voiced)
        fun showViewer(content:@Composable ()->Unit) = runOnMainSync {
            screen.setContent { WarmTheme { CompositionLocalProvider(LocalAnnualDatabase provides db) { content() } } }
        }
        fun quiet() {
            await("翻到背面")
            repeat(60) {
                uiAutomation.clearCache()
                if (find(uiAutomation.rootInActiveWindow,"播放")==null) return
                SystemClock.sleep(100)
            }
            error("Voice leaked into a silent image")
        }
        showViewer { PhotoViewer(photos,second.ref,startOnBack=true,sourceKey=second.source) {} }
        await(pending)
        tap("回到正面")
        await("播放")
        db.diaries().save(stored)
        quiet()
        db.diaries().save(voiced)
        await("播放")
        val owner = mutableStateOf(second.source)
        showViewer { PhotoViewer(photos,second.ref,ownerOf={owner.value}) {} }
        await("播放")
        runOnMainSync { owner.value=replacement.source }
        quiet()
        // A colour cover is a copy with a different file name.
        val cover=photos.original(second.ref).inputStream().use { photos.importOriginal(it) }
        showViewer { PhotoViewer(photos,cover,resolveSource={PhotoOrigin(second.source,second.ref)}) {} }
        await("播放")
        // An intentionally silent editor snapshot takes precedence over storage.
        showViewer { PhotoViewer(photos,second.ref,voices=emptyMap(),sourceKey=second.source) {} }
        SystemClock.sleep(600)
        quiet()
        val crop=photos.stageCrop(second.ref,android.graphics.RectF(.1f,.1f,.9f,.9f),false)
        showViewer { PhotoViewer(photos,crop,startOnBack=true,sourceKey=second.source) {} }
        await("保存到记录后，就能在背面留言。")
        check(find(uiAutomation.rootInActiveWindow,"原记录已移除或照片不可用。")==null)
    } finally {
        runOnMainSync { screen.finish() }
        db.close()
        targetContext.deleteSharedPreferences(dir.name)
        dir.deleteRecursively()
    }
}
