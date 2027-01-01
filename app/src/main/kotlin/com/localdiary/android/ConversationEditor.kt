package com.localdiary.android

import androidx.compose.ui.draw.rotate
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import kotlinx.coroutines.launch
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.localdiary.android.data.LocalPhotos

@Composable
internal fun ChatBubble(line: ChatLine, labels:Map<String,String>,edit: (() -> Unit)?) {
    BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = if (line.mine) Alignment.CenterEnd else Alignment.CenterStart) {
        val color = if (line.mine) Color(0xFFDFEAD9) else Color(0xFFEEEAE4)
        val limit=maxWidth*.83f
        Column(horizontalAlignment=if(line.mine)Alignment.End else Alignment.Start){
        val open=LocalShortcuts.current?.person
        val person=line.author?.id?.takeUnless{it.startsWith("guest:")}
        val label=line.displaySpeaker(labels)
        if(labels.size>1 && !line.mine)Text(label,Modifier.then(
            if(open!=null && person!=null && LocalReadingKey.current!=null)Modifier.clickable{open(person)} else Modifier
        ).padding(start=6.dp,bottom=3.dp),
            style=MaterialTheme.typography.labelSmall,color=SecondaryInk)
        Text(line.text,Modifier.widthIn(max=limit)
            .clip(RoundedCornerShape(13.dp)).background(color).then(if (edit == null) Modifier else Modifier.clickable(onClickLabel="编辑这句话",onClick=edit))
            .semantics { contentDescription = label + "：" + line.text }
            .padding(horizontal=13.dp,vertical=9.dp),color=Ink,fontFamily=journalSerif,style=MaterialTheme.typography.bodyMedium)
        }
    }
}

// The conversation owns the names used at the time. Look up present-day
// profiles strictly by ID, so a later namesake cannot inherit the link.
@Composable
private fun ConversationPeople(members:List<ChatMember>, close:()->Unit, open:(String)->Unit) {
    val people=rememberPeopleSnapshot()
    val profiles=remember(people) { people?.associateBy { it.id } }
    val searchable=members.size>4
    val labels=remember(members){members.speakerLabels()}
    var query by remember { mutableStateOf("") }
    val term=query.trim()
    val shown=remember(members,profiles,term) {
        members.filter { it.matchesChatSearch(term,profiles) }
    }
    JournalFormSheet("对话人物",close,actions={},fullPage=searchable || journalWindowSize().height<500.dp) {
        if(searchable) {
            val focus=LocalFocusManager.current
            CompositionLocalProvider(androidx.compose.runtime.saveable.LocalSaveableStateRegistry provides null) {
                JournalSearch(query,{query=it},"群昵称、姓名或别名",horizontalPadding=0.dp,
                    autoFocus=false,onSearch={focus.clearFocus()})
            }
        }
        if(profiles==null) PeopleLoading()
        else LazyColumn(Modifier.weight(1f,fill=false),state=key(term){rememberLazyListState()}) {
            if(shown.isEmpty()) item { QuietText("这段对话里没找到这个人") }
            itemsIndexed(shown,key={_,member -> member.id}) { index,member ->
                val profile=profiles[member.id]
                val detail=if(profile==null) "人物已移除" else profile.name.takeIf{it!=member.name}
                Row(Modifier.fillMaxWidth().clip(journalFieldShape)
                    .clickable(enabled=profile!=null,role=Role.Button) { close();open(member.id) }
                    .padding(horizontal=8.dp,vertical=11.dp),
                    horizontalArrangement=Arrangement.spacedBy(14.dp),verticalAlignment=Alignment.CenterVertically) {
                    if(profile==null) JournalIcon(JournalIcons.Person,null,Modifier.size(44.dp))
                    else MochiAvatar(AvatarLook.decode(profile.avatar),Modifier.size(44.dp))
                    Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)) {
                        Text(labels.getValue(member.id),style=MaterialTheme.typography.bodyLarge,
                            maxLines=2,overflow=TextOverflow.Ellipsis,color=if(profile!=null) Ink else SecondaryInk)
                        if(detail!=null) Text(detail,style=MaterialTheme.typography.bodySmall,
                            maxLines=2,overflow=TextOverflow.Ellipsis,color=SecondaryInk)
                    }
                    if(profile!=null) JournalIcon(JournalIcons.Forward,null,Modifier.size(16.dp),tint=SecondaryInk)
                }
                if(index<shown.lastIndex) HorizontalDivider(Modifier.padding(start=66.dp,end=8.dp),
                    thickness=androidx.compose.ui.unit.Dp.Hairline,color=Hairline)
            }
        }
    }
}

@Composable
internal fun DiaryConversation(chat: DiaryPiece.Conversation, search: SearchFocus? = null, move: (() -> Unit)? = null,
                               remove: (() -> Unit)? = null, edit: (() -> Unit)? = null) {
    val actions=LocalShortcuts.current
    val reading=LocalReadingKey.current!=null && actions!=null
    val linked=if(reading)chat.members.filterNot{it.id.startsWith("guest:")} else emptyList()
    val labels=remember(chat.members){chat.members.speakerLabels()}
    var selectMember by remember(chat.id) {mutableStateOf(false)}
    if(selectMember && linked.isNotEmpty()) ConversationPeople(linked,{selectMember=false}) { id ->
        actions?.person?.invoke(id)
    }
    var menu by remember(chat.id) { mutableStateOf(false) }
    var removing by rememberSaveable(chat.id) { mutableStateOf(false) }
    if (removing && remove != null) RemoveConversationPrompt({ removing = false }, remove)
    val gesture=if(move==null) Modifier.bookmarkOnHold(chat=chat.id)
        else Modifier.journalHold("对话选项",chat.id) { menu=true }
    Column(Modifier.fillMaxWidth().then(gesture).clip(RoundedCornerShape(20.dp)).background(CardPaper).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (chat.partnerName.isNotBlank() || move != null) Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            if (chat.partnerName.isNotBlank()) {
                Text(chat.partnerName, Modifier.padding(horizontal = if (move != null) 48.dp else 0.dp)
                    .then(when{
                        edit!=null -> Modifier.clickable(onClickLabel = "编辑对话", onClick = edit)
                        linked.isNotEmpty() -> Modifier.clickable(onClickLabel="查看对话人物"){
                            if(linked.size==1)actions?.person?.invoke(linked.single().id) else selectMember=true
                        }
                        else -> Modifier
                    }).padding(6.dp),
                    maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
            }
            if (move != null) Box(Modifier.align(Alignment.CenterEnd)) {
                IconButton({ menu = true }) { JournalIcon(JournalIcons.More, "对话选项", Modifier.size(19.dp), tint = SecondaryInk) }
                JournalActionMenu(menu, { menu = false }) {
                    if(edit!=null) JournalMenuOption("编辑对话",icon=JournalIcons.Conversation) { menu=false;edit() }
                    JournalMenuOption("移到光标处",icon=JournalIcons.MoveToCursor) { menu = false; move() }
                    if (remove != null) JournalMenuOption("移除对话", destructive = true, icon = JournalIcons.Trash) {
                        menu = false
                        removing = true
                    }
                }
            }
        }
        if (chat.scene.isNotBlank()) {
            Text(chat.scene, Modifier.align(Alignment.CenterHorizontally)
                .then(if (edit == null) Modifier else Modifier.clickable(onClickLabel = "编辑对话场景", onClick = edit)).padding(horizontal = 8.dp, vertical = 4.dp),
                color = SecondaryInk, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
        }
        val scroll = androidx.compose.foundation.lazy.rememberLazyListState(initialFirstVisibleItemIndex = (search?.message ?: 0).coerceAtLeast(0))
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 280.dp)
            .semantics { contentDescription = "日记中的聊天记录" }, state = scroll,
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(chat.messages.size) { index -> ChatBubble(chat.messages[index],labels, edit) }
        }
    }
}

@Composable
private fun ConversationWindow(dismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Dialog(onDismissRequest = dismiss, properties = DialogProperties(
        usePlatformDefaultWidth = false, decorFitsSystemWindows = false, dismissOnClickOutside = false
    )) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        DisposableEffect(window) {
            val previousDim = window?.attributes?.dimAmount
            window?.setDimAmount(.18f)
            if(window!=null) androidx.core.view.WindowCompat.getInsetsController(window,window.decorView).isAppearanceLightStatusBars=true
            onDispose { if (previousDim != null) window.setDimAmount(previousDim) }
        }
        BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding().imePadding()
            .padding(horizontal = 16.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
            // Keep space for the conversation even with a docked keyboard or a short window.
            val height = minOf(maxHeight,520.dp)
            Surface(Modifier.widthIn(max = 480.dp).fillMaxWidth().height(height),
                shape = RoundedCornerShape(26.dp), color = CardPaper, shadowElevation = 6.dp) {
                FeatureGuideHost {
                    FeatureTip(Tip.Chat)
                    Column(Modifier.fillMaxSize(), content = content)
                }
            }
        }
    }
}

internal const val NEW_CONVERSATION = "new-chat"
internal data class ChatContinuation(val slot: String, val name: String, val excerpt: String)

@Composable internal fun ScreenshotOrderActions(short:Boolean,add:()->Unit,start:()->Unit) {
    if(short) IconButton(add) { JournalIcon(JournalIcons.Plus,"添加截图",Modifier.size(20.dp)) }
    ConfirmAction("开始识别",onClick=start)
}

@Composable internal fun ColumnScope.ScreenshotOrderList(photos:LocalPhotos,edit:ConversationSession,
    short:Boolean,add:()->Unit,inspect:(String)->Unit) {
    val ordering=edit.ordering
    val failed=edit.failedIndex
    val orderState=rememberLazyListState(initialFirstVisibleItemIndex=failed.coerceAtLeast(0))
    LazyColumn(Modifier.fillMaxWidth().weight(1f,fill=short).then(
        if(short)Modifier else Modifier.heightIn(max=350.dp)),state=orderState) {
        itemsIndexed(ordering,key={_,uri->uri}){index,uri->
            val problem=index==failed
            Column(Modifier.fillMaxWidth().padding(vertical=5.dp)){
                BoxWithConstraints(Modifier.fillMaxWidth()){
                    val narrow=maxWidth<240.dp
                    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                        Box(Modifier.weight(1f),contentAlignment=Alignment.CenterStart){
                            Row(verticalAlignment=Alignment.CenterVertically) {
                                if(!narrow)Text((index+1).toString(), Modifier.width(30.dp)
                                    .background(if (problem) DateWash else Color.Transparent, CircleShape)
                                    .padding(vertical=5.dp), textAlign=TextAlign.Center,
                                    color=if(problem) DateAccent else SecondaryInk, style=MaterialTheme.typography.labelLarge)
                                PhotoThumbnail(photos,uri,Modifier.padding(start=if(narrow)0.dp else 6.dp)
                                    .size(60.dp,78.dp).clip(RoundedCornerShape(9.dp)).clickable{inspect(uri)}
                                    .semantics { contentDescription = "放大第" + (index + 1) + "张截图" })
                            }
                            if(narrow)Text((index+1).toString(),Modifier.align(Alignment.TopStart)
                                .background(Ink,CircleShape).padding(horizontal=6.dp),color=CardPaper,
                                style=MaterialTheme.typography.labelSmall)
                        }
                        fun shift(to:Int){
                            if(to in ordering.indices && ordering.getOrNull(index)==uri)
                                edit.arrange(ArrayList(ordering).apply{this.add(to,removeAt(index))})
                        }
                        IconButton({shift(index-1)},enabled=index>0){JournalIcon(JournalIcons.Chevron,"上移",Modifier.size(18.dp).rotate(180f))}
                        IconButton({shift(index+1)},enabled=index<ordering.lastIndex){JournalIcon(JournalIcons.Chevron,"下移",Modifier.size(18.dp))}
                        IconButton({edit.arrange(ordering-uri)}){JournalIcon(JournalIcons.Close,"移除截图",Modifier.size(18.dp))}
                    }
                }
                // The warning scrolls with the affected picture, even after reordering.
                if(problem)QuietText(edit.error)
            }
        }
    }
    if(!short)TextButton(add,Modifier.align(Alignment.CenterHorizontally),
        colors=ButtonDefaults.textButtonColors(contentColor=DateAccent)) {
        JournalIcon(JournalIcons.Plus,null,Modifier.size(17.dp),tint=DateAccent)
        Spacer(Modifier.width(4.dp))
        Text("添加截图")
    }
}

@Composable
internal fun ContinueChatMenu(drafts: DiaryDrafts, record: String, exit: () -> Unit, pick: (String) -> Unit) {
    val choices = remember(drafts, record) { drafts.conversationChoices(record) }
    if (choices.all { it.slot == NEW_CONVERSATION }) {
        LaunchedEffect(record) { pick(NEW_CONVERSATION) }
        return
    }
    JournalFormSheet("继续对话", exit, actions = {}) {
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (choices.none { it.slot == NEW_CONVERSATION }) item {
                JournalChoiceRow("新建对话", icon = JournalIcons.ComposeNew) { pick(NEW_CONVERSATION) }
            }
            itemsIndexed(choices) { _, option ->
                JournalChoiceRow(option.name, option.excerpt, JournalIcons.Conversation) { pick(option.slot) }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ConversationEditor(existing: DiaryPiece.Conversation?, photos: LocalPhotos, restored: ChatDraft?,
                                onDraft: (ChatDraft?) -> Unit, dismiss: () -> Unit,
                                initialHints:ChatHints=ChatHints(),stageHints:(ChatHints)->Unit={},
                                session: ConversationSession? = null,
                                insertLabel: String = "插入日记",
                                save: (List<ChatLine>, String, String,List<ChatMember>) -> Unit) {
    val localScope = rememberCoroutineScope()
    val edit = session ?: remember { ConversationSession(localScope, existing, restored, initialHints) }
    var hints by edit.hints
    val scene by edit.scene
    val partnerName by edit.name
    val messages by edit.lines
    val mine by edit.mine
    val members by edit.members
    val speaker by edit.speaker
    val draft by edit.input
    val pending = edit.pending
    val ordering = edit.ordering
    val progress = edit.progress
    val error = edit.error
    var choosingMethod by edit.choosingMethod
    fun persistChat() {
        val changed = partnerName != existing?.partnerName.orEmpty() || scene != existing?.scene.orEmpty() ||
            messages != existing?.messages.orEmpty() || members!=existing?.members.orEmpty() || draft.isNotEmpty() ||
            hints != initialHints
        edit.persist(if (changed) ChatDraft(partnerName, scene, messages, draft, mine, members, speaker, hints) else null, onDraft)
    }
    LaunchedEffect(partnerName, scene, messages, draft, mine, members, speaker, hints) { persistChat() }
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_PAUSE) { persistChat() }
    fun closeChat() { persistChat(); dismiss() }
    val assets = androidx.compose.ui.platform.LocalContext.current.applicationContext.assets
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        val refs = uris.map { it.toString() }.distinct()
        if (refs.isNotEmpty()) {
            if (refs.size == 1 && edit.ordering.isEmpty()) edit.read(refs, photos, assets)
            else edit.arrange(edit.ordering + refs)
        }
    }
    edit.review?.let { review ->
        ScreenshotReview(review.scan, close = edit::cancelScan, state = review, stage = { hints = it }) { assigned ->
            edit.accept(assigned)
            persistChat()
        }
        return
    }
    if(ordering.isNotEmpty()) {
        var inspect by rememberSaveable { mutableStateOf<String?>(null) }
        val short=journalWindowSize().height<400.dp
        fun addScreenshots(){picker.launch("image/*")}
        JournalFormSheet("按聊天顺序排列", edit::cancelScan, {
            ScreenshotOrderActions(short,::addScreenshots){edit.read(ordering,photos,assets)}
        },fullPage=short){
            ScreenshotOrderList(photos,edit,short,::addScreenshots){inspect=it}
        }
        inspect?.takeIf { it in ordering }?.let { ref ->
            PhotoViewer(photos, ref, ordering, allowCompare = false) { inspect = null }
        }
        return
    }
    if (choosingMethod) {
        val groups=rememberChatGroups()
        var pickingGroup by rememberSaveable { mutableStateOf(false) }
        if(pickingGroup && groups.isNotEmpty() && pending.isEmpty()) {
            PickChatGroup(groups,{pickingGroup=false}) { group,roster ->
                edit.startGroup(group,roster)
                persistChat()
            }
            return
        }
        JournalFormSheet("插入对话", dismiss, actions = {}, showCloseButton = false) {
            if (pending.isNotEmpty()) {
                Row(Modifier.heightIn(min = 56.dp).padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(12.dp))
                    Text("正在识别聊天截图  "+progress+" / "+pending.size)
                }
            } else Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement=Arrangement.spacedBy(12.dp)) {
                if (error.isNotEmpty()) Text(error, style = MaterialTheme.typography.bodySmall, color = SecondaryInk)
                ConversationMethod("手动输入", JournalIcons.Pencil) { choosingMethod = false }
                if(groups.isNotEmpty()) ConversationMethod("常用群聊",JournalIcons.ChatGroup) { pickingGroup=true }
                ConversationMethod("识别聊天截图", JournalIcons.Photo) { picker.launch("image/*") }
            }
        }
        return
    }
    ConversationWindow(::closeChat) {
        ConversationPage(edit, photos, existing, ::closeChat, stageHints, insertLabel, save)
    }
}

@Composable
internal fun RemoveConversationPrompt(cancel: () -> Unit, remove: () -> Unit) {
    JournalPrompt(cancel, title = { Text("移除整段对话？") },
        dismissButton = { TextButton(cancel) { Text("取消") } },
        confirmButton = { DeleteAction("确认移除") { cancel(); remove() } })
}

@Composable
internal fun ConversationPage(edit: ConversationSession, photos: LocalPhotos, existing: DiaryPiece.Conversation?,
                             closeChat: () -> Unit, stageHints: (ChatHints) -> Unit,
                             insertLabel: String = "插入日记",
                             save: (List<ChatLine>, String, String, List<ChatMember>) -> Unit) {
    var hints by edit.hints
    var scene by edit.scene
    var partnerName by edit.name
    var messages by edit.lines
    var editing by edit.editing
    var mine by edit.mine
    var members by edit.members
    var speaker by edit.speaker
    var draft by edit.input
    val originals by edit.originals
    var showOriginal by rememberSaveable { mutableStateOf(false) }
    var removing by rememberSaveable(existing?.id) { mutableStateOf(false) }
    if (removing && existing != null) RemoveConversationPrompt({ removing = false }) {
        stageHints(ChatHints())
        save(emptyList(), "", "", emptyList())
    }
    // A keyboard Send can arrive in the same frame as a tap on the speaker strip.
    fun activeMember() = if (mine) null else members.find { it.id == speaker } ?: members.firstOrNull()
    fun message(value: String) = ChatLine(mine, value.trim(), activeMember())
    val current = activeMember()
    val labels=remember(members){members.speakerLabels()}
    // After process loss a blank edited line must remain reachable: it blocks confirmation.
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = editing ?:
        if(draft.isNotBlank()) messages.lastIndex.coerceAtLeast(0) else 0)
    val scope = rememberCoroutineScope()
    val ready = messages.none { it.text.isBlank() }
    val removed = edit.removed
    val accessibility = androidx.compose.ui.platform.LocalAccessibilityManager.current
    if (removed != null) LaunchedEffect(removed) {
        val timeout = accessibility?.calculateRecommendedTimeoutMillis(8000L,
            containsIcons = true, containsText = true, containsControls = true) ?: 8000L
        kotlinx.coroutines.delay(timeout)
        edit.finishRemoval(removed)
    }
    fun addLine() {
        if (draft.isBlank() || !ready) return
        edit.finishRemoval()
        val index = messages.size
        messages = ArrayList(messages + message(draft))
        draft = ""
        editing = null
        scope.launch { listState.animateScrollToItem(index) }
    }
    fun change(index: Int, update: (ChatLine) -> ChatLine) {
        val latest = messages.getOrNull(index) ?: return
        messages = ArrayList(messages).apply { set(index, update(latest)) }
    }

    var pickingPerson by rememberSaveable { mutableStateOf(false) }
    var savingGroup by rememberSaveable { mutableStateOf(false) }
    val groups=if(members.size>=2)rememberChatGroups() else emptyMap()
    val groupTitle=partnerName.trim().ifBlank { members.defaultChatTitle() }
    val savedGroup=remember(groups,groupTitle,scene,members) {
        val currentGroup=SavedChatGroup(groupTitle,scene.trim(),members).normalized()
        groups.entries.firstOrNull { it.value==currentGroup }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val scale = LocalDensity.current.fontScale
        val compact = maxHeight < 320.dp || (scale > 1.3f && maxHeight < 410.dp)
        val inline = compact && (maxWidth >= 384.dp || maxHeight < 184.dp)
        val maxLines = when {
            compact -> 1
            scale > 1.3f || maxHeight < 420.dp -> 2
            else -> 4
        }
        val headerScroll = rememberScrollState()
        var typing by remember { mutableStateOf(false) }
        val inputFocus = remember { FocusRequester() }
        var resumeTyping by rememberSaveable { mutableStateOf(false) }
        val focus = LocalFocusManager.current
        fun choosePeople() {
            resumeTyping = typing
            focus.clearFocus()
            pickingPerson = true
        }
        val windowFocused = androidx.compose.ui.platform.LocalWindowInfo.current.isWindowFocused
        LaunchedEffect(pickingPerson, savingGroup, windowFocused, resumeTyping) {
            if (resumeTyping && !pickingPerson && !savingGroup && windowFocused) {
                inputFocus.requestFocus()
                resumeTyping = false
            }
        }
        LaunchedEffect(typing, editing, headerScroll.maxValue) {
            if ((typing || editing != null) && headerScroll.maxValue != Int.MAX_VALUE)
                headerScroll.scrollTo(headerScroll.maxValue)
        }
        if(savingGroup && members.size>=2) {
            if(savedGroup==null) SaveChatGroup(groupTitle,scene,members) { savingGroup=false }
            else RemoveChatGroup(savedGroup.key,savedGroup.value) { savingGroup=false }
        }
        if (pickingPerson) {
            // Treat an unsent line like the rest of its speaker's messages when relinking.
            val used=messages.mapNotNullTo(mutableSetOf()){it.author?.id}
            if (draft.isNotBlank()) current?.let { used.add(it.id) }
            val needsAuthor=messages.any{!it.mine && it.author==null} ||
                (draft.isNotBlank() && !mine && members.isEmpty())
            ChatPersonPicker(members,used,if(members.isEmpty())partnerName else "",{pickingPerson=false},
                needsAuthor=needsAuthor) { people,replaced,unassigned ->
                edit.finishRemoval()
                val keptGuest=members.isEmpty() && unassigned?.id?.startsWith("guest:")==true &&
                    unassigned.name==partnerName.trim()
                val automatic=keptGuest || partnerName.isBlank() || partnerName==members.defaultChatTitle() ||
                    partnerName==members.joinToString("、"){it.name}
                if(automatic || people.size==1)
                    partnerName=people.defaultChatTitle()
                messages=ArrayList(messages.map{line->
                    val old=line.author
                    when {
                        line.mine -> line
                        old==null -> line.copy(author=unassigned)
                        else -> line.copy(author=people.find{it.id==(replaced[old.id] ?: old.id)} ?: old)
                    }
                })
                val prior=current?.id ?: speaker
                members=ArrayList(people)
                hints=hints.only(people.map{it.id}.toSet())
                speaker=replaced[prior] ?: prior
                if(people.none{it.id==speaker})speaker=unassigned?.id ?: people.firstOrNull()?.id.orEmpty()
            }
        }
        val sceneFocus = remember { FocusRequester() }
        val hasContent = messages.isNotEmpty() || draft.isNotBlank()
        Column(Modifier.fillMaxSize()) {
            ChatTranscript(headerScroll, header = {
                CenteredBar(Modifier.background(Paper).padding(horizontal=6.dp,vertical=4.dp),shortTitle=true,leading={
                    IconButton(closeChat) { JournalIcon(JournalIcons.Close, "关闭对话", Modifier.size(18.dp)) }
                    IconButton(::choosePeople,modifier=Modifier.size(36.dp)) {
                        JournalIcon(JournalIcons.Person,"选择或新建对话人物",Modifier.size(19.dp))
                    }
                },trailing={
                    val groupAction = {
                        resumeTyping=typing
                        focus.clearFocus()
                        savingGroup=true
                    }
                    val groupIcon = if(savedGroup!=null) JournalIcons.Bookmark else JournalIcons.BookmarkOutline
                    val groupLabel = if(savedGroup!=null) "已存为常用群聊" else "存为常用群聊"
                    if (existing != null && members.size >= 2) {
                        var options by remember { mutableStateOf(false) }
                        Box {
                            IconButton({ options = true },Modifier.size(40.dp)) {
                                JournalIcon(JournalIcons.More,"对话选项",Modifier.size(20.dp))
                            }
                            JournalActionMenu(options,{ options = false }) {
                                JournalMenuOption(groupLabel,icon=groupIcon) { options = false; groupAction() }
                                JournalMenuOption("移除对话", destructive=true, icon=JournalIcons.Trash) {
                                    options = false; removing = true
                                }
                            }
                        }
                    } else if (existing != null) {
                        IconButton({ removing = true },Modifier.size(40.dp)) {
                            JournalIcon(JournalIcons.Trash,"移除对话",Modifier.size(18.dp),tint=SecondaryInk)
                        }
                    } else if (members.size >= 2) IconButton(groupAction, Modifier.size(40.dp)) {
                        JournalIcon(groupIcon,groupLabel,Modifier.size(20.dp))
                    }
                    originals.firstOrNull()?.let { ref ->
                        IconButton({ showOriginal = true }, Modifier.semantics { contentDescription = "查看原图" }) {
                            PhotoThumbnail(photos, ref, Modifier.size(30.dp).clip(RoundedCornerShape(8.dp)))
                        }
                    }
                    ConfirmAction(if (existing == null) insertLabel else "保存修改", enabled = ready && hasContent) {
                        val lines = messages.map { it.copy(text = it.text.trim()) }
                        val output=if (draft.isBlank()) lines else lines + message(draft)
                        stageHints(hints.only(output.mapNotNull{it.author?.id}.toSet()))
                        save(output, partnerName.trim().ifBlank{members.defaultChatTitle()}, scene.trim(),members)
                    }
                }) {
                    // Leave a real gutter between the text fields and both icon targets.
                    // A 36dp icon can land on an odd pixel at fractional densities.
                    Column(Modifier.fillMaxWidth().padding(horizontal = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        if(members.size==1) Row(Modifier.heightIn(min=36.dp).clip(CircleShape).clickable(onClick=::choosePeople).padding(horizontal=8.dp),
                            verticalAlignment=Alignment.CenterVertically) {
                            Text(partnerName,Modifier.weight(1f,fill=false),maxLines=1,overflow=TextOverflow.Ellipsis,style=MaterialTheme.typography.titleMedium)
                            MenuChevron()
                        } else ConversationHeaderField(partnerName, { partnerName = it }, if(members.size>1)"群聊名称" else "称呼（选填）", if(members.size>1)"群聊名称" else "对方的称呼",
                            MaterialTheme.typography.titleMedium, Ink, imeAction = ImeAction.Next,
                            keyboardActions = KeyboardActions(onNext = { sceneFocus.requestFocus() }))
                        ConversationHeaderField(scene, { scene = it }, "地点 / 场合 / App", "对话场景",
                            MaterialTheme.typography.bodySmall, SecondaryInk, modifier = Modifier.focusRequester(sceneFocus),
                            imeAction = ImeAction.Done, keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }))
                    }
                }
                HorizontalDivider(color = Hairline, thickness = androidx.compose.ui.unit.Dp.Hairline)
            }) {
                ReorderTranscript(edit,listState,ready,labels) { dragged ->
                LazyColumn(Modifier.fillMaxSize().semantics { contentDescription = "聊天记录" }, state = listState,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = if(compact) 5.dp else 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if(!hasContent && removed == null) item {
                        Box(Modifier.fillParentMaxSize(),contentAlignment=Alignment.Center) {
                            LittleConversation()
                        }
                    }
                    items(messages.size + if (removed == null) 0 else 1) { slot ->
                        if (removed != null && slot == removed.index) {
                            Box(Modifier.fillMaxWidth(), contentAlignment = if (removed.message.mine) Alignment.CenterEnd else Alignment.CenterStart) {
                                TextButton({ edit.finishRemoval(removed, restore = true) },
                                    colors = ButtonDefaults.textButtonColors(contentColor=DateAccent, containerColor=QuietSurface)) {
                                    JournalIcon(JournalIcons.Undo, null, Modifier.size(17.dp), tint=DateAccent)
                                    Spacer(Modifier.width(5.dp))
                                    Text("撤销删除")
                                }
                            }
                            return@items
                        }
                        val index = if (removed != null && slot > removed.index) slot - 1 else slot
                        val line = messages.getOrNull(index) ?: return@items
                        if (editing != index) {
                            Box(Modifier.alpha(if(dragged==index) .24f else 1f)) {
                                ChatBubble(line,labels) { if (ready) { edit.finishRemoval(); editing = index } }
                            }
                        } else {
                            val requester = remember { FocusRequester() }
                            val alignment = if (line.mine) Alignment.End else Alignment.Start
                            Column(Modifier.fillMaxWidth(), horizontalAlignment = alignment) {
                                val color = if (line.mine) Color(0xFFDFEAD9) else Color(0xFFEEEAE4)
                                RecordInput(line.text, { next -> change(index) { it.copy(text = next) } }, "编辑这句话",
                                    Modifier.fillMaxWidth(.83f).background(color,RoundedCornerShape(13.dp))
                                        .padding(horizontal = 13.dp, vertical = 9.dp).focusRequester(requester),
                                    contentFont = journalSerif, maxLines = 5)
                                if(members.size>1) SpeakerBar(members,labels,line.mine,line.author,Modifier.fillMaxWidth(),CardPaper){who->
                                    change(index) { it.copy(mine=who==null,author=who) }
                                }
                                Row(Modifier.horizontalScroll(rememberScrollState()),verticalAlignment = Alignment.CenterVertically) {
                                    if(members.size<=1)TextButton({ change(index) { it.copy(mine = !it.mine,author=if(it.mine)members.firstOrNull() else null) } }) {
                                        Text(if (line.mine) "改为对方" else "改为我")
                                    }
                                    ChatLineActions(ready,index==0,index==messages.lastIndex,
                                        insert={after ->
                                            edit.insertLine(index,after)?.let { target ->
                                                scope.launch { listState.scrollToItem(target) }
                                            }
                                        },move={step ->
                                            if(edit.moveLine(index,index+step))scope.launch { listState.scrollToItem(index+step) }
                                        })
                                    DeleteAction("删除这句") {
                                        edit.removeLine(index)
                                        focus.clearFocus()
                                    }
                                    IconButton({ editing = null; focus.clearFocus() }, enabled = line.text.isNotBlank()) {
                                        JournalIcon(JournalIcons.Check,"收起",Modifier.size(20.dp))
                                    }
                                }
                            }
                            LaunchedEffect(index) { requester.requestFocus() }
                        }
                    }
                }
                }
            }
            ConversationComposer(
                text = draft, onText = { draft = it }, mine = mine, onSpeaker = { mine = it },
                ready = ready, record = ::addLine,members=members,labels=labels,current=current,otherName=partnerName.trim(),
                inline = inline, maxLines = maxLines, inputFocus = inputFocus, onFocus = { typing = it },
                pick={who->mine=who==null;speaker=who?.id.orEmpty()}
            )
        }
    }
    if (showOriginal) originals.firstOrNull()?.let { PhotoViewer(photos,it,originals,allowCompare=false) { showOriginal=false } }
}

// Keep the normal title fixed. When the keyboard leaves less than one bubble of
// space, let the title scroll away without remounting either editable field.
@Composable
private fun ColumnScope.ChatTranscript(scroll: androidx.compose.foundation.ScrollState,
    header: @Composable ColumnScope.() -> Unit, messages: @Composable () -> Unit) {
    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
        val viewport = constraints.maxHeight
        Layout(modifier = Modifier.fillMaxWidth().verticalScroll(scroll), content = {
            Column(content = header)
            Box { messages() }
        }) { children, bounds ->
            val top = children.first().measure(bounds.copy(minHeight = 0))
            val height = (viewport - top.height).coerceAtLeast(76.dp.roundToPx())
            val list = children.last().measure(bounds.copy(minHeight = height, maxHeight = height))
            layout(bounds.maxWidth, top.height + list.height) {
                top.placeRelative(0, 0)
                list.placeRelative(0, top.height)
            }
        }
    }
}

@Composable
private fun ConversationHeaderField(value: String, onValue: (String) -> Unit, placeholder: String,
    description: String, style: androidx.compose.ui.text.TextStyle, color: Color, modifier: Modifier = Modifier,
    imeAction: ImeAction, keyboardActions: KeyboardActions) {
    var focused by remember { mutableStateOf(false) }
    BasicTextField(value, { onValue(it.lineSequence().joinToString(" ")) }, singleLine = true,
        modifier = modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused }
            .semantics { contentDescription = description },
        textStyle = style.copy(color = color, textAlign = TextAlign.Center), cursorBrush = SolidColor(Ink),
        keyboardOptions = KeyboardOptions(imeAction = imeAction), keyboardActions = keyboardActions,
        decorationBox = { field ->
            Box(Modifier.fillMaxWidth().heightIn(min = 36.dp), contentAlignment = Alignment.Center) {
                if (value.isEmpty() && !focused) Text(placeholder, style = style, color = SecondaryInk,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                field()
            }
        })
}

@Composable
private fun ConversationMethod(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, select: () -> Unit) {
    JournalChoiceRow(label,icon=icon,onClick=select)
}

@Composable
private fun SpeakerBar(members:List<ChatMember>,labels:Map<String,String>,mine:Boolean,current:ChatMember?,
                       modifier:Modifier,surface:Color,pick:(ChatMember?)->Unit) {
    BoxWithConstraints(modifier) {
        // Leave room for at least one name. In a very narrow split window
        // scroll both roles together rather than hiding the other person.
        val pinSelf = maxWidth >= 104.dp
        val scroll = rememberScrollState()
        val anchor = remember { BringIntoViewRequester() }
        var lastOther by rememberSaveable { mutableStateOf(current?.id) }
        val anchorId = when {
            !mine -> current?.id
            !pinSelf -> null
            else -> members.find { it.id == lastOther }?.id ?: members.lastOrNull()?.id
        }
        @Composable
        fun chip(who:ChatMember?, limit:Dp) {
            val selected=if(who==null)mine else !mine && current?.id==who.id
            val label=who?.let { labels.getValue(it.id) } ?: "我"
            Box(Modifier.widthIn(max=limit)
                .then(if(who?.id==anchorId) Modifier.bringIntoViewRequester(anchor) else Modifier)
                .clip(CircleShape).background(if(selected)DateWash else QuietSurface)
                .selectable(selected,role=Role.RadioButton,onClick={pick(who)})
                .sizeIn(minWidth=40.dp,minHeight=38.dp)
                .padding(horizontal=11.dp,vertical=7.dp), contentAlignment=Alignment.Center) {
                Text(label,style=MaterialTheme.typography.labelMedium,color=if(selected)DateAccent else SecondaryInk,
                    maxLines=1,softWrap=false,overflow=TextOverflow.MiddleEllipsis)
            }
        }
        Row(Modifier.selectableGroup(),
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)) {
            BoxWithConstraints(Modifier.weight(1f,fill=false)) {
                val limit = minOf(126.dp, maxWidth)
                // A cut-off name should look scrollable, not like a separate short nickname.
                val edges = Modifier.drawWithCache {
                    val fade = minOf(14.dp.toPx(), size.width / 5)
                    val clear = surface.copy(alpha=0f)
                    val left = Brush.horizontalGradient(listOf(surface,clear),endX=fade)
                    val right = Brush.horizontalGradient(listOf(clear,surface),startX=size.width-fade)
                    val rtl = layoutDirection == LayoutDirection.Rtl
                    onDrawWithContent {
                        drawContent()
                        if(scroll.canScrollBackward) drawRect(if(rtl) right else left)
                        if(scroll.canScrollForward) drawRect(if(rtl) left else right)
                    }
                }
                Row(edges.horizontalScroll(scroll),verticalAlignment=Alignment.CenterVertically,
                    horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                    members.forEach { chip(it,limit) }
                    if(!pinSelf) chip(null,limit)
                }
            }
            if(pinSelf) chip(null,126.dp)
        }
        // Tapping "我" keeps the last speaker in place, including across IME resizes.
        LaunchedEffect(members,anchorId,pinSelf,maxWidth,LocalDensity.current.fontScale) {
            if(!mine) lastOther=anchorId
            anchor.bringIntoView()
        }
    }
}

@Composable
private fun ConversationComposer(text: String, onText: (String) -> Unit, mine: Boolean, onSpeaker: (Boolean) -> Unit,
                                 ready: Boolean, record: () -> Unit, members: List<ChatMember>, labels:Map<String,String>, current: ChatMember?, otherName:String,
                                 inline: Boolean, maxLines: Int, inputFocus: FocusRequester,
                                 onFocus: (Boolean) -> Unit, pick: (ChatMember?) -> Unit) {
    val canRecord = ready && text.isNotBlank()
    val compact = maxLines == 1
    // Relayout the same input node when the IME opens. Swapping two composable
    // branches here discards the keyboard connection and the composing text.
    Layout(modifier=Modifier.fillMaxWidth().padding(start=10.dp,end=10.dp,bottom=if(compact) 6.dp else 10.dp)
        .background(Paper,RoundedCornerShape(22.dp)).padding(horizontal=10.dp,vertical=if(compact) 2.dp else 6.dp),
        content = {
            BasicTextField(text,onText,maxLines = maxLines,
                modifier = Modifier.fillMaxWidth().focusRequester(inputFocus).onFocusChanged { onFocus(it.isFocused) }
                    .semantics { contentDescription = "消息文字" },
                textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily=journalSerif,color=Ink),
                cursorBrush = SolidColor(Ink), keyboardOptions = KeyboardOptions(imeAction=ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { if (canRecord) record() }),
                decorationBox = { input -> Box(Modifier.fillMaxWidth().heightIn(min=48.dp)
                    .padding(horizontal=8.dp,vertical=if(compact) 4.dp else 10.dp), contentAlignment = Alignment.CenterStart) {
                    if (text.isEmpty()) Text(if (mine) "写下我的话…" else "写下${current?.let{labels[it.id]} ?: otherName.ifBlank{"对方"}}的话…",
                        style=MaterialTheme.typography.bodyLarge,fontFamily=journalSerif,color=SecondaryInk,maxLines=1,overflow=TextOverflow.Ellipsis)
                    input()
                } })
            Box(contentAlignment=Alignment.CenterStart) {
                if(members.isNotEmpty()) SpeakerBar(members,labels,mine,current,Modifier,Paper,pick)
                else Row(Modifier.horizontalScroll(rememberScrollState()).selectableGroup().background(ClayWash,RoundedCornerShape(18.dp))
                    .padding(2.dp),verticalAlignment=Alignment.CenterVertically) {
                    listOf(false,true).forEach { self ->
                        val selected = self == mine
                        Box(Modifier.clip(RoundedCornerShape(16.dp))
                            .background(if (selected) CardPaper else Color.Transparent)
                            .selectable(selected,role=Role.RadioButton,onClick={onSpeaker(self)})
                            .padding(horizontal=10.dp,vertical=6.dp),contentAlignment=Alignment.Center) {
                            Text(if (self) "我" else "对方",color=if (selected) Ink else SecondaryInk,
                                style=MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
            SendAction("记下", canRecord, onClick = record)
    }) { children, bounds ->
        val width = bounds.maxWidth
        val loose = bounds.copy(minWidth=0,minHeight=0)
        val send = children[2].measure(loose)
        val room = (width - send.width).coerceAtLeast(0)
        val strip = children[1].measure(loose.copy(maxWidth=if(inline) minOf(room / 2, 144.dp.roundToPx()) else room))
        val fieldStart = if(inline) minOf(room,strip.width+4.dp.roundToPx()) else 0
        val field = children[0].measure(loose.copy(maxWidth=if(inline) room - fieldStart else width))
        val row = maxOf(send.height, strip.height, if(inline) field.height else 0)
        val controlsTop = if(inline) 0 else field.height
        layout(width, (controlsTop + row).coerceIn(bounds.minHeight,bounds.maxHeight)) {
            field.placeRelative(fieldStart,if(inline) (row-field.height)/2 else 0)
            strip.placeRelative(0,controlsTop+(row-strip.height)/2)
            send.placeRelative(room,controlsTop+(row-send.height)/2)
        }
    }
}
