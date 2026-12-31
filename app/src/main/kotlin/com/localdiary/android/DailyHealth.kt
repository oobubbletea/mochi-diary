package com.localdiary.android

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.foundation.layout.*
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.sp
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.Duration
import java.time.Instant
import java.time.ZonedDateTime

internal data class DailyHealth(val steps: Int?, val activeKcal: Int?, val sleepMinutes: Int?,val period:Boolean=false)

internal fun periodOverlaps(from:Instant,until:Instant,start:Instant,end:Instant)=
    from<end && until>start && from<until

internal enum class SleepState { Asleep, Awake, Unknown }
internal data class SleepStage(val start: Instant, val end: Instant, val state: SleepState)
internal data class SleepPeriod(val start: Instant, val wake: ZonedDateTime, val stages: List<SleepStage> = emptyList())
private enum class Coverage { Unstaged, Detailed, Asleep, Awake }

internal fun sleepMinutesForWakeDay(day: LocalDate, periods: List<SleepPeriod>): Int? {
    val changes = sortedMapOf<Instant, IntArray>()
    fun mark(start: Instant, end: Instant, kind: Coverage) {
        if (start >= end) return
        changes.getOrPut(start) { IntArray(Coverage.entries.size) }[kind.ordinal]++
        changes.getOrPut(end) { IntArray(Coverage.entries.size) }[kind.ordinal]--
    }
    for (period in periods) {
        if (period.wake.toLocalDate() != day) continue
        val end = period.wake.toInstant()
        mark(period.start, end, if (period.stages.isEmpty()) Coverage.Unstaged else Coverage.Detailed)
        for (stage in period.stages) {
            val kind = when (stage.state) {
                SleepState.Asleep -> Coverage.Asleep
                SleepState.Awake -> Coverage.Awake
                SleepState.Unknown -> continue
            }
            mark(maxOf(period.start, stage.start), minOf(end, stage.end), kind)
        }
    }
    if (changes.isEmpty()) return null
    val active = IntArray(Coverage.entries.size)
    fun has(kind: Coverage) = active[kind.ordinal] > 0
    var previous = changes.firstKey()
    var duration = Duration.ZERO
    var known = false
    for ((time, delta) in changes) {
        val coarseOnly = has(Coverage.Unstaged) && !has(Coverage.Detailed)
        if (has(Coverage.Awake) || has(Coverage.Asleep) || coarseOnly) known = true
        if (!has(Coverage.Awake) && (has(Coverage.Asleep) || coarseOnly)) {
            duration = duration.plus(Duration.between(previous, time))
        }
        for (i in active.indices) active[i] += delta[i]
        previous = time
    }
    return if (known) duration.toMinutes().toInt() else null
}

@Composable
internal fun DailyDateHeader(dateLabel: String, health: DailyHealth?, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier) {
        val compact = maxWidth.value / LocalDensity.current.fontScale < 330
        FlowRow(horizontalArrangement = Arrangement.spacedBy(if (compact) 3.dp else 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            Text(dateLabel, style = MaterialTheme.typography.titleSmall, color = Ink)
            if (health != null) {
                if(health.period) androidx.compose.foundation.Canvas(Modifier.size(14.dp)
                    .clearAndSetSemantics { contentDescription="有经期记录" }) {
                    val u=size.width/16f
                    drawPath(androidx.compose.ui.graphics.Path().apply {
                        moveTo(8*u,u)
                        cubicTo(6*u,4*u,2*u,7*u,2*u,10*u)
                        cubicTo(2*u,17*u,14*u,17*u,14*u,10*u)
                        cubicTo(14*u,7*u,10*u,3*u,8*u,u)
                    },androidx.compose.ui.graphics.Color(0xffd98491))
                }
                HealthReading("步数", R.drawable.health_steps, health.steps?.toString(),
                    health.steps?.let { "${it}步" }, compact)
                HealthReading("消耗热量", R.drawable.health_calories, health.activeKcal?.let { "$it kcal" },
                    health.activeKcal?.let { "${it}千卡" }, compact)
                HealthReading("睡眠", R.drawable.health_sleep, health.sleepMinutes?.let { sleepDuration(it, "h", "m", " ") },
                    health.sleepMinutes?.let { sleepDuration(it, "小时", "分钟", "") }, compact)
            }
        }
    }
}

internal fun sleepDuration(minutes: Int, hoursUnit: String, minutesUnit: String, separator: String) = buildString {
    if (minutes >= 60) append("${minutes / 60}$hoursUnit")
    if (minutes < 60 || minutes % 60 != 0) {
        if (isNotEmpty()) append(separator)
        append("${minutes % 60}$minutesUnit")
    }
}

@Composable
private fun HealthReading(label: String, @DrawableRes icon: Int, value: String?, spokenValue: String?, compact: Boolean) {
    if (value == null || spokenValue == null) return
    Row(Modifier.clearAndSetSemantics { contentDescription = "$label，$spokenValue" },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (compact) 1.dp else 2.dp)) {
        Image(painterResource(icon), null, Modifier.size(if (compact) 15.dp else 17.dp))
        Text(value, style = MaterialTheme.typography.bodySmall, fontSize = 11.sp,
            color = SecondaryInk, softWrap = false)
    }
}
