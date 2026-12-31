package com.localdiary.android

import android.app.Instrumentation
import android.content.Intent
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo as Node
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.ui.Modifier
import com.localdiary.android.data.Thought
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

internal fun Instrumentation.verifyMomentCitation() {
    val app = targetContext.applicationContext as DiaryApplication
    val day = LocalDate.of(2026, 11, 12)
    val zone = ZoneId.of("Asia/Shanghai")
    val stamp = day.atTime(14, 32).atZone(zone).toInstant().toEpochMilli()
    val source = Thought("source/原文 42", stamp, zone.id, "现在的文字")
    val twin = source.copy(id = "twin")
    val empty = DiaryPhotoLayout(listOf(""), emptyList())
    val old = empty.insertMoment(0, 0, "14:32", source.text, emptyList(), UUID.randomUUID())
    check(citedMoments(old.pieces(), listOf(source)).keys == setOf(source.id))
    check(citedMoments(old.pieces(), listOf(source, twin)).isEmpty())
    val before = "引用前的段落。\n".repeat(120)
    val layout = DiaryPhotoLayout(listOf(before + "引用后的段落。\n".repeat(35)), emptyList())
        .insertMoment(0, before.length, "14:32", "引用时的文字", emptyList(), UUID.randomUUID(), sourceId = source.id)
    val restored = DiaryPhotoLayout.from(layout.body, layout.photos, layout.offsets)
    check(citedMoments(restored.pieces(), listOf(source, twin)).keys == setOf(source.id))
    val key = "citation-" + UUID.randomUUID()
    val saved = CompletableFuture<String>()
    val activity = startActivitySync(Intent(targetContext, MainActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
    fun find(node: Node?, label: String): Node? {
        if (node == null) return null
        if (node.isVisibleToUser && (node.text?.toString() == label || node.contentDescription?.toString() == label)) return node
        for (i in 0 until node.childCount) find(node.getChild(i), label)?.let { return it }
        return null
    }
    fun root(): Node? {
        if (android.os.Build.VERSION.SDK_INT >= 33) uiAutomation.clearCache()
        return uiAutomation.rootInActiveWindow
    }
    fun await(label: String): Node {
        val end = SystemClock.uptimeMillis() + 8000
        do {
            find(root(), label)?.let { return it }
            SystemClock.sleep(90)
        } while (SystemClock.uptimeMillis() < end)
        error("Missing " + label)
    }
    fun tap(label: String) {
        var node: Node? = await(label)
        while (node != null) {
            if (node.isClickable && node.performAction(Node.ACTION_CLICK)) return
            node = node.parent
        }
        error("Cannot click " + label)
    }
    try {
        runOnMainSync { activity.setContent { WarmTheme { Column(Modifier.systemBarsPadding()) {
            RecordEditor(key, true, restored.body, emptyList(), day, app.photos, false, onBack = {}, moments = listOf(source, twin),
                onSave = { text, _, _, _, _, _, _, _ -> saved.complete(text) }, onDelete = null)
        } } } }
        await("引用当天记录")
        check(find(root(), "引用时的文字") == null)
        tap("引用当天记录")
        await("插入 14:32 的碎碎念")
        tap("定位到已插入的 14:32 的碎碎念")
        await("引用时的文字")
        tap("碎碎念引用选项")
        tap("移除这条引用")
        tap("引用当天记录")
        await("插入 14:32 的碎碎念")
        check(find(root(), "定位到已插入的 14:32 的碎碎念") == null)
        tap("插入 14:32 的碎碎念")
        await("14:32 · 碎碎念")
        tap("引用当天记录")
        await("定位到已插入的 14:32 的碎碎念")
        await("插入 14:32 的碎碎念")
        tap("定位到已插入的 14:32 的碎碎念")
        tap("保存日记")
        val body = saved.get(8, TimeUnit.SECONDS)
        val quote = DiaryPhotoLayout.from(body, emptyList(), emptyList()).pieces().filterIsInstance<DiaryPiece.Moment>().single()
        check(quote.sourceId == source.id && quote.text == source.text)
    } finally {
        runOnMainSync { activity.finish() }
        app.drafts.clear(key)
    }
}
