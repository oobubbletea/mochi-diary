package com.localdiary.android

import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo as Node
import androidx.activity.compose.setContent
import androidx.compose.runtime.mutableStateOf
import com.localdiary.android.data.DiaryEntry
import java.io.File
import java.time.LocalDate

// Exercise both composers using only a synthetic record. Do not launch a chooser.
internal fun Instrumentation.verifyExcerptUi() {
    check(targetContext.packageName.endsWith(".daycheck"))
    val first = "今天看海。"
    val privateLine = "这一句不发。"
    val last = "回家买了一束花。"
    val text = listOf(first, privateLine, last).joinToString("\n")
    val entry = DiaryEntry("excerpt-test", LocalDate.of(2026, 12, 31).toEpochDay(),
        1_798_704_000_000L, "", text)
    val rows = revisitRecords(listOf(entry), emptyList())
    val cache = targetContext.cacheDir
    val folder = File(cache, "story-cards")
    val previous = folder.listFiles().orEmpty().toSet()
    val card = mutableStateOf(false)
    val screen = startActivitySync(Intent(targetContext, MainActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
    fun capture(tag: String) {
        SystemClock.sleep(720)
        check(uiAutomation.rootInActiveWindow?.packageName?.toString() == targetContext.packageName)
        val shot = checkNotNull(uiAutomation.takeScreenshot())
        try {
            File(cache, "excerpt-$tag.png").outputStream().use {
                check(shot.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
        } finally { shot.recycle() }
    }
    fun await(name: String, matches: (Node) -> Boolean): Node {
        fun visit(node: Node?): Node? {
            if (node == null) return null
            if (node.isVisibleToUser && matches(node)) return node
            for (i in 0 until node.childCount) visit(node.getChild(i))?.let { return it }
            return null
        }
        val deadline = SystemClock.uptimeMillis() + 30_000
        do {
            uiAutomation.clearCache()
            val root = uiAutomation.rootInActiveWindow
            if (root?.packageName?.toString() == targetContext.packageName)
                visit(root)?.let { return it }
            SystemClock.sleep(120)
        } while (SystemClock.uptimeMillis() < deadline)
        runCatching { capture("failure") }
        error("Missing $name")
    }
    fun find(name: String) = await(name) {
        it.text?.contains(name) == true || it.contentDescription?.contains(name) == true
    }
    fun tap(name: String) {
        var item = if (name == "预览") await(name) { it.contentDescription?.toString() == name && it.isEnabled }
            else find(name)
        while (!item.isClickable) item = item.parent ?: error("Not clickable $name")
        check(item.isEnabled && item.performAction(Node.ACTION_CLICK)) { "Cannot tap $name" }
        SystemClock.sleep(380)
    }
    fun select() {
        tap("选句选段")
        find("选择摘录")
        find(privateLine)
        if (card.value) tap("按段")
        tap(first)
        tap(last)
        if (!card.value) capture("choices")
        tap("使用摘录")
    }
    try {
        runOnMainSync {
            screen.setContent {
                WarmTheme {
                    if (card.value) CardComposer(rows.single(), null, emptyList()) {}
                    else StoryShare(rows) {}
                }
            }
        }
        select()
        tap("预览")
        find("网页正文")
        find(first)
        find(last)
        // A sentence hidden only by markup would still be visible in the file.
        val html = folder.listFiles().orEmpty().single {
            it.extension == "html" && it !in previous
        }.readText()
        check(first in html && last in html && privateLine !in html)
        check(html.indexOf(first) < html.indexOf(last))
        capture("preview")
        tap("返回")
        find("分享网页")
        runOnMainSync { card.value = true }
        find("制作卡片")
        select()
        await("卡片摘录") {
            it.isEditable && it.text?.toString()?.let { body ->
                first in body && last in body && privateLine !in body
            } == true
        }
        tap("预览卡片")
        find("分享预览")
        check(entry.markdown == text)
    } finally {
        runOnMainSync { screen.finish() }
    }
}
