package com.localdiary.android

import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.localdiary.android.data.*
import java.io.File

internal fun Instrumentation.verifyCompactDrink() {
    val screen = startActivitySync(Intent(targetContext, MainActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
    fun root(view: View): RootForTest? {
        if (view is RootForTest) return view
        if (view is ViewGroup) for (i in 0 until view.childCount) root(view.getChildAt(i))?.let { return it }
        return null
    }
    val prefix = "深南大道社区精品咖啡烘焙工作室"
    val north = FoodDetails(FoodKind.Drink, "$prefix（北门店）", "燕麦拿铁",
        drinkTemperature = DrinkTemperature.LessIce, drinkSugar = DrinkSugar.Three)
    val south = north.copy(shopName = "$prefix（南门店）")
    val short = FoodDetails(FoodKind.Drink, "巷口咖啡", "美式")
    fun verify(scale: Float, order: FoodDetails, other: FoodDetails, file: String) {
        val drinks = listOf(order, short, other).mapIndexed { i, drink ->
            Thought("cup-$i", 1000L-i, "Asia/Shanghai", "", true, drink)
        }
        var picked: FoodDetails? = null
        var shop: String? = null
        val ready = CountDownLatch(1)
        runOnMainSync {
            screen.setContent {
                key(scale) {
                    BoxWithConstraints(Modifier.fillMaxSize().systemBarsPadding()) {
                        CompositionLocalProvider(LocalDensity provides Density(constraints.maxWidth / 320f, scale)) {
                            WarmTheme {
                                Column(Modifier.fillMaxSize().background(Paper).onGloballyPositioned { ready.countDown() },verticalArrangement=Arrangement.spacedBy(16.dp)) {
                                    Box(Modifier.padding(start=16.dp,end=16.dp,top=16.dp)) {
                                        FoodSlip(true, {}, {}) {
                                            RepeatDrink(drinks, null) { picked = it }
                                            FoodNameField(FoodField.Drink, "", {}, true, true) {}
                                            FoodNameField(FoodField.Shop, "", {}, true, false) {}
                                        }
                                    }
                                    FoodHistoryBar(drinks, FoodField.Shop, prefix, "", emptyMap()) { shop = it }
                                }
                            }
                        }
                    }
                }
            }
        }
        // A cold start may still be drawing the onboarding screen even after
        // the main queue goes idle. Wait for the actual receipt before capture.
        check(ready.await(10, TimeUnit.SECONDS)) { "Drink receipt not visible" }
        waitForIdleSync()
        SystemClock.sleep(600)
        val image = checkNotNull(uiAutomation.takeScreenshot())
        try {
            File(targetContext.cacheDir, file).outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
        } finally { image.recycle() }
        var failure: Throwable? = null
        runOnMainSync {
            failure = runCatching {
                val owner = checkNotNull(root(screen.window.decorView)).semanticsOwner
                val nodes = owner.getAllSemanticsNodes(false)
                fun layouts(text: String) = nodes.filter { node ->
                    node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == text } == true
                }.map { node ->
                    val output = mutableListOf<TextLayoutResult>()
                    check(node.config[SemanticsActions.GetTextLayoutResult].action!!.invoke(output))
                    output.single()
                }
                val longNames = layouts(north.shopName) + layouts(south.shopName)
                check(longNames.size >= 3)
                longNames.forEach { result ->
                    check(result.lineCount == 1 && result.layoutInput.overflow == TextOverflow.MiddleEllipsis)
                    check(result.getBoundingBox(0).width > 0 && result.getBoundingBox(prefix.length+1).width > 0)
                }
                check(!layouts(short.shopName).single().isLineEllipsized(0))
                check(layouts("少冰 · 三分糖").size == 2)
                val clicks = owner.getAllSemanticsNodes(true).filter { it.config.getOrNull(SemanticsActions.OnClick) != null }
                fun SemanticsNode.labels() = config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
                val repeat = clicks.first { order.shopName in it.labels() && order.drinkName in it.labels() }
                val history = clicks.first { it.labels() == listOf(north.shopName) }
                check(repeat.config[SemanticsActions.OnClick].action!!.invoke() && picked == order)
                check(history.config[SemanticsActions.OnClick].action!!.invoke() && shop == north.shopName)
            }.exceptionOrNull()
        }
        failure?.let { throw it }
    }
    try {
        verify(1f, north, south, "drink-narrow.png")
        verify(1.5f, south, north, "drink-large.png")
    } finally { runOnMainSync { screen.finish() } }
}
