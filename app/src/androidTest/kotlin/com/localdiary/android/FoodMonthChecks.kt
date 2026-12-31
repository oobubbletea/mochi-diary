package com.localdiary.android

import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo as Node
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import com.localdiary.android.data.*
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking

internal fun Instrumentation.verifyFoodMonth() {
    val app = targetContext.applicationContext as DiaryApplication
    check(app.packageName.endsWith(".daycheck"))
    val zone = ZoneId.of("Asia/Shanghai")
    val dec = LocalDate.of(2026,12,22)
    val now = dec.withDayOfMonth(31).atTime(17,0).atZone(zone)
    val clock = JournalClock(emptyFlow()) { now }
    fun id() = UUID.randomUUID().toString()
    fun entry(date: LocalDate, h: Int, m: Int, text: String, details: FoodDetails,
              place: ZoneId = zone) = Thought(id(), date.atTime(h,m).atZone(place).toInstant().toEpochMilli(),
                  place.id, text, true, details)
    fun cup(name: String, shop: String, temp: DrinkTemperature = DrinkTemperature.Hot) =
        FoodDetails(FoodKind.Drink, shop, name, drinkTemperature = temp)
    val original = entry(dec,10,35,"喝完刚好赶上十点五十的车。",cup("燕麦拿铁","巷口咖啡"))
    val apricot = entry(dec.minusDays(3),14,15,"",cup("杏子气泡水","小满",DrinkTemperature.LessIce))
    val tea = entry(dec.minusDays(4),16,25,"",cup("山茶拿铁","山茶小铺").copy(drinkCategory=DrinkType.MilkTea.name))
    val meal = entry(dec,12,30,"想念那碗热汤。",FoodDetails(FoodKind.Meal, "阿禾面馆"))
    val old = entry(dec.minusDays(5),18,0,"刚出炉的蛋挞",FoodDetails())
    val coffee = listOf(
        original,
        entry(dec,15,20,"",cup("柚子美式","山下咖啡",DrinkTemperature.LessIce)),
        entry(dec.minusDays(9),9,6,"",FoodDetails(drinkName="澳白")),
        entry(dec.minusDays(16),12,8,"",cup("桂花拿铁","巷口咖啡")),
        entry(dec.withDayOfMonth(31),22,12,"",cup("冰美式","海岸咖啡",DrinkTemperature.NoIce), ZoneId.of("America/Los_Angeles"))
    )
    val month = coffee + listOf(apricot,tea,meal,old)
    val previous = entry(dec.minusYears(1),10,35,"",cup("去年美式","老店"))
    val next = entry(dec.plusDays(10),0,2,"",cup("明年美式","新店"))
    val earlier = (1..11).flatMap { m ->
        List(listOf(1,3,2,0,4,3,5,2,3,6,4)[m-1]) { n ->
            entry(dec.withMonth(m).withDayOfMonth(n+1),8,12,"",cup("拿铁","巷口咖啡"))
        }
    }
    val meals = month + previous + next + earlier
    val note = original.copy(id=id(),text="等车时看见一只猫，趴在车站的长椅上。",isFood=false,
        foodDetails=FoodDetails(),createdAt=original.createdAt+60_000)
    val diary = DiaryEntry(id(),dec.toEpochDay(),original.createdAt-900_000,"","绕远去喝了一杯咖啡。",moods=listOf("happy"))
    check(foodMonthRecords(meals,2026,12,null) == month)
    check(foodMonthRecords(meals,2026,12,DrinkType.Other) == listOf(apricot))
    check(foodMonthRecords(meals,2026,12,DrinkType.Coffee) == coffee)
    check(foodMonthRecords(meals,2026,12,DrinkType.MilkTea) == listOf(tea))
    check(foodMonthRecords(meals,2026,4,null).isEmpty())

    fun nodes(): List<Node> {
        if (android.os.Build.VERSION.SDK_INT >= 33) uiAutomation.clearCache()
        val all = mutableListOf<Node>()
        fun visit(n: Node?) {
            if(n == null) return
            if(n.isVisibleToUser) all.add(n)
            for(i in 0 until n.childCount) visit(n.getChild(i))
        }
        visit(uiAutomation.rootInActiveWindow?.takeIf { it.packageName?.toString()==app.packageName })
        return all
    }
    fun Node.matches(s: String) = text?.toString()==s || contentDescription?.toString()==s
    fun find(s: String, condition: (Node)->Boolean = { true }): Node {
        val until = SystemClock.uptimeMillis()+20_000
        do {
            nodes().firstOrNull { it.matches(s) && condition(it) }?.let { return it }
            SystemClock.sleep(90)
        } while (SystemClock.uptimeMillis()<until)
        error("Missing $s in "+nodes().mapNotNull { it.text ?: it.contentDescription }.take(35))
    }
    fun tap(s: String) {
        var n=find(s)
        while(!n.isClickable) n=n.parent ?: error("Not clickable: $s")
        check(n.performAction(Node.ACTION_CLICK)) { s }
        SystemClock.sleep(300)
    }
    fun touchColumn(label: String) {
        val box = Rect().apply { find(label).getBoundsInScreen(this) }
        val start = SystemClock.uptimeMillis()
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val ev = MotionEvent.obtain(start,SystemClock.uptimeMillis(),action,box.exactCenterX(),box.exactCenterY(),0)
            try { sendPointerSync(ev) } finally { ev.recycle() }
            SystemClock.sleep(65)
        }
        SystemClock.sleep(420)
    }
    fun capture(name: String) {
        SystemClock.sleep(800)
        check(uiAutomation.rootInActiveWindow?.packageName?.toString()==app.packageName)
        val bmp=checkNotNull(uiAutomation.takeScreenshot())
        try {
            File(app.cacheDir,"annual-$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG,100,it) }
        } finally { bmp.recycle() }
    }
    fun back() {
        sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        SystemClock.sleep(350)
    }
    val dao=app.database.thoughts()
    val diaryDao=app.database.diaries()
    val foodBar="12月，用餐1次，饮品7杯，未分类1条"
    val coffeeBar="12月，咖啡5杯"
    val coffeeTitle="2026年12月 · 咖啡"
    runBlocking {
        (meals + note).forEach { dao.save(it) }
        diaryDao.save(diary)
    }
    val activity=startActivitySync(Intent(app,MainActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as MainActivity
    try {
        runOnMainSync {
            activity.setContent {
                CompositionLocalProvider(LocalJournalClock provides clock) {
                    WarmTheme { DiaryApp(app.database,app.photos,app.maps) }
                }
            }
        }
        tap("总结"); tap("翻开手记"); tap("吃喝")
        find(foodBar)
        check(!find("4月，用餐0次，饮品0杯").isClickable)
        tap(foodBar); find("2026年12月 · 吃喝"); find("阿禾面馆"); back()
        tap("咖啡")
        find(coffeeBar); capture("chart")
        touchColumn(coffeeBar); find(coffeeTitle)
        val times=listOf("冰美式","柚子美式","燕麦拿铁","澳白","桂花拿铁").map { name ->
            Rect().apply { find(name).getBoundsInScreen(this) }.top
        }
        check(times.zipWithNext().all { (a,b) -> b>a })
        check(nodes().none { it.matches("阿禾面馆") || it.matches("去年美式") || it.matches("明年美式") })
        capture("coffee")
        tap("12月22日");find("当天记录");find(note.text);capture("day")
        back();find(coffeeTitle)
        tap("燕麦拿铁");find("饮品记录");find(original.text)
        tap("返回");find(coffeeTitle)
        back();find(coffeeBar)
        tap("日记");find("日记回顾");tap("吃喝");find(coffeeBar)
        tap("生活手记");find("2026 年生活手记");back();find(coffeeBar)
        tap("奶茶");tap("12月，奶茶1杯");find("山茶拿铁");tap("返回")
        tap("其他");tap("12月，其他饮品1杯");find("杏子气泡水");back()
        tap("日记");tap("开心");find(diary.markdown);tap("12月22日");find("当天记录");back()
        find(diary.markdown);back()
        tap("碎碎念");tap("12月，22日1条");tap("22");find(note.text);capture("thought")
        tap("查看当天");find("当天记录");find(diary.markdown);back();find(note.text);back()
        tap("吃喝");tap("咖啡")
        fun year(y:Int) { tap("切换统计年份");tap("$y 年");tap("翻开手记") }
        year(2025);tap("12月，用餐0次，饮品1杯");find("去年美式")
        runBlocking { dao.delete(previous.id) }
        find("没有匹配的记录");find("2025年12月 · 吃喝");back()
        find("这一年还没有吃喝记录")
        year(2026);tap(coffeeBar)
        runBlocking { (meals - meal - old).forEach { dao.delete(it.id) } }
        find("没有匹配的记录");back()
        find("12月，用餐1次，饮品0杯，未分类1条")
        // Local to this composition. The device density, text size and clock are unchanged.
        runOnMainSync {
            val density = Density(activity.window.decorView.width/320f, 1.35f)
            activity.setContent {
                CompositionLocalProvider(LocalJournalClock provides clock, LocalDensity provides density) {
                    WarmTheme {
                        Column(Modifier.fillMaxSize().background(Paper).safeDrawingPadding()) {
                            RecordSummaries(emptyList(),emptyList(),meals,app.photos,{},{},{},2026)
                        }
                    }
                }
            }
        }
        tap("翻开手记")
        val april = "4月，用餐0次，饮品0杯"
        val first = Rect().apply { find(april).getBoundsInScreen(this) }
        val last = Rect().apply { find(foodBar).getBoundsInScreen(this) }
        check(first.bottom <= last.top)
        find(foodBar).performAction(Node.AccessibilityAction.ACTION_SHOW_ON_SCREEN.id)
        SystemClock.sleep(650)
        val full = Rect().apply { find(foodBar).getBoundsInScreen(this) }
        check(full.height() >= first.height() - 2) { "December clipped: $full vs $first" }
        capture("small")
        touchColumn(april);find("吃喝回顾")
        touchColumn(foodBar);find("2026年12月 · 吃喝")
    } finally {
        runOnMainSync { activity.finish() }
        runBlocking {
            (meals + note).forEach { dao.delete(it.id) }
            diaryDao.delete(diary.id)
        }
    }
}
