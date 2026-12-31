package com.localdiary.android

import android.app.Instrumentation
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo as Node
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import com.localdiary.android.data.Thought
import java.util.concurrent.atomic.AtomicReference

internal fun Instrumentation.verifyShelfJourney() {
    val first=WorkNote(WorkKind.Book,"冬日回声","林禾")
    val other=first.copy(credit="小夏")
    val film=WorkNote(WorkKind.Film,"小森林","冬春篇")
    val song=WorkNote(WorkKind.Song,"Echoes","June")
    val oldFilm=WorkNote(WorkKind.Film,"海岸线","第 6 集")
    val oldBook=WorkNote(WorkKind.Book,"公园里的树","陈树")
    val body="  读到这句话，想起小夏。\n\n  下一段。"
    val rows=listOf(first,film,song,first,film.copy(credit="夏秋篇"),oldFilm,other).mapIndexed { i,n ->
        Thought("work-$i",1_700_000_000_000L-60_000*i,"UTC",withWork(n,if (i==0) body else "读到第 ${i+1} 页"),
            placeName=if(i==3) "海边图书馆" else null)
    }
    val memories=workMemories(rows)
    check(nextEpisode(rows,oldFilm.title)=="第 7 集")
    check(nextEpisode(rows,film.title)==null)
    fun latest(credit:String)=rows[5].copy(text=withWork(oldFilm.copy(credit=credit),""))
    check(nextEpisode(listOf(latest("S02E09")),oldFilm.title)=="S02E10")
    check(nextEpisode(listOf(latest("ep. 05")),oldFilm.title)=="ep. 06")
    check(nextEpisode(listOf(latest("第2季 第18集")),oldFilm.title)=="第2季 第19集")
    check(nextEpisode(listOf(latest("第9集").copy(deletedAt=45))+rows,oldFilm.title)=="第 7 集")
    for (credit in listOf("","导演","1999","第3-5集","第9999集","第7集大结局"))
        check(nextEpisode(listOf(latest(credit))+rows,oldFilm.title)==null)
    check(shelfRows(memories,WorkKind.Book," 《冬日》 林禾 ").map{it.entry}==listOf(rows[0],rows[3]))
    check(shelfRows(memories,null,"小夏").single().entry==rows[6])
    check(shelfRows(memories,WorkKind.Film,"冬春").single().entry==rows[1])
    check(shelfRows(memories,WorkKind.Film,"海岸 第6集").single().entry==rows[5])
    check(memories[5].matchesNote(recordSearchTerms("第6集 11月14日")))
    check(!memories[5].matchesNote(recordSearchTerms("第6集 11月4日")))
    check(!memories[5].matchesNote(recordSearchTerms("第16集")))
    val later=memories[5].copy(note=oldFilm.copy(credit="第 16 集"))
    val episodes=listOf(memories[5],later)
    for (query in listOf("第6集","第　6 集","第 6　集")) {
        check(shelfRows(episodes,null,"海岸 $query").single()==memories[5])
        check(episodes.filter { it.matchesNote(recordSearchTerms(query.compactEpisodes())) }.single()==memories[5])
    }
    val lateHit="起".repeat(140)+"🍊"+"文".repeat(9)+"蓝鲸"+"文".repeat(87)+"🍊尾"
    val preview=lateHit.searchExcerpt(listOf("蓝鲸"))
    check(preview.startsWith("…🍊") && preview.endsWith("🍊…") && "蓝鲸" in preview)
    check(lateHit.searchExcerpt(emptyList())==lateHit)
    check(shelfRows(memories,null,"echo　JUNE").single().entry==rows[2])
    check(shelfRows(memories,WorkKind.Book,"echo").isEmpty())
    check(shelfRows(memories,null,"  ")==memories)
    check(withWork(null,memories.first().body)==body)

    val activity=startActivitySync(Intent(targetContext,MainActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
    val page=mutableStateOf("shelf")
    val visible=mutableStateOf(true)
    val request=AtomicReference<RecordStart?>()
    val pick=AtomicReference<WorkNote?>()
    val open=AtomicReference<Thought?>()
    val actions=RecordShortcuts({request.set(it)},{},{},{},lazy{emptyList()},lazy{emptyMap()})
    fun await(description:String,accept:(Node)->Boolean):Node {
        fun find(n:Node?):Node? {
            if(n==null) return null
            if(n.isVisibleToUser && accept(n)) return n
            for(i in 0 until n.childCount) find(n.getChild(i))?.let{return it}
            return null
        }
        val end=SystemClock.uptimeMillis()+25_000
        do {
            uiAutomation.clearCache()
            find(uiAutomation.rootInActiveWindow?.takeIf{it.packageName?.toString()==targetContext.packageName})?.let{return it}
            SystemClock.sleep(120)
        } while(SystemClock.uptimeMillis()<end)
        error("书影音未找到 $description")
    }
    fun label(text:String)=await(text){it.text?.toString()==text || it.contentDescription?.toString()==text}
    fun tap(text:String) {
        var control=label(text)
        while(!control.isClickable) control=control.parent ?: error("无法点击 $text")
        check(control.isEnabled && control.performAction(Node.ACTION_CLICK))
        SystemClock.sleep(370)
    }
    fun enter(value:String,replace:String?=null) {
        val input=await(value){it.isEditable && (replace==null || it.text?.toString()==replace)}
        check(input.performAction(Node.ACTION_SET_TEXT,Bundle().apply{
            putCharSequence(Node.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,value)
        }))
        SystemClock.sleep(370)
    }
    fun revisit() {
        runOnMainSync { visible.value=false }
        label("暂离")
        runOnMainSync { visible.value=true }
    }
    try {
        runOnMainSync {
            activity.setContent {
                WarmTheme {
                    val holder=rememberSaveableStateHolder()
                    if(!visible.value) Text("暂离",Modifier.systemBarsPadding())
                    else holder.SaveableStateProvider(page.value) {
                        CompositionLocalProvider(LocalShortcuts provides actions) {
                            Column(Modifier.fillMaxSize().systemBarsPadding()) {
                                when(page.value) {
                                    "shelf" -> WorkShelf(memories,{error("提前离开书影音")}) { open.set(it) }
                                    "film" -> WorkPicker(oldFilm,{},rows){pick.set(it)}
                                    "continue" -> WorkPicker(oldFilm.work,{},rows){pick.set(it)}
                                    "book" -> WorkPicker(oldBook,{},rows){pick.set(it)}
                                    else -> error("未知的书影音测试页面")
                                }
                            }
                        }
                    }
                }
            }
        }
        tap("搜索书影音")
        enter("冬日 林禾")
        tap("回顾《冬日回声》的 2 条记录，在读，林禾")
        label("在读 · 林禾 · 2 条")
        revisit()
        label("在读 · 林禾 · 2 条")
        tap("搜索这部作品的记录")
        enter("海边 下一段")
        label("没有找到记录")
        enter("海边 11月14日")
        revisit()
        label("海边 11月14日")
        tap("读到第 4 页")
        check(open.getAndSet(null)==rows[3])
        enter("小夏")
        label(body.searchExcerpt(listOf("小夏")))
        captureSearchScreen("shelf")
        tap(body.searchExcerpt(listOf("小夏")))
        check(open.getAndSet(null)==rows[0])
        tap("返回")
        label("在读 · 林禾 · 2 条")
        tap("接着记《冬日回声》")
        check(request.get()==first.continueToday() && open.get()==null)
        tap("返回")
        label("冬日 林禾")
        tap("接着记《冬日回声》，在读，林禾")
        check(request.get()==first.continueToday())
        enter("小夏")
        tap("接着记《冬日回声》，在读，小夏")
        check(request.get()==other.continueToday())
        tap("读到第 7 页")
        check(open.get()==rows.last())
        enter("冬春")
        tap("回顾《小森林》的 2 条记录")
        label("夏秋篇")
        tap("搜索这部作品的记录")
        enter("夏秋")
        tap("读到第 5 页")
        check(open.getAndSet(null)==rows[4])
        tap("返回")
        label("冬春篇")
        tap("接着记《小森林》")
        check(request.get()?.work==film.work)
        tap("返回")
        label("冬春")
        tap("返回")
        label("搜索书影音")

        runOnMainSync { page.value="continue" }
        tap("放入碎碎念")
        check(pick.get()==oldFilm.work)
        label("填入第 7 集")
        captureSearchScreen("episode")
        tap("填入第 7 集")
        revisit()
        tap("放入碎碎念")
        check(pick.get()==oldFilm.copy(credit="第 7 集"))
        runOnMainSync { page.value="film" }
        enter("小森",oldFilm.title)
        tap(film.title)
        revisit()
        tap("撤销填入")
        label(oldFilm.credit)
        tap(film.title)
        tap("放入碎碎念")
        check(pick.get()==film.work)
        tap("撤销填入")
        enter("第 2 集",oldFilm.credit)
        tap(film.title)
        tap("放入碎碎念")
        check(pick.get()==film.copy(credit="第 2 集"))

        runOnMainSync { page.value="book" }
        enter("冬日",oldBook.title)
        tap(first.credit)
        tap("撤销填入")
        label(oldBook.credit)
        tap(other.credit)
        tap("放入碎碎念")
        check(pick.get()==other && withWork(pick.get(),memories.first().body)==other.line+"\n"+body)
    } finally {
        runOnMainSync { activity.finish() }
    }
}
