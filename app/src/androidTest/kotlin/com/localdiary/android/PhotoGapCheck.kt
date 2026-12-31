package com.localdiary.android

import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.AnnotatedString
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.ui.Modifier
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.util.UUID

internal fun Instrumentation.verifyPhotoGaps() {
    val app = targetContext.applicationContext as DiaryApplication
    val key = "photo-gaps-" + UUID.randomUUID()
    val refs = mutableListOf<String>()
    val activity = startActivitySync(Intent(targetContext, MainActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
    fun root(view: View): RootForTest? {
        if (view is RootForTest) return view
        if (view is ViewGroup) for (i in 0 until view.childCount) root(view.getChildAt(i))?.let { return it }
        return null
    }
    try {
        val bitmap = Bitmap.createBitmap(400, 32, Bitmap.Config.ARGB_8888)
        try {
            repeat(3) { index ->
                bitmap.eraseColor(android.graphics.Color.rgb(90 + 30 * index, 145, 165))
                val bytes = ByteArrayOutputStream()
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, bytes)
                refs += bytes.toByteArray().inputStream().use(app.photos::importOriginal)
            }
        } finally { bitmap.recycle() }
        val prose = DiaryPhotoLayout.from("前文后文", emptyList(), emptyList())
        val spread = prose.insert(0, 2, refs)
        val grouped = prose.insertGallery(0, 2, refs)
        val restored = DiaryPhotoLayout.from(grouped.body, grouped.photos, grouped.offsets)
        val group = restored.pieces().filterIsInstance<DiaryPiece.Gallery>().single()
        check(group.refs == refs && restored.body.diaryPreview().replace("\n", "") == "前文后文")
        check(restored.unfoldGallery(group) == spread)
        val appended = restored.insertGallery(group.lastRun, group.until, refs.reversed())
        check(appended.pieces().filterIsInstance<DiaryPiece.Gallery>().map { it.refs } == listOf(refs, refs.reversed()))
        val day = LocalDate.now()
        val entry = com.localdiary.android.data.DiaryEntry(key, day.toEpochDay(), 0L, "", restored.body,
            photos = refs, photoOffsets = restored.offsets)
        val turn = java.util.concurrent.atomic.AtomicReference<String?>(null)
        runOnMainSync { activity.setContent { WarmTheme {
            Column { DiaryReader(entry, app.photos, androidx.compose.foundation.lazy.rememberLazyListState(),
                null, false, {}, {}, {}, entries = listOf(entry, entry.copy(id="next", epochDay=entry.epochDay+1)), turn = { turn.set(it) }) }
        } } }
        // Cursor blinking and the keyboard companion can keep scheduling frames.
        // Wait for the specific view state instead of asking the whole UI to go idle.
        fun awaitUi(reason: String, ready: () -> Boolean) {
            val end = SystemClock.uptimeMillis() + 30_000
            while (SystemClock.uptimeMillis() < end) {
                var done = false
                runOnMainSync { done = ready() }
                if (done) return
                SystemClock.sleep(100)
            }
            error(reason)
        }
        fun readerNodes() = root(activity.window.decorView)?.semanticsOwner?.getAllSemanticsNodes(true).orEmpty()
        var photoBounds = androidx.compose.ui.geometry.Rect.Zero
        awaitUi("阅读页未按原比例显示全景照片") {
            photoBounds = readerNodes().firstOrNull {
                it.config.getOrNull(SemanticsProperties.ContentDescription)?.contains("日记照片") == true
            }?.boundsInWindow ?: androidx.compose.ui.geometry.Rect.Zero
            !photoBounds.isEmpty && photoBounds.width > 10f * photoBounds.height
        }
        val down = SystemClock.uptimeMillis()
        for (i in 0..10) {
            val action = when (i) {
                0 -> android.view.MotionEvent.ACTION_DOWN
                10 -> android.view.MotionEvent.ACTION_UP
                else -> android.view.MotionEvent.ACTION_MOVE
            }
            val x = photoBounds.left + photoBounds.width * (0.9f - 0.08f * i)
            val event = android.view.MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, photoBounds.center.y, 0)
            try { runOnMainSync { activity.window.decorView.dispatchTouchEvent(event) } } finally { event.recycle() }
            SystemClock.sleep(20)
        }
        awaitUi("横滑未显示第二张照片，范围=$photoBounds") {
            readerNodes().any {
                it.config.getOrNull(SemanticsProperties.Text)?.any { line -> line.text == "2 / 3" } == true
            }
        }
        check(turn.get()==null) { "滑动相册时触发翻篇" }
        val batch = DiaryPhotoLayout.from("", emptyList(), emptyList()).insert(0, 0, refs)
        runOnMainSync { activity.setContent { WarmTheme {
            Column(Modifier.fillMaxSize().systemBarsPadding().imePadding()) {
                RecordEditor(key, true, batch.body, batch.photos, LocalDate.now(), app.photos, false,
                    onBack = {}, onSave = { _,_,_,_,_,_,_,_ -> }, onDelete = null)
            }
        } } }
        fun gaps() = readerNodes().filter {
            it.config.getOrNull(SemanticsProperties.ContentDescription)?.contains("照片后的正文") == true
        }
        for (i in 0..1) {
            val value = (i + 1).toString()
            awaitUi("第 ${i+1} 个照片间隙未能输入") {
                val gap = gaps().getOrNull(i) ?: return@awaitUi false
                val click = gap.config.getOrNull(SemanticsActions.OnClick)?.action ?: return@awaitUi false
                val input = gap.config.getOrNull(SemanticsActions.SetText)?.action ?: return@awaitUi false
                click() && input(AnnotatedString(value))
            }
            awaitUi("第 ${i+1} 个照片间隙输入后焦点或内容不符") {
                val gap = gaps().getOrNull(i) ?: return@awaitUi false
                gap.config.getOrNull(SemanticsProperties.Focused) == true &&
                    gap.config.getOrNull(SemanticsProperties.EditableText)?.text == value
            }
        }
        runOnMainSync { check(activity.moveTaskToBack(true)) }
        awaitUi("编辑页未切到后台") {
            !activity.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)
        }
        targetContext.startActivity(Intent(targetContext, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        awaitUi("返回时焦点没有停在第二张照片后") {
            activity.hasWindowFocus() && activity.lifecycle.currentState == androidx.lifecycle.Lifecycle.State.RESUMED &&
                gaps().indexOfFirst { it.config.getOrNull(SemanticsProperties.Focused) == true } == 1
        }
        val draft = requireNotNull(app.drafts.read(key))
        val reopened = DiaryPhotoLayout.from(draft.getString("body"), draft.strings("photos"), draft.photoOffsets())
        check(reopened.photos == refs && reopened.runs == listOf("", "1", "2", "")) { reopened.runs.toString() }
    } finally {
        runOnMainSync { activity.finish() }
        app.drafts.clear(key)
        refs.forEach(app.photos::remove)
    }
}
