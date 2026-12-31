package com.localdiary.android

import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo as Node
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.room.Room
import com.localdiary.android.data.*
import kotlinx.coroutines.runBlocking
import java.io.*
import java.time.*
import java.util.UUID

internal fun Instrumentation.verifyAnniversaryUi(lunarOnly:Boolean=false){
    val app=targetContext.applicationContext as DiaryApplication
    if (lunarOnly) {
        verifyJournalUpgrade(app,27)
        verifyJournalUpgrade(app)
    }
    val db=Room.inMemoryDatabaseBuilder(app,DiaryDatabase::class.java).build()
    val screen=startActivitySync(Intent(app,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
    val token=UUID.randomUUID().toString()
    fun find(n:Node?,label:String):Node?{
        if(n==null)return null
        if(n.text?.toString()==label || n.contentDescription?.contains(label)==true)return n
        for(i in 0 until n.childCount)find(n.getChild(i),label)?.let{return it}
        return null
    }
    fun await(label:String):Node{
        repeat(70){
            uiAutomation.clearCache()
            find(uiAutomation.rootInActiveWindow,label)?.let{return it}
            SystemClock.sleep(110)
        }
        error("Missing control $label")
    }
    fun tap(label:String){
        var n=await(label)
        while(!n.isClickable)n=n.parent?:error("Not clickable $label")
        check(n.performAction(Node.ACTION_CLICK))
        SystemClock.sleep(240)
    }
    fun shot(id:String){
        SystemClock.sleep(640)
        val b=uiAutomation.takeScreenshot()!!
        File(app.cacheDir,"annual-$id.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG,100,it) }
        b.recycle()
    }
    fun show(body:@Composable ()->Unit) {
        runOnMainSync { screen.setContent { WarmTheme {CompositionLocalProvider(LocalAnnualDatabase provides db) {Column(Modifier.fillMaxSize().background(Paper).safeDrawingPadding()){body()}}} } }
        SystemClock.sleep(500)
    }
    fun editable(n:Node?):Node? {
        if(n==null || n.isEditable) return n
        for(i in 0 until n.childCount) editable(n.getChild(i))?.let {return it}
        return null
    }
    val rows=AnniversaryStyle.entries.mapIndexed {i,s->
        AnnualDate("anniversary-$i",listOf("在一起的第一天","第一次见面","收到第一封信","第一次约会","收到花的那天","许下约定","搬进新家","第一次一起旅行","毕业那天","接小家伙回家","第一张合照","一个新的开始")[i],6,i*2+2,s.key)
    }
    val day=LocalDate.of(2026,6,2)
    val file=File.createTempFile("anniversary-",".zip",app.cacheDir)
    val dest=Room.inMemoryDatabaseBuilder(app,DiaryDatabase::class.java).build()
    try {
        var result:AnnualDate?=null
        val sample=rows.first()
        if (lunarOnly) {
            val original=sample.copy(month=6,day=8)
            val event=original.copy(month=7,day=7,style="rings",lunar=true)
            show { AnnualDateEditor(original.id,original,{},{result=it},{}) }
            tap("农历");tap("对戒");tap("七月");tap("初七")
            await("初七"); shot("lunar")
            tap("保存")
            check(result==event) { "Unexpected anniversary $result" }
            val next=event.asAnnualDay().inYear(2027)!!
            val before=next.minusDays(1)
            val winter=event.copy(id="冬",month=12,day=1)
            val short=event.copy(id="短",month=2,day=30)
            val all=listOf(event,winter,short)
            val collision=calendarOccasions(before,3,listOf(event))
            check(collision.keys==setOf(next))
            check(collision.getValue(next).map{it.name}==listOf(event.name,"七夕"))
            check(calendarOccasions(LocalDate.of(2027,7,7),1,listOf(event)).values.flatten().none{it.name==event.name})
            val crossYear=winter.asAnnualDay().inYear(2026)!!
            check(crossYear.year==2027 && calendarOccasions(crossYear,1,listOf(winter))[crossYear]?.first()?.icon==winter.annualIcon())
            val legacy=AnnualDate("birthday","我的生日",2,30,"lunar-birthday").archiveRow()
            check(legacy.dateRow()==AnnualDay(2,30,true).annual())
            check(runCatching { short.archiveRow().put("day",31).dateRow() }.isFailure)
            runBlocking {
                all.forEach {db.personal().save(it)}
                file.outputStream().use {exportJournal(db,app.photos,it,draftSnapshot=emptyMap<String,String>())}
                check(readJournal(dest,app.photos,file,true).dates==all.size)
                check(dest.personal().allDates().toSet()==all.toSet())
                all.forEach { dest.recycle(it) }
                dest.trash().expired(Long.MAX_VALUE).forEach {check(dest.restorePersonal(it).startsWith("已恢复"))}
                check(dest.personal().allDates().toSet()==all.toSet())
                db.personal().remove(short);db.personal().remove(winter)
            }
            show { AnnualDatesScreen {} }
            await("农历 七月初七");tap(event.name);await("初七")
            tap("公历");await("7日");tap("保存")
            await("7月7日");check(runBlocking { db.personal().date(event.id) }==event.copy(lunar=false))
            runBlocking {db.personal().save(event)}
            show { DiaryCalendar(emptyMap(),app.photos,next.toEpochDay(),{},{},false,{}) }
            await(event.name);await("七夕");shot("lunar-month")
            val entries = listOf(
                3 to listOf("hopeful"), 6 to listOf("tired"), 8 to listOf("content"),
                12 to listOf("calm"), 15 to listOf("happy","content"), 18 to listOf("low"),
                24 to listOf("happy"), 27 to listOf("calm")
            ).map { (number,moods) ->
                val date=next.withDayOfMonth(number)
                val stamp=date.atTime(19,30).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                DiaryEntry("day-$number",date.toEpochDay(),stamp,"",when(number) {
                    8 -> "今晚一起看星星。"
                    12 -> "傍晚的风刚刚好。"
                    else -> "海边的晚霞是粉色的。"
                },moods=moods)
            }
            val withMoods=calendarRecords(entries,emptyList(),emptyList())
            val selected=mutableLongStateOf(next.toEpochDay())
            val week=mutableStateOf(false)
            show { DiaryCalendar(withMoods,app.photos,selected.longValue,{selected.longValue=it},{},week.value,{week.value=it}) }
            await("七夕");shot("dated-mood")
            tap("2027-08-12");await("傍晚的风刚刚好。");shot("number-mood")
            tap("2027-08-15");tap("收起为周历");await("展开月历");shot("week-moods")
            show { RecordEditor(token,true,"今晚一起看星星。",emptyList(),next,app.photos,false,{},onSave={_,_,_,_,_,_,_,_->},onDelete=null) }
            await("照片与视频")
            check(editable(uiAutomation.rootInActiveWindow)!!.performAction(Node.ACTION_CLICK))
            SystemClock.sleep(1000);shot("lunar-writing")
            return
        }
        show { AnnualDateEditor(sample.id,null,{},{result=it},{}) }
        await("给这一天起个名字")
        check(editable(uiAutomation.rootInActiveWindow)!!.performAction(Node.ACTION_SET_TEXT,android.os.Bundle().apply {
            putCharSequence(Node.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,sample.name)
        }))
        SystemClock.sleep(300)
        tap("保存")
        check(result?.name==sample.name && result?.style=="cherries")
        show { AnnualDateEditor(sample.id,sample.copy(month=1,day=31),{},{result=it},{}) }
        tap("2月")
        await("29日")
        tap("3月")
        await("31日")
        tap("保存")
        check(result==sample.copy(month=3,day=31))
        show { AnnualDateEditor(sample.id,sample.copy(month=7,day=3,style="letter"),{},{result=it},{}) }
        for (item in AnniversaryStyle.entries) {
            tap(item.label)
            val choice=await(item.label)
            check(choice.isChecked || choice.isSelected || choice.parent?.isChecked==true) { "Selection ${item.label} $choice" }
        }
        tap("双樱桃")
        shot("editor")
        tap("6月")
        tap("2日")
        shot("pick")
        tap("保存")
        check(result==sample) { result.toString() }
        runBlocking {
            rows.forEach {db.personal().save(it)}
            val marks=calendarOccasions(day.minusDays(1),30,db.personal().allDates())
            rows.forEach {check(marks.getValue(day.withDayOfMonth(it.day)).first().icon==it.annualIcon())}
            val birthday=AnnualDate("birthday","我的生日",6,2)
            check(calendarOccasions(day,1,rows+birthday).getValue(day).map{it.icon}==listOf(R.drawable.occasion_cake,sample.annualIcon()))
            check(sample.copy(style="unknown").annualIcon()==R.drawable.occasion_letter)
            check(sample.copy(style="letter").archiveRow().let{!it.has("style") && it.dateRow().style=="letter"})
            file.outputStream().use {exportJournal(db,app.photos,it,draftSnapshot=emptyMap<String,String>())}
            check(readJournal(dest,app.photos,file,true).dates==rows.size)
            check(dest.personal().allDates().toSet()==rows.toSet())
            rows.forEach { dest.recycle(it) }
            check(dest.personal().allDates().isEmpty())
            dest.trash().expired(Long.MAX_VALUE).forEach {check(dest.restorePersonal(it).startsWith("已恢复"))}
            check(dest.personal().allDates().toSet()==rows.toSet())
        }
        show { AnnualDatesScreen {} }
        await(sample.name)
        shot("list")
        for (index in listOf(4,5)) {
            tap(rows[index].name)
            await("给这一天起个名字")
            SystemClock.sleep(650)
            shot("edit-"+rows[index].style)
            tap("返回")
            await("生日与纪念日")
        }
        tap(sample.name)
        tap("小爪印")
        shot("cat")
        tap("保存")
        await("生日与纪念日")
        check(runBlocking { db.personal().date(sample.id)?.style }=="paw")
        tap(sample.name)
        tap("双樱桃")
        tap("保存")
        await("生日与纪念日")
        check(runBlocking { db.personal().date(sample.id) }==sample)
        show { DiaryCalendar(emptyMap(),app.photos,day.toEpochDay(),{},{},false,{}) }
        await(sample.name)
        shot("month")
        val current = mutableStateOf(day)
        show { RecordEditor(token,true,"那天回家，口袋里还装着两颗樱桃。",emptyList(),current.value,app.photos,false,{},onSave={_,_,_,_,_,_,_,_->},onDelete=null) }
        await("照片与视频")
        val input=editable(uiAutomation.rootInActiveWindow) ?: error("Diary field")
        check(input.performAction(Node.ACTION_CLICK))
        SystemClock.sleep(1250)
        shot("writing")
        for (row in rows.drop(1)) {
            runOnMainSync { current.value=day.withDayOfMonth(row.day) }
            SystemClock.sleep(830)
            shot("write-"+row.style)
        }
    } finally {
        runOnMainSync {screen.finish()}
        SystemClock.sleep(300)
        app.drafts.clear(token)
        db.close()
        dest.close()
        file.delete()
    }
}

