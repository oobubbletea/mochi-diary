package com.localdiary.android

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import com.localdiary.android.data.Visit
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal enum class VisitFilter(val label: String) {
    All("全部"), Body("日常"), Clinic("就医"), Reports("有附件")
}

internal data class VisitHit(val visit: Visit, val context: String? = null,
    val logDay: Long? = null, val showInitialTemperature: Boolean = true) {
    val displayDay get() = logDay ?: visit.day
    val title get() = if (showInitialTemperature || visit.temperatureTenths==null) visit.healthSummary
        else visit.note.ifBlank { visit.result.ifBlank { "身体情况" } }
}

// A split query such as "1月 31日" must describe a single day in the span.
private fun List<DateTerm>.combinedDate(): DateTerm? {
    if (size <= 1) return firstOrNull()
    val date = DateTerm(firstNotNullOfOrNull { it.year }, firstNotNullOfOrNull { it.month },
        firstNotNullOfOrNull { it.day })
    return date.takeIf {
        all { term ->
            (term.year == null || term.year == date.year) &&
                (term.month == null || term.month == date.month) &&
                (term.day == null || term.day == date.day)
        }
    }
}

// Match any day in an inclusive span, including a month or year boundary.
private fun DateTerm.overlaps(start:LocalDate,endDay:Long?):Boolean {
    if(matches(start)) return true
    val end=endDay?.let(LocalDate::ofEpochDay) ?: return false
    if(month!=null && month !in 1..12 || day!=null && day !in 1..31) return false
    if(year!=null && year !in start.year..end.year) return false
    // Even around a non-leap century the next February 29 is at most eight years away.
    val years=if(year!=null) year..year else start.year..minOf(start.year+8,end.year)
    val months=if(month!=null) month..month else 1..12
    for(y in years) for(m in months) {
        val candidate=java.time.YearMonth.of(y,m)
        if(day==null) {
            if(candidate.atDay(1)<=end && candidate.atEndOfMonth()>=start) return true
        } else if(candidate.isValidDay(day) && candidate.atDay(day) in start..end) return true
    }
    return false
}

// This index lives only inside the health screen. Never search a file path or
// read report contents. A name is searchable only while its attachment exists.
internal fun visitHits(rows: List<Visit>, filter: VisitFilter, terms: Map<String,DateTerm?>,
    today:LocalDate=LocalDate.now()): List<VisitHit> {
    val dates = terms.values.filterNotNull()
    val requested = dates.combinedDate()
    // Prefer the requested reading over the latest log that merely has a temperature.
    val keywords = terms.entries.sortedBy { it.key == "体温" }
    return rows.mapNotNull { visit ->
        when (filter) {
            VisitFilter.Body -> if (!visit.selfRecorded) return@mapNotNull null
            VisitFilter.Clinic -> if (visit.selfRecorded) return@mapNotNull null
            VisitFilter.Reports -> if (visit.reports.isEmpty()) return@mapNotNull null
            VisitFilter.All -> Unit
        }
        if (terms.isEmpty()) return@mapNotNull VisitHit(visit)
        val date = LocalDate.ofEpochDay(visit.day)
        // The reading on the parent belongs to its first day, not the entire span.
        val firstDay = dates.isEmpty() || requested?.matches(date)==true
        val visible = listOf(VisitHit(visit,showInitialTemperature=firstDay).title,visit.hospital,visit.department,
            if (visit.ongoing) "持续中" else "",
            if (visit.selfRecorded) "身体情况" else "就医",
            if (visit.reports.isEmpty()) "" else if (visit.selfRecorded) "附件" else "检查报告",
            visit.temperatureLabel?.takeIf { firstDay }?.let { "体温 $it" }.orEmpty())
        val dateMatches = requested?.overlaps(date,visit.through(today).takeIf { it>visit.day }) == true
        val logs=visit.daily.mapNotNull { item ->
            val on=LocalDate.ofEpochDay(item.day)
            if (dates.isNotEmpty() && requested?.matches(on) != true) null
            else item.day to listOfNotNull(on.compactDate(), item.symptoms.takeIf { it.isNotBlank() },
                item.temperatureTenths?.let { "体温 ${it.temperatureText()} ℃" },
                item.care.takeIf { it.isNotBlank() }).joinToString(" · ")
        }
        val hidden = visit.checks + visit.result + visit.reportRows().map { it.name }
        var context: String? = null
        var logDay: Long? = null
        for ((word, day) in keywords) {
            if ((day != null && dateMatches) || visible.any { it.contains(word,true) }) continue
            val log = logs.firstOrNull { it.second.contains(word,true) }
            val hit = log?.second ?: hidden.firstOrNull { it.contains(word,true) } ?: return@mapNotNull null
            if (context == null) {
                context = hit.searchExcerpt(listOf(word))
                logDay = log?.first
            }
        }
        if (context==null && dates.isNotEmpty()) logs.firstOrNull()?.let {
            logDay=it.first
            context=it.second.searchExcerpt(emptyList(),limit=100)
        }
        VisitHit(visit,context,logDay,firstDay && (logDay==null || logDay==visit.day))
    }
}

@Composable internal fun rememberVisitHits(rows: List<Visit>?, filter: VisitFilter,
    terms: Map<String,DateTerm?>,today:LocalDate): List<VisitHit>? {
    if (rows==null) return null
    if (terms.isEmpty() && filter==VisitFilter.All) return remember(rows) { rows.map(::VisitHit) }
    var matches by remember(rows,filter,terms,today) { mutableStateOf<List<VisitHit>?>(null) }
    LaunchedEffect(rows,filter,terms,today) {
        matches = withContext(Dispatchers.Default) { visitHits(rows,filter,terms,today) }
    }
    return matches
}

@Composable internal fun VisitSearchBar(query: String, change: (String) -> Unit, focus: Boolean,
    filter: VisitFilter, choose: (VisitFilter) -> Unit) {
    val keyboard = LocalFocusManager.current
    CompositionLocalProvider(LocalSaveableStateRegistry provides null) {
        JournalSearch(query,change,"症状、医院、报告名或日期",horizontalPadding=16.dp,autoFocus=focus,
            onSearch={ keyboard.clearFocus() })
    }
    JournalSegments(VisitFilter.entries,filter,{it.label},Modifier.padding(horizontal=16.dp,vertical=10.dp)) {
        keyboard.clearFocus()
        choose(it)
    }
}
