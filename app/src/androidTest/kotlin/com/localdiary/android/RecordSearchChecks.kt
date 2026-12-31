package com.localdiary.android

import android.app.Instrumentation
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import com.localdiary.android.data.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

internal fun Instrumentation.verifyRecordSearch() {
    val needle = "回程车票"
    val body = "早上沿着河岸走了一圈。".repeat(400) + "禾禾把回程车票夹进书里。" + "后来我们在车上聊天。".repeat(120)
    val diary = DiaryEntry("long", 20001L, 1L, "", body, placeName = "深圳北站")
    val thought = Thought("short", 1L, "Asia/Shanghai", "禾禾说下次再来。")
    val food = thought.copy(id = "cafe", isFood = true, text = "靠窗的位置。",
        foodDetails = FoodDetails(FoodKind.Drink, "巷口咖啡", "燕麦拿铁"))
    val person = Person("one", "小禾", listOf("禾禾", "阿青"), meetings = listOf("food/cafe"), excluded = listOf("thought/skip"))
    val peer = Person("two", "青姐", listOf("阿青"))
    val index = RecordSearchIndex(listOf(diary), listOf(thought, thought.copy(id = "skip", text = "小禾也来了。"),
        thought.copy(id = "ambiguous", text = "遇到了阿青。")), listOf(food), listOf(person, peer))
    val expected = setOf("diary/long", "thought/short", "food/cafe")
    check(index.search("小禾").map { it.record.key }.toSet() == expected)
    check(index.search("禾禾").map { it.record.key }.toSet() == expected)
    check(index.search("青姐").isEmpty())
    check(index.search("阿青").none { it.record.key == "thought/ambiguous" })
    val linked = index.search("小禾 拿铁").single()
    check(linked.record.key == "food/cafe" && linked.associatedNames == listOf("小禾") && "拿铁" in linked.snippet)
    val target = index.search(needle).single()
    check(target.snippet == "禾禾把回程车票夹进书里。" && target.focus?.offset == body.indexOf(needle))
    check(index.search("北站").single().focus?.piece == -1)
    check(highlightMatches(target.snippet, target.words).spanStyles.any { target.snippet.substring(it.start, it.end) == needle })
    val activity = startActivitySync(Intent(targetContext, MainActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
    val landed = CompletableFuture<Int>()
    fun find(node: AccessibilityNodeInfo?, label: String = target.snippet): AccessibilityNodeInfo? {
        if (node == null) return null
        if (node.isVisibleToUser && (node.text?.toString() == label || node.contentDescription?.toString() == label)) return node
        for (i in 0 until node.childCount) find(node.getChild(i), label)?.let { return it }
        return null
    }
    fun awaitLabel(label: String): AccessibilityNodeInfo {
        val end = SystemClock.uptimeMillis() + 20_000
        do {
            if (android.os.Build.VERSION.SDK_INT >= 33) uiAutomation.clearCache()
            find(uiAutomation.rootInActiveWindow?.takeIf { it.packageName?.toString() == targetContext.packageName }, label)?.let { return it }
            SystemClock.sleep(100)
        } while (SystemClock.uptimeMillis() < end)
        error("Missing search control $label")
    }
    fun tap(label: String, action: Int = AccessibilityNodeInfo.ACTION_CLICK) {
        var node = awaitLabel(label)
        while (node.actionList.none { it.id == action }) node = node.parent ?: error(label)
        check(node.isEnabled && node.performAction(action))
        SystemClock.sleep(370)
    }
    try {
        runOnMainSync {
            activity.setContent {
                WarmTheme {
                    var focus by remember { mutableStateOf<SearchFocus?>(null) }
                    val selected = focus
                    Column(Modifier.systemBarsPadding()) {
                        if (selected == null) AllRecordResults(listOf(diary), emptyList(), emptyList(), needle, {}) { id, isDiary, anchor ->
                            check(isDiary && id == diary.id && anchor != null)
                            focus = anchor
                        } else {
                            val scroll = rememberLazyListState()
                            DiaryReader(diary, (activity.application as DiaryApplication).photos, scroll, selected, true,
                                { landed.complete(scroll.firstVisibleItemScrollOffset) }, {}, {})
                        }
                    }
                }
            }
        }
        val until = SystemClock.uptimeMillis() + 12000
        var clicked = false
        while (!clicked && SystemClock.uptimeMillis() < until) {
            if (android.os.Build.VERSION.SDK_INT >= 33) uiAutomation.clearCache()
            var node = find(uiAutomation.rootInActiveWindow)
            while (!clicked && node != null) {
                if (node.isClickable) clicked = node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                node = node.parent
            }
            if (!clicked) SystemClock.sleep(100)
        }
        check(clicked) { "Missing search result" }
        check(landed.get(12, TimeUnit.SECONDS) > 1000) { "Reader did not scroll into the long text" }

        // Dec 26 stays inside the rolling week on Jan 1 and expires on Jan 2.
        // The pending topic belongs to the surviving selection in both cases.
        val dec = LocalDate.of(2026, 12, 31)
        val clockDay = MutableStateFlow(dec.minusDays(1))
        val clock = JournalClock(clockDay.map { Unit }) { clockDay.value.atTime(12, 0).atZone(ZoneId.of("Asia/Shanghai")) }
        val applied = mutableStateOf<SearchFilters?>(null)
        val seen = java.util.concurrent.atomic.AtomicReference<LocalDate>()
        val entries = listOf(
            diary.copy(id="winter", epochDay=dec.toEpochDay(), markdown="晚风很轻", moods=listOf("calm")),
            diary.copy(id="earlier", epochDay=dec.minusDays(5).toEpochDay(), markdown="沿河走了很久", moods=listOf("calm"))
        )
        fun advance(date: LocalDate) {
            clockDay.value = date
            val end = SystemClock.uptimeMillis() + 15_000
            while (seen.get() != date && SystemClock.uptimeMillis() < end) SystemClock.sleep(80)
            check(seen.get() == date)
            SystemClock.sleep(400)
        }
        runOnMainSync {
            activity.setContent {
                WarmTheme {
                    CompositionLocalProvider(LocalJournalClock provides clock) {
                        val today = currentJournalDay()
                        SideEffect { seen.set(today) }
                        val criteria = applied.value
                        Column(Modifier.systemBarsPadding()) {
                            if (criteria == null) {
                                FilterSheet(SearchFilters().during(SearchPeriod.Week, today), {}, { applied.value=it }, RecordKind.Diary)
                            } else {
                                AllRecordResults(entries, emptyList(), emptyList(), "", {}, RecordKind.Diary, criteria.asOf(today)) { _,_,_ -> }
                            }
                        }
                    }
                }
            }
        }
        tap("平静")
        advance(dec)
        awaitLabel("2026/12/31")
        tap("应用筛选")
        check(applied.value == SearchFilters(moods=setOf(MoodFilter(RecordKind.Diary, "calm"))).during(SearchPeriod.Week, dec))
        tap("晚风很轻", AccessibilityNodeInfo.ACTION_LONG_CLICK)
        tap("沿河走了很久")
        awaitLabel("已选 2")
        tap("加入专题")
        tap("新建专题")
        val title = "冬日散步"
        awaitLabel("专题名称")
        // The placeholder and BasicTextField expose the same label under
        // different semantics nodes, and the bottom sheet is still moving.
        fun editable(node:AccessibilityNodeInfo?):AccessibilityNodeInfo? {
            if(node==null)return null
            if(node.isVisibleToUser && node.isEditable && node.isEnabled &&
                node.actionList.any { it.id==AccessibilityNodeInfo.ACTION_SET_TEXT }) return node
            for(i in 0 until node.childCount)editable(node.getChild(i))?.let{return it}
            return null
        }
        val inputDeadline=SystemClock.uptimeMillis()+15_000
        do {
            if (android.os.Build.VERSION.SDK_INT >= 33) uiAutomation.clearCache()
            val live=uiAutomation.rootInActiveWindow?.takeIf { it.packageName?.toString()==targetContext.packageName }
            val field=editable(live)
            if (find(live,"选用新专题")!=null && field?.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, title)
            })==true) break
            SystemClock.sleep(100)
        } while (SystemClock.uptimeMillis()<inputDeadline)
        awaitLabel(title)
        advance(dec.plusDays(1))
        awaitLabel(title)
        advance(dec.plusDays(2))
        tap("核对记录")
        awaitLabel("已选 1")
        tap("加入专题")
        awaitLabel(title)
        tap("选用新专题")
        awaitLabel(title)
        tap("取消")
        awaitLabel("已选 1")
    } finally {
        runOnMainSync { activity.finish() }
    }
}
