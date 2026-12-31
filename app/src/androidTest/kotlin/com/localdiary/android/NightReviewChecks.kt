package com.localdiary.android

import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo as Node
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import com.localdiary.android.data.*
import java.io.File
import java.time.*

import androidx.room.Room
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Synthetic records. Restore and expiry tests run in an isolated in-memory database. */
internal fun Instrumentation.verifyNightReview() {
    val now=System.currentTimeMillis()
    val day=LocalDate.now().minusDays(1)
    val zone=ZoneId.systemDefault()
    fun stamp(h:Int,m:Int)=day.atTime(h,m).atZone(zone).toInstant().toEpochMilli()
    val diary=DiaryEntry("night-sample",day.toEpochDay(),stamp(19,8),"",
        "风把云吹散了。走到桥上时，刚好看见最后一点晚霞。",moods=listOf("calm"),placeName="深圳湾公园")
    val late=diary.copy(id="late",createdAt=day.plusDays(1).atTime(1,12).atZone(zone).toInstant().toEpochMilli(),
        markdown="临睡前又翻了一遍今天的照片，最喜欢那张拍糊的。",moods=listOf("happy"),placeName=null)
    val note=Thought("quick",stamp(17,42),zone.id,"海面上有一条金色的小路。",mood="relaxed")
    val drink=Thought("cup",stamp(15,29),zone.id,"坐在靠窗的位置。",true,FoodDetails(FoodKind.Drink,"巷口咖啡","燕麦拿铁"))
    val diaries=listOf(diary,late)
    val index=RecordSearchIndex(diaries,listOf(note),listOf(drink),emptyList())
    check(index.search("").first().clock=="次日 01:12")
    check(index.search("燕麦",category=RecordKind.Food).single().clock=="15:29")
    val boundary=LocalDate.of(2027,1,3)
    val week=SearchFilters().during(SearchPeriod.Week,boundary)
    check(week.accepts(boundary.minusDays(6)) && !week.accepts(boundary.minusDays(7)) && !week.accepts(boundary.plusDays(1)))
    check(week.during(SearchPeriod.Month,LocalDate.of(2024,2,29)).from==LocalDate.of(2024,2,1).toEpochDay())
    val mixed=week.copy(required=AttachmentFilter.entries.toSet(),moods=setOf(MoodFilter(RecordKind.Diary,"calm"),MoodFilter(RecordKind.Thought,"relaxed")))
    check(mixed.forCategory(RecordKind.Food)==week.copy(required=setOf(AttachmentFilter.Photo)))
    check(mixed.forCategory(RecordKind.Thought).required==setOf(AttachmentFilter.Photo,AttachmentFilter.Comment))
    check(mixed.forCategory(RecordKind.Thought).moods.single().source==RecordKind.Thought)
    val sample=mapOf("new" to JSONObject().put("day",day.toEpochDay()).put("body","海风".repeat(86)+"回程车票").toString(),
        "chats/new" to """{"items":{"a":{"name":"小禾","scene":"书店","lines":[[false,"明天见"]]}}}""",
        "moment/new-food" to """{"body":"想再来一次","shop":"街角","drink":"乌龙茶","kind":"Drink"}""")
    val summaries=draftSummaries(sample,emptyMap())
    check(summaries.size==2)
    for(word in listOf("回程车票","书店","小禾","明天见","乌龙茶","街角")) check(matchingDrafts(summaries,sample,word).size==1)
    check(matchingDrafts(summaries,sample,"new-food").isEmpty())
    val db=Room.inMemoryDatabaseBuilder(targetContext,DiaryDatabase::class.java).build()
    val removed=try {
        runBlocking {
            check(db.trash().oldestDeletion().first()==null)
            db.diaries().save(late.copy(deletedAt=now-1000))
            db.thoughts().save(drink.copy(deletedAt=now-2000))
            db.thoughts().save(note.copy(deletedAt=now-retentionMillis+4200000))
            val people=Person("friend","小禾")
            db.personal().save(people)
            db.recycle(people)
            val trash=db.trash()
            check(trash.oldestDeletion().first()==now-retentionMillis+4200000)
            val records=trash.observe().first()
            check(records.size==4 && records.filter { it.kind!="人物" }.all { it.originalDate()==day })
            check(records.first { it.kind=="吃喝" }.preview.contains("燕麦拿铁"))
            check(trash.restore(late.id,true,now-1000))
            check(!trash.restore(late.id,true,now-1000))
            check(db.diaries().find(late.id)==late)
            db.restorePersonal(records.single { it.kind=="人物" })
            check(db.personal().person(people.id)==people)
            db.thoughts().save(note.copy(deletedAt=now-retentionMillis))
            check(!trash.restore(note.id,false,now-retentionMillis))
            records
        }
    } finally {db.close()}
    val app=targetContext.applicationContext as DiaryApplication
    val screen=startActivitySync(Intent(targetContext,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
    var sequence=0
    fun show(content:@Composable ()->Unit) {
        sequence++
        val identity=sequence
        runOnMainSync { screen.setContent { WarmTheme {
            Column(Modifier.fillMaxSize().background(Paper).safeDrawingPadding()) { key(identity) {content()} }
        } } }
        SystemClock.sleep(850)
    }
    fun find(n:Node?,label:String):Node? {
        if(n==null)return null
        if(n.text?.toString()==label || n.contentDescription?.toString()==label)return n
        for(i in 0 until n.childCount)find(n.getChild(i),label)?.let{return it}
        return null
    }
    fun awaitLabel(label:String):Node {
        repeat(50) {
            uiAutomation.clearCache()
            find(uiAutomation.rootInActiveWindow,label)?.let{return it}
            SystemClock.sleep(100)
        }
        error("Missing $label")
    }
    fun tap(label:String) {
        var n=awaitLabel(label)
        while(!n.isClickable) n=n.parent?:error("Not clickable $label")
        check(n.performAction(Node.ACTION_CLICK))
        SystemClock.sleep(600)
    }

    fun editor(n:Node?):Node? {
            if(n==null)return null
            if(n.isEditable)return n
            for(i in 0 until n.childCount)editor(n.getChild(i))?.let{return it}
            return null
    }
    fun type(text:String) {
        val args=android.os.Bundle().apply { putCharSequence(Node.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,text) }
        repeat(70) {
            uiAutomation.clearCache()
            val root=uiAutomation.rootInActiveWindow
            if (root?.packageName?.toString()==app.packageName &&
                editor(root)?.performAction(Node.ACTION_SET_TEXT,args)==true) {
                awaitLabel(text)
                return
            }
            SystemClock.sleep(130)
        }
        error("No active editor for fixture $sequence")
    }
    val zip=ZipOutputStream(File(app.cacheDir,"night-review.zip").outputStream())
    fun shot(name:String) {
        SystemClock.sleep(500)
        val b=checkNotNull(uiAutomation.takeScreenshot())
        zip.putNextEntry(ZipEntry(name+".png"))
        b.compress(Bitmap.CompressFormat.PNG,100,zip)
        zip.closeEntry()
        b.recycle()
    }
    try {
        show {
            PanelHeading("搜索",{})
            RecordSearch(diaries,listOf(note),listOf(drink),null,{},{_,_,_->})
        }
        tap("筛选记录"); tap("近 7 天"); shot("period")
        tap("平静"); tap("应用筛选")
        awaitLabel(diary.markdown);shot("selected")
        tap("平静");awaitLabel("次日 01:12");tap("清除");shot("results")
        tap("吃喝");tap("筛选记录");awaitLabel("照片")
        check(find(uiAutomation.rootInActiveWindow,"对话")==null)
        tap("返回")
        val key="new-diary/"+java.util.UUID.randomUUID()
        try {
            app.drafts.write(key,day.toEpochDay(),diary.markdown,emptyList(),emptyList(),null)
            val row=draftSummaries(app.photos.draftPreferences.all.filterKeys { it==key },emptyMap()).single()
            val drafts=listOf(row,
                DraftSummary("audit-quick",day,RecordKind.Thought,note.text,now-1000),
                DraftSummary("audit-food",day.minusDays(3),RecordKind.Food,drink.text,now-2000,"巷口咖啡 · 燕麦拿铁"))
            show { DraftBox(drafts,{},{}) }
            shot("drafts");tap("删除草稿");awaitLabel("删除这份草稿？");shot("discard");tap("取消")
            check(app.drafts.canResume(row))
            tap("搜索草稿箱");type("燕麦");awaitLabel(drink.text)
            check(find(uiAutomation.rootInActiveWindow,diary.markdown)==null)
        } finally {
            app.drafts.clear(key)
        }
        show { TrashList(removed,null,{},{}) }
        awaitLabel("小禾");shot("trash")
        tap("搜索最近删除");type("拿铁")
        check(find(uiAutomation.rootInActiveWindow,"小禾")==null)
        awaitLabel("恢复")
        val keep=java.util.concurrent.atomic.AtomicReference<String>()
        val source=revisitRecords(listOf(diary),emptyList()).single()
        show { FavoriteComposer(source,app.photos,false,{},{_,text,_->keep.set(text)}) }
        val quote="刚好看见最后一点晚霞。"
        fun selectQuote() {
            uiAutomation.clearCache()
            val target=checkNotNull(editor(uiAutomation.rootInActiveWindow))
            val start=diary.markdown.indexOf(quote)
            check(target.performAction(Node.ACTION_SET_SELECTION,android.os.Bundle().apply {
                putInt(Node.ACTION_ARGUMENT_SELECTION_START_INT,start)
                putInt(Node.ACTION_ARGUMENT_SELECTION_END_INT,start+quote.length)
            }))
            awaitLabel("只留选中")
        }
        selectQuote();shot("quote")
        // A real coordinate tap catches a system copy menu overlapping the selection action.
        val bounds=android.graphics.Rect().also { awaitLabel("只留选中").getBoundsInScreen(it) }
        val down=SystemClock.uptimeMillis()
        for(action in listOf(android.view.MotionEvent.ACTION_DOWN,android.view.MotionEvent.ACTION_UP)) {
            val event=android.view.MotionEvent.obtain(down,SystemClock.uptimeMillis(),action,bounds.exactCenterX(),bounds.exactCenterY(),0)
            event.source=android.view.InputDevice.SOURCE_TOUCHSCREEN
            try { sendPointerSync(event) } finally { event.recycle() }
            SystemClock.sleep(60)
        }
        awaitLabel("恢复原文");shot("excerpt")
        tap("恢复原文");awaitLabel(diary.markdown);selectQuote();tap("只留选中");tap("保存收藏")
        check(keep.get()==quote && source.source.body==diary.markdown)
        show { RecordComments("demo-night",true,emptyList()) }
        tap("写评论");awaitLabel("保存评论");type("后来又去了一次。");tap("返回")
        awaitLabel("继续编辑");shot("leave");tap("继续编辑")
        awaitLabel("后来又去了一次。");tap("返回");tap("放弃修改");awaitLabel("写评论")
        show { PersonEditor(null,{}, {_,_,_,_,_,_,_->}, {}) }
        awaitLabel("保存人物");type("小夏");tap("返回");tap("继续编辑");awaitLabel("小夏")
        show { VisitEditor(app,null,false,{}) }
        awaitLabel("记一次就医");type("测试记录");tap("返回");tap("继续编辑");awaitLabel("测试记录")
        show { TopicEditor(null,emptyList(),false,{},{}) }
        awaitLabel("新建专题");type("一起走过的路");tap("返回");tap("继续编辑");awaitLabel("一起走过的路")
    } finally {
        zip.close()
        runOnMainSync { screen.finish() }
    }
}
