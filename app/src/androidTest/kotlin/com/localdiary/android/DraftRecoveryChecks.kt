package com.localdiary.android

import android.app.Instrumentation
import android.content.ContextWrapper
import android.content.Intent
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo as Node
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.room.Room
import com.localdiary.android.data.*
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject

internal fun Instrumentation.verifyDraftRecovery() = runBlocking {
    val dir = File(targetContext.cacheDir, "recover-" + UUID.randomUUID()).apply { check(mkdirs()) }
    val names = mutableSetOf<String>()
    val photos = LocalPhotos(object : ContextWrapper(targetContext) {
        override fun getFilesDir() = dir
        override fun getSharedPreferences(name: String, mode: Int) =
            super.getSharedPreferences((dir.name + name).also { names.add(it) }, mode)
    })
    val db = Room.inMemoryDatabaseBuilder(targetContext, DiaryDatabase::class.java).build()
    val drafts = DiaryDrafts(photos)
    val screen = startActivitySync(Intent(targetContext, HealthDataNoticeActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as HealthDataNoticeActivity
    fun find(n: Node?, label: String): Node? {
        if (n == null) return null
        if (n.text?.toString() == label || n.contentDescription?.toString() == label) return n
        for (i in 0 until n.childCount) find(n.getChild(i), label)?.let { return it }
        return null
    }
    fun visible(label: String): Node {
        repeat(65) {
            uiAutomation.clearCache()
            find(uiAutomation.rootInActiveWindow, label)?.let { return it }
            SystemClock.sleep(100)
        }
        error("Missing recovery action: $label")
    }
    fun press(label: String) {
        var n = visible(label)
        while (!n.isClickable) n = checkNotNull(n.parent)
        check(n.isEnabled && n.performAction(Node.ACTION_CLICK))
        waitForIdleSync()
    }
    val opened = AtomicReference<DraftSummary?>()
    val id = "missing"
    val now = System.currentTimeMillis()
    val diary = DiaryEntry(id, 20111, 2300, "", "本机记录", deletedAt = now)
    val moment = Thought(id, 2300, "UTC", "随手记", deletedAt = now - 1)
    val root = photos.importOriginal("sample photo".byteInputStream())
    try {
        db.diaries().save(diary)
        db.thoughts().save(moment)
        drafts.write(id, 20111, "编辑了一半", listOf(root), listOf("calm"), null, listOf(2),
            tray = listOf(root), position = intArrayOf(1, 2, 80))
        val chat = JSONObject().put("day", 20111).put("items", JSONObject().put("slot",
            JSONObject().put("name", "小林").put("input", "明天见")))
        check(photos.draftPreferences.edit().putString("chats/$id", chat.toString()).commit())
        check(runCatching { db.detachDraft(photos, id, true) }.isFailure)
        check(drafts.read(id)?.strings("photos") == listOf(root))
        runOnMainSync {
            screen.setContent { WarmTheme {
                val entries by db.diaries().observeAll().collectAsState(initial = emptyList())
                var continued by remember { mutableStateOf(false) }
                Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                    if (continued) androidx.compose.material3.Text("继续编辑")
                    else if (entries.any { it.id == id }) androidx.compose.material3.Text("原日记已恢复")
                    else UnavailableRecord(db, photos, id, true, {
                        opened.set(it)
                        continued = true
                    }) {}
                }
            } }
        }
        press("恢复原记录")
        visible("原日记已恢复")
        check(db.diaries().find(id) == diary.copy(deletedAt = null))
        check(db.thoughts().find(id) == moment)
        db.diaries().delete(id)
        press("作为新草稿继续写")
        visible("继续编辑")
        val next = checkNotNull(opened.get())
        check(isNewDiaryDraft(next.key) && next.day?.toEpochDay() == 20111L)
        check(!photos.hasUnfinishedEntry(id))
        val row = checkNotNull(drafts.read(next.key))
        val alias = row.attachedPhotos().single()
        check(row.trayPhotos() == listOf(alias) && row.getJSONArray("position").getInt(1) == 2)
        check(photos.draftPreferences.getString("chats/" + next.key, null) == chat.toString())
        check(photos.readableFile(alias).readText() == "sample photo")
        check(!photos.original(root).exists() && db.diaries().find(id) == null)
        val borrowed = photos.readableFile(alias)
        drafts.clear(next.key)
        check(!borrowed.exists())
        for (food in listOf(true, false)) {
            val source = photos.importOriginal("saved".byteInputStream())
            val body = JSONObject().put("body", "尝一口").put("start", "2026-11-30T09:30+08:00[Asia/Shanghai]")
                .put("photos", JSONArray(listOf(source))).put("source", source)
            if (food) body.put("kind", "Drink").put("drink", "拿铁")
            check(photos.draftPreferences.edit().putString("moment/other", body.toString()).commit())
            val result = db.detachDraft(photos, "other", false)
            check(if (food) result.key.startsWith("moment/new-food/") else result.key.startsWith("quick/"))
            val moved = checkNotNull(drafts.read(result.key))
            check(moved.optString("source") == moved.strings("photos").single())
            check(moved.optString("start") == body.optString("start"))
            photos.save(moved.strings("photos"), emptyList()) { copied ->
                check(photos.original(copied.single()).readText() == "saved")
            }
            drafts.clear(result.key)

            // Reopening an edit after the source has changed must preserve both,
            // including a permanent photo that the two versions still share.
            val shared = photos.importOriginal("shared".byteInputStream())
            val parent = Thought("revised", 3000, "Asia/Shanghai", "先前写的", isFood = food,
                foodDetails = if (food) FoodDetails(FoodKind.Drink, "小店", "拿铁") else FoodDetails(),
                photos = listOf(shared))
            val revision = parent.editorRevision()
            val key = "moment/" + parent.id
            db.thoughts().save(parent)
            drafts.writeMoment(key, body.put("baseVersion", revision)
                .put("photos", JSONArray(listOf(shared))).put("source", shared))
            check(runCatching { db.detachDraft(photos, parent.id, false, revision) }.isFailure)
            check(drafts.read(key)?.getString("baseVersion") == revision && photos.original(shared).exists())
            val updated = parent.copy(text = "另一端的记录")
            db.thoughts().save(updated)
            val separated = db.detachDraft(photos, parent.id, false, revision)
            check(drafts.canResume(separated) && !photos.hasUnfinishedEntry(key))
            check(if (food) isFoodDraft(separated.key.removePrefix("moment/")) else isQuickDraft(separated.key))
            val separateBody = checkNotNull(drafts.read(separated.key))
            check(!separateBody.has("baseVersion") && separateBody.optString("body") == "尝一口")
            val staged = separateBody.strings("photos").single()
            check(staged.startsWith("draft:") && photos.readableFile(staged).readText() == "shared")
            drafts.clear(separated.key)
            check(photos.original(shared).readText() == "shared" && db.thoughts().find(parent.id) == updated)
        }
    } finally {
        runOnMainSync { screen.finish() }
        db.close()
        names.forEach { targetContext.deleteSharedPreferences(it) }
        dir.deleteRecursively()
    }
}
