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
import org.json.JSONObject
import java.io.File
import java.time.LocalDate
import java.util.UUID
import java.util.zip.*

internal fun Instrumentation.verifyRevisit() = runBlocking {
    val app=targetContext.applicationContext as DiaryApplication
    check(app.packageName.endsWith(".daycheck")) { "Requires the isolated test application" }
    val photos=app.photos
    val source=Room.inMemoryDatabaseBuilder(targetContext,DiaryDatabase::class.java).build()
    val dest=Room.inMemoryDatabaseBuilder(targetContext,DiaryDatabase::class.java).build()
    val failed=Room.inMemoryDatabaseBuilder(targetContext,DiaryDatabase::class.java).build()
    val archive=File.createTempFile("revisit", ".zip",app.cacheDir)
    val bad=File.createTempFile("revisit-bad", ".zip",app.cacheDir)
    val refs=mutableSetOf<String>()
    val uiIds=mutableSetOf<String>()
    val prefix="revisit-check-"+UUID.randomUUID()
    val sampleDiaryId=prefix+"-diary"
    val sampleThoughtId=prefix+"-thought"
    val now=System.currentTimeMillis()
    val day=LocalDate.of(2026,12,11)
    val png=java.io.ByteArrayOutputStream().also {out->
        Bitmap.createBitmap(240,320,Bitmap.Config.ARGB_8888).apply {eraseColor(android.graphics.Color.rgb(160,185,177))}
            .let {it.compress(Bitmap.CompressFormat.PNG,100,out);it.recycle()}
    }.toByteArray()
    fun image()=photos.importOriginal(png.inputStream()).also(refs::add)
    var activity:MainActivity?=null
    try {
        // Rebuild the historical schema instead of dropping columns from today's database.
        verifyJournalUpgrade(app, 17)
        val original=image()
        val snapshot=image()
        check(original!=snapshot)
        val entry=DiaryEntry(sampleDiaryId,day.toEpochDay(),now,"","和小乔去看海，傍晚的风很舒服。",photos=listOf(original))
        val thought=Thought(sampleThoughtId,now-1000,"Asia/Shanghai","想把今天的天空留下来。")
        source.diaries().save(entry);source.thoughts().save(thought)
        val favorite=Keepsake("favorite-test","favorite","照片",recordKeys=listOf("diary/"+entry.id),photos=listOf(snapshot))
        val wish=Keepsake("wish-test","wish","和小乔去看海","想在日落的时候坐一会儿",listOf("diary/"+entry.id,"thought/"+thought.id),completedAt=now)
        val topic=Keepsake("topic-test","topic","十二月的小确幸","慢慢攒起来的好日子",wish.recordKeys,topicIcon="melon")
        val cover=Keepsake("cover/${day.toEpochDay()}","cover","日历封面",recordKeys=listOf("diary/"+entry.id),photos=listOf(image()),epochDay=day.toEpochDay())
        listOf(favorite,wish,topic,cover).forEach {source.keepsakes().save(it)}
        val all=revisitRecords(listOf(entry),listOf(thought))
        check(memoryDeck(all,123).toSet()==all.toSet())
        check(memoryDeck(all,123)==memoryDeck(all,123))
        check(memoryDeck(emptyList(),0).isEmpty())
        check(groupPersonRecords(listOf(Person("p","小乔")),all.map{it.source})["p"]!!.linked.single().key=="diary/"+entry.id)
        source.keepsakes().save(wish.copy(completedAt=null));check(source.keepsakes().find(wish.id)!!.completedAt==null)
        source.keepsakes().save(wish)
        archive.outputStream().use {exportJournal(source,photos,it,draftSnapshot=emptyMap<String,String>())}
        check(readJournal(dest,photos,archive,false).keepsakes==4 && dest.keepsakes().snapshot().isEmpty())
        dest.diaries().save(entry.copy(markdown="本机修改后的版本"))
        val conflict=readJournal(dest,photos,archive,false).conflicts.single()
        readJournal(dest,photos,archive,true,mapOf(entry.id to RestoreDecision(conflict.localVersion,conflict.backupVersion,RestoreChoice.Both)))
        val duplicate=dest.diaries().snapshot().single {it.id!=entry.id}
        check(dest.keepsakes().find(wish.id)!!.recordKeys.first()=="diary/"+duplicate.id)
        check(dest.keepsakes().find(favorite.id)!!.photos.single()!=snapshot)
        refs+=dest.diaries().snapshot().flatMap{it.photos}+dest.keepsakes().snapshot().flatMap{it.photos}
        val before=File(app.filesDir,"photos").list()!!.toSet()
        check(readJournal(dest,photos,archive,true).keepsakes==0)
        check(File(app.filesDir,"photos").list()!!.toSet()==before)
        dest.keepsakes().delete(topic.id)
        readJournal(dest,photos,archive,true)
        check(dest.keepsakes().find(topic.id)!!.recordKeys.first()=="diary/"+duplicate.id)
        check(dest.keepsakes().find(topic.id)!!.topicIcon=="melon")
        check(topic.archiveRow().keptRow()==topic)
        check(topic.archiveRow().apply {remove("topicIcon")}.keptRow().topicIcon==null)
        check(dest.keepsakes().find(wish.id)!!.completedAt==now)
        // A malformed tail must roll back records and all newly imported pictures.
        ZipFile(archive).use {input-> ZipOutputStream(bad.outputStream()).use {output->
            input.entries().asSequence().forEach {part->output.part(part.name) {out->
                if(part.name=="keepsakes.json") {
                    val json=JSONObject(input.document(part.name));val items=json.getJSONArray("items")
                    items.put(JSONObject(items.getJSONObject(0).toString()).put("id","broken").put("kind","invalid"))
                    out.write(json.toString().toByteArray())
                } else input.getInputStream(part).use {it.copyTo(out)}
            }}
        }}
        val beforeBad=File(app.filesDir,"photos").list()!!.toSet()
        check(runCatching {readJournal(failed,photos,bad,true)}.isFailure)
        check(failed.diaries().snapshot().isEmpty() && failed.keepsakes().snapshot().isEmpty())
        check(File(app.filesDir,"photos").list()!!.toSet()==beforeBad)
        // Snapshot is independent when the original disappears.
        photos.remove(original)
        check(photos.decode(snapshot,32)!=null)
        // Existing backups without the new section still import normally.
        ZipFile(archive).use {input->ZipOutputStream(bad.outputStream()).use {output->
            input.entries().asSequence().filterNot {it.name=="keepsakes.json" || it.name.startsWith("keepsakes/")}.forEach {part->
                output.part(part.name){out->input.getInputStream(part).use{it.copyTo(out)}}
            }
        }}
        check(readJournal(failed,photos,bad,true).keepsakes==0)
        refs+=failed.diaries().snapshot().flatMap{it.photos}
        check(failed.diaries().snapshot().size==1)
        check(keepsakeSignatures(listOf(wish))!=keepsakeSignatures(listOf(wish.copy(completedAt=null))))
        // A new bookmark owns no files and cannot remove its source.
        val linked=Keepsake(prefix+"photo","favorite","照片",recordKeys=listOf("diary/"+duplicate.id))
        val ref=duplicate.photos.single()
        dest.saveMediaBookmark(photos,linked,ref)
        val saved=dest.keepsakes().find(linked.id)!!
        check(saved.photos.isEmpty() && photos.resolveBookmark(duplicate.photos,saved.sourcePhotoKey!!)==ref)
        dest.recycle(saved)
        check(photos.original(ref).exists())
        // Real Compose screens with temporary rows, removed in finally.
        val sample=entry.copy(photos=listOf(snapshot))
        // Collection edits re-check newly added links in the live Room transaction.
        // Seed the same sources as the UI, including the record re-selected after search.
        app.database.diaries().save(sample)
        app.database.thoughts().save(thought)
        val samples=listOf(favorite.copy(id=prefix+"favorite",title="文字",note="傍晚的风很舒服，想再多坐一会儿。",photos=emptyList()),
            wish.copy(id=prefix+"wish"),topic.copy(id=prefix+"topic"))
        samples.forEach {app.database.keepsakes().save(it);uiIds+=it.id}
        activity=startActivitySync(Intent(targetContext,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        val screen=activity!!
        fun render(section:String) {
            runOnMainSync {screen.setContent {WarmTheme {Column(Modifier.fillMaxSize().background(Paper).statusBarsPadding()) {
                RevisitScreen(section,listOf(sample),listOf(thought),{_,_->},{})
            }}}}
            SystemClock.sleep(450)
        }
        fun capture(name:String) {
            SystemClock.sleep(1150)
            val deadline=SystemClock.uptimeMillis()+20000
            while (true) {
                if (android.os.Build.VERSION.SDK_INT>=33) uiAutomation.clearCache()
                if (uiAutomation.rootInActiveWindow?.packageName?.toString()==app.packageName) break
                check(SystemClock.uptimeMillis()<deadline) { "未等到界面 $name" }
                SystemClock.sleep(100)
            }
            uiAutomation.takeScreenshot()!!.let {bitmap->File(app.cacheDir,"revisit-$name.png").outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()}
        }
        fun find(n:Node?,label:String):Node? {
            if(n==null)return null
            if(n.text?.toString()==label || n.contentDescription?.toString()==label)return n
            for(i in 0 until n.childCount)find(n.getChild(i),label)?.let{return it}
            return null
        }
        fun tap(label:String) {
            val until=SystemClock.uptimeMillis()+18000
            do {
                if(android.os.Build.VERSION.SDK_INT>=33)uiAutomation.clearCache()
                var n=find(uiAutomation.rootInActiveWindow?.takeIf{it.packageName?.toString()==app.packageName},label)
                while(n!=null){if(n.isClickable && n.performAction(Node.ACTION_CLICK)){SystemClock.sleep(250);return};n=n.parent}
                SystemClock.sleep(100)
            }while(SystemClock.uptimeMillis()<until)
            error("没有点到：$label")
        }
        render("收藏与专题");capture("favorites")
        tap("文字");tap("傍晚的风很舒服，想再多坐一会儿。");capture("favorite-detail")
        render("想做的小事");capture("wishes")
        tap("和小乔去看海");capture("done");tap("重新放回想做");capture("planned")
        SystemClock.sleep(300);check(app.database.keepsakes().find(prefix+"wish")!!.completedAt==null)
        tap("我做到了");SystemClock.sleep(300);check(app.database.keepsakes().find(prefix+"wish")!!.completedAt!=null)
        tap("编辑");capture("edited");tap("关联记录")
        capture("link-picker");tap("确认关联");tap("保存")
        render("收藏与专题");tap("专题收藏");capture("topic-list");tap("十二月的小确幸");capture("topic")
        tap("编辑");capture("topic-editor");tap("关联记录");capture("topic-picker")
        tap("和小乔去看海，傍晚的风很舒服。")
        tap("确认关联");tap("保存")
        SystemClock.sleep(300)
        check(app.database.keepsakes().find(prefix+"topic")!!.recordKeys==listOf("thought/"+thought.id))
        tap("编辑");tap("关联记录")
        fun editable(n:Node?):Node? {
            if(n==null)return null
            if(n.isEditable)return n
            for(i in 0 until n.childCount)editable(n.getChild(i))?.let{return it}
            return null
        }
        val searchField = (1..50).firstNotNullOfOrNull {
            if(android.os.Build.VERSION.SDK_INT>=33)uiAutomation.clearCache()
            editable(uiAutomation.rootInActiveWindow).also { if(it==null)SystemClock.sleep(100) }
        }
        check(requireNotNull(searchField) { "未找到关联记录的搜索框" }.performAction(Node.ACTION_SET_TEXT,android.os.Bundle().apply {
            putCharSequence(Node.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,"不存在的关键词")
        }))
        capture("topic-search-empty");tap("清空搜索")
        tap("和小乔去看海，傍晚的风很舒服。")
        tap("确认关联");tap("保存")
        tap("专题选项");tap("删除专题");capture("topic-delete");tap("保留")
        check(app.database.keepsakes().find(prefix+"topic")!!.recordKeys.size==2)
        runOnMainSync {screen.setContent {WarmTheme {Column(Modifier.fillMaxSize().background(Paper).safeDrawingPadding()) {
            TopicEditor(null,listOf(sample).let {revisitRecords(it,listOf(thought))},false,{}, {})
        }}}}
        capture("topic-new")
        render("随便翻翻");capture("shuffle");tap("再翻一条")
        tap("抽一天");tap("再抽一天");tap("上个抽到的日子")
        sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
        tap("上一条")
        runOnMainSync {screen.setContent {WarmTheme {Column(Modifier.fillMaxSize().background(Paper).statusBarsPadding()) {
            var selected by remember {mutableLongStateOf(day.toEpochDay())};var week by remember {mutableStateOf(false)}
            DiaryCalendar(calendarRecords(listOf(sample),listOf(thought),emptyList()),photos,selected,{selected=it},{},week,{week=it})
        }}}}
        SystemClock.sleep(400);tap("照片日历");capture("calendar");tap("挑选当天封面");capture("cover-picker")
    } finally {
        activity?.let {runOnMainSync{it.finish()}}
        for(id in uiIds) app.database.keepsakes().find(id)?.let {app.removeKeepsake(it)}
        app.database.diaries().delete(sampleDiaryId)
        app.database.thoughts().delete(sampleThoughtId)
        refs+=dest.keepsakes().snapshot().flatMap{it.photos}
        source.close();dest.close();failed.close();archive.delete();bad.delete()
        refs.forEach{runCatching{photos.remove(it)}}
    }
}
