package com.localdiary.android

import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo as Node
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.core.content.FileProvider
import com.localdiary.android.data.AlbumImage
import com.localdiary.android.data.DeviceAlbums
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicReference

// Advance only the composition clock. No device time, gallery or account changes.
internal fun Instrumentation.verifyMomentRollover() {
    val app=targetContext.applicationContext as DiaryApplication
    check(app.packageName.endsWith(".daycheck"))
    val dec=LocalDate.of(2026,12,31)
    val eve=dec.atTime(23,59).atZone(ZoneId.of("Asia/Shanghai"))
    val jan=eve.plusMinutes(2)
    val now=MutableStateFlow(eve)
    val clock=JournalClock(now.map { Unit }) { now.value }
    val picked=AtomicReference<SharedEntry>()
    val selected=AtomicReference<List<String>>()
    val kinds=listOf(RecordKind.Thought,RecordKind.Food)
    val drafts=kinds.associateWith(::freshMomentKey)
    val folder=File(app.cacheDir,"story-cards").apply { mkdirs() }
    val files=mutableListOf<File>()
    val screen=startActivitySync(Intent(app,MainActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as MainActivity
    fun labels():List<Node> {
        if(android.os.Build.VERSION.SDK_INT>=33) uiAutomation.clearCache()
        val list=mutableListOf<Node>()
        fun visit(n:Node?) {
            if(n==null)return
            if(n.isVisibleToUser)list.add(n)
            for(i in 0 until n.childCount)visit(n.getChild(i))
        }
        visit(uiAutomation.rootInActiveWindow?.takeIf{it.packageName.toString()==app.packageName})
        return list
    }
    fun await(text:String):Node {
        val end=SystemClock.uptimeMillis()+22000
        do {
            labels().firstOrNull{it.text?.toString()==text || it.contentDescription?.toString()==text}?.let{return it}
            SystemClock.sleep(90)
        }while(SystemClock.uptimeMillis()<end)
        error("Missing $text in "+labels().mapNotNull{it.text?:it.contentDescription}.take(24))
    }
    fun tap(text:String) {
        var n=await(text)
        while(!n.isClickable)n=checkNotNull(n.parent)
        check(n.performAction(Node.ACTION_CLICK))
        SystemClock.sleep(330)
    }
    fun show(id:String, content:@Composable ()->Unit) {
        runOnMainSync {
            now.value=eve
            screen.setContent {
                CompositionLocalProvider(LocalJournalClock provides clock) {
                    WarmTheme { key(id){ content() } }
                }
            }
        }
    }
    fun shot(name:String) {
        SystemClock.sleep(850)
        check(uiAutomation.rootInActiveWindow?.packageName?.toString()==app.packageName)
        val bmp=checkNotNull(uiAutomation.takeScreenshot())
        try {
            File(app.cacheDir,"midnight-$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG,100,it) }
        } finally { bmp.recycle() }
    }
    try {
        for((kind,key) in drafts){
            val body=if(kind==RecordKind.Thought)"楼下已经有人在倒数了。" else "跨年前的最后一杯。"
            app.drafts.writeMoment(key,JSONObject().put("body",body).put("photos",JSONArray())
                .put("start",eve.minusMinutes(23).toString()).apply {
                    if (kind==RecordKind.Food) put("kind","Drink").put("drink","燕麦拿铁")
                })
        }
        check(CalendarMomentChoice(RecordKind.Thought,eve).freshTime(eve.plusSeconds(5))==null)
        for(kind in kinds) {
            val original=drafts.getValue(kind)
            show("calendar-$kind") { DiaryApp(app.database,app.photos,app.maps) }
            tap("新建记录")
            tap(kind.label)
            await("接着写 · 12月31日")
            now.value=jan
            await("2026年12月31日 · "+kind.label)
            if(kind==RecordKind.Thought)shot("pinned")
            tap("另记一条")
            if(kind==RecordKind.Thought) await("2026年12月31日 23:59")
            else { await("2026年12月31日");await("23:59") }
            check(app.drafts.read(original)?.getString("start")==eve.minusMinutes(23).toString())
            for(resume in listOf(true,false)) {
                picked.set(null)
                show("widget-$kind-$resume") {
                    Column(Modifier.fillMaxSize().background(Paper).safeDrawingPadding()){
                        WidgetEntry(app,kind,{}) { entry ->
                            SideEffect { picked.set(entry) }
                            if (resume) DiaryApp(app.database,app.photos,app.maps,entry) {}
                            else Text("已进入编辑")
                        }
                    }
                }
                await("接着写 · 12月31日")
                now.value=jan
                await("另记一条 · 1月1日")
                await("接着写 · 2026年12月31日")
                if(!resume && kind==RecordKind.Food)shot("widget")
                tap(if(resume)"接着写 · 2026年12月31日" else "另记一条 · 1月1日")
                if (resume) {
                    if (kind==RecordKind.Thought) await("2026年12月31日 23:36")
                    else { await("2026年12月31日"); await("23:36") }
                } else await("已进入编辑")
                val result=checkNotNull(picked.get())
                check((result.momentKey==original)==resume)
                check(result.day==(if(resume)dec else jan.toLocalDate()).toEpochDay())
                if (resume) {
                    // Let the first editor release its draft before reopening the widget.
                    // Opening both at once intentionally hides that draft in the second one.
                    show("closed-$kind") { Text("编辑已关闭") }
                    await("编辑已关闭")
                    val released=AtomicReference<Boolean>()
                    runOnMainSync { released.set(!app.drafts.isEditing(original)) }
                    check(released.get())
                    check(app.drafts.read(original)?.getString("start")==eve.minusMinutes(23).toString())
                }
            }
        }
        val images=listOf(Pose.Read,Pose.Hot,Pose.HugPhoto,Pose.Rice,Pose.Iced,Pose.DrawWish).mapIndexed { i,pose ->
            val file=File.createTempFile("eve-",".png",folder).also(files::add)
            val b=Bitmap.createBitmap(420,420,Bitmap.Config.ARGB_8888)
            b.eraseColor(listOf(0xffedf0f8,0xfff7f0e7,0xffeff3ed)[i%3].toInt())
            MochiArtist().paint(Canvas(b),420f,420f,pose,1.6f)
            file.outputStream().use{b.compress(Bitmap.CompressFormat.PNG,100,it)}
            b.recycle()
            AlbumImage(FileProvider.getUriForFile(app,app.packageName+".cards",file).toString(),"样图$i",
                if(i<3)dec else dec.minusDays(1))
        }
        show("album") {
            AlbumSheet(app.photos,emptyList(),true,false,0,null,{},{},selected::set,
                loadAlbums={DeviceAlbums(images,emptyList())},includeVideos=true)
        }
        await("今天");await("昨天")
        tap("样图2");tap("样图0");await("添加（2）")
        now.value=jan
        await("2026年12月30日");await("昨天")
        check(labels().none{it.text?.toString()=="今天"})
        shot("album")
        tap("添加（2）")
        check(selected.get()==listOf(images[2].uri,images[0].uri))
    } finally {
        runOnMainSync { screen.finish() }
        waitForIdleSync()
        drafts.values.forEach(app.drafts::clear)
        files.forEach(File::delete)
    }
}
