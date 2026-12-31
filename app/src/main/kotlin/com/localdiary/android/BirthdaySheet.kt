package com.localdiary.android

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.saveable.rememberSaveable
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.Month

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BirthdaySheet(existing: AnnualDay?, close: () -> Unit,
                          save: (AnnualDay) -> Unit, remove: () -> Unit,
                          busy: Boolean = false, error: String? = null, title: String = "我的生日") {
    val today = remember { LocalDate.now() }
    val picker = rememberAnnualPicker(existing,today)
    val birth = picker.value
    val next = remember(birth,today) { birth.nextLabel(today) }
    val ready = !busy && picker.settled
    JournalBottomSheet(close,!busy) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
            .padding(start = 24.dp, end = 24.dp, bottom = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Image(painterResource(R.drawable.occasion_cake), null, Modifier.size(42.dp))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleMedium, color = Ink)
                    if (next != null) Text(next,
                        style = MaterialTheme.typography.bodySmall, color = SecondaryInk)
                }
                ConfirmAction("保存生日", ready) { save(birth) }
            }
            Spacer(Modifier.height(14.dp))
            AnnualCalendarSwitch(picker, busy)
            Spacer(Modifier.height(8.dp))
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (error != null) Text(error,color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.bodySmall)
            AnnualWheels(picker)
            if (existing != null) {
                TextButton(remove,enabled=!busy) { Text("移除生日", color = MaterialTheme.colorScheme.error) }
            }
        }
    }
}

internal class AnnualPicker(
    val value: AnnualDay, val months: LazyListState, val days: LazyListState,
    val dayCount: Int, val rowHeight: Dp, val changeCalendar: (Boolean) -> Unit
) {
    val settled get() = !months.isScrollInProgress && !days.isScrollInProgress
}

@Composable
internal fun rememberAnnualPicker(existing: AnnualDay?, today: LocalDate): AnnualPicker {
    var lunar by rememberSaveable { mutableStateOf(existing?.lunar == true) }
    val months = rememberLazyListState((existing?.month ?: today.monthValue) - 1)
    val density = LocalDensity.current
    val rowHeight = with(density) { maxOf(48.dp, 32.sp.toDp()) }
    val pixels = with(density) { rowHeight.roundToPx() }
    val month by remember(months,pixels) { derivedStateOf { months.centerValue(pixels,12) } }
    val count = if (lunar) 30 else Month.of(month).maxLength()
    // Restore the preferred 31st after scrolling past February, unless the day was edited.
    var preferred by rememberSaveable { mutableIntStateOf(existing?.day ?: today.dayOfMonth) }
    val days = key(count) { rememberLazyListState(preferred.coerceAtMost(count) - 1) }
    val day by remember(days,pixels,count) { derivedStateOf { days.centerValue(pixels,count) } }
    LaunchedEffect(days,day) {
        if (day != preferred.coerceAtMost(count)) preferred = day
    }
    return AnnualPicker(AnnualDay(month,day,lunar), months,days,count,rowHeight) { lunar = it }
}

@Composable
internal fun AnnualCalendarSwitch(picker: AnnualPicker, busy: Boolean) {
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    JournalSwitch(listOf(false,true),picker.value.lunar,Modifier.widthIn(max=128.dp).fillMaxWidth(),
        !busy && picker.settled, { focus.clearFocus(); picker.changeCalendar(it) }, compact=true) { lunar,selected ->
        Text(if (lunar) "农历" else "公历",color=if (selected) DateAccent else SecondaryInk,
            style=if (selected) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium)
    }
}

@Composable
internal fun AnnualWheels(picker: AnnualPicker) {
    val (month,day,lunar) = picker.value
    Box(Modifier.widthIn(max=286.dp).fillMaxWidth(),contentAlignment=Alignment.Center) {
        Spacer(Modifier.fillMaxWidth().height(picker.rowHeight).background(DateWash,RoundedCornerShape(16.dp)))
        Row {
            BirthdayWheel(picker.months,month,12,picker.rowHeight,Modifier.weight(1f)) {
                if (lunar) lunarMonthText(it) else "${it}月"
            }
            BirthdayWheel(picker.days,day,picker.dayCount,picker.rowHeight,Modifier.weight(1f)) {
                if (lunar) lunarDayText(it) else "${it}日"
            }
        }
    }
}

// Two empty rows at each end let the first and last values reach the centre.
private fun LazyListState.centerValue(rowPixels: Int, count: Int): Int =
    (firstVisibleItemIndex + 1 + (firstVisibleItemScrollOffset + rowPixels / 2) / rowPixels).coerceIn(1, count)

@Composable
private fun BirthdayWheel(state: LazyListState, selected: Int, count: Int,
                          rowHeight: Dp, modifier: Modifier, label: (Int) -> String) {
    val scope = rememberCoroutineScope()
    LazyColumn(modifier.height(rowHeight * 5), state = state, flingBehavior = rememberSnapFlingBehavior(state)) {
        items(count + 4) { index ->
            val value = index - 1
            if (value !in 1..count) Spacer(Modifier.height(rowHeight))
            else {
                val active = value == selected
                Box(Modifier.fillMaxWidth().height(rowHeight).clip(RoundedCornerShape(12.dp))
                    .selectable(active, role = Role.RadioButton, onClick = {
                        scope.launch { state.animateScrollToItem(value - 1) }
                    }), contentAlignment = Alignment.Center) {
                    Text(label(value), style = if (active) MaterialTheme.typography.titleLarge else MaterialTheme.typography.bodyLarge,
                        color = if (active) DateAccent else SecondaryInk.copy(alpha = if (kotlin.math.abs(selected-value) == 1) .85f else .55f))
                }
            }
        }
    }
}
