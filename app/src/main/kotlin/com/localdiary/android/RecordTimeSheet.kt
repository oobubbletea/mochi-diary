package com.localdiary.android

import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZonedDateTime

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RecordTimeSheet(initial: ZonedDateTime, onDismiss: () -> Unit, onApply: (ZonedDateTime) -> Unit) {
    var selectedDay by rememberSaveable { mutableLongStateOf(initial.toLocalDate().toEpochDay()) }
    var visibleMonth by rememberSaveable { mutableStateOf(YearMonth.from(initial).toString()) }
    var hour by rememberSaveable { mutableStateOf(initial.hour.toString().padStart(2,'0')) }
    var minute by rememberSaveable { mutableStateOf(initial.minute.toString().padStart(2,'0')) }
    var choosingMonth by rememberSaveable { mutableStateOf(false) }
    val month = YearMonth.parse(visibleMonth)
    val date = LocalDate.ofEpochDay(selectedDay)
    val today = LocalDate.now(initial.zone)
    if (choosingMonth) {
        YearMonthPicker(month, onDismiss = { choosingMonth = false }, onApply = {
            visibleMonth = it.toString()
            choosingMonth = false
        })
        return
    }
    JournalBottomSheet(onDismiss) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 22.dp, end = 22.dp, bottom = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onDismiss) { JournalIcon(JournalIcons.Close, "取消", Modifier.size(18.dp)) }
                Text("记录时间", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                ConfirmAction("完成", enabled = hour.toIntOrNull() in 0..23 && minute.toIntOrNull() in 0..59, onClick = {
                    onApply(ZonedDateTime.ofLocal(date.atTime(hour.toInt(), minute.toInt()), initial.zone, initial.offset))
                })
            }
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                MonthHeading("${month.year} 年 ${month.monthValue} 月", "选择年月", MaterialTheme.typography.titleMedium) {
                    choosingMonth = true
                }
                CalendarArrow(false, "上个月") { visibleMonth = month.minusMonths(1).toString() }
                CalendarArrow(true, "下个月") { visibleMonth = month.plusMonths(1).toString() }
            }
            CalendarDays(month, date, today) { selectedDay = it.toEpochDay() }
            HorizontalDivider(Modifier.padding(vertical = 12.dp), color = Hairline)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Column(Modifier.weight(1f)) {
                    Text("时刻", style = MaterialTheme.typography.titleSmall)
                    Text("${date.year}年${date.monthValue}月${date.dayOfMonth}日", style = MaterialTheme.typography.bodySmall, color = SecondaryInk)
                }
                TimePart("小时", hour, 24) { hour = it }
                Text(":", color = SecondaryInk)
                TimePart("分钟", minute, 60) { minute = it }
            }
        }
    }
}

@Composable
internal fun CalendarDays(month: YearMonth, date: LocalDate, today: LocalDate,
    markedDays: Set<LocalDate> = emptySet(), earliest: LocalDate? = null, latest: LocalDate? = null, onSelect: (LocalDate) -> Unit) {
    Row {
        "一二三四五六日".forEach { day ->
            Box(Modifier.weight(1f).height(30.dp), contentAlignment = Alignment.Center) {
                Text(day.toString(), color = SecondaryInk, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
    val offset = month.atDay(1).dayOfWeek.value - 1
    repeat((offset + month.lengthOfMonth() + 6) / 7) { week ->
        Row {
            repeat(7) { col ->
                val number = week * 7 + col - offset + 1
                if (number !in 1..month.lengthOfMonth()) Spacer(Modifier.weight(1f))
                else {
                    val day = month.atDay(number)
                    val enabled = (earliest == null || day >= earliest) && (latest == null || day <= latest)
                    val active = enabled && day == date
                    val marked = day in markedDays
                    val label="${day.year}年${day.monthValue}月${number}日" + if (marked) "，有记录" else ""
                    val action=if(enabled) Modifier.selectable(active,
                        interactionSource=remember{androidx.compose.foundation.interaction.MutableInteractionSource()},
                        indication=null,role = Role.RadioButton) { onSelect(day) }.semantics { contentDescription=label }
                    else Modifier.clearAndSetSemantics { contentDescription=label; disabled() }
                    Box(Modifier.weight(1f).heightIn(min = if (markedDays.isEmpty()) 42.dp else 48.dp).then(action),
                        contentAlignment = Alignment.Center) {
                        if (enabled) CalendarDayNumber(number, active, day == today)
                        else Text(number.toString(), style=MaterialTheme.typography.bodyMedium, color=SecondaryInk.copy(alpha=.38f))
                        if (marked) Spacer(Modifier.align(Alignment.BottomCenter).padding(bottom = 3.dp)
                            .size(4.dp).background(Clay, CircleShape))
                    }
                }
            }
        }
    }
}

@Composable
private fun TimePart(label: String, value: String, count: Int, onSelect: (String) -> Unit) {
    val valid = value.toIntOrNull() in 0 until count
    var field by remember { mutableStateOf(TextFieldValue(value)) }
    BasicTextField(field, { next ->
        if (next.text.length <= 2 && next.text.all { it in '0'..'9' }) {
            field = next
            onSelect(next.text)
        }
    }, Modifier.width(56.dp).onFocusChanged {
        if (it.isFocused) field = field.copy(selection = TextRange(0, field.text.length))
    }.semantics { contentDescription = label }.background(QuietSurface, RoundedCornerShape(12.dp)).padding(vertical = 12.dp),
        singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number),
        textStyle=MaterialTheme.typography.titleMedium.copy(textAlign=TextAlign.Center,
            color=if(valid || value.isEmpty()) Ink else MaterialTheme.colorScheme.error))
}
