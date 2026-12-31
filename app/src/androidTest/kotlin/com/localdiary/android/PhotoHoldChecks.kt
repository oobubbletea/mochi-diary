package com.localdiary.android

import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo as Node
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import java.io.ByteArrayOutputStream
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList

internal fun Instrumentation.verifyPhotoHold() {
    val app = targetContext.applicationContext as DiaryApplication
    check(app.packageName.endsWith(".daycheck"))
    val screen = startActivitySync(Intent(app, MainActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
    val refs = mutableListOf<String>()
    val actions = CopyOnWriteArrayList<String>()
    fun show(content: @Composable () -> Unit) {
        runOnMainSync { screen.setContent {
            WarmTheme { Column(Modifier.fillMaxSize().safeDrawingPadding()) { content() } }
        } }
        waitForIdleSync()
    }
    fun find(node: Node?, label: String): Node? {
        if (node == null) return null
        if (node.isVisibleToUser && (node.text?.toString() == label || node.contentDescription?.toString() == label))
            return node
        for (i in 0 until node.childCount) find(node.getChild(i), label)?.let { return it }
        return null
    }
    fun await(label: String): Node {
        val deadline = SystemClock.uptimeMillis() + 10_000
        do {
            if (android.os.Build.VERSION.SDK_INT >= 33) uiAutomation.clearCache()
            find(uiAutomation.rootInActiveWindow, label)?.let { return it }
            SystemClock.sleep(75)
        } while (SystemClock.uptimeMillis() < deadline)
        error("Missing $label")
    }
    fun press(label: String, hold: Boolean = false) {
        val action = if (hold) Node.ACTION_LONG_CLICK else Node.ACTION_CLICK
        var node: Node? = await(label)
        while (node != null) {
            if ((if (hold) node.isLongClickable else node.isClickable) && node.performAction(action)) {
                waitForIdleSync()
                return
            }
            node = node.parent
        }
        error("Missing action $action on $label")
    }
    try {
        val image = Bitmap.createBitmap(240, 100, Bitmap.Config.ARGB_8888)
        val bytes = ByteArrayOutputStream()
        try { check(image.compress(Bitmap.CompressFormat.PNG, 100, bytes)) } finally { image.recycle() }
        repeat(2) {
            refs += app.photos.restoreDraftPhoto(UUID.randomUUID().toString(), bytes.size().toLong()) {
                bytes.toByteArray().inputStream()
            }
        }
        show {
            DiaryPhotoNote(refs[0], app.photos, true, onView = { actions.add("view") },
                onMove = { actions.add("move") }, onRemove = { actions.add("remove") },
                crop = { actions.add("crop") })
        }
        press("日记照片")
        press("日记照片", hold = true)
        await("移除照片")
        check(actions.toList() == listOf("view"))
        press("移到光标处")
        press("照片选项")
        press("裁剪照片")
        check(actions.toList() == listOf("view", "move", "crop"))

        val group = DiaryPhotoLayout(listOf(""), emptyList()).insertGallery(0, 0, refs)
            .pieces().filterIsInstance<DiaryPiece.Gallery>().single()
        show {
            DiaryPhotoGallery(group, app.photos, { actions.add("view") }, initialRef = refs[1],
                unfold = { actions.add("unfold") }, move = { actions.add("move") },
                crop = { actions.add(it) })
        }
        await("2 / 2")
        press("日记照片", hold = true)
        press("裁剪照片")
        press("照片组排版")
        press("上下铺开")
        check(actions.toList() == listOf("view", "move", "crop", refs[1], "unfold"))
    } finally {
        runOnMainSync { screen.finish() }
        refs.forEach(app.photos::discardDraftPhoto)
    }
}
