package com.localdiary.android.data

import android.media.ExifInterface
import java.io.InputStream
import java.time.DateTimeException
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle
import java.util.Locale

internal data class PhotoCapture(
    val time: ZonedDateTime? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
)

private val cameraClock = DateTimeFormatter.ofPattern("uuuu:MM:dd HH:mm:ss", Locale.ROOT)
    .withResolverStyle(ResolverStyle.STRICT)

internal fun readPhotoCapture(input: InputStream): PhotoCapture {
    val exif = ExifInterface(input)
    val stamp = exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)?.trim()
    val offset = exif.getAttribute("OffsetTimeOriginal")?.trim()
    val zone = try {
        offset?.let(ZoneOffset::of) ?: ZoneId.systemDefault()
    } catch (_: DateTimeException) { ZoneId.systemDefault() }
    val time = try {
        stamp?.let { LocalDateTime.parse(it, cameraClock).atZone(zone) }
    } catch (_: DateTimeException) { null }
    val coords = FloatArray(2)
    val gps = exif.getLatLong(coords) && coords[0] in -90f..90f && coords[1] in -180f..180f &&
        (coords[0] != 0f || coords[1] != 0f)
    return PhotoCapture(time, coords[0].toDouble().takeIf { gps }, coords[1].toDouble().takeIf { gps })
}
