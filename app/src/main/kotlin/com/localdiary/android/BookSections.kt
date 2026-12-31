package com.localdiary.android

import android.graphics.Bitmap
import android.text.SpannableString
import android.text.Spanned
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.text.style.UnderlineSpan
import com.localdiary.android.data.LocalPhotos
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File

private val bookHeading = Regex("^#{1,6}[ \\t]+(?=\\S)")

// Keep offsets in the original editable run, including CRLFs and blank lines.
// Only diary prose uses Markdown. Quoted messages and comments are literal.
internal data class BookParagraph(val from: Int, val until: Int, val heading: Boolean) {
    fun styled(body: String, styles: List<InkRun>): SpannableString {
        val rich = SpannableString(body.substring(from, until))
        for (run in styles.clipInk(from, until)) {
            fun mark(span: Any) = rich.setSpan(span, run.from, run.until, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            if (run.hue != 0) mark(ForegroundColorSpan(run.argb))
            if (run.bits and 3 != 0) mark(StyleSpan(run.bits and 3))
            if (run.bits and Underlined != 0) mark(UnderlineSpan())
            if (run.bits and Marked != 0) mark(BackgroundColorSpan(0xffffebad.toInt()))
        }
        return rich
    }
}

internal fun bookParagraphs(body: String): Sequence<BookParagraph> = sequence {
    var cursor = 0
    var start = -1
    var end = 0
    for (line in body.lineSequence()) {
        val heading = bookHeading.find(line)
        if (heading != null || line.isBlank()) {
            if (start >= 0) yield(BookParagraph(start, end, false))
            start = -1
            if (heading != null) yield(BookParagraph(cursor + heading.value.length, cursor + line.length, true))
        } else {
            if (start < 0) start = cursor
            end = cursor + line.length
        }
        cursor += line.length
        if (body.getOrNull(cursor) == '\r') cursor++
        if (body.getOrNull(cursor) == '\n') cursor++
    }
    if (start >= 0) yield(BookParagraph(start, end, false))
}

internal data class BookAttachment(val image: Bitmap?, val caption: String?)

private fun LocalPhotos.bookFile(ref: String): File? = try {
    original(ref).takeIf { it.isFile && it.length() > 0 }
} catch (_: IllegalArgumentException) { null }
catch (_: SecurityException) { null }

internal suspend fun LocalPhotos.bookAttachment(ref: String, voice: String?): BookAttachment {
    currentCoroutineContext().ensureActive()
    val file = bookFile(ref)
    val media = file?.let(::inspectMedia)
    val bitmap = when {
        file == null || media?.kind == MediaKind.Audio -> null
        media?.kind == MediaKind.Video -> videoCover(file, 1600)
        else -> decode(ref, 1600)
    }
    val caption = buildList {
        if (media != null) {
            val name = media.title.trim().takeIf { it.isNotEmpty() && it != media.kind.label }
            add(listOfNotNull(media.kind.label, name, mediaTime(media.duration)).joinToString(" · "))
        }
        if (bitmap == null && media?.kind != MediaKind.Audio) {
            add(if (media == null) "附件暂时无法读取" else "封面暂时无法读取")
        }
        if (voice != null) {
            val recording = bookFile(voice)?.let(::inspectMedia)
            add(if (recording?.kind == MediaKind.Audio) "照片配音 · " + mediaTime(recording.duration)
                else "照片配音暂时无法读取")
        }
    }
    return BookAttachment(bitmap, caption.takeIf { it.isNotEmpty() }?.joinToString("\n"))
}

// A reference can occur twice with different recordings. Pair by position,
// including in galleries where pieces() hides the recording attachment.
internal fun DiaryPhotoLayout.bookVoice(index: Int, end: Int = photos.size): String? =
    if (index + 1 < end && runs[index + 1] == DiaryPhotoLayout.voiceMarker) photos[index + 1] else null
