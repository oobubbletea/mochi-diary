package com.localdiary.android

import android.app.Instrumentation
import android.content.ContextWrapper
import androidx.room.Room
import androidx.room.withTransaction
import com.localdiary.android.data.*
import java.io.File
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject

private suspend fun expectChanged(action: suspend () -> Unit) {
    try {
        action()
        error("A stale edit overwrote the live record")
    } catch (_: RecordChanged) { }
}

internal fun Instrumentation.verifyRecordCommit() = runBlocking {
    val dir = File(targetContext.cacheDir, "record-save-" + UUID.randomUUID()).apply { check(mkdirs()) }
    val prefs = mutableSetOf<String>()
    val photos = LocalPhotos(object : ContextWrapper(targetContext) {
        override fun getFilesDir() = dir
        override fun getSharedPreferences(name: String, mode: Int) =
            super.getSharedPreferences((dir.name + name).also { prefs.add(it) }, mode)
    })
    val db = Room.inMemoryDatabaseBuilder(targetContext, DiaryDatabase::class.java).build()
    try {
        val oldComment = RecordComment("c", "2026-12-11T09:00Z", "在路上")
        val newComment = oldComment.copy(text = "快到啦")
        val entry = DiaryEntry("d", 20111, 2000, "", "旧正文", latitude = 22.5, longitude = 114.0,
            placeName = "车站", comments = listOf(oldComment))
        db.commitDiary(null, entry, emptyMap())
        val live = entry.copy(placeGroup = "trip", placeName = "南站", comments = listOf(newComment))
        db.diaries().save(live)
        check(entry.editorRevision() == live.editorRevision())
        db.commitDiary(entry, entry.copy(markdown = "日记"), emptyMap())
        check(db.diaries().find("d") == live.copy(markdown = "日记"))
        check(db.versions().list("d").single().applyTo(live) == live)
        expectChanged { db.commitDiary(entry, entry.copy(markdown = "过期正文"), emptyMap()) }
        check(db.versions().list("d").size == 1)
        val current = checkNotNull(db.diaries().find("d"))
        check(entry.editorRevision() != current.editorRevision())
        expectChanged { db.trashEdited(entry, 4000) }
        db.trashEdited(current, 5000)
        expectChanged { db.commitDiary(current, current, emptyMap()) }
        check(db.diaries().find("d")?.deletedAt == 5000L)
        db.diaries().delete("d")
        expectChanged { db.commitDiary(current, current, emptyMap()) }
        check(db.diaries().find("d") == null)

        val original = photos.importOriginal("saved attachment".byteInputStream())
        for (food in listOf(false, true)) {
            val id = if (food) "meal" else "thought"
            val row = Thought(id, 12345, "UTC", "到了", isFood = food, latitude = 22.5,
                longitude = 114.0, photos = listOf(original), comments = listOf(oldComment))
            db.commitMoment(null, row, emptyMap())
            db.thoughts().save(row.copy(comments = emptyList(), placeGroup = "trip", placeName = "南站"))
            db.withTransaction { db.commitMoment(row, row.copy(text = "到啦"), emptyMap()) }
            val saved = checkNotNull(db.thoughts().find(id))
            check(saved.comments.isEmpty() && saved.placeGroup == "trip" && saved.placeName == "南站")
            check(row.editorRevision() == row.copy(comments = emptyList(), placeGroup = "trip").editorRevision())
            check(row.editorRevision() != saved.editorRevision())
            expectChanged { db.trashEdited(row, 4000) }
            expectChanged { db.commitMoment(row, row, emptyMap()) }
            db.thoughts().save(saved.copy(comments = listOf(newComment)))
            db.commitMoment(saved, saved.copy(latitude = 23.0, placeName = "新站"), emptyMap())
            val moved = checkNotNull(db.thoughts().find(id))
            check(moved.placeName == "新站" && moved.placeGroup == null && moved.comments.single() == newComment)
            val draft = photos.stageDraftPhotos(listOf(original)).single()
            var copied: String? = null
            expectChanged {
                photos.save(listOf(draft), moved.photos, retainForHistory = true) { staged ->
                    copied = staged.single()
                    check(photos.original(staged.single()).exists())
                    check(db.trash().trashThought(id, 5000) == 1)
                    db.commitMoment(moved, moved.copy(photos = staged), emptyMap())
                }
            }
            check(!photos.original(checkNotNull(copied)).exists())
            check(photos.readableFile(draft).readText() == "saved attachment")
            photos.discardDraftPhoto(draft)
            check(db.thoughts().find(id) == moved.copy(deletedAt = 5000))
        }

        val visit = Visit("visit", 20000, "休息", reports = listOf(original), selfRecorded = true)
        db.commitVisit(null, visit)
        db.commitVisit(visit, visit.copy(note = "散步"))
        expectChanged { db.commitVisit(visit, null) }
        expectChanged { db.commitVisit(visit, visit.copy(reports = emptyList())) }
        check(db.personal().visit(visit.id)?.note == "散步")
        val kept = photos.importOriginal("draft only".byteInputStream())
        val unused = photos.importOriginal("orphan".byteInputStream())
        val staged = photos.importOriginal("borrowed".byteInputStream())
        val source = photos.stageDraftPhotos(listOf(staged)).single()
        db.diaries().save(entry.copy(id = "expired", photos = listOf(kept, unused, staged), deletedAt = 5000))
        val pending = JSONObject().put("photos", JSONArray(listOf(kept, source)))
        check(photos.draftPreferences.edit().putString("new", pending.toString()).commit())
        db.purgeExpired(photos, retentionMillis + 5000)
        check(db.thoughts().find("meal") == null && db.diaries().find("expired") == null)
        check(!photos.original(unused).exists() && !photos.original(staged).exists())
        check(photos.original(original).exists() && photos.original(kept).exists())
        val retained = photos.readableFile(source)
        check(retained.readText() == "borrowed")
        check(photos.draftPreferences.edit().remove("new").commit())
        photos.discardDraftPhoto(source)
        db.releasePast(photos, listOf(kept))
        check(!retained.exists() && !photos.original(kept).exists())
        db.commitVisit(visit.copy(note = "散步"), null)
        expectChanged { db.commitVisit(visit.copy(note = "散步"), visit) }
        db.releasePast(photos, listOf(original))
        check(photos.original(original).exists())
        db.purgeExpired(photos, System.currentTimeMillis() + retentionMillis + 1000)
        check(!photos.original(original).exists())
    } finally {
        db.close()
        prefs.forEach { targetContext.deleteSharedPreferences(it) }
        dir.deleteRecursively()
    }
}
