package com.localdiary.android

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.text.TextAutoSize
import java.time.YearMonth

@Composable
internal fun RowScope.MonthHeading(label: String, action: String, style: TextStyle, onClick: () -> Unit) {
    // Measure the adjacent controls first. A long month or a large font must never
    // compress a switch or steal the next-month button's touch target.
    Box(Modifier.weight(1f)) {
        Row(Modifier.clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = action }.heightIn(min = 48.dp).padding(end = 6.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(label, Modifier.weight(1f, fill = false), style = style, color = Ink, maxLines = 1,
                autoSize = TextAutoSize.StepBased(10.sp, style.fontSize, .5.sp))
            JournalIcon(JournalIcons.Chevron, null, Modifier.size(18.dp), tint = SecondaryInk)
        }
    }
}

@Composable
internal fun CalendarArrow(forward: Boolean, label: String, enabled: Boolean = true, onClick: () -> Unit) {
    IconButton(onClick, enabled = enabled) {
        JournalIcon(JournalIcons.Chevron, label, Modifier.size(22.dp).rotate(if (forward) -90f else 90f),
            tint = if (enabled) SecondaryInk else SecondaryInk.copy(alpha = .32f))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun YearMonthPicker(initial: YearMonth, onDismiss: () -> Unit, earliest: YearMonth? = null,
                             latest: YearMonth? = null, onApply: (YearMonth) -> Unit) {
    var year by rememberSaveable { mutableIntStateOf(initial.year) }
    var month by rememberSaveable { mutableIntStateOf(initial.monthValue) }
    var pickingYear by rememberSaveable { mutableStateOf(false) }
    var firstYear by rememberSaveable { mutableIntStateOf(year - Math.floorMod(year, 12)) }
    val minimum = earliest?.takeIf { it.year == year }?.monthValue ?: 1
    val maximum = latest?.takeIf { it.year == year }?.monthValue ?: 12
    val chosenMonth = month.coerceIn(minimum, maximum)
    PanelSheet("选择年月",onDismiss,actions={
        ConfirmAction("完成") { onApply(YearMonth.of(year,chosenMonth)) }
    }) {
        PanelCard {
          Column(Modifier.padding(start=12.dp,end=12.dp,top=6.dp,bottom=14.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
            Row(Modifier.padding(start=8.dp),verticalAlignment=Alignment.CenterVertically) {
                if (pickingYear) Text("${firstYear} – ${firstYear + 11}", modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium, maxLines = 1,
                    autoSize = TextAutoSize.StepBased(10.sp, MaterialTheme.typography.titleMedium.fontSize, .5.sp))
                else MonthHeading("${year} 年", "选择年份", MaterialTheme.typography.titleMedium) {
                    firstYear = year - Math.floorMod(year, 12)
                    pickingYear = true
                }
                CalendarArrow(false, if (pickingYear) "上一组年份" else "上一年",
                    earliest == null || (if (pickingYear) firstYear else year) > earliest.year) {
                    if (pickingYear) firstYear -= 12 else year--
                }
                CalendarArrow(true, if (pickingYear) "下一组年份" else "下一年",
                    latest == null || (if (pickingYear) firstYear + 11 else year) < latest.year) {
                    if (pickingYear) firstYear += 12 else year++
                }
            }
            DateChoiceGrid(if (pickingYear) firstYear until firstYear + 12 else 1..12,
                if (pickingYear) year else chosenMonth, columns = 4,
                minimum = if (pickingYear) earliest?.year else minimum,
                maximum = if (pickingYear) latest?.year else maximum, label = { if (pickingYear) "$it" else "${it}月" }) {
                if (pickingYear) {
                    year = it
                    pickingYear = false
                } else month = it
            }
          }
        }
    }
}

@Composable
internal fun DateChoiceGrid(values: IntRange, selected: Int, columns: Int,
                            label: (Int) -> String, enabled:Boolean=true, minimum:Int?=null,
                            maximum:Int?=null, choose: (Int) -> Unit) {
    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        for (start in values step columns) {
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                repeat(columns) { column ->
                    val value = start + column
                    if (value in values) {
                        val allowed = (minimum == null || value >= minimum) && (maximum == null || value <= maximum)
                        val active = allowed && value == selected
                        Box(Modifier.weight(1f).heightIn(min = 48.dp)
                            .clip(CircleShape).selectable(active, enabled=enabled && allowed, role = Role.RadioButton,
                                onClick = { choose(value) }), contentAlignment = Alignment.Center) {
                            Box(Modifier.widthIn(min=if(columns>4)32.dp else 60.dp).heightIn(min=34.dp)
                                .clip(CircleShape).background(if(active)DateWash else CardPaper)
                                .padding(horizontal=5.dp,vertical=3.dp),contentAlignment=Alignment.Center) {
                                Text(label(value), style = MaterialTheme.typography.bodyMedium,
                                    color = if (active) DateAccent else if (allowed) Ink else SecondaryInk.copy(alpha=.38f))
                            }
                        }
                    } else Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

