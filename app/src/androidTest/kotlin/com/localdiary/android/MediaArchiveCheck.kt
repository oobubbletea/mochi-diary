package com.localdiary.android

import android.graphics.Bitmap
import android.graphics.Typeface
import android.media.MediaPlayer
import com.localdiary.android.data.*
import java.io.*
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.LocalDate

internal fun sampleMedia(root: File, photos: LocalPhotos, video: File): List<String> {
    val jpeg = ByteArrayOutputStream().also {
        Bitmap.createBitmap(48, 32, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.JPEG, 90, it)
    }.toByteArray()
    val xmp = ("http://ns.adobe.com/xap/1.0/" + 0.toChar() +
        """<item xmlns:i="http://ns.google.com/photos/1.0/container/item/" i:Semantic="MotionPhoto" i:Length="${video.length()}"/>""").toByteArray()
    val motion = File(root, "motion.jpg")
    DataOutputStream(motion.outputStream()).use { out ->
        out.write(jpeg, 0, 2); out.writeShort(0xffe1); out.writeShort(xmp.size + 2); out.write(xmp)
        out.write(jpeg, 2, jpeg.size - 2); video.inputStream().use { it.copyTo(out) }
    }
    val audio = File(root, "tone.wav")
    val wave = ByteBuffer.allocate(44 + 16000).order(ByteOrder.LITTLE_ENDIAN)
    wave.put("RIFF".toByteArray()).putInt(wave.capacity() - 8).put("WAVEfmt ".toByteArray())
        .putInt(16).putShort(1).putShort(1).putInt(8000).putInt(16000).putShort(2).putShort(16)
        .put("data".toByteArray()).putInt(16000)
    audio.writeBytes(wave.array())
    val files = listOf(audio, video, motion)
    return files.map { it.inputStream().use(photos::importOriginal) }
}

// Supply an MP4 in the test target's private cache when running with -e media true.
internal suspend fun verifyMediaArchive(root: File, photos: LocalPhotos, source: DiaryDatabase,
    restored: DiaryDatabase, video: File) {
    val refs = sampleMedia(root,photos,video)
    val files = listOf(File(root,"tone.wav"), video, File(root,"motion.jpg"))
    val expected = listOf(MediaKind.Audio, MediaKind.Video, MediaKind.Motion)
    refs.forEachIndexed { i, ref ->
        val file = photos.original(ref)
        val info = requireNotNull(inspectMedia(file)) { "Unrecognized fixture index " + i }
        check(info.kind == expected[i] && info.duration > 0)
        val player = MediaPlayer()
        try {
            file.inputStream().use { player.setDataSource(it.fd, info.offset, info.length) }
            player.prepare(); player.setVolume(0f, 0f); player.start(); player.stop()
        } finally { player.release() }
    }
    val entry = DiaryEntry("media-check", LocalDate.of(2024,1,1).toEpochDay(), 0, "", "甲乙丙",
        photos = refs, photoOffsets = listOf(1,2,3))
    source.diaries().save(entry)
    val pdf = File(root, "media.pdf")
    pdf.outputStream().use { writeDiaryBook(it, listOf(entry), photos, Typeface.SERIF) }
    check(pdf.length() > 100)
    val zip = File(root, "media.zip")
    zip.outputStream().use { exportJournal(source, photos, it, 2024) }
    readJournal(restored, photos, zip, true)
    val copy = requireNotNull(restored.diaries().find(entry.id))
    check(copy.photoOffsets == entry.photoOffsets)
    copy.photos.forEachIndexed { index, ref ->
        check(photos.original(ref).readBytes().contentEquals(files[index].readBytes()))
    }
    restored.diaries().delete(copy.id)
    source.diaries().delete(entry.id)
}
