package com.localdiary.android

import android.app.Instrumentation
import android.content.Intent
import androidx.compose.ui.geometry.Rect
import android.os.Bundle
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo as Node
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.TextLayoutResult
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.ui.Modifier
import java.time.LocalDate
import java.util.UUID

internal fun Instrumentation.verifyTypingViewport() {
    val app = targetContext.applicationContext as DiaryApplication
    val key = "typing-check-" + UUID.randomUUID()
    val initial = (1..38).joinToString("\n") { "今天散步经过花店，写下第 ${it} 行。" }
    // Only reclaim this test's own completed samples if the process was interrupted.
    val sample = initial + (1..8).joinToString("") { "\n$it" }
    app.photos.draftPreferences.all.keys.filter { it.startsWith("typing-check-") }.forEach {
        if (app.drafts.read(it)?.optString("body") == sample) app.drafts.clear(it)
    }
    val activity = startActivitySync(Intent(targetContext, MainActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
    fun editor(): Node {
        fun find(n: Node?): Node? {
            if (n == null) return null
            if (n.isEditable && n.isVisibleToUser) return n
            for (i in 0 until n.childCount) find(n.getChild(i))?.let { return it }
            return null
        }
        val until = SystemClock.uptimeMillis() + 5000
        do {
            if (android.os.Build.VERSION.SDK_INT >= 33) uiAutomation.clearCache()
            find(uiAutomation.rootInActiveWindow)?.let { return it }
            SystemClock.sleep(100)
        } while (SystemClock.uptimeMillis() < until)
        error("正文不可见")
    }
    fun root(view: View): RootForTest? {
        if (view is RootForTest) return view
        if (view is ViewGroup) for (i in 0 until view.childCount) root(view.getChildAt(i))?.let { return it }
        return null
    }
    fun metadataBounds(): List<Rect> {
        val bounds = mutableListOf<Rect>()
        runOnMainSync {
            val nodes = requireNotNull(root(activity.window.decorView)).semanticsOwner
                .getAllSemanticsNodes(mergingEnabled = false)
            for (label in listOf("心情", "添加地点")) {
                val control = nodes.first { node ->
                    node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == label } == true
                }
                bounds += control.boundsInWindow
            }
        }
        check(bounds.all { !it.isEmpty })
        return bounds
    }
    try {
        runOnMainSync { activity.setContent { WarmTheme {
            Column(Modifier.fillMaxSize().systemBarsPadding().imePadding()) {
                RecordEditor(key, true, "", emptyList(), LocalDate.of(2026,8,20), app.photos, false, onBack = {},
                    onSave = { _,_,_,_,_,_,_,_ -> }, onDelete = null)
            }
        } } }
        check(editor().performAction(Node.ACTION_CLICK))
        SystemClock.sleep(700)
        val fixedBounds = metadataBounds()
        check(editor().performAction(Node.ACTION_SET_TEXT, Bundle().apply {
            putCharSequence(Node.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, initial)
        }))
        val until = SystemClock.uptimeMillis() + 5000
        var loaded = editor()
        while (loaded.text?.toString() != initial && SystemClock.uptimeMillis() < until) {
            SystemClock.sleep(60)
            loaded = editor()
        }
        check(loaded.text?.toString() == initial) { "长正文未载入" }
        val now = SystemClock.uptimeMillis()
        for (action in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
            sendKeySync(KeyEvent(now, SystemClock.uptimeMillis(), action, KeyEvent.KEYCODE_MOVE_END, 0, KeyEvent.META_CTRL_ON))
        }
        for (i in 1..8) {
            sendKeyDownUpSync(KeyEvent.KEYCODE_ENTER)
            sendKeyDownUpSync(KeyEvent.KEYCODE_0 + i)
        }
        SystemClock.sleep(800)
        check(metadataBounds() == fixedBounds) { "输入时心情或地点栏发生位移" }
        val field = editor()
        val text = field.text.toString()
        check(text == sample) { "真实换行输入失败: " + text.takeLast(32).replace("\n","↵") }
        var viewportFailure: Throwable? = null
        runOnMainSync {
            viewportFailure = runCatching {
                val owner = requireNotNull(root(activity.window.decorView)).semanticsOwner
                val node = owner.getAllSemanticsNodes(mergingEnabled = false).first {
                    it.config.getOrNull(SemanticsProperties.EditableText)?.text == text
                }
                val layouts = mutableListOf<TextLayoutResult>()
                check(node.config[SemanticsActions.GetTextLayoutResult].action!!.invoke(layouts))
                val selection = node.config[SemanticsProperties.TextSelectionRange]
                check(selection.end == text.length)
                val caret = layouts.single().getCursorRect(selection.end)
                val bounds = node.boundsInWindow
                val caretY = node.positionInWindow.y + caret.center.y
                check(caretY in bounds.top..bounds.bottom) { "末行光标未滚入正文区域: $caretY / $bounds" }
            }.exceptionOrNull()
        }
        viewportFailure?.let { throw it }
        // Leave the editor in the middle of the last paragraph, then return to the same task.
        val at=text.length-5
        check(editor().performAction(Node.ACTION_SET_SELECTION,Bundle().apply {
            putInt(Node.ACTION_ARGUMENT_SELECTION_START_INT,at)
            putInt(Node.ACTION_ARGUMENT_SELECTION_END_INT,at)
        }))
        SystemClock.sleep(450)
        fun checkCaret() {
            var selected=-1
            runOnMainSync {
                val nodes=requireNotNull(root(activity.window.decorView)).semanticsOwner.getAllSemanticsNodes(mergingEnabled=false)
                val fieldNode=nodes.firstOrNull { it.config.getOrNull(SemanticsProperties.EditableText)?.text==text }
                selected=fieldNode?.config?.getOrNull(SemanticsProperties.TextSelectionRange)?.end ?: -1
            }
            check(selected==at){"光标位置 $selected / $at"}
        }
        checkCaret()
        check(uiAutomation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME))
        SystemClock.sleep(900)
        targetContext.startActivity(Intent(targetContext,MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        SystemClock.sleep(1200)
        val resumed=editor()
        check(resumed.isFocused && resumed.text.toString()==text){"返回后原编辑区的内容或焦点改变"}
        checkCaret()
        // Capture the presented frame after verifying layout, not the preceding scroll frame.
        SystemClock.sleep(420)
        val image = uiAutomation.takeScreenshot()
        try { java.io.File(app.cacheDir,"typing-viewport-check.png").outputStream().use {
            image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
        } } finally { image.recycle() }

        // A correction and its reversal can be delivered in the very same
        // frame. Both changes must be recorded, even when the net edit is zero.
        fun action(label:String, apply: (List<androidx.compose.ui.semantics.SemanticsNode>)->Boolean) {
            val deadline=SystemClock.uptimeMillis()+15_000
            do {
                var success=false
                runOnMainSync {
                    val nodes=requireNotNull(root(activity.window.decorView)).semanticsOwner
                        .getAllSemanticsNodes(mergingEnabled=false)
                    success=apply(nodes)
                }
                if(success)return
                SystemClock.sleep(100)
            } while(SystemClock.uptimeMillis()<deadline)
            error(label)
        }
        val changed=text+"团"
        action("连续修改正文") { nodes->
            val fieldNode=nodes.firstOrNull { it.config.getOrNull(SemanticsProperties.EditableText)?.text==text }
            val set=fieldNode?.config?.getOrNull(SemanticsActions.SetText)?.action ?: return@action false
            set(androidx.compose.ui.text.AnnotatedString(changed))
            set(androidx.compose.ui.text.AnnotatedString(text))
            true
        }
        SystemClock.sleep(500)
        action("快速改回原文后撤销") { nodes->
            if(nodes.none { it.config.getOrNull(SemanticsProperties.EditableText)?.text==text }) return@action false
            val merged=requireNotNull(root(activity.window.decorView)).semanticsOwner.getAllSemanticsNodes(true)
            merged.firstOrNull { "撤销输入" in it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() }
                ?.config?.getOrNull(SemanticsActions.OnClick)?.action?.invoke()==true
        }
        action("仅撤销最后一次修改") { nodes->
            nodes.any { it.config.getOrNull(SemanticsProperties.EditableText)?.text==changed } &&
                app.drafts.read(key)?.optString("body")==changed
        }
    } finally {
        runOnMainSync { activity.finish() }
        val deadline=SystemClock.uptimeMillis()+12_000
        while(!activity.isDestroyed && SystemClock.uptimeMillis()<deadline) SystemClock.sleep(100)
        app.drafts.clear(key)
    }
}
