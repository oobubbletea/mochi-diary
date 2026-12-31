package com.localdiary.android.data

/** Offsets count UTF-16 units, as do the editor's cursor positions. */
internal data class DiaryContent(val body: String, val offsets: List<Int>)

internal fun mergeDiaryTitle(title: String, body: String, offsets: List<Int>): DiaryContent {
    if (title.isBlank()) return DiaryContent(body, offsets)
    // Older Markdown imports kept the same heading in both fields.
    if (body.lineSequence().first() == "# " + title) {
        return DiaryContent(body.drop(2), offsets.map { (it - 2).coerceAtLeast(0) })
    }
    val prefix = if (body.isEmpty()) title else title + "\n"
    return DiaryContent(prefix + body, offsets.map { it + prefix.length })
}

