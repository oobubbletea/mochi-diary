package com.localdiary.android

import android.app.Instrumentation
import android.content.Intent
import android.graphics.*
import android.os.Bundle
import android.os.SystemClock
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo as Node
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.room.Room
import com.localdiary.android.data.*
import kotlinx.coroutines.runBlocking
import java.io.File
import java.time.*
import java.util.UUID
import org.json.JSONObject

internal fun Instrumentation.verifyConveniences(polish:Boolean=false,creative:Boolean=false,expression:Boolean=false,speakers:Boolean=false,shortcuts:Boolean=false,recovery:Boolean=false,connections:Boolean=false,series:Boolean=false,peopleJourney:Boolean=false,mediaShelf:Boolean=false,compactMedia:Boolean=false) {
    val app=targetContext.applicationContext as DiaryApplication
    val db=Room.inMemoryDatabaseBuilder(app,DiaryDatabase::class.java).build()
    val screen=startActivitySync(Intent(app,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
    val id=UUID.randomUUID().toString()
    val files=mutableListOf<File>()
    val day=LocalDate.of(2027,8,12)
    val memory=SearchMemory(app)
    val originalSearch=memory.read()
    fun find(node:Node?,label:String):Node? {
        if(node==null)return null
        if (when(label) {
            "正文" -> node.isEditable
            else -> node.contentDescription?.contains(label)==true || node.text?.toString()?.trim()==label
        })return node
        for(i in 0 until node.childCount)find(node.getChild(i),label)?.let { return it }
        return null
    }
    fun await(label:String):Node {
        repeat(if(connections || shortcuts || expression || recovery || speakers || peopleJourney) 150 else 56) {
            uiAutomation.clearCache()
            find(uiAutomation.rootInActiveWindow,label)?.let { return it }
            SystemClock.sleep(120)
        }
        error("Missing $label")
    }
    fun tap(label:String) {
        var n=await(label)
        while(!n.isClickable)n=n.parent ?: error("Not clickable $label")
        check(n.performAction(Node.ACTION_CLICK))
        SystemClock.sleep(460)
        if(expression)runOnMainSync {}
    }
    fun show(body:@Composable ()->Unit) {
        runOnMainSync { screen.setContent { WarmTheme { CompositionLocalProvider(LocalAnnualDatabase provides db) {
            Column(Modifier.fillMaxSize().background(Paper).safeDrawingPadding()){body()}
        } } } }
        SystemClock.sleep(700)
        if(connections || shortcuts || expression || recovery || speakers || peopleJourney)runOnMainSync {}
    }
    fun shot(tag:String) {
        SystemClock.sleep(400)
        val bmp=uiAutomation.takeScreenshot()!!
        File(app.cacheDir,"ease-$tag.png").outputStream().use {bmp.compress(Bitmap.CompressFormat.PNG,100,it)}
        bmp.recycle()
    }
    fun type(value:String) {
        val n=await("正文")
        check(n.performAction(Node.ACTION_SET_TEXT,Bundle().apply { putCharSequence(Node.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,value) }))
        SystemClock.sleep(450)
    }
    try {
        if(compactMedia) {
            verifyCompactMedia(app,::show,::shot){await(it)}
            return
        }
        if(mediaShelf){
            try { verifyMediaShelf(app,day,files,::show,::tap,::shot){await(it)} }
            catch(t:Throwable){shot("shelf-failure");throw t}
            return
        }
        if(peopleJourney) {
            try { verifyPeopleJourney(::show,::tap,::shot){await(it)} }
            catch(t:Throwable){shot("people-journey-failure");throw t}
            return
        }
        if(connections){
            try { verifyConnections(app,db,day,::show,::tap,::shot){await(it)} }
            catch(t:Throwable){shot("con-failure");throw t}
            return
        }
        if(recovery) {
            verifyLinkRecovery(app,db,day,::show,::tap,::shot){await(it)}
            return
        }
        if(shortcuts) {
            verifyShortcuts(app,db,day,::show,::tap,::shot){await(it)}
            return
        }
        if(speakers) {
            verifySpeakers(app,db,::show,::tap,::shot,series){await(it)}
            return
        }
        if(expression) {
            verifyExpression(app,db,day,::show,::tap,::shot){await(it)}
            return
        }
        if(creative) {
            verifyCreative(app,db,day,files,::show,::tap,::shot){await(it)}
            return
        }
        if(polish) {
            verifyPolish(app,db,day,files,::show,::tap,::shot){await(it)}
            return
        }
        val dates=listOf(AnnualDate("a","七夕",7,7,"rings",true),AnnualDate("b","相遇",8,5))
        check(upcomingAnniversaries(dates,day.withDayOfMonth(1)).map {it.first.id}==listOf("b","a"))
        val now=LocalDate.now()
        runBlocking {
            listOf("一起看星星","第一次去海边","小猫到家","第一次旅行").forEachIndexed { i,name ->
                val stamp=now.plusDays(listOf(0L,1L,13L,32L)[i])
                db.personal().save(AnnualDate("a$i",name,stamp.monthValue,stamp.dayOfMonth,listOf("stars","camera","paw","suitcase")[i]))
            }
        }
        show { AnnualDatesScreen {} }
        await("今天");await("明天");await("还有 13 天");shot("dates")
        for(kind in listOf(RecordKind.Thought,RecordKind.Food)) {
            val k=freshMomentKey(kind)
            app.drafts.writeMoment(k,JSONObject().put("body","等我回来写完").put("start",day.atStartOfDay(ZoneId.systemDefault()).toString()))
            check(app.drafts.unfinished(kind,day).single().key==k)
            check(app.drafts.unfinished(kind,day.plusDays(1)).isEmpty())
            app.drafts.clear(k)
        }
        val line="黄昏的云从树梢飘过去了。"
        val body=(1..42).joinToString("\n") { "$it  $line" }
        val entry=DiaryEntry(id,day.toEpochDay(),0,"",body,moods=listOf("calm"),
            comments=(1..18).map { RecordComment("c$it",ZonedDateTime.now().toString(),"第 $it 条评论") })
        val comment=CalendarRecord.Later(CalendarRecord.Diary(entry,ZoneId.systemDefault()),entry.comments[12])
        check(comment.focus()?.message==12)
        show { DiaryReader(entry,app.photos,rememberLazyListState(),comment.focus(),true,{},{},{}) }
        await("第 13 条评论")
        val picked=mutableStateOf<Pair<RecordKind,LocalDate>?>(null)
        show { DiaryCalendar(calendarRecords(listOf(entry.copy(comments=emptyList())),emptyList(),emptyList()),app.photos,
            day.toEpochDay(),{},{},false,{},draftDays=setOf(day),createOnDay={k,d->picked.value=k to d}) }
        val cell=Rect().also {await("有草稿").getBoundsInScreen(it)}
        val press=SystemClock.uptimeMillis()
        for(action in listOf(MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP)){
            val event=MotionEvent.obtain(press,SystemClock.uptimeMillis(),action,cell.exactCenterX(),cell.exactCenterY(),0)
            event.source=android.view.InputDevice.SOURCE_TOUCHSCREEN
            sendPointerSync(event);event.recycle()
            if(action==MotionEvent.ACTION_DOWN)SystemClock.sleep(820)
        }
        SystemClock.sleep(500);shot("calendar")
        await(day.compactDate());tap("吃喝")
        check(picked.value==(RecordKind.Food to day))
        val dkey="new-diary/$id"
        fun editor()=show { RecordEditor(dkey,true,"",emptyList(),day,app.photos,false,{},
            onSave={_,_,_,_,_,_,_,_->},onDelete=null) }
        editor()
        type(line);type("月亮升起来了。")
        tap("撤销输入");shot("undo")
        check(await("正文").text.toString()==line) { "Undo field="+await("正文").text+" draft="+app.drafts.read(dkey)?.optString("body") }
        tap("更多操作");tap("重做输入");SystemClock.sleep(450)
        check(await("正文").text.toString()=="月亮升起来了。") { "Redo field="+await("正文").text }
        show { }
        show {
            Column(Modifier.width(320.dp).fillMaxHeight().background(CardPaper)) {
                RecordEditor("new-diary/$id-narrow",true,"",emptyList(),LocalDate.of(2027,12,28),app.photos,false,{},
                    onSave={_,_,_,_,_,_,_,_->},onDelete=null)
            }
        }
        type(line);await("撤销输入");await("2027年12月28日")
        val place=Rect().also {await("添加地点").getBoundsInScreen(it)}
        check(place.width()>=50*app.resources.displayMetrics.density)
        shot("narrow")
        show { }
        app.drafts.clear("new-diary/$id-narrow")
        val caret=body.indexOf("20  ")+4
        app.drafts.write(dkey,day.toEpochDay(),body,emptyList(),emptyList(),null,position=intArrayOf(0,0,0))
        val lastEdit=app.drafts.read(dkey)!!.getLong("updatedAt")
        SystemClock.sleep(10)
        app.drafts.write(dkey,day.toEpochDay(),body,emptyList(),emptyList(),null,position=intArrayOf(0,caret,620))
        check(app.drafts.read(dkey)!!.getLong("updatedAt")==lastEdit)
        editor();SystemClock.sleep(500)
        shot("resume")
        sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_7)
        SystemClock.sleep(650)
        val typed=await("正文").text.toString()
        check(typed==body.take(caret)+"7"+body.drop(caret)) { "Insertion at "+typed.commonPrefixWith(body).length+" expected "+caret }
        show { }
        val combo=RecentSearch("云",RecordKind.Diary,SearchFilters(from=day.minusDays(3).toEpochDay(),moods=setOf(MoodFilter(RecordKind.Diary,"calm"))))
        var recent=emptyList<RecentSearch>()
        repeat(8) { recent=memory.save(recent,combo.copy(query="云$it")) }
        check(memory.read().size==6)
        check(memory.save(recent,recent.last()).first()==recent.last() && memory.read().size==6)
        memory.save(emptyList(),combo);check(memory.read()==listOf(combo))
        show {RecordSearch(listOf(entry),emptyList(),emptyList(),null,{},{_,_,_->})}
        tap("最近搜索");await("云");shot("search")
        tap("云");await("清除");tap("最近搜索");tap("清空")
        check(memory.read().isEmpty())
        val images=(0..5).map { n ->
            val f=File(app.cacheDir,"story-cards/ease-$id-$n.png")
            f.parentFile?.mkdirs();files+=f
            val bmp=Bitmap.createBitmap(320,320,Bitmap.Config.ARGB_8888)
            bmp.eraseColor(if(n%2==0)0xffe5ebf3.toInt() else 0xfffaeae1.toInt())
            MochiArtist().paint(Canvas(bmp),320f,320f,Pose.entries[n],1.2f)
            f.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG,100,it) };bmp.recycle()
            val uri=FileProvider.getUriForFile(app,app.packageName+".cards",f)
            AlbumImage(uri.toString(),"样图$n",day,bytes=f.length())
        }
        val saved=app.photos.original(id)
        saved.parentFile?.mkdirs();files.first().copyTo(saved);files+=saved
        val ranges=AlbumRanges(images.map{it.uri},setOf(images[1].uri))
        check(ranges.range(emptyList(),2,0)==listOf(images[2].uri,images[0].uri))
        check(ranges.range(listOf(images[2].uri),2,0).isEmpty())
        show { AlbumSheet(app.photos,emptyList(),true,false,0,day,{},{},{},{DeviceAlbums(images,emptyList())},
            diaries=listOf(entry.copy(photos=listOf(id)))) }
        await("其他日记已用")
        val a=Rect().also {await("样图0").getBoundsInScreen(it)}
        val b=Rect().also {await("样图2").getBoundsInScreen(it)}
        val down=SystemClock.uptimeMillis()
        for(i in 0..13) {
            val event=MotionEvent.obtain(down,SystemClock.uptimeMillis(),when(i){0->0;13->1;else->2},
                a.exactCenterX()+(b.exactCenterX()-a.exactCenterX())*i.coerceAtMost(12)/12,a.exactCenterY(),0)
            event.source=android.view.InputDevice.SOURCE_TOUCHSCREEN
            sendPointerSync(event);event.recycle()
            SystemClock.sleep(if(i==0)850 else 35)
        }
        await("添加（3）");shot("album")
    } finally {
        runOnMainSync {screen.finish()}
        SystemClock.sleep(300)
        memory.replace(originalSearch)
        app.drafts.clear("new-diary/$id")
        app.drafts.clear("new-diary/$id-narrow")
        files.forEach {it.delete()}
        db.close()
    }
}
