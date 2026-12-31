package com.localdiary.android

import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.os.SystemClock
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import com.localdiary.android.data.DiaryEntry
import java.io.File
import java.time.LocalDate
import java.time.ZoneId

internal fun Instrumentation.verifyYearFriends() {
    check(yearFriend(2026).animal=="马" && yearFriend(2027).animal=="羊" && yearFriend(2039)==yearFriend(2027))
    val day=LocalDate.of(2027,1,1)
    for(date in listOf(day,day.minusDays(1),day.plusDays(1))){
        check((0..3).map{diaryPrompt(date,day,it)}.distinct().size==4)
    }
    val previewYears=day.year until (day.year+12)
    val friends=previewYears.map(::yearFriend)
    check(friends.joinToString(""){it.animal}=="羊猴鸡狗猪鼠牛虎兔龙蛇马")
    check(friends.map{it.image}.distinct().size==12)
    check(friends.map{it.cover}.distinct().size==12)
    val art=java.io.ByteArrayOutputStream()
    targetContext.writeZodiacArt(day.year,art)
    val wallpaper=android.graphics.BitmapFactory.decodeStream(art.toByteArray().inputStream())
    check(wallpaper.width==1050 && wallpaper.height==2250)
    wallpaper.recycle()
    val zone=ZoneId.systemDefault()
    val midnight=day.atStartOfDay(zone).toInstant()
    check(!periodOverlaps(midnight.minusSeconds(100),midnight,midnight,midnight.plusSeconds(3600)))
    check(periodOverlaps(midnight.minusSeconds(100),midnight.plusSeconds(1),midnight,midnight.plusSeconds(3600)))
    fun visitor(sky:String):Int? {
        val days=listOf(sky,"rain+cool","storm").mapIndexed{i,s->
            val d=day.minusDays(i.toLong())
            d to listOf(CalendarRecord.Diary(DiaryEntry("d$i",d.toEpochDay(),i.toLong(),"","",weather=s),zone))
        }.toMap()
        return weatherVisitor(day,days)
    }
    check(visitor("rain")==R.drawable.year_rain && visitor("sun+melt")==R.drawable.year_sun && visitor("cloud")==null)
    val sample=DiaryEntry("demo",day.toEpochDay(),midnight.toEpochMilli(),"","新的一年")
    val book=lifeYear(day.year,listOf(sample),emptyList(),emptyList(),emptyList())
    val poster=targetContext.drawLifeYear(book,false)
    check(poster.width==1080 && poster.height==2460)
    poster.recycle()
    val seal=Bitmap.createBitmap(400,400,Bitmap.Config.ARGB_8888)
    SaveArtist().paint(Canvas(seal),400f,400f,1.5f,1f,false,year=day.year)
    check(seal.getPixel(200,200)!=0)
    seal.recycle()
    val screen=startActivitySync(Intent(targetContext,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
    val app=targetContext.applicationContext as DiaryApplication
    val sheet=Bitmap.createBitmap(1192,1952,Bitmap.Config.ARGB_8888)
    sheet.eraseColor(0xffffffff.toInt())
    val canvas=Canvas(sheet)
    var year by mutableIntStateOf(previewYears.first)
    fun find(node:android.view.accessibility.AccessibilityNodeInfo?,label:String):android.view.accessibility.AccessibilityNodeInfo? {
        if(node==null)return null
        if(node.text?.toString()==label || node.contentDescription?.toString()==label)return node
        for(i in 0 until node.childCount)find(node.getChild(i),label)?.let{return it}
        return null
    }
    fun await(label:String):android.view.accessibility.AccessibilityNodeInfo {
        repeat(60) {
            uiAutomation.clearCache()
            find(uiAutomation.rootInActiveWindow,label)?.let{return it}
            SystemClock.sleep(120)
        }
        error("Missing $label")
    }
    fun tap(label:String) {
        var n=await(label)
        while(!n.isClickable)n=checkNotNull(n.parent)
        check(n.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK))
        SystemClock.sleep(600)
    }
    try {
        runOnMainSync{screen.setContent { WarmTheme { YearIllustration(year) }}}
        java.util.zip.ZipOutputStream(File(app.cacheDir,"annual-wallpapers.zip").outputStream()).use { zip->
            previewYears.forEachIndexed { i, previewYear ->
                runOnMainSync {year=previewYear}
                waitForIdleSync()
                SystemClock.sleep(if(i==0)900 else 250)
                lateinit var image:Bitmap
                runOnMainSync {
                    val view=screen.window.decorView
                    image=Bitmap.createBitmap(view.width,view.height,Bitmap.Config.ARGB_8888)
                    view.draw(Canvas(image))
                }
                zip.putNextEntry(java.util.zip.ZipEntry("$year.jpg"))
                check(image.compress(Bitmap.CompressFormat.JPEG,96,zip))
                zip.closeEntry()
                val x=8+(i%4)*296
                val y=8+i/4*648
                canvas.drawBitmap(image,null,Rect(x,y,x+288,y+640),android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
                image.recycle()
            }
        }
        File(app.cacheDir,"annual-scenes.jpg").outputStream().use{check(sheet.compress(Bitmap.CompressFormat.JPEG,95,it))}
        runOnMainSync {screen.setContent { WarmTheme { Column(Modifier.fillMaxSize().safeDrawingPadding()){
            RecordSummaries(listOf(sample,sample.copy(id="before",epochDay=day.minusDays(1).toEpochDay())),
                emptyList(),emptyList(),app.photos,{},{},{},2027)
        }}}}
        await("羊年手记")
        SystemClock.sleep(600)
        val full=checkNotNull(uiAutomation.takeScreenshot())
        File(app.cacheDir,"annual-2027.jpg").outputStream().use{check(full.compress(Bitmap.CompressFormat.JPEG,94,it))}
        val x=full.width/2
        full.recycle()
        fun motion(action:Int,t:Long,y:Float) {
            val event=android.view.MotionEvent.obtain(t,android.os.SystemClock.uptimeMillis(),action,x.toFloat(),y,0)
            event.source=android.view.InputDevice.SOURCE_TOUCHSCREEN
            check(uiAutomation.injectInputEvent(event,true))
            event.recycle()
        }
        val down=SystemClock.uptimeMillis()
        motion(0,down,1200f)
        for(j in 1..8)motion(2,down,1200f-80*j)
        motion(1,down,550f)
        await("年度总结")
        tap("重看年度扉页")
        tap("翻开手记")
        tap("切换统计年份")
        tap("十二生肖画册")
        await("2027 · 羊年")
        await("保存无字壁纸")
        tap("关闭画册")
        await("年度总结")
        tap("切换统计年份")
        tap("2026 年")
        await("马年手记")
        tap("翻开手记")
        await("年度总结")
        val earlier=sample.copy(id="before",epochDay=day.minusDays(1).toEpochDay(),markdown="最后一晚")
        runOnMainSync {screen.setContent { WarmTheme { Column(Modifier.fillMaxSize().safeDrawingPadding()){
            RevisitScreen("随便翻翻",listOf(sample,earlier),emptyList(),{_,_->},{})
        }}}}
        tap("抽一天")
        await("那一天")
        val firstIsNew=find(uiAutomation.rootInActiveWindow,sample.markdown)!=null
        await(if(firstIsNew)sample.markdown else earlier.markdown)
        tap("再抽一天")
        await(if(firstIsNew)earlier.markdown else sample.markdown)
        sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
        await("随便翻翻")
    }finally{sheet.recycle();runOnMainSync{screen.finish()}}
}
