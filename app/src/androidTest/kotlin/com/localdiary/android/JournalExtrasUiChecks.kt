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
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.room.Room
import com.localdiary.android.data.*
import kotlinx.coroutines.runBlocking
import java.io.*
import java.time.*
import java.util.UUID

internal fun Instrumentation.verifyJournalExtrasUi() {
    val app=targetContext.applicationContext as DiaryApplication
    val db=Room.inMemoryDatabaseBuilder(app,DiaryDatabase::class.java).build()
    val screen=startActivitySync(Intent(targetContext,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
    val refs=mutableListOf<String>()
    fun picture(pose:Pose,color:Long):String {
        val b=Bitmap.createBitmap(400,444,Bitmap.Config.ARGB_8888)
        b.eraseColor(color.toInt())
        MochiArtist().paint(Canvas(b),400f,444f,pose,1.4f)
        val stream=ByteArrayOutputStream()
        b.compress(Bitmap.CompressFormat.PNG,100,stream)
        b.recycle()
        return app.photos.importOriginal(stream.toByteArray().inputStream()).also{refs.add(it)}
    }
    fun find(n:Node?,label:String):Node? {
        if(n==null)return null
        if(n.text?.contains(label)==true || n.contentDescription?.contains(label)==true)return n
        for(i in 0 until n.childCount)find(n.getChild(i),label)?.let{return it}
        return null
    }
    fun await(label:String):Node {
        repeat(90) {
            uiAutomation.clearCache()
            find(uiAutomation.rootInActiveWindow,label)?.let{return it}
            SystemClock.sleep(100)
        }
        error("Missing $label")
    }
    fun tap(label:String) {
        var n=await(label)
        while(!n.isClickable)n=n.parent?:error("Not clickable $label")
        check(n.performAction(Node.ACTION_CLICK))
    }
    fun shot(name:String) {
        runOnMainSync { check(!screen.isFinishing) }
        SystemClock.sleep(700)
        check(uiAutomation.rootInActiveWindow?.packageName?.toString()==app.packageName)
        val bitmap=uiAutomation.takeScreenshot()!!
        File(app.cacheDir,"extras-$name.png").outputStream().use {bitmap.compress(Bitmap.CompressFormat.PNG,100,it)}
        bitmap.recycle()
    }
    try {
        val today=LocalDate.now()
        val old=DiaryEntry(UUID.randomUUID().toString(),today.minusYears(1).toEpochDay(),12345,"","那时刚来深圳，第一次走到海边。风好大，头发一直往脸上跑。",
            placeName="深圳湾公园",latitude=22.51,longitude=113.95,
            lettering=listOf(InkRun(7,14,Marked)).encoded())
        val now=old.copy(id=UUID.randomUUID().toString(),epochDay=today.toEpochDay(),markdown="又来吹海风了。这次我带了一根发绳，还带了两杯热拿铁。",
            lettering=listOf(InkRun(12,16,Underlined or (3 shl 4))).encoded())
        val album=listOfNotNull(now.copy(photos=listOf(picture(Pose.Hot,0xfff7f2eb),picture(Pose.Read,0xffedf2f6))).mapRecord(),
            old.copy(photos=listOf(picture(Pose.Iced,0xffedf5f0))).mapRecord())
        runBlocking {
            db.diaries().save(old)
            db.versions().add(old.copy(markdown="今天第一次见到深圳的海。",lettering=listOf(InkRun(7,11,Strong or (4 shl 4))).encoded()).asVersion(System.currentTimeMillis()-3600000))
        }
        fun show(phase:Int){
            runOnMainSync { screen.setContent { androidx.compose.runtime.key(phase){ WarmTheme {
                Column(Modifier.fillMaxSize().background(Paper).safeDrawingPadding()){
                    when(phase) {
                        0,1->ReadingExtras(old,listOf(old,now),app.photos,db)
                        2->PlaceAlbum(album,app.photos,{},{})
                        4->BoxWithConstraints(Modifier.fillMaxSize()) {
                            val density=androidx.compose.ui.unit.Density(constraints.maxWidth/320f,2f)
                            androidx.compose.runtime.CompositionLocalProvider(
                                androidx.compose.ui.platform.LocalDensity provides density,
                                LocalAnnualDatabase provides db
                            ) {
                                Column(Modifier.width(320.dp).fillMaxHeight()) {
                                    DiaryReader(old,app.photos,androidx.compose.foundation.lazy.rememberLazyListState(),
                                        SearchFocus(0,0,""),false,{},{},{})
                                }
                            }
                        }
                        else->SummaryPage("备份与恢复",{}){BackupControls()}
                    }
                }
            } } } }
            SystemClock.sleep(650)
        }
        show(0)
        tap("更多阅读操作");tap("那时候的我");await("热拿铁");shot("then")
        show(1)
        tap("更多阅读操作");tap("历史版本");tap("修改前");await("恢复此版");shot("versions")
        tap("恢复此版");await("保留评论");tap("取消")
        show(2)
        await("打开原记录");shot("album")
        show(3)
        await("检查备份文件");shot("backup")
        show(4)
        await(LocalDate.ofEpochDay(old.epochDay).format(fullDateFormat))
        await("阅读设置");await("编辑日记");shot("reader-wide-type")
    } finally {
        runOnMainSync { screen.finish() }
        waitForIdleSync()
        refs.forEach(app.photos::remove)
        db.close()
    }
}
