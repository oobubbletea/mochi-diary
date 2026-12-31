package com.localdiary.android

import android.app.Instrumentation
import android.os.Bundle
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo as Node
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.TextRange
import com.localdiary.android.data.*
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.runBlocking

internal fun Instrumentation.verifyExpression(app:DiaryApplication,db:DiaryDatabase,day:LocalDate,
    show:(@Composable ()->Unit)->Unit,tap:(String)->Unit,shot:(String)->Unit,await:(String)->Node) {
    val people=listOf(Person("id-summer","小夏"),Person("id-leaf","阿禾"),Person("id-echo","小冬"))
    runBlocking{people.forEach{db.personal().save(it)}}
    val pair=people.take(2).map{ChatMember(it.id,it.name)}
    val messages=listOf(ChatLine(false,"带胶卷了吗？",pair[0]),ChatLine(false,"带了两卷。",pair[1]),
        ChatLine(false,"一卷拍海，一卷拍你。",pair[1]),ChatLine(false,"那我把相机带上！",pair[0]))
    val id=UUID.randomUUID().toString()
    val dkey="new-diary/"+id
    val body="傍晚，我们又坐到了海边。\n海风把票根吹进了沙子里。\n她们还在聊明天的事。"
    val layout=DiaryPhotoLayout(listOf(body),emptyList()).writeConversation(0,body.length,body.length,id,messages,"周末拍照小队","微信",pair)
    val chat=layout.pieces().filterIsInstance<DiaryPiece.Conversation>().single()
    check(chat.members==pair && chat.messages==messages && !chat.messages.any{it.mine})
    val style=listOf(InkRun(3,11,Strong or Marked),InkRun(13,18,Underlined or 64),InkRun(26,35,Slanted or 80)).encoded()
    val entry=DiaryEntry(id,day.toEpochDay(),0,"",layout.body,layout.offsets,lettering=style)
    check(entry.asVersion(123).applyTo(entry.copy(lettering="")).lettering==style)
    val renamed=listOf(people[0].copy(name="夏天"),people[1],people[2].copy(name="小夏"))
    val groups=groupPersonRecords(renamed,personRecords(listOf(entry),emptyList()))
    for(p in renamed) {
        val linked=groups[p.id]?.linked.orEmpty()
        check(linked.size==if(p==renamed.last())0 else 1)
        check(sharedDays(p,linked,listOf(entry),emptyList(),day).talks.size==linked.size)
    }
    check(entry.markdown.diaryPreview().contains("阿禾：带了两卷。"))
    val runs=listOf(InkRun(1,3,Strong))
    check(runs.editInk(0,"哈哈哈","哈哈哈哈",0,TextRange(0)).inkRuns()==listOf(InkRun(2,4,Strong)))
    check(runs.applyInk(TextRange(3,1),Strong).isEmpty())
    check(runs.editInk(0,"哈哈哈","哈",null,TextRange(1,3)).isEmpty())
    runBlocking {
        val archive=java.io.File.createTempFile("ink-", ".zip", app.cacheDir)
        val restored=androidx.room.Room.inMemoryDatabaseBuilder(app,DiaryDatabase::class.java).build()
        try {
            db.diaries().save(entry)
            archive.outputStream().use{exportJournal(db,app.photos,it)}
            readJournal(restored,app.photos,archive,true)
            val loaded=checkNotNull(restored.diaries().find(id))
            check(loaded.lettering==style && loaded.markdown.chatPersonIds()==pair.map{it.id}.toSet())
        }finally{restored.close();archive.delete()}
        for(mask in listOf("","晚，我们")){
            val page=app.storyHtml(revisitRecords(listOf(entry),emptyList()),StoryOptions(chats=true,maskedWords=mask),"")
            try{
                val html=page.file.readText()
                check("id-summer" !in html && "小夏" !in html && "朋友1" in html && "朋友2" in html)
                check(if(mask.isEmpty()) "font-weight:bold;background:#ffebad" in html else "傍晚" !in html)
            }finally{page.discard()}
        }
    }
    try{
        val draft=ChatDraft(chat.partnerName,chat.scene,messages,"",false,pair,pair[1].id)
        app.drafts.saveConversation(dkey,day.toEpochDay(),id,draft)
        check(app.drafts.conversation(dkey,id)==draft)
        var saved:List<ChatLine>?=null
        show{ConversationEditor(chat,app.photos,null,{},{}){lines,_,_,_->saved=lines}}
        await("聊天记录");shot("group")
        tap("选择或新建对话人物");await("小冬");shot("roster")
        tap("小冬");tap("完成选择");tap("保存修改")
        check(saved==messages)
        show{ConversationEditor(null,app.photos,null,{},{}){lines,_,_,_->saved=lines}}
        tap("手动输入");tap("选择或新建对话人物")
        tap("小夏");tap("阿禾");tap("完成选择")
        fun speak(who:String,body:String) {
            await("消息文字")
            val box=android.graphics.Rect().also{await(who).getBoundsInScreen(it)}
            val press=SystemClock.uptimeMillis()
            for(action in listOf(0,1)){
                val ev=android.view.MotionEvent.obtain(press,SystemClock.uptimeMillis(),action,box.exactCenterX(),box.exactCenterY(),0)
                ev.source=android.view.InputDevice.SOURCE_TOUCHSCREEN
                sendPointerSync(ev);ev.recycle()
            }
            SystemClock.sleep(420)
            fun fields(node:Node?):List<Node> = if(node==null)emptyList() else if(node.isEditable)listOf(node)
                else (0 until node.childCount).flatMap{fields(node.getChild(it))}
            uiAutomation.clearCache()
            val field=fields(uiAutomation.rootInActiveWindow).maxBy { n->android.graphics.Rect().also{n.getBoundsInScreen(it)}.bottom }
            check(field.performAction(Node.ACTION_SET_TEXT,Bundle().apply{
                putCharSequence(Node.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,body)
            }))
            SystemClock.sleep(420)
            tap("记下");await(body)
        }
        speak("小夏",messages.first().text);speak("阿禾",messages[1].text)
        tap("插入日记")
        check(saved==messages.take(2)){"Wrong speakers: "+saved}
        show{ DiaryReader(entry,app.photos,androidx.compose.foundation.lazy.rememberLazyListState(),null,false,{},{},{}) }
        await(body)
        shot("written")
        var result:DiaryDetails?=null
        show{ RecordEditor(dkey,true,"",emptyList(),day,app.photos,false,{},
            companions={PeopleControl(people,false,true,{false},{_,_->})},
            onSave={_,_,_,_,details,_,_,_->result=details},onDelete=null) }
        val n=await("正文")
        n.performAction(Node.ACTION_CLICK)
        SystemClock.sleep(620)
        check(await("正文").performAction(Node.ACTION_SET_TEXT,Bundle().apply {
            putCharSequence(Node.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,body)
        }))
        SystemClock.sleep(520)
        tap("文字格式")
        fun select(a:Int,b:Int){
            check(await("正文").performAction(Node.ACTION_SET_SELECTION,Bundle().apply{
                putInt(Node.ACTION_ARGUMENT_SELECTION_START_INT,a)
                putInt(Node.ACTION_ARGUMENT_SELECTION_END_INT,b)
            }))
            SystemClock.sleep(280)
        }
        select(3,11);tap("加粗");tap("高亮")
        fun ink()=app.drafts.read(dkey)?.optString("lettering").orEmpty().inkRuns()
        shot("format")
        check(ink().bitsAt(4)==Strong+Marked){"Format: "+ink()}
        tap("撤销输入")
        check(ink().bitsAt(4)==Strong)
        select(13,18);tap("下划线");tap("文字颜色");shot("colors");tap("雾蓝")
        check(ink().bitsAt(15)==Underlined+64){"Color: "+ink()}
        select(body.length,body.length);tap("收起格式");shot("tools")
        tap("保存日记")
        check(result?.lettering==ink().encoded() && ink().isNotEmpty())
        show{androidx.compose.material3.Text("完成")}
    }finally{app.drafts.clear(dkey)}
}
