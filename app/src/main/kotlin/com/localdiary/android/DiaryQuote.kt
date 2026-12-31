package com.localdiary.android

import java.util.UUID

// The Markdown body carries the quote through drafts and archives. Photo offsets land
// inside its closing delimiter, so even adjacent quotes retain separate galleries.
private val quotePattern = Regex(
    """\n<!-- diary-moment:([a-f0-9-]{36}) -->\n> ((?:次日 )?[0-9]{2}:[0-9]{2}) · (?:碎碎念|吃喝)((?:\n> [^\n]*)*)\n<!-- /diary-moment(?: mood=([a-z]+))?(?: source=([^\s]+))? -->\n"""
)

internal fun String.citesMoment(id:String) = contains(" source=") && quotePattern.findAll(this).any {
    it.groups[5]?.value?.let(android.net.Uri::decode)==id
}

private const val galleryClose = "\n<!-- /diary-gallery -->\n"
private val galleryPattern = Regex("""\n<!-- diary-gallery:([a-f0-9-]{36}) -->\n(?:<!-- diary-voice -->)*\n<!-- /diary-gallery -->\n""")
private val embeddedPhotoBlock = Regex("(?:${quotePattern.pattern})|(?:${galleryPattern.pattern})")

private fun MatchResult.quoteKind() = if (value.lineSequence().drop(2).first().endsWith(" · 吃喝")) "吃喝" else "碎碎念"

private fun MatchResult.quoteText() = groupValues[3].removePrefix("\n").lineSequence()
    .joinToString("\n") { it.removePrefix("> ") }

// Photos split the opening and closing lines across runs. Match the complete
// snapshot, then replace just the URI in the closing line, never the block UUID.
internal fun DiaryPhotoLayout.relinkMomentSources(
    link: (String) -> String,
    onShift: (run: Int, end: Int, delta: Int) -> Unit = { _, _, _ -> }
): DiaryPhotoLayout {
    val raw = body
    if (" source=" !in raw) return this
    val cuts = offsets
    val moved = cuts.toMutableList()
    var run = 0
    var shift = 0
    var changed = false
    val updated = quotePattern.replace(raw) { quote ->
        val source = quote.groups[5] ?: return@replace quote.value
        val prefix = if (quote.quoteKind() == "吃喝") "food/" else "thought/"
        val key = prefix + android.net.Uri.decode(source.value)
        val linked = link(key)
        if (key == linked) return@replace quote.value
        val encoded = android.net.Uri.encode(linked.removePrefix(prefix))
        val start = source.range.first
        val end = source.range.last + 1
        while (run < cuts.size && cuts[run] <= start) {
            moved[run] += shift
            run++
        }
        val delta = encoded.length - source.value.length
        var runDelta = delta
        // Even a cut inside an old URI must stay inside this quote's gallery.
        while (run < cuts.size && cuts[run] < end) {
            val inside = (cuts[run] - start).coerceAtMost(encoded.length)
            moved[run] = start + shift + inside
            runDelta = (encoded.length - inside) - (end - cuts[run])
            run++
        }
        onShift(run, end - (cuts.getOrNull(run - 1) ?: 0), runDelta)
        shift += delta
        changed = true
        quote.value.replaceRange(start - quote.range.first, end - quote.range.first, encoded)
    }
    if (!changed) return this
    for (i in run until moved.size) moved[i] += shift
    return DiaryPhotoLayout.from(updated, photos, moved)
}

internal fun String.diaryPreview() = readableDiaryText(forMentions = false)

internal fun String.diaryMentionText() = readableDiaryText(forMentions = true)

// Empty quotes have a clock in the private timeline. It is metadata, not prose
// the writer selected for the card. Keep any times the writer actually typed.
internal fun String.cardProse() = conversationPattern.replace(this,"\n")
    .readableDiaryText(forMentions=false,showEmptyClock=false).shareableProse().orEmpty()

private fun String.readableDiaryText(forMentions: Boolean, showEmptyClock: Boolean = !forMentions) = quotePattern.replace(galleryPattern.replace(this.replace(DiaryPhotoLayout.voiceMarker,""), "\n")) { match ->
    "\n" + match.quoteText().ifBlank { if (showEmptyClock) match.groupValues[2] + " · " + match.quoteKind() else "" } + "\n"
}.let { prose -> conversationPattern.replace(prose) { chat ->
    val partner = chat.groups[2]?.value
    val scene = chat.groups[3]?.value
    val members=conversationMembers(chat.groupValues[4])
    val heading = listOfNotNull(partner?.takeUnless{forMentions && members.isNotEmpty()}, scene).joinToString("") { "$it\n" }
    val labels=if(forMentions || members.size<2)emptyMap() else members.speakerLabels()
    "\n" + heading + conversationLines(chat.groupValues[4]).joinToString("\n") { if (forMentions) it.text else it.displaySpeaker(labels) + "：" + it.text } + "\n"
} }.trim()

internal sealed interface DiaryPiece {
    val key: String
    data class Prose(val run: Int, val start: Int, val end: Int, override val key: String) : DiaryPiece
    data class Photo(val index: Int, override val key: String) : DiaryPiece
    data class Gallery(val refs: List<String>, val firstRun: Int, val from: Int, val lastRun: Int,
        val until: Int, override val key: String) : DiaryPiece
    data class Conversation(val run: Int, val start: Int, val end: Int, val id: String, val messages: List<ChatLine>, val partnerName: String, val scene: String,val members:List<ChatMember> = emptyList()) : DiaryPiece {
        override val key get() = "chat/" + id
    }
    data class Moment(val clock: String, val text: String, val refs: List<String>, val mood: String?,
        val firstRun: Int, val from: Int, val lastRun: Int, val until: Int, override val key: String, val sourceId: String?, val label: String = "碎碎念") : DiaryPiece
}

internal fun DiaryPhotoLayout.pieces(): List<DiaryPiece> = buildList {
    val raw = body
    val cuts = offsets
    var run = 0
    var runStart = 0
    var cursor = 0
    var previous = "start"
    fun addProse(start: Int,end: Int) {
        val section = runs[run].substring(start,end)
        var at = start
        for (match in conversationPattern.findAll(section)) {
            val messages = conversationLines(match.groupValues[4])
            if (messages.isEmpty()) continue
            val begin = start + match.range.first
            add(DiaryPiece.Prose(run,at,begin,previous))
            at = start + match.range.last + 1
            val chat = DiaryPiece.Conversation(run,begin,at,match.groupValues[1],messages,match.groupValues[2],match.groupValues[3],conversationMembers(match.groupValues[4]))
            add(chat)
            previous = chat.key
        }
        add(DiaryPiece.Prose(run,at,end,previous))
    }
    fun proseUntil(end: Int) {
        while (run < photos.size && cuts[run] <= end) {
            addProse(cursor-runStart,cuts[run]-runStart)
            previous = "photo/" + photos[run]
            add(DiaryPiece.Photo(run, previous))
            if (run+1<photos.size && runs[run+1]==DiaryPhotoLayout.voiceMarker && cuts[run+1]<=end)run++
            cursor = cuts[run++]
            runStart = cursor
        }
        addProse(cursor-runStart,end-runStart)
        cursor = end
    }
    for (match in embeddedPhotoBlock.findAll(raw)) {
        proseUntil(match.range.first)
        val first = run
        val from = cursor-runStart
        val end = match.range.last+1
        while (run < photos.size && cuts[run] < end) runStart = cuts[run++]
        val refs = photos.subList(first, run)
        val galleryId = match.groups[6]?.value
        if (galleryId != null) {
            previous = "gallery/" + galleryId
            add(DiaryPiece.Gallery(refs.filterNot { it in voices.values }, first, from, run, end - runStart, previous))
        } else {
            previous = "moment/" + match.groupValues[1]
            add(DiaryPiece.Moment(match.groupValues[2], match.quoteText(), refs, match.groups[4]?.value,
                first, from, run, end - runStart, previous, match.groups[5]?.value?.let(android.net.Uri::decode), match.quoteKind()))
        }
        cursor = end
    }
    proseUntil(raw.length)
}

internal fun DiaryPhotoLayout.insertGallery(run: Int, position: Int, refs: List<String>): DiaryPhotoLayout {
    require(refs.size >= 2)
    val inserted = insert(run, position, refs)
    val last = run + refs.size
    val opening = "\n<!-- diary-gallery:${UUID.randomUUID()} -->\n"
    return inserted.write(run, inserted.runs[run] + opening).write(last, galleryClose + inserted.runs[last])
}

internal fun DiaryPhotoLayout.unfoldGallery(group: DiaryPiece.Gallery): DiaryPhotoLayout {
    if (group.firstRun == group.lastRun) return write(group.firstRun, runs[group.firstRun].removeRange(group.from, group.until))
    return write(group.firstRun, runs[group.firstRun].take(group.from))
        .write(group.lastRun, runs[group.lastRun].drop(group.until))
}

internal fun DiaryPhotoLayout.insertMoment(run: Int, position: Int, clock: String, text: String,
                                          images: List<String>, id: UUID, mood: String? = null, sourceId: String? = null, food: Boolean = false): DiaryPhotoLayout {
    val value = runs[run]
    var cut = position.coerceIn(0,value.length)
    if (cut in 1 until value.length && value[cut].isLowSurrogate() && value[cut-1].isHighSurrogate()) cut++
    val opening = buildString {
        append("\n<!-- diary-moment:").append(id).append(" -->\n> ").append(clock).append(if (food) " · 吃喝" else " · 碎碎念")
        if (text.isNotEmpty()) text.lineSequence().forEach { append("\n> ").append(it) }
    }
    val moodAttribute = thoughtMood(mood)?.let { " mood=" + it.id }.orEmpty()
    val sourceAttribute = sourceId?.let { " source=" + android.net.Uri.encode(it) }.orEmpty()
    val closing = "\n<!-- /diary-moment" + moodAttribute + sourceAttribute + " -->\n"
    return write(run,value.take(cut)+opening+closing+value.drop(cut)).insert(run,cut+opening.length,images)
}

internal fun DiaryPhotoLayout.removeMoment(moment: DiaryPiece.Moment) = DiaryPhotoLayout(
    runs.take(moment.firstRun) + (runs[moment.firstRun].take(moment.from) + runs[moment.lastRun].drop(moment.until)) +
        runs.drop(moment.lastRun+1),
    photos.take(moment.firstRun) + photos.drop(moment.lastRun)
)

// Move the original Markdown and interleaved photo references together.
internal fun DiaryPhotoLayout.moveBlock(piece: DiaryPiece, targetRun: Int, caret: Int): DiaryPhotoLayout {
    val first: Int
    val last: Int
    val from: Int
    val until: Int
    when (piece) {
        is DiaryPiece.Photo -> {
            first=piece.index;last=first+if(photos[first] in voices)2 else 1;from=runs[first].length;until=0
        }
        is DiaryPiece.Gallery -> {
            first = piece.firstRun; last = piece.lastRun; from = piece.from; until = piece.until
        }
        is DiaryPiece.Moment -> {
            first = piece.firstRun; last = piece.lastRun; from = piece.from; until = piece.until
        }
        is DiaryPiece.Conversation -> {
            first = piece.run; last = piece.run; from = piece.start; until = piece.end
        }
        else -> return this
    }
    val target = runs[targetRun]
    var cut = caret.coerceIn(0, target.length)
    if (cut in 1 until target.length && target[cut].isLowSurrogate() && target[cut - 1].isHighSurrogate()) cut++
    val before = targetRun < first || (targetRun == first && cut < from)
    val after = targetRun > last || (targetRun == last && cut > until)
    if (!before && !after) return this

    val block = (first..last).map { i ->
        runs[i].substring(if (i == first) from else 0, if (i == last) until else runs[i].length)
    }.toMutableList()
    val kept = (runs.take(first) + (runs[first].take(from) + runs[last].drop(until)) + runs.drop(last + 1))
    val at = if (before) targetRun else targetRun - (last - first)
    val offset = if (after && targetRun == last) from + cut - until else cut
    block[0] = kept[at].take(offset) + block.first()
    block[block.lastIndex] = block.last() + kept[at].drop(offset)
    val refs = photos.take(first) + photos.drop(last)
    return DiaryPhotoLayout(kept.take(at) + block + kept.drop(at + 1),
        refs.take(at) + photos.subList(first, last) + refs.drop(at))
}
