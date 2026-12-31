package com.localdiary.android

import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import com.localdiary.android.data.Keepsake
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

// Search only what was collected, never an entire linked diary or another
// keepsake (the same table also contains letters that may still be sealed).
internal fun Keepsake.matchesCollection(terms: Map<String,DateTerm?>): Boolean {
    if (kind!="topic" && kind!="favorite" && kind!="wish") return false
    if (terms.isEmpty()) return true
    val created = localDay(createdAt)
    val completed = wishDay()
    val text = if (kind=="favorite") note.diaryPreview() else note
    return terms.all { (word, date) ->
        date?.matches(created)==true || (completed!=null && date?.matches(completed)==true) ||
            title.contains(word,true) || text.contains(word,true)
    }
}

@Composable
internal fun rememberCollectionResults(rows: List<Keepsake>, terms: Map<String,DateTerm?>): List<Keepsake>? {
    if (terms.isEmpty()) return rows
    var results by remember(rows,terms) { mutableStateOf<List<Keepsake>?>(null) }
    LaunchedEffect(rows,terms) {
        results = withContext(Dispatchers.Default) {
            rows.filter {
                ensureActive()
                it.matchesCollection(terms)
            }
        }
    }
    return results
}

@Composable
internal fun CollectionSearchBar(kind: String, query: String, focus: Boolean, change: (String)->Unit) {
    val keyboard = LocalFocusManager.current
    val hint = when (kind) {
        "wish" -> "小事、备注或日期"
        "topic" -> "专题名称、备注或日期"
        else -> "收藏内容或日期"
    }
    CompositionLocalProvider(LocalSaveableStateRegistry provides null) {
        JournalSearch(query,change,hint,horizontalPadding=16.dp,autoFocus=focus,
            onSearch={ keyboard.clearFocus() })
    }
}
