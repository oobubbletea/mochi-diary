package com.localdiary.android

import android.app.Instrumentation
import android.content.Intent
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.*
import com.localdiary.android.data.*
import java.time.ZoneId
import java.time.LocalDate

internal fun Instrumentation.verifyYearStats(preview:Boolean=false) {
    val app = targetContext.applicationContext as DiaryApplication
    val activity = startActivitySync(Intent(targetContext, MainActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
    fun root(view: View): RootForTest? {
        if (view is RootForTest) return view
        if (view is ViewGroup) for (i in 0 until view.childCount) root(view.getChildAt(i))?.let { return it }
        return null
    }
    fun hasLabel(node: SemanticsNode, label: String) =
        node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == label } == true ||
            label in node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
    fun find(label: String): SemanticsNode? {
        var node: SemanticsNode? = null
        runOnMainSync {
            node = root(activity.window.decorView)?.semanticsOwner?.getAllSemanticsNodes(true)?.firstOrNull { hasLabel(it, label) }
        }
        return node
    }
    fun awaitLabel(label: String): SemanticsNode {
        val end = SystemClock.uptimeMillis() + 4500
        do {
            find(label)?.let { return it }
            SystemClock.sleep(80)
        } while (SystemClock.uptimeMillis() < end)
        error("未显示：$label")
    }
    val zone = ZoneId.of("Asia/Shanghai")
    fun thought(id: String, date: LocalDate) = Thought(id, date.atStartOfDay(zone).toInstant().toEpochMilli(), zone.id, "随记")
    val leapDay = LocalDate.of(2024, 2, 29)
    val items = (1..3).map { thought("leap-$it", leapDay) } + thought("jan", LocalDate.of(2024, 1, 1)) +
        thought("next", LocalDate.of(2025, 1, 1))
    val drinks = (1..12).map { i ->
        val shop = if (i <= 7) "店$i" else "店1"
        val drink = "饮品" + (if (i == 12) 1 else i).toString().padStart(2, '0')
        thought("drink-$i", leapDay).copy(isFood = true, foodDetails = FoodDetails(FoodKind.Drink, shop, drink))
    }
    try {
        val branches = listOf("瑞幸", "瑞幸咖啡（万象城店）", "Luckin Coffee", "小店", "小店（南山店）").mapIndexed { i, shop ->
            thought("order-$i", leapDay).copy(isFood = true,
                foodDetails = FoodDetails(FoodKind.Drink, shop, if (i == 2) "奶茶" else "拿铁"))
        }
        val grouped = collectDrinkShops(branches)
        check(grouped.size == 3 && grouped.first().title == "瑞幸" && grouped.first().orders.size == 3)
        val orders = branches + branches.first().copy(id = "past", createdAt = thought("old", leapDay.minusYears(1)).createdAt)
        check(rankedDrinkOrders(orders, 2024, null, true, "瑞幸") == branches.take(3))
        check(rankedDrinkOrders(orders, 2024, DrinkType.Coffee, true, "瑞幸") == branches.take(2))
        check(rankedDrinkOrders(orders, 2024, null, false, "拿铁").size == 4)
        check(branches[1].foodDetails.shopName == "瑞幸咖啡（万象城店）")
        runOnMainSync { activity.setContent { WarmTheme { Column { SummaryBody { FoodYearStatsContent(branches) } } } } }
        awaitLabel("3 次")
        runOnMainSync { activity.setContent { WarmTheme { Column {
            DiaryYearSummary(emptyList(), 2024) {}
        } } } }
        awaitLabel("这一年的心情")
        val opened=java.util.concurrent.atomic.AtomicReference<String>()
        val y=LocalDate.now().year
        val codes=listOf("storm+humid","sun+melt","rain+cool","storm+melt","sun+melt","sun+cool","snow+cold")
        val diaries=codes.mapIndexed { i, code ->
            DiaryEntry("sample$i",LocalDate.of(y,1,i+1).toEpochDay(),0L,"","例子",weather=code)
        }
        fun capture(name:String) {
            if (!preview) return
            SystemClock.sleep(1500)
            runOnMainSync {
                val view=activity.window.decorView
                val image=android.graphics.Bitmap.createBitmap(view.width,view.height,android.graphics.Bitmap.Config.ARGB_8888)
                view.draw(android.graphics.Canvas(image))
                java.io.File(app.cacheDir,name+".png").outputStream().use {
                    image.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)
                }
                image.recycle()
            }
        }
        runOnMainSync { activity.setContent { WarmTheme {
            Column(Modifier.fillMaxSize().background(Paper).safeDrawingPadding()) {
                RecordSummaries(diaries,emptyList(),emptyList(),app.photos,{},{opened.set(it.id)},{})
            }
        } } }
        awaitLabel("共 7 天  ·  雨天 3 天")
        SystemClock.sleep(700)
        uiAutomation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
        SystemClock.sleep(500)
        capture("annual-preview")
        fun tap(label:String) {
            val item=awaitLabel(label)
            runOnMainSync {
                var current: SemanticsNode? = item
                while(current!=null && current!!.config.getOrNull(SemanticsActions.OnClick)==null)current=current!!.parent
                check(current?.config?.getOrNull(SemanticsActions.OnClick)?.action?.invoke()==true)
            }
        }
        tap("下这么大的雨还这么热。")
        check(opened.get()=="sample3")
        tap("热化了")
        awaitLabel("$y 年 · 热化了")
        if(preview) {
            runOnMainSync { activity.setContent { WarmTheme {
                Column(Modifier.fillMaxSize().background(Paper).safeDrawingPadding(), verticalArrangement=Arrangement.Center) {
                    listOf(Pose.Seek,Pose.Blank,Pose.Flip,Pose.SealBox).forEach {
                        MemoryCompanion(it, Modifier.width(174.dp).align(androidx.compose.ui.Alignment.CenterHorizontally))
                    }
                }
            } } }
            capture("pose-preview")
        }
        check(find("这一年常写的词") == null)
        runOnMainSync { activity.setContent { WarmTheme { Column {
            ThoughtYearSummary(items, app.photos, 2024, {}, {})
        } } } }
        awaitLabel("2月，29日3条")
        awaitLabel("1月，1日1条")
        awaitLabel("3月，没有记录")
        awaitLabel("最多 3 条 / 天")
        awaitLabel("每月记录")
        val january = LocalDate.of(2024, 1, 8)
        val food = drinks + listOf(
            thought("meal", leapDay).copy(isFood = true, foodDetails = FoodDetails(FoodKind.Meal)),
            thought("old-drink", january).copy(isFood = true, foodDetails = FoodDetails(drinkName = "饮品01")),
            thought("old-food", january).copy(isFood = true)
        )
        runOnMainSync { activity.setContent { WarmTheme { Column { SummaryBody { FoodYearStatsContent(food) } } } } }
        awaitLabel("2月，用餐1次，饮品12杯")
        awaitLabel("1月，用餐0次，饮品1杯，未分类1条")
        awaitLabel("店1")
        awaitLabel("店5")
        check(find("店6") == null && find("店7") == null)
        awaitLabel("饮品01")
        awaitLabel("饮品10")
        check(find("饮品11") == null)
        awaitLabel("6 次")
        awaitLabel("3 杯")
    } finally { runOnMainSync { activity.finish() } }
}
