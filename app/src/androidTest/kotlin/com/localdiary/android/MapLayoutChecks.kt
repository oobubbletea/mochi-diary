package com.localdiary.android

import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.localdiary.android.data.DiaryEntry
import com.localdiary.android.data.Thought
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt
import org.mapsforge.map.android.view.MapView

internal fun Instrumentation.verifyMapLayout() {
    val app = targetContext.applicationContext as DiaryApplication
    check(app.packageName.endsWith(".daycheck"))
    val shots = File(app.cacheDir, "map-layout").apply { mkdirs() }
    val day = LocalDate.of(2027, 12, 30)
    val zone = ZoneId.of("Asia/Shanghai")
    fun noon(value: LocalDate) = value.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
    val point = Place(64.146, -21.942, "小码头")
    val diary = DiaryEntry("layout-first", day.toEpochDay(), noon(day), "靠岸", "傍晚抵达",
        latitude = point.lat, longitude = point.lon, placeName = point.name)
    val next = day.plusDays(1)
    val note = Thought("layout-last", noon(next), zone.id, "风起了",
        latitude = point.lat, longitude = point.lon, placeName = point.name)
    val screen = startActivitySync(Intent(targetContext, HealthDataNoticeActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as HealthDataNoticeActivity
    val prefs = app.getSharedPreferences("basemap", 0)
    val previous = prefs.getString("provider", null)
    fun <T> findView(view: View, type: Class<T>): T? {
        if (type.isInstance(view)) return type.cast(view)
        if (view is ViewGroup) for (i in 0 until view.childCount) {
            findView(view.getChildAt(i), type)?.let { return it }
        }
        return null
    }
    fun inspect(block: (SemanticsOwner) -> Unit) {
        var failure: Throwable? = null
        runOnMainSync {
            failure = runCatching {
                block(checkNotNull(findView(screen.window.decorView, RootForTest::class.java)).semanticsOwner)
            }.exceptionOrNull()
        }
        failure?.let { throw it }
    }
    fun settle() {
        waitForIdleSync()
        SystemClock.sleep(300)
        waitForIdleSync()
    }
    fun SemanticsOwner.visible(label: String, merged: Boolean = true): SemanticsNode =
        getAllSemanticsNodes(merged).firstOrNull { node ->
            !node.boundsInWindow.isEmpty && (label in node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() ||
                node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == label } == true)
        } ?: error("地图窗口中找不到 $label")

    fun checkWindow(name: String, width: Int, height: Int, scale: Float) {
        val area = android.graphics.Rect()
        val ready = CountDownLatch(1)
        var density = 0f
        var opened: String? = null
        runOnMainSync {
            screen.setContent {
                key(name) {
                    BoxWithConstraints(Modifier.fillMaxSize().systemBarsPadding(), contentAlignment = Alignment.Center) {
                        density = minOf(constraints.maxWidth.toFloat() / width, constraints.maxHeight.toFloat() / height)
                        CompositionLocalProvider(LocalDensity provides Density(density, scale)) {
                            WarmTheme {
                                Column(Modifier.size(width.dp, height.dp).background(Paper).onGloballyPositioned {
                                    val pos = it.positionOnScreen()
                                    val x = pos.x.roundToInt()
                                    val y = pos.y.roundToInt()
                                    area.set(x, y, x + it.size.width, y + it.size.height)
                                    ready.countDown()
                                }) {
                                    DiaryMapScreen(app.maps, listOf(diary), listOf(note), emptyList(), app.photos,
                                        null, {}, { error("误触地图下载") }) { opened = it.key }
                                }
                            }
                        }
                    }
                }
            }
        }
        check(ready.await(10, TimeUnit.SECONDS))
        settle()
        fun shot(state: String) {
            val full = checkNotNull(uiAutomation.takeScreenshot())
            try {
                val crop = Bitmap.createBitmap(full, area.left, area.top, area.width(), area.height())
                try {
                    File(shots, "$name-$state.png").outputStream().use {
                        check(crop.compress(Bitmap.CompressFormat.PNG, 100, it))
                    }
                } finally { if (crop !== full) crop.recycle() }
            } finally { full.recycle() }
        }
        // A semantics click alone can succeed on a fully covered target.
        // Tap through the window at the visible bounds and check the result.
        fun tap(label: String) {
            var box = Rect.Zero
            inspect { owner ->
                val node = owner.visible(label)
                check(node.config.getOrNull(SemanticsActions.OnClick) != null)
                box = node.boundsInWindow
                check(box.width >= 36 * density && box.height >= 36 * density) { "$name $label $box" }
            }
            val down = SystemClock.uptimeMillis()
            for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, box.center.x, box.center.y, 0)
                event.source = android.view.InputDevice.SOURCE_TOUCHSCREEN
                try { runOnMainSync { screen.window.decorView.dispatchTouchEvent(event) } } finally { event.recycle() }
                SystemClock.sleep(35)
            }
            settle()
        }
        fun scroll(dp: Float) {
            inspect { owner ->
                val panel = owner.getAllSemanticsNodes(false).single {
                    it.config.getOrNull(SemanticsProperties.VerticalScrollAxisRange) != null
                }
                check(panel.config[SemanticsActions.ScrollBy].action!!.invoke(0f, dp * density))
            }
            settle()
            // Semantics scrollBy animates. A real touch before it settles
            // cancels the fling instead of opening the record.
            var previous = Float.NaN
            var stable = 0
            repeat(40) {
                SystemClock.sleep(100)
                inspect { owner ->
                    val position = owner.getAllSemanticsNodes(false).single {
                        it.config.getOrNull(SemanticsProperties.VerticalScrollAxisRange) != null
                    }.config[SemanticsProperties.VerticalScrollAxisRange].value()
                    stable = if (position == previous) stable+1 else 0
                    previous = position
                }
                if (stable >= 3) return
            }
            error("$name map panel still scrolling")
        }
        fun verifyMap() = inspect { owner ->
            val map = checkNotNull(findView(screen.window.decorView, MapView::class.java))
            check(map.width >= density * 220 && map.height >= density * 170) { "$name 地图尺寸 ${map.width}×${map.height}" }
            val labels = mutableListOf("离线地图", "查看足迹", "定位到我", "© OpenStreetMap 贡献者")
            if (app.maps.installed.value.values.none { it.bounds.contains(point.lat, point.lon) }) labels += "未覆盖 · 下载地图"
            val bounds = labels.associateWith { owner.visible(it).boundsInWindow }
            for ((label, box) in bounds) for ((other, region) in bounds) {
                check(label == other || !box.overlaps(region)) { "$name $label 和 $other 重叠" }
            }
        }
        tap("地图时光机")
        verifyMap()
        inspect { check(it.visible("记录日").config[SemanticsProperties.StateDescription] == day.format(fullDateFormat)) }
        shot("controls")
        tap("下一个记录日")
        inspect { check(it.visible("记录日").config[SemanticsProperties.StateDescription] == next.format(fullDateFormat)) }
        scroll(500f)
        inspect { it.visible("累计 2 条记录") }
        shot("day")
        tap("在地图上查看小码头")
        verifyMap()
        inspect { it.visible("2 个记录日 · 2 条记录") }
        shot("place")
        tap("返回当天足迹")
        scroll(500f)
        inspect { it.visible("累计 2 条记录") }
        shot("return")
        tap(note.text)
        check(opened == note.mapRecord()?.key) { "$name opened $opened, expected ${note.mapRecord()?.key}" }
        scroll(-500f)
        scroll(75f)
        shot("filters")
        inspect { owner ->
            for (label in listOf("全部", "日记", "碎碎念", "吃喝")) {
                val node = owner.visible(label, false)
                val layouts = mutableListOf<TextLayoutResult>()
                check(node.config[SemanticsActions.GetTextLayoutResult].action!!.invoke(layouts))
                val text = layouts.single()
                val box = node.boundsInWindow
                // Unmerged semantics can measure the paragraph at the whole
                // button width even when the centered label wraps its content.
                // Check every glyph and the clipped visible box instead.
                check(text.lineCount == 1 && !text.didOverflowHeight && !text.isLineEllipsized(0) &&
                    text.getLineEnd(0) == label.length && box.height + 1 >= text.size.height) {
                    "$name $label 行数 ${text.lineCount} 排版 ${text.size} 可见 $box"
                }
                val glyphs = label.indices.map { text.getBoundingBox(it) }
                val span = glyphs.maxOf { it.right } - glyphs.minOf { it.left }
                check(glyphs.all { it.width > 0 } && span <= text.size.width + 1 && span <= box.width + 1) {
                    "$name $label 字形 $glyphs 排版 ${text.size} 可见 $box"
                }
            }
        }
        tap("碎碎念")
        scroll(500f)
        inspect { it.visible("累计 1 条记录") }
        tap("退出时光机")
        inspect { it.visible("搜索地点或记录") }
    }
    try {
        check(prefs.edit().putString("provider", "offline").commit())
        // These are usable bounds after the navigation and system bars.
        checkWindow("landscape", 608, 210, 1.5f)
        checkWindow("narrow", 320, 448, 2f)
    } finally {
        try { runOnMainSync { screen.finish() } } finally {
            check(prefs.edit().putString("provider", previous).commit())
        }
    }
}
