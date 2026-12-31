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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.localdiary.android.data.*
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

internal fun Instrumentation.verifyDrinkHistory() {
    val zone = ZoneId.of("Asia/Shanghai")
    val noon = LocalDate.of(2026, 8, 1).atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
    fun cup(id: String, offset: Long, order: FoodDetails) =
        Thought(id, noon + offset, zone.id, "", true, order)

    // One stamp book for a chain, separate recipes and last-order notes for its branches.
    val latte = FoodDetails(FoodKind.Drink, "瑞幸咖啡（北门店）", "拿铁", nextOrder = "少冰")
    val first = cup("a", 1, latte).copy(text = "北门")
    val alias = cup("b", 2, latte.copy(shopName = "Luckin Coffee(北门店)"))
    val other = cup("c", 3, latte.copy(shopName = "瑞幸（南门店）", nextOrder = "加冰")).copy(text = "南门")
    val chain = listOf(first, other, alias)
    check(collectDrinkShops(chain).single().orders == listOf(first, alias, other))
    check(repeatOrders(chain + first.copy(id = "gone", createdAt = noon + 4, deletedAt = noon + 5), null) ==
        listOf(other, alias))
    check(previousOrder(chain, latte.shopName, latte.drinkName, null, noon + 4) == "少冰")
    check(previousDrinkNotes(chain, alias.foodDetails.shopName, null, noon + 4) == mapOf("拿铁" to "北门"))
    check(orderShopKey("三号椰") == orderShopKey("Yee3丨三号椰"))
    check(alias.foodDetails.matchesOrder("瑞幸 北门 拿铁"))
    val today = LocalDate.of(2026, 8, 1)
    val mixed = listOf(first.copy(createdAt = noon - 10 * 86_400_000L), other)
    check(drinkPool(mixed, today, null, false) == listOf(other))
    check(drinkPool(mixed, today, null, true).isEmpty())

    val base = "轻舟长堤手作鲜茶与烘焙工作室"
    val north = FoodDetails(FoodKind.Drink, "$base（北门店）", "抹茶白桃燕麦奶盖鲜茶大杯限定装",
        drinkTemperature = DrinkTemperature.LessIce, drinkSugar = DrinkSugar.Three)
    val south = north.copy(shopName = "$base（南门店）", drinkTemperature = DrinkTemperature.Hot)
    val series = List(11) { i ->
        cup("north-$i", i * 1000L, when (i) {
            0 -> north.copy(drinkName = "青茶")
            10 -> north
            else -> north.copy(drinkSugar = DrinkSugar.Half)
        })
    }
    val history = series + cup("south", 9500, south) + List(5) { i ->
        cup("shop-$i", -100L - i, FoodDetails(FoodKind.Drink, "小巷茶铺$i", "果茶$i"))
    }
    check(north.matchesOrder("北门 抹茶　少冰 三分糖") && north.matchesOrder("少冰三分糖"))
    check(!south.matchesOrder("南门 少冰") && !north.matchesOrder("北门 热"))
    check(!latte.matchesOrder("少冰")) // The note for next time is not today's recipe.
    val shops = collectDrinkShops(history)
    val orders = repeatOrders(history, null)
    check(shops.first().usualDrink() == UsualDrink(series.last(), 10))
    check(shops.filter { it.matchesShop("南门 抹茶") }.single().title == south.shopName)
    check(orders.take(2).map { it.foodDetails } == listOf(north, south))

    val screen = startActivitySync(Intent(targetContext, MainActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
    fun root(view: View): RootForTest? {
        if (view is RootForTest) return view
        if (view is ViewGroup) for (i in 0 until view.childCount) root(view.getChildAt(i))?.let { return it }
        return null
    }
    fun show(name: String, scale: Float = 1.5f, content: @Composable ColumnScope.() -> Unit) {
        val ready = CountDownLatch(1)
        runOnMainSync {
            screen.setContent {
                key(name) {
                    BoxWithConstraints(Modifier.fillMaxSize().systemBarsPadding()) {
                        CompositionLocalProvider(LocalDensity provides Density(constraints.maxWidth / 320f, scale)) {
                            WarmTheme {
                                Column(Modifier.fillMaxSize().background(Paper)
                                    .onGloballyPositioned { ready.countDown() }.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
                            }
                        }
                    }
                }
            }
        }
        check(ready.await(10, TimeUnit.SECONDS)) { name }
        waitForIdleSync()
        SystemClock.sleep(700)
    }
    fun inspect(block: SemanticsOwner.() -> Unit) {
        var failure: Throwable? = null
        runOnMainSync {
            failure = runCatching { checkNotNull(root(screen.window.decorView)).semanticsOwner.block() }
                .exceptionOrNull()
        }
        failure?.let { throw it }
    }
    fun SemanticsOwner.layouts(text: String) = getAllSemanticsNodes(false).filter { node ->
        node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == text } == true
    }.map { node ->
        val results = mutableListOf<TextLayoutResult>()
        check(node.config[SemanticsActions.GetTextLayoutResult].action!!.invoke(results))
        results.single()
    }
    fun SemanticsOwner.tap(label: String) {
        val node = getAllSemanticsNodes(true).single {
            it.config.getOrNull(SemanticsActions.OnClick) != null &&
                (it.config.getOrNull(SemanticsProperties.Text)?.any { t -> t.text == label } == true ||
                    label in it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty())
        }
        check(node.config[SemanticsActions.OnClick].action!!.invoke())
    }
    fun search() {
        inspect {
            val action = getAllSemanticsNodes(false).mapNotNull { it.config.getOrNull(SemanticsActions.SetText) }.single()
            check(action.action!!.invoke(AnnotatedString("南门 抹茶")))
        }
        waitForIdleSync()
        SystemClock.sleep(350)
    }
    fun capture(name: String) {
        val bitmap = checkNotNull(uiAutomation.takeScreenshot())
        try {
            File(targetContext.cacheDir, "drink-history-$name.png").outputStream().use {
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
        } finally { bitmap.recycle() }
    }

    try {
        var sugar: DrinkSugar? = null
        show("options", 2f) {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                FoodSlip(true, {}, {}) {
                    DrinkChoices(DrinkType.MilkTea, true) {}
                    TemperatureOptions(north.drinkTemperature, true) {}
                    SugarOptions(north.drinkSugar, true) { sugar = it }
                }
                Spacer(Modifier.height(12.dp))
                DrinkTicket(series.last())
            }
        }
        capture("options")
        inspect {
            val labels = DrinkTemperature.entries.map { it.label } + DrinkSugar.entries.map { it.label } +
                DrinkType.entries.map { it.label }
            for (label in labels) {
                val result = layouts(label).single()
                // Unmerged semantics can report the entire cell as the paragraph
                // width. Check the glyphs against the rendered text box instead.
                check(result.lineCount == 1 && !result.didOverflowHeight && !result.isLineEllipsized(0)) { label }
                for (i in label.indices) {
                    val glyph = result.getBoundingBox(i)
                    check(glyph.width > 0 && glyph.left >= -1 && glyph.right <= result.size.width + 1) { label }
                }
            }
            check(layouts("北门店").single().getBoundingBox(0).width > 0)
            tap("七分糖")
            check(sugar == DrinkSugar.Seven)
        }

        var selected: FoodDetails? = null
        show("orders") {
            SummaryHeading("再来一杯", {})
            RepeatDrinkList(orders) { selected = it }
        }
        capture("orders")
        inspect {
            for (text in listOf(north.shopName, south.shopName, north.drinkName)) {
                val layout = layouts(text).first()
                check(layout.lineCount == 1 && layout.layoutInput.overflow == TextOverflow.MiddleEllipsis)
                val suffix = if (text.endsWith("店）")) base.length + 1 else text.length - 3
                check(layout.getBoundingBox(0).width > 0 && layout.getBoundingBox(suffix).width > 0)
            }
            check(layouts("少冰 · 三分糖").isNotEmpty() && layouts("热 · 三分糖").isNotEmpty())
        }
        search()
        inspect {
            check(layouts(north.shopName).isEmpty())
            tap(south.shopName)
            check(selected == south)
        }

        var picked: DrinkShop? = null
        show("shops") {
            SummaryHeading("全部店铺", {})
            ShopStamps(shops) { picked = it }
        }
        capture("shops")
        inspect { check(layouts("北门店").size == 1 && layouts("南门店").size == 1) }
        search()
        inspect {
            check(layouts("北门店").isEmpty())
            tap("南门店")
            check(picked?.title == south.shopName)
        }

        var visited: Thought? = null
        var start: RecordStart? = null
        val shortcuts = RecordShortcuts({ start = it }, {}, {}, {}, lazy { emptyList() }, lazy { emptyMap() })
        show("stamps") {
            CompositionLocalProvider(LocalShortcuts provides shortcuts) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    DrinkPage(shops.first()) { visited = it }
                }
            }
        }
        capture("stamps")
        inspect {
            tap("常点")
            check(visited == series.last())
            tap("回看第一杯 · 8月1日")
            check(visited == series.first())
            tap("再喝一杯")
            check(start?.kind == RecordKind.Food && start?.drink == north)
        }

        val usual = listOf(
            latte.copy(drinkName="生椰拿铁", drinkTemperature=DrinkTemperature.LessIce, drinkSugar=DrinkSugar.Three),
            latte.copy(shopName="瑞幸咖啡（南门店）", drinkName="生椰拿铁", drinkTemperature=DrinkTemperature.Hot, drinkSugar=DrinkSugar.None),
            FoodDetails(FoodKind.Drink,"喜茶","多肉葡萄",drinkTemperature=DrinkTemperature.LessIce),
            FoodDetails(FoodKind.Drink,"卡旺卡","手剥大橘",drinkSugar=DrinkSugar.Half),
            FoodDetails(FoodKind.Drink,"一点点","四季奶青",drinkTemperature=DrinkTemperature.NoIce),
            FoodDetails(FoodKind.Drink,"巷口咖啡","燕麦拿铁",drinkTemperature=DrinkTemperature.Hot),
            FoodDetails(FoodKind.Drink,"三号椰","椰子水")
        )
        val visits = usual.mapIndexed { i, order -> cup("recipe-$i", -i.toLong(), order) }
        val chainShop = collectDrinkShops(visits).first()
        check(chainShop.orders.size==2 && chainShop.matchesShop("北门 少冰"))
        check(!chainShop.matchesShop("南门 少冰"))
        show("recipes",1f) {
            SummaryHeading("再来一杯", {})
            RepeatDrinkList(repeatOrders(visits,null)) { selected=it }
        }
        capture("recipes")
        inspect {
            tap(usual[1].shopName)
            check(selected==usual[1])
        }
    } finally { runOnMainSync { screen.finish() } }
}
