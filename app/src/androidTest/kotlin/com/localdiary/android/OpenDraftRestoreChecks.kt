package com.localdiary.android

import android.app.Instrumentation
import android.content.ContextWrapper
import androidx.room.Room
import com.localdiary.android.data.DiaryDatabase
import com.localdiary.android.data.DiaryEntry
import com.localdiary.android.data.LocalPhotos
import com.localdiary.android.data.Thought
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

internal fun Instrumentation.verifyOpenDraftRestore() = runBlocking {
    val app = targetContext.applicationContext as DiaryApplication
    check(app.packageName.endsWith(".daycheck"))
    val files = app.photos
    val store = app.drafts
    val prefs = files.draftPreferences
    check(prefs === app.getSharedPreferences("checks-diary-drafts", 0) && prefs.all.isEmpty())
    val db = Room.inMemoryDatabaseBuilder(targetContext, DiaryDatabase::class.java).build()
    val source = Room.inMemoryDatabaseBuilder(targetContext, DiaryDatabase::class.java).build()
    val file = File.createTempFile("active-drafts-", ".zip", app.cacheDir)
    val images = mutableSetOf<String>()
    fun image(text: String) = files.importOriginal(text.byteInputStream()).also { images += it }
    fun key() = UUID.randomUUID().toString()
    val diary = "new-diary/" + key()
    val quick = "quick/" + key()
    val meal = "moment/new-food/" + key()
    val pending = "new-diary/" + key()
    val ordinary = "quick/" + key()
    val parent = key()
    val note = key()
    val moment = "moment/$note"
    fun body(text: String, vararg refs: String) = JSONObject().put("body", text).put("photos", JSONArray(refs.toList()))
    fun chat(text: String) = JSONObject().put("day", 21000).put("items", JSONObject()
        .put("slot", JSONObject().put("input", text))).toString()
    fun DiaryConflict.choose(choice: RestoreChoice) = id to RestoreDecision(localVersion, backupVersion, choice)
    suspend fun preview() = readJournal(db, files, file, false)
    suspend fun restore(decisions: Map<String, RestoreDecision> = emptyMap()) =
        readJournal(db, files, file, true, decisions)
    try {
        check(files.liveDrafts === store)
        val separate = LocalPhotos(object : ContextWrapper(app) {
            override fun getSharedPreferences(name: String, mode: Int) =
                super.getSharedPreferences(file.name + name, mode)
        })
        check(separate.liveDrafts == null)
        val tray = files.restoreDraftPhoto(key(), 3) { "old".byteInputStream() }
        store.write(diary, 21000, "本机草稿", emptyList(), emptyList(), null, tray = listOf(tray))
        store.saveConversation(diary, 21000, "slot", ChatDraft("小禾", "", emptyList(), "本机输入", false))
        val oldPair = store.rawDraft(diary)
        val drafts = mapOf(
            diary to body("备份草稿", image("placed"), image("tray")).put("day", 21000)
                .put("photoOffsets", JSONArray().put(1)).put("trayTail", 1)
                .put("traySlots", JSONArray().put(1)).toString(),
            "chats/$diary" to chat("备份输入"),
            "chats/$pending" to chat("未插入对话"),
            quick to body("外部碎碎念").toString(),
            meal to body("外部吃喝").put("kind", "Drink").toString(),
            ordinary to body("普通草稿").toString()
        )
        file.outputStream().use { exportJournal(source, files, it, draftSnapshot = drafts) }
        val stale = preview().conflicts.single()
        check(stale.id == "draft/$diary")
        runOnMainSync {
            store.enterEditor(diary)
            store.enterEditor(quick)
            store.enterEditor(pending)
            check(store.beginWrite(meal))
        }
        // Restoring from the old review must not clobber an editor opened since.
        check(runCatching { restore(mapOf(stale.choose(RestoreChoice.Backup))) }.exceptionOrNull() is RestoreEditorBusy)
        check(prefs.all.size == 2 && store.rawDraft(diary) == oldPair)
        val review = preview()
        check(review.drafts == 5 && review.separatedDrafts == 4 && review.conflicts.isEmpty())
        val result = restore()
        check(result.drafts == 5 && result.separatedDrafts == 4)
        check(store.rawDraft(diary) == oldPair && files.readableFile(tray).readText() == "old")
        check(listOf(quick, pending, meal).all { store.rawDraft(it) == (null to null) })
        check(store.read(ordinary)?.getString("body") == "普通草稿")
        val keys = prefs.all.keys.map { it.removePrefix("chats/") }.toSet()
        fun match(text: String) = keys.single { store.read(it)?.optString("body") == text }
        check(isQuickDraft(match("外部碎碎念")) && match("外部吃喝").startsWith("moment/new-food/"))
        val copy = match("备份草稿")
        check(isNewDiaryDraft(copy) && copy != diary)
        check(keys.single { store.conversation(it, "slot")?.input == "未插入对话" } != pending)
        check(preview().let { it.total == 0 && it.conflicts.isEmpty() })
        // Simulate autosave in the old window and an untouched empty editor closing.
        runOnMainSync {
            store.write(diary, 21000, "继续写", emptyList(), emptyList(), null, tray = listOf(tray))
            store.saveConversation(diary, 21000, "slot", null)
            store.clearBody(quick)
            store.leaveEditor(quick)
            store.leaveEditor(diary)
            store.leaveEditor(pending)
            store.endWrite(meal)
        }
        val row = checkNotNull(store.read(copy))
        check(row.photoOffsets() == listOf(1) && files.readableFile(row.attachedPhotos().single()).readText() == "placed")
        check(files.readableFile(row.trayPhotos().single()).readText() == "tray")
        check(store.conversation(copy, "slot")?.input == "备份输入")
        val before = prefs.all
        check(preview().let { it.total == 0 && it.conflicts.isEmpty() })
        check(restore().total == 0 && prefs.all == before)

        val local = DiaryEntry(parent, 21000, 12345, "", "原日记")
        val original = image("borrowed")
        val thought = Thought(note, 12345, "UTC", "原记录", photos = listOf(original))
        db.diaries().save(local)
        db.thoughts().save(thought)
        store.writeMoment(moment, body("借用原图", original))
        val existing = store.rawDraft(moment)
        source.diaries().save(local.copy(markdown = "备份日记"))
        source.thoughts().save(thought.copy(text = "备份记录", photos = emptyList()))
        file.outputStream().use { exportJournal(source, files, it, draftSnapshot = emptyMap<String, String>()) }
        val late = DisplacedDraftSources(store)
        late.replacing(parent, emptyList(), emptyList())
        runOnMainSync { store.enterEditor(parent); store.enterEditor(moment) }
        check(runCatching {
            late.retain(files, mutableListOf(), mutableMapOf(), mutableMapOf())
        }.exceptionOrNull() is RestoreEditorBusy)
        val conflicts = preview().conflicts
        check(conflicts.map { it.id }.toSet() == setOf(parent, "thought/$note"))
        for (busy in conflicts) {
            val decisions = conflicts.associate {
                it.choose(if (it == busy) RestoreChoice.Backup else RestoreChoice.Local)
            }
            check(runCatching { restore(decisions) }.exceptionOrNull() is RestoreEditorBusy)
            check(db.diaries().find(parent) == local && db.thoughts().find(note) == thought)
            check(store.rawDraft(moment) == existing && files.original(original).readText() == "borrowed")
        }
        check(restore(conflicts.associate { it.choose(RestoreChoice.Local) }).total == 0)
        val kept = restore(conflicts.associate { it.choose(RestoreChoice.Both) })
        check(kept.diaries == 1 && kept.thoughts == 1)
        check(db.diaries().find(parent) == local && db.thoughts().find(note) == thought)
        check(store.rawDraft(moment) == existing && files.original(original).readText() == "borrowed")
        check(preview().let { it.total == 0 && it.conflicts.isEmpty() })
    } finally {
        runOnMainSync {
            listOf(diary, pending, quick, parent, moment).forEach(store::leaveEditor)
            store.endWrite(meal)
        }
        db.close()
        source.close()
        prefs.all.keys.map { it.removePrefix("chats/") }.distinct().forEach(store::clear)
        images.forEach(files::remove)
        for (name in listOf("diary-drafts", "draft-attachment-sources", "attachment-images")) {
            app.deleteSharedPreferences(file.name + name)
        }
        file.delete()
    }
}
