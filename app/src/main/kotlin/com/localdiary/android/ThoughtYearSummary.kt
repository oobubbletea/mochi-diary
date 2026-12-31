package com.localdiary.android

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.localdiary.android.data.LocalPhotos
import com.localdiary.android.data.Thought
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

private val thoughtStamp = DateTimeFormatter.ofPattern("M月d日 HH:mm")

@Composable
internal fun ThoughtYearSummary(records: List<Thought>, photos: LocalPhotos, year: Int, header: @Composable () -> Unit, onEdit: (Thought) -> Unit,onDay:((LocalDate)->Unit)?=null) {
    var month by rememberSaveable(year) { mutableStateOf<Int?>(null) }
    var moodId by rememberSaveable(year) { mutableStateOf<String?>(null) }
    val annual = remember(records, year) { records.filter { thoughtTime(it).year == year } }
    val byMonth = remember(annual) { annual.groupBy { thoughtTime(it).monthValue } }
    val byMood = remember(annual) { annual.filter { thoughtMood(it.mood) != null }.groupBy { it.mood } }
    val marked = byMood.values.sumOf { it.size }
    val dailyCounts = remember(annual) { annual.groupingBy { thoughtTime(it).toLocalDate() }.eachCount() }
    if (month != null || moodId != null) {
        val entries = if (month != null) byMonth[month].orEmpty() else byMood[moodId].orEmpty()
        val label = month?.let { "${it}月" } ?: thoughtMood(moodId)?.label.orEmpty()
        SummaryHeading("${year}年 · $label", onBack = { month = null; moodId = null })
        LazyColumn(contentPadding = PaddingValues(horizontal = 22.dp)) {
            items(entries, key = { it.id }) { record ->
                Row(Modifier.fillMaxWidth().clickable { onEdit(record) }.padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(thoughtTime(record).format(thoughtStamp), style = MaterialTheme.typography.bodySmall, color = SecondaryInk)
                            thoughtMood(record.mood)?.let { ThoughtSticker(it, Modifier.size(22.dp)) }
                        }
                        if (record.text.isNotBlank()) Text(record.text, fontFamily = journalSerif, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    record.photos.firstOrNull()?.let { PhotoThumbnail(photos, it, Modifier.size(48.dp).clip(RoundedCornerShape(6.dp))) }
                }
                HorizontalDivider(color = Hairline)
            }
            if (entries.isEmpty()) item { Text("这里还没有碎碎念。", Modifier.padding(vertical = 16.dp)) }
        }
        return
    }
    header()
    SummaryBody {
        RecordCounts(listOf("条碎碎念" to annual.size,"个记录日" to dailyCounts.size))
        Spacer(Modifier.height(4.dp))
        var pickMonth by rememberSaveable(year){mutableIntStateOf(0)}
        ThoughtHeatmap(year, dailyCounts){ if(onDay!=null)pickMonth=it else month=it }
        if(pickMonth>0) {
            JournalFormSheet("${year}年${pickMonth}月 · 碎碎念",{pickMonth=0},actions={}) {
                Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                    HeatCalendar(year,pickMonth,dailyCounts){ day-> pickMonth=0; onDay?.invoke(day) }
                }
            }
        }
        Text("每月记录", style = MaterialTheme.typography.titleMedium)
        val peak = byMonth.values.maxOfOrNull { it.size } ?: 1
        run {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                (1..12).forEach { m ->
                    val count = byMonth[m].orEmpty().size
                    Column(Modifier.weight(1f).clickable(enabled = count > 0) { month = m }
                        .semantics { contentDescription = "${m}月，${count}条" },
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(if(count==0) "" else count.toString(), maxLines=1, style = MaterialTheme.typography.labelSmall, color = SecondaryInk)
                        Box(Modifier.height(40.dp), contentAlignment = Alignment.BottomCenter) {
                            Spacer(Modifier.width(10.dp).height(if (count == 0) 1.dp else (3 + 36f * count / peak).dp)
                                .background(if (count == 0) Hairline else Clay, RoundedCornerShape(3.dp)))
                        }
                        Text(m.toString(), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Text("此刻心情", style = MaterialTheme.typography.titleMedium)
        Text("已标记 ${marked} 条 · 未标记 ${annual.size - marked} 条", style = MaterialTheme.typography.bodySmall, color = SecondaryInk)
        if (marked > 0) {
            thoughtMoods.sortedByDescending { byMood[it.id].orEmpty().size }.filter { it.id in byMood }.forEach { mood ->
                val count = byMood[mood.id].orEmpty().size
                Row(Modifier.fillMaxWidth().clickable { moodId = mood.id }.padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ThoughtSticker(mood, Modifier.size(33.dp), null)
                    Text(mood.label, Modifier.weight(1f))
                    Text("${count} 条 · ${(100.0 * count / marked).roundToInt()}%", style = MaterialTheme.typography.bodySmall, color = SecondaryInk)
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Text("照片回顾", style = MaterialTheme.typography.titleMedium)
        val covers = remember(byMonth) {
            byMonth.toSortedMap().mapNotNull { (m, rows) -> rows.firstOrNull { it.photos.isNotEmpty() }?.let { m to it } }
        }
        if (covers.isEmpty()) Text("这一年还没有带照片的碎碎念。", style = MaterialTheme.typography.bodySmall, color = SecondaryInk)
        else LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(covers, key = { it.first }) { (m, record) ->
                Column(Modifier.clickable { onEdit(record) }) {
                    PhotoThumbnail(photos, record.photos.first(), Modifier.size(94.dp).clip(RoundedCornerShape(8.dp)))
                    Text("${m}月", style = MaterialTheme.typography.bodySmall, color = SecondaryInk)
                }
            }
        }
    }
}
