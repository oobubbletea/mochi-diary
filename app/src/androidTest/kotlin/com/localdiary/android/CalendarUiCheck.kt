package com.localdiary.android

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import com.localdiary.android.data.DiaryEntry
import com.localdiary.android.data.LocalPhotos
import java.time.LocalDate

internal fun Instrumentation.verifyCalendarOverflow() {
    val activity = startActivitySync(Intent(targetContext, MainActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
    val day = LocalDate.of(2026, 11, 2).toEpochDay()
    val first = DiaryEntry("first", day, 1L, "", "上午", moods = listOf("calm", "happy"))
    val second = first.copy(id = "second", markdown = "下午", moods = listOf("happy", "low"))
    val photos = LocalPhotos(targetContext)
    fun hasBadge(node: AccessibilityNodeInfo?): Boolean {
        if (node == null) return false
        if (node.isVisibleToUser && node.text?.toString() == "+1") return true
        return (0 until node.childCount).any { hasBadge(node.getChild(it)) }
    }
    val result = runCatching {
        val midnight = LocalDate.of(2027, 1, 1).atStartOfDay(java.time.ZoneId.systemDefault())
        val previous = midnight.toLocalDate().minusDays(1)
        val afterMidnight = midnight.plusMinutes(20)
        check(momentCreationTime(afterMidnight, previous).toLocalDate() == previous)
        check(momentCreationTime(afterMidnight, previous).toLocalTime() == afterMidnight.toLocalTime())
        check(momentCreationTime(afterMidnight, null) == afterMidnight)
        val wake = midnight.plusHours(7).plusMinutes(10)
        val overnight = SleepPeriod(midnight.minusMinutes(10).toInstant(), wake)
        val nap = SleepPeriod(midnight.plusHours(13).toInstant(), midnight.plusHours(13).plusMinutes(30))
        check(sleepMinutesForWakeDay(previous, listOf(overnight)) == null)
        check(sleepMinutesForWakeDay(wake.toLocalDate(), listOf(overnight)) == 440)
        check(sleepMinutesForWakeDay(wake.toLocalDate(), listOf(nap, overnight, overnight)) == 470)
        fun stage(from: Long, to: Long, state: SleepState) =
            SleepStage(midnight.plusHours(from).toInstant(), midnight.plusHours(to).toInstant(), state)
        val whole = SleepPeriod(midnight.plusHours(3).toInstant(), midnight.plusHours(12))
        val interrupted = whole.copy(stages = listOf(stage(3, 7, SleepState.Asleep),
            stage(7, 9, SleepState.Awake), stage(9, 12, SleepState.Asleep)))
        check(sleepMinutesForWakeDay(wake.toLocalDate(), listOf(interrupted, whole, interrupted)) == 420)
        val partial = whole.copy(stages = listOf(stage(3, 7, SleepState.Asleep), stage(9, 12, SleepState.Unknown)))
        check(sleepMinutesForWakeDay(wake.toLocalDate(), listOf(partial, whole)) == 240)
        val dstZone = java.time.ZoneId.of("America/New_York")
        val dstWake = LocalDate.of(2026, 3, 8).atTime(7, 0).atZone(dstZone)
        val dstNight = SleepPeriod(dstWake.minusDays(1).withHour(23).toInstant(), dstWake)
        check(sleepMinutesForWakeDay(dstWake.toLocalDate(), listOf(dstNight)) == 420)
        val drafts = (targetContext.applicationContext as DiaryApplication).drafts
        val firstKey = "new-diary/" + java.util.UUID.randomUUID()
        val secondKey = "new-diary/" + java.util.UUID.randomUUID()
        try {
            val chat = ChatDraft("小林", "", emptyList(), "待插入的对话", false)
            drafts.write(firstKey, day, "日记草稿", emptyList(), emptyList(), null)
            drafts.saveConversation(secondKey, day + 1, "new-chat", chat)
            check(firstKey in drafts.newKeysForDay(day) && secondKey !in drafts.newKeysForDay(day))
            check(secondKey in drafts.newKeysForDay(day + 1))
            drafts.updateConversationDay(secondKey, day)
            check(drafts.newKeysForDay(day).containsAll(listOf(firstKey, secondKey)))
            drafts.clear(firstKey)
            check(drafts.conversation(secondKey, "new-chat") == chat)
        } finally {
            drafts.clear(firstKey)
            drafts.clear(secondKey)
        }
        check(diaryAttributionDay(midnight.plusHours(4).minusSeconds(1), null) == previous)
        check(diaryAttributionDay(midnight.plusHours(4), null) == midnight.toLocalDate())
        check(diaryAttributionDay(midnight, midnight.toLocalDate()) == midnight.toLocalDate())
        val lateDiary = first.copy(epochDay=previous.toEpochDay(), createdAt=midnight.plusHours(1).toInstant().toEpochMilli())
        val thought = com.localdiary.android.data.Thought("moment", midnight.minusHours(1).toInstant().toEpochMilli(), midnight.zone.id, "散步")
        val drink = thought.copy(id="drink", createdAt=midnight.plusMinutes(30).toInstant().toEpochMilli(), isFood=true)
        val days = calendarRecords(listOf(lateDiary), listOf(thought), listOf(drink))
        check(days.getValue(previous).map { it.id } == listOf("moment", lateDiary.id))
        check(days.getValue(previous).last().nextDay)
        check(days.getValue(midnight.toLocalDate()).single().kind == RecordKind.Food)
        val selected = androidx.compose.runtime.mutableLongStateOf(day)
        val week = androidx.compose.runtime.mutableStateOf(false)
        runOnMainSync { activity.setContent {
            WarmTheme { DiaryCalendar(calendarRecords(listOf(first, second), emptyList(), emptyList()), photos, selected.longValue, { selected.longValue=it }, {}, week.value, { week.value=it }) }
        } }
        val deadline = SystemClock.uptimeMillis() + 10000
        while (!hasBadge(uiAutomation.rootInActiveWindow)) {
            check(SystemClock.uptimeMillis() < deadline) { "Missing +1 badge for three distinct moods" }
            SystemClock.sleep(150)
        }

        fun bounds(description: String): android.graphics.Rect {
            fun find(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
                if (node == null) return null
                if (node.contentDescription?.toString()?.startsWith(description) == true) return node
                for (i in 0 until node.childCount) find(node.getChild(i))?.let { return it }
                return null
            }
            val limit = SystemClock.uptimeMillis() + 5000
            while (SystemClock.uptimeMillis() < limit) {
                if (android.os.Build.VERSION.SDK_INT >= 33) uiAutomation.clearCache()
                find(uiAutomation.rootInActiveWindow)?.let { node ->
                    return android.graphics.Rect().also { node.getBoundsInScreen(it) }
                }
                SystemClock.sleep(100)
            }
            val labels = mutableListOf<String>()
            fun describe(node: AccessibilityNodeInfo?) {
                if (node == null) return
                node.contentDescription?.let { labels.add(it.toString()) }
                for (i in 0 until node.childCount) describe(node.getChild(i))
            }
            describe(uiAutomation.rootInActiveWindow)
            error("Missing $description in $labels")
        }

        fun show(date: LocalDate, weekly: Boolean) {
            runOnMainSync { selected.longValue=date.toEpochDay(); week.value=weekly }
            waitForIdleSync()
            SystemClock.sleep(450) // Allow the explicit month/week fold animation to finish.
        }

        val monthBounds = bounds("收起为周历")
        val emptyCell = bounds("2026-11-03，无记录")
        val markedCell = bounds("2026-11-02，日记、")
        check(markedCell.height() == emptyCell.height())
        val rowHeight = bounds("2026-11-10，无记录").top - emptyCell.top
        for ((date, expectedRows) in listOf(LocalDate.of(2026,12,1) to 5, LocalDate.of(2027,2,1) to 4,
            LocalDate.of(2027,5,1) to 6)) {
            show(date, false)
            val expectedBottom = monthBounds.bottom - (6 - expectedRows) * rowHeight
            check(bounds("收起为周历").bottom == expectedBottom) { "Expected $expectedRows rows in $date" }
            check(bounds("${date}，").height() == emptyCell.height())
        }
        show(LocalDate.ofEpochDay(day), true)
        val weekBounds = bounds("展开月历")
        check(weekBounds.top < monthBounds.top)
        show(LocalDate.ofEpochDay(day).plusWeeks(1), true)
        check(bounds("展开月历") == weekBounds) { "Week resized without mood icons" }
        fun nodes(node: AccessibilityNodeInfo?): Sequence<AccessibilityNodeInfo> = sequence {
            if (node != null) {
                yield(node)
                for (i in 0 until node.childCount) yieldAll(nodes(node.getChild(i)))
            }
        }
        runOnMainSync { activity.setContent { WarmTheme { DailyDateHeader("测试日", DailyHealth(2345, null, null)) } } }
        bounds("步数，2345步")
        check(nodes(uiAutomation.rootInActiveWindow).none {
            it.contentDescription?.toString()?.let { s -> s.startsWith("睡眠，") || s.startsWith("消耗热量，") } == true
        })
        val recentPhoto = context.assets.open("sample-coffee.png").use(photos::importOriginal)
        val earlierPhoto = context.assets.open("sample-coffee.png").use(photos::importOriginal)
        val types = targetContext.getSharedPreferences("attachment-images", 0)
        try {
            types.edit().remove(earlierPhoto).commit()
            val oldDay = LocalDate.ofEpochDay(day).minusMonths(2)
            val newest = first.copy(photos = List(60) { recentPhoto })
            val middle = newest.copy(id="middle",epochDay=oldDay.plusMonths(1).toEpochDay())
            val oldest = second.copy(epochDay=oldDay.toEpochDay(),photos=listOf(earlierPhoto,recentPhoto))
            val data = androidx.compose.runtime.mutableStateOf(calendarRecords(
                listOf(newest,middle,oldest),emptyList(),emptyList()))
            val shared = RecordPhoto(recentPhoto,oldDay,RecordKind.Diary,"diary/second")
            val other = RecordPhoto(recentPhoto,oldDay,RecordKind.Thought,"thought/shared")
            val anchor = shared.copy(ref=earlierPhoto)
            val mixed = listOf(other,anchor,shared,other.copy(ref="third"))
            check(galleryDay(mixed,anchor).map { it.source } == listOf(shared.source,anchor.source,other.source))
            check(galleryDay(mixed,other).first().source == other.source)
            check(shared.key!=other.key && shared.key!=anchor.key && shared.key!=shared.copy(occurrence=1).key)
            val inDay = androidx.compose.runtime.mutableStateOf(false)
            var revealed: LocalDate? = null
            runOnMainSync { activity.setContent { WarmTheme { androidx.compose.foundation.layout.Column {
                val screens = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
                if(inDay.value) androidx.compose.material3.Text("当天记录")
                else screens.SaveableStateProvider("photos") {
                    RecordPhotoGallery(data.value, photos, {}, { revealed = it; inDay.value=true })
                }
            } } } }
            bounds("2026-11-02 · 日记照片")
            check(!types.contains(earlierPhoto)) { "The gallery scanned an older month before scrolling" }
            val oldLabel = "$oldDay · 日记照片"
            val limit = SystemClock.uptimeMillis() + 18000
            while (nodes(uiAutomation.rootInActiveWindow).none { it.contentDescription == oldLabel && it.isVisibleToUser }) {
                check(SystemClock.uptimeMillis() < limit) { "Older month did not load" }
                nodes(uiAutomation.rootInActiveWindow).firstOrNull { it.isScrollable }
                    ?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
                SystemClock.sleep(280)
                if (android.os.Build.VERSION.SDK_INT >= 33) uiAutomation.clearCache()
            }
            check(types.getBoolean(earlierPhoto, false))
            fun tapNode(node: AccessibilityNodeInfo) {
                val rect = android.graphics.Rect().also { node.getBoundsInScreen(it) }
                val time = SystemClock.uptimeMillis()
                for (action in listOf(android.view.MotionEvent.ACTION_DOWN, android.view.MotionEvent.ACTION_UP)) {
                    val event = android.view.MotionEvent.obtain(time, SystemClock.uptimeMillis(), action, rect.exactCenterX(), rect.exactCenterY(), 0)
                    event.source = android.view.InputDevice.SOURCE_TOUCHSCREEN
                    sendPointerSync(event)
                    event.recycle()
                }
            }
            val picture = nodes(uiAutomation.rootInActiveWindow).first { it.contentDescription == oldLabel && it.isVisibleToUser }
            picture.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SHOW_ON_SCREEN.id)
            SystemClock.sleep(400)
            tapNode(nodes(uiAutomation.rootInActiveWindow).first { it.contentDescription == oldLabel && it.isVisibleToUser })
            val viewLimit = SystemClock.uptimeMillis() + 8000
            while (revealed == null) {
                if (android.os.Build.VERSION.SDK_INT >= 33) uiAutomation.clearCache()
                val nodes = nodes(uiAutomation.rootInActiveWindow).toList()
                check(SystemClock.uptimeMillis() < viewLimit) { "View day unavailable: " + nodes.mapNotNull { it.text ?: it.contentDescription }.take(10) }
                nodes.firstOrNull { it.text?.toString() == "查看当天" || it.contentDescription?.toString() == "查看当天" }?.let(::tapNode)
                waitForIdleSync()
                SystemClock.sleep(160)
            }
            check(revealed == oldDay)
            // Remove the first photo while viewing the day. Back returns to the same
            // scrolled grid and must not reopen the next attachment by its old index.
            runOnMainSync {
                data.value=calendarRecords(listOf(newest,middle,oldest.copy(photos=listOf(recentPhoto))),
                    emptyList(),emptyList())
                inDay.value=false
            }
            bounds(oldLabel)
            waitForIdleSync()
            if(android.os.Build.VERSION.SDK_INT>=33)uiAutomation.clearCache()
            val restored=nodes(uiAutomation.rootInActiveWindow).toList()
            check(restored.any { it.contentDescription==oldLabel && it.isVisibleToUser })
            check(restored.none { it.text?.toString()=="查看当天" || it.contentDescription?.toString()=="查看当天" })
        } finally {
            photos.original(recentPhoto).delete()
            photos.original(earlierPhoto).delete()
            types.edit().remove(recentPhoto).remove(earlierPhoto).apply()
        }

    }
    runOnMainSync { activity.finish() }
    finish(if (result.isSuccess) Activity.RESULT_OK else Activity.RESULT_CANCELED,
        Bundle().apply { putString("calendarUi", result.exceptionOrNull()?.toString() ?: "passed") })
}
