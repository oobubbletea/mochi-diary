package com.localdiary.android

import android.app.Instrumentation
import android.content.ContextWrapper
import android.graphics.Bitmap
import androidx.room.Room
import androidx.room.withTransaction
import com.localdiary.android.data.*
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject

internal fun Instrumentation.verifyPostcardPrivacy() = runBlocking {
    val dir = File(targetContext.cacheDir, "postcard-trash-" + UUID.randomUUID()).apply { check(mkdirs()) }
    val preferences = mutableSetOf<String>()
    val context = object : ContextWrapper(targetContext) {
        override fun getFilesDir() = dir
        override fun getSharedPreferences(name: String, mode: Int) =
            super.getSharedPreferences((dir.name + name).also { preferences.add(it) }, mode)
    }
    val files = LocalPhotos(context)
    val db = Room.inMemoryDatabaseBuilder(targetContext, DiaryDatabase::class.java).build()
    val target = Room.inMemoryDatabaseBuilder(targetContext, DiaryDatabase::class.java).build()
    val history = context.getSharedPreferences("backup-history", 0)
    suspend fun export(name: String): File {
        val file = File(dir, name)
        file.outputStream().use { writeCompleteBackup(db, files, it, history) }
        val current = db.keepsakes().snapshot().forBackup(postcardOwners(db.diaries().snapshot(), db.thoughts().snapshot()))
        val baseline = JSONObject(checkNotNull(history.getString("keepsakeBaseline", null)))
        check(changedRecords(keepsakeSignatures(current), baseline) == 0)
        return file
    }
    fun File.notes() = ZipFile(this).use { zip ->
        val items = JSONObject(zip.document("keepsakes.json")).getJSONArray("items")
        List(items.length()) { items.getJSONObject(it).keptRow() }.filter { it.kind == "postcard" }.toSet()
    }
    try {
        val bitmap = Bitmap.createBitmap(3, 4, Bitmap.Config.ARGB_8888)
        val bytes = ByteArrayOutputStream()
        try { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, bytes)) } finally { bitmap.recycle() }
        val ref = files.importOriginal(bytes.toByteArray().inputStream())
        val diary = DiaryEntry("same", 21000, 12345, "", "一篇日记", photos = listOf(ref))
        val thought = Thought("same", 12345, "UTC", "一条碎碎念", photos = listOf(ref))
        val food = thought.copy(id = "cup", isFood = true, foodDetails = FoodDetails(FoodKind.Drink))
        val previous = diary.copy(id = "history")
        db.diaries().save(diary)
        db.diaries().save(previous)
        db.thoughts().save(thought)
        db.thoughts().save(food)
        suspend fun note(owner: String, text: String): Keepsake {
            db.writePostcard(ref, checkNotNull(db.postcard(files, ref, owner)), text)
            return checkNotNull(db.postcard(files, ref, owner)?.row)
        }
        val a = note("diary/same", "日记私密留言")
        val b = note("thought/same", "同图同编号的另一条留言")
        val c = note("food/cup", "饮品留言")
        val d = note("diary/history", "历史版本里的留言")
        val favorite = a.copy(id = "bookmark", kind = "favorite", title = "照片", note = "")
        db.keepsakes().save(favorite)
        val hidden = previous.copy(photos = emptyList())
        db.withTransaction {
            db.rememberPrior(previous, hidden)
            db.diaries().save(hidden)
        }
        val all = export("active.zip")
        check(all.notes() == setOf(a, b, c, d))
        checkPostcardCopyRoundTrip(dir, files, diary, listOf(thought, food), listOf(a, b, c))
        val restored = Room.inMemoryDatabaseBuilder(targetContext, DiaryDatabase::class.java).build()
        try {
            readJournal(restored, files, all, true)
            val dao = restored.keepsakes()
            val owner = "diary/same"
            val image = checkNotNull(restored.diaries().find(diary.id)).photos.single()
            suspend fun current() = checkNotNull(restored.postcard(files, image, owner))
            suspend fun save(text: String) = restored.writePostcard(image, current(), text)
            suspend fun preview() = readJournal(restored, files, all, false)
            fun DiaryConflict.choose(choice: RestoreChoice) = mapOf(id to RestoreDecision(localVersion, backupVersion, choice))
            // Clear then write again: different ids, one back. Identical text
            // must not cause a conflict solely because the timestamp changed.
            save("")
            save(a.note)
            val localId = checkNotNull(current().row).id
            check(localId != a.id && preview().conflicts.isEmpty())
            save("本机留言")
            val conflict = preview().conflicts.single()
            check(conflict.id == "kept/" + a.id && !conflict.allowCopy)
            check(conflict.day.toEpochDay() == diary.epochDay)
            readJournal(restored, files, all, true, conflict.choose(RestoreChoice.Local))
            check(current().row?.note == "本机留言")
            save("预览后改过")
            val stale = runCatching {
                readJournal(restored, files, all, true, conflict.choose(RestoreChoice.Backup))
            }.exceptionOrNull()
            check(stale is IllegalArgumentException && current().row?.note == "预览后改过")
            readJournal(restored, files, all, true, preview().conflicts.single().choose(RestoreChoice.Backup))
            check(current().row == a.copy(id = localId))
            check(preview().conflicts.isEmpty())
            save("")
            check(current().row == null && dao.find(b.id) == b && dao.find(c.id) == c)

            // The same postcard id exists on both phones. Both records must
            // retain their own note; no extra decision is needed when split.
            dao.save(a.copy(note = "原篇保留"))
            val local = checkNotNull(restored.diaries().find(diary.id)).copy(markdown = "原篇")
            restored.diaries().save(local)
            val review = preview()
            check(review.conflicts.size == 2)
            val parent = review.visibleConflicts(mapOf(diary.id to RestoreChoice.Both)).single()
            check(parent.id == diary.id && review.visibleConflicts(mapOf(diary.id to RestoreChoice.Local)).size == 2)
            readJournal(restored, files, all, true, parent.choose(RestoreChoice.Both))
            val copy = restored.diaries().snapshot().single { it.id != diary.id && it.id != previous.id }
            check(current().row?.note == "原篇保留")
            check(restored.postcard(files, copy.photos.single(), "diary/" + copy.id)?.row?.note == a.note)
            check(preview().conflicts.isEmpty())
            readJournal(restored, files, all, true)
            check(dao.snapshot().count { it.kind == "postcard" } == 5)
            // An older app could have imported several rows on the same back.
            val legacyNote = a.copy(id = "legacy", note = "旧留言", createdAt = 1L)
            dao.save(legacyNote)
            check(current().row?.note == "原篇保留\n\n旧留言")
            save("")
            check(current().row == null && dao.find(legacyNote.id) == null)
            check(dao.find(b.id) == b && dao.find(c.id) == c)
        } finally {
            restored.close()
        }

        val now = System.currentTimeMillis()
        check(db.trash().trashDiary("same", now) == 1)
        check(db.trash().trashThought("cup", now + 1) == 1)
        check(export("trash.zip").notes() == setOf(b, d))
        check(db.trash().restore("same", true, now))
        check(db.postcard(files, ref, "diary/same")?.row == a)
        check(export("revived.zip").notes() == setOf(a, b, d))
        check(db.trash().trashDiary("same", now) == 1)
        db.purgeExpired(files, now + retentionMillis)
        check(db.keepsakes().find(a.id) == null && db.keepsakes().find(c.id) == c)
        db.purgeExpired(files, now + retentionMillis + 1)
        check(db.keepsakes().find(c.id) == null && db.keepsakes().find(favorite.id) == favorite)
        check(db.postcard(files, ref, "thought/same")?.row == b && files.original(ref).isFile)
        check(export("expired.zip").notes() == setOf(b, d))

        // A deleted destination stays untouched. Other notes follow a copy
        // of their record and remain usable after restoring version history.
        target.diaries().save(diary.copy(deletedAt = now))
        target.thoughts().save(thought.copy(text = "目标设备上的另一条"))
        val conflict = readJournal(target, files, all, false).conflicts.single()
        check(conflict.id == "thought/same")
        val both = RestoreDecision(conflict.localVersion, conflict.backupVersion, RestoreChoice.Both)
        readJournal(target, files, all, true, mapOf(conflict.id to both))
        check(target.keepsakes().find(a.id) == null)
        val copied = target.thoughts().snapshot().single { !it.isFood && it.id != thought.id }
        check(target.postcard(files, copied.photos.single(), "thought/" + copied.id)?.row?.note == b.note)
        val stamp = target.versions().list(previous.id).single().savedAt
        target.replaceFromHistory(files, checkNotNull(target.diaries().find(previous.id)), stamp)
        val prior = checkNotNull(target.diaries().find(previous.id)).photos.single()
        check(target.postcard(files, prior, "diary/history")?.row == d)

        // Old ZIPs included notes even if the owning record wasn't exported.
        // A matching local ID and matching bytes are not authorization to attach it.
        check(target.trash().restore("same", true, now))
        val legacy = File(dir, "orphan.zip")
        ZipOutputStream(legacy.outputStream()).use { zip ->
            val manifest = JSONObject().put("format", "localdiary").put("version", 1).put("records", JSONArray())
            zip.part("journal.json") { it.write(manifest.toString().toByteArray()) }
            writeKeepsakes(zip, files, listOf(a))
        }
        for (apply in listOf(false, true)) {
            val result = readJournal(target, files, legacy, apply)
            check(result.total == 0 && result.skipped == 1 && result.conflicts.isEmpty())
        }
        check(target.keepsakes().find(a.id) == null)
    } finally {
        db.close()
        target.close()
        preferences.forEach { targetContext.deleteSharedPreferences(it) }
        dir.deleteRecursively()
    }
}

private suspend fun Instrumentation.checkPostcardCopyRoundTrip(dir: File, files: LocalPhotos,
    diary: DiaryEntry, moments: List<Thought>, backs: List<Keepsake>) {
    fun database() = Room.inMemoryDatabaseBuilder(targetContext, DiaryDatabase::class.java).build()
    val source = database()
    val existing = database()
    val fresh = database()
    val originals = backs.associate { it.recordKeys.single() to it.note }
    val both = originals.keys.associate { it.removePrefix("diary/") to RestoreChoice.Both }
    suspend fun export(name: String): File {
        val file = File(dir, name)
        file.outputStream().use { exportJournal(source, files, it) }
        return file
    }
    suspend fun merge(target: DiaryDatabase, file: File) {
        val review = readJournal(target, files, file, false)
        val parents = review.visibleConflicts(both)
        check(review.conflicts.size == 2 * backs.size && parents.map { it.id }.toSet() == both.keys)
        readJournal(target, files, file, true, parents.associate {
            it.id to RestoreDecision(it.localVersion, it.backupVersion, RestoreChoice.Both)
        })
    }
    suspend fun readBacks(target: DiaryDatabase): Map<String, String> {
        val refs = target.diaries().snapshot().associate { "diary/" + it.id to it.photos.single() } +
            target.thoughts().snapshot().associate { (if (it.isFood) "food/" else "thought/") + it.id to it.photos.single() }
        return refs.mapValues { (owner, ref) -> checkNotNull(target.postcard(files, ref, owner)?.row).note }
    }
    try {
        source.diaries().save(diary)
        for (row in moments) source.thoughts().save(row)
        for (back in backs) source.keepsakes().save(back)
        for (target in listOf(existing, fresh)) {
            target.diaries().save(diary.copy(markdown = "本机日记"))
            for (row in moments) target.thoughts().save(row.copy(text = "本机记录"))
            for (back in backs) target.keepsakes().save(back.copy(note = "本机" + back.note))
        }
        // Generate the real copy IDs. The next ZIP includes each original
        // alongside its copy, with equal bodies but independent notes.
        merge(existing, export("originals.zip"))
        for (row in existing.diaries().snapshot()) if (row.id != diary.id) source.diaries().save(row)
        for (row in existing.thoughts().snapshot()) if (moments.none { it.id == row.id }) source.thoughts().save(row)
        val copies = existing.keepsakes().snapshot().filter { it.recordKeys.single() !in originals }
        for (back in copies) {
            val edited = back.copy(note = "旧副本" + back.note)
            existing.keepsakes().save(edited)
            source.keepsakes().save(edited)
        }
        val archive = export("originals-and-copies.zip")
        val retained = readBacks(existing)
        check(retained.size == 2 * backs.size)
        check(retained.filterKeys { it in originals } == originals.mapValues { "本机" + it.value })
        check(retained.filterKeys { it !in originals }.values.sorted() == originals.values.map { "旧副本" + it }.sorted())
        // The reserved IDs must be skipped whether occupied or still vacant.
        for (target in listOf(existing, fresh)) {
            merge(target, archive)
            val merged = readBacks(target)
            check(merged.filterKeys { it in retained } == retained)
            val added = merged.filterKeys { it !in retained }
            check(added.size == originals.size)
            check(added.mapKeys { it.key.substringBefore('/') } == originals.mapKeys { it.key.substringBefore('/') })
            for (apply in listOf(false, true)) {
                val repeat = readJournal(target, files, archive, apply)
                check(repeat.conflicts.isEmpty() && repeat.total == 0)
            }
            check(readBacks(target) == merged && target.keepsakes().snapshot().size == 3 * backs.size)
        }
    } finally {
        fresh.close()
        existing.close()
        source.close()
    }
}
