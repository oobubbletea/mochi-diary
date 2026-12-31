package com.localdiary.android

import android.app.Instrumentation
import android.content.Intent
import android.os.Process
import androidx.room.withTransaction
import com.localdiary.android.data.DiaryEntry
import com.localdiary.android.data.RecordComment
import com.localdiary.android.data.Thought
import com.localdiary.android.data.restore
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject

private fun DiaryDrafts.submit(key: String, target: String? = null) =
    DraftSubmission(WriteTicket(key, Any(), null, target), rawDraft(key))

private fun DiaryDrafts.note(key: String, text: String) =
    writeMoment(key, JSONObject().put("body", text).put("photos", JSONArray()))

private fun DiaryDrafts.chat(key: String, day: Long, text: String) =
    saveConversation(key, day, NEW_CONVERSATION, ChatDraft("子青", "", emptyList(), text, false))

internal fun Instrumentation.verifySaveHandoff() = runBlocking {
    val app = targetContext.applicationContext as DiaryApplication
    check(app.packageName.endsWith(".daycheck"))
    val drafts = app.drafts
    val name = "receipt-" + UUID.randomUUID()
    val day = LocalDate.of(2027, 1, 3).toEpochDay()
    val old = DiaryEntry("old", day, 4000, "", "冰美式", comments =
        listOf(RecordComment("earlier", "2027-01-03T11:24Z", "后来还是下雨了")))
    val quick = freshMomentKey(RecordKind.Thought)
    val food = freshMomentKey(RecordKind.Food)
    val changed = "new-diary/" + UUID.randomUUID()
    val destination = "new-diary/" + UUID.randomUUID()
    val prefs = app.photos.draftPreferences
    try {
        // Recreate the last schema in a disposable database. Start from a real
        // populated row so losing the old table would be visible in the test.
        val before = app.openDatabase(name)
        try {
            before.diaries().save(old)
            before.openHelper.writableDatabase.apply {
                execSQL("DROP TABLE draft_handoffs")
                version = 31
            }
        } finally { before.close() }
        val db = app.openDatabase(name)
        try {
            check(db.diaries().find(old.id) == old && db.handoffs().pending().isEmpty())
            drafts.note(quick, "第一句")
            val row = Thought("t", 1000, "Asia/Shanghai", "第一句")
            try {
                db.withTransaction {
                    drafts.submit(quick).commitTo(db) { db.thoughts().save(row) }
                    throw IllegalArgumentException("interrupted before commit")
                }
            } catch (_: IllegalArgumentException) {}
            db.recoverSubmissions(drafts)
            check(db.thoughts().find(row.id) == null && db.handoffs().pending().isEmpty())
            check(drafts.read(quick)?.getString("body") == row.text)
            drafts.submit(quick).commitTo(db) { db.thoughts().save(row) }
            drafts.note(quick, "另一窗口新写的句子")
            drafts.write(changed, day, "一起出门", emptyList(), emptyList(), null)
            drafts.chat(changed, day, "明天")
            drafts.submit(changed, "second").commitTo(db) { db.diaries().save(old.copy(id = "second")) }
            drafts.chat(changed, day, "明天下午")
            drafts.write(old.id, day, "热美式", emptyList(), emptyList(), null)
            drafts.chat(old.id, day, "留待下回")
            val next = old.copy(markdown = "热美式")
            drafts.submit(old.id, old.id).commitTo(db) { db.commitDiary(old, next, emptyMap()) }
            drafts.write(destination, day, "日落", emptyList(), emptyList(), null)
            drafts.chat(destination, day, "再说一句")
            drafts.submit(destination, "third").commitTo(db) { db.diaries().save(old.copy(id = "third")) }
            drafts.chat("third", day, "先别改")
            drafts.note(food, "汤面")
            val meal = row.copy(id = "meal", isFood = true, text = "汤面")
            drafts.submit(food).commitTo(db) { db.thoughts().save(meal) }
            check(db.handoffs().pending().size == 5)
            drafts.enterEditor(food)
            try {
                db.recoverSubmissions(drafts)
                check(drafts.read(food) != null && db.handoffs().pending().single().draftKey == food)
            } finally { drafts.leaveEditor(food) }
            db.recoverSubmissions(drafts)
            check(db.handoffs().pending().isEmpty())
            check(drafts.read(quick)?.getString("body") == "另一窗口新写的句子")
            check(drafts.read(changed)?.getString("body") == "一起出门")
            check(drafts.conversation(changed, NEW_CONVERSATION)?.input == "明天下午")
            check(drafts.read(old.id) == null && drafts.conversation(old.id, NEW_CONVERSATION)?.input == "留待下回")
            check(drafts.read(destination) == null && drafts.conversation(destination, NEW_CONVERSATION)?.input == "再说一句")
            check(drafts.conversation("third", NEW_CONVERSATION)?.input == "先别改")
            check(db.diaries().find(old.id) == next && db.versions().list(old.id).single().applyTo(next) == old)
            check(drafts.read(food) == null && db.thoughts().find(meal.id) == meal)
            // A trash move is not a submission. Exercise the same write lock,
            // process-restart recovery and undo used by the two editors.
            val bytes = ByteArray(320) { it.toByte() }
            val staged = app.photos.restoreDraftPhoto(UUID.randomUUID().toString(), bytes.size.toLong()) {
                bytes.inputStream()
            }
            try {
                for (item in listOf(next.id, row.id, meal.id)) {
                    val diary = item == next.id
                    val key = if (diary) item else "moment/$item"
                    if (diary) {
                        drafts.write(key, day, "后来又下雨了", listOf(staged), emptyList(), null)
                        drafts.chat(key, day, "还没插入的对话")
                    } else drafts.note(key, "未保存的修改")
                    val beforeMove = drafts.rawDraft(key)
                    val stamp = withContext(Dispatchers.Main) {
                        val writes = JournalWrites()
                        check(writes.moveToTrash(key, Any(), drafts, "删除失败") { time ->
                            if (diary) db.trashEdited(next, time)
                            else db.trashEdited(if (item == row.id) row else meal, time)
                        })
                        withTimeout(10_000) { while (writes.running != null) delay(20) }
                        checkNotNull(writes.last?.saved?.removedAt)
                    }
                    check(db.handoffs().pending().isEmpty())
                    db.recoverSubmissions(drafts)
                    check(db.trash().restore(item, diary, stamp))
                    check(drafts.rawDraft(key) == beforeMove && app.photos.readableFile(staged).isFile)
                    if (diary) {
                        check(db.diaries().find(item) == next)
                        check(drafts.conversation(key, NEW_CONVERSATION)?.input == "还没插入的对话")
                    } else check(db.thoughts().find(item) == (if (item == row.id) row else meal))
                }
            } finally {
                drafts.clear(next.id)
                app.photos.discardDraftPhoto(staged)
            }
            drafts.note(quick, "重新记")
            drafts.submit(quick).commitTo(db) { db.trashEdited(row, 8000) }
            check(prefs.edit().putString(quick, "{").commit())
            db.recoverSubmissions(drafts)
            check(prefs.getString(quick, null) == "{" && db.thoughts().find(row.id)?.deletedAt == 8000L)
            check(db.handoffs().pending().isEmpty())
        } finally { db.close() }
    } finally {
        app.deleteDatabase(name)
        prefs.edit().clear().commit()
    }
}

// This pair runs in two distinct instrumentation processes. Exercise actual
// application startup before the first editor can offer an already-saved draft.
internal fun Instrumentation.verifyHandoffRestart(read: Boolean) = runBlocking {
    val app = targetContext.applicationContext as DiaryApplication
    check(app.packageName.endsWith(".daycheck"))
    val photos = app.photos
    val db = app.database
    val drafts = app.drafts
    val marker = app.getSharedPreferences("checks-handoff", 0)
    val id = if (read) checkNotNull(marker.getString("row", null)) else UUID.randomUUID().toString()
    val key = "new-diary/$id"
    val sibling = "quick/$id"
    val day = LocalDate.of(2027, 1, 5).toEpochDay()
    val text = "街角的两只猫"
    val photoBytes = ByteArray(385) { it.toByte() }
    if (!read) {
        fun stage() = photos.restoreDraftPhoto(UUID.randomUUID().toString(), photoBytes.size.toLong()) {
            photoBytes.inputStream()
        }
        val first = stage()
        val second = stage()
        drafts.write(key, day, text, listOf(first, second), emptyList(), null, listOf(0, text.length))
        drafts.chat(key, day, "它们睡着了")
        drafts.writeMoment(sibling, JSONObject().put("photos", JSONArray().put(second)).put("body","还在睡"))
        check(photos.draftPreferences.edit().commit())
        check(marker.edit().putInt("pid", Process.myPid()).putString("row", id).putString("first", first).commit())
        val submission = drafts.submit(key, id)
        photos.save(listOf(first, second), emptyList()) { refs ->
            submission.commitTo(db) {
                db.diaries().save(DiaryEntry(id, day, 3000, "", text, listOf(0, text.length), photos = refs))
            }
        }
        val receipt = db.handoffs().pending().single { it.draftKey == key }
        check(text !in receipt.toString() && "睡着了" !in receipt.toString())
        check(drafts.read(key) != null && !drafts.hasConversations(id))
        return@runBlocking
    }
    check(marker.getInt("pid", 0) != Process.myPid())
    val entry = checkNotNull(db.diaries().find(id))
    check(drafts.read(key) != null && db.handoffs().pending().any { it.draftKey == key })
    try {
        app.startActivity(Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        withTimeout(20000) {
            while (db.handoffs().pending().any { it.draftKey == key }) delay(50)
        }
        check(!drafts.isDamaged(key) && drafts.rawDraft(key) == (null to null))
        check(drafts.conversation(id, NEW_CONVERSATION)?.input == "它们睡着了")
        check(!photos.readableFile(checkNotNull(marker.getString("first", null))).exists())
        val second = drafts.read(sibling)!!.strings("photos").single()
        check(photos.open(second)!!.use { it.readBytes().contentEquals(photoBytes) })
        check(entry.photos.size == 2 && entry.markdown == text)
        entry.photos.forEach { ref -> check(photos.open(ref)!!.use { it.readBytes().contentEquals(photoBytes) }) }
        db.recoverSubmissions(drafts)
        check(db.diaries().find(id) == entry && drafts.hasConversations(id))
    } finally {
        drafts.clear(key)
        drafts.clear(id)
        drafts.clear(sibling)
        db.diaries().delete(id)
        entry.photos.forEach(photos::remove)
        marker.edit().clear().commit()
    }
}
