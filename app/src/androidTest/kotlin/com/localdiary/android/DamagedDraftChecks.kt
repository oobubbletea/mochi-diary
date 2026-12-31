package com.localdiary.android

import android.app.Instrumentation
import android.content.ContextWrapper
import com.localdiary.android.data.LocalPhotos
import java.io.File
import java.time.LocalDate
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

internal fun Instrumentation.verifyDamagedDrafts() {
    val folder = File(targetContext.cacheDir, "draft-read-" + UUID.randomUUID()).apply { check(mkdirs()) }
    val names = mutableSetOf<String>()
    val files = LocalPhotos(object : ContextWrapper(targetContext) {
        override fun getFilesDir() = folder
        override fun getSharedPreferences(name: String, mode: Int) =
            super.getSharedPreferences((folder.name + name).also { names.add(it) }, mode)
    })
    val prefs = files.draftPreferences
    val store = DiaryDrafts(files)
    val date = LocalDate.of(2027, 2, 3)
    val day = date.toEpochDay()
    val stamp = date.atStartOfDay(java.time.ZoneId.systemDefault()).toString()
    fun attachment() = files.restoreDraftPhoto(UUID.randomUUID().toString(), 3) { "abc".byteInputStream() }
    fun text(label: String) = JSONObject().put("body", label).put("photos", JSONArray())
    try {
        val shared = attachment()
        val other = attachment()
        val missing = "draft:" + UUID.randomUUID()
        val key = "new-diary/ok"
        store.write(key, day, "昨晚的风", listOf(missing), emptyList(), null, photoReceipt = "batch")
        check(store.read(key)?.getString("photoReceipt") == "batch")
        store.saveConversation("new-diary/chat", day, "slot", ChatDraft("小禾", "书店", emptyList(), "明天见", true))
        store.writeMoment("moment/new-food/ok", text("热茶").put("kind", "Drink").put("start", stamp))
        store.writeMoment("quick/ok", text("花开了").put("manualTime", stamp))
        val valid = prefs.all
        val stale = draftSummaries(valid, emptyMap()).single { it.key == key }
        val removal = DraftRemoval(key, store.rawDraft(key))
        val broken = linkedMapOf(
            "new-diary/bad" to """{"photos":["$shared"],"body":""",
            "new-diary/day" to text("日期").put("day", Long.MAX_VALUE).toString(),
            "new-diary/tray" to text("托盘").put("traySlots", JSONArray().put(1)).toString(),
            "new-diary/offset" to text("偏移").put("photoOffsets", JSONArray().put(1)).toString(),
            "new-diary/list" to text("照片").put("photos", "bad").toString(),
            "new-diary/ref" to text("照片").put("photos", JSONArray().put("draft:bad")).toString(),
            "new-diary/topics" to text("专题").put("links", JSONObject().put("topics", JSONObject())).toString(),
            "quick/bad" to text("时间").put("manualTime", stamp).put("start", "bad").toString(),
            "moment/new-food/bad" to text("饮品").put("kind", "bad").toString(),
            "moment/new-food/time" to text("时间").put("start", "+999999999-01-01T00:00Z").toString(),
            "moment/slot" to text("图片位置").put("traySlots", JSONArray().put(2)).toString(),
            "new-diary/pair" to text("保留正文").put("day", day).toString(),
            "chats/new-diary/pair" to JSONObject().put("day", day).put("items", JSONArray()).toString(),
            "chats/new-diary/only" to """{"items":{"a":{"lines":[[true]]}}}"""
        )
        check(prefs.edit().apply {
            for ((id, value) in broken) putString(id, value)
            putInt("quick/wrong-type", 4)
            putString("new", """{"body":"旧版文字"}""")
        }.commit())
        val snapshot = prefs.all
        val rows = draftSummaries(snapshot, emptyMap())
        val visible = rows.mapTo(mutableSetOf()) { it.key }
        check(visible == setOf("new", key, "new-diary/chat", "quick/ok", "moment/new-food/ok"))
        check(rows.all(store::canResume))
        check(matchingDrafts(rows, snapshot, "书店 明天见").single().key == "new-diary/chat")
        check(store.availableDiaryKeys(day).toSet() == setOf("new", key, "new-diary/chat"))
        check(store.unfinished(RecordKind.Thought, date).single().key == "quick/ok")
        check(store.unfinished(RecordKind.Food, date).single().key == "moment/new-food/ok")
        val issues = draftIssues(files, snapshot, visible)
        check(issues.damaged == broken.keys.map { it.removePrefix("chats/") }.distinct().size + 1)
        check(issues.missing == mapOf(key to 1))

        for (id in (broken.keys + "quick/wrong-type").map { it.removePrefix("chats/") }.distinct()) {
            check(store.isDamaged(id) && !store.beginWrite(id))
            check(store.read(id) == null && store.conversationDay(id) == null)
            check(store.conversationChoices(id).isEmpty() && store.conversation(id, "a") == null)
            store.write(id, day, "不应覆盖", emptyList(), emptyList(), null)
            store.writeMoment(id, text("不应覆盖"))
            store.saveConversation(id, day, "a", null)
            store.updateConversationDay(id, day + 1)
            store.clearBody(id)
            store.clear(id)
        }
        check(prefs.all == snapshot)
        check(prefs.edit().putBoolean(key, true).commit())
        check(!store.canResume(stale) && !removal.claim(store))
        check(prefs.edit().putString(key, valid[key] as String).commit())
        check(store.canResume(stale))

        val added = kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.Main) {
            store.publishPhotoDraft(RecordKind.Thought, "quick/bad", null, listOf(shared, other), null,
                com.localdiary.android.data.PhotoCapture(), "damaged").key()
        }
        check(added != "quick/bad" && store.read(added)?.strings("photos") == listOf(shared, other))
        store.clear(added)
        check(files.readableFile(shared).readText() == "abc")
        check(!files.readableFile(other).exists() && prefs.all == snapshot)
    } finally {
        names.forEach { targetContext.deleteSharedPreferences(it) }
        folder.deleteRecursively()
    }
}
