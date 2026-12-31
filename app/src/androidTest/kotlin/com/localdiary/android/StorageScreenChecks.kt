package com.localdiary.android

import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo as Node
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import java.io.File
import java.util.UUID

// Only the isolated UI build can confirm a cleanup.
internal fun Instrumentation.verifyStorageUi() {
    val app = targetContext.applicationContext as DiaryApplication
    check(app.packageName.endsWith(".daycheck") && app.oldCache().isEmpty())
    val id = UUID.randomUUID()
    val old = System.currentTimeMillis() - 172_800_000L
    val recording = File(app.cacheDir, "journal-recording-$id.m4a")
    val work = File(app.filesDir, "attachment-work").apply { mkdirs() }
    val partial = File(work, "$id.part")
    val screen = startActivitySync(Intent(app, MainActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
    fun find(label: String): Node {
        val end = SystemClock.uptimeMillis() + 30_000
        fun visit(node: Node?): Node? {
            if (node == null) return null
            if (node.isVisibleToUser && node.text?.lineSequence()?.any { it == label } == true) return node
            for (i in 0 until node.childCount) visit(node.getChild(i))?.let { return it }
            return null
        }
        while (SystemClock.uptimeMillis() < end) {
            uiAutomation.clearCache()
            visit(uiAutomation.rootInActiveWindow)?.let { return it }
            SystemClock.sleep(120)
        }
        error("Missing $label")
    }
    fun button(label: String): Node {
        var row = find(label)
        while (!row.isClickable) row = row.parent ?: error("Not clickable $label")
        return row
    }
    fun click(label: String) {
        val row = button(label)
        check(row.isEnabled && row.performAction(Node.ACTION_CLICK)) { "Could not click $label" }
        SystemClock.sleep(400)
    }
    fun screenshot(label: String) {
        SystemClock.sleep(500)
        val image = checkNotNull(uiAutomation.takeScreenshot())
        try {
            File(app.cacheDir, "storage-$label.png").outputStream().use {
                check(image.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
        } finally { image.recycle() }
    }
    try {
        recording.writeBytes(ByteArray(128 * 1024))
        partial.writeBytes(ByteArray(72 * 1024))
        check(recording.setLastModified(old) && partial.setLastModified(old))
        check(app.disposableFiles().toSet() == setOf(recording, partial))
        runOnMainSync {
            screen.setContent {
                WarmTheme {
                    CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1.25f)) {
                        Column(Modifier.fillMaxSize().background(Paper).systemBarsPadding()) {
                            StoragePage(app.maps, {}, {})
                        }
                    }
                }
            }
        }
        find("查看草稿箱")
        find(204800L.space())
        screenshot("usage")
        click("清理旧缓存")
        find("未插入的录音")
        screenshot("review")
        click("清理")
        find("已清理 " + 73728L.space())
        check(recording.length() == 131072L && !partial.exists())
        find(131072L.space())
        click("清理旧缓存")
        check(!button("清理").isEnabled)
        click("未插入的录音")
        click("清理")
        find("已清理 " + 131072L.space())
        check(!recording.exists())
    } finally {
        runOnMainSync { screen.finish() }
        recording.delete()
        partial.delete()
    }
}
