package com.localdiary.android

import android.app.Instrumentation
import android.view.accessibility.AccessibilityNodeInfo as Node
import androidx.compose.runtime.*
import androidx.compose.foundation.lazy.rememberLazyListState
import com.localdiary.android.data.*
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.runBlocking

internal fun Instrumentation.verifyConnections(app:DiaryApplication,db:DiaryDatabase,day:LocalDate,
    show:(@Composable ()->Unit)->Unit,click:(String)->Unit,shot:(String)->Unit,await:(String)->Node) {
    val p=Person("leaf","林禾")
    val now=day.atTime(15,20).atZone(java.time.ZoneId.systemDefault())
    val stamp=now.toInstant().toEpochMilli()
    val order=FoodDetails(FoodKind.Drink,"巷口咖啡","燕麦拿铁","换家店","coffee",DrinkTemperature.LessIce,DrinkSugar.Three)
    val place=Place(22.6,114.0,"花园")
    val tea=Thought("cup",stamp,"Asia/Shanghai","林禾",true,order,latitude=place.lat,longitude=place.lon,placeName=place.name)
    val note=Thought("line",stamp-12000,"Asia/Shanghai","和林禾散步")
    val author=ChatMember(p.id,p.name)
    val messages=listOf(ChatLine(false,"我们明天要不要一起去看花",author),ChatLine(true,"好啊"))
    val chat=UUID.randomUUID().toString()
    val layout=DiaryPhotoLayout(listOf(""),emptyList()).writeConversation(0,0,0,chat,messages,"林禾","微信",listOf(author))
    val d=DiaryEntry("meet",day.toEpochDay(),stamp-60000,"",layout.body,latitude=place.lat,longitude=place.lon,placeName=place.name)
    val a=ChatScan(messages,listOf(ScanSpeaker("阿禾",null,listOf(0))))
    val b=ChatScan(messages+ChatLine(false,"几点出发",author),listOf(ScanSpeaker("阿禾",null,listOf(0,2))))
    val merged=a.appendScreen(b)
    check(merged.lines==b.lines && merged.speakers.single().indices==listOf(0,2))
    val single=ChatScan(listOf(ChatLine(true,"好")),emptyList())
    check(single.appendScreen(single).lines.size==2)
    check(a.appendScreen(b.copy(speakers=listOf(ScanSpeaker("夏天",null,listOf(0,2))))).speakers.size==2)
    val draftKeys=listOf("new-diary/"+UUID.randomUUID(),freshMomentKey(RecordKind.Thought),freshMomentKey(RecordKind.Food))
    val dbTopic=Keepsake("topic","topic","散步")
    try {
        val drafts=app.drafts
        drafts.seed(draftKeys[0],RecordStart(person=p.id,previous="diary/meet",topic="topic",wish="wish",place=place),day,now)
        drafts.seed(draftKeys[1],RecordStart(RecordKind.Thought,person=p.id,place=place),day.minusDays(1),now)
        drafts.seed(draftKeys[2],RecordStart(RecordKind.Food,person=p.id,drink=order),day,now)
        val diary=requireNotNull(drafts.read(draftKeys[0]))
        val quick=requireNotNull(drafts.read(draftKeys[1]))
        val food=requireNotNull(drafts.read(draftKeys[2]))
        check(listOf(diary,quick,food).all{it.strings("added")==listOf(p.id)})
        check(quick.getBoolean("manualPlace") && quick.getString("place")==place.name && quick.has("start"))
        check(!food.has("place") && !food.has("nextOrder") && !food.has("start") && food.getString("drink")==order.drinkName)
        check(food.getString("drinkSugar")=="Three" && food.getString("drinkTemperature")=="LessIce")
        val links=DiaryLinks.read(diary.getJSONObject("links"))
        runBlocking {
            db.personal().save(p)
            db.diaries().save(d)
            db.thoughts().save(tea)
            db.thoughts().save(note)
            db.keepsakes().save(dbTopic)
            db.keepsakes().save(Keepsake("wish","wish","去看花"))
            db.commitDiaryLinks("new","今天",links)
            db.savePrevious("new",diary.strings("previous"))
            check(previousKeys(db.keepsakes().snapshot(),"new")==listOf("diary/meet"))
            check(db.keepsakes().find("wish")!!.recordKeys==listOf("diary/new"))
            db.collectRecords(listOf("thought/line","diary/new","thought/line"),links.topics)
            check(db.keepsakes().find("topic")!!.recordKeys==listOf("diary/new","thought/line"))
            check(db.bookmarkChat("diary/meet",chat))
            check(!db.bookmarkChat("diary/meet",chat))
        }
    }finally{draftKeys.forEach{app.drafts.clear(it)}}
    val rows=revisitRecords(listOf(d),listOf(note,tea))
    var start:RecordStart?=null
    var person:String?=null
    var pin:String?=null
    val actions=RecordShortcuts({start=it},{person=it},{pin=it},{},lazy{emptyList()},lazy{photoOwners(listOf(d),listOf(note,tea))})
    fun render(content:@Composable ()->Unit)=show { CompositionLocalProvider(LocalShortcuts provides actions){content()} }
    fun tap(text:String){click(text);runOnMainSync{}}
    fun hold(text:String){
        var n=await(text)
        while(!n.isLongClickable)n=n.parent ?: error("missing long click")
        check(n.performAction(Node.ACTION_LONG_CLICK))
        android.os.SystemClock.sleep(600)
        runOnMainSync{}
    }
    render{FoodReader(tea,app.photos,{},{})}
    tap("再喝一杯");check(start?.drink==order)
    tap(thoughtTime(tea).format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"))+" · 花园");check(pin==tea.mapRecord()!!.key)
    render{DiaryReader(d,app.photos,rememberLazyListState(),null,false,{},{},{})}
    tap("林禾");check(person==p.id)
    tap("写后续");check(start?.previous=="diary/meet")
    person=null
    render{BirthdayList(listOf(p),actions.person);WriteHere("在这里记一条",day,place=place)}
    app.getSharedPreferences("recent-reading-days",0).edit().remove("diary/meet").apply()
    app.getSharedPreferences("bookmarks",0).edit().remove("meet").apply()
    tap("林禾的生日");check(person==p.id)
    tap("在这里记一条");tap("碎碎念");check(start==RecordStart(RecordKind.Thought,day,place=place))
    render{TimelineEntry(CalendarRecord.Moment(note),app.photos){}}
    hold("和林禾散步");await("编辑");shot("con-actions")
    tap("加入专题");await("确认专题")
    render{TopicDetail(dbTopic,rows,false,{_,_->},{},{},{})}
    tap("收录记录");tap("写一篇日记");check(start?.topic=="topic")
    render{PersonalSection("人物",listOf(d),listOf(tea,note),{_,_->},p.id,{})}
    tap("和林禾记一条");tap("吃喝");check(start?.person==p.id && start?.kind==RecordKind.Food)
    shot("con-person");tap("修改关联");tap("那天的我们");await("和林禾散步");await("林禾：我们明天要不要一起去看花");shot("con-day")
    render{AllRecordResults(listOf(d),listOf(note),listOf(tea),"",{}){_,_,_->}}
    hold("和林禾散步");tap("全选");await("已选 3");shot("con-search")
    tap("加入专题");tap("散步");tap("确认专题")
    repeat(30){
        if(runBlocking{db.keepsakes().find("topic")!!.recordKeys.contains("food/cup")})return@repeat
        android.os.SystemClock.sleep(250)
    }
    check(runBlocking{db.keepsakes().find("topic")!!.recordKeys.contains("food/cup")})
    render{
        var wish by remember{mutableStateOf(Keepsake("walk","wish","去公园"))}
        WishDetail(wish,rows,false,{_,_->},{},{},{ next,saved -> wish=next; saved() },{})
    }
    tap("我做到了");tap("写一篇日记");check(start?.wish=="walk" && start?.day==LocalDate.now())
    render{
        val visit=Visit("doctor",day.toEpochDay(),"旧缘由","花园医院","眼科",listOf("视力"),"旧结果")
        var next by remember{mutableStateOf(false)}
        if(next)VisitEditor(app,null,false,{},visit)
        else VisitDetail(app,visit,{},{},{}){next=true}
    }
    tap("记复诊");await("花园医院");await("眼科");shot("con-visit")
    val ref=UUID.randomUUID().toString()
    val file=app.photos.original(ref)
    try{
        file.parentFile?.mkdirs()
        val bitmap=android.graphics.Bitmap.createBitmap(120,165,android.graphics.Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(0xffdae4e7.toInt())
        file.outputStream().use{bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)}
        bitmap.recycle()
        val imageNote=note.copy(photos=listOf(ref))
        runBlocking{db.thoughts().save(imageNote)}
        var opened=""
        val withImage=RecordShortcuts({},{},{},{},lazy{emptyList()},lazy{photoOwners(emptyList(),listOf(imageNote))})
        render{
            CompositionLocalProvider(LocalShortcuts provides withImage,LocalOpenPhotoSource provides {id,diary,photo->
                check(!diary && photo==ref);opened=id
            }){
                PhotoViewer(app.photos,ref,showSource=true,onViewDay={}){}
            }
        }
        tap("收藏当前内容")
        repeat(20){
            if(runBlocking{db.keepsakes().snapshot().none{it.sourcePhotoKey!=null}})android.os.SystemClock.sleep(250)
        }
        val bookmark=runBlocking{db.keepsakes().snapshot().single{it.sourcePhotoKey!=null}}
        check(bookmark.recordKeys==listOf("thought/line") && bookmark.photos.isEmpty())
        tap("查看原记录");check(opened=="line")
    }finally{file.delete()}
    val target=requireNotNull(tea.mapRecord())
    val pier=d.copy(id="pier",latitude=22.54,longitude=114.27,placeName="码头")
    var pinTarget by mutableStateOf("record:"+target.key)
    var mapRows by mutableStateOf(listOf(d,pier))
    var drinks by mutableStateOf(listOf(tea))
    render {
        SummaryHeading("记录地点",{})
        DiaryMapScreen(app.maps,mapRows,listOf(note),drinks,app.photos,pinTarget,{},{}){}
    }
    await("在这里记一条");shot("con-map")
    tap("在这里记一条");tap("吃喝")
    check(start?.place==target.point && start?.kind==RecordKind.Food)
    tap("回顾");await("地点回顾")
    // A transient empty emission must not forget a review of the same pin.
    runOnMainSync { mapRows=emptyList();drinks=emptyList() }
    await("还没有带地点的记录")
    runOnMainSync { mapRows=listOf(d,pier);drinks=listOf(tea) }
    await("地点回顾")
    // Removing the last record at this pin must not transfer the review to another pin.
    runOnMainSync { mapRows=listOf(pier);drinks=emptyList() }
    await("记录了 1 个地点")
    runOnMainSync { pinTarget="record:"+requireNotNull(pier.mapRecord()).key }
    await("在这里记一条")
    tap("回顾");await("地点回顾")
}
