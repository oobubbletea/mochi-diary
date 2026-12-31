package com.localdiary.android

import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo as Node
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.room.Room
import com.localdiary.android.data.DiaryDatabase
import com.localdiary.android.data.DiaryEntry
import com.localdiary.android.data.Keepsake
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

internal fun Instrumentation.verifyWishDateUi() {
    val today = LocalDate.now()
    val yesterday = today.minusDays(1)
    val start = yesterday.atStartOfDay(ZoneId.systemDefault())
    val sample = Keepsake("walk", "wish", "和小禾去海边看日落", "想等到天空变成橘子汽水的颜色。",
        createdAt = start.minusWeeks(1).toInstant().toEpochMilli())
    val diary = DiaryEntry("beach", yesterday.toEpochDay(), start.plusHours(18).toInstant().toEpochMilli(),
        "", "太阳刚好沉进两艘船中间。")
    val rows = revisitRecords(listOf(diary), emptyList())
    val wish = mutableStateOf(sample)
    var linkAttempts = 0
    var draft: RecordStart? = null
    val shortcuts = RecordShortcuts({ draft = it }, {}, {}, {}, lazy { emptyList() }, lazy { emptyMap() })
    fun find(n: Node?, label: String): Node? {
        if (n == null) return null
        if (n.text?.contains(label) == true || n.contentDescription?.contains(label) == true) return n
        for (i in 0 until n.childCount) find(n.getChild(i), label)?.let { return it }
        return null
    }
    fun await(label: String): Node {
        repeat(110) {
            uiAutomation.clearCache()
            find(uiAutomation.rootInActiveWindow, label)?.let { return it }
            SystemClock.sleep(100)
        }
        error("Missing $label")
    }
    fun tap(label: String) {
        var n = await(label)
        while (!n.isClickable) n = n.parent ?: error("Not clickable $label")
        check(n.performAction(Node.ACTION_CLICK)) { "Failed $label" }
        SystemClock.sleep(430)
        runOnMainSync {}
    }
    fun shot(name: String) {
        SystemClock.sleep(450)
        val image = checkNotNull(uiAutomation.takeScreenshot())
        try {
            File(targetContext.cacheDir, "wish-date-$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
        } finally { image.recycle() }
    }
    val screen = startActivitySync(Intent(targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
    try {
        runOnMainSync { screen.setContent {
            WarmTheme {
                CompositionLocalProvider(LocalShortcuts provides shortcuts) {
                    Column(Modifier.fillMaxSize().background(Paper).safeDrawingPadding()) {
                        WishDetail(wish.value, rows, false, { _, _ -> }, {}, {}, { next, saved ->
                            // Simulate a failed first submission. No success callback on failure.
                            if (next.recordKeys == wish.value.recordKeys || ++linkAttempts > 1) {
                                wish.value = next
                                saved()
                            }
                        }, {})
                    }
                }
            }
        } }
        tap("我做到了")
        await("已完成")
        check(wish.value.wishDay() == today)
        tap("已完成")
        await("完成日期")
        if (today.plusDays(1).month == today.month) {
            val future=await("${today.year}年${today.monthValue}月${today.dayOfMonth + 1}日")
            check(!future.isClickable && !future.performAction(Node.ACTION_CLICK))
            await("完成日期");check(wish.value.wishDay()==today)
        }
        if (yesterday.month != today.month) tap("上个月")
        shot("calendar")
        tap("${yesterday.year}年${yesterday.monthValue}月${yesterday.dayOfMonth}日")
        await("有 1 条记录可以关联")
        check(wish.value.wishDay() == yesterday)
        shot("entry")
        tap("有 1 条记录可以关联")
        check(generateSequence(await("确认关联")) { it.parent }.any { !it.isEnabled })
        tap(diary.markdown)
        tap("确认关联")
        check(linkAttempts == 1 && wish.value.recordKeys.isEmpty())
        await("关联记录 · 1")
        tap("确认关联")
        check(linkAttempts == 2)
        await("关联记录 · 1")
        check(wish.value.recordKeys == listOf("diary/beach"))
        shot("linked")
        tap("写日记或关联记录")
        tap("写一篇日记")
        check(draft?.day == yesterday && draft?.wish == sample.id)
        tap("重新放回想做")
        await("我做到了")
        check(wish.value == sample.copy(recordKeys = listOf("diary/beach")))
        val options=listOf(sample,sample.copy(id="market",title="骑车去逛周日的花市",note="带上帆布袋。"),
            sample.copy(id="print",title="做一张蓝晒",note="带两片银杏叶。"))
        val all=options+sample.copy(id="done",title="把胶卷洗出来",completedAt=start.toInstant().toEpochMilli())
        check(wishOrder(all).first().id=="done" && wishDeck(all,123).toSet()==options.toSet())
        var picked:Keepsake?=null
        runOnMainSync { screen.setContent {
            WarmTheme { WishDraw(options,{}, {picked=it}) }
        } }
        await("换一件")
        shot("draw")
        uiAutomation.clearCache()
        val first=options.single{find(uiAutomation.rootInActiveWindow,it.title)!=null}
        tap("换一件")
        uiAutomation.clearCache()
        val second=options.single{find(uiAutomation.rootInActiveWindow,it.title)!=null}
        check(first!=second)
        tap("换一件")
        await(options.single { it!=first && it!=second }.title)
        tap("上一件")
        await(second.title)
        tap("上一件")
        await(first.title)
        uiAutomation.clearCache()
        check(find(uiAutomation.rootInActiveWindow,"上一件")==null)
        tap("换一件")
        await(second.title)
        SystemClock.sleep(4300)
        shot("wish")
        tap("看看这件")
        check(picked==second)
    } catch(t:Throwable){
        shot("failure")
        throw t
    } finally {
        runOnMainSync { screen.finish() }
        waitForIdleSync()
    }
}

private fun Instrumentation.checkWishDrawing() {
    val page=Bitmap.createBitmap(280*8,248*7,Bitmap.Config.ARGB_8888)
    val brush=MochiArtist()
    val canvas=Canvas(page)
    try {
        repeat(56) { n ->
            val left=n%8*280
            val top=n/8*248
            canvas.save()
            canvas.translate(left.toFloat(),top.toFloat())
            brush.paint(canvas,280f,248f,Pose.DrawWish,n*4.6f/55f)
            canvas.restore()
            for(x in 0..279) check(page.getPixel(left+x,top)==0 && page.getPixel(left+x,top+247)==0)
            for(y in 0..247) check(page.getPixel(left,top+y)==0 && page.getPixel(left+279,top+y)==0)
            var heart=0
            for(y in 0..247 step 2) for(x in 0..279 step 2)
                if(page.getPixel(left+x,top+y)==0xffcd8275.toInt()) heart++
            if(n<12) check(heart==0)
            if(n>=30) check(heart>35) { "Ticket hidden in frame $n" }
        }
        File(targetContext.cacheDir,"wish-frames.png").outputStream().use {
            check(page.compress(Bitmap.CompressFormat.PNG,100,it))
        }
    } finally { page.recycle() }
}

internal fun Instrumentation.verifyWishDate() = runBlocking {
    checkWishDrawing()
    val east = ZoneId.of("Asia/Shanghai")
    val west = ZoneId.of("Pacific/Honolulu")
    val night = ZonedDateTime.of(2028, 3, 1, 0, 20, 0, 0, east)
    val today = night.toLocalDate()
    val leapDay = LocalDate.of(2028, 2, 29)
    val wish = Keepsake("walk", "wish", "去看海", recordKeys = listOf("diary/old"))
    val done = wish.withWishDay(today, night)
    check(done.completedAt == night.toInstant().toEpochMilli())
    check(done.wishDay(east) == today && done.wishDay(west) == today)
    val legacy = done.copy(epochDay = null)
    check(legacy.wishDay(east) == today && legacy.wishDay(west) == leapDay)
    check(legacy.withWishDay(today, night) == done)
    check(done.withWishDay(today, night.plusHours(2)) == done)
    val corrected = done.withWishDay(leapDay, night)
    check(corrected.archiveRow().keptRow() == corrected)
    check(corrected.wishDay(east) == leapDay && corrected.wishDay(west) == leapDay)
    check(corrected.withWishDay(null, night) == wish)
    check(runCatching { done.withWishDay(today.plusDays(1), night) }.isFailure)
    check(runCatching { done.copy(kind = "letter").withWishDay(today, night) }.isFailure)

    val db = Room.inMemoryDatabaseBuilder(targetContext, DiaryDatabase::class.java).build()
    try {
        val dao = db.keepsakes()
        dao.save(done)
        db.commitDiaryLinks("added", "", DiaryLinks(wish = done.id))
        db.updateWishDetail(done, corrected)
        val linked = corrected.copy(recordKeys = listOf("diary/old", "diary/added"))
        check(dao.find(wish.id) == linked)
        check(runCatching { db.updateWishDetail(done, wish) }.isFailure)
        check(dao.find(wish.id) == linked)
        db.recycle(linked)
        check(runCatching { db.updateWishDetail(linked, done) }.isFailure)
        check(dao.find(wish.id) == null)
        val trash = db.trash().observe().first().single()
        db.restorePersonal(trash)
        check(dao.find(wish.id) == linked)
        db.updateWishDetail(linked, linked.withWishDay(null, night))
        check(dao.find(wish.id) == wish.copy(recordKeys = linked.recordKeys))
        db.editCollection(done, done.copy(title="又去看海"))
        check(dao.find(wish.id) == wish.copy(title="又去看海",recordKeys=linked.recordKeys))
        val topic = Keepsake("trips", "topic", "出行", recordKeys=listOf("diary/a","diary/b"))
        dao.save(topic.copy(recordKeys=listOf("diary/b","food/c")))
        db.thoughts().save(com.localdiary.android.data.Thought("d", 1234, "UTC", "等雨停了再出发。"))
        val edits = topic.copy(note="避开雨季",recordKeys=listOf("diary/a","thought/d"))
        db.editCollection(topic, edits)
        val merged=edits.copy(recordKeys=listOf("food/c","thought/d"))
        check(dao.find(topic.id) == merged)
        db.recycle(merged)
        check(runCatching { db.editCollection(topic, edits) }.isFailure)
        check(dao.find(topic.id)==null)
    } finally {
        db.close()
    }
}
