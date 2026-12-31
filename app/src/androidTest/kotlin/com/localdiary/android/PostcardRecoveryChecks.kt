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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.room.Room
import com.localdiary.android.data.*
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID
import kotlinx.coroutines.runBlocking

internal fun Instrumentation.verifyPostcardRecovery() = runBlocking {
    val dir = File(targetContext.cacheDir, "postcard-" + UUID.randomUUID()).apply { check(mkdirs()) }
    val prefs = mutableSetOf<String>()
    val context = object : ContextWrapper(targetContext) {
        override fun getFilesDir() = dir
        override fun getSharedPreferences(name: String, mode: Int) =
            super.getSharedPreferences((dir.name + name).also { prefs += it }, mode)
    }
    val photos = LocalPhotos(context)
    val db = Room.inMemoryDatabaseBuilder(context, DiaryDatabase::class.java).build()
    fun picture(color: Int): ByteArray {
        val bitmap = Bitmap.createBitmap(60, 80, Bitmap.Config.ARGB_8888)
        return try {
            bitmap.eraseColor(color)
            val stream = ByteArrayOutputStream()
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream) && stream.size() < 8192)
            stream.toByteArray().copyOf(8192)
        } finally { bitmap.recycle() }
    }
    try {
        val blue = picture(0xff92aabc.toInt())
        val green = picture(0xff93b99c.toInt())
        val ref = photos.importOriginal(blue.inputStream())
        val same = photos.importOriginal(blue.inputStream())
        val other = photos.importOriginal(green.inputStream())
        val cover = photos.importOriginal(blue.inputStream())
        val diary = DiaryEntry("same", 20000, 12L, "", "一趟散步", photos = listOf(ref, other))
        val thought = Thought("same", 14L, "UTC", "一片云", photos = listOf(ref))
        val also = diary.copy(id = "another", photos = listOf(ref))
        val rows = listOf(CalendarRecord.Diary(diary, java.time.ZoneOffset.UTC), CalendarRecord.Moment(thought))
        db.diaries().save(diary)
        check(db.postcard(photos, ref)?.owner?.key == "diary/same")
        db.diaries().save(also)
        check(db.postcard(photos, ref) == null)
        db.thoughts().save(thought)
        check(ref !in photoOwners(listOf(diary, also), listOf(thought)))
        check(photoOwners(listOf(diary), listOf(thought.copy(deletedAt = 10L)))[ref] == "diary/same")
        check(photos.coverOrigin(cover, rows) == null && photos.coverOrigin(ref, rows) == null)
        check(photos.coverOrigin(cover, rows.take(1)) == PhotoOrigin("diary/same", ref))
        check(photos.coverOrigin(cover, rows.take(1) + CalendarRecord.Moment(thought.copy(photos = listOf(same)))) == null)
        suspend fun current() = checkNotNull(db.postcard(photos, ref, "diary/same"))
        val original = current()
        db.writePostcard(ref, original, "河边的蓝天")
        db.writePostcard(ref, original, "河边的蓝天")
        check(db.keepsakes().snapshot().size == 1)
        val saved = current()
        check(saved.pin.samePhoto(original.pin) && saved.pin != original.pin)
        check(db.currentPostcard(photos, cover, saved) && !db.currentPostcard(photos, other, saved))
        check(runCatching { db.writePostcard(other, saved, "不能写到第二张") }.isFailure)
        check(runCatching { db.writePostcard(ref, original, "旧版修改") }.isFailure)
        val wrong = checkNotNull(db.postcard(photos, ref, "thought/same"))
        check(!saved.pin.samePhoto(wrong.pin))
        db.writePostcard(ref, wrong, "不要串到日记里")
        db.diaries().save(diary.copy(photos = listOf(other)))
        check(!db.currentPostcard(photos, ref, saved))
        check(db.postcard(photos, ref, saved.owner.key) == null)
        check(runCatching { db.writePostcard(ref, saved, "不能写到别处") }.isFailure)
        db.diaries().save(diary)
        val bookmark = Keepsake("photo", "favorite", "照片", recordKeys = listOf("diary/same"))
        check(db.saveMediaBookmark(photos, bookmark, ref))
        check(!db.saveMediaBookmark(photos, bookmark, ref))
        val favorite = checkNotNull(db.keepsakes().find(bookmark.id))
        check(favorite.photos.isEmpty() && favorite.sourcePhotoKey == saved.fingerprint)
        val file = photos.original(ref)
        val modified = file.lastModified()
        fun replace(bytes: ByteArray) {
            val replacement = File(dir, "incoming")
            replacement.writeBytes(bytes)
            check(replacement.setLastModified(modified) && replacement.renameTo(file))
        }
        replace(green)
        check(photos.resolveBookmark(listOf(ref),saved.fingerprint) == null)
        check(current().row == null && !db.currentPostcard(photos, ref, saved))
        check(runCatching { db.writePostcard(ref, saved, "不能改错照片") }.isFailure)
        check(runCatching { db.saveMediaBookmark(photos, favorite.copy(id = "other"), ref) }.isFailure)
        replace(blue)
        check(current() == saved)
        checkPostcardEditor(photos, db, saved, other)
        check(db.postcard(photos,ref,"thought/same")?.row?.note == "不要串到日记里")
        check(db.keepsakes().find(favorite.id) == favorite)
    } finally {
        db.close()
        prefs.forEach { targetContext.deleteSharedPreferences(it) }
        dir.deleteRecursively()
    }
}

private suspend fun Instrumentation.checkPostcardEditor(photos:LocalPhotos,db:DiaryDatabase,initial:PostcardData,other:String) {
    val screen = startActivitySync(Intent(targetContext, MainActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
    fun find(node: Node?, label: String?): Node? {
        if (node == null) return null
        if (label == null && node.isEditable) return node
        if (label != null && (node.text?.toString() == label || node.contentDescription?.toString() == label)) return node
        for (i in 0 until node.childCount) find(node.getChild(i), label)?.let { return it }
        return null
    }
    fun await(label: String?, enabled: Boolean = false): Node {
        val end = SystemClock.uptimeMillis() + 30_000
        while (SystemClock.uptimeMillis() < end) {
            uiAutomation.clearCache()
            val root = uiAutomation.rootInActiveWindow?.takeIf { it.packageName?.toString() == targetContext.packageName }
            var node = find(root, label)
            if (enabled) while (node != null && !node.isClickable) node = node.parent
            if (node != null && (!enabled || node.isEnabled)) return node
            SystemClock.sleep(100)
        }
        error("Missing postcard control: $label")
    }
    fun tap(label: String) { check(await(label,true).performAction(Node.ACTION_CLICK)) }
    val showing = mutableStateOf(true)
    val ref = initial.ref
    val selected = mutableStateOf(ref)
    val mine = "水里有一片云。"
    val original=checkNotNull(db.diaries().find("same"))
    val day=java.time.LocalDate.ofEpochDay(original.epochDay)
    fun album(entry:DiaryEntry)=calendarRecords(listOf(entry.copy(photos=listOf(ref))),emptyList(),emptyList())
    val dates=mutableStateOf(album(original))
    val gallery=mutableStateOf(0)
    suspend fun current() = checkNotNull(db.postcard(photos, ref, initial.owner.key))
    try {
        runOnMainSync {
            screen.setContent {
                WarmTheme {
                    CompositionLocalProvider(LocalAnnualDatabase provides db) {
                        val holder = rememberSaveableStateHolder()
                        when(gallery.value){
                            1 -> DayPhotos(day,dates.value,photos,{},{},false)
                            2 -> androidx.compose.foundation.layout.Column {
                                RecordPhotoGallery(dates.value,photos,{},{})
                            }
                            else -> if (showing.value) holder.SaveableStateProvider("back") {
                                PhotoViewer(photos, selected.value, sourceKey=initial.owner.key) {}
                            } else Text("模拟切换")
                        }
                    }
                }
            }
        }
        // A temporarily unavailable original must be retryable on the very
        // first flip, before a pin exists. Never fall through to another owner.
        await("翻到背面")
        val unreadableAt=System.currentTimeMillis()
        check(db.trash().trashDiary("same", unreadableAt)==1)
        tap("翻到背面")
        await("重新检查")
        check(db.trash().restore("same", true, unreadableAt))
        tap("重新检查")
        await(checkNotNull(initial.row).note)
        check(await(null).performAction(Node.ACTION_SET_TEXT, Bundle().apply {
            putCharSequence(Node.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, mine)
        }))
        await(mine)
        runOnMainSync { showing.value=false }
        await("模拟切换")
        db.writePostcard(ref, initial, "新写的河边散步")
        runOnMainSync { showing.value=true }
        await(mine)
        tap("回到正面")
        tap("继续写")
        await(mine)
        tap("回到正面")
        tap("保存并翻回")
        await("新写的河边散步")
        await("这次写的")
        await(mine)
        db.writePostcard(ref, current(), "河边还开着一树白花。")
        tap("用我的替换")
        await("河边还开着一树白花。")
        SystemClock.sleep(500)
        await("河边还开着一树白花。")
        val shot = checkNotNull(uiAutomation.takeScreenshot())
        try {
            File(targetContext.cacheDir, "postcard-recovery.png").outputStream().use {
                check(shot.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
        } finally { shot.recycle() }
        tap("取消")
        await(mine)
        val stamp=System.currentTimeMillis()
        check(db.trash().trashDiary("same", stamp)==1)
        tap("保存留言")
        await("重新检查")
        await(mine)
        check(db.trash().restore("same", true, stamp))
        check(current().row?.note=="河边还开着一树白花。")
        tap("重新检查")
        await("留言有变化，保存时请核对。")
        tap("保存留言")
        await("河边还开着一树白花。")
        tap("合并编辑")
        val joined="河边还开着一树白花。\n\n"+mine
        await(joined)
        check(current().row?.note=="河边还开着一树白花。")
        // A third change after combining the paragraphs still needs approval.
        db.writePostcard(ref,current(),"河边下起雨来。")
        check(await(null).performAction(Node.ACTION_SET_TEXT, Bundle().apply {
            putCharSequence(Node.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, mine)
        }))
        await(mine)
        tap("保存留言")
        await("河边下起雨来。")
        tap("用我的替换")
        await("翻到背面")
        check(current().row?.note==mine)
        val second = checkNotNull(db.postcard(photos,other,initial.owner.key))
        db.writePostcard(other,second,"另一张的树荫")
        tap("翻到背面")
        await(mine)
        check(await(null).performAction(Node.ACTION_SET_TEXT, Bundle().apply {
            putCharSequence(Node.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "还在写的第一张")
        }))
        await("还在写的第一张")
        runOnMainSync { showing.value=false }
        await("模拟切换")
        runOnMainSync { selected.value=other; showing.value=true }
        tap("翻到背面")
        await("另一张的树荫")
        check(current().row?.note==mine)

        // Rebuilding the surrounding calendar must not tear down the editor.
        // Another active diary still owns the identical image during removal.
        val otherOwner=checkNotNull(db.diaries().find("another"))
        for(mode in 1..2){
            val before=checkNotNull(current().row).note
            runOnMainSync { dates.value=album(original);gallery.value=mode }
            if(mode==1)tap("查看照片背面留言") else {
                tap("$day · 日记照片")
                tap("翻到背面")
            }
            await(before)
            val pending=if(mode==1)"日落时分，水面泛着光。" else "还有远处的一只船。"
            check(await(null).performAction(Node.ACTION_SET_TEXT,Bundle().apply {
                putCharSequence(Node.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,pending)
            }))
            await(pending)
            runOnMainSync { dates.value=emptyMap() }
            SystemClock.sleep(450)
            await(pending)
            db.diaries().save(original.copy(photos=listOf(other)))
            runOnMainSync { dates.value=album(otherOwner) }
            SystemClock.sleep(450)
            await(pending)
            tap("保存留言")
            await("重新检查")
            await(pending)
            db.diaries().save(original)
            runOnMainSync { dates.value=album(original) }
            tap("重新检查")
            await(pending)
            tap("回到正面")
            tap("保存并翻回")
            await("翻到背面")
            check(current().row?.note==pending)
            check(checkNotNull(db.postcard(photos,ref,"diary/another")).row==null)
        }
    } finally { runOnMainSync { screen.finish() } }
}
