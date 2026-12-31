package com.localdiary.android

import android.app.Instrumentation
import android.content.ContextWrapper
import androidx.room.Room
import com.localdiary.android.data.DiaryDatabase
import com.localdiary.android.data.LocalPhotos
import java.io.File
import java.util.UUID
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject

internal fun Instrumentation.verifyRestoredDraftMedia() = runBlocking {
    val dir = File(targetContext.cacheDir, "draft-media-" + UUID.randomUUID()).apply { check(mkdirs()) }
    val prefs = mutableSetOf<String>()
    val isolated = object : ContextWrapper(targetContext) {
        override fun getFilesDir() = dir
        override fun getSharedPreferences(name: String, mode: Int) =
            super.getSharedPreferences((dir.name + name).also { prefs.add(it) }, mode)
    }
    val photos = LocalPhotos(isolated)
    val drafts = DiaryDrafts(photos)
    val db = Room.inMemoryDatabaseBuilder(targetContext, DiaryDatabase::class.java).build()
    fun media(value: String) = photos.importOriginal(value.byteInputStream())
    try {
        val old = media("before crop")
        val cropped = media("cropped")
        val photo = media("picture")
        val voice = media("recording")
        val origin = photos.original(old).photoKey()
        val (placed, spare) = photos.stageDraftPhotos(listOf(cropped, cropped))
        val lost = List(5) { UUID.randomUUID().toString() }
        val first = UUID.randomUUID()
        val second = UUID.randomUUID()
        val base = DiaryPhotoLayout(listOf("前", "🌧"), listOf(placed)).withVoice(placed, voice)
        fun pieces(missing: Boolean): DiaryPhotoLayout {
            var text = base.insertMoment(2, 0, "08:00", "这句话要保留",
                if (missing) listOf(lost[0]) else emptyList(), first, sourceId = "first")
            text = text.insertMoment(text.photos.size, text.runs.last().length, "09:00", "还有一张",
                if (missing) listOf(lost[1], photo) else listOf(photo), second, sourceId = "second")
            if (missing) {
                text = text.insertGallery(text.photos.size, text.runs.last().length, lost.subList(2, 4))
                text = text.insertMoment(text.photos.size, text.runs.last().length, "10:00", "",
                    listOf(lost[4]), UUID.randomUUID(), sourceId = "gone")
            }
            return text.write(text.photos.size, text.runs.last() + "尾")
        }
        val mixed = "new-diary/mixed"
        val legacy = "new-diary/old"
        val quick = "quick/shared"
        val damaged = pieces(true)
        val expected = pieces(false)
        drafts.write(mixed, 21000, damaged.body, damaged.photos, emptyList(), null, damaged.offsets,
            tray = listOf(spare, lost[0], placed), crops = mapOf(placed to origin, spare to "tray-origin"),
            position = intArrayOf(damaged.photos.size, damaged.runs.last().length, 21))
        val oldDraft = JSONObject().put("title", "标题").put("body", "旧正文")
            .put("photos", JSONArray(listOf(photo))).put("photoOffsets", JSONArray(listOf(2)))
            .put("position", JSONArray(listOf(0, 1, 19)))
        val quickDraft = JSONObject().put("body", "第二张提供拍摄信息")
            .put("photos", JSONArray(listOf(placed, spare, photo))).put("source", spare)
        val raw = checkNotNull(photos.draftPreferences.getString(mixed, null))
        val prepared = prepareDraftExport(photos, linkedMapOf(
            legacy to oldDraft.toString(), mixed to raw, quick to quickDraft.toString()))
        check(prepared.missing == 5 && photos.draftPreferences.getString(mixed, null) == raw)
        val file = File(dir, "partial.zip")
        file.outputStream().use { exportJournal(db, photos, it, draftSnapshot = prepared.rows,
            missingDraftMedia = prepared.missing) }
        check(inspectBackup(file).missingDraftMedia == 5)
        drafts.clear(mixed)

        suspend fun reject(key: String, mutate: (JSONObject) -> Unit) {
            val broken = File(dir, "broken.zip")
            ZipFile(file).use { zip ->
                ZipOutputStream(broken.outputStream()).use { out ->
                    for (entry in zip.entries().asSequence()) out.part(entry.name) { target ->
                        if (entry.name == "drafts.json") {
                            val groups = JSONObject(zip.document(entry.name))
                            mutate(groups.getJSONObject(key).getJSONObject("body"))
                            target.write(groups.toString().toByteArray())
                        } else zip.getInputStream(entry).use { it.copyTo(target) }
                    }
                }
            }
            check(runCatching { inspectBackup(broken) }.isFailure)
            check(runCatching { readJournal(db, photos, broken, false) }.isFailure)
            check(runCatching { readJournal(db, photos, broken, true) }.isFailure)
            check(photos.draftPreferences.all.isEmpty())
            check(File(dir, "draft-sources").listFiles().isNullOrEmpty())
        }
        // The tail and slot zero share one ZIP path but must remain distinct in the tray.
        reject(mixed) { it.put("traySlots", JSONArray(listOf(0))) }
        reject(mixed) { it.put("traySlots", JSONArray(listOf(3, 3))) }
        reject(mixed) { it.put("traySlots", JSONArray(listOf(3, 9))) }
        reject(quick) { it.put("sourceIndex", 2) }
        check(readJournal(db, photos, file, false).drafts == 3)
        check(readJournal(db, photos, file, true).drafts == 3)
        val restored = checkNotNull(drafts.read(mixed))
        val media = restored.attachedPhotos()
        val tray = restored.trayPhotos()
        val layout = DiaryPhotoLayout.from(restored.getString("body"), media, restored.photoOffsets())
        check(layout.runs == expected.runs && layout.voices == mapOf(media[0] to media[1]))
        check(media.map { photos.readableFile(it).readText() } == listOf("cropped", "recording", "picture"))
        check(citedMoments(layout.pieces(), emptyList()).keys == setOf("first", "second"))
        check(layout.pieces().none { it is DiaryPiece.Gallery })
        check(restored.getJSONArray("position").toString() == JSONArray(listOf(3, layout.runs.last().length, 21)).toString())
        check(tray.size == 2 && tray[1] == media.first() && tray[0] !in media)
        check(photos.readableFile(tray[0]) == photos.readableFile(tray[1]))
        check(restored.cropLinks() == mapOf(media[0] to origin, tray[0] to "tray-origin"))
        photos.save(media, emptyList()) { saved ->
            check(photos.cropKeys(listOf(old), media, saved, restored.cropLinks()) ==
                mapOf(origin to photos.original(cropped).photoKey()))
        }
        val chosen = checkNotNull(drafts.read(quick))
        check(chosen.getString("source") == chosen.strings("photos")[1])
        val upgraded = checkNotNull(drafts.read(legacy))
        check(upgraded.getString("body") == "标题\n旧正文" && upgraded.photoOffsets() == listOf(5))
        check(upgraded.getJSONArray("position").toString() == "[0,4,19]")
        check(readJournal(db, photos, file, false).let { it.conflicts.isEmpty() && it.total == 0 })
        check(readJournal(db, photos, file, true).total == 0)
        val shared = photos.readableFile(tray[0])
        drafts.clear(mixed)
        check(shared.isFile && photos.readableFile(chosen.getString("source")) == shared)
        drafts.clear(quick)
        check(!shared.exists() && photos.original(cropped).isFile)
    } finally {
        db.close()
        prefs.forEach { targetContext.deleteSharedPreferences(it) }
        dir.deleteRecursively()
    }
}
