package com.localdiary.android

import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Bundle
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo as Node
import androidx.compose.runtime.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.localdiary.android.data.DiaryEntry
import com.localdiary.android.data.Thought
import com.localdiary.android.data.Keepsake
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import org.json.JSONObject

internal fun Instrumentation.verifyCompactMedia(app:DiaryApplication,
    show:(@Composable ()->Unit)->Unit,shot:(String)->Unit,await:(String)->Node) {
    val note=WorkNote(WorkKind.Book,"十二月的图书馆里永远有一扇没关好的窗","路过这间图书馆的某位朋友")
    val whenWritten=LocalDate.of(2024,12,28).atTime(23,58).atZone(ZoneId.systemDefault())
    val details=ThoughtDetails("{}",whenWritten,Place(22.5,114.0,"深圳人才公园南门附近"),true,null,false,false,{false},{},{},{})
    show {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            CompositionLocalProvider(LocalDensity provides Density(constraints.maxWidth/320f,1.35f)) {
                Column(Modifier.fillMaxSize().padding(horizontal=20.dp,vertical=20.dp),
                    verticalArrangement=Arrangement.spacedBy(16.dp)) {
                    JournalSegments(listOf("全部","在读","在看","在听"),"在读",{it}){}
                    WorkMark(note,Modifier.fillMaxWidth())
                    Spacer(Modifier.weight(1f))
                    ThoughtControls(details,emptyList(),app.maps,emptyList(),true) {
                        IconButton({}){JournalIcon(JournalIcons.Photo,"添加照片",Modifier.size(20.dp))}
                        ThoughtMoodPicker(null,true,{},compact=true)
                        WorkTool(true,note){}
                    }
                }
            }
        }
    }
    await("编辑书影音")
    shot("compact-media")
    fun rect(label:String)=android.graphics.Rect().also{await(label).getBoundsInScreen(it)}
    val time=rect("2024年12月28日 23:58")
    val place=rect("选择地点")
    val tool=rect("编辑书影音")
    check(!android.graphics.Rect.intersects(time,place) && !android.graphics.Rect.intersects(place,tool))
    check(time.height()<tool.height()*2)
    val colors=mapOf(
        LocalDate.of(2027,8,1) to android.graphics.Color.WHITE,
        LocalDate.of(2027,8,2) to 0xff98b9c8.toInt(),
        LocalDate.of(2027,8,31) to 0xffefaf87.toInt()
    )
    show {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            CompositionLocalProvider(LocalDensity provides Density(constraints.maxWidth/320f,1.35f)) {
                ColorCalendar(colors,{}, {})
            }
        }
    }
    val first=rect("查看1日照片")
    val last=rect("查看31日照片")
    val download=rect("保存图片")
    val share=rect("分享图片")
    val title=rect("拾色月历")
    check(first.top<last.top && first.left>last.left)
    check(!android.graphics.Rect.intersects(share,download) && !android.graphics.Rect.intersects(title,download))
    shot("compact-flowers")
}

internal fun Instrumentation.verifyMediaShelf(app:DiaryApplication,day:LocalDate,files:MutableList<File>,
    show:(@Composable ()->Unit)->Unit,tap:(String)->Unit,shot:(String)->Unit,await:(String)->Node) {
    val now=day.atTime(0,40).atZone(ZoneId.of("Asia/Shanghai"))
    val notes=listOf(WorkNote(WorkKind.Song,"晚风","陈婧霏"),WorkNote(WorkKind.Book,"海边的卡夫卡","村上春树"),
        WorkNote(WorkKind.Film,"小森林","夏秋篇"),WorkNote(WorkKind.Song,"日落大道","梁博"))
    val captions=listOf("绕远走了一站，刚好听完整首。","看到书签，才想起来上次是在海边读的。","看完也想切个冰西瓜。","坐在回家的末班车上。")
    val rows=notes.mapIndexed{i,n ->
        Thought("shelf"+i,now.minusDays(i.toLong()).toInstant().toEpochMilli(),now.zone.id,withWork(n,captions[i]))
    }
    val works=workMemories(rows.reversed()+listOf(rows[0].copy(isFood=true),rows[1].copy(deletedAt=1L)))
    check(works.map{it.note}==notes && works.map{it.body}==captions)
    check(recentWorks(rows+rows,WorkKind.Song)==listOf(notes.first(),notes.last()))
    val winterCaption="等到落雪才看完下半部。"
    val winter=rows[2].copy(id="winter",createdAt=now.minusDays(4).toInstant().toEpochMilli(),
        text=withWork(notes[2].copy(credit="冬春篇"),winterCaption),mood="hopeful")
    val again=rows[0].copy(id="again",createdAt=now.minusDays(5).toInstant().toEpochMilli(),
        text=withWork(notes.first(),"这次坐到了终点。"))
    val all=rows+listOf(winter,again)
    val shelf=workMemories(all.reversed())
    val groups=shelf.groupBy{it.work}
    fun localSong(id:String,hour:Int,zone:String)=rows.first().copy(id=id,zoneId=zone,
        createdAt=day.atTime(hour,0).atZone(ZoneId.of(zone)).toInstant().toEpochMilli())
    val morning=localSong("morning",8,"Pacific/Honolulu")
    val later=localSong("later",10,"Asia/Tokyo")
    check(morning.createdAt>later.createdAt)
    check(workMemories(listOf(morning,later)).map{it.entry.id}==listOf("later","morning"))
    val film=WorkNote(WorkKind.Film,notes[2].title)
    check(groups.getValue(film).map{it.note.credit}==listOf("夏秋篇","冬春篇"))
    check(groups.getValue(notes.first()).map{it.entry.id}==listOf(rows[0].id,again.id))
    check(recentWorks(all,WorkKind.Film)==listOf(film))
    val moreBooks=(1..6).map { n ->
        rows[1].copy(id="book$n",text=WorkNote(WorkKind.Book,"书架上的第${n}本","作者$n").line)
    }
    val library=moreBooks+all
    check(recentWorks(library,WorkKind.Book).let{it.size==5 && notes[1] !in it})
    val authors=listOf(notes[1],notes[1].copy(credit="其他人"))
    check(matchingWorks(authors,WorkNote(WorkKind.Book,"海边","村上"))==listOf(notes[1]))
    check(matchingWorks(authors,WorkNote(WorkKind.Song,"海边")).isEmpty())
    check(matchingWorks(listOf(notes[1]),notes[1]).isEmpty())
    val longWork=WorkNote(WorkKind.Book,"海边的窗🍊".repeat(60_000),"作者甲")
    val longKey=longWork.workKey()
    check(longKey.length<100 && !longKey.contains("海边"))
    check(sequenceOf(longWork.copy(credit="作者乙"),longWork).findWork(longKey)==longWork)
    check(sequenceOf(longWork.copy(kind=WorkKind.Song)).findWork(longKey)==null)
    val sameHash=WorkNote(WorkKind.Book,"Aa")
    check(sameHash.title.hashCode()=="BB".hashCode())
    check(sequenceOf(sameHash.copy(title="BB")).findWork(sameHash.workKey())==null)
    check(sequenceOf(notes[2].work).findWork(film.workKey())==film)
    for(kind in listOf(WorkKind.Song,WorkKind.Book)){
        val first=WorkNote(kind,film.title,"甲")
        val second=first.copy(credit="乙")
        val sameTitle=all+listOf(rows[0].copy(id="a",text=first.line),rows[0].copy(id="b",text=second.line))
        val keys=workMemories(sameTitle).filter{it.note.title==film.title}.groupingBy{it.work}.eachCount()
        check(keys==mapOf(film to 2,first to 1,second to 1))
        check(recentWorks(sameTitle,kind).takeLast(2)==listOf(first,second))
    }
    for(kind in WorkKind.entries){
        check(cardStamp("thought/media",null,true,false,null,work=kind).design.work==kind)
        check(cardStamp("diary/other",null,false,false,null,work=kind).design.work==null)
    }
    check(workNote("在读《花》的时候下雨了")==null && workNote("在听《》")==null)
    check(workNote("在听《茶》")==WorkNote(WorkKind.Song,"茶"))
    val key="new-diary/"+UUID.randomUUID()
    val quick="quick/"+key.substringAfter('/')
    try{
        val fresh=freshMomentKey(RecordKind.Thought)
        try {
            app.drafts.seed(fresh,notes[0].continueToday(),day,now)
            val seed=checkNotNull(app.drafts.read(fresh))
            check(seed.getString("body")==notes[0].line && !seed.has("start") && !seed.has("place"))
            check(seed.getJSONArray("photos").length()==0 && seed.getJSONArray("added").length()==0)
            check(notes[2].continueToday().work?.credit=="")
        } finally {app.drafts.clear(fresh)}
        val incoming=Intent(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT,"一张车票\r\nhttps://example.invalid/test")
        val shared=checkNotNull(incoming.journalText())
        check(shared=="一张车票\nhttps://example.invalid/test")
        check(incoming.setType("image/png").journalText()==null)
        check(incomingTextDraft(app,RecordKind.Diary,shared,key,now).day==diaryAttributionDay(now,null,app.diaryCutoff()).toEpochDay())
        check(app.drafts.read(key)?.getString("body")==shared)
        check(incomingTextDraft(app,RecordKind.Thought,captions[0],key,now).momentKey==quick)
        incomingTextDraft(app,RecordKind.Thought,"不要覆盖草稿",key,now)
        val draft=app.drafts.read(quick)!!
        check(draft.getString("body")==captions[0])
        app.drafts.writeMoment(quick,draft.put("manualPlace",true))
        var saved:String?=null
        show {
            QuickThoughtComposer(app.maps,emptyList(),app.photos,false,now,0,null,{error("location not expected")},
                {_,_,_,text,_,_,_->saved=text},{},quick)
        }
        fun enter(label:String,value:String){
            fun inputs(n:Node?):List<Node> {
                if(n==null)return emptyList()
                return if(n.isEditable)listOf(n) else (0 until n.childCount).flatMap{inputs(n.getChild(it))}
            }
            val index=if(label=="歌名" || label=="书名" || label=="电影或剧名")0 else 1
            repeat(20){
                uiAutomation.clearCache()
                val fields=inputs(uiAutomation.rootInActiveWindow)
                if(fields.size==2 && fields[index].performAction(Node.ACTION_SET_TEXT,Bundle().apply{
                    putCharSequence(Node.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,value)
                })) {SystemClock.sleep(350);return}
                SystemClock.sleep(170)
            }
            error("Cannot edit $label")
        }
        tap("添加书影音");tap("在读");await("书名");tap("在听")
        enter("歌名",notes[0].title);enter("歌手",notes[0].credit)
        tap("在读");enter("书名",notes[1].title);enter("作者",notes[1].credit)
        tap("在听")
        shot("media-pick")
        tap("放入碎碎念");await(notes[0].title)
        check(app.drafts.read(quick)?.getString("body")==rows[0].text)
        tap(notes[0].title);tap("移除书影音");await("添加书影音")
        check(app.drafts.read(quick)?.getString("body")==captions[0])
        tap("添加书影音");enter("歌名",notes[0].title);enter("歌手",notes[0].credit)
        tap("放入碎碎念");await(notes[0].title);shot("media-quick")
        tap("记下");runOnMainSync{check(saved==rows.first().text)}
        val row=rows[0].copy(id=UUID.randomUUID().toString())
        val momentKey="moment/"+row.id
        try {
            show {
                RecordEditor(row.id,false,row.text,emptyList(),day,app.photos,false,{},thought=row,moments=rows,
                    onSave={_,_,_,_,_,_,_,_->},onDelete=null)
            }
            tap(notes[0].title);tap("移除书影音");await("添加书影音")
            check(app.drafts.read(momentKey)?.getString("body")==captions[0])
            tap("添加书影音");enter("歌手","梁");tap(notes.last().title);tap("放入碎碎念")
            await(notes.last().title)
            check(app.drafts.read(momentKey)?.getString("body")==withWork(notes.last(),captions[0]))
        } finally {app.drafts.clear(momentKey)}
        var recent:WorkNote?=null
        show {WorkPicker(null,{},all){recent=it}}
        tap("在看");tap(film.title);tap("放入碎碎念")
        runOnMainSync{check(recent==film)}
        show {WorkPicker(null,{},library){recent=it}}
        tap("在读");enter("书名","海边");tap(notes[1].title);tap("放入碎碎念")
        runOnMainSync{check(recent==notes[1])}
        tap("在看");enter("电影或剧名","小森");enter("导演或集数","第 6 集")
        tap(film.title);tap("放入碎碎念")
        runOnMainSync{check(recent==film.copy(credit="第 6 集"))}
        var current by mutableStateOf<WorkNote?>(notes[0])
        var available by mutableStateOf(all)
        show {
            val open=rememberWorkPicker(current,available) { current=it }
            WorkTool(true,current,open)
        }
        fun checkDisabled(label:String) {
            var n:Node?=await(label)
            while(n!=null && n.isEnabled) n=n.parent
            check(n!=null) { "Unexpectedly enabled: $label" }
        }
        // Cancel from a different tab, return to the unfinished book, then
        // undo a history choice without losing either partial field.
        tap("编辑书影音");tap("在读")
        enter("书名","海边");enter("作者","村上")
        tap("在听");tap("取消");tap("继续编辑");tap("在读")
        await("海边");await("村上")
        tap(notes[1].title);tap("在看");tap("在读");tap("撤销填入")
        await("海边");await("村上")
        tap(notes[1].title)
        runOnMainSync { available=all.filterNot { it.id==rows[1].id } }
        await("历史作品已变更，请重新选择。")
        checkDisabled("放入碎碎念")
        tap("撤销填入");await("海边");await("村上")
        tap("移除书影音");tap("继续编辑")
        tap("在听");tap("放入碎碎念");tap("放弃修改")
        await("编辑书影音")
        runOnMainSync { check(current==notes[0]) }
        tap("编辑书影音");tap("在读");tap("取消");await("编辑书影音")
        tap("编辑书影音")
        runOnMainSync { current=notes.last() }
        await("原来的书影音已更新，请重新打开。")
        checkDisabled("移除书影音");checkDisabled("放入碎碎念")
        tap("取消");await("编辑书影音")
        runOnMainSync { check(current==notes.last()) }
        var opened:String?=null
        var request:RecordStart?=null
        var visibleShelf by mutableStateOf(shelf)
        val shortcuts=RecordShortcuts({request=it},{},{},{},lazy{emptyList()},lazy{emptyMap()})
        show {
            CompositionLocalProvider(LocalShortcuts provides shortcuts) {
                WorkShelf(visibleShelf,{}){opened=it.id}
            }
        }
        await(notes[0].title);shot("media-shelf")
        tap("接着记《晚风》");runOnMainSync {check(request==notes.first().continueToday() && opened==null)}
        tap("在看");tap(captions[2]);runOnMainSync {check(opened==rows[2].id)}
        tap("回顾《小森林》的 2 条记录")
        await("夏秋篇");await("冬春篇");shot("media-history")
        tap("接着记《小森林》")
        runOnMainSync{check(request?.work==film && opened==rows[2].id)}
        tap(winterCaption);runOnMainSync{check(opened==winter.id)}
        tap("返回");await("回顾《小森林》的 2 条记录")
        check(uiAutomation.rootInActiveWindow.findAccessibilityNodeInfosByText("晚风").isEmpty())
        tap("全部");await("回顾《晚风》的 2 条记录")
        tap("回顾《晚风》的 2 条记录")
        runOnMainSync{visibleShelf=shelf.filterNot { it.entry.id==again.id }}
        await("在听 · 陈婧霏 · 1 条")
        runOnMainSync{visibleShelf=shelf.filterNot { it.work==notes.first() }}
        await(notes[1].title)
        tap("在看");tap("回顾《小森林》的 2 条记录")
        runOnMainSync{visibleShelf=emptyList()}
        await("还没有书影音记录")
        runOnMainSync{visibleShelf=shelf}
        await("夏秋篇");await("冬春篇");tap("返回")
        await("回顾《小森林》的 2 条记录")
        // These are on the previous date in Shenzhen, but the heading and clock must agree in Tokyo.
        val tokyo=day.atTime(0,30).atZone(ZoneId.of("Asia/Tokyo"))
        val walk=Thought("walk",tokyo.toInstant().toEpochMilli(),tokyo.zone.id,"沿着河走了走。")
        val drink=walk.copy(id="drink",createdAt=tokyo.plusMinutes(10).toInstant().toEpochMilli(),
            isFood=true,text="热可可")
        val late=day.plusDays(1).atTime(1,12).atZone(ZoneId.systemDefault())
        val journal=DiaryEntry("night",day.toEpochDay(),late.toInstant().toEpochMilli(),"","补上昨天。")
        val linked=revisitRecords(listOf(journal),listOf(walk,drink))
        check(linked.all{it.source.date==day})
        check(linked.filter{it.moment!=null}.associate{it.source.type to it.topicTime(now.zone)}==
            mapOf("碎碎念" to "00:30","吃喝" to "00:40"))
        show {linked.forEach{TopicRecordPreview(it,timeline=true)}}
        await("碎碎念 · 00:30");await("吃喝 · 00:40");await("日记 · 次日 01:12")
        fun mail(id:String,title:String,write:Long,deliver:Long)=Keepsake(
            id,"letter",title,"私人信件",epochDay=day.plusDays(deliver).toEpochDay(),
            createdAt=day.minusDays(write).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli())
        val letters=listOf(mail("today","给搬完家那天的我",130,0),mail("first","去海边的约定",244,-13),
            mail("other","回家路上别忘了买花",75,-13),mail("later","信封上的秘密",10,23))
        val replies=listOf(Keepsake("r","reply","today","我记得。"))
        var picked:String?=null
        show {
            SummaryHeading("给未来的信",{}) {AddPersonal("写信"){}}
            LetterInbox(letters,letters+replies,day){picked=it}
        }
        tap("给搬完家那天的我");runOnMainSync{check(picked=="today")}
        await("去海边的约定");shot("inbox")
        tap("在路上")
        val envelopeLabel=await("还有 23 天")
        fun exposes(node:Node?):Boolean {
            if(node==null)return false
            if(listOf("信封上的秘密","私人信件","我记得。").any{node.text?.contains(it)==true})return true
            return (0 until node.childCount).any{exposes(node.getChild(it))}
        }
        check(!exposes(uiAutomation.rootInActiveWindow))
        tap(envelopeLabel.text.toString());runOnMainSync {check(picked=="later")}
        val fronts=List(3){i->
            val ref=UUID.randomUUID().toString()
            val f=app.photos.original(ref)
            f.parentFile?.mkdirs();files+=f
            val bmp=Bitmap.createBitmap(840,680,Bitmap.Config.ARGB_8888)
            bmp.eraseColor(listOf(0xffe3eeec,0xfff9ebdd,0xffe9e9f4)[i].toInt())
            val c=Canvas(bmp);c.translate(90f,40f)
            MochiArtist().paint(c,660f,580f,listOf(Pose.OldPhoto,Pose.Pearls,Pose.Read)[i],1.2f)
            f.outputStream().use{bmp.compress(Bitmap.CompressFormat.JPEG,96,it)}
            bmp.recycle()
            day.plusDays(i.toLong()) to ref
        }
        val originalPhoto=fronts.first().second
        val cover=app.photos.original(originalPhoto).inputStream().use(app.photos::importOriginal)
        files+=app.photos.original(cover)
        val source=CalendarRecord.Moment(rows.first().copy(photos=listOf(originalPhoto)))
        val different=CalendarRecord.Moment(rows.last().copy(photos=listOf(fronts.last().second)))
        kotlinx.coroutines.runBlocking{
            val subject=PhotoOrigin(source.sourceKey,originalPhoto)
            check(app.photos.coverOrigin(cover,listOf(different,source))==subject)
            check(app.photos.coverOrigin(originalPhoto,listOf(source))==subject)
            check(app.photos.coverOrigin(cover,listOf(different))==null)
            check(app.photos.coverOrigin(cover,emptyList())==null)
        }
        var visited:LocalDate?=null
        show {MonthColors(fronts,app.photos,visit={visited=it})}
        tap("本月拾色");tap("播放本月拾色");await("2  /  3")
        tap("暂停拾色");SystemClock.sleep(3600);await("2  /  3");shot("media-album")
        tap("播放本月拾色");await("重新播放");tap("重新播放");await("1  /  3")
        tap("拾色月历");await("保存图片");await("分享图片");await("查看13日照片")
        shot("media-color-month")
        tap("查看13日照片");await("2  /  3")
        tap("选中13日");await("播放本月拾色")
        tap("查看13日记录")
        runOnMainSync {check(visited==day.plusDays(1))}
    }finally{
        app.drafts.clear(key);app.drafts.clear(quick)
    }
}
