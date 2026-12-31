package com.localdiary.android

import android.app.Instrumentation
import android.os.Bundle
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo as Node
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.text.TextRange
import com.localdiary.android.data.*
import kotlinx.coroutines.runBlocking
import java.time.LocalDate
import java.util.UUID

internal fun Instrumentation.verifyShortcuts(app:DiaryApplication,db:DiaryDatabase,day:LocalDate,
    show:(@Composable ()->Unit)->Unit,click:(String)->Unit,shot:(String)->Unit,await:(String)->Node) {
    fun tap(label:String){click(label);runOnMainSync {}}
    val p=Person("leaf","林禾",listOf("小禾"))
    val friend=Person("sun","夏天")
    val morning=day.atTime(9,30).atZone(java.time.ZoneId.of("Asia/Shanghai")).toInstant().toEpochMilli()
    val tea=Thought("drink",morning,"Asia/Shanghai","好喝",true,FoodDetails(FoodKind.Drink,"巷口咖啡","拿铁"))
    runBlocking { db.personal().save(p);db.personal().save(friend);db.thoughts().save(tea) }
    val guest=ChatMember("guest:test","阿禾")
    val other=ChatMember(friend.id,friend.name)
    val messages=listOf(ChatLine(false,"明天见",guest),ChatLine(true,"好呀"),ChatLine(false,"带相机",other),ChatLine(false,"五点见",guest))
    val members=listOf(guest,other)
    val pieceId=UUID.randomUUID().toString()
    val empty=DiaryPhotoLayout(listOf(""),emptyList())
    val chat=empty.writeConversation(0,0,0,pieceId,messages,"约拍小队","微信",members)
        .pieces().filterIsInstance<DiaryPiece.Conversation>().single()
    var saved:DiaryPhotoLayout?=null
    show { ConversationEditor(chat,app.photos,null,{},{}){lines,title,scene,roster->
        saved=empty.writeConversation(0,0,0,pieceId,lines,title,scene,roster)
    } }
    tap("选择或新建对话人物");await("新建人物");shot("people-roster")
    tap("关联发言人「阿禾」");await("新建「阿禾」");shot("people-replace")
    tap("林禾");tap("完成选择");tap("保存修改")
    val updated=checkNotNull(saved).pieces().filterIsInstance<DiaryPiece.Conversation>().single()
    check(updated.partnerName=="约拍小队" && updated.scene=="微信")
    check(updated.messages.map{it.author?.id}==listOf("leaf",null,"sun","leaf"))
    check(updated.messages.map{it.text}==messages.map{it.text} && updated.messages[1].mine)
    check(updated.members.map{it.id}==listOf("leaf","sun"))
    show { CupSleeveAction(tea,drinkCompanions(tea,rememberPeopleList())) }
    tap("双人杯套");await("和谁碰杯");await("林禾");shot("people-cup")
    tap("林禾");await("和林禾一起")
    check(runBlocking{db.personal().person("leaf")?.meetings}.isNullOrEmpty())
    tap("换个朋友");tap("夏天");await("和夏天一起")
    tap("换个朋友");tap("林禾");await("记为同行");shot("cup-preview")
    tap("记为同行");await("已记为同行")
    check(runBlocking{db.personal().person("sun")?.meetings}.isNullOrEmpty())
    check(runBlocking{db.personal().person("leaf")?.meetings}==listOf("food/drink"))
    val record=DiaryEntry("group",day.toEpochDay(),morning+36000000,"",checkNotNull(saved).body)
    val notes=listOf(tea,Thought("a",morning+1800000,"Asia/Shanghai","遇见小禾"),Thought("b",morning+3600000,"Asia/Shanghai","夏天来了"))
    val rows=revisitRecords(listOf(record),notes)
    var picked=listOf<String>()
    show { RevisitRecordPicker(rows,setOf("thought/b"),true,{}){picked=it} }
    tap("按人物筛选");tap("林禾");await("全选这 3 条");shot("people-filter")
    tap("全选这 3 条");tap("取消全选");tap("确认关联")
    check(picked==listOf("thought/b"))
    tap("全选这 3 条");tap("清除人物筛选");tap("确认关联")
    check(picked.toSet()==rows.map{it.source.key}.toSet())
    val layout=DiaryPhotoLayout(listOf("前文","约了小白。"),listOf("photo"))
    check(selectedPersonName(layout,layout.pieces().proseStarts(),TextRange(6,4))=="小白")
    check(selectedPersonName(layout,layout.pieces().proseStarts(),TextRange(1,5))=="")
    val silent=empty.writeConversation(0,0,0,pieceId,listOf(ChatLine(false,"出发吧",other)),"朋友","",updated.members)
    val silentDiary=record.copy(markdown=silent.body)
    val participants=personRecords(listOf(silentDiary),emptyList())
    val counted=groupPersonRecords(listOf(p,friend),participants,includeMeetingOnly=false)
    check(counted.getValue(p.id).linked.isEmpty() && counted.getValue(p.id).present==participants)
    check(counted.getValue(friend.id).linked.single().linkSource(friend)=="对话发言")
    val unassigned=ChatDraft("","",listOf(ChatLine(false,"之前说过的话")),"",false)
    var assigned:List<ChatLine>?=null
    show { ConversationEditor(null,app.photos,unassigned,{},{}){lines,_,_,_->assigned=lines} }
    tap("选择或新建对话人物");tap("林禾");tap("夏天");tap("完成选择")
    await("之前的话是谁说的？");shot("original-author");tap("夏天");tap("插入日记")
    check(checkNotNull(assigned).single().author==other)
    val trial=Person("trial","顾小满")
    val journals=listOf(record.copy(id="solo",markdown="傍晚放学"),record.copy(id="other",markdown="第二趟列车"))
    val batchNotes=personRecords(journals,emptyList())
    runBlocking {
        db.personal().save(trial)
        journals.forEach { db.diaries().save(it) }
    }
    show { PersonDetail(trial,batchNotes,PersonMatches(emptyList(),emptyList()),journals,emptyList(),{},{},{},{_,_->}) }
    tap("关联记录");tap("傍晚放学");tap("第二趟列车");tap("确认关联")
    await("关联 2 条记录");shot("batch-link");tap("提到")
    await("共同记录 · 0")
    val manual=runBlocking{checkNotNull(db.personal().person(trial.id))}
    check(manual.mentions.toSet()==setOf("diary/solo","diary/other"))
    check(batchNotes.first().linkSource(manual)=="手动关联")
    // An existing link at the end of a long address book must be reachable
    // without scrolling, and unchecking it must not move the row out of view.
    val contacts=(1..30).map { Person("test-$it","朋友$it",aliases=listOf("小禾$it")) } + p + friend
    val applied=mutableMapOf<String,Boolean>()
    val roster=mutableStateOf<List<Person>?>(contacts)
    fun checkWaiting(label:String) {
        await("正在读取人物")
        check(generateSequence(await(label)) { it.parent }.any { !it.isEnabled }) { "$label should wait for contacts" }
    }
    show { PeopleControl(roster.value,false,true,{it.id==friend.id}) { person,on->applied[person.id]=on } }
    tap("关联人物");tap(friend.name);await(friend.name)
    // Simulate restoring this pending edit before Room has returned the roster.
    runOnMainSync { roster.value=null }
    checkWaiting("完成选择")
    check(applied.isEmpty())
    runOnMainSync { roster.value=contacts }
    await(friend.name)
    // Exact alias matches rank above the partial matches, irrespective of which
    // names were already checked. Search changes must not discard staged edits.
    check(await("正文").performAction(Node.ACTION_SET_TEXT,Bundle().apply {
        putCharSequence(Node.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,"小禾")
    }))
    tap(p.name);tap("完成选择")
    check(applied==mapOf(friend.id to false,p.id to true))

    val scan=ChatScan(listOf(ChatLine(false,"见面啦")),listOf(ScanSpeaker("小禾",null,listOf(0))))
    var author:ChatMember?=null
    runOnMainSync { roster.value=null }
    show { ScreenshotReview(scan,{},roster=roster.value){author=it.single().author} }
    checkWaiting("确认发言人并继续")
    runOnMainSync { roster.value=contacts }
    await(p.name);tap("确认发言人并继续")
    check(author?.id==p.id)
    // The genuine empty case must allow using just the nickname.
    runOnMainSync { roster.value=emptyList() }
    await("关联人物");tap("确认发言人并继续")
    check(author?.id?.startsWith("guest:")==true && author?.name=="小禾")
    val auto=PeopleChanges()
    val autoRow=batchNotes.single{it.key=="diary/solo"}.copy(mentionText=p.name)
    show{RecordPeople(autoRow.key,auto,true,autoRow)}
    tap("关联人物");tap("林禾");tap("完成选择")
    check(auto.removed==listOf(p.id))
    runBlocking{
        auto.applyTo(db.personal(),autoRow.key)
        check(autoRow.key in checkNotNull(db.personal().person(p.id)).excluded)
    }
    val manualEdits=PeopleChanges()
    show{ RecordPeople("diary/solo",manualEdits,true) }
    tap("关联人物");tap("顾小满")
    check(uiAutomation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK))
    SystemClock.sleep(800)
    check(manualEdits.removed.isEmpty())
    tap("关联人物");tap("顾小满");tap("完成选择")
    check(manualEdits.removed==listOf(trial.id))
    runBlocking{
        manualEdits.applyTo(db.personal(),"diary/solo")
        val removed=checkNotNull(db.personal().person(trial.id))
        val row=batchNotes.single{it.key=="diary/solo"}.copy(mentionText=trial.name)
        check(groupPersonRecords(listOf(removed),listOf(row)).getValue(trial.id).linked.isEmpty())
        db.personal().linkRecords(trial.id,listOf("diary/solo","diary/other"),"见面")
        val met=checkNotNull(db.personal().person(trial.id))
        check(met.excluded.isEmpty() && met.mentions.isEmpty() && met.meetings.size==2)
    }
    val draft="new-diary/"+UUID.randomUUID()
    try{
        val body="约了小白，明天见。"
        show {
            val links=rememberPeopleChanges(app.drafts,draft)
            RecordEditor(draft,true,"",emptyList(),day,app.photos,false,{},addedPeople=links.added,removedPeople=links.removed,
                companions={RecordPeople("diary/test",links,true)},onDelete=null,onSave={_,_,_,_,_,_,_,_->})
        }
        tap("正文")
        check(await("正文").performAction(Node.ACTION_SET_TEXT,Bundle().apply {
            putCharSequence(Node.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,body)
        }))
        SystemClock.sleep(550)
        check(await("正文").performAction(Node.ACTION_SET_SELECTION,Bundle().apply{
            putInt(Node.ACTION_ARGUMENT_SELECTION_START_INT,2)
            putInt(Node.ACTION_ARGUMENT_SELECTION_END_INT,4)
        }))
        SystemClock.sleep(500)
        tap("关联人物");await("新建「小白」");shot("people-selection")
        tap("新建「小白」");tap("保存人物");await("关联人物")
        val added=runBlocking{db.personal().allPeople().single{it.name=="小白"}}
        SystemClock.sleep(600)
        val row=checkNotNull(app.drafts.read(draft))
        check(row.getString("body")==body && row.strings("added")==listOf(added.id))
        runBlocking {db.keepsakes().save(Keepsake("trip","topic","旅行",recordKeys=listOf("diary/original")))}
        tap("更多操作");tap("加入专题");tap("旅行");shot("topic-choose")
        tap("新建专题")
        check(await("正文").performAction(Node.ACTION_SET_TEXT,Bundle().apply{
            putCharSequence(Node.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,"一起看海")
        }))
        SystemClock.sleep(500)
        tap("选用新专题");await("一起看海");tap("确认专题")
        await("关联人物");SystemClock.sleep(500)
        val deferred=DiaryLinks.read(checkNotNull(app.drafts.read(draft)).optJSONObject("links"))
        check(deferred.topics.created.single().title=="一起看海" && deferred.topics.added.size==2)
        runBlocking {
            check(db.keepsakes().snapshot().single().recordKeys==listOf("diary/original"))
            db.commitDiaryLinks("finished",body,deferred)
            check(db.keepsakes().snapshot().size==2 && db.keepsakes().snapshot().all{"diary/finished" in it.recordKeys})
        }
        show {TopicShortcut("diary/finished",{},{})}
        tap("旅行");tap("确认专题")
        check(runBlocking{db.keepsakes().find("trip")?.recordKeys}==listOf("diary/original"))
    } finally {
        show { androidx.compose.material3.Text("完成") }
        app.drafts.clear(draft)
    }
}

internal fun Instrumentation.verifyLinkRecovery(app:DiaryApplication,db:DiaryDatabase,day:LocalDate,
    show:(@Composable ()->Unit)->Unit,click:(String)->Unit,shot:(String)->Unit,await:(String)->Node) {
    fun tap(label:String){click(label);runOnMainSync {}}
    val person=Person("lin","林禾")
    val friend=Person("tian","夏天")
    val key="new-diary/"+UUID.randomUUID()
    val slot=UUID.randomUUID().toString()
    val topic=PendingTopic("weekend","假日散步","grad")
    val hints=ChatHints(mapOf(person.id to "小树"))
    val changes=DiaryLinks(TopicChanges(added=setOf(topic.id),created=listOf(topic)),mapOf(slot to hints))
    val member=ChatMember(person.id,person.name)
    val lines=listOf(ChatLine(false,"今天去公园",member))
    val body=DiaryPhotoLayout(listOf("明天见"),emptyList()).writeConversation(0,3,3,slot,lines,"林禾","",listOf(member)).body
    val diary=DiaryEntry("test",day.toEpochDay(),0,"",body)
    val row=personRecords(listOf(diary),emptyList()).single()
    runBlocking{db.personal().save(person);db.personal().save(friend)}
    try {
        val draft=ChatDraft(person.name,"",lines,"",false,listOf(member),person.id,hints)
        app.drafts.saveConversation(key,day.toEpochDay(),slot,draft)
        check(app.drafts.conversation(key,slot)==draft)
        app.drafts.saveConversation(key,day.toEpochDay(),slot,null)
        app.drafts.write(key,day.toEpochDay(),body,emptyList(),emptyList(),null,links=changes)
        var details:DiaryDetails?=null
        show { RecordEditor(key,true,"",emptyList(),day,app.photos,false,{},
            onDelete=null,onSave={_,_,_,_,meta,_,_,_->details=meta}) }
        tap("更多操作");tap("加入专题");await("假日散步");shot("recovered-topic");tap("确认专题")
        tap("保存日记")
        val recovered=checkNotNull(details).links
        check(recovered==changes)
        val latest=runBlocking{
            check(db.keepsakes().snapshot().isEmpty() && db.personal().person(person.id)==person)
            db.commitDiaryLinks("test",body,recovered)
            check(db.keepsakes().snapshot().single().recordKeys==listOf(row.key))
            check(db.personal().person(person.id)?.aliases==listOf("小树"))
            val edited=db.keepsakes().snapshot().single().copy(title="散步和野餐",note="今天带了草莓",topicIcon="trip")
            db.keepsakes().save(edited)
            edited
        }
        // Reopen the old draft after its pending topic has been saved and
        // renamed. The picker should stage only a link to the existing row.
        val oldLinks=DiaryLinks.read(checkNotNull(app.drafts.read(key)).optJSONObject("links"))
        check(oldLinks.topics.created.single()==topic)
        var picked:TopicChanges?=null
        show { TopicShortcut("diary/restored",{},{},initial=oldLinks.topics) { picked=it } }
        await(latest.title)
        tap("确认专题")
        val result=checkNotNull(picked)
        check(result==TopicChanges(added=setOf(topic.id)))
        runBlocking {
            check(db.keepsakes().snapshot().single()==latest)
            db.applyTopics("diary/restored",result)
            check(db.keepsakes().snapshot().single()==latest.copy(recordKeys=listOf(row.key,"diary/restored")))
        }
        val edit=PeopleChanges()
        show{ RecordPeople(row.key,edit,true,row) }
        tap("关联人物");tap("林禾");tap("完成选择")
        check(edit.removed==listOf(person.id))
        runBlocking {
            edit.applyTo(db.personal(),row.key)
            val excluded=checkNotNull(db.personal().person(person.id))
            check(groupPersonRecords(listOf(excluded),listOf(row)).getValue(person.id).linked.isEmpty())
        }
        val chat=DiaryPhotoLayout.from(body,emptyList(),emptyList()).pieces().filterIsInstance<DiaryPiece.Conversation>().single()
        var authors=listOf<ChatLine>()
        show{ ConversationEditor(chat,app.photos,null,{},{}){messages,_,_,_->authors=messages} }
        tap("选择或新建对话人物");tap("夏天");tap("完成选择");tap("保存修改")
        check(authors==lines)
        show{ ConversationEditor(chat,app.photos,null,{},{}){messages,_,_,_->authors=messages} }
        tap("选择或新建对话人物");tap("关联发言人「林禾」");await("只用称呼「林禾」");shot("edit-author")
        tap("夏天");tap("完成选择");tap("保存修改")
        check(authors.single().author?.id==friend.id)

        // Keep an editor open while a chat remembers one nickname and forgets
        // another. Removing a different nickname here must compose with both.
        val original=Person("profile","小满",listOf("小树","满满"))
        runBlocking { db.personal().save(original) }
        show { PersonalSection("人物",emptyList(),emptyList(),{_,_->},original.id) {} }
        tap("编辑人物"); tap("移除别名小树")
        val fromChat=original.copy(aliases=listOf("小树","阿满"),relationship="同学",mentions=listOf(row.key))
        runBlocking { db.personal().save(fromChat) }
        tap("保存人物"); await("团子合照")
        val merged=fromChat.copy(aliases=listOf("阿满"))
        check(runBlocking { db.personal().person(original.id) }==merged)

        tap("编辑人物")
        check(await("正文").performAction(Node.ACTION_SET_TEXT,Bundle().apply {
            putCharSequence(Node.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,"满月")
        }))
        await("满月")
        val renamed=merged.copy(name="小月",birthday=101)
        runBlocking { db.personal().save(renamed) }
        tap("保存人物"); tap("继续编辑"); await("满月")
        check(runBlocking { db.personal().person(original.id) }==renamed)
        tap("保存人物"); await("使用我的修改")
        val newest=renamed.copy(name="小月亮",aliases=listOf("阿满","月儿"))
        runBlocking { db.personal().save(newest) }
        tap("使用我的修改"); await("使用我的修改")
        check(runBlocking { db.personal().person(original.id) }==newest)
        tap("使用我的修改"); await("团子合照")
        check(runBlocking { db.personal().person(original.id) }==newest.copy(name="满月"))
    } finally {show { androidx.compose.material3.Text("完成") }; app.drafts.clear(key)}
}
