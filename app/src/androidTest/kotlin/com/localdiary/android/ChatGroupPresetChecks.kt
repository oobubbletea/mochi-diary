package com.localdiary.android

import android.app.Instrumentation
import android.os.Bundle
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo as Node
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.room.Room
import com.localdiary.android.data.DiaryDatabase
import com.localdiary.android.data.Person
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking

internal val chatPresetScenarios=setOf("chatPresets","chatOriginalSpeaker","chatMerge","chatGroupSearch","chatNamesake","chatQuickSwitch")

internal fun Instrumentation.verifyChatGroupPresets(
    scenario:String,
    show: (@Composable () -> Unit) -> Unit, tap: (String) -> Unit, await: (String) -> Node,
    find: (Node?, String) -> Node?, shot: (String, String?) -> Unit
) {
    val app = targetContext.applicationContext as DiaryApplication
    check(app.packageName.endsWith(".daycheck"))
    val prefs = app.getSharedPreferences("chat-groups-v1", 0)
    check(prefs.edit().clear().commit())
    val db = Room.inMemoryDatabaseBuilder(app, DiaryDatabase::class.java).build()
    val scope = MainScope()
    val people = listOf(
        Person("walk-a", "阿禾", avatar = AvatarLook(AvatarTint.MINT, AvatarFace.SMILING)
            .toggleDecoration(AvatarTrim.CAT).encode()),
        Person("walk-b", "小夏", avatar = AvatarLook(AvatarTint.PEACH, AvatarFace.WINK, AvatarTrim.FLOWERS).encode())
    )
    val friends = people.map { ChatMember(it.id, it.name) }
    val guest = ChatMember("guest:" + UUID.randomUUID(), "小满")
    val group = "周末散步小队"
    val original = ChatDraft(group, "微信", listOf(
        ChatLine(false, "周六去海边走走吗？", friends[0]),
        ChatLine(true, "好呀，几点碰头？"),
        ChatLine(false, "四点半吧，刚好赶上日落。", friends[1]),
        ChatLine(false, "那就在灯塔下见！", guest),
        ChatLine(true, "我带相机，这次一起拍张合照。")
    ), "我来带三脚架。", false, friends + guest, guest.id)

    data class Insertion(val lines: List<ChatLine>, val name: String, val scene: String, val members: List<ChatMember>)
    val inserted = AtomicReference<Insertion?>()
    val written = AtomicReference<ChatDraft?>()
    fun open(draft: ChatDraft? = null): ConversationSession {
        val edit = ConversationSession(scope, null, draft, ChatHints())
        written.set(draft)
        show {
            CompositionLocalProvider(LocalAnnualDatabase provides db) {
                ConversationEditor(null, app.photos, draft, { written.set(it) }, {}, session = edit) { lines, name, scene, members ->
                    inserted.set(Insertion(lines, name, scene, members))
                }
            }
        }
        return edit
    }
    fun ConversationSession.snapshot() = ChatDraft(name.value, scene.value, lines.value, input.value,
        mine.value, members.value, speaker.value, hints.value)
    fun enter(label: String, value: String) {
        var field = await(label)
        while (!field.isEditable) field = field.parent ?: error("Missing input for $label")
        check(field.performAction(Node.ACTION_SET_TEXT, Bundle().apply {
            putCharSequence(Node.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value)
        })) { "Cannot enter $label" }
        SystemClock.sleep(300)
    }
    fun checkPeople() {
        check(runBlocking { db.personal().allPeople() } == people) { "Conversation changed the people directory" }
    }
    // The editor persists changes from a composition effect. Wait for the
    // actual draft notification, not a fixed delay after the accessibility tap.
    fun awaitWritten(expected:ChatDraft) {
        val until=SystemClock.uptimeMillis()+5000
        while(written.get()!=expected && SystemClock.uptimeMillis()<until)SystemClock.sleep(50)
        check(written.get()==expected) { "Draft callback did not receive the edited conversation" }
    }
    fun roundTrip(draft:ChatDraft) {
        val record="new-diary/"+UUID.randomUUID()
        val slot=UUID.randomUUID().toString()
        val day=java.time.LocalDate.of(2026,12,31).toEpochDay()
        try {
            app.drafts.saveConversation(record,day,slot,draft)
            check(app.drafts.conversation(record,slot)==draft) { "Draft lost a speaker or group name" }
        } finally { app.drafts.saveConversation(record,day,slot,null) }
    }
    try {
        runBlocking { people.forEach { db.personal().save(it) } }
        if(scenario=="chatQuickSwitch") {
            val others=listOf("小梨","阿岚","栗子","星野","天天","山竹","小雪","小鱼")
                .mapIndexed { index,name -> ChatMember("guest:walk-$index",name) }
            val roster=others.take(1)+original.members+others.drop(1)
            val draft=original.copy(members=roster,speaker=roster.first().id)
            val chat=open(draft)
            fun bounds(label:String):android.graphics.Rect {
                val n=await(label)
                val box=android.graphics.Rect().also { n.getBoundsInScreen(it) }
                check(n.isVisibleToUser && !box.isEmpty) { "$label is hidden when writing a group conversation" }
                return box
            }
            val first=bounds("小梨")
            val me=bounds("我")
            val send=bounds("记下")
            check(first.right<=me.left && me.right<=send.left)
            shot("switch-friend","小梨")
            tap("我")
            awaitWritten(draft.copy(mine=true,speaker=""))
            check(bounds("小梨")==first && bounds("我")==me) { "Switching to myself scrolled the other speakers" }
            check(chat.input.value==draft.input && chat.lines.value==draft.lines)
            shot("switch-me","我")
            tap("小梨");awaitWritten(draft)
            check(!chat.mine.value && chat.speaker.value==roster.first().id)
            tap("我");tap("记下")
            val own=ChatLine(true,draft.input)
            awaitWritten(draft.copy(lines=draft.lines+own,input="",mine=true,speaker=""))
            check(bounds("小梨")==first && bounds("我")==me)
            tap("小梨")
            val reply="那我就带野餐垫！"
            enter("消息文字",reply)
            awaitWritten(draft.copy(lines=draft.lines+own,input=reply))
            tap("插入日记")
            val result=checkNotNull(inserted.getAndSet(null))
            check(result.lines==draft.lines+own+ChatLine(false,reply,roster.first()))
            check(result.members==roster && result.name==draft.name && result.scene==draft.scene)
            checkPeople()
            return
        }
        if(scenario=="chatGroupSearch") {
            val saved=SavedChatGroup(group,"微信",original.members)
            val others=listOf("旧书交换","周五电影","画画搭子","好好吃饭")
            val editor=prefs.edit().putString("walk",saved.serialized())
            others.forEachIndexed { i,label ->
                editor.putString("other-$i",SavedChatGroup(label,"见面",listOf(friends[1],guest)).serialized())
            }
            check(editor.commit())
            val before=prefs.all.toMap()
            val renamed=people.first().copy(name="林禾",aliases=listOf("小叶"))
            val namesake=renamed.copy(id="other-person")
            runBlocking { db.personal().save(renamed);db.personal().save(namesake) }
            val chat=open()
            tap("常用群聊")
            fun search(term:String) { enter("群名或成员",term) }
            search("林禾");await(group)
            search("小叶");await(group)
            shot("chat-group-search",group)
            // Room updates should re-filter even if the query itself has not changed.
            runBlocking { db.personal().remove(renamed) }
            await("没有匹配的群聊")
            search("林禾");await("没有匹配的群聊")
            search("阿禾");tap(group)
            await("有成员已从人物中移除")
            tap("取消")
            check(chat.choosingMethod.value && written.get()==null)
            tap(group)
            await("有成员已从人物中移除")
            runBlocking { db.personal().save(renamed) }
            await("群名或成员")
            check(chat.choosingMethod.value && written.get()==null)
            search("小叶");tap(group);await("消息文字")
            check(chat.members.value.first()==friends.first() && chat.name.value==group)
            check(written.get()==null)
            runBlocking { db.personal().remove(renamed) }
            val without=open()
            tap("常用群聊")
            search("阿禾");tap(group)
            shot("chat-group-removed","有成员已从人物中移除")
            tap("继续");await("消息文字")
            val first=without.members.value.first()
            check(first.name=="阿禾" && first.id.startsWith("guest:"))
            check(without.members.value.none { it.id==namesake.id || it.id==renamed.id })
            check(written.get()==null && prefs.all==before)
            return
        }
        if(scenario=="chatNamesake") {
            val draft=ChatDraft("小夏","咖啡店",listOf(
                ChatLine(false,"您的拿铁好啦。"),ChatLine(true,"谢谢！")
            ),"小心烫哦。",false)
            val chat=open(draft)
            tap("选择或新建对话人物");tap("小夏");tap("完成选择")
            check(chat.snapshot()==draft) { "A matching name reassigned the original speaker without asking" }
            await("仍用「小夏」")
            sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
            await("完成选择")
            check(chat.snapshot()==draft && written.get()==draft)
            tap("完成选择")
            shot("namesake-choice","仍用「小夏」")
            tap("仍用「小夏」")
            val current=chat.snapshot()
            val barista=current.members.first()
            check(barista.id.startsWith("guest:") && barista.name=="小夏")
            check(current.members==listOf(barista,friends[1]))
            check(current.lines.first().author==barista && current.lines.last()==draft.lines.last())
            check(current.input==draft.input && current.speaker==barista.id)
            awaitWritten(current)
            roundTrip(current)
            shot("namesake-speakers","小夏（临时）")
            tap("插入日记")
            val result=checkNotNull(inserted.getAndSet(null))
            check(result.lines.last()==ChatLine(false,draft.input,barista))
            val saved=DiaryPhotoLayout(listOf(""),emptyList()).writeConversation(0,0,0,
                UUID.randomUUID().toString(),result.lines,result.name,result.scene,result.members)
            val restored=saved.pieces().filterIsInstance<DiaryPiece.Conversation>().single()
            check(restored.messages==result.lines && restored.members==current.members)
            check(restored.partnerName=="小夏等2人")
            check("小夏（临时）：您的拿铁好啦。" in saved.body.diaryPreview())
            check("（临时）" !in saved.body && "小夏" !in saved.body.diaryMentionText())
            check(friends[1].id !in PersonNameMatcher(people).editorMatches("diary/test",saved.body))
            val opened=AtomicReference<String?>()
            val shortcuts=RecordShortcuts({}, {opened.set(it)}, {}, {}, lazy{emptyList()}, lazy{emptyMap()})
            show {
                CompositionLocalProvider(LocalAnnualDatabase provides db,LocalReadingKey provides "diary/test",
                    LocalShortcuts provides shortcuts) { DiaryConversation(restored) }
            }
            check(!await("小夏（临时）").isClickable)
            tap(restored.partnerName)
            check(opened.get()==friends[1].id)
            val twins=listOf(barista,friends[1],friends[1].copy(id="another"),barista.copy(id="guest:another"))
            check(twins.speakerLabels().values.toSet().size==twins.size)
            check(twins.speakerLabels()[barista.id]=="小夏（临时 1）")
            check(twins.speakerLabels()[friends[1].id]=="小夏（1）")
            val preset=SavedChatGroup("周末咖啡","咖啡店",current.members)
            val copy=checkNotNull(SavedChatGroup.parse(preset.serialized())).freshMembers(setOf(friends[1].id))
            check(copy.first().id!=barista.id && copy.first().name==barista.name)
            check(copy.speakerLabels().values.toList()==current.members.speakerLabels().values.toList())
            // Explicitly choosing the friend still associates both past and pending text.
            open(draft)
            tap("选择或新建对话人物");tap("小夏");tap("完成选择");await("仍用「小夏」")
            tap("小夏");tap("插入日记")
            val linked=checkNotNull(inserted.getAndSet(null))
            check(linked.members==listOf(friends[1]) && linked.lines.filterNot{it.mine}.map{it.author}==listOf(friends[1],friends[1]))
            checkPeople()
            return
        }
        if(scenario=="chatMerge") {
            val known=friends[0].copy(name="小禾")
            val roster=listOf(guest,friends[1],known)
            val speech=listOf(ChatLine(false,"下周六一起去吧。",guest),ChatLine(true,"好呀！"),
                ChatLine(false,"来接我吗？",known),ChatLine(false,"我开车。",friends[1]))
            for(order in listOf(roster,roster.reversed())) {
                val chat=open(ChatDraft(group,"微信",speech,"我带相机。",false,order,guest.id))
                tap("选择或新建对话人物");tap("关联发言人「小满」");tap("阿禾")
                tap("合并");tap("完成选择")
                val merged=chat.snapshot()
                check(merged.members==order.filter { it.id!=guest.id }) { "Merge overwrote a nickname or moved the target: ${merged.members}" }
                check(merged.lines==speech.map { if(it.author==guest)it.copy(author=known) else it })
                check(merged.speaker==known.id && merged.input=="我带相机。")
                check(written.get()==merged)
                roundTrip(merged)
                checkPeople()
            }
            return
        }
        if(scenario=="chatOriginalSpeaker") {
            val draft=ChatDraft("店员","面包店",listOf(
                ChatLine(false,"面包刚出炉，要切片吗？"),ChatLine(true,"切厚一点，谢谢。")
            ),"切好啦，小心烫。",false)
            val chat=open(draft)
            tap("选择或新建对话人物");tap("小夏");tap("完成选择")
            check(chat.snapshot()==draft) { "The friend's selection silently reassigned the guest's words" }
            shot("guest-choice","仍用「店员」")
            tap("仍用「店员」")
            val current=chat.snapshot()
            val clerk=current.members.first()
            check(clerk.id.startsWith("guest:") && clerk.name=="店员")
            check(current.members==listOf(clerk,friends[1]) && current.name=="店员、小夏")
            check(current.lines[0].author==clerk && current.lines[1]==draft.lines[1])
            check(current.speaker==clerk.id && current.input==draft.input)
            awaitWritten(current)
            roundTrip(current)
            shot("guest-and-friend","消息文字")
            tap("插入日记")
            val result=checkNotNull(inserted.getAndSet(null))
            val lines=current.lines+ChatLine(false,draft.input,clerk)
            check(result.lines==lines)
            val saved=DiaryPhotoLayout(listOf(""),emptyList()).writeConversation(0,0,0,
                UUID.randomUUID().toString(),result.lines,result.name,result.scene,result.members)
            check(saved.pieces().filterIsInstance<DiaryPiece.Conversation>().single().messages==lines)
            check(friends[1].id !in saved.body.chatPersonIds())

            // A blank header and an unsent line still need an explicit choice.
            val blank=draft.copy(name="",lines=emptyList())
            val other=open(blank)
            tap("选择或新建对话人物");tap("阿禾");tap("完成选择")
            await("仍用「对方」")
            sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
            await("完成选择")
            check(other.snapshot()==blank && written.get()==blank)
            tap("完成选择");tap("阿禾")
            tap("插入日记")
            check(inserted.getAndSet(null)?.lines==listOf(ChatLine(false,blank.input,friends[0])))
            checkPeople()
            return
        }
        // Check both the recorded line and the pending line inserted directly by the checkmark.
        for (name in listOf("店员", "")) {
            open()
            tap("手动输入")
            await("对方的称呼")
            if (name.isNotEmpty()) enter("对方的称呼", name)
            enter("对话场景", "面包店")
            val text = "刚出炉，趁热吃呀。"
            enter("消息文字", text)
            if (name.isNotEmpty()) {
                tap("记下")
                await(text)
                shot("chat-guest", text)
            }
            tap("插入日记")
            check(inserted.getAndSet(null) == Insertion(listOf(ChatLine(false, text, null)), name, "面包店", emptyList()))
            checkPeople()
        }

        val source = open(original)
        shot("chat-preset-edit", "存为常用群聊")
        tap("存为常用群聊")
        tap("保存常用群聊")
        await("已存为常用群聊")
        check(source.snapshot() == original && inserted.get() == null) { "Saving a group changed the conversation" }
        val stored = prefs.all.values.single() as String
        val groupData = checkNotNull(SavedChatGroup.parse(stored))
        check(groupData.missing(setOf("walk-b","other-id")) == listOf(friends.first()))
        val missing = groupData.freshMembers(setOf("walk-b","other-id"))
        check(missing[0].id.startsWith("guest:") && missing[0].name==friends.first().name)
        check(missing[1]==friends[1] && missing[2].id.startsWith("guest:") && missing[2].id!=missing[0].id)
        check(guest.id !in stored && original.input !in stored && original.lines.none { it.text in stored }) {
            "Group shortcut contains the original guest ID or conversation text"
        }
        checkPeople()

        val target = open()
        tap("常用群聊")
        shot("chat-preset-list", group)
        tap(group)
        await("消息文字")
        val reused = target.snapshot()
        check(reused.name == group && reused.scene == original.scene)
        check(reused.members.size == 3 && reused.members.take(2) == friends)
        val temporary = reused.members.last()
        check(temporary.name == guest.name && temporary.id.startsWith("guest:") && temporary.id != guest.id)
        check(temporary.id !in stored && reused.speaker == friends.first().id && !reused.mine)
        check(reused.lines.isEmpty() && reused.input.isEmpty() && reused.hints.empty)
        check(written.get()==null) { "An untouched preset should not create a draft" }
        checkPeople()
        shot("chat-preset-reuse", "群聊名称")

        val writing = open()
        tap("常用群聊");tap(group)
        await("消息文字")
        val pending=writing.snapshot().copy(input="明天还一起散步吗？")
        enter("消息文字", "明天还一起散步吗？")
        awaitWritten(pending)
        tap("选择或新建对话人物")
        tap("关联发言人「阿禾」")
        enter("搜索人物或输入称呼","小禾")
        tap("群内称呼改为「小禾」")
        tap("完成选择")
        val renamedDraft=pending.copy(members=listOf(friends.first().copy(name="小禾"))+pending.members.drop(1))
        awaitWritten(renamedDraft)
        check(writing.snapshot()==renamedDraft && prefs.all.values.single()==stored)
        checkPeople()

        open()
        tap("常用群聊")
        tap("移除常用群聊「$group」")
        tap("移除")
        await("手动输入")
        check(prefs.all.isEmpty())
        open()
        await("手动输入")
        uiAutomation.clearCache()
        val root = checkNotNull(uiAutomation.rootInActiveWindow)
        check(find(root, "常用群聊") == null && find(root, group) == null)
        check(source.snapshot() == original && target.snapshot() == reused && inserted.get() == null)
        checkPeople()
    } finally {
        show {}
        scope.cancel()
        db.close()
        check(prefs.edit().clear().commit())
    }
}
