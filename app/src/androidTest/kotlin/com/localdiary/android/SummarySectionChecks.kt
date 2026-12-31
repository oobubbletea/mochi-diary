package com.localdiary.android

import android.app.Instrumentation
import android.content.Intent
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo as Node
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import com.localdiary.android.data.DiaryEntry
import com.localdiary.android.data.FoodDetails
import com.localdiary.android.data.FoodKind
import com.localdiary.android.data.Thought
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.flow.emptyFlow

internal fun Instrumentation.verifySummarySections() {
    val app = targetContext.applicationContext as DiaryApplication
    check(app.packageName.endsWith(".daycheck"))
    val zone = ZoneId.of("Asia/Shanghai")
    val dec = LocalDate.of(2046, 12, 31)
    val midnight = dec.plusDays(1).atStartOfDay(zone)
    val stamp = midnight.toInstant().toEpochMilli()
    val note = Thought("note", stamp, zone.id, "新年")
    val meal = Thought("meal", stamp - 1, zone.id, "晚饭", true, FoodDetails(FoodKind.Meal))
    var clock by mutableStateOf(JournalClock(emptyFlow()) { midnight.minusMinutes(1) })
    var diaries by mutableStateOf(emptyList<DiaryEntry>())
    var notes by mutableStateOf(emptyList<Thought>())
    var food by mutableStateOf(emptyList<Thought>())
    var visible by mutableStateOf(true)
    fun find(node: Node?, label: String): Node? {
        if (node == null) return null
        if (node.text?.toString() == label || node.contentDescription?.toString() == label) return node
        for (i in 0 until node.childCount) find(node.getChild(i), label)?.let { return it }
        return null
    }
    fun await(label: String): Node {
        val deadline = SystemClock.uptimeMillis() + 8_000
        do {
            uiAutomation.clearCache()
            find(uiAutomation.rootInActiveWindow, label)?.let { return it }
            SystemClock.sleep(80)
        } while (SystemClock.uptimeMillis() < deadline)
        error("年度总结未显示 $label")
    }
    fun tap(label: String) {
        var node = await(label)
        while (!node.isClickable) node = checkNotNull(node.parent)
        check(node.performAction(Node.ACTION_CLICK)) { label }
    }
    fun switchYear(year: Int) {
        tap("切换统计年份")
        tap("$year 年")
        tap("翻开手记")
    }
    val screen = startActivitySync(Intent(targetContext, MainActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
    try {
        runOnMainSync {
            screen.setContent {
                CompositionLocalProvider(LocalJournalClock provides clock) {
                    WarmTheme {
                        val holder = rememberSaveableStateHolder()
                        val year = currentJournalDay().year
                        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                            Text("日历 $year")
                            if (visible) holder.SaveableStateProvider("home") {
                                RecordSummaries(diaries, notes, food, app.photos, {}, {}, {}, year)
                            } else Text("阅读原文")
                        }
                    }
                }
            }
        }
        tap("翻开手记")
        await("日记回顾")
        // Load in reverse priority. The diary belongs to Dec 31 even though saved on Jan 1.
        runOnMainSync { food = listOf(meal, meal.copy(id = "old", createdAt = midnight.minusYears(1).toInstant().toEpochMilli() - 1)) }
        await("吃喝回顾")
        runOnMainSync { notes = listOf(note, note.copy(id = "eve", createdAt = stamp - 1)) }
        await("碎碎念回顾")
        runOnMainSync { diaries = listOf(DiaryEntry("d", dec.toEpochDay(), stamp, "", "年末")) }
        await("日记回顾")
        runOnMainSync { clock = JournalClock(emptyFlow()) { midnight.plusMinutes(1) } }
        await("日历 2047")
        await("2046 年")
        await("日记回顾")
        switchYear(2045)
        await("吃喝回顾")
        switchYear(2047)
        await("碎碎念回顾")
        tap("吃喝")
        await("这一年还没有吃喝记录")
        runOnMainSync { visible = false }
        await("阅读原文")
        runOnMainSync { visible = true }
        await("这一年还没有吃喝记录")
        switchYear(2046)
        await("吃喝回顾")
        await("次用餐")
    } finally {
        runOnMainSync { screen.finish() }
    }
}
