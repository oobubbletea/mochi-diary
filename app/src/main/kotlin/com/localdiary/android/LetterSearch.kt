package com.localdiary.android

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.localdiary.android.data.Keepsake
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class LetterFocus(val id: String, val words: List<String>)
internal data class LetterHit(val letter: Keepsake, val message: Keepsake, val date: LocalDate, val words: List<String>)

internal fun letterHits(rows: List<Keepsake>, today: LocalDate, terms: Map<String, DateTerm?>): List<LetterHit> {
    // A reply's title is its parent ID. Only look at its text after the parent passes
    // the delivery check, even when a restore left orphaned or premature replies.
    val delivered = rows.filter { it.canOpen(today) }.associateBy { it.id }
    val replies = if (terms.isEmpty()) emptyMap() else rows.asSequence()
        .filter { it.kind == "reply" && it.title in delivered }.groupBy { it.title }
    val words = terms.keys.toList()
    return buildList {
        for (letter in delivered.values) {
            val arrival = LocalDate.ofEpochDay(requireNotNull(letter.epochDay))
            val sent = localDay(letter.createdAt)
            val missing = terms.filterNot { (word, date) ->
                date?.matches(arrival) == true || date?.matches(sent) == true ||
                    letter.title.contains(word, true) || letter.note.contains(word, true)
            }
            if (missing.isEmpty()) add(LetterHit(letter, letter, arrival, words))
            val thread = replies[letter.id] ?: continue
            // Prefer the part of the query specific to the reply, even if its first
            // paragraph repeats a word from the title.
            val replyWords = if (missing.isEmpty()) words else missing.keys.toList()
            for (reply in thread) {
                val day = localDay(reply.createdAt)
                fun matches(term: Map.Entry<String, DateTerm?>) =
                    term.value?.matches(day) == true || reply.note.contains(term.key, true)
                // A title can narrow a reply search. Never combine two different replies,
                // or expand a title-only match into every reply in the thread.
                val found = if (missing.isEmpty()) terms.any(::matches) else missing.all(::matches)
                if (found) add(LetterHit(letter, reply, day, replyWords))
            }
        }
    }.sortedWith(compareByDescending<LetterHit> { it.date }.thenByDescending { it.message.createdAt })
}

@Composable internal fun LetterSearch(rows: List<Keepsake>, today: LocalDate, query: String,
    change: (String) -> Unit, open: (String, LetterFocus?) -> Unit) {
    val keyboard = LocalFocusManager.current
    // Keep the text field's own state out of the activity's saved instance state too.
    CompositionLocalProvider(LocalSaveableStateRegistry provides null) {
        JournalSearch(query, change, "标题、正文、回信或日期", horizontalPadding=16.dp,
            onSearch={ keyboard.clearFocus() })
    }
    val terms = remember(query) { recordSearchTerms(query) }
    val words = remember(terms) { terms.keys.toList() }
    val scroll = remember(terms) { LazyListState() }
    // Invalidate the old results synchronously on a clock change. A previous search
    // finishing on a worker thread can only update its own discarded state.
    var matches by remember(rows, today, terms) { mutableStateOf<List<LetterHit>?>(null) }
    LaunchedEffect(rows, today, terms) {
        matches = withContext(Dispatchers.Default) { letterHits(rows, today, terms) }
    }
    val hits = matches ?: return
    LazyColumn(Modifier.fillMaxSize(), state=scroll,
        contentPadding=PaddingValues(start=22.dp, end=22.dp, bottom=36.dp)) {
        if (hits.isEmpty()) item {
            EmptyMessage(if (terms.isEmpty()) "还没有已送达的信" else "没有找到信件")
        }
        collectionTimeline(hits, { it.message.id }, { it.date }) { hit ->
            val reply = hit.message.kind == "reply"
            Row(Modifier.fillMaxWidth().heightIn(min=48.dp)
                .clickable(onClickLabel=if (reply) "读这封回信" else "读这封信") {
                    open(hit.letter.id, if (words.isEmpty()) null else LetterFocus(hit.message.id, hit.words))
                }, verticalAlignment=Alignment.CenterVertically, horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f), verticalArrangement=Arrangement.spacedBy(5.dp)) {
                    Row(verticalAlignment=Alignment.CenterVertically, horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        if (reply) Text("回信", style=MaterialTheme.typography.labelMedium, color=DateAccent)
                        Text(highlightMatches(hit.letter.title.searchExcerpt(words), words),
                            fontFamily=journalSerif, style=MaterialTheme.typography.bodyLarge,
                            maxLines=2, overflow=TextOverflow.Ellipsis)
                    }
                    if (!reply) Text(localDay(hit.letter.createdAt).format(fullDateFormat)+" 寄出",
                        style=MaterialTheme.typography.bodySmall, color=SecondaryInk)
                    if (words.isNotEmpty() && hit.message.note.isNotBlank())
                        Text(highlightMatches(hit.message.note.searchExcerpt(hit.words), hit.words),
                            fontFamily=journalSerif, style=MaterialTheme.typography.bodyMedium,
                            maxLines=3, overflow=TextOverflow.Ellipsis)
                }
                JournalIcon(JournalIcons.Forward, null, Modifier.size(16.dp), tint=SecondaryInk)
            }
        }
    }
}

// Limit the full-length reader to one mark even if a common word occurs thousands of times.
internal fun letterHighlight(text: String, words: List<String>): AnnotatedString {
    val match = words.asSequence().mapNotNull { word ->
        val start = text.indexOf(word, ignoreCase=true)
        if (start < 0) null else start until start + word.length
    }.minByOrNull { it.first } ?: return AnnotatedString(text)
    return buildAnnotatedString {
        append(text)
        addStyle(SpanStyle(fontWeight=FontWeight.Bold, background=DateWash), match.first, match.last+1)
    }
}

// A reply can be taller than the viewport. Bring the matching line into view, with
// a little context, instead of asking the scroll container to fit the whole reply.
@Composable internal fun LetterPassage(message: Keepsake, focus: LetterFocus?) {
    val style = MaterialTheme.typography.bodyLarge
    if (focus == null || focus.id != message.id) {
        Text(message.note, fontFamily=journalSerif, style=style)
        return
    }
    val text = remember(message.note, focus, appearance) { letterHighlight(message.note, focus.words) }
    val offset = text.spanStyles.firstOrNull()?.start
    val anchor = remember { BringIntoViewRequester() }
    var line by remember(text) { mutableStateOf<Rect?>(null) }
    Text(text, Modifier.bringIntoViewRequester(anchor), fontFamily=journalSerif, style=style,
        onTextLayout={ layout ->
            if (offset != null || message.kind == "reply") {
                val at = layout.getLineForOffset(offset ?: 0)
                line = Rect(0f, layout.getLineTop((at-1).coerceAtLeast(0)), 1f,
                    layout.getLineBottom((at+2).coerceAtMost(layout.lineCount-1)))
            }
        })
    val target = line ?: return
    LaunchedEffect(anchor, target) {
        withFrameNanos {}
        anchor.bringIntoView(target)
    }
}
