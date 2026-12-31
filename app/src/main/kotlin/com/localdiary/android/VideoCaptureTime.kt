package com.localdiary.android

import android.media.MediaMetadataRetriever
import android.net.Uri
import com.localdiary.android.data.LocalPhotos
import java.io.IOException
import java.time.DateTimeException
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatterBuilder
import java.time.format.ResolverStyle
import java.time.temporal.ChronoField
import java.util.Locale
import kotlinx.coroutines.CancellationException

private fun videoDateFormat(pattern: String) = DateTimeFormatterBuilder()
    .appendPattern(pattern)
    .optionalStart().appendFraction(ChronoField.NANO_OF_SECOND, 1, 9, true).optionalEnd()
    .appendOffset("+HH:MM", "Z")
    .toFormatter(Locale.ROOT).withResolverStyle(ResolverStyle.STRICT)
private val compactVideoDate = videoDateFormat("uuuuMMdd'T'HHmmss")
private val extendedVideoDate = videoDateFormat("uuuu-MM-dd'T'HH:mm:ss")
private val compactOffset = Regex("""([+-]\d{2})(\d{2})$""")

// Android commonly reports yyyyMMddTHHmmss.SSSZ. Other extractors use
// extended ISO dates or offsets such as +0800. Never infer a device zone.
internal fun parseVideoCaptureTime(raw: String?): Long? {
    val stamp = raw?.trim()?.takeIf { it.length in 16..35 } ?: return null
    val normalized = compactOffset.replace(stamp, "$1:$2")
    val format = if (stamp[4] == '-') extendedVideoDate else compactVideoDate
    return try {
        // Zero dates in MP4 headers can surface as the 1904 or Unix epoch.
        OffsetDateTime.parse(normalized, format).toInstant().toEpochMilli().takeIf { it > 0 }
    } catch (_: DateTimeException) { null }
}

internal fun LocalPhotos.videoCaptureTime(ref: String): Long? = try {
    val reader = MediaMetadataRetriever()
    try {
        if (ref.startsWith("content:")) reader.setDataSource(context, Uri.parse(ref))
        else reader.setDataSource(readableFile(ref).path)
        parseVideoCaptureTime(reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DATE))
    } finally {
        reader.release()
    }
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (_: IOException) {
    null
} catch (_: RuntimeException) {
    null
}
