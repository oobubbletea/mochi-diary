package com.localdiary.android

import android.app.Instrumentation
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.room.Room
import com.localdiary.android.data.*
import java.io.File
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject

internal fun Instrumentation.verifyDraftSources() = runBlocking {
    for (choice in listOf(RestoreChoice.Local, RestoreChoice.Both, RestoreChoice.Backup)) {
        verifyDraftSourceChoice(choice)
    }
}

private suspend fun Instrumentation.verifyDraftSourceChoice(choice: RestoreChoice) {
    val dir = File(targetContext.cacheDir, "draft-source-" + UUID.randomUUID()).apply { check(mkdirs()) }
    val stores = mutableSetOf<String>()
    var failCommit = 0
    val isolated = object : ContextWrapper(targetContext) {
        override fun getFilesDir() = dir
        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences {
            val real = super.getSharedPreferences((dir.name + name).also { stores.add(it) }, mode)
            if (name != "diary-drafts") return real
            return object : SharedPreferences by real {
                override fun edit(): SharedPreferences.Editor {
                    val editor = real.edit()
                    return object : SharedPreferences.Editor by editor {
                        override fun commit(): Boolean {
                            val result = editor.commit()
                            // Simulate a failed durable write after the in-memory value changed.
                            if (failCommit > 0 && --failCommit == 0) return false
                            return result
                        }
                    }
                }
            }
        }
    }
    val photos = LocalPhotos(isolated)
    val drafts = DiaryDrafts(photos)
    val source = Room.inMemoryDatabaseBuilder(targetContext, DiaryDatabase::class.java).build()
    val dest = Room.inMemoryDatabaseBuilder(targetContext, DiaryDatabase::class.java).build()
    fun attachment(text: String) = photos.importOriginal(text.byteInputStream())
    fun moment(body: String, refs: List<String>) = JSONObject().put("body", body)
        .put("photos", JSONArray(refs)).put("source", refs.last())
    try {
        val common = attachment("unchanged")
        val old = attachment("diary image")
        val voice = attachment("voice")
        val tray = photos.stageDraftPhotos(listOf(attachment("tray"))).single()
        val layout = DiaryPhotoLayout(listOf("前", "中", "后"), listOf(common, old)).withVoice(old, voice)
        val diary = DiaryEntry("d", 21_000, 12345, "", layout.body, layout.offsets, photos = layout.photos)
        val note = Thought("n", 12345, "UTC", "原文", photos = listOf(attachment("one"), attachment("two")))
        val food = Thought("f", 12345, "UTC", "原点单", true, FoodDetails(FoodKind.Drink),
            photos = listOf(attachment("cup")))
        val kept = note.copy(id = "kept", photos = listOf(attachment("kept")))
        dest.diaries().save(diary)
        for (row in listOf(note, food, kept)) dest.thoughts().save(row)
        source.diaries().save(diary.copy(markdown = "备份", photoOffsets = listOf(1, 2),
            photos = listOf(common, attachment("new image"))))
        for (row in listOf(note, food, kept)) {
            source.thoughts().save(row.copy(text = "来自备份", photos = listOf(attachment("new " + row.id))))
        }
        drafts.write(diary.id, diary.epochDay, layout.body + "续", layout.photos, emptyList(), null,
            layout.offsets, tray = listOf(tray, old), position = intArrayOf(3, 1, 17), crops = mapOf(old to "origin"))
        drafts.writeMoment("moment/n", moment("本机草稿", note.photos))
        drafts.writeMoment("moment/f", moment("本机饮品", food.photos).put("kind", "Drink"))
        drafts.writeMoment("moment/kept", moment("保留原记录", kept.photos))
        val borrowed = photos.stageDraftPhotos(note.photos.take(1)).single()
        drafts.writeMoment("quick", moment("共用照片", listOf(borrowed)))
        val remote = moment("备份饮品", listOf(attachment("draft cup"))).put("kind", "Drink")
        val file = File(dir, "restore.zip")
        file.outputStream().use { exportJournal(source, photos, it,
            draftSnapshot = mapOf("moment/f" to remote.toString())) }
        val aliases = isolated.getSharedPreferences("draft-attachment-sources", 0)
        val before = photos.draftPreferences.all
        val sources = aliases.all
        val inventory = File(dir, "photos").list()!!.toSet()
        suspend fun preview() = readJournal(dest, photos, file, false)
        val conflicts = preview().conflicts
        check(conflicts.map { it.id }.toSet() == setOf("d", "thought/n", "food/f", "thought/kept", "draft/moment/f"))
        check(photos.draftPreferences.all == before && aliases.all == sources)
        val decisions = conflicts.associate {
            val action = when (it.id) {
                "draft/moment/f" -> choice
                "thought/kept" -> RestoreChoice.Both
                else -> RestoreChoice.Backup
            }
            it.id to RestoreDecision(it.localVersion, it.backupVersion, action)
        }
        suspend fun restore() = readJournal(dest, photos, file, true, decisions)
        if (choice == RestoreChoice.Both) {
            // Commit a copied archive draft, then fail while protecting the local one.
            failCommit = 2
            check(runCatching { restore() }.exceptionOrNull()?.message == "无法保存草稿")
            check(photos.draftPreferences.all == before && aliases.all == sources)
            check(dest.diaries().find(diary.id) == diary && dest.versions().list(diary.id).isEmpty())
            check(dest.thoughts().snapshot().toSet() == setOf(note, food, kept))
            check(File(dir, "photos").list()!!.toSet() == inventory)
            check(File(dir, "draft-sources").listFiles().isNullOrEmpty())
        }
        val added = restore()
        check(added.diaries == 1 && added.thoughts == 2 && added.food == 1)
        check(added.drafts == if (choice == RestoreChoice.Local) 0 else 1)
        val after = photos.draftPreferences.all
        check(after["moment/kept"] == before["moment/kept"] && after["quick"] == before["quick"])
        val remaining = preview().conflicts
        if (choice == RestoreChoice.Local) check(remaining.single().id == "draft/moment/f")
        else check(remaining.isEmpty())
        check(restore().total == 0 && photos.draftPreferences.all == after)

        val continued = checkNotNull(drafts.read(diary.id))
        val placed = continued.attachedPhotos()
        check(placed.first() == common && placed.drop(1).all { it.startsWith("draft:") })
        check(continued.trayPhotos() == listOf(tray, placed[1]) && continued.cropLinks() == mapOf(placed[1] to "origin"))
        check(continued.getJSONArray("position").toString() == "[3,1,17]")
        val text = DiaryPhotoLayout.from(continued.getString("body"), placed, continued.photoOffsets())
        check(text.body == layout.body + "续" && text.voices == mapOf(placed[1] to placed[2]))
        val replaced = checkNotNull(dest.diaries().find(diary.id))
        check(dest.versions().list(diary.id).single().applyTo(replaced) == diary)
        dest.replaceFromHistory(photos, replaced, null)
        check(!photos.original(old).exists() && !photos.original(voice).exists())
        val held = placed.drop(1).map(photos::readableFile)
        photos.save(placed, replaced.photos, retainForHistory = true) { refs ->
            check(refs.first() == common && refs.drop(1).map { photos.original(it).readText() } ==
                listOf("diary image", "voice"))
            dest.diaries().save(replaced.copy(markdown = text.body, photos = refs, photoOffsets = text.offsets))
        }
        drafts.clear(diary.id)
        check(held.none { it.exists() })

        suspend fun resume(id: String, caption: String, expected: List<String>) {
            val key = "moment/" + id
            val row = checkNotNull(drafts.read(key))
            val refs = row.strings("photos")
            check(row.getString("body") == caption && row.getString("source") == refs.last())
            check(refs.all { it.startsWith("draft:") })
            val current = checkNotNull(dest.thoughts().find(id))
            photos.save(refs, current.photos, includeCapture = true) { saved ->
                check(saved.map { photos.original(it).readText() } == expected)
                dest.thoughts().save(current.copy(text = caption, photos = saved))
            }
            drafts.clear(key)
        }
        val shared = photos.readableFile(borrowed)
        check(note.photos.none { photos.original(it).exists() } && !photos.original(food.photos.single()).exists())
        resume("n", "本机草稿", listOf("one", "two"))
        check(shared.readText() == "one")
        drafts.clear("quick")
        check(!shared.exists())
        if (choice == RestoreChoice.Backup) resume("f", "备份饮品", listOf("draft cup"))
        else resume("f", "本机饮品", listOf("cup"))
        if (choice == RestoreChoice.Both) {
            val copy = checkNotNull(drafts.read(after.keys.single { it.startsWith("moment/new-food/") }))
            check(copy.getString("body") == "备份饮品" && photos.readableFile(copy.getString("source")).readText() == "draft cup")
        }
    } finally {
        source.close()
        dest.close()
        stores.forEach { targetContext.deleteSharedPreferences(it) }
        dir.deleteRecursively()
    }
}
