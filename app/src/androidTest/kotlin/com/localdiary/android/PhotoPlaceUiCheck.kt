package com.localdiary.android

import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Bundle
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.ui.Modifier
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import kotlin.math.abs

internal fun Instrumentation.verifyPhotoPlaceUi(withLocation: Boolean) {
    val activity = startActivitySync(Intent(targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
    val app = activity.application as DiaryApplication
    val refs = List(2) { UUID.randomUUID().toString() }
    fun awaitNode(label: String, matches: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo {
        fun find(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
            if (node == null) return null
            if (node.isVisibleToUser && matches(node)) return node
            for (i in 0 until node.childCount) find(node.getChild(i))?.let { return it }
            return null
        }
        val end = SystemClock.uptimeMillis() + 25000
        while (SystemClock.uptimeMillis() < end) {
            if (android.os.Build.VERSION.SDK_INT >= 33) uiAutomation.clearCache()
            find(uiAutomation.rootInActiveWindow)?.let { return it }
            SystemClock.sleep(150)
        }
        error("Missing: " + label)
    }
    fun click(label: String) {
        var node: AccessibilityNodeInfo? = awaitNode(label) { it.text?.toString() == label || it.contentDescription?.toString() == label }
        while (node != null) {
            if (node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return
            node = node.parent
        }
        error("Cannot click " + label)
    }
    fun checkLocationField() {
        val saved = CompletableFuture<Place?>()
        runOnMainSync { activity.setContent { WarmTheme { Column(Modifier.systemBarsPadding()) {
            PlacePicker(app.maps, emptyList(), null, {}, { saved.complete(it) })
        } } } }
        click("使用当前位置")
        val field = awaitNode("resolved name in editable field") {
            it.isEditable && it.text?.contains("南方科技大学") == true
        }
        val args = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "图书馆自习区") }
        check(field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args))
        click("使用此地点")
        check(saved.get(5, TimeUnit.SECONDS)?.name == "图书馆自习区")
    }
    try {
        if (withLocation) checkLocationField()
        for ((i, ref) in refs.withIndex()) {
            val bmp = if (i == 0) Bitmap.createBitmap(300,400,Bitmap.Config.ARGB_8888) else Bitmap.createBitmap(400,300,Bitmap.Config.ARGB_8888)
            val f = app.photos.readableFile(ref)
            f.parentFile!!.mkdirs()
            f.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bmp.recycle()
        }
        fun showPhotos(index: Int) {
            runOnMainSync { activity.setContent { WarmTheme { Column(Modifier.systemBarsPadding()) {
                PhotoStrip(app.photos, refs, 80, {}, numberPhotos = true)
                DiaryPhotoNote(refs[index], app.photos, true, {}, {}, {})
            } } } }
        }
        fun checkRatio(label: String, ratio: Float) {
            awaitNode(label) { node ->
                val rect = Rect().also { node.getBoundsInScreen(it) }
                node.contentDescription?.contains(label) == true && rect.height() > 0 &&
                    abs(rect.width().toFloat() / rect.height() - ratio) < 0.02
            }
        }
        showPhotos(0)
        checkRatio("引用照片 1", 0.75f)
        checkRatio("引用照片 2", 4f/3f)
        checkRatio("日记照片", 0.75f)
        showPhotos(1)
        checkRatio("日记照片", 4f/3f)
    } finally {
        runOnMainSync { activity.finish() }
        refs.forEach { app.photos.readableFile(it).delete() }
    }
}
