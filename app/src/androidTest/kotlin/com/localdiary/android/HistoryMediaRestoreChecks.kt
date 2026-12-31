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
import kotlinx.coroutines.runBlocking
import org.json.JSONObject

internal fun Instrumentation.verifyHistoryMediaRestore() = runBlocking {
    val dir = File(targetContext.cacheDir, "history-media-" + UUID.randomUUID()).apply { check(mkdirs()) }
    val prefs = mutableSetOf<String>()
    val isolated = object : ContextWrapper(targetContext) {
        override fun getFilesDir() = dir
        override fun getSharedPreferences(name: String, mode: Int) =
            super.getSharedPreferences((dir.name + name).also { prefs.add(it) }, mode)
    }
    val photos = LocalPhotos(isolated)
    val db = Room.inMemoryDatabaseBuilder(targetContext, DiaryDatabase::class.java).build()
    fun picture(color: Int): String {
        val bitmap = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
        val bytes = ByteArrayOutputStream()
        try {
            bitmap.eraseColor(color)
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, bytes))
        } finally { bitmap.recycle() }
        return photos.importOriginal(bytes.toByteArray().inputStream())
    }
    try {
        val original = picture(0xff95bbcd.toInt())
        val crop = picture(0xff91a6b1.toInt())
        val latest = picture(0xffb1bec9.toInt())
        val companion = picture(0xffc0c9d0.toInt())
        val quoted = listOf(picture(0xffc3d7e1.toInt()), picture(0xffa9b2b8.toInt()))
        val sound = "photo recording".toByteArray()
        val audio = photos.importOriginal(sound.inputStream())
        val gallery = DiaryPhotoLayout(listOf("前文后文"), emptyList())
            .insertGallery(0, 2, listOf(original, companion)).withVoice(original, audio)
        val text = gallery.insertMoment(gallery.photos.size, gallery.runs.last().length, "11:00",
            "两张引用照片", quoted, UUID.randomUUID(), sourceId = "source")
        val first = DiaryEntry("history", 21_000, 12345, "", text.body, text.offsets, photos = text.photos)
        val middle = first.copy(photos = listOf(crop) + text.photos.drop(1))
        val finalCrop = first.copy(photos = listOf(latest) + text.photos.drop(1))
        val removed = first.copy(markdown = "暂时移除了照片", photoOffsets = emptyList(), photos = emptyList())
        val owner = "diary/" + first.id
        fun fingerprint(ref: String) = photos.original(ref).photoKey()
        db.diaries().save(first)
        val bookmark = Keepsake("favorite", "favorite", "照片", recordKeys = listOf(owner))
        check(db.saveMediaBookmark(photos, bookmark, original))
        db.writePostcard(original, checkNotNull(db.postcard(photos, original, owner)), "照片背面的留言")
        val recording = bookmark.copy(id = "audio", title = "音频", sourcePhotoKey = fingerprint(audio))
        db.keepsakes().save(recording)
        // This row and its attachment belong to a different record.
        db.thoughts().save(Thought("elsewhere", 12345, "UTC", "另一篇", photos = listOf(latest)))
        val other = bookmark.copy(id = "other", recordKeys = listOf("thought/elsewhere"),
            sourcePhotoKey = fingerprint(latest))
        db.keepsakes().save(other)
        suspend fun edit(before: DiaryEntry, after: DiaryEntry) {
            val changes = if (after.photos.isEmpty()) emptyMap() else
                mapOf(fingerprint(before.photos.first()) to fingerprint(after.photos.first()))
            db.withTransaction {
                check(db.rememberPrior(before, after, changes).isEmpty())
                db.moveCropLinks(owner, changes)
                db.diaries().save(after)
            }
        }
        suspend fun verify(entry: DiaryEntry) {
            check(db.diaries().find(entry.id) == entry)
            val ref = entry.photos.first()
            val favorite = checkNotNull(db.keepsakes().find(bookmark.id))
            check(photos.bookmarkDestination(favorite, entry.photos).target == ref)
            check(db.postcard(photos, ref, owner)?.row?.note == "照片背面的留言")
            check(db.keepsakes().find(other.id) == other && db.keepsakes().find(recording.id) == recording)
            val layout = DiaryPhotoLayout.from(entry.markdown, entry.photos, entry.photoOffsets)
            check(layout.voices == mapOf(ref to audio))
            val parts = layout.readablePieces()
            check(parts.versionMediaGroup(ref, entry.photos) == listOf(ref, companion))
            check(parts.versionMediaGroup(quoted.last(), entry.photos) == quoted)
            val audioTarget = checkNotNull(entry.bookmarkTarget("音频", "", audio))
            check(audioTarget.ref == ref && parts[audioTarget.piece] is DiaryPiece.Gallery)
            val photoTarget = checkNotNull(entry.bookmarkTarget("照片", "", quoted.last()))
            check((parts[photoTarget.piece] as DiaryPiece.Moment).sourceId == "source")
        }

        edit(first, middle)
        edit(middle, finalCrop)
        verify(finalCrop)
        edit(finalCrop, removed)
        val history = db.versions().list(first.id)
        check(history.size == 3)
        val originalStamp = history.last().savedAt
        val middleStamp = history[1].savedAt
        val together = finalCrop.copy(photos = finalCrop.photos + original,
            photoOffsets = finalCrop.photoOffsets + finalCrop.markdown.length)
        check(photos.cropRewind(together, first, history.drop(1)).isEmpty())
        check(photos.cropRewind(removed, first, history.takeLast(1)).isEmpty())
        photos.original(audio).writeBytes(byteArrayOf())
        check(runCatching { db.replaceFromHistory(photos, removed, originalStamp) }.isFailure)
        check(db.diaries().find(first.id) == removed && db.versions().list(first.id) == history)
        check(db.keepsakes().find(bookmark.id)?.sourcePhotoKey == fingerprint(latest))
        photos.original(audio).writeBytes(sound)

        // A direct jump over removal and two crops must record just one reversible link.
        db.replaceFromHistory(photos, removed, originalStamp)
        verify(first)
        val removal = db.versions().list(first.id).first()
        val edits = JSONObject(removal.content).getJSONObject("photoReplacements")
        check(edits.length() == 1 && edits.getString(fingerprint(latest)) == fingerprint(original))
        db.replaceFromHistory(photos, first, middleStamp)
        verify(middle)
        val undo = db.versions().list(first.id).first()
        db.replaceFromHistory(photos, middle, removal.savedAt)
        check(db.diaries().find(first.id) == removed)
        db.replaceFromHistory(photos, removed, undo.savedAt)
        verify(first)
        val borrowed = photos.stageDraftPhotos(listOf(crop)).single()
        val cropKey = fingerprint(crop)
        db.replaceFromHistory(photos, first, null)
        check(db.versions().list(first.id).isEmpty())
        check(!photos.original(crop).exists() && photos.original(latest).isFile)
        val retained = photos.readableFile(borrowed)
        check(retained.isFile && retained.photoKey() == cropKey)
        photos.discardDraftPhoto(borrowed)
        check(!retained.exists())
        check(first.photos.all { photos.original(it).isFile } && photos.original(audio).readBytes().contentEquals(sound))
        verify(first)
    } finally {
        db.close()
        prefs.forEach { targetContext.deleteSharedPreferences(it) }
        dir.deleteRecursively()
    }
}
