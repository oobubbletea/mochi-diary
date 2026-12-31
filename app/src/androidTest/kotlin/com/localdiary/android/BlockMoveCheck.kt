package com.localdiary.android

import android.app.Instrumentation
import android.content.Intent
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo as Node
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.ui.Modifier
import java.time.LocalDate
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

internal fun Instrumentation.verifyBlockMoves() {
    val quoteId = UUID.randomUUID()
    val chatId = UUID.randomUUID().toString()
    val messages = listOf(ChatLine(true, "你好"), ChatLine(false, "一会儿见"))
    fun DiaryPhotoLayout.quote() = pieces().filterIsInstance<DiaryPiece.Moment>().single()
    fun DiaryPhotoLayout.chat() = pieces().filterIsInstance<DiaryPiece.Conversation>().single()
    val base = DiaryPhotoLayout(listOf("甲乙", "丙😀丁", "戊己"), listOf("A", "B"))
    fun quoted(layout: DiaryPhotoLayout, run: Int, pos: Int) =
        layout.insertMoment(run, pos, "09:32", "午后", listOf("X", "Y"), quoteId, "relaxed", "origin")
    fun chatted(layout: DiaryPhotoLayout, run: Int, pos: Int) =
        layout.writeConversation(run, pos, pos, chatId, messages, "小禾", "公园")
    val quote = quoted(base, 1, 1)
    val chat = chatted(base, 1, 1)
    for ((run, pos) in listOf(0 to 0, 0 to 2, 1 to 0, 1 to 2, 1 to 4, 2 to 0, 2 to 2)) {
        val after = run > 1 || (run == 1 && pos > 1)
        val q = quote.quote()
        val c = chat.chat()
        val qPos = if (after && run == 1) q.until + pos - 1 else pos
        val cPos = if (after && run == 1) c.end + pos - 1 else pos
        check(quote.moveBlock(q, if (after) run + 2 else run, qPos) == quoted(base, run, pos))
        check(chat.moveBlock(c, run, cPos) == chatted(base, run, pos))
    }
    check(quote.moveBlock(quote.quote(), 2, 0) == quote)

    val app = targetContext.applicationContext as DiaryApplication
    val activity = startActivitySync(Intent(targetContext, MainActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
    fun find(n: Node?, label: String): Node? {
        if (n == null) return null
        if (n.isVisibleToUser && (n.text?.toString() == label || n.contentDescription?.toString() == label)) return n
        for (i in 0 until n.childCount) find(n.getChild(i), label)?.let { return it }
        return null
    }
    fun tap(label: String) {
        val end = SystemClock.uptimeMillis() + 6500
        do {
            if (android.os.Build.VERSION.SDK_INT >= 33) uiAutomation.clearCache()
            var n = find(uiAutomation.rootInActiveWindow, label)
            while (n != null) {
                if (n.isClickable && n.performAction(Node.ACTION_CLICK)) return
                n = n.parent
            }
            SystemClock.sleep(80)
        } while (SystemClock.uptimeMillis() < end)
        error("Missing action: $label")
    }
    val key = "move-test-" + UUID.randomUUID()
    try {
        val short = DiaryPhotoLayout(listOf("甲乙"), emptyList())
        for (isChat in listOf(false, true)) {
            val layout = if (isChat) chatted(short, 0, 1) else
                short.insertMoment(0, 1, "09:32", "午后", emptyList(), quoteId, "relaxed", "origin")
            val saved = CompletableFuture<String>()
            val recordKey = key + isChat
            runOnMainSync { activity.setContent { WarmTheme { Column(Modifier.systemBarsPadding()) {
                androidx.compose.runtime.key(recordKey) {
                    RecordEditor(recordKey, true, layout.body, emptyList(), LocalDate.now(), app.photos, false, onBack = {},
                        onSave = { body, _, _, _, _, _, _, _ -> saved.complete(body) }, onDelete = null)
                }
            } } } }
            tap(if (isChat) "对话选项" else "碎碎念引用选项")
            tap("移到光标处")
            val expected = layout.moveBlock(if (isChat) layout.chat() else layout.quote(), 0, layout.body.length).body
            val deadline = SystemClock.uptimeMillis() + 2400
            while (app.drafts.read(recordKey)?.optString("body") != expected && SystemClock.uptimeMillis() < deadline) {
                SystemClock.sleep(40)
            }
            check(app.drafts.read(recordKey)?.optString("body") == expected) { "Draft does not contain moved block" }
            tap("撤销")
            tap("保存日记")
            check(saved.get(5, TimeUnit.SECONDS) == layout.body)
        }
    } finally {
        runOnMainSync { activity.finish() }
        for (isChat in listOf(false, true)) app.drafts.clear(key + isChat)
    }
}
