package com.localdiary.android

import android.content.SharedPreferences
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

internal enum class GuideStep { WRITE, FIND, DATES }

@Composable
internal fun rememberHomeGuide(
    preferences: SharedPreferences, ready: Boolean, empty: Boolean,
    home: Boolean, hasDrafts: () -> Boolean
): MutableState<GuideStep?> {
    val step = rememberSaveable { mutableStateOf<GuideStep?>(null) }
    // A Room query with no initial result must not count as an empty journal.
    LaunchedEffect(preferences, ready, home) {
        if (!home) step.value = null
        else if (ready && !preferences.getBoolean("seen", false)) {
            if (empty && !hasDrafts()) step.value = GuideStep.WRITE
            preferences.edit().putBoolean("seen", true).apply()
        }
    }
    return step
}

@Composable
internal fun HomeGuideHint(
    step: GuideStep, week: Boolean, pointsDown: Boolean, change: (GuideStep?) -> Unit,
    records: () -> Unit, summary: () -> Unit, search: () -> Unit
) {
    val writing = step == GuideStep.WRITE
    val dates = step == GuideStep.DATES
    Box(Modifier.widthIn(max=344.dp).fillMaxWidth()) {
        Surface(shape=RoundedCornerShape(24.dp), color=CardPaper, contentColor=Ink, shadowElevation=6.dp) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(start=16.dp,end=16.dp,top=16.dp,bottom=10.dp)
                .semantics { liveRegion = LiveRegionMode.Polite }) {
                if (step == GuideStep.FIND) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment=Alignment.CenterVertically) {
                        MemoryCompanion(Pose.Lookup, Modifier.width(68.dp))
                        Text("回看以前的记录", style=MaterialTheme.typography.titleMedium)
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement=Arrangement.SpaceEvenly) {
                        GuideLink(JournalIcons.ListView, "全部记录", records)
                        GuideLink(JournalIcons.Statistics, "总结", summary)
                        GuideLink(JournalIcons.Search, "搜索", search)
                    }
                } else {
                    Row(verticalAlignment=Alignment.CenterVertically, horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                        MemoryCompanion(if (writing) Pose.Typing else Pose.Flip, Modifier.width(74.dp))
                        Column(Modifier.weight(1f), verticalArrangement=Arrangement.spacedBy(5.dp)) {
                            Text(if (writing) "从 ＋ 开始记录" else "想补记哪一天？",
                                style=MaterialTheme.typography.titleMedium)
                            val gesture = if (week) "下拉日历看整月，左右滑动翻页。" else "左右滑动切换月份。"
                            Text(if (writing) "写日记、记一条碎碎念，或是今天的吃喝。" else
                                gesture + "长按日期就能补记。", color=SecondaryInk, style=MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment=Alignment.CenterVertically) {
                    Row(Modifier.padding(start=6.dp), horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                        for (item in GuideStep.entries) {
                            Box(Modifier.height(6.dp).width(if (item == step) 16.dp else 6.dp)
                                .background(if (item == step) Ink else Ink.copy(alpha=.16f), CircleShape))
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    if (!dates) TextButton({ change(null) }) { Text("跳过", color=SecondaryInk) }
                    Button({ change(GuideStep.entries.getOrNull(step.ordinal+1)) },
                        colors=ButtonDefaults.buttonColors(containerColor=Ink,contentColor=Color.White)) {
                        Text(if (dates) "知道了" else "下一步")
                    }
                }
            }
        }
        Box(Modifier.align(if (writing) Alignment.BottomEnd else if (!dates) Alignment.TopEnd else if (pointsDown) Alignment.BottomCenter else Alignment.TopCenter)
            .offset(x=if (writing) (-25).dp else if (dates) 0.dp else (-79).dp, y=if (pointsDown) 5.dp else (-5).dp)
            .size(14.dp).rotate(45f).background(CardPaper, RoundedCornerShape(3.dp)))
    }
}

@Composable private fun GuideLink(icon: ImageVector, label: String, open: () -> Unit) {
    Column(Modifier.clip(RoundedCornerShape(16.dp)).clickable(onClick=open).padding(horizontal=8.dp,vertical=6.dp),
        horizontalAlignment=Alignment.CenterHorizontally, verticalArrangement=Arrangement.spacedBy(4.dp)) {
        JournalIcon(icon, null, Modifier.size(22.dp))
        Text(label, style=MaterialTheme.typography.labelMedium)
    }
}
