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
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import com.localdiary.android.data.*
import java.io.File
import java.time.*
import kotlinx.coroutines.flow.first

/** Exercise real composables with synthetic fixtures. Any writes use in-memory stores or a private temporary key. */
internal fun Instrumentation.verifyDeepUi(walk:Boolean=false,secondary:Boolean=false,review:Boolean=false,newYear:Boolean=false,navigation:String?=null) {
    val app=targetContext.applicationContext as DiaryApplication
    val screen=startActivitySync(Intent(targetContext,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
    val day=LocalDate.of(2026,12,11)
    var sequence=0
    val pdfRef=java.util.UUID.randomUUID().toString()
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
    fun shot(name:String, visible:String?=null) {
        // An animated companion can keep the main queue busy indefinitely.
        // Wait for the destination itself, then recheck its bounds below.
        if(visible!=null) awaitLabel(visible)
        SystemClock.sleep(1050)
        if (visible!=null) {
            val bounds=android.graphics.Rect()
            awaitLabel(visible).getBoundsInScreen(bounds)
            check(!bounds.isEmpty) { "$visible outside the window" }
        }
        val deadline=SystemClock.uptimeMillis()+15_000
        while(true) {
            uiAutomation.clearCache()
            if(uiAutomation.rootInActiveWindow?.packageName?.toString()==app.packageName)break
            check(SystemClock.uptimeMillis()<deadline) { "未能显示测试页 $name" }
            SystemClock.sleep(120)
        }
        uiAutomation.takeScreenshot()!!.let {b -> File(app.cacheDir,"deep-ui-$name.png").outputStream().use {b.compress(Bitmap.CompressFormat.PNG,100,it)};b.recycle()}
    }
    fun verifyDraftCancel(tag:String) {
        // The real delete button rechecks ownership and modification time.
        val key="new-diary/"+java.util.UUID.randomUUID()
        val body="本来只想走到路口，却一直走到了海边。"
        try {
            app.drafts.write(key,day.toEpochDay(),body,emptyList(),emptyList(),null)
            val actual=app.photos.draftPreferences.all.filterKeys { it==key }
            val row=draftSummaries(actual,emptyMap()).single()
            show {DraftBox(listOf(row),{},{})}
            tap("删除草稿")
            awaitLabel("删除这份草稿？")
            shot(tag)
            tap("取消")
            awaitLabel(body)
            check(app.drafts.canResume(row))
        } finally {
            app.drafts.clear(key)
        }
    }
    try {
        if(navigation=="friendRemoval") {
            val db=androidx.room.Room.inMemoryDatabaseBuilder(app, DiaryDatabase::class.java).build()
            val friend=Person("leaf","林禾",aliases=listOf("小禾"))
            val diary=DiaryEntry("example",day.toEpochDay(),123,"","今天和小禾去公园散步。")
            try {
                kotlinx.coroutines.runBlocking { db.personal().save(friend) }
                show {
                    val shortcuts=RecordShortcuts({},{},{},{},lazy { emptyList() },lazy { emptyMap() })
                    CompositionLocalProvider(LocalAnnualDatabase provides db,LocalShortcuts provides shortcuts) {
                        PersonalSection("人物",listOf(diary),emptyList(),{_,_->},friend.id,{})
                    }
                }
                shot("friend","删除人物")
                tap("删除人物")
                awaitLabel("删除「林禾」和关联？")
                tap("取消")
                check(kotlinx.coroutines.runBlocking {db.personal().person(friend.id)}==friend)
                tap("删除人物")
                tap("删除人物")
                kotlinx.coroutines.runBlocking {
                    check(db.personal().person(friend.id)==null)
                    val trash=db.trash().expired(Long.MAX_VALUE).single()
                    check(db.restorePersonal(trash).startsWith("已恢复"))
                    check(db.personal().person(friend.id)==friend)
                }
            } finally {
                show { Text("完成") }
                db.close()
            }
            return
        }
        if(navigation=="chatOrder"){
            val friend=Person("leaf","林禾",aliases=listOf("小禾"))
            val pal=ChatMember(friend.id,friend.name)
            val guest=ChatMember("guest:someone","小夏")
            val lines=listOf(ChatLine(false,"我到啦",pal),ChatLine(true,"好呀"),ChatLine(false,"去公园吗",guest))
            val draft=ChatDraft("周末散步","微信",lines,"晚点再说",true,listOf(pal,guest))
            val session=ConversationSession(kotlinx.coroutines.MainScope(),null,draft,ChatHints())
            show {
                ConversationPage(session,app.photos,null,{},{}) {_,_,_,_->}
            }
            fun drag(start:String,end:String) {
                val a=android.graphics.Rect().also { awaitLabel(start).getBoundsInScreen(it) }
                val b=android.graphics.Rect().also { awaitLabel(end).getBoundsInScreen(it) }
                val t=SystemClock.uptimeMillis()
                fun event(type:Int,y:Float) {
                    val e=android.view.MotionEvent.obtain(t,SystemClock.uptimeMillis(),type,a.exactCenterX(),y,0)
                    e.source=android.view.InputDevice.SOURCE_TOUCHSCREEN
                    try { sendPointerSync(e) } finally { e.recycle() }
                }
                event(0,a.exactCenterY())
                SystemClock.sleep(android.view.ViewConfiguration.getLongPressTimeout()+350L)
                val y=if(end=="聊天记录" || b.top>a.top)b.bottom-4f else b.top+4f
                for(i in 1..12) {
                    event(2,a.exactCenterY()+(y-a.exactCenterY())*i/12)
                    SystemClock.sleep(35)
                }
                shot(if(end=="聊天记录")"moving-edge" else if(y>a.top)"moving-down" else "moving-up")
                event(1,y)
                SystemClock.sleep(840)
                waitForIdleSync()
            }
            drag("去公园吗","好呀")
            check(session.lines.value==listOf(lines[0],lines[2],lines[1])){"drag up failed: ${session.lines.value} editing ${session.editing.value}"}
            drag("我到啦","好呀")
            check(session.lines.value==listOf(lines[2],lines[1],lines[0])){"drag down failed: ${session.lines.value} editing ${session.editing.value}"}
            tap("去公园吗")
            tap("插入一句")
            shot("insert","在下方插入")
            tap("在下方插入")
            check(session.editing.value==1 && session.lines.value[1]==ChatLine(false,"",guest))
            awaitLabel("编辑这句话")
            waitForIdleSync()
            uiAutomation.clearCache()
            val text=checkNotNull(uiAutomation.findFocus(Node.FOCUS_INPUT)) { "Inserted line did not gain focus" }
            check(text.isEditable && text.text.isNullOrEmpty()) { "Inserted field is not empty" }
            check(text.performAction(Node.ACTION_SET_TEXT,android.os.Bundle().apply {
                putCharSequence(Node.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,"我带了野餐垫")
            })) { "Could not set inserted text" }
            SystemClock.sleep(450)
            check(session.lines.value[1].text=="我带了野餐垫") { "Text went to another field" }
            tap("上移一句")
            check(session.lines.value.first().text=="我带了野餐垫")
            tap("下移一句")
            tap("收起")
            check(session.input.value==draft.input && session.lines.value[1]==ChatLine(false,"我带了野餐垫",guest))
            check(session.insertLine(0,false)==0)
            check(session.insertLine(0,true)==null)
            session.removeLine(0)
            session.finishRemoval()
            fun block(partner:String,chat:List<ChatLine>)=DiaryPhotoLayout(listOf(""),emptyList())
                .writeConversation(0,0,0,java.util.UUID.randomUUID().toString(),chat,partner,"微信").body
            val chat=block("周末散步",session.lines.value)
            val old=block("小禾",listOf(ChatLine(false,"周六见")))
            val other=block("小夏",listOf(ChatLine(false,"林禾在路上",guest)))
            val note=Thought("weekend",day.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli(),"Asia/Shanghai","林禾",dialogue=chat+old+other)
            val diary=DiaryEntry("d1",day.toEpochDay(),note.createdAt-1,"",chat)
            val rows=personRecords(listOf(diary),listOf(note))
            val match=groupPersonRecords(listOf(friend),rows).getValue(friend.id)
            check(match.linked.size==2)
            val history=sharedDays(friend,match.linked,listOf(diary),listOf(note),day)
            check(history.talks.size==3 && history.talks.count{it.first.key=="thought/weekend"}==2)
            check(history.talks.none{it.second.partnerName=="小夏"})
            show {
                CompositionLocalProvider(LocalShortcuts provides RecordShortcuts({},{},{},{},lazy { emptyList() },lazy { emptyMap() })) {
                    PersonDetail(friend,rows,match,listOf(diary),listOf(note),{},{},{},{_,_->},onDelete={})
                }
            }
            awaitLabel("删除人物")
            tap("对话")
            shot("talks","打开碎碎念")
            val longLines=List(40){ChatLine(false,"第${it+1}句",pal)}
            val longSession=ConversationSession(kotlinx.coroutines.MainScope(),null,
                draft.copy(lines=longLines,input=""),ChatHints())
            show { ConversationPage(longSession,app.photos,null,{},{}) {_,_,_,_->} }
            val visible=longLines.indexOfLast {find(uiAutomation.rootInActiveWindow,it.text)!=null}
            drag("第1句","聊天记录")
            val destination=longSession.lines.value.indexOf(longLines.first())
            check(visible>0 && destination>visible) { "Edge drag: $destination, visible $visible" }
            check(longSession.lines.value.filterNot{it==longLines.first()}==longLines.drop(1))
            return
        }
        if(navigation=="readerAlbum") {
            checkReadingMotion(app)
            val stamp=day.atTime(17,32).atZone(ZoneId.of("Asia/Shanghai")).toInstant().toEpochMilli()
            val entry=DiaryEntry(java.util.UUID.randomUUID().toString(),day.toEpochDay(),stamp,"",
                "五点半，跟小禾说只去海边坐十分钟。\n\n后来有一只很小的狗，把一颗网球搁在我脚边，自己跑到五米开外等着。扔了得有二十次吧，它倒是一次都没有嫌我扔得近。\n\n回去的路上才发现，手里还攥着给它捡的那根小树枝。",
                moods=listOf("calm"),placeName="深圳湾公园")
            show { DiaryReader(entry,app.photos,androidx.compose.foundation.lazy.rememberLazyListState(),null,false,{},{},{}) }
            shot("diary-leaf","编辑日记")
            val note=Thought(entry.id,stamp,"Asia/Shanghai","那只小狗又把球放在了我的脚边。",mood="happy")
            show { ThoughtReader(note,app.photos,emptyList(),{},{}) }
            shot("happy-note","开心团子")
            show {
                Column(Modifier.fillMaxSize().background(CardPaper).padding(18.dp),verticalArrangement=Arrangement.Center) {
                    thoughtMoods.chunked(2).forEach { pair ->
                        Row(Modifier.fillMaxWidth()) {
                            for(mood in pair) Column(Modifier.weight(1f).padding(vertical=10.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                                MomentCompanion(mood,Modifier.fillMaxWidth())
                                Text(mood.label,color=SecondaryInk)
                            }
                        }
                    }
                }
            }
            shot("moods","委屈团子")
            shot("moods-next","好累团子")
            show { CardComposer(revisitRecords(listOf(entry),emptyList()).single(),entry.placeName,resolveDiaryMoods(entry.moods)){} }
            tap("预览卡片")
            shot("save","保存到相册")
            awaitLabel("分享")
            kotlinx.coroutines.runBlocking {
                val pages=List(2){ CardContent("第 $it 页",emptyList(),null,null,emptyList(),true,emptyList(),null) }
                val masks=listOf(emptyList(),listOf(androidx.compose.ui.geometry.Rect(0f,0f,80f,80f)))
                for(target in listOf(CardShareScope.Current(1),CardShareScope.All)) {
                    val uris=app.saveInAlbum({}){write->app.renderCardPages(pages,masks,target,write)}
                    try {
                        check(uris.size==if(target==CardShareScope.All)2 else 1)
                        val bitmap=app.contentResolver.openInputStream(uris.last())!!.use { android.graphics.BitmapFactory.decodeStream(it)!! }
                        check(bitmap.getPixel(12,12)==0xff41454c.toInt())
                        bitmap.recycle()
                    } finally { uris.forEach { app.contentResolver.delete(it,null,null) } }
                }
            }
            verifyDraftCancel("red-bin")
            return
        }
        if (navigation == "thoughtChat") {
            val row = checkThoughtChatStorage(app)
            val quick = freshMomentKey(RecordKind.Thought)
            val saved = java.util.concurrent.atomic.AtomicReference<String>()
            try {
                app.drafts.writeMoment(quick, org.json.JSONObject().put("body","")
                    .put("photos",org.json.JSONArray()).put("manualPlace",true))
                fun composer() = show {
                    QuickThoughtComposer(app.maps,emptyList(),app.photos,false,ZonedDateTime.now(),0,null,{},
                        { _,_,_,text,_,_,chat -> if (text.isEmpty()) saved.set(chat.blocks) },{},quick)
                }
                composer()
                tap("对话")
                awaitLabel("识别聊天截图")
                tap("手动输入")
                fun fields(n:Node?):List<Node> = when {
                    n == null -> emptyList()
                    n.isEditable -> listOf(n)
                    else -> (0 until n.childCount).flatMap { fields(n.getChild(it)) }
                }
                awaitLabel("插入碎碎念")
                uiAutomation.clearCache()
                fun enterMessage(value:String) {
                    uiAutomation.clearCache()
                    val field = fields(uiAutomation.rootInActiveWindow).maxBy { node ->
                        android.graphics.Rect().also { node.getBoundsInScreen(it) }.bottom
                    }
                    check(field.performAction(Node.ACTION_SET_TEXT,android.os.Bundle().apply {
                        putCharSequence(Node.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,value)
                    }))
                    SystemClock.sleep(400)
                }
                enterMessage("晚上见")
                tap("插入碎碎念")
                awaitLabel("晚上见")
                check(app.drafts.read(quick)?.optString("dialogue")?.thoughtChats()?.size == 1)
                composer()
                shot("thought-chat","晚上见")
                tap("收起对话")
                awaitLabel("展开对话")
                check(find(uiAutomation.rootInActiveWindow,"晚上见") == null)
                tap("展开对话")
                awaitLabel("晚上见")
                tap("记下")
                check(saved.get()?.thoughtChats()?.single()?.messages?.single()?.text == "晚上见")
                tap("晚上见")
                tap("移除对话")
                tap("取消")
                awaitLabel("晚上见")
                tap("移除对话")
                tap("确认移除")
                awaitLabel("记下")
                check(find(uiAutomation.rootInActiveWindow,"晚上见") == null)
                check(app.drafts.read(quick)?.optString("dialogue").isNullOrEmpty())
                show { TimelineEntry(CalendarRecord.Moment(row),app.photos,{}) }
                awaitLabel("展开对话")
                check(find(uiAutomation.rootInActiveWindow,"等你呀") == null)
                tap("展开对话")
                shot("thought-chat-open","等你呀")
                tap("收起对话")
                val note = row.copy(text="刚到楼下就收到这条消息。\n今天的晚霞应该会很好看。", mood=thoughtMoods.first().id)
                var opened by mutableStateOf(false)
                show {
                    if (!opened) ThoughtReader(note,app.photos,emptyList(),{}, { opened=true })
                    else RecordEditor(row.id,false,note.text,emptyList(),LocalDate.now(),app.photos,false,{},maps=app.maps,
                        thought=note, onSave={ text,_,_,_,details,_,_,_ -> if (text==note.text) saved.set(details.dialogue) }, onDelete=null)
                }
                shot("thought-note","等你呀")
                tap("编辑碎碎念")
                shot("thought-chat-edit","等你呀")
                tap("收起对话")
                awaitLabel("展开对话")
                check(find(uiAutomation.rootInActiveWindow,"等你呀") == null)
                tap("对话选项")
                tap("编辑对话")
                awaitLabel("保存修改")
                enterMessage("好呀")
                tap("保存修改")
                awaitLabel("好呀")
                awaitLabel("收起对话")
                tap("保存碎碎念")
                val messages = saved.get().thoughtChats().single().messages
                check(messages.size == 4 && messages.last().text == "好呀")
                check(saved.get().chatPersonIds() == row.dialogue.chatPersonIds())
                tap("对话选项")
                tap("移除对话")
                tap("确认移除")
                tap("保存碎碎念")
                check(saved.get().isEmpty())
                val entry = DiaryEntry(java.util.UUID.randomUUID().toString(), day.toEpochDay(),row.createdAt,
                    "", "出门前" + row.dialogue + "出发啦")
                try {
                    show {
                        RecordEditor(entry.id,true,entry.markdown,emptyList(),day,app.photos,false,{},
                            existing=entry, onSave={ text,_,_,_,_,_,_,_ -> saved.set(text) }, onDelete=null)
                    }
                    tap("对话选项")
                    tap("移除对话")
                    tap("确认移除")
                    awaitLabel("已移除对话")
                    check(app.drafts.read(entry.id)?.optString("body") == "出门前出发啦")
                    tap("撤销")
                    awaitLabel("等你呀")
                    tap("保存日记")
                    check(saved.get() == entry.markdown)
                } finally { app.drafts.clear(entry.id) }
            } finally {
                app.drafts.clear(quick)
                app.drafts.clear("moment/"+row.id)
            }
            return
        }
        if (navigation == "timelineDays") { verifyTimelineDays(::show, ::tap); return }
        if (navigation == "scanNamesakes") {
            verifyScanNamesakes(::show,::tap,::awaitLabel,::shot)
            return
        }
        if (navigation!=null && navigation in chatPresetScenarios) {
            verifyChatGroupPresets(navigation,::show, ::tap, ::awaitLabel, ::find, ::shot)
            return
        }
        if(navigation=="chatReaders" || navigation=="shortOptions" || navigation=="chatReturn") {
            verifyReadingSheets(navigation,::show,::tap,::awaitLabel,::shot)
            return
        }
        if (navigation == "collectionPlace") {
            check(app.packageName.endsWith(".daycheck"))
            val dao=app.database.keepsakes()
            val prefix=java.util.UUID.randomUUID().toString()
            val notes=listOf(
                "中午绕到巷口，又看到了那只橘猫。","今天没有赶地铁，沿着河一直走。",
                "树荫里有一张刚好够两个人坐的长椅。","点了两杯热拿铁，一杯没加糖。",
                "在花市挑了一束浅粉的洋桔梗。","海边风大，把伞收起来了。",
                "在旧书店，翻到一张忘了寄的明信片。","去看了傍晚五点那一场电影。",
                "又一次被面包店的香味拐了进去。","小禾在路边捡到一片心形的叶子。",
                "晚霞像融化的橘子糖。","走到桥边，路灯一盏一盏亮起来。",
                "等雨停的十分钟，分吃了一小袋栗子。","今天背了相机，快门只按了两次。",
                "风吹过来，闻到了桂花的味道。","回来才发现，一共走了两万步。")
            val diaries=notes.mapIndexed { i,text ->
                val date=day.minusDays(i.toLong())
                val whenWritten=date.atTime(17+i%5,(i*19)%60).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                DiaryEntry("$prefix-$i",date.toEpochDay(),whenWritten,"",text)
            }
            val topic=Keepsake("$prefix-topic","topic","散步路线",recordKeys=diaries.map{"diary/"+it.id})
            val favorites=notes.mapIndexed { i,text -> Keepsake("$prefix-note-$i","favorite","文字",text,
                createdAt=System.currentTimeMillis()-i*86_400_000L) }
            fun moveList(order:List<String>):Pair<String,Int> {
                var node=awaitLabel(order.first())
                while(node.actionList.none{ it.id==Node.ACTION_SCROLL_FORWARD })
                    node=node.parent?:error("No collection list")
                check(node.performAction(Node.ACTION_SCROLL_FORWARD))
                SystemClock.sleep(1200)
                uiAutomation.clearCache()
                val root=checkNotNull(uiAutomation.rootInActiveWindow)
                val height=android.graphics.Rect().also(root::getBoundsInScreen).height()
                return order.drop(2).firstNotNullOfOrNull { note ->
                    val match=find(root,note) ?: return@firstNotNullOfOrNull null
                    val y=android.graphics.Rect().also(match::getBoundsInScreen).centerY()
                    if(y in (height*3/8)..(height*4/5)) note to y else null
                } ?: error("Missing a visible row after scrolling")
            }
            fun samePlace(mark:Pair<String,Int>) {
                SystemClock.sleep(400)
                val y=android.graphics.Rect().also(awaitLabel(mark.first)::getBoundsInScreen).centerY()
                check(kotlin.math.abs(y-mark.second)<=4) { "Row moved from ${mark.second} to $y" }
            }
            try {
                kotlinx.coroutines.runBlocking { (favorites+topic).forEach { dao.save(it) } }
                show {RevisitScreen("收藏与专题",diaries,emptyList(),{_,_->},{})}
                tap("文字")
                val bookmark=moveList(notes)
                tap("专题收藏")
                tap(topic.title)
                val mark=moveList(collectionRecords(topic,revisitRecords(diaries,emptyList())).map{it.source.body})
                tap("收录记录");tap("选择已有记录");awaitLabel("关联记录");tap("返回")
                samePlace(mark)
                tap("编辑");awaitLabel("编辑专题");tap("返回")
                samePlace(mark)
                shot("topic-return",mark.first)
                tap("返回");tap("单条收藏")
                samePlace(bookmark)
                var selected=awaitLabel("文字")
                shot("favorites-return",bookmark.first)
                while(!selected.isSelected && !selected.isChecked) selected=selected.parent?:error("Collection filter lost")
            } finally {
                kotlinx.coroutines.runBlocking { (favorites+topic).forEach { dao.delete(it.id) } }
            }
            return
        }
        if (navigation == "collectionSearch") {
            check(app.packageName.endsWith(".daycheck"))
            val dao=app.database.keepsakes()
            val prefix=java.util.UUID.randomUUID().toString()
            val stamp=day.atTime(16,0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            fun sample(kind:String,title:String,note:String="")=Keepsake(
                "$prefix/$title",kind,title,note,createdAt=stamp)
            val picks=listOf(sample("wish","在窗边拼完一幅拼图","等下雨天，泡杯热茶。"),
                sample("wish","下雨时去听一次音乐会","记得带伞。"))
            val done=sample("wish","下雨去买一束花").copy(completedAt=stamp,
                epochDay=day.minusMonths(10).toEpochDay())
            val rows=picks+listOf(done,sample("wish","去海边看日落"),
                sample("topic","下雨的周末","带着相机出门"),
                sample("favorite","文字","忽然下雨了，小猫躲在长椅下面。"),
                sample("letter","下雨时拆信","一封不能搜到的信"))
            fun matches(q:String)=rows.filter{it.matchesCollection(recordSearchTerms(q))}
            check(matches("下雨 2026/12/11").size==5)
            check(matches("下雨 2月").single()==done)
            check(matches("小猫").single().kind=="favorite")
            check(matches("相机 周末").single().kind=="topic")
            check(matches("不能搜到").isEmpty())
            check(wishDeck(matches("下雨"),7).toSet()==picks.toSet())
            fun search(label:String) {
                var field=awaitLabel(label)
                while(!field.isEditable) field=field.parent?:error("Missing search field")
                check(field.performAction(Node.ACTION_SET_TEXT,android.os.Bundle().apply {
                    putCharSequence(Node.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,"下雨")
                }))
                SystemClock.sleep(500)
            }
            try {
                kotlinx.coroutines.runBlocking { rows.forEach { dao.save(it) } }
                val mounted = mutableStateOf(true)
                show {
                    val holder=androidx.compose.runtime.saveable.rememberSaveableStateHolder()
                    if (mounted.value) holder.SaveableStateProvider("wishes") {
                        RevisitScreen("想做的小事",emptyList(),emptyList(),{_,_->},{})
                    } else Text("暂离小事")
                }
                fun remount() {
                    runOnMainSync { mounted.value=false }
                    awaitLabel("暂离小事")
                    runOnMainSync { mounted.value=true }
                }
                tap("搜索小事")
                search("小事、备注或日期")
                tap("想做")
                picks.forEach { awaitLabel(it.title) }
                check(find(uiAutomation.rootInActiveWindow,done.title)==null)
                check(find(uiAutomation.rootInActiveWindow,"去海边看日落")==null)
                captureSearchScreen("wish")
                tap("抽一件小事")
                awaitLabel("看看这件")
                val first=picks.single { find(uiAutomation.rootInActiveWindow,it.title)!=null }
                tap("换一件")
                val other=picks.single{ it!=first }
                awaitLabel(other.title)
                tap("看看这件")
                awaitLabel("我做到了")
                tap("返回")
                awaitLabel("下雨")
                tap("返回")
                awaitLabel("去海边看日落")
                // An ordinary draw keeps its position and undo after the
                // containing tab is recreated, without saving a private query.
                tap("抽一件小事")
                awaitLabel("看看这件")
                val eligible=rows.filter { it.kind=="wish" && it.completedAt==null }
                val one=eligible.single { find(uiAutomation.rootInActiveWindow,it.title)!=null }
                tap("换一件")
                awaitLabel("上一件")
                val two=eligible.single { find(uiAutomation.rootInActiveWindow,it.title)!=null }
                check(one.id!=two.id)
                remount()
                awaitLabel("上一件")
                awaitLabel(two.title)
                tap("上一件")
                awaitLabel(one.title)
                tap("看看这件")
                awaitLabel("我做到了")
                tap("返回")
                tap("搜索小事")
                search("小事、备注或日期")
                tap("抽一件小事")
                awaitLabel("看看这件")
                remount()
                awaitLabel("搜索小事")
                check(find(uiAutomation.rootInActiveWindow,"看看这件")==null)
                show { RevisitScreen("收藏与专题",emptyList(),emptyList(),{_,_->},{}) }
                tap("搜索收藏与专题")
                search("收藏内容或日期")
                awaitLabel("忽然下雨了，小猫躲在长椅下面。")
                tap("专题收藏")
                awaitLabel("下雨的周末")
                awaitLabel("下雨")
                check(find(uiAutomation.rootInActiveWindow,"下雨时拆信")==null)
                tap("返回")
                awaitLabel("新建专题")
            } finally {
                kotlinx.coroutines.runBlocking { rows.forEach { dao.delete(it.id) } }
            }
            return
        }
        if (navigation == "visitSearch") {
            val db = androidx.room.Room.inMemoryDatabaseBuilder(app, DiaryDatabase::class.java).build()
            val clinic = Visit("clinic",day.toEpochDay(),"复查视力","市医院","眼科",listOf("视力检查"),
                result="前一周的记录。".repeat(25)+"下次记得带旧眼镜。",reports=listOf("internal-only"),
                reportNames=listOf("上次验光单.pdf","已删的附件"))
            val daily = Visit("self",day.minusMonths(10).toEpochDay(),"起来有点头疼",
                result="午后精神好多了。",selfRecorded=true,temperatureTenths=373)
            val history = listOf(clinic,daily)
            fun hits(query:String, filter:VisitFilter=VisitFilter.All) =
                visitHits(history,filter,recordSearchTerms(query))
            check(hits("2月").single().visit==daily)
            check(hits("2026/12/11 市医院 视力检查").single().context=="视力检查")
            check(hits("眼科 旧眼镜").single().context=="…下次记得带旧眼镜。")
            check(hits("PDF",VisitFilter.Reports).single().context=="上次验光单.pdf")
            check(hits("37.3 头疼 午后",VisitFilter.Body).single().visit==daily)
            check(hits("已删").isEmpty() && hits("internal-only").isEmpty())
            check(hits("医院 午后").isEmpty() && hits("头疼",VisitFilter.Clinic).isEmpty())
            fun search(query:String) {
                var field=awaitLabel("症状、医院、报告名或日期")
                while(!field.isEditable) field=field.parent?:error("Missing search field")
                check(field.performAction(Node.ACTION_SET_TEXT,android.os.Bundle().apply {
                    putCharSequence(Node.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,query)
                }))
                SystemClock.sleep(600)
            }
            try {
                kotlinx.coroutines.runBlocking { history.forEach { db.personal().save(it) } }
                show { CompositionLocalProvider(LocalAnnualDatabase provides db) { VisitScreen(app) {} } }
                tap("搜索健康记录")
                search("眼科 旧眼镜")
                tap("日常")
                awaitLabel("没有找到健康记录")
                tap("就医")
                awaitLabel(clinic.note)
                captureSearchScreen("health")
                tap("清空搜索")
                search("37.3")
                tap("日常")
                tap(daily.note)
                awaitLabel("用药与变化")
                tap("返回")
                awaitLabel("37.3")
                awaitLabel(daily.note)
                tap("清空搜索")
                tap("有附件")
                awaitLabel(clinic.note)
                uiAutomation.clearCache()
                check(find(uiAutomation.rootInActiveWindow,daily.note)==null)
                tap("返回")
                awaitLabel("记身体情况")
                awaitLabel(daily.note)
                // Reopen at a narrow width with enlarged text. No query or filter is retained.
                show {
                    val scale=androidx.compose.ui.platform.LocalDensity.current.density
                    CompositionLocalProvider(LocalAnnualDatabase provides db,
                        androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(scale,1.4f)) {
                        Column(Modifier.width(320.dp).height(560.dp)) { VisitScreen(app) {} }
                    }
                }
                tap("搜索健康记录")
                awaitLabel("症状、医院、报告名或日期")
                tap("有附件")
                awaitLabel(clinic.note)
                val chips=VisitFilter.entries.map { label ->
                    android.graphics.Rect().also { awaitLabel(label.label).getBoundsInScreen(it) }
                }
                check(chips.zipWithNext().all { (a,b)-> a.right <= b.left && a.centerY()==b.centerY() })
                captureSearchScreen("health-small")
            } finally {
                show { Spacer(Modifier.size(1.dp)) }
                db.close()
            }
            return
        }
        if (navigation == "profileEditing") {
            val db = androidx.room.Room.inMemoryDatabaseBuilder(app, DiaryDatabase::class.java).build()
            try {
                val history = (1..36).map { Visit("check-$it", day.minusDays(it.toLong()).toEpochDay(), "体检第${it}次") }
                kotlinx.coroutines.runBlocking { history.forEach { db.personal().save(it) } }
                show { CompositionLocalProvider(LocalAnnualDatabase provides db) { VisitScreen(app) {} } }
                var visible = awaitLabel(history.first().note)
                repeat(3) {
                    var list = visible
                    while (!list.isScrollable) list = list.parent ?: error("Missing health list")
                    check(list.performAction(Node.ACTION_SCROLL_FORWARD))
                    SystemClock.sleep(840)
                    uiAutomation.clearCache()
                    val rows = history.mapNotNull { find(uiAutomation.rootInActiveWindow,it.note) }
                    check(rows.size >= 3)
                    visible = rows[rows.size / 2]
                }
                val target = visible.text.toString()
                check(target != history.first().note)
                tap(target)
                awaitLabel("编辑就医记录")
                tap("返回")
                awaitLabel(target)
                check(find(uiAutomation.rootInActiveWindow,"记身体情况") == null)
                tap(target)
                tap("编辑就医记录")
                tap("保存就医记录")
                awaitLabel("健康记录")
                awaitLabel(target)
            } finally {
                show { Spacer(Modifier.size(1.dp)) }
                db.close()
            }

            val saving = mutableStateOf(false)
            show {
                PersonEditor(Person("test","小禾",listOf("禾苗"),"同学"), {}, {_,_,_,_,_,_,_->}, {}, busy=saving.value)
            }
            fun verifyInputs(enabled: Boolean) {
                for (label in listOf("小禾","同学","移除别名禾苗","生日","认识日期")) {
                    val chain = generateSequence(awaitLabel(label)) { it.parent }
                    check(chain.all { it.isEnabled } == enabled) { "Expected enabled=$enabled for $label" }
                }
            }
            verifyInputs(true)
            runOnMainSync { saving.value=true }
            SystemClock.sleep(500)
            verifyInputs(false)
            runOnMainSync { saving.value=false }
            SystemClock.sleep(500)
            verifyInputs(true)
            tap("移除别名禾苗")
            uiAutomation.clearCache()
            check(find(uiAutomation.rootInActiveWindow,"移除别名禾苗")==null)
            return
        }
        if(navigation=="flashbackQuotes") {
            val db=androidx.room.Room.inMemoryDatabaseBuilder(app,DiaryDatabase::class.java).build()
            val past=day.minusYears(1)
            val zone=ZoneId.systemDefault()
            val text="原来，海风吹过芦苇也会有声音。"
            val record=DiaryEntry("walk",past.toEpochDay(),past.atTime(16,35).atZone(zone).toInstant().toEpochMilli(),
                "","沿着海边多走了一站。"+text)
            val favorite=Keepsake("line","favorite","文字",text,listOf("diary/walk"),createdAt=1)
            val stale=favorite.copy(id="gone",note="后来删掉的句子",createdAt=2)
            val other=favorite.copy(id="other",recordKeys=listOf("diary/trip"),createdAt=3)
            val hit=java.util.concurrent.atomic.AtomicReference<SearchFocus>()
            try {
                check(record.flashbackFocus(listOf(other,stale))==null)
                check(record.copy(markdown="又去了一次海边。").flashbackFocus(listOf(favorite))==null)
                kotlinx.coroutines.runBlocking {listOf(favorite,other,stale).forEach {db.keepsakes().save(it)}}
                val rows=mapOf(past to listOf(CalendarRecord.Diary(record,zone)))
                show { CompositionLocalProvider(LocalAnnualDatabase provides db) {
                    DiaryCalendar(rows,app.photos,day.toEpochDay(),{},{},true,{},onExcerpt={ id,focus ->
                        if(id==record.id)hit.set(focus)
                    })
                } }
                tap("往年的今天")
                shot("quote",text)
                tap(text)
                val focus=checkNotNull(hit.get())
                check(focus.bookmark && focus.word==text && focus.offset==record.markdown.indexOf(text))
                kotlinx.coroutines.runBlocking {db.keepsakes().delete(favorite.id)}
                awaitLabel(record.markdown.diaryPreview())
            } finally {show {};db.close()}
            return
        }
        if(navigation=="visitDaysUi" || navigation=="calendarVisits") {
            val db=androidx.room.Room.inMemoryDatabaseBuilder(app,DiaryDatabase::class.java).build()
            val today=LocalDate.now()
            val original=Visit("days",today.minusDays(3).toEpochDay(),"测试记录",selfRecorded=true,ongoing=true)
            fun saved()=kotlinx.coroutines.runBlocking { checkNotNull(db.personal().visit(original.id)) }
            fun fill(index:Int,text:String) {
                fun fields(n:Node?):List<Node> = buildList {
                    if(n==null) return@buildList
                    if(n.isEditable) add(n) else for(i in 0 until n.childCount) addAll(fields(n.getChild(i)))
                }
                uiAutomation.clearCache()
                val field=fields(uiAutomation.rootInActiveWindow)[index]
                check(field.performAction(Node.ACTION_SET_TEXT,android.os.Bundle().apply {
                    putCharSequence(Node.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,text)
                }))
                SystemClock.sleep(350)
            }
            try {
                kotlinx.coroutines.runBlocking {db.personal().save(original)}
                if(navigation=="calendarVisits") {
                    val target=today.minusDays(1)
                    val clinic=Visit("clinic",target.minusDays(1).toEpochDay(),"复查",endDay=target.toEpochDay())
                    val dao=db.personal()
                    fun visits(date:LocalDate,now:LocalDate=today)=kotlinx.coroutines.runBlocking {
                        dao.visitsOn(date.toEpochDay(),now.toEpochDay()).first().map { it.id }
                    }
                    check(visits(today.plusDays(1)).isEmpty())
                    check(visits(today.minusDays(4)).isEmpty())
                    check(visits(target)==listOf(original.id))
                    show { CompositionLocalProvider(LocalAnnualDatabase provides db) {
                        DiaryCalendar(emptyMap(),app.photos,target.toEpochDay(),{},{},true,{})
                    } }
                    shot("calendar-health","健康记录")
                    tap("健康记录")
                    tap("补记当天")
                    awaitLabel("当天症状")
                    fill(0,"今天嗓子好多了")
                    tap("保存当天补记")
                    shot("daily-log","编辑当天")
                    check(saved().daily.single().day==target.toEpochDay())
                    tap("返回")
                    awaitLabel("健康记录")
                    kotlinx.coroutines.runBlocking {dao.save(clinic)}
                    check(visits(target)==listOf(clinic.id,original.id))
                    check(visits(today)==listOf(original.id))
                    tap("健康记录 · 2")
                    shot("calendar-visits","当天健康记录")
                    tap(clinic.referenceLabel())
                    awaitLabel("编辑就医记录")
                    tap("返回")
                    awaitLabel("当天健康记录")
                    val end=LocalDate.of(2025,1,2)
                    val span=Visit("year",end.minusDays(3).toEpochDay(),"休息",endDay=end.toEpochDay())
                    kotlinx.coroutines.runBlocking {dao.save(span)}
                    check(visits(end.minusDays(3),end)==listOf(span.id))
                    check(visits(end.minusDays(1),end)==listOf(span.id))
                    check(visits(end,end)==listOf(span.id))
                    check(visits(end.plusDays(1),end).isEmpty())
                    return
                }
                show { CompositionLocalProvider(LocalAnnualDatabase provides db) { VisitScreen(app,original.id) {} } }
                tap("补记今天")
                awaitLabel("当天症状")
                fill(0,"鼻塞")
                fill(1,"37.5")
                tap("保存当天补记")
                awaitLabel("鼻塞")
                check(saved().summaryFor(today)=="鼻塞 · 37.5 ℃")
                tap("按日补记")
                if(today.dayOfMonth==1) tap("上个月")
                tap(today.minusDays(1).format(fullDateFormat))
                awaitLabel("当天症状")
                fill(0,"嗓子干")
                tap("保存当天补记")
                awaitLabel("嗓子干")
                tap("鼻塞")
                fill(0,"鼻塞好转")
                tap("保存当天补记")
                awaitLabel("鼻塞好转")
                check(saved().daily.map{it.symptoms}==listOf("鼻塞好转","嗓子干"))
                tap("编辑身体情况")
                tap("填写结束日期")
                tap("今天")
                tap("保存身体情况")
                check(saved().daily.size==2 && !saved().ongoing)
                show { CompositionLocalProvider(LocalAnnualDatabase provides db) { VisitScreen(app,original.id) {} } }
                tap("嗓子干")
                tap("删除当天补记")
                tap("删除")
                awaitLabel("鼻塞好转")
                check(saved().daily.size==1 && saved().note==original.note)
            } finally {show {};db.close()}
            return
        }
        if(navigation=="ongoingUi") {
            val db=androidx.room.Room.inMemoryDatabaseBuilder(app,DiaryDatabase::class.java).build()
            val today=LocalDate.now()
            val original=Visit("home",today.minusDays(2).toEpochDay(),"临时测试",selfRecorded=true)
            fun saved()=kotlinx.coroutines.runBlocking { checkNotNull(db.personal().visit(original.id)) }
            fun editor(v:Visit) {
                show { CompositionLocalProvider(LocalAnnualDatabase provides db) {
                    VisitEditor(app,v,false,{})
                } }
            }
            try {
                kotlinx.coroutines.runBlocking { db.personal().save(original) }
                editor(original)
                tap("持续中")
                awaitLabel("填写结束日期")
                tap("保存身体情况")
                val open=saved()
                check(open==original.copy(ongoing=true))
                show { CompositionLocalProvider(LocalAnnualDatabase provides db) { VisitScreen(app) {} } }
                awaitLabel("持续中 · 第3天 · 身体情况")
                editor(open)
                tap("填写结束日期")
                if(today.dayOfMonth==1) tap("上个月")
                tap(today.minusDays(1).format(fullDateFormat))
                awaitLabel("共2天")
                tap("保存身体情况")
                check(saved()==original.copy(endDay=today.minusDays(1).toEpochDay()))
            } finally { show {}; db.close() }
            return
        }
        if(navigation=="visitLinksUi") {
            val db=androidx.room.Room.inMemoryDatabaseBuilder(app,DiaryDatabase::class.java).build()
            val entry=DiaryEntry("first",day.toEpochDay(),1,"","河边看花")
            val body=Visit("home",day.minusDays(1).toEpochDay(),"下午休息",selfRecorded=true)
            val clinic=Visit("clinic",day.minusDays(2).toEpochDay(),"视力复查")
            val key="visit-links-"+java.util.UUID.randomUUID()
            try {
                kotlinx.coroutines.runBlocking {
                    db.diaries().save(entry)
                    db.personal().save(body)
                    db.personal().save(clinic)
                }
                show { CompositionLocalProvider(LocalAnnualDatabase provides db) { VisitEditor(app,body,false,{}) } }
                tap("添加结束日期")
                tap("2026年12月12日")
                awaitLabel("共3天")
                tap("移除结束日期")
                tap("添加结束日期")
                tap("2026年12月12日")
                tap("关联日记")
                tap("河边看花")
                tap("确认关联")
                awaitLabel("河边看花")
                tap("保存身体情况")
                check(kotlinx.coroutines.runBlocking { db.personal().visit(body.id)?.diaryKeys }==listOf("diary/first"))
                show { CompositionLocalProvider(LocalAnnualDatabase provides db) { ReaderVisitLinks(entry.id) } }
                tap("下午休息")
                awaitLabel("身体情况")
                val saved=java.util.concurrent.CompletableFuture<DiaryLinks>()
                show { CompositionLocalProvider(LocalAnnualDatabase provides db) {
                    RecordEditor(key,true,entry.markdown,emptyList(),day,app.photos,false,{},existing=entry,
                        onSave={ text,_,_,_,details,_,_,_->
                            check(text==entry.markdown)
                            saved.complete(details.links)
                        },onDelete=null)
                } }
                awaitLabel("下午休息")
                tap("引用当天记录")
                tap("下午休息")
                tap("引用当天记录")
                tap("健康记录")
                tap("就医")
                tap("视力复查")
                awaitLabel("视力复查")
                tap("保存日记")
                val change=saved.get(8,java.util.concurrent.TimeUnit.SECONDS)
                check(change.visitAdds==setOf("clinic") && change.visitRemoves==setOf("home"))
                kotlinx.coroutines.runBlocking {
                    db.commitDiaryLinks(entry.id,entry.markdown,change)
                    check(db.personal().visit("home")==body.copy(endDay=day.plusDays(1).toEpochDay()))
                    check(db.personal().visit("clinic")?.diaryKeys==listOf("diary/first"))
                }
                show { CompositionLocalProvider(LocalAnnualDatabase provides db) { VisitDetail(app,
                    clinic.copy(diaryKeys=listOf("diary/first")),{}, {},null) } }
                tap("河边看花")
                awaitLabel("河边看花")
            } finally {
                show { }
                app.drafts.clear(key)
                db.close()
            }
            return
        }
        if (navigation == "healthNotes") {
            val db = androidx.room.Room.inMemoryDatabaseBuilder(app, DiaryDatabase::class.java).build()
            val dao = db.personal()
            fun type(index: Int, text: String) {
                fun fields(node: Node?): List<Node> = buildList {
                    if (node == null) return@buildList
                    if (node.isEditable) add(node)
                    else for (i in 0 until node.childCount) addAll(fields(node.getChild(i)))
                }
                repeat(25) {
                    uiAutomation.clearCache()
                    val inputs = fields(uiAutomation.rootInActiveWindow)
                    if (inputs.size == 3 && inputs[index].performAction(Node.ACTION_SET_TEXT, android.os.Bundle().apply {
                        putCharSequence(Node.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
                    })) {
                        SystemClock.sleep(450)
                        return
                    }
                    SystemClock.sleep(150)
                }
                shot("health-fields")
                error("Could not fill field $index")
            }
            fun absent(label: String) {
                uiAutomation.clearCache()
                check(find(uiAutomation.rootInActiveWindow, label) == null)
            }
            try {
                val hospital = Visit("clinic", LocalDate.now().minusDays(1).toEpochDay(), "视力复查", "市医院", "眼科")
                kotlinx.coroutines.runBlocking { dao.save(hospital) }
                show {
                    CompositionLocalProvider(LocalAnnualDatabase provides db) {
                        VisitScreen(app) {}
                    }
                }
                tap("记身体情况")
                absent("就医详情")
                absent("检查报告")
                tap("记录日期")
                tap("今天")
                type(1, "37.8")
                tap("保存身体情况")
                tap("体温 37.8 ℃")
                absent("记复诊")
                tap("编辑身体情况")
                type(0, "有点感冒，嗓子疼")
                type(2, "午睡了一会儿，头没那么沉了。")
                shot("health-edit")
                tap("保存身体情况")
                awaitLabel("有点感冒，嗓子疼")
                shot("health-list")
                val row = kotlinx.coroutines.runBlocking { dao.allVisits().single { it.selfRecorded } }
                check(row.temperatureTenths == 378 && row.result.startsWith("午睡"))
                tap(row.note)
                awaitLabel("用药与变化")
                shot("health-detail")
                tap("编辑身体情况")
                tap("删除这次身体情况")
                tap("删除")
                awaitLabel("记身体情况")
                kotlinx.coroutines.runBlocking {
                    check(dao.allVisits() == listOf(hospital))
                    val removed = db.trash().expired(Long.MAX_VALUE).single()
                    check(removed.kind == "身体情况")
                    db.restorePersonal(removed)
                    check(dao.visit(row.id) == row)
                }
                tap("视力复查")
                awaitLabel("记复诊")
                awaitLabel("检查报告")
            } finally {
                show { Spacer(Modifier.size(1.dp)) }
                db.close()
            }
            return
        }
        if (navigation == "compactCalendar") {
            val date = LocalDate.of(2027, 8, 31)
            for (font in listOf(1f, 1.4f)) {
                show {
                    val density = androidx.compose.ui.platform.LocalDensity.current
                    CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides
                        androidx.compose.ui.unit.Density(density.density, font)) {
                        Box(Modifier.width(320.dp).height(490.dp)) {
                            var week by remember { mutableStateOf(false) }
                            DiaryCalendar(emptyMap(), app.photos, date.toEpochDay(), {}, {}, week, { week = it })
                        }
                    }
                }
                shot("calendar-compact-$font")
                fun width(label: String): Int {
                    val bounds = android.graphics.Rect()
                    awaitLabel(label).getBoundsInScreen(bounds)
                    return bounds.width()
                }
                check(kotlin.math.abs(width("照片日历") - width("心情日历")) <= 1)
                tap("照片日历")
                tap("收起为周历")
                awaitLabel("展开月历")
                awaitLabel("月相册")
                check(find(uiAutomation.rootInActiveWindow, "挑选当天封面") == null)
                tap("心情日历")
                shot("calendar-week-$font")
            }
            return
        }
        if(navigation=="profileReturn" || navigation=="springArt") {
            val db=androidx.room.Room.inMemoryDatabaseBuilder(app,DiaryDatabase::class.java).build()
            val profile=Person("sample","林禾")
            val sampleDay=LocalDate.of(2027,4,5)
            try {
                if(navigation=="profileReturn") {
                    kotlinx.coroutines.runBlocking { db.personal().save(profile) }
                    show { CompositionLocalProvider(LocalAnnualDatabase provides db) { DiaryApp(db,app.photos,app.maps) } }
                    tap("我的");tap("人物");tap("林禾");awaitLabel("编辑人物")
                    tap("日历");tap("我的");awaitLabel("编辑人物")
                    tap("我的");awaitLabel("生日与纪念日")
                    tap("人物");tap("林禾");tap("编辑人物");tap("捏团子头像")
                    tap("动作");tap("翻书");tap("保存头像")
                    tap("我的");awaitLabel("还没保存");tap("继续编辑");awaitLabel("保存人物")
                    tap("我的");tap("放弃修改");awaitLabel("生日与纪念日")
                    check(kotlinx.coroutines.runBlocking { db.personal().person(profile.id) } == profile)
                    return
                }
                val spring=DayScene.entries
                for (year in 1901..2100) {
                    val marks=calendarOccasions(LocalDate.of(year,3,1),155,emptyList())
                    fun dateFor(d:DayScene)=marks.entries.single { d.occasion in it.value }.key
                    check(dateFor(DayScene.Mother)==LocalDate.of(year,5,1).with(java.time.temporal.TemporalAdjusters.dayOfWeekInMonth(2,java.time.DayOfWeek.SUNDAY)))
                    check(dateFor(DayScene.Father)==LocalDate.of(year,6,1).with(java.time.temporal.TemporalAdjusters.dayOfWeekInMonth(3,java.time.DayOfWeek.SUNDAY)))
                    spring.forEach{dateFor(it)}
                }
                check(qingmingDay(2027)==5 && qingmingDay(2028)==4 && qingmingDay(2100)==5)
                val birthday=AnnualDate("birthday","我的生日",4,5)
                check(calendarOccasions(sampleDay,1,listOf(birthday)).getValue(sampleDay).map{it.name}==listOf("我的生日","清明节"))
                for((_,action) in avatarActions) {
                    val look=AvatarLook(trim=action,decorations=setOf(AvatarTrim.CAT),thought=AvatarThought.entries.last())
                    check(AvatarLook.decode(look.encode())==look)
                }
                show { AvatarStudio(AvatarLook().encode(),{}) {} }
                tap("动作");tap("翻书");shot("actions-new")
                tap("弹吉他");shot("actions-guitar")
                show {
                    CompositionLocalProvider(LocalAnnualDatabase provides db) {
                        DiaryCalendar(emptyMap(),app.photos,sampleDay.toEpochDay(),{},{},false,{})
                    }
                }
                shot("qingming")
                tap("清明节")
                awaitLabel("取消")
                shot("qingming-preview")
                tap("取消")
                // A birthday and a holiday can coexist. Both rows must be playable.
                kotlinx.coroutines.runBlocking { db.personal().save(birthday) }
                show {
                    CompositionLocalProvider(LocalAnnualDatabase provides db) {
                        DiaryCalendar(emptyMap(),app.photos,sampleDay.toEpochDay(),{},{},true,{})
                    }
                }
                awaitLabel("我的生日")
                shot("birthday-and-qingming")
                for (name in listOf("我的生日", "清明节")) {
                    tap(name)
                    awaitLabel("取消")
                    shot("preview-" + if (name == "我的生日") "cake" else "willow")
                    tap("取消")
                    awaitLabel("我的生日")
                }
                show {
                    Column(Modifier.fillMaxSize().padding(14.dp),verticalArrangement=Arrangement.SpaceEvenly) {
                        for (row in spring.chunked(2)) Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly) {
                            for(d in row) Column(horizontalAlignment=Alignment.CenterHorizontally) {
                                val painter=remember(d){DayArtist(app,d)}
                                OccasionCanvas(Modifier.width(142.dp),null,painter::paint)
                                Row(verticalAlignment=Alignment.CenterVertically) {
                                    CalendarDayNumber(1,false,false,d.occasion.icon)
                                    Text(d.occasion.name)
                                }
                            }
                        }
                    }
                }
                shot("spring-art")
                SystemClock.sleep(420)
                shot("spring-art-alt")
                return
            } finally {
                show { Spacer(Modifier.size(1.dp)) }
                db.close()
            }
        }
        if(navigation=="faceBirthday") {
            check(extraFaces.size==40 && (baseFaces+extraFaces).toSet()==AvatarFace.entries.toSet()-retiredComicFaces)
            var saved = ""
            val initial=AvatarLook(tint=AvatarTint.MINT)
            show { AvatarStudio(initial.encode(),{}) { saved=it } }
            tap("表情"); awaitLabel("表情包"); shot("picker-base")
            tap("表情包"); tap("脑袋打结"); awaitLabel("头像预览，脑袋打结")
            check(find(uiAutomation.rootInActiveWindow,"添加怪相")==null)
            tap("啊？"); awaitLabel("头像预览，啊？"); shot("picker-faces")
            check(saved.isEmpty())
            tap("返回"); awaitLabel("捏团子头像"); awaitLabel("头像预览，啊？")
            tap("保存头像")
            check(AvatarLook.decode(saved)==initial.copy(face=AvatarFace.WHAT))
            val custom=AvatarLook.decode(saved).copy(thought=AvatarThought.BREAD)
            show { AvatarStudio(custom.encode(),{}) { saved=it } }
            tap("表情");tap("表情包")
            var list=awaitLabel("懵了")
            while(!list.isScrollable)list=list.parent?:error("Missing face grid")
            check(list.performAction(Node.ACTION_SCROLL_FORWARD))
            SystemClock.sleep(950)
            tap("仰天大笑");tap("保存头像")
            check(AvatarLook.decode(saved)==custom.copy(face=AvatarFace.HOWL))

            val spring=AnnualDay(1,1,true)
            val newYear=LocalDate.of(2027,2,6)
            check(spring.inYear(2027)==newYear && newYear.isBirthday(spring.key))
            check(!newYear.minusDays(1).isBirthday(spring.key))
            check(AnnualDay(12,1,true).inYear(2026)!!.year==2027)
            val winter=AnnualDay(12,1,true)
            check(winter.nextAfter(LocalDate.of(2027,1,1))==winter.inYear(2026))
            check(winter.matches(winter.inYear(2026)!!))
            check(AnnualDay(2,29,false).nextAfter(LocalDate.of(2096,3,1))==LocalDate.of(2104,2,29))
            check(letterDates(newYear.minusDays(2),spring.annual()).any { it.date==newYear && it.label=="下个生日" })
            check(AnnualDay(2,30,true).annual().archiveRow().dateRow().asAnnualDay()==AnnualDay(2,30,true))
            val visitor=Person("test","小夏",birthday=spring.key)
            check(visitor.archiveRow().personRow()==visitor)
            check(BirthdayGuests(listOf(visitor),newYear).apply { edited("","小夏") }.visitor==visitor)
            check(calendarOccasions(newYear,1,listOf(spring.annual())).getValue(newYear).map{it.name}==listOf("我的生日","春节"))
            for(year in 1901..2100) {
                for((birth,label) in listOf(spring to "春节",AnnualDay(5,5,true) to "端午节",
                    AnnualDay(7,7,true) to "七夕",AnnualDay(8,15,true) to "中秋节")) {
                    val at=birth.inYear(year)!!
                    check(calendarOccasions(at,1,emptyList())[at].orEmpty().any{it.name==label}) { "$at $label" }
                }
                for(m in 1..12) {
                    val end=AnnualDay(m,30,true)
                    val at=end.inYear(year)!!
                    check(end.matches(at) && end.nextAfter(at.minusDays(1))==at)
                }
            }
            var choice:AnnualDay?=null
            show { BirthdaySheet(AnnualDay(8,15,false),{}, {choice=it},{}) }
            tap("农历");awaitLabel("八月");awaitLabel("十五");shot("birthday-lunar");tap("保存生日")
            check(choice==AnnualDay(8,15,true))
            show { BirthdaySheet(choice,{}, {choice=it},{},title="生日") }
            awaitLabel("八月");tap("公历");tap("保存生日")
            check(choice==AnnualDay(8,15,false))
            var friend:Int?=null
            show { FriendDatesEditor(206,null,{friend=it},{}) }
            tap("生日");tap("农历");tap("保存生日")
            check(friend==AnnualDay(2,6,true).key)
            return
        }
        if(navigation=="homeGuide") {
            val name="guide-test-$pdfRef"
            val prefs=app.getSharedPreferences(name,0)
            val created=java.util.concurrent.atomic.AtomicReference<RecordKind>()
            fun boundsOf(label:String) = android.graphics.Rect().also { awaitLabel(label).getBoundsInScreen(it) }
            val guideDate = LocalDate.now()
            val dateLabel = guideDate.let { "${it.monthValue}月${it.dayOfMonth}日 · 星期" + "一二三四五六日"[it.dayOfWeek.value-1] }
            fun feature(content:@Composable ()->Unit) = show {
                FeatureGuideHost(prefs) {
                    Column(Modifier.fillMaxSize()) { content() }
                }
            }
            fun open(ready:Boolean=true,empty:Boolean=true,drafts:Boolean=false,home:Boolean=true) {
                show {
                    var hint by rememberHomeGuide(prefs,ready,empty,home){drafts}
                    Column(Modifier.fillMaxSize()) {
                        Column(Modifier.weight(1f)) {
                            DiaryScreen(emptyList(),app.photos,emptyList(),emptyList(),{_,_,_->},{},{},
                                guideDate.toEpochDay(),{},onCreate={kind,_->created.set(kind)},onEdit={},onMoment={},
                                guide=hint,changeGuide={hint=it})
                        }
                        JournalTabs(JournalTab.Diary,true){}
                    }
                }
            }
            fun hidden() {
                awaitLabel("新建记录")
                check(find(uiAutomation.rootInActiveWindow,"下一步")==null)
                check(find(uiAutomation.rootInActiveWindow,"知道了")==null)
            }
            fun awaitTipGone(tip:Tip) {
                repeat(15) {
                    uiAutomation.clearCache()
                    if (find(uiAutomation.rootInActiveWindow,tip.text)==null) return
                    SystemClock.sleep(100)
                }
                error("Tip still visible: $tip")
            }
            try {
                open(ready=false); hidden()
                open(home=false); hidden()
                check(!prefs.contains("seen"))
                open(); awaitLabel("跳过"); shot("guide-1")
                val bounds = boundsOf("今天")
                val belowCalendar = boundsOf(dateLabel)
                tap("下一步"); awaitLabel("回看以前的记录"); shot("guide-2")
                check(belowCalendar == boundsOf(dateLabel)) { "Record guide shifted the calendar" }
                tap("下一步"); awaitLabel("知道了"); shot("guide-3")
                check(bounds == boundsOf("今天")) { "Date guide shifted the calendar" }
                tap("知道了"); hidden(); shot("guide-done")
                open(); hidden()
                prefs.edit().clear().commit()
                open(empty=false); hidden()
                open(); hidden()
                prefs.edit().clear().commit()
                open(drafts=true); hidden()
                prefs.edit().clear().commit()
                open(); tap("跳过"); hidden()
                open(); hidden()
                prefs.edit().clear().commit()
                open(); awaitLabel("跳过"); tap("新建记录"); awaitLabel("碎碎念"); shot("guide-menu")
                tap("碎碎念"); check(created.get()==RecordKind.Thought); hidden()
                prefs.edit().clear().commit()
                open(); tap("下一步"); tap("下一步"); tap("展开月历"); awaitLabel("收起为周历"); hidden()
                prefs.edit().clear().commit()
                open(); tap("下一步"); tap("搜索"); awaitLabel("搜索所有记录")
                feature { GuideLibrary({},{}) }
                tap("写日记"); awaitLabel(Tip.Diary.text); shot("guide-library")
                tap("首次打开功能时提示")
                feature { AnnualDatesScreen {} }
                check(!prefs.contains(Tip.Dates.name))
                feature { GuideLibrary({},{}) }
                tap("首次打开功能时提示")
                feature { AnnualDatesScreen {} }
                awaitLabel(Tip.Dates.text); shot("guide-dates")
                tap("关闭提示")
                awaitTipGone(Tip.Dates)
                feature { AnnualDatesScreen {} }
                check(prefs.contains(Tip.Dates.name))
                awaitTipGone(Tip.Dates)
                feature { AvatarStudio("",close={}){} }
                awaitLabel(Tip.Avatar.text); shot("guide-avatar")
                feature { RecordHistory(emptyMap(),app.photos,emptyList(),emptyList(),emptyList(),{},{},{},{_,_,_->},{},{}) }
                awaitLabel(Tip.History.text); shot("guide-records")
                tap("搜索日记"); awaitLabel(Tip.Search.text)
                awaitTipGone(Tip.History)
                shot("guide-search")
            } finally {
                app.deleteSharedPreferences(name)
            }
            return
        }
        if(navigation=="avatarPacks" || navigation=="avatarThoughts") {
            val width=screen.resources.configuration.screenWidthDp
            val names=baseFaces+extraFaces
            check(baseFaces.size==12 && names.distinct().size==names.size)
            check(names.toSet()==AvatarFace.entries.toSet()-retiredComicFaces)
            for(face in retiredComicFaces) {
                val previous=AvatarLook(tint=AvatarTint.MINT,face=face,glasses=AvatarGlasses.ROUND)
                check(AvatarLook.decode(previous.encode())==previous && face in comicFaces)
            }
            val legacy="v5/SAGE/BREAD_DREAM/NONE/ROUND/ROUND/CAT/ORIGINAL"
            check(AvatarLook.decode(legacy).let { it.visibleThought==AvatarThought.BREAD && it.encode()==legacy })
            for(face in AvatarFace.entries) for(thought in AvatarThought.entries) {
                val choice=AvatarLook.decode(legacy).copy(face=face,thought=thought)
                check(AvatarLook.decode(choice.encode())==choice)
                if(thought!=AvatarThought.AUTO) check(choice.visibleThought==thought)
            }
            val comic=FacePack.OFFBEAT.faces.toList()+FacePack.DRAMA.faces
            fun comicGrid(accessorized:Boolean,faces:List<AvatarFace> = comic,ideas:List<AvatarThought>?=null) {
                show {
                    Column(Modifier.fillMaxSize().background(CardPaper).padding(horizontal=16.dp),
                        verticalArrangement=Arrangement.SpaceEvenly) {
                        faces.chunked(2).forEachIndexed {row,pair ->
                            Row(Modifier.fillMaxWidth()) {
                                pair.forEachIndexed {col,face->
                                    val idea=ideas?.get(row*2+col) ?: AvatarThought.AUTO
                                    val look=if(!accessorized) AvatarLook(face=face,thought=idea) else AvatarLook(
                                        thought=idea,
                                        face=face,glasses=AvatarGlasses.entries[row],
                                        tint=if(col==0) AvatarTint.SAGE else AvatarTint.OAT,
                                        trim=if(col==0) AvatarTrim.NONE else AvatarTrim.TERMINAL,
                                        decorations=if(col==0) setOf(AvatarTrim.CAT) else setOf(AvatarTrim.BOBBY_PIN))
                                    check(AvatarLook.decode(look.encode())==look)
                                    Column(Modifier.weight(1f),horizontalAlignment=Alignment.CenterHorizontally) {
                                        MochiAvatar(look,Modifier.size(140.dp),backdrop=false)
                                        val label=if(navigation=="avatarThoughts") idea.label else if(ideas==null) face.label else
                                            (AvatarThought.forFace(face).expression ?: face.label)+" · "+idea.label
                                        Text(label,style=MaterialTheme.typography.titleSmall)
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if(navigation=="avatarThoughts") {
                val sets=listOf(
                    listOf(AvatarFace.BUBBLE,AvatarFace.WHAT,AvatarFace.CALM,AvatarFace.FISHBOWL,
                        AvatarFace.SMILING,AvatarFace.BREAD_DREAM,AvatarFace.SHY,AvatarFace.LOW_POWER),
                    listOf(AvatarFace.OVERLOAD,AvatarFace.WHAT,AvatarFace.DIZZY,AvatarFace.SAILING,
                        AvatarFace.SMUG,AvatarFace.SLEEPY,AvatarFace.WINK,AvatarFace.KITTEN),
                    listOf(AvatarFace.SAUCER,AvatarFace.NESTED_DREAM,AvatarFace.PANIC,AvatarFace.BREAD_DREAM,
                        AvatarFace.FISHBOWL,AvatarFace.SHOCK,AvatarFace.POOL,AvatarFace.SAILING))
                val items=AvatarThought.entries.dropWhile { it!=AvatarThought.DUCK }.take(24)
                check(items.size==24 && items.all { it.preset==null })
                sets.forEachIndexed { i,faces ->
                    val choices=items.subList(i*8,i*8+8)
                    comicGrid(false,faces,choices);shot("ideas-$i-$width")
                    comicGrid(true,faces,choices);shot("ideas-worn-$i-$width")
                }
                var saved=""
                show {AvatarStudio(AvatarLook(face=AvatarFace.BUBBLE).encode(),{}){saved=it}}
                tap("想法");tap("小黄鸭");tap("保存头像")
                check(AvatarLook.decode(saved).thought==AvatarThought.DUCK)
                var n=awaitLabel("面包")
                while(!n.isScrollable) n=n.parent?:error("Missing thought list")
                if(n.performAction(Node.ACTION_SCROLL_FORWARD)) SystemClock.sleep(800)
                tap("纸飞机");shot("ideas-picker-$width")
                tap("表情");tap("困困");tap("保存头像")
                check(AvatarLook.decode(saved)==AvatarLook(face=AvatarFace.SLEEPY,thought=AvatarThought.PAPER_PLANE))
                return
            }
            val mixedFaces=listOf(AvatarFace.BUBBLE,AvatarFace.CALM,AvatarFace.BREAD_DREAM,AvatarFace.KITTEN,
                AvatarFace.LOW_POWER,AvatarFace.BUTTERFLY_NOSE,AvatarFace.SAUCER,AvatarFace.HOWL)
            val ideas=listOf(AvatarThought.BOBA,AvatarThought.SAUCER,AvatarThought.MELON,AvatarThought.FISH,
                AvatarThought.NESTED_DREAM,AvatarThought.BREAD,AvatarThought.BATTERY,AvatarThought.KITTEN)
            comicGrid(false,mixedFaces,ideas);shot("mixed-$width")
            comicGrid(true,mixedFaces,ideas);shot("mixed-accessories-$width")
            val newFaces=FacePack.IDLE.faces.toList()+FacePack.GOOF.faces
            val thoughts=FacePack.CRAVINGS.faces.toList()+FacePack.WANDER.faces
            comicGrid(false,thoughts);shot("thoughts-$width")
            comicGrid(true,thoughts);shot("thoughts-pairs-$width")
            comicGrid(true,thoughts.reversed());shot("thoughts-reverse-$width")
            comicGrid(false,newFaces);shot("goofy-$width")
            comicGrid(true,newFaces);shot("goofy-pairs-$width")
            comicGrid(true,newFaces.reversed());shot("goofy-reverse-$width")
            comicGrid(false);shot("comic-$width")
            comicGrid(false,comic.take(2)+FacePack.DOPEY.faces);shot("silly-$width")
            comicGrid(true,FacePack.DOPEY.faces.toList()+FacePack.DOPEY.faces);shot("silly-combos-$width")
            comicGrid(true);shot("combos-$width")
            val topic=Keepsake("fixture","topic","毕业那天")
            var saved=topic
            show {TopicEditor(topic,emptyList(),false,{}) {saved=it}}
            tap("专题图标");awaitLabel("吃瓜");shot("icons-$width")
            tap("毕业");tap("保存");check(saved.topicIcon=="grad")
            show {TopicDetail(saved,emptyList(),false,{_,_->},{},{},{})}
            shot("grad-$width")
            show {TopicShortcut("diary/fixture",{},{})}
            tap("新建专题");tap("专题图标");tap("吃瓜");awaitLabel("吃瓜")
            run {
                var savedCode=""
                show {AvatarStudio(AvatarLook(face=AvatarFace.BUBBLE).encode(),{}){savedCode=it}}
                tap("想法");tap("奶茶");shot("idea-picker-$width")
                tap("表情");tap("淡定");tap("保存头像")
                check(AvatarLook.decode(savedCode)==AvatarLook(face=AvatarFace.CALM,thought=AvatarThought.BOBA))
                show {AvatarStudio(savedCode,{}){savedCode=it}}
                tap("想法");tap("飞碟");tap("保存头像")
                check(AvatarLook.decode(savedCode)==AvatarLook(face=AvatarFace.CALM,thought=AvatarThought.SAUCER))
                show {AvatarStudio(legacy,{}){savedCode=it}}
                tap("想法");tap("无");tap("保存头像")
                check(AvatarLook.decode(savedCode)==AvatarLook.decode(legacy).copy(thought=AvatarThought.NONE))
                tap("随表情");tap("保存头像");check(savedCode==legacy)
                show {AvatarStudio("",{}){savedCode=it}}
                val columns=((width-40)/68).coerceIn(3,6)
                fun x(label:String)=android.graphics.Rect().also{awaitLabel(label).getBoundsInScreen(it)}.centerX()
                val tints=AvatarTint.entries
                shot("grid-$width")
                check(kotlin.math.abs(x(tints.first().label)+x(tints[columns-1].label)-screen.resources.displayMetrics.widthPixels)<8)
                check(kotlin.math.abs(x(tints.first().label)-x(tints[columns].label))<4)
                tap("表情");awaitLabel("无语");check(find(uiAutomation.rootInActiveWindow,"仰天大笑")==null)
                shot("base-$width")
                tap("表情包");awaitLabel("脑袋打结");shot("packs-$width")
                tap("脑袋打结");awaitLabel("头像预览，脑袋打结")
                tap("啊？");tap("保存头像")
                check(AvatarLook.decode(savedCode).face==AvatarFace.WHAT)
            }
            return
        }
        if(navigation=="extras") {
            val initialStyle=appearance
            try {
                show {AppearancePage{}}
                for(style in Appearance.entries) {
                    tap(style.label)
                    check(appearance==style)
                    runOnMainSync { restoreAppearance(app) }
                    check(appearance==style)
                }
                shot("appearance")
            } finally { tap(initialStyle.label) }
            val stamp=day.atTime(10,15).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            val d=DiaryEntry("topic-test",day.toEpochDay(),stamp,"","沿着海边走，路过一只晒太阳的猫。")
            val all=revisitRecords(listOf(d,d.copy(id="evening",createdAt=stamp+36000000,markdown="傍晚又去看了看，它还在。"),
                d.copy(id="next",epochDay=day.plusDays(2).toEpochDay(),createdAt=stamp+172800000,markdown="今天给它带了一张拍立得。")),emptyList())
            val collection=Keepsake("sample","topic","海边的小猫",recordKeys=all.map{it.source.key})
            var opened=""
            show {TopicDetail(collection,all,false,{id,_->opened=id},{},{},{})}
            shot("topic")
            tap(d.markdown);check(opened==d.id)
            var picked=emptyList<String>()
            show { RevisitRecordPicker(all,emptySet(),true,{}) { picked=it } }
            tap(d.markdown)
            shot("link-records")
            tap("确认关联")
            check(picked==listOf("diary/"+d.id))
            val snippets=all.map{r-> Keepsake(r.source.key,"favorite","文字",r.source.body,createdAt=r.source.stamp)}
            show {
                SummaryHeading("收藏与专题",{}) {}
                JournalSegments(listOf(false,true),false,{if(it) "专题收藏" else "单条收藏"}) {}
                androidx.compose.foundation.lazy.LazyColumn(contentPadding=personalInsets) {
                    collectionTimeline(snippets.sortedByDescending{it.createdAt},{it.id},{localDay(it.createdAt)}) {
                        TextBookmarkRow(it,app.photos){opened=it.id}
                    }
                }
            }
            shot("text-favorites")
            tap(d.markdown)
            check(opened=="diary/"+d.id)
            val wake=day.atTime(12,0).atZone(ZoneId.systemDefault())
            val period=SleepPeriod(wake.minusHours(9).toInstant(),wake,listOf(
                SleepStage(wake.minusHours(9).toInstant(),wake.minusHours(5).toInstant(),SleepState.Asleep),
                SleepStage(wake.minusHours(5).toInstant(),wake.minusHours(3).toInstant(),SleepState.Awake),
                SleepStage(wake.minusHours(3).toInstant(),wake.toInstant(),SleepState.Asleep)))
            check(sleepByDay(day.year,listOf(period,period)).getValue(day)==420)
            check(sleepByDay(day.year-1,listOf(period)).isEmpty())
            val samples=(0..210).map{day.minusDays(it.toLong())}
            val data=HealthYear(samples.associateWith{5500L+it.monthValue*190+it.dayOfMonth*37},samples.drop(6).associateWith{320+it.monthValue*10+it.dayOfMonth})
            show { SummaryPage("步数与睡眠",{}) { HealthFigures(data) } }
            shot("health")
            val testFile=app.photos.original(pdfRef)
            val photo=android.graphics.BitmapFactory.decodeResource(app.resources,R.drawable.front_sheep)
            testFile.outputStream().use{photo.compress(Bitmap.CompressFormat.JPEG,92,it)}
            photo.recycle()
            val length=testFile.length()
            val result=java.util.concurrent.atomic.AtomicReference<String>()
            try {
                show {PhotoCrop(app.photos,pdfRef,false,{}) {result.set(it)}}
                awaitLabel("裁剪框")
                tap("1:1");shot("crop")
                tap("应用裁剪")
                repeat(60){if(result.get()==null)SystemClock.sleep(150)}
                val output=checkNotNull(result.get())
                val bitmap=kotlinx.coroutines.runBlocking{checkNotNull(app.photos.decode(output,512))}
                check(bitmap.width==bitmap.height && testFile.length()==length)
                bitmap.recycle()
                val square=fitCrop(.5f)
                val moved=dragCrop(square,androidx.compose.ui.geometry.Offset(2f,1f),0,0,.5f)
                check(moved.right==1f && moved.left==.5f)
            } finally { result.get()?.let{app.photos.discardDraftPhoto(it)} }
            return
        }
        if(navigation=="navigation" || navigation=="navigationOffline" || navigation=="avatarSize") {
            fun centered(label:String) {
                val rect=android.graphics.Rect()
                awaitLabel(label).getBoundsInScreen(rect)
                val width=screen.resources.displayMetrics.widthPixels
                check(kotlin.math.abs(rect.centerX()-width/2)<=4){"$label: $rect width $width"}
            }
            val width=screen.resources.configuration.screenWidthDp
            val look=AvatarLook(face=AvatarFace.HOWL)
            AvatarFace.entries.forEach {check(AvatarLook.decode(look.copy(face=it).encode()).face==it)}
            show {AvatarStudio(look.encode(),{}){}}
            centered("捏团子头像")
            tap("表情");shot("faces-$width")
            tap("配饰");tap("头顶小猫");shot("coat-$width")
            show {ConversationEditor(null,app.photos,ChatDraft("小禾","学校",listOf(ChatLine(false,"走吧！")),"等我",true),{},{},save={_,_,_,_->})}
            centered("对方的称呼")
            shot("chat-$width")
            tap("选择或新建对话人物")
            tap("新建「小禾」")
            centered("添加人物")
            shot("person-$width")
            tap("返回");awaitLabel("新建「小禾」")
            tap("返回");awaitLabel("等我")
            if(navigation=="avatarSize")return
            val points=listOf(Place(22.58,113.96,"深圳"),Place(22.55,114.1,"深圳"),Place(30.25,120.15,"杭州"),Place(31.23,121.47,"上海"))
            val rows=points.mapIndexed{i,p->DiaryEntry("nav-$i",day.minusDays(i.toLong()).toEpochDay(),1L,"","散步",latitude=p.lat,longitude=p.lon,placeName=p.name)}
            val bounds=footprintCamera(points,320f,400f)
            check(bounds.zoom in 3..6 && bounds.point.lat in 23.0..31.0)
            check(footprintCamera(points.take(1),320f,400f).zoom==15)
            show { DiaryMapScreen(app.maps,rows,emptyList(),emptyList(),app.photos,null,{},{},{}) }
            tap("查看足迹");awaitLabel("深圳");shot("cities")
            tap("全部足迹");shot("overview")
            tap("查看足迹");tap("杭州");shot("city")
            // Only the location-enabled fixture has a GPS fix. The offline run still
            // checks camera bounds, city navigation and saving the unfinished entry.
            if (navigation == "navigation") {
                tap("定位到我")
                repeat(35) {
                    uiAutomation.clearCache()
                    if(find(uiAutomation.rootInActiveWindow,"当前位置")==null) SystemClock.sleep(1000)
                }
                shot("located")
                awaitLabel("当前位置")
            }
            val id="new-diary/"+java.util.UUID.randomUUID()
            val dao=app.database.personal()
            val sample="小禾·试写"+java.util.UUID.randomUUID().toString().take(5)
            fun editable(n:Node?):Node? {
                if(n==null || n.isEditable)return n
                for(i in 0 until n.childCount)editable(n.getChild(i))?.let{return it}
                return null
            }
            try {
                show {
                    val links=rememberPeopleChanges(app.drafts,id)
                    RecordEditor(id,true,"写了一半",emptyList(),day,app.photos,false,{},addedPeople=links.added,
                        removedPeople=links.removed,companions={RecordPeople("diary/"+id,links,true)},onDelete=null,onSave={_,_,_,_,_,_,_,_->})
                }
                tap("关联人物");centered("提到的人");shot("choose")
                tap("新建人物");centered("添加人物")
                val field=checkNotNull(editable(uiAutomation.rootInActiveWindow))
                check(field.performAction(Node.ACTION_SET_TEXT,android.os.Bundle().apply {
                    putCharSequence(Node.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,sample)
                }))
                SystemClock.sleep(500)
                tap("保存人物")
                awaitLabel("关联人物")
                shot("editor")
                val p=kotlinx.coroutines.runBlocking {dao.allPeople().single{it.name==sample}}
                val stored=checkNotNull(app.drafts.read(id))
                check(stored.getString("body")=="写了一半" && stored.strings("added")==listOf(p.id))
                show {Text("关闭再打开")}
                val restored=java.util.concurrent.atomic.AtomicReference<PeopleChanges>()
                show {
                    val links=rememberPeopleChanges(app.drafts,id)
                    SideEffect {restored.set(links)}
                    RecordPeople("diary/"+id,links,true)
                }
                check(restored.get().added==listOf(p.id))
                tap("关联人物")
                var chosen=awaitLabel(sample)
                shot("restored")
                while(!chosen.isSelected && !chosen.isChecked)chosen=chosen.parent?:error("人物选择未恢复")
                tap(sample)
                check(restored.get().added==listOf(p.id))
                tap(sample)
                check(restored.get().added==listOf(p.id))
                tap("完成选择")
                kotlinx.coroutines.runBlocking {
                    val links=PeopleChanges()
                    links.select(p.id,true,false)
                    for(prefix in listOf("diary/","thought/","food/")) links.applyTo(dao,prefix+p.id)
                    val row=checkNotNull(dao.person(p.id))
                    check(row.mentions.size==2 && row.meetings.size==1)
                }
            } finally {
                show {Text("完成")}
                app.drafts.clear(id)
                kotlinx.coroutines.runBlocking {dao.allPeople().singleOrNull{it.name==sample}?.let{dao.remove(it)}}
            }
            return
        }
        if (newYear) {
            val dec = LocalDate.of(2026,12,31)
            val jan = dec.plusDays(1)
            val yesterday = dec.toEpochDay()
            val current = jan.toEpochDay()
            val early = jan.atTime(2,30).atZone(ZoneId.of("Asia/Shanghai"))
            check(diaryAttributionDay(early, null) == dec && diaryAttributionDay(early, jan) == jan)
            check(diaryAttributionDay(early.withHour(4), null) == jan)
            check(momentCreationTime(early,null).toLocalDate() == jan)
            check(!keepCalendarSelection(yesterday,false,yesterday,current))
            check(!keepCalendarSelection(yesterday,true,yesterday,current))
            check(keepCalendarSelection(yesterday-3,true,yesterday,current))
            check(keepCalendarSelection(yesterday-1,false,yesterday,yesterday))
            check(startingSummaryYear(2027,2027,setOf(2025,2026))==2026)
            check(startingSummaryYear(2026,2027,setOf(2026,2027))==2026)
            check(startingSummaryYear(null,2027,emptySet())==2027)
            val leap = AnnualDate(birthdayId,"生日",2,29)
            check(letterDates(dec,leap).any { it.date==LocalDate.of(2028,2,29) })
            for (d in listOf(dec,jan,LocalDate.of(2028,2,29),dec.withDayOfMonth(1))) {
                val dates = letterDates(d, leap.copy(month=1,day=1)).map { it.date }
                check(dates.size==3 && dates.distinct()==dates && dates.all { it>d })
            }
            val picked = java.util.concurrent.atomic.AtomicReference<LocalDate>()
            val today = LocalDate.now()
            show { LetterCalendar(today.plusYears(1),today,listOf(leap.copy(month=6,day=18)),{},picked::set) }
            awaitLabel("明年元旦");shot("letter-dates");tap("明年元旦")
            check(picked.get()==today.plusYears(1).withDayOfYear(1))
            show { LetterCalendar(today,today,emptyList(),{},picked::set) }
            tap("明天")
            check(picked.get()==today.plusDays(1))
            val stamp = System.currentTimeMillis()
            val sample = DiaryEntry("past",yesterday,stamp,"","今年最后一次去海边。")
            show { DiaryScreen(listOf(sample,sample.copy(id="new",epochDay=current)),app.photos,emptyList(),emptyList(),
                {_,_,_->},{},{},yesterday,{},onCreate={kind, date -> picked.set(date);check(kind==RecordKind.Diary)},onEdit={},onMoment={}) }
            tap("新建记录")
            tap(if (dec == today) "日记" else "日记 · "+dec.compactDate())
            check(picked.get()==dec)
            tap("展开月历");tap("照片日历");awaitLabel("月相册")
            tap("总结");tap("翻开手记");awaitLabel("2026 年");tap("返回")
            awaitLabel("收起为周历");awaitLabel("月相册")
            val key="new-diary/widget-test"
            val draftDay = diaryAttributionDay(ZonedDateTime.now(),null,app.diaryCutoff()).toEpochDay()
            app.drafts.write(key,draftDay,"跨年草稿",emptyList(),emptyList(),null)
            show { WidgetEntry(app, RecordKind.Diary, {}) { Text(it.diaryKey.orEmpty()) } }
            tap("跨年草稿");awaitLabel(key)
            show { WidgetEntry(app, RecordKind.Diary, {}) { Text(if(it.diaryKey!=key) "新草稿" else "旧草稿") } }
            tap("另写一篇");awaitLabel("新草稿")
            check(app.drafts.read(key)?.getString("body")=="跨年草稿")
            app.drafts.clear(key)
            for (index in 0..2) {
                val widget = kotlinx.coroutines.runBlocking { app.journalWidgetViews(index) }
                runOnMainSync {
                    val view = widget.apply(screen, android.widget.FrameLayout(screen))
                    val buttons = if (index == 1) listOf(R.id.widget_today, R.id.widget_action_0, R.id.widget_action_1, R.id.widget_action_2)
                        else listOf(R.id.journal_picture)
                    check(buttons.all { view.findViewById<android.view.View>(it).hasOnClickListeners() })
                }
            }
            return
        }
        if(review) {
            val selected=mutableLongStateOf(LocalDate.of(2027,1,31).toEpochDay())
            show { DiaryCalendar(emptyMap(),app.photos,selected.longValue,{selected.longValue=it},{},false,{}) }
            fun slide(from:String,forward:Boolean,to:String){
                val cell=android.graphics.Rect().also{awaitLabel(from+"，无记录").getBoundsInScreen(it)}
                val width=screen.resources.displayMetrics.widthPixels
                val down=SystemClock.uptimeMillis()
                for(i in 0..12) {
                    val x=width*(if(forward).78f-i*.045f else .22f+i*.045f)
                    val action=when(i){0->0;12->1;else->2}
                    val event=android.view.MotionEvent.obtain(down,SystemClock.uptimeMillis(),action,x,cell.exactCenterY(),0)
                    event.source=android.view.InputDevice.SOURCE_TOUCHSCREEN
                    sendPointerSync(event);event.recycle()
                    SystemClock.sleep(18)
                }
                SystemClock.sleep(600)
                check(LocalDate.ofEpochDay(selected.longValue).toString()==to){"Unexpected swipe result: "+LocalDate.ofEpochDay(selected.longValue)}
            }
            slide("2027-01-12",true,"2027-02-28")
            slide("2027-02-10",false,"2027-01-31")
            slide("2027-01-12",true,"2027-02-28")
            tap("2027-02-10，无记录")
            slide("2027-02-10",true,"2027-03-10")
            val today=LocalDate.now()
            val ms=System.currentTimeMillis()
            val diary=DiaryEntry("one",today.toEpochDay(),ms,"","下课后绕去海边，看见了粉红色的云。",moods=listOf("happy"))
            val note=Thought("sea",ms,ZoneId.systemDefault().id,"海风把头发吹乱了。")
            val latte=note.copy(id="cup",isFood=true,text="少冰",foodDetails=FoodDetails(FoodKind.Drink,"巷口咖啡","燕麦拿铁"))
            val tea=latte.copy(id="tea",foodDetails=FoodDetails(FoodKind.Drink,"巷口咖啡","珍珠奶茶"))
            show {RecordSummaries(listOf(diary),listOf(note),listOf(latte,tea),app.photos,{},{},{})}
            tap("翻开手记")
            tap("开心");awaitLabel(diary.markdown);shot("r-mood");tap("返回")
            tap("碎碎念")
            tap("${today.monthValue}月，${today.dayOfMonth}日1条");shot("r-heat")
            tap(today.dayOfMonth.toString());awaitLabel(note.text);shot("r-day");tap("返回")
            tap("吃喝");tap("咖啡");awaitLabel("杯咖啡");shot("r-coffee")
            // The stamp book also displays the shop and drink names. Open the ranking rows.
            var body=awaitLabel("每月记录")
            while (!body.isScrollable) body=body.parent ?: error("Missing scrollable summary")
            check(body.performAction(Node.ACTION_SCROLL_FORWARD))
            SystemClock.sleep(750)
            tap("常喝的店");awaitLabel("${today.year} 年 · 咖啡 · 巷口咖啡")
            awaitLabel("燕麦拿铁");shot("r-shop");tap("返回")
            tap("常点的饮品");awaitLabel("${today.year} 年 · 咖啡 · 燕麦拿铁")
            val all=revisitRecords(listOf(diary),listOf(note,latte))
            show {
                var wish by remember {mutableStateOf(Keepsake("a","wish","和小乔去看海"))}
                WishDetail(wish,all,false,{_,_->},{},{},{ next,saved -> wish=next; saved() },{})
            }
            tap("我做到了");awaitLabel("要把这一天也收进来吗？");shot("r-wish")
            tap("有 3 条记录可以关联");tap(note.text);tap("确认关联");awaitLabel("关联记录 · 1");shot("r-linked")
            show {MomentDraftChoice(RecordKind.Thought,listOf(DraftSummary("quick",today,RecordKind.Thought,note.text,ms)),{},{})}
            shot("r-draft")
            show { DiaryDraftChoice(listOf(
                DraftSummary("a",today,RecordKind.Diary,"下课后绕去海边，看见了粉红色的云。",ms),
                DraftSummary("b",today,RecordKind.Diary,"与小乔的对话 · 2 个附件",ms-3600000)
            ),{},{},{}) }
            awaitLabel("与小乔的对话 · 2 个附件");shot("r-diary-choice")
            show {StoragePage(app.maps,{},{})};awaitLabel("查看草稿箱");shot("r-storage")
            return
        }
        if(secondary) {
            show {ConversationEditor(null,app.photos,null,{}, {}, save={_,_,_,_->})}
            tap("手动输入");shot("s19")
            fun message(line:String) {
                fun fields(node:Node?):List<Node> = if(node==null) emptyList() else buildList {
                    if(node.isEditable)add(node)
                    for(i in 0 until node.childCount)addAll(fields(node.getChild(i)))
                }
                uiAutomation.clearCache()
                val area=fields(uiAutomation.rootInActiveWindow).maxBy {n->
                    android.graphics.Rect().also{n.getBoundsInScreen(it)}.bottom
                }
                check(area.performAction(Node.ACTION_SET_TEXT,android.os.Bundle().apply {
                    putCharSequence(Node.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,line)
                }))
                SystemClock.sleep(350)
                tap("记下");awaitLabel(line)
            }
            message("还有五分钟就到啦。");tap("我");message("我在树下等你。");shot("s20")
            show {PersonalEmpty(JournalIcons.Person,"还没有添加人物","添加第一位人物"){}}
            shot("s21")
            val d=DiaryEntry("audit-item",day.toEpochDay(),System.currentTimeMillis(),"","小禾和小夏约我一起看海。")
            val sample=listOf(d)
            val notes=personRecords(sample,emptyList())
            val people=listOf(Person("test-a","小夏",relationship="朋友"),Person("test-b","小禾",relationship="同学"))
            val p=people.first()
            val match=PersonMatches(notes,emptyList())
            verifyDraftCancel("s01")
            show {PersonDetail(p,notes,match,sample,emptyList(),{},{},{},{_,_->})}
            shot("s02")
            tap("照片");shot("s03");tap("地点");shot("s04");tap("对话");shot("s05")
            tap("记录");tap("修改关联");shot("s06")
            show {PersonDetail(p,notes,match,sample,emptyList(),{},{},{},{_,_->})}
            tap("关联记录");shot("s07")
            show {SharedMemories(people,notes,people.associate {it.id to match},{},{_,_->})}
            tap("小夏");tap("小禾");shot("s08");tap("查看共同回忆");shot("s09")
            val v=Visit("audit-detail",day.toEpochDay(),"复查视力",hospital="市医院",department="眼科",checks=listOf("视力检查"),result="下次带上之前的报告。")
            show {
                var edit by remember {mutableStateOf(false)}
                if(edit)VisitEditor(app,v,false,{edit=false})
                else VisitDetail(app,v,{},{edit=true},{})
            }
            shot("s10");tap("编辑就医记录");tap("就医日期");shot("s11")
            show {ThoughtMoodPicker(null,true,{},compact=true)}
            tap("选择心情");shot("s12")
            show {FoodYearStatsContent(listOf(Thought("drink",0,"Asia/Shanghai","",true,FoodDetails(FoodKind.Drink,drinkName="美式"))))}
            tap("奶茶");shot("s13")
            show {RecordEditor("walk-view",true,"",emptyList(),day,app.photos,false,{},onDelete=null,onSave={_,_,_,_,_,_,_,_->})}
            tap("前情");shot("s14");tap("返回");tap("引用当天记录");shot("s15")
            val line="风一吹，花瓣落了满肩。"
            val moment=Thought("demo",System.currentTimeMillis(),"Asia/Shanghai",line)
            show {MomentPicker(listOf(moment),app.photos,{},emptyMap(),{},insert={_,_,_->})}
            tap(line);shot("s16")
            show {RecordComments("audit",true,listOf(RecordComment("c","2024-03-16T10:00:00+08:00","后来，我们真的又见面了。")))}
            tap("编辑评论");shot("s17")
            show {RevisitScreen("随便翻翻",sample,emptyList(),{_,_->},{})}
            shot("s18")
            return
        }
        if(walk) {
            val d=DiaryEntry("visit-fixture",day.toEpochDay(),System.currentTimeMillis(),"","绕了一小段路，刚好赶上日落。")
            val data=revisitRecords(listOf(d),emptyList()).single()
            fun enter(section:String) {
                show { PersonalScreen(listOf(d),emptyList(),emptyList(),app.maps,{}, {_,_->}) }
                // Lower profile rows may be outside the accessibility viewport.
                uiAutomation.clearCache()
                if(find(uiAutomation.rootInActiveWindow,section)==null) {
                    var list=awaitLabel("人物")
                    while(!list.isScrollable) list=list.parent?:error("Missing profile list")
                    check(list.performAction(Node.ACTION_SCROLL_FORWARD))
                    SystemClock.sleep(650)
                }
                tap(section);SystemClock.sleep(600)
            }
            fun either(first:String,alt:String) {
                uiAutomation.clearCache()
                tap(if(find(uiAutomation.rootInActiveWindow,first)!=null) first else alt)
            }
            enter("想做的小事");shot("w01")
            either("记下第一件","记下小事");awaitLabel("想做什么？");shot("w02")
            tap("关联记录");awaitLabel("确认关联");shot("w03");tap(d.markdown);tap("确认关联");shot("w04")
            tap("返回");shot("w05");tap("继续写")
            fun editable(n:Node?):Node? {
                if(n==null)return null
                if(n.isEditable)return n
                for(i in 0 until n.childCount)editable(n.getChild(i))?.let{return it}
                return null
            }
            val title=checkNotNull((1..40).firstNotNullOfOrNull {
                uiAutomation.clearCache()
                editable(uiAutomation.rootInActiveWindow).also {if(it==null)SystemClock.sleep(100)}
            })
            check(title.performAction(Node.ACTION_SET_TEXT,android.os.Bundle().apply {putCharSequence(Node.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,"去山顶看一次日出")}))
            awaitLabel("去山顶看一次日出");shot("w39")
            enter("收藏与专题");tap("专题收藏");tap("新建专题");shot("w06")
            tap("关联记录");shot("w07")
            enter("给未来的信");tap("写信");shot("w08")
            tap("拆信日期");awaitLabel("下个月");shot("w09")
            tap("下个月");SystemClock.sleep(500);tap("8")
            awaitLabel(LocalDate.now().plusYears(1).plusMonths(1).withDayOfMonth(8).format(fullDateFormat))
            shot("w37")
            enter("人物");either("添加第一位人物","添加人物");shot("w10")
            tap("捏团子头像");shot("w11")
            listOf("脸型","表情","动作","配饰").forEachIndexed {i,label->tap(label);shot("w"+(12+i))}
            tap("头顶小猫");shot("w41")
            listOf("小自然","小饰物","穿戴","眼镜").forEachIndexed {i,label->tap(label);shot("w"+(42+i))}
            enter("生日与纪念日");tap("我的生日");shot("w16")
            enter("生日与纪念日");tap("添加纪念日");shot("w17")
            val month=LocalDate.now().monthValue
            val next=if(month==12)11 else month+1
            tap("${next}月")
            val chosen=generateSequence(awaitLabel("${next}月")){it.parent}
            check(chosen.any { it.isSelected || it.isChecked })
            shot("w40")
            enter("健康记录");either("记下第一次就医","记一次就医");shot("w18")
            tap("就医详情");shot("w19");tap("添加复诊日期");shot("w20")
            enter("设置");tap("新日记的日期");shot("w21")
            enter("设置");tap("字体许可");shot("w22")
            enter("草稿箱");shot("w23")
            verifyDraftCancel("w38")
            enter("最近删除");shot("w24")
            enter("备份与恢复");shot("w25")
            enter("随便翻翻");shot("w26");tap("所有人");shot("w27")
            show {KeepRecordAction(data)}
            tap("收藏");tap("加入专题");shot("w28");tap("新建专题");shot("w29")
            show {KeepRecordAction(data)}
            tap("收藏");tap("收藏一个细节");shot("w30")
            show {ConversationEditor(null,app.photos,null,{}, {}, save={_,_,_,_->})}
            tap("手动输入");shot("w31")
        }
        if(walk || navigation=="editorCorners") {
            val letter=Keepsake("demo-letter","letter","给十二月的自己","那年冬天种下的小树，还好吗？",epochDay=day.toEpochDay())
            show {ReadLetter(app,letter,emptyList()){}}
            shot("w32","写回信");tap("写回信");shot("w33","保存回信")
            show {RecordComments("audit",true,emptyList())};tap("写评论");shot("w34","保存评论")
            show {RecordEditor("walk-view",true,"",emptyList(),day,app.photos,false,{},onDelete=null,onSave={_,_,_,_,_,_,_,_->})}
            tap("心情");shot("w46","完成");tap("完成")
            tap("前情");shot("w47","前情提要");tap("返回")
            tap("照片与视频")
            // Fresh installations may show Android's media prompt above the album.
            // Dismiss only that system window and verify the picker without granting access.
            for (attempt in 1..30) {
                uiAutomation.clearCache()
                val active=uiAutomation.rootInActiveWindow
                if (active?.packageName?.toString()?.endsWith(".permissioncontroller")==true) {
                    sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
                    break
                }
                if (find(active,"最近项目")!=null && attempt>=8) break
                SystemClock.sleep(100)
            }
            shot("w48","最近项目")
            sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK);SystemClock.sleep(700)
            tap("音频与录音");shot("w35","录音");tap("录音");shot("w36","开始录音")
            tap("收起面板")
            awaitLabel("音频与录音")
            // A busy confirmation has no active handle even with TalkBack.
            var exited=false
            show { JournalPrompt({exited=true},{Text("正在保存测试记录")},{},canDismiss=false) }
            awaitLabel("正在保存测试记录")
            check(find(uiAutomation.rootInActiveWindow,"收起面板")==null)
            sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
            awaitLabel("正在保存测试记录")
            check(!exited)
            val busy=mutableStateOf(true)
            show {
                var open by remember { mutableStateOf(true) }
                if(open) PanelSheet("测试邮戳",{open=false},canDismiss=!busy.value) {
                    Text(if(busy.value) "正在读取邮戳" else "已读入邮戳")
                } else Text("已收起邮戳")
            }
            awaitLabel("正在读取邮戳")
            check(find(uiAutomation.rootInActiveWindow,"收起面板")==null)
            sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
            awaitLabel("正在读取邮戳")
            runOnMainSync { busy.value=false }
            awaitLabel("已读入邮戳")
            tap("收起面板")
            awaitLabel("已收起邮戳")
            return
        }
        show {PhotoLayoutPicker(6,{}, {})};shot("01-photo-layout","收起面板")
        show {ConversationEditor(null,app.photos,null,{}, {}, save={_,_,_,_->})};shot("02-chat-method","手动输入")
        show {ConversationEditor(null,app.photos,ChatDraft("小夏","咖啡店",listOf(ChatLine(false,"下次一起去看海吧。"),ChatLine(true,"好，等一个晴天。")),"",false),{}, {}, save={_,_,_,_->})};awaitLabel("聊天记录");shot("03-chat")
        tap("下次一起去看海吧。");shot("28-chat-edit")
        show {PersonEditor(Person("audit","小夏",listOf("夏夏","小夏同学"),"朋友"),{}, {_,_,_,_,_,_,_->},{})};shot("04-person")
        show {AvatarStudio("",{}, save={})};shot("05-avatar")
        tap("配饰");shot("06-avatar-accessories")
        val people=listOf("小夏","小禾","阿晴","小林","阿远","小鱼").mapIndexed{i,name->Person("audit$i",name,relationship="朋友")}
        show {var selected by remember{mutableStateOf(emptyList<String>())};PeopleControl(people,true,true,{it.id in selected}){p,on->selected=if(on)selected+p.id else selected-p.id}}
        tap("和谁一起");shot("07-companions");tap("小夏");shot("08-companions-selected")
        show {VisitEditor(app,Visit("audit",day.toEpochDay(),"这次去医院想了解的情况",hospital="医院",department="门诊"),false,{})};shot("09-visit")
        tap("就医详情");shot("10-visit-details")
        show {BirthdaySheet(AnnualDay(6,18,false),{}, {},{})};shot("11-birthday","保存生日")
        show {RecordTimeSheet(day.atTime(19,30).atZone(ZoneId.of("Asia/Shanghai")),{}, {})};shot("12-time","记录时间")
        show {YearMonthPicker(YearMonth.from(day),{}) {}};shot("13-month","选择年月")
        show {ThoughtCalendarSheet(day,setOf(day,day.minusDays(2)),{}) {}};shot("14-thought-calendar","选择日期")
        show {CalendarCoverPicker(day,emptyList(),app.photos,null,{})};shot("15-cover-empty",day.compactDate()+"的照片")
        val r=RevisitRecord(PersonRecord("diary/audit","日记",day,0,"傍晚和小夏散步，记住了今天的一点小幸福。"),emptyList(),emptyList())
        show {FavoriteComposer(r,app.photos,false,{}, {_,_,_->})};shot("16-favorite")
        awaitLabel("长按选出想留下的文字")
        check(find(uiAutomation.rootInActiveWindow,"照片")==null && find(uiAutomation.rootInActiveWindow,"对话")==null)
        show {FavoriteComposer(r.copy(chats=listOf("小夏：今天一起去散步吧。")),app.photos,false,{}, {_,_,_->})}
        tap("对话");awaitLabel("小夏：今天一起去散步吧。");shot("18-favorite-chats")
        show {JournalPage("恢复备份",{},actions={ConfirmAction("确认恢复"){}}) {
            var choices by remember{mutableStateOf(mapOf("a" to RestoreChoice.Local))}
            RestorePreviewContent(ArchiveCount(15,28,12,2,people=6,visits=3,conflicts=listOf(DiaryConflict("a","local","backup","今天和朋友在公园走了很久。","今天和朋友在公园走了很久。后来去喝了杯咖啡。",day,"正文有变化"))),choices,false,"",Modifier.weight(1f)){id,c->choices=choices+(id to c)}
        }};shot("19-restore");tap("两份都留");shot("20-restore-selected")
        show {DraftBox(emptyList(),{}, {})};shot("21-drafts-empty")
        show {RecordPhotoGallery(emptyMap(),app.photos,{}, {})};shot("22-gallery-empty")
        show {RecentlyDeleted({})};shot("23-trash")
        show {RecordComments("audit",true,emptyList())};tap("写评论");shot("24-comment","保存评论")
        show {PackageScreen(app.maps,{}, {})};shot("25-maps")
        tap("中国大陆");shot("26-maps-regions")
        show {JournalPrompt({},title={Text("移出专题？")},text={Text("原来的日记仍会保留在记录里。")},confirmButton={TextButton({}){Text("移出")}},dismissButton={TextButton({}){Text("取消")}})};shot("27-confirm","移出专题？")
        var savedDate:AnnualDate?=null
        show {AnnualDateEditor("audit-date",AnnualDate("audit-date","认识的第一天",8,16),{}, {savedDate=it}, {})}
        shot("29-anniversary","16日")
        // Android reports the current value of a radio group as non-clickable.
        // Exercise an actual wheel change and check both the preview and result.
        tap("17日")
        shot("30-anniversary-days",checkNotNull(AnnualDay(8,17,false).nextLabel(LocalDate.now())))
        tap("保存")
        check(savedDate?.asAnnualDay()==AnnualDay(8,17,false))
        val places=(1..6).map{MapRecord("audit$it",MapKind.Diary,Place(22.6+it*.0001,114.0,"深圳湾公园"),day.minusDays(it.toLong()),0,"第 $it 次散步","和朋友聊了一路。",emptyList(),null)}
        show {PlaceMemoryDialog(places,places.first(),{}, {})};shot("31-place-group","整理同一地点")
        show {RecordAudioDialog({}, {})};shot("32-audio","开始录音")
        val pdf=android.graphics.pdf.PdfDocument()
        try {
            for(i in 1..2) {
                val page=pdf.startPage(android.graphics.pdf.PdfDocument.PageInfo.Builder(600,850,i).create())
                val p=android.graphics.Paint().apply{color=android.graphics.Color.DKGRAY;textSize=28f}
                page.canvas.drawText("Report preview - page $i",50f,80f,p)
                pdf.finishPage(page)
            }
            app.photos.original(pdfRef).outputStream().use{pdf.writeTo(it)}
        } finally {pdf.close()}
        show {VisitAttachment(app,pdfRef,{})};awaitLabel("1 / 2");shot("33-pdf");tap("下一页");awaitLabel("2 / 2");shot("34-pdf-page2")
    } finally {runOnMainSync{screen.finish()};app.photos.original(pdfRef).delete()}
}
