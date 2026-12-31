package com.localdiary.android

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate

// The saved cursor belongs to the original day. A sparse filter can show a
// neighbouring day without moving that cursor when the filter is cleared.
internal fun playbackStep(dates: List<LocalDate>, epochDay: Long?): Int {
    if (epochDay == null || dates.isEmpty()) return -1
    val match = dates.binarySearch(LocalDate.ofEpochDay(epochDay))
    return if (match >= 0) match else (-match - 2).coerceAtLeast(0)
}

@Composable
internal fun MapFilters(filter: MapKind?, select: (MapKind?) -> Unit) {
    val options = listOf(null) + MapKind.entries
    BoxWithConstraints(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        // Give the three-character label its share before it starts wrapping.
        val fits = with(LocalDensity.current) { maxWidth >= 13.sp.toDp() * 12 + 24.dp }
        if (fits) JournalSegments(options, filter, { it?.label ?: "全部" }, onChoice = select)
        else Row(Modifier.fillMaxWidth().background(QuietSurface, CircleShape).selectableGroup().padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            options.forEach { kind ->
                val selected = kind == filter
                val label = kind?.label ?: "全部"
                Surface(selected = selected, onClick = { select(kind) }, shape = CircleShape,
                    color = if (selected) CardPaper else Color.Transparent,
                    shadowElevation = if (selected) 1.dp else 0.dp,
                    modifier = Modifier.weight(label.length.toFloat()).heightIn(min = 48.dp)) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(label, style = MaterialTheme.typography.labelLarge,
                            color = if (selected) DateAccent else SecondaryInk,
                            fontWeight = if (selected) FontWeight.SemiBold else null)
                    }
                }
            }
        }
    }
}

@Composable
internal fun MapPlaybackControls(dates: List<LocalDate>, step: Int, places: Int,
                                 playing: Boolean, toggle: () -> Unit, seek: (Int) -> Unit) {
    val last = dates.lastIndex
    val date = dates[step].format(fullDateFormat)
    Surface(color = CardPaper, shape = RoundedCornerShape(20.dp), modifier = Modifier.padding(bottom = 8.dp)) {
        Column(Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
            Row(Modifier.fillMaxWidth().padding(end = 6.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (last > 0) {
                    FilledIconButton(onClick = toggle, colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = Ink, contentColor = CardPaper)) {
                        JournalIcon(if (playing) JournalIcons.Pause else JournalIcons.Play,
                            if (playing) "暂停回放" else "播放足迹", Modifier.size(18.dp))
                    }
                } else JournalIcon(JournalIcons.Clock, null, Modifier.padding(12.dp).size(20.dp))
                FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.SpaceBetween,
                    itemVerticalAlignment = Alignment.CenterVertically) {
                    Text(date, style = MaterialTheme.typography.titleSmall)
                    QuietText("$places 个地点")
                }
            }
            if (last > 0) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton({ seek(step - 1) }, enabled = step > 0) {
                    JournalIcon(JournalIcons.Back, "上一个记录日", Modifier.size(18.dp))
                }
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    Canvas(Modifier.fillMaxWidth().height(38.dp).padding(horizontal = 10.dp)) {
                        val y = size.height / 2
                        val end = Offset(size.width * step / last, y)
                        drawLine(Hairline, Offset(0f, y), Offset(size.width, y), 3.dp.toPx(), StrokeCap.Round)
                        drawLine(Ink, Offset(0f, y), end, 3.dp.toPx(), StrokeCap.Round)
                        val ticks = minOf(12, last)
                        for (i in 0..ticks) {
                            val x = size.width * i / ticks
                            drawCircle(if (x <= end.x) Ink else SecondaryInk.copy(alpha = .5f), 2.dp.toPx(), Offset(x, y))
                        }
                        drawCircle(Ink, 8.dp.toPx(), end)
                        drawCircle(CardPaper, 3.dp.toPx(), end)
                    }
                    Slider(step.toFloat(), { seek((it + .5f).toInt()) },
                        modifier = Modifier.semantics { contentDescription = "记录日"; stateDescription = date },
                        colors = SliderDefaults.colors(thumbColor = Color.Transparent, activeTrackColor = Color.Transparent,
                            inactiveTrackColor = Color.Transparent, activeTickColor = Color.Transparent,
                            inactiveTickColor = Color.Transparent), valueRange = 0f..last.toFloat())
                }
                IconButton({ seek(step + 1) }, enabled = step < last) {
                    JournalIcon(JournalIcons.Forward, "下一个记录日", Modifier.size(18.dp))
                }
            }
        }
    }
}

// The map keeps cumulative pins. The strip only shows the displayed day's
// records, including those beyond the loaded tiles or inside a cluster.
@Composable
internal fun MapDayRecords(records: List<MapRecord>, total: Int, locate: (MapRecord) -> Unit, open: (MapRecord) -> Unit) {
    FlowRow(Modifier.fillMaxWidth(), itemVerticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween) {
        Text("累计 $total 条记录", style = MaterialTheme.typography.titleMedium)
        if (records.size > 1) QuietText("当天 ${records.size} 条")
    }
    BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 6.dp)) {
        val width = if (records.size > 1) maxWidth * .89f else maxWidth
        key(records.first().date, records.first().key) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(records, key = { it.key }) { row ->
                    Surface(Modifier.width(width), color = CardPaper, shape = RoundedCornerShape(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton({ locate(row) }) {
                                JournalIcon(JournalIcons.Pin, "在地图上查看" + row.point.name.ifBlank { row.kind.label },
                                    Modifier.size(19.dp), tint = Color(row.kind.color))
                            }
                            Row(Modifier.weight(1f).clickable(onClickLabel = "打开原文") { open(row) }
                                .heightIn(min = 52.dp).padding(vertical = 6.dp, horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(row.point.name.ifBlank { row.kind.label }, color = SecondaryInk,
                                        style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(row.title, style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                JournalIcon(JournalIcons.Forward, null, Modifier.padding(horizontal = 8.dp).size(16.dp),
                                    tint = SecondaryInk)
                            }
                        }
                    }
                }
            }
        }
    }
}
