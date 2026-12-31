package com.localdiary.android

import android.app.Instrumentation
import android.content.Intent
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo as Node
import androidx.activity.compose.setContent
import androidx.compose.runtime.*
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.flow.emptyFlow

internal fun Instrumentation.verifyDiaryDraftDates() {
    val app = targetContext.applicationContext as DiaryApplication
    check(app.packageName.endsWith(".daycheck"))
    val dec = LocalDate.of(2046, 12, 31)
    val jan = dec.plusDays(1)
    val midnight = jan.atStartOfDay(ZoneId.of("Asia/Shanghai"))
    val boundary = midnight.plusHours(app.diaryCutoff().toLong())
    val samples = listOf("晚餐", "散步").map { text ->
        DraftSummary(text, dec, RecordKind.Diary, text, midnight.minusHours(1).toInstant().toEpochMilli())
    }
    var clock by mutableStateOf(JournalClock(emptyFlow()) { midnight.minusMinutes(1) })
    var fixed by mutableStateOf(true)
    var selectedDay by mutableStateOf(dec)
    val fix=java.util.concurrent.atomic.AtomicReference<DiaryAutoFix>()
    val fresh = AtomicInteger()
    val hint = "2046年12月31日的草稿"
    fun find(node: Node?, label: String): Node? {
        if (node == null) return null
        if (node.text?.toString() == label) return node
        for (i in 0 until node.childCount) find(node.getChild(i), label)?.let { return it }
        return null
    }
    fun await(label: String, absent: String? = null): Node {
        val end = SystemClock.uptimeMillis() + 8_000
        do {
            uiAutomation.clearCache()
            val root = uiAutomation.rootInActiveWindow
            val node = find(root, label)
            if (node != null && (absent == null || find(root, absent) == null)) return node
            SystemClock.sleep(80)
        } while (SystemClock.uptimeMillis() < end)
        error("草稿日期提示异常 $label / $absent")
    }
    val screen = startActivitySync(Intent(targetContext, MainActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
    try {
        runOnMainSync {
            screen.setContent {
                CompositionLocalProvider(LocalJournalClock provides clock) {
                    WarmTheme {
                        val location=rememberDiaryAutoFix("test-diary",selectedDay)
                        SideEffect {fix.set(location)}
                        DiaryDraftChoice(samples, {}, { fresh.incrementAndGet() }, dec.toEpochDay(), fixed) {}
                    }
                }
            }
        }
        await("晚餐", absent = hint)
        val location=checkNotNull(fix.get())
        val simulated=Place(20.0,110.0)
        runOnMainSync {
            location.start()
            location.cancel()
            location.complete(simulated)
            check(location.point==null)
            location.start()
            location.complete(simulated)
            check(location.point==simulated)
            val saved=with(DiaryAutoFix.saver) {
                androidx.compose.runtime.saveable.SaverScope {true}.save(location)
            }
            val restored=checkNotNull(DiaryAutoFix.saver.restore(checkNotNull(saved)))
            check(restored.point==simulated)
            restored.clear()
            restored.complete(simulated)
            check(restored.point==null)
            selectedDay=jan
        }
        fun awaitNewDay(previous:DiaryAutoFix):DiaryAutoFix {
            repeat(200) {
                fix.get().takeIf {it!==previous}?.let {return it}
                SystemClock.sleep(50)
            }
            error("Changing the diary date did not detach the automatic fix")
        }
        val next=awaitNewDay(location)
        check(next.point==null)
        runOnMainSync {next.start();selectedDay=dec}
        val returned=awaitNewDay(next)
        runOnMainSync {
            // A result arriving after leaving and returning to the same day.
            returned.complete(simulated)
            check(returned.point==null)
        }
        runOnMainSync { clock = JournalClock(emptyFlow()) { midnight } }
        await(hint)
        runOnMainSync { clock = JournalClock(emptyFlow()) { boundary.plusMinutes(1) } }
        await("散步")
        await(hint, absent = "另写一篇 · 1月1日")
        var another = await("另写一篇")
        while (!another.isClickable) another = checkNotNull(another.parent)
        check(another.performAction(Node.ACTION_CLICK))
        waitForIdleSync()
        check(fresh.get() == 1)
        runOnMainSync { fixed = false }
        await(hint)
        await("另写一篇 · 1月1日")
    } finally {
        runOnMainSync { screen.finish() }
    }
}
