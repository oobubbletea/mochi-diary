package com.localdiary.android

import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PointF
import android.graphics.Rect
import android.os.Build
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import java.io.File
import java.time.LocalDate

// A semantics long-click bypasses the competing tap listener inside a chat bubble.
// Use semantics only for hit coordinates, then dispatch both halves of each touch.
internal fun Instrumentation.verifyInlineGestures() {
    val app = targetContext.applicationContext as DiaryApplication
    check(app.packageName.endsWith(".daycheck"))
    val day = LocalDate.of(2026, 8, 23)
    val bubble = "去河边看日落吗？"
    val chat = DiaryPiece.Conversation(0, 0, 0, "sunset",
        listOf(ChatLine(false, bubble), ChatLine(true, "好呀，老地方见。")),
        partnerName = "小禾", scene = "傍晚，雨刚停")
    val quote = DiaryPiece.Moment("18:42", "晚霞落在河面上。", emptyList(), null,
        0, 0, 0, 0, "quote", "sunset-note")
    val person = PersonRecord("diary/sunset", "日记", day, 1L, "和小禾去河边散步。")
    val events = mutableListOf<String>()
    val screen = startActivitySync(Intent(app, HealthDataNoticeActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as HealthDataNoticeActivity

    fun show(content: @Composable ColumnScope.() -> Unit) {
        runOnMainSync {
            screen.setContent {
                WarmTheme {
                    Column(Modifier.fillMaxSize().background(Paper).safeDrawingPadding()
                        .verticalScroll(rememberScrollState()).padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp), content = content)
                }
            }
        }
        waitForIdleSync()
    }
    fun root(view: View): RootForTest? {
        if (view is RootForTest) return view
        if (view is ViewGroup) for (i in 0 until view.childCount)
            root(view.getChildAt(i))?.let { return it }
        return null
    }
    fun awaitPoint(label: String, locate: () -> PointF?): PointF {
        val deadline = SystemClock.uptimeMillis() + 12_000
        do {
            locate()?.let { return it }
            SystemClock.sleep(70)
        } while (SystemClock.uptimeMillis() < deadline)
        error("未找到可触摸的「$label」")
    }
    // Select the text itself, never the whole card or its trailing More button.
    fun bodyPoint(label: String) = awaitPoint(label) {
        var point: PointF? = null
        runOnMainSync {
            if (!screen.hasWindowFocus()) return@runOnMainSync
            val decor = screen.window.decorView
            val nodes = root(decor)?.semanticsOwner?.getAllSemanticsNodes(false).orEmpty()
            val node = nodes.firstOrNull {
                !it.boundsInWindow.isEmpty &&
                    it.config.getOrNull(SemanticsProperties.Text)?.any { t -> t.text == label } == true
            } ?: return@runOnMainSync
            val center = node.boundsInWindow.center
            val origin = IntArray(2)
            decor.getLocationOnScreen(origin)
            point = PointF(origin[0] + center.x, origin[1] + center.y)
        }
        point
    }
    // DropdownMenu lives in its own focusable window.
    fun menuPoint(label: String) = awaitPoint(label) {
        fun find(node: AccessibilityNodeInfo?): PointF? {
            if (node == null) return null
            if (node.isVisibleToUser && node.text?.toString() == label) {
                val box = Rect().also { node.getBoundsInScreen(it) }
                if (!box.isEmpty) return PointF(box.exactCenterX(), box.exactCenterY())
            }
            for (i in 0 until node.childCount) find(node.getChild(i))?.let { return it }
            return null
        }
        if (Build.VERSION.SDK_INT >= 33) uiAutomation.clearCache()
        find(uiAutomation.rootInActiveWindow?.takeIf { it.packageName?.toString() == app.packageName })
    }
    fun touch(point: PointF, hold: Boolean = false) {
        val down = SystemClock.uptimeMillis()
        fun send(action: Int) {
            val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, point.x, point.y, 0)
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            try { sendPointerSync(event) } finally { event.recycle() }
        }
        send(MotionEvent.ACTION_DOWN)
        SystemClock.sleep(if (hold) ViewConfiguration.getLongPressTimeout() + 250L else 55L)
        send(MotionEvent.ACTION_UP)
        waitForIdleSync()
    }
    fun expect(vararg expected: String) {
        var actual = emptyList<String>()
        runOnMainSync { actual = events.toList(); events.clear() }
        check(actual == expected.toList()) { "期望操作 ${expected.toList()}，实际 $actual" }
    }
    fun openMenu(text: String, other: String) {
        touch(bodyPoint(text), hold = true)
        menuPoint(other)
        SystemClock.sleep(320) // Let the popup finish its scale animation before tapping.
        menuPoint("移到光标处")
        expect()
    }
    fun dismiss(text: String) {
        sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        bodyPoint(text)
        expect()
    }

    try {
        show {
            Text(day.format(fullDateFormat), Modifier.align(Alignment.CenterHorizontally),
                style = MaterialTheme.typography.titleLarge, color = Ink)
            DiaryConversation(chat, move = { events.add("移动对话") }, edit = { events.add("编辑对话") })
            Text("走到桥边时，天刚好放晴。", fontFamily = journalSerif, color = Ink)
        }
        touch(bodyPoint(bubble))
        expect("编辑对话")
        openMenu(bubble, "编辑对话")
        val image = checkNotNull(uiAutomation.takeScreenshot())
        try {
            File(app.cacheDir, "inline-menu.png").outputStream().use {
                check(image.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
        } finally { image.recycle() }
        dismiss(bubble)
        openMenu(bubble, "编辑对话")
        touch(menuPoint("移到光标处"))
        bodyPoint(bubble)
        expect("移动对话")
        openMenu(bubble, "编辑对话")
        touch(menuPoint("编辑对话"))
        bodyPoint(bubble)
        expect("编辑对话")

        show {
            DiaryMomentQuote(quote, app.photos, enabled = true, view = { events.add("查看照片") },
                move = { events.add("移动引用") }, remove = { events.add("移除引用") })
        }
        touch(bodyPoint(quote.text))
        expect()
        openMenu(quote.text, "移除这条引用")
        dismiss(quote.text)
        openMenu(quote.text, "移除这条引用")
        touch(menuPoint("移到光标处"))
        bodyPoint(quote.text)
        expect("移动引用")

        show {
            PersonEntry(person, listOf("小禾"), "仅在场", open = { events.add("打开记录") },
                actions = { events.add("修改关联") })
        }
        touch(bodyPoint(person.body), hold = true)
        expect("修改关联")
        touch(bodyPoint(person.body))
        expect("打开记录")
    } finally {
        runOnMainSync { screen.finish() }
    }
}
