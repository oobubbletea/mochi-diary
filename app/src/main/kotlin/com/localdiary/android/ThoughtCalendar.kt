package com.localdiary.android

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.YearMonth

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ThoughtCalendarSheet(selected: LocalDate, markedDays: Set<LocalDate>,
    dismiss: () -> Unit, title:String="选择日期",clear:(()->Unit)?=null,
    earliest: LocalDate? = null, shortcuts: (@Composable () -> Unit)? = null, latest: LocalDate? = null,
    select: (LocalDate) -> Unit) {
    val today = currentJournalDay()
    var visibleMonth by rememberSaveable { mutableStateOf(YearMonth.from(selected).toString()) }
    val firstMonth = earliest?.let { YearMonth.from(it) }
    val lastMonth = latest?.let { YearMonth.from(it) }
    val month = YearMonth.parse(visibleMonth).coerceIn(firstMonth, lastMonth)
    var choosingMonth by rememberSaveable { mutableStateOf(false) }
    if (choosingMonth) {
        YearMonthPicker(month, onDismiss = { choosingMonth = false }, earliest = firstMonth, latest = lastMonth, onApply = {
            visibleMonth = it.toString()
            choosingMonth = false
        })
        return
    }
    PanelSheet(title,dismiss,actions={
        if(clear!=null)TextButton(clear){Text("清除")}
        if (earliest != null && today < earliest) {
            if (earliest==today.plusDays(1)) TextButton({select(earliest)}){Text("明天")}
        }
        else if (latest == null || today <= latest) TextButton({select(today)}){Text("今天")}
    }) {
        shortcuts?.invoke()
        PanelCard {
          Column(Modifier.fillMaxWidth().padding(start=12.dp,end=12.dp,top=6.dp,bottom=14.dp)) {
            Row(Modifier.padding(start=8.dp),verticalAlignment = Alignment.CenterVertically) {
                MonthHeading("${month.year}年${month.monthValue}月", "选择年月", MaterialTheme.typography.titleMedium) {
                    choosingMonth = true
                }
                CalendarArrow(false, "上个月", month != firstMonth) { visibleMonth = month.minusMonths(1).toString() }
                CalendarArrow(true, "下个月", month != lastMonth) { visibleMonth = month.plusMonths(1).toString() }
            }
            CalendarDays(month, selected, today, markedDays, earliest, latest, select)
          }
        }
    }
}
