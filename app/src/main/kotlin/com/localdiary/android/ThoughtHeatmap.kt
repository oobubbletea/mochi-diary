package com.localdiary.android

import androidx.compose.foundation.clickable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.ln

private val softSage = Color(0xFFC9D9D3)
private val deepSage = Color(0xFF46695E)

private fun heatColor(count: Int, peak: Int): Color = when {
    count == 0 -> Color.White
    peak == 1 -> softSage
    else -> lerp(softSage, deepSage, (ln(count.toDouble()) / ln(peak.toDouble())).toFloat())
}

@Composable
internal fun ThoughtHeatmap(year: Int, counts: Map<LocalDate, Int>,openMonth:(Int)->Unit={}) {
    val peak = counts.values.maxOrNull() ?: 0
    val labelWidth = 34.dp
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text("全年热力图", style = MaterialTheme.typography.titleMedium)
        Row(Modifier.fillMaxWidth().padding(start = labelWidth), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("1 日", style = MaterialTheme.typography.labelSmall, color = SecondaryInk)
            Text("31 日", style = MaterialTheme.typography.labelSmall, color = SecondaryInk)
        }
        for (month in 1..12) {
            val days = remember(year, month, counts) {
                val ym = YearMonth.of(year, month)
                (1..ym.lengthOfMonth()).map { counts[ym.atDay(it)] ?: 0 }
            }
            Row(Modifier.fillMaxWidth().clickable(enabled=days.any{it>0}){openMonth(month)}.heightIn(min=22.dp),verticalAlignment = Alignment.CenterVertically) {
                Text("${month}月", Modifier.width(labelWidth), style = MaterialTheme.typography.labelSmall, color = SecondaryInk)
                val description = remember(days, month) {
                    val dates = days.mapIndexedNotNull { i, n -> if (n > 0) "${i + 1}日${n}条" else null }
                    "${month}月，" + dates.joinToString("，").ifEmpty { "没有记录" }
                }
                Canvas(Modifier.weight(1f).height(13.dp).semantics { contentDescription = description }) {
                    val slot = size.width / 31
                    val side = minOf(slot * .85f, size.height)
                    val radius = CornerRadius(side * .2f)
                    days.forEachIndexed { i, n ->
                        val pos = Offset(slot * (i + .5f) - side / 2, (size.height - side) / 2)
                        drawRoundRect(if (n == 0) Hairline else heatColor(n, peak), pos, Size(side, side), radius)
                        if (n == 0) {
                            val edge = minOf(.6.dp.toPx(), side * .1f)
                            drawRoundRect(Color.White, pos + Offset(edge, edge), Size(side - 2 * edge, side - 2 * edge),
                                CornerRadius((radius.x - edge).coerceAtLeast(0f)))
                        }
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Text("0 条", style = MaterialTheme.typography.labelSmall, color = SecondaryInk)
            val shape = RoundedCornerShape(2.dp)
            Spacer(Modifier.size(9.dp).background(Color.White, shape).border(.6.dp, Hairline, shape))
            if (peak > 0) {
                val levels = listOf(1, peak / 4, peak / 2, peak).filter { it > 0 }.distinct().sorted()
                for (n in levels) Spacer(Modifier.size(9.dp).background(heatColor(n, peak), shape))
                Text("最多 ${peak} 条 / 天", style = MaterialTheme.typography.labelSmall, color = SecondaryInk)
            }
        }
    }
}

@Composable private fun HeatWeek(first:Int,month:YearMonth,counts:Map<LocalDate,Int>,peak:Int,onSelect:(LocalDate)->Unit) {
    Row(Modifier.fillMaxWidth()) {
        repeat(7){ i ->
            val n=first+i
            val day=n.takeIf { it in 1..month.lengthOfMonth() }?.let(month::atDay)
            val count=counts[day]?:0
            val color=heatColor(count,peak)
            Box(Modifier.weight(1f).height(50.dp).clickable(enabled=count>0){day?.let(onSelect)},contentAlignment=Alignment.Center){
                if(day!=null)Column(horizontalAlignment=Alignment.CenterHorizontally){
                    Box(Modifier.size(30.dp).background(color,androidx.compose.foundation.shape.CircleShape),contentAlignment=Alignment.Center) {
                        Text(n.toString(),color=if(count==0) SecondaryInk.copy(alpha=.5f) else if(color.green<.62f)Color.White else Ink)
                    }
                    Text(if(count==0)"" else "${count}条",style=MaterialTheme.typography.labelSmall,color=SecondaryInk)
                }
            }
        }
    }
}
@Composable internal fun HeatCalendar(year:Int,m:Int,counts:Map<LocalDate,Int>,onSelect:(LocalDate)->Unit){
    val month=YearMonth.of(year,m)
    Row(Modifier.fillMaxWidth()){for(d in "一二三四五六日") Box(Modifier.weight(1f),contentAlignment=Alignment.Center){Text(d.toString(),color=SecondaryInk)}}
    for(first in (2-month.atDay(1).dayOfWeek.value)..month.lengthOfMonth() step 7)
        HeatWeek(first,month,counts,counts.values.maxOrNull()?:1,onSelect)
}
