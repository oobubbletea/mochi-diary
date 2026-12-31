package com.localdiary.android

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.util.Xml
import java.io.DataInputStream
import java.io.File
import java.io.FileInputStream
import org.xmlpull.v1.XmlPullParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal enum class MediaKind(val label: String) { Audio("音频"), Video("视频"), Motion("动态照片") }
internal data class DiaryMedia(val kind: MediaKind, val duration: Long, val offset: Long, val length: Long,
    val title: String, val mime: String) {
    val caption get() = listOf(title.ifBlank { kind.label }, mediaTime(duration)).joinToString(" · ")
}
internal fun mediaTime(ms: Long) = "%d:%02d".format(ms / 60000, ms / 1000 % 60)

private fun motionLength(xml: String): Long? {
    val parser = Xml.newPullParser()
    parser.setInput(xml.reader())
    var length: Long? = null
    var legacy: Long? = null
    var enabled: String? = null
    while (parser.eventType != XmlPullParser.END_DOCUMENT) {
        if (parser.eventType == XmlPullParser.START_TAG) {
            val camera = "http://ns.google.com/photos/1.0/camera/"
            val item = "http://ns.google.com/photos/1.0/container/item/"
            parser.getAttributeValue(camera, "MotionPhoto")?.let { enabled = it }
            parser.getAttributeValue(camera, "MicroVideoOffset")?.let { legacy = it.toLongOrNull() }
            if (parser.getAttributeValue(item, "Semantic") == "MotionPhoto")
                length = parser.getAttributeValue(item, "Length")?.toLongOrNull()
        }
        parser.next()
    }
    return if (enabled != null && enabled != "1") null else length ?: legacy
}

private fun jpegMotionLength(file: File): Long? {
    DataInputStream(file.inputStream().buffered()).use { input ->
        if (input.readUnsignedShort() != 0xffd8) return null
        while (input.readUnsignedByte() == 255) {
            var marker = input.readUnsignedByte()
            while (marker == 255) marker = input.readUnsignedByte()
            if (marker == 0xda || marker == 0xd9) break
            val size = input.readUnsignedShort() - 2
            if (size < 0) break
            if (marker == 0xe1) {
                val bytes = ByteArray(size)
                input.readFully(bytes)
                val packet = bytes.toString(Charsets.UTF_8)
                if (packet.startsWith("http://ns.adobe.com/xap/1.0/")) {
                    motionLength(packet.substringAfter(0.toChar()))?.let { return it }
                }
            } else if (input.skipBytes(size) != size) break
        }
    }
    return null
}

internal fun inspectMedia(file: File): DiaryMedia? = runCatching {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, bounds)
    val motion = if (bounds.outWidth > 0) {
        if (bounds.outMimeType != "image/jpeg") return null
        jpegMotionLength(file)?.takeIf { it in 1 until file.length() } ?: return null
    } else null
    val length = motion ?: file.length()
    val offset = file.length() - length
    val reader = MediaMetadataRetriever()
    try {
        FileInputStream(file).use { reader.setDataSource(it.fd, offset, length) }
        val video = reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO) == "yes"
        val audio = reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes"
        val kind = when {
            motion != null && video -> MediaKind.Motion
            motion != null -> return null
            video -> MediaKind.Video
            audio -> MediaKind.Audio
            else -> return null
        }
        DiaryMedia(kind, reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0,
            offset, length, reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE).orEmpty(),
            reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE).orEmpty())
    } finally { reader.release() }
}.getOrNull()

internal suspend fun videoCover(file: File, max: Int): Bitmap? = withContext(Dispatchers.IO) {
    runCatching {
        if (max <= 0) return@runCatching null
        if (android.os.Build.VERSION.SDK_INT < 27) {
            // Android 8.0 cannot decode a frame directly at the requested size.
            @Suppress("DEPRECATION")
            val thumb = android.media.ThumbnailUtils.createVideoThumbnail(
                file.path, android.provider.MediaStore.Video.Thumbnails.MINI_KIND
            ) ?: return@runCatching null
            val edge = maxOf(thumb.width, thumb.height)
            if (edge <= max) return@runCatching thumb
            val scale = max.toFloat() / edge
            return@runCatching try {
                Bitmap.createScaledBitmap(thumb, (thumb.width * scale).toInt().coerceAtLeast(1),
                    (thumb.height * scale).toInt().coerceAtLeast(1), true)
            } finally {
                thumb.recycle()
            }
        }
        scaledVideoCover(max) { setDataSource(file.path) }
    }.getOrNull()
}

@androidx.annotation.RequiresApi(27)
internal fun scaledVideoCover(max: Int, load: MediaMetadataRetriever.() -> Unit): Bitmap? =
    runCatching {
        val reader = MediaMetadataRetriever()
        try {
            reader.load()
            val w = reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: return@runCatching null
            val h = reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: return@runCatching null
            if (w <= 0 || h <= 0) return@runCatching null
            val scale = minOf(1f, max.toFloat() / maxOf(w, h))
            reader.getScaledFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                (w * scale).toInt().coerceAtLeast(1), (h * scale).toInt().coerceAtLeast(1))
        } finally { reader.release() }
    }.getOrNull()
