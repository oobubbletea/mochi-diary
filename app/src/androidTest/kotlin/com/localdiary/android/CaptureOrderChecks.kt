package com.localdiary.android

import android.app.Instrumentation
import android.graphics.Bitmap
import android.media.ExifInterface
import androidx.core.content.FileProvider
import java.io.File
import java.nio.ByteBuffer
import java.time.Instant
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.runBlocking

// Change only the generated movie header. The two fixtures can then have
// different capture dates without waiting for the device clock.
private fun File.setMovieDate(date: String) {
    val bytes = readBytes()
    val header = bytes.toString(Charsets.ISO_8859_1).indexOf("mvhd")
    check(header >= 0)
    val version = bytes[header + 4].toInt()
    val seconds = Instant.parse(date).epochSecond + 2_082_844_800L // MP4 epoch is 1904.
    val data = ByteBuffer.wrap(bytes)
    data.position(header + 8)
    when (version) {
        0 -> data.putInt(seconds.toInt()).putInt(seconds.toInt())
        1 -> data.putLong(seconds).putLong(seconds)
        else -> error("Unexpected movie header version $version")
    }
    writeBytes(bytes)
}

internal fun Instrumentation.verifyCaptureOrder() = runBlocking {
    val instant = Instant.parse("2024-02-29T23:30:00.125Z").toEpochMilli()
    for (stamp in listOf("20240229T233000.125Z", "20240301T073000.125+0800",
        "2024-03-01T07:30:00.125+08:00", "2024-02-29T18:30:00.125-0500")) {
        check(parseVideoCaptureTime(stamp) == instant) { stamp }
    }
    check(parseVideoCaptureTime("20240229T233000Z") == instant - 125)
    for (bad in listOf(null, "", "bad", "20230229T233000.125Z", "20240229T253000Z",
        "20240229T233000.125", "20240229T233000.Z", "20240229T233000+2500",
        "19040101T000000Z", "19700101T000000Z")) {
        check(parseVideoCaptureTime(bad) == null) { "Unexpected date $bad" }
    }
    check(sortedCaptures(listOf("u" to null, "a" to instant, "v" to null, "b" to instant)) ==
        listOf("a", "b", "u", "v"))

    val app = targetContext.applicationContext as DiaryApplication
    check(app.packageName.endsWith(".daycheck"))
    val token = UUID.randomUUID().toString()
    val key = "new-diary/$token"
    val folder = File(app.cacheDir, "story-cards").apply { mkdirs() }
    val early = File(folder, "$token-early.mp4")
    val late = File(folder, "$token-late.mp4")
    val still = File(folder, "$token-still.jpg")
    val plain = File(folder, "$token-plain.jpg")
    val sources = listOf(plain, late, still, early)
    var staged = emptyList<String>()
    try {
        renderCanvasMovie(early, 320, 240, 10, 6) { canvas, i -> canvas.drawColor(0xff6789aa.toInt() + i) }
        early.copyTo(late)
        early.setMovieDate("2024-02-27T12:00:00Z")
        late.setMovieDate("2024-03-02T12:00:00Z")
        val bitmap = Bitmap.createBitmap(72, 48, Bitmap.Config.ARGB_8888)
        try {
            plain.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it)) }
        } finally { bitmap.recycle() }
        plain.copyTo(still)
        ExifInterface(still.path).apply {
            setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, "2024:02:29 12:00:00")
            saveAttributes()
        }
        val uris = sources.map { FileProvider.getUriForFile(app, app.packageName + ".cards", it).toString() }
        staged = app.photos.stageEditorBatch(EditorPhotoBatch(uris, PhotoDestination.Tray, false, before = ""))
        app.drafts.write(key, LocalDate.now().toEpochDay(), "前后", emptyList(), emptyList(), null, tray = staged)
        val tray = checkNotNull(app.drafts.read(key)).trayPhotos()
        check(tray == staged)
        val videos = setOf(tray[1], tray[3])
        val expected = listOf(tray[3], tray[2], tray[1], tray[0])
        check(app.photos.captureOrder(tray, app, videos) == expected)
        check(app.photos.captureOrder(tray, app) == expected)
        check(app.photos.captureOrder(listOf(tray[1], tray[3]), app, videos) == listOf(tray[3], tray[1]))
        check(app.photos.captureOrder(listOf(tray[0], tray[2]), app, emptySet()) == listOf(tray[2], tray[0]))
    } finally {
        app.drafts.clear(key)
        staged.forEach(app.photos::discardDraftPhoto)
        sources.forEach { it.delete() }
    }
}
