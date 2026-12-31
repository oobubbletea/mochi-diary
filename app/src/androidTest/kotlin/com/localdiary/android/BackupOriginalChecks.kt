package com.localdiary.android

import android.app.Instrumentation
import android.content.ContextWrapper
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo as Node
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.ui.Modifier
import androidx.room.Room
import com.localdiary.android.data.*
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.runBlocking

internal fun Instrumentation.verifyBackupOriginals() = runBlocking {
    val token = "originals-" + UUID.randomUUID()
    val folder = File(targetContext.cacheDir, token).apply { check(mkdir()) }
    val stores = mutableSetOf<String>()
    val isolated = object : ContextWrapper(targetContext) {
        override fun getFilesDir() = folder
        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences {
            stores.add(token + name)
            return super.getSharedPreferences(token + name, mode)
        }
    }
    val db = Room.inMemoryDatabaseBuilder(targetContext, DiaryDatabase::class.java).build()
    val photos = LocalPhotos(isolated)
    val prefs = isolated.getSharedPreferences("backup-history", 0)
    val empty = emptyMap<String, String>()
    val day = LocalDate.of(2026, 12, 3).toEpochDay()
    val stamp = Instant.parse("2026-12-03T00:15:00Z").toEpochMilli()
    val picture = Bitmap.createBitmap(4,4,Bitmap.Config.ARGB_8888)
    val source = ByteArrayOutputStream()
    picture.compress(Bitmap.CompressFormat.PNG,100,source)
    picture.recycle()
    fun insert() = photos.importOriginal(source.toByteArray().inputStream())
    fun id() = UUID.randomUUID().toString()
    try {
        val shared = insert()
        val emptyRef = insert()
        val ready = insert()
        val trashOnly = id()
        val diary = DiaryEntry(id(),day,stamp,"","不会显示的原文", photos=listOf(ready,shared))
        db.diaries().save(diary)
        val prior = diary.copy(photos=listOf(shared,ready,emptyRef)).asVersion(stamp+60_000)
        db.versions().add(prior)
        val trash = diary.copy(id=id(),photos=listOf(trashOnly),deletedAt=stamp)
        db.diaries().save(trash)
        db.versions().add(trash.asVersion(stamp))
        val moment = Thought(id(),stamp,"America/Los_Angeles","不会显示的内容",photos=listOf(shared))
        db.thoughts().save(moment)
        val drink = moment.copy(id=id(), isFood=true,photos=listOf(ready,emptyRef))
        db.thoughts().save(drink)
        val visit = Visit(id(),day,"私密记录",reports=listOf(shared),reportNames=listOf("保密.pdf"))
        db.personal().save(visit)
        db.keepsakes().save(Keepsake("cover/$day","cover","",photos=listOf(emptyRef),epochDay=day))
        db.keepsakes().save(Keepsake(id(),"postcard","",recordKeys=listOf("diary/"+trash.id),photos=listOf(trashOnly)))
        check(db.missingOriginals(photos)==null)
        val target = File(folder,"last-good.zip")
        writeCompleteBackup(db,photos,target.outputStream(),prefs,draftSnapshot=empty) { target.inputStream() }
        val baseline = prefs.all.toMap()
        val original = target.readBytes()
        check(estimateBackup(db,photos,empty).bytes>0)
        // An attachment disappears and another is truncated while the destination is open.
        check(photos.original(shared).delete())
        photos.original(emptyRef).writeBytes(byteArrayOf())
        val failure = runCatching {
            db.openBackupDestination(photos) { target.outputStream() }.use { error("opened output") }
        }.exceptionOrNull()
        check(failure is UnavailableOriginals && original.contentEquals(target.readBytes()))
        val estimate = estimateBackup(db,photos,empty)
        val gaps = checkNotNull(estimate.originals)
        check(estimate.bytes<0 && gaps.files==2 && gaps.rows.size==6)
        check(listOf("保密", "私密", "不会显示", shared, emptyRef, trashOnly).none { it in gaps.toString() })
        val byKind = gaps.rows.associateBy { it.kind }
        check(byKind.getValue(OriginalKind.Diary).positions == listOf(2))
        val version = byKind.getValue(OriginalKind.Version)
        check(version.id==diary.id && version.savedAt==prior.savedAt && version.positions==listOf(1,3))
        check(byKind.getValue(OriginalKind.Thought).day.toEpochDay()==day-1)
        check(byKind.getValue(OriginalKind.Food).positions==listOf(2))
        check(byKind.getValue(OriginalKind.Visit).detail=="报告 1")
        check(!byKind.getValue(OriginalKind.Cover).canOpen)
        check(runCatching {writeCompleteBackup(db,photos,ByteArrayOutputStream(),prefs,draftSnapshot=empty)}.isFailure)
        check(prefs.all==baseline)
        photos.original(shared).writeBytes(source.toByteArray())
        check(estimateBackup(db,photos,empty).originals?.files == 1)
        photos.original(emptyRef).writeBytes(source.toByteArray())
        check(estimateBackup(db,photos,empty).let { it.originals==null && it.bytes>0 })
        check(db.diaries().find(diary.id)==diary && db.versions().list(diary.id)==listOf(prior))
        db.openBackupDestination(photos) { ByteArrayOutputStream() }.close()
        // An abbreviated reference must not silently bind to a different canonical file.
        val short = "1-1-1-1-1"
        photos.original("00000001-0001-0001-0001-000000000001").writeBytes(source.toByteArray())
        db.thoughts().save(moment.copy(photos=listOf(short)))
        check(estimateBackup(db,photos,empty).originals?.rows?.single()?.canOpen == false)
        check(prefs.all==baseline)
    } finally {
        db.close()
        stores.forEach { targetContext.deleteSharedPreferences(it) }
        folder.deleteRecursively()
    }
    Unit
}

internal fun Instrumentation.verifyBackupOriginalsUi() = runBlocking {
    val app = targetContext.applicationContext as DiaryApplication
    check(app.packageName.endsWith(".daycheck"))
    val db = app.database
    fun id() = UUID.randomUUID().toString()
    val day = LocalDate.of(2026,12,6).toEpochDay()
    val stamp = Instant.parse("2026-12-06T11:15:00Z").toEpochMilli()
    val absent = id()
    val diary = DiaryEntry(id(),day,stamp,"","今天去了海边。")
    val version = diary.copy(markdown="之前的文字",photos=listOf(absent)).asVersion(stamp)
    val moment = Thought(id(),stamp,"Asia/Shanghai","这是没有公开的内容", photos=listOf(absent))
    val visit = Visit(id(),day,"记录样例",reports=listOf(id()),reportNames=listOf("报告样例.pdf"))
    val opened = AtomicReference<Pair<String,Boolean>?>(null)
    val screen=startActivitySync(Intent(targetContext,HealthDataNoticeActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as HealthDataNoticeActivity
    fun find(n:Node?,match:(Node)->Boolean):Node?{
        if(n==null)return null
        if(n.isVisibleToUser && match(n))return n
        for(i in 0 until n.childCount)find(n.getChild(i),match)?.let{return it}
        return null
    }
    fun waitFor(label:String,match:(Node)->Boolean):Node{
        val until=SystemClock.uptimeMillis()+35_000
        do {
            uiAutomation.clearCache()
            find(uiAutomation.rootInActiveWindow?.takeIf{it.packageName?.toString()==targetContext.packageName},match)?.let{return it}
            SystemClock.sleep(100)
        }while(SystemClock.uptimeMillis()<until)
        error("Missing "+label)
    }
    fun label(text:String)=waitFor(text){it.text?.toString()==text || it.contentDescription?.toString()==text}
    fun tap(text:String){
        var n=label(text)
        while(!n.isClickable)n=n.parent ?: error("Not clickable "+text)
        check(n.performAction(Node.ACTION_CLICK))
        SystemClock.sleep(360)
    }
    fun capture(name:String){
        check(uiAutomation.rootInActiveWindow?.packageName?.toString()==targetContext.packageName)
        val image=checkNotNull(uiAutomation.takeScreenshot())
        try {
            File(targetContext.cacheDir,name).outputStream().use {check(image.compress(Bitmap.CompressFormat.PNG,100,it))}
        } finally {image.recycle()}
    }
    fun checkPrivate() {
        val win=uiAutomation.rootInActiveWindow
        check(find(win){it.text?.toString() in setOf("导出完整备份","导出可用内容")}==null) { "unexpected export option" }
        for(token in listOf("报告样例","之前的文字","没有公开","海边",absent)){
            check(find(win){it.text?.contains(token)==true}==null) { "unexpected private text" }
        }
    }
    try {
        db.diaries().save(diary)
        db.versions().add(version)
        db.thoughts().save(moment)
        db.personal().save(visit)
        runOnMainSync {
            screen.setContent {
                WarmTheme {
                    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                        BackupPage(openRecord={ source,diaryFlag -> opened.set(source to diaryFlag) }) {}
                    }
                }
            }
        }
        label("2 个附件缺失")
        checkPrivate()
        capture("originals-panel.png")
        tap("查看缺失位置")
        label("日记 · 历史版本")
        label("报告 1")
        checkPrivate()
        capture("originals-list.png")
        tap("日记 · 历史版本")
        label("对照版本")
        label("之前的文字")
        check(find(uiAutomation.rootInActiveWindow){it.text?.toString()=="恢复此版"}==null)
        tap("返回")
        tap("查看缺失位置")
        tap("报告 1")
        label("记录样例")
        label("报告样例.pdf")
        tap("返回")
        tap("查看缺失位置")
        tap("碎碎念 · 19:15")
        runOnMainSync { check(opened.get()==(moment.id to false)) }
        tap("查看缺失位置")
        tap("重新检查")
        label("2 个附件缺失")
        checkPrivate()
        check(db.diaries().find(diary.id)==diary && db.versions().list(diary.id)==listOf(version))
        check(db.thoughts().find(moment.id)==moment && db.personal().visit(visit.id)==visit)
    } finally {
        runOnMainSync { screen.finish() }
        db.diaries().delete(diary.id)
        db.thoughts().delete(moment.id)
        db.personal().remove(visit)
    }
    Unit
}
