package com.localdiary.android

import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo as Node
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.room.Room
import com.localdiary.android.data.DiaryDatabase
import kotlinx.coroutines.runBlocking
import java.io.File
import java.time.LocalDate
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

internal fun Instrumentation.verifySaveMoment() {
    val app=targetContext.applicationContext as DiaryApplication
    val db=Room.inMemoryDatabaseBuilder(app,DiaryDatabase::class.java).build()
    val activity=startActivitySync(Intent(targetContext,MainActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
    val key="new-diary/"+UUID.randomUUID()
    val day=LocalDate.now().minusDays(3).toEpochDay()
    val prose="回到家，枕头已经替我占好了位置。"
    val closed=AtomicBoolean()
    fun find(n:Node?,label:String):Node? {
        if(n==null)return null
        if(n.text?.toString()==label || n.contentDescription?.toString()==label)return n
        for(i in 0 until n.childCount)find(n.getChild(i),label)?.let{return it}
        return null
    }
    fun await(label:String):Node {
        repeat(80) {
            uiAutomation.clearCache()
            find(uiAutomation.rootInActiveWindow,label)?.let{return it}
            SystemClock.sleep(80)
        }
        var state = ""
        runOnMainSync {
            val writes = androidx.lifecycle.ViewModelProvider(activity)[JournalWrites::class.java]
            state = "running=" + (writes.running != null) + " failed=" + (writes.last?.error != null) +
                " overlay=" + writes.overlay?.committed + " closed=" + closed.get() +
                " animation=" + android.animation.ValueAnimator.areAnimatorsEnabled()
        }
        error("Missing $label $state rows=" + runBlocking { db.diaries().snapshot().size })
    }
    fun tap(label:String) {
        var n=await(label)
        while(!n.isClickable)n=n.parent?:error("Not clickable $label")
        check(n.isEnabled && n.performAction(Node.ACTION_CLICK))
    }
    fun shot(name:String) {
        val bitmap=uiAutomation.takeScreenshot()!!
        File(app.cacheDir,"deep-ui-$name.png").outputStream().use {bitmap.compress(Bitmap.CompressFormat.PNG,100,it)}
        bitmap.recycle()
    }
    fun editor(badPhoto:Boolean) {
        val refs=if(badPhoto)listOf("draft:"+UUID.randomUUID()) else emptyList()
        val text = if (badPhoto) prose + "（附件不可用）" else prose
        app.drafts.write(key,day,text,refs,emptyList(),null,refs.map{text.length})
        runOnMainSync { activity.setContent { WarmTheme { key(badPhoto) {
            DiaryApp(db,app.photos,app.maps,SharedEntry(RecordKind.Diary,key,day)) { closed.set(true) }
        } } } }
        await(text)
        SystemClock.sleep(500)
    }
    try {
        editor(true)
        tap("保存日记")
        await("第 1 个附件无法读取，记录未保存")
        check(!closed.get() && app.drafts.read(key)?.optString("body")==prose + "（附件不可用）")
        check(runBlocking {db.diaries().snapshot().isEmpty()})
        await("保存日记")
        app.drafts.clear(key)
        editor(false)
        tap("保存日记")
        await("日记已保存")
        SystemClock.sleep(800)
        shot("save-regular")
        val limit = SystemClock.uptimeMillis() + 7000
        while (!closed.get() && SystemClock.uptimeMillis() < limit) SystemClock.sleep(80)
        check(closed.get() && app.drafts.read(key)==null)
        check(runBlocking{db.diaries().snapshot().single().markdown==prose})

        // Capture the actual overlay on a neutral canvas. No personal journal content in this clip.
        var current by mutableStateOf<DiarySaveMoment?>(null)
        runOnMainSync { activity.setContent { WarmTheme {
            Box(Modifier.fillMaxSize().background(Paper)) {
                current?.let { m -> key(m) { DiarySaveOverlay(m) { current=null } } }
            }
        } } }
        SystemClock.sleep(500)
        val test=DiarySaveMoment(true)
        runOnMainSync {current=test}
        SystemClock.sleep(400)
        shot("save-waiting")
        check(!test.committed)
        runOnMainSync {test.complete()}
        SystemClock.sleep(448)
        shot("save-switch")
        SystemClock.sleep(1500)
        check(current==null)
        val sleeping=DiarySaveMoment(true)
        runOnMainSync {current=sleeping}
        SystemClock.sleep(600)
        runOnMainSync {sleeping.complete()}
        SystemClock.sleep(1140)
        shot("save-sleep")
        SystemClock.sleep(950)
        check(current==null)
        val file=File(app.cacheDir,"save-scenes.mp4")
        renderSaveSample(file)
        val video=android.media.MediaMetadataRetriever()
        try {
            video.setDataSource(file.path)
            for((i,us) in listOf(1330000L,2700000L,3560000L,4370000L).withIndex()){
                val frame=checkNotNull(video.getFrameAtTime(us,android.media.MediaMetadataRetriever.OPTION_CLOSEST))
                File(app.cacheDir,"deep-ui-mochi-$i.png").outputStream().use{frame.compress(Bitmap.CompressFormat.PNG,100,it)}
                frame.recycle()
            }
        } finally { video.release() }
    } finally {
        runOnMainSync {activity.finish()}
        app.drafts.clear(key)
        db.close()
    }
}
