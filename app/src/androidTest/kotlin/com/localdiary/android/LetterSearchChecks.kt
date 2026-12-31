package com.localdiary.android

import android.app.Instrumentation
import android.content.Intent
import android.graphics.Rect
import android.os.Bundle
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo as Node
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.room.Room
import androidx.room.withTransaction
import com.localdiary.android.data.DiaryDatabase
import com.localdiary.android.data.Keepsake
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking

/** Synthetic mail only. Move the journal clock without changing the device's date. */
internal fun Instrumentation.verifyLetterSearch() {
    val app = targetContext.applicationContext as DiaryApplication
    val day = LocalDate.of(2032, 3, 1)
    val zone = ZoneId.systemDefault()
    fun stamp(date: LocalDate) = date.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
    val arrival = day.minusDays(1)
    val later = day.plusDays(4)
    val letter = Keepsake("old-envelope", "letter", "给海边的我", "还记得屋顶的星星吗？",
        createdAt=stamp(LocalDate.of(2031, 12, 11)), epochDay=arrival.toEpochDay())
    val before = Keepsake("first", "reply", letter.id, "走过长长的堤岸。".repeat(150)+"拾到一颗鹅卵石。",
        createdAt=stamp(arrival))
    val answer = Keepsake("middle", "reply", letter.id, "那把蓝雨伞，后来还给你了。", createdAt=stamp(day))
    val after = Keepsake("last", "reply", letter.id, "屋顶。"+"回来时天还没黑。".repeat(150)+"落日下的 Echo。",
        createdAt=stamp(day)+1000)
    val sealed = letter.copy(id="later", title="未拆的信封", note="雪地脚印", epochDay=later.toEpochDay())
    val sealedAnswer = answer.copy(id="early", title=sealed.id, note="记住松果的形状。")
    val rows = listOf(letter, before, answer, after, sealed, sealedAnswer,
        sealed.copy(id="undated", epochDay=null), sealedAnswer.copy(id="lost", title="absent"),
        sealedAnswer.copy(id="wrong-kind", kind="postcard", title=letter.id))
    fun hits(query: String, date: LocalDate = day) = letterHits(rows, date, recordSearchTerms(query))
    check(hits(" 　").single().message == letter)
    check(hits("海边").single().message == letter)
    check(hits("星星 2031-12-11").single().message == letter)
    check(hits("2032/2/29").map { it.message }.toSet() == setOf(letter, before))
    check(hits("3月1号").map { it.message } == listOf(after, answer))
    check(hits("2月9号").isEmpty() && hits("1日 海边 蓝雨伞").single().message == answer)
    check(hits("鹅卵石 蓝雨伞").isEmpty() && hits(letter.id).isEmpty())
    val tail = hits("屋顶 echo").single()
    check(tail.message == after && "Echo" in after.note.searchExcerpt(tail.words))
    check(letterHighlight(after.note, tail.words).spanStyles.single().start == after.note.indexOf("Echo"))
    check(letterHighlight(after.note, listOf("回来")).spanStyles.size == 1)
    for (word in listOf(sealed.title, sealed.note, "松果", later.toString())) check(hits(word).isEmpty())
    check(hits("松果", later).single().let { it.letter == sealed && it.message == sealedAnswer })
    check(hits("", arrival.minusDays(1)).isEmpty() && hits("蓝雨伞", arrival.minusDays(1)).isEmpty())

    val date = MutableStateFlow(day)
    val clock = JournalClock(date.map { Unit }) { date.value.atTime(12, 0).atZone(zone) }
    val visible = mutableStateOf(true)
    fun nodes(): List<Node> {
        if (android.os.Build.VERSION.SDK_INT >= 33) uiAutomation.clearCache()
        val all = mutableListOf<Node>()
        fun walk(node: Node?) {
            if (node == null) return
            all.add(node)
            for (i in 0 until node.childCount) walk(node.getChild(i))
        }
        walk(uiAutomation.rootInActiveWindow?.takeIf { it.packageName?.toString() == app.packageName })
        return all
    }
    fun await(name: String, accept: (Node) -> Boolean): Node {
        val end = SystemClock.uptimeMillis()+20_000
        do {
            nodes().firstOrNull { it.isVisibleToUser && accept(it) }?.let { return it }
            SystemClock.sleep(90)
        } while (SystemClock.uptimeMillis() < end)
        error("Missing letter search control $name")
    }
    fun label(value: String) = await(value) { it.text?.contains(value) == true || it.contentDescription?.toString() == value }
    fun hidden(vararg labels: String) {
        val all = nodes()
        check(all.isNotEmpty())
        for (word in labels) check(all.none { it.text?.contains(word) == true || it.contentDescription?.contains(word) == true })
    }
    fun tap(value: String) {
        var node = label(value)
        while (!node.isClickable) node = node.parent ?: error("Not clickable $value")
        check(node.isEnabled && node.performAction(Node.ACTION_CLICK))
        SystemClock.sleep(320)
    }
    fun enter(value: String) {
        val input = await("search input") { it.isEditable && it.actionList.any { a -> a.id == Node.ACTION_SET_TEXT } }
        check(input.performAction(Node.ACTION_SET_TEXT, Bundle().apply {
            putCharSequence(Node.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value)
        }))
        await("updated query") { it.isEditable && it.text?.toString() == value }
    }
    fun top(node: Node) = Rect().also { node.getBoundsInScreen(it) }.top
    val screen = startActivitySync(Intent(targetContext, MainActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
    val db = Room.inMemoryDatabaseBuilder(targetContext, DiaryDatabase::class.java).build()
    try {
        runBlocking {
            db.withTransaction {
                for (row in rows) db.keepsakes().save(row)
                for (n in 5L..35L) db.keepsakes().save(sealed.copy(id="later-$n", epochDay=day.plusDays(n).toEpochDay()))
            }
        }
        runOnMainSync {
            screen.setContent {
                WarmTheme {
                    val holder = rememberSaveableStateHolder()
                    CompositionLocalProvider(LocalAnnualDatabase provides db, LocalJournalClock provides clock) {
                        Column(Modifier.fillMaxSize().systemBarsPadding().imePadding()) {
                            if (visible.value) holder.SaveableStateProvider("mail") {
                                LetterBox(app) { error("Back left the inbox during search") }
                            } else Text("暂离信箱")
                        }
                    }
                }
            }
        }
        tap("在路上")
        label("还有 4 天")
        hidden(sealed.title, sealed.note, sealedAnswer.note)
        val list = await("scrollable mail") { it.isScrollable && it.actionList.any { a -> a.id == Node.ACTION_SCROLL_FORWARD } }
        check(list.performAction(Node.ACTION_SCROLL_FORWARD))
        SystemClock.sleep(850)
        val countdown = Regex("还有 [0-9]+ 天")
        val markers = nodes().filter { it.isVisibleToUser && countdown.containsMatchIn(it.text?.toString().orEmpty()) }
        check(markers.isNotEmpty()) { "No visible pending letter after scrolling" }
        val marker = markers[markers.size/2]
        val markerLabel = marker.text.toString()
        val position = top(marker)
        tap("搜索已送达的信")
        label(letter.title)
        hidden(sealed.title, sealed.note, sealedAnswer.note, answer.note, "在路上")
        enter("松果")
        label("没有找到信件")
        date.value = later
        label(sealedAnswer.note)
        date.value = day
        label("没有找到信件")
        hidden(sealed.title, sealed.note, sealedAnswer.note)

        // Long replies surround the target. Jumping to the top or bottom cannot pass.
        val query = "海边 蓝雨伞"
        enter(query)
        label(answer.note)
        captureSearchScreen("letter")
        tap(answer.note)
        label("来自过去的信")
        label(answer.note)
        tap("返回")
        label(query)
        tap(answer.note)
        label("来自过去的信")
        label(answer.note)
        date.value = arrival.minusDays(1)
        label("信还在路上")
        hidden(letter.title, letter.note, answer.note, "写回信")
        tap("取消")
        label("没有找到信件")
        tap("清空搜索")
        label("还没有已送达的信")
        hidden(letter.title, letter.note, answer.note, sealed.title, sealedAnswer.note)
        date.value = day
        label(letter.title)
        tap("返回")
        await("previous pending-list position") {
            it.text?.toString() == markerLabel && kotlin.math.abs(top(it)-position) <= 2
        }
        tap("搜索已送达的信")
        enter(query)
        label(answer.note)
        runOnMainSync { visible.value = false }
        label("暂离信箱")
        runOnMainSync { visible.value = true }
        label("搜索已送达的信")
        hidden(query, "关闭搜索", answer.note)
    } finally {
        runOnMainSync { screen.finish() }
        waitForIdleSync()
        db.close()
    }
}
