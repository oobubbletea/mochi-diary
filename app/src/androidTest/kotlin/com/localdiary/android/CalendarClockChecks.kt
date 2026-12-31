package com.localdiary.android

import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo as Node
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.localdiary.android.data.DiaryEntry
import com.localdiary.android.data.Thought
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.runBlocking

/** Changes only the clock supplied to the test composition, never the device. */
internal fun Instrumentation.verifyCalendarClock() {
    val app = targetContext.applicationContext as DiaryApplication
    check(app.packageName.endsWith(".daycheck"))
    val china = ZoneId.of("Asia/Shanghai")
    val west = ZoneId.of("America/Los_Angeles")
    val dec = LocalDate.of(2045, 12, 31)
    val jan = dec.plusDays(1)
    val midnight = jan.atStartOfDay(china)
    val cutoff = midnight.plusHours(4)
    val evening = midnight.minusHours(1)
    check(nextJournalBoundary(evening, 4) == midnight.toInstant())
    check(nextJournalBoundary(midnight, 4) == cutoff.toInstant())
    check(nextJournalBoundary(cutoff, 4) == midnight.plusDays(1).toInstant())
    check(nextJournalBoundary(midnight, 0) == midnight.plusDays(1).toInstant())
    check(nextJournalBoundary(cutoff.minusNanos(1), 4) == cutoff.toInstant())
    val ny = ZoneId.of("America/New_York")
    val spring = LocalDate.of(2026, 3, 8).atTime(1, 59).atZone(ny)
    check(nextJournalBoundary(spring, 2) == spring.plusMinutes(1).toInstant())
    val autumn = LocalDate.of(2026, 11, 1).atTime(1, 59).atZone(ny).withEarlierOffsetAtOverlap()
    check(nextJournalBoundary(autumn, 4) == autumn.plusMinutes(1).toInstant())
    check(nextJournalBoundary(autumn.plusMinutes(1), 4) == autumn.toLocalDate().atTime(4, 0).atZone(ny).toInstant())
    check(evening.widgetPeriod() != midnight.widgetPeriod())
    check(midnight.widgetPeriod() == midnight.plusHours(4).widgetPeriod())
    check(listOf(5L, 12L, 18L).all { h ->
        midnight.plusHours(h).widgetPeriod() != midnight.plusHours(h).minusSeconds(1).widgetPeriod()
    })
    val sameDay = midnight.plusHours(20)
    val moved = sameDay.withZoneSameInstant(west)
    check(sameDay.toLocalDate() == moved.toLocalDate() && sameDay.widgetPeriod() != moved.widgetPeriod())
    val providers = setOf(QuickJournalWidget::class.java.name, TodayJournalWidget::class.java.name,
        MonthJournalWidget::class.java.name)
    check(journalTimeActions == setOf(Intent.ACTION_TIME_CHANGED, Intent.ACTION_DATE_CHANGED, Intent.ACTION_TIMEZONE_CHANGED))
    for (action in journalTimeActions) {
        val intent = Intent(action).setPackage(app.packageName)
        val names = app.packageManager.queryBroadcastReceivers(intent, 0).map { it.activityInfo.name }
        check(names.containsAll(providers)) { "Missing widget receivers for $action" }
    }

    val screen = startActivitySync(Intent(targetContext, MainActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
    val lifecycleOwner = object : LifecycleOwner {
        override val lifecycle: LifecycleRegistry by lazy { LifecycleRegistry(this) }
    }
    val changes = MutableSharedFlow<Unit>(extraBufferCapacity = 2)
    val time = AtomicReference(evening)
    val clock = JournalClock(changes, now = time::get)
    val stamp = AtomicReference<JournalDates>()
    val displayed = AtomicReference<CalendarRecord.Diary>()
    val ownZone = AtomicReference<CalendarRecord.Moment>()
    val picked = AtomicReference<LocalDate>()
    val editor = AtomicReference<SharedEntry>()
    val oldKey = "new-diary/" + UUID.randomUUID()
    val body = "跨年后仍是这一份草稿"
    val createdAt = midnight.plusMinutes(30).toInstant().toEpochMilli()
    val diaries = listOf(DiaryEntry("clock-diary", dec.toEpochDay(), createdAt, "", "除夕散步"))
    val thoughts = listOf(Thought("clock-note", createdAt, china.id, "新年钟声"))
    var page by mutableIntStateOf(0)
    fun await(label: String, ready: () -> Boolean) {
        val until = SystemClock.uptimeMillis() + 10_000L
        do {
            if (ready()) return
            SystemClock.sleep(50)
        } while (SystemClock.uptimeMillis() < until)
        error("Calendar clock: $label")
    }
    fun find(node: Node?, label: String): Node? {
        if (node == null) return null
        if (node.text?.toString() == label || node.contentDescription?.toString() == label) return node
        for (i in 0 until node.childCount) find(node.getChild(i), label)?.let { return it }
        return null
    }
    fun act(label: String, tap: Boolean = true) {
        await(label) {
            uiAutomation.clearCache()
            var node = find(uiAutomation.rootInActiveWindow, label) ?: return@await false
            if (!tap) return@await true
            while (!node.isClickable) node = node.parent ?: return@await false
            node.performAction(Node.ACTION_CLICK)
        }
        if (tap) SystemClock.sleep(300)
    }
    fun change(now: ZonedDateTime) {
        time.set(now)
        check(changes.tryEmit(Unit))
    }
    fun month(now: ZonedDateTime): Bitmap {
        val widget = runBlocking { app.journalWidgetViews(2, now) }
        lateinit var picture: Bitmap
        runOnMainSync {
            val root = widget.apply(screen, FrameLayout(screen))
            val image = root.findViewById<ImageView>(R.id.journal_picture)
            picture = (image.drawable as BitmapDrawable).bitmap
        }
        return picture
    }
    try {
        check(!month(evening).sameAs(month(midnight)))
        app.drafts.write(oldKey, dec.toEpochDay(), body, emptyList(), emptyList(), null)
        runOnMainSync {
            lifecycleOwner.lifecycle.currentState = Lifecycle.State.RESUMED
            screen.setContent {
                CompositionLocalProvider(LocalJournalClock provides clock, LocalLifecycleOwner provides lifecycleOwner) {
                    WarmTheme {
                        val holder = rememberSaveableStateHolder()
                        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                            when (page) {
                                0 -> {
                                    val dates = currentJournalDates(4)
                                    val days = rememberCalendarRecords(diaries, thoughts, emptyList())
                                    SideEffect {
                                        displayed.set(days.getValue(dec).single() as CalendarRecord.Diary)
                                        ownZone.set(days.getValue(jan).single() as CalendarRecord.Moment)
                                        stamp.set(dates)
                                    }
                                }
                                1 -> RecordCreationOptions(dec) { _, date -> picked.set(date) }
                                2, 3 -> holder.SaveableStateProvider("widget-$page") {
                                    WidgetEntry(app, RecordKind.Diary, {}) { entry ->
                                        SideEffect { editor.set(entry) }
                                        Text("已进入编辑")
                                    }
                                }
                                else -> Text("暂时离开")
                            }
                        }
                    }
                }
            }
        }
        await("visible before midnight") { stamp.get()?.today == dec && changes.subscriptionCount.value == 2 }
        runOnMainSync { lifecycleOwner.lifecycle.currentState = Lifecycle.State.CREATED }
        await("stopped") { changes.subscriptionCount.value == 0 }
        change(midnight.plusHours(2))
        check(stamp.get().today == dec)
        runOnMainSync { lifecycleOwner.lifecycle.currentState = Lifecycle.State.RESUMED }
        await("new year before cutoff") {
            stamp.get() == JournalDates(jan, dec, china) && changes.subscriptionCount.value == 2
        }
        check(displayed.get().nextDay)
        change(cutoff)
        await("writing cutoff") { stamp.get().diaryDay == jan }
        change(sameDay)
        change(moved)
        await("same day in another zone") { stamp.get().zone == west && !displayed.get().nextDay }
        check(displayed.get().time.hour == 8 && ownZone.get().time.hour == 0 && ownZone.get().day == jan)

        runOnMainSync { page = 1 }
        act("日记 · " + dec.compactDate(moved.toLocalDate()))
        check(picked.get() == dec)
        val writingBoundary = midnight.plusHours(app.diaryCutoff().toLong())
        fun leaveChooserOpen(number: Int) {
            editor.set(null)
            time.set(writingBoundary.minusMinutes(5))
            runOnMainSync { page = number }
            act(body, tap = false)
            await("draft clock") { changes.subscriptionCount.value > 0 }
            change(writingBoundary.plusMinutes(5))
            act("另写一篇 · " + jan.compactDate(jan), tap = false)
        }
        leaveChooserOpen(2)
        act(body)
        await("resume original draft") { editor.get()?.diaryKey == oldKey }
        check(editor.get().day == dec.toEpochDay())
        leaveChooserOpen(3)
        act("另写一篇 · " + jan.compactDate(jan))
        await("start a fresh diary") { editor.get()?.day == jan.toEpochDay() }
        val fresh = editor.get()
        check(fresh.diaryKey != null && fresh.diaryKey != oldKey)
        runOnMainSync { page = 4 }
        act("暂时离开", tap = false)
        editor.set(null)
        time.set(midnight.plusDays(2))
        runOnMainSync { page = 3 }
        await("restore already opened editor") { editor.get() == fresh }
        check(app.drafts.read(oldKey)?.getString("body") == body)
    } finally {
        app.drafts.clear(oldKey)
        runOnMainSync {
            if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.CREATED)) {
                lifecycleOwner.lifecycle.currentState = Lifecycle.State.DESTROYED
            }
            screen.finish()
        }
    }
}
