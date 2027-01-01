package com.localdiary.android

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.lazy.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.unit.dp
import androidx.room.withTransaction
import com.localdiary.android.data.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID

internal data class PersonRecord(val key: String, val type: String, val date: LocalDate, val stamp: Long, val body: String,
    val mentionText: String? = null, val chatIds:Set<String> = emptySet(), val rosterIds:Set<String> = emptySet(),
    val time: LocalTime = LocalTime.MIDNIGHT, val nextDay: Boolean = false) {
    fun matches(names: List<String>) = names.any { it.isNotBlank() && body.contains(it, ignoreCase = true) }
    fun excerpt(names: List<String>): String {
        val line = (mentionText ?: body).lineSequence().firstOrNull { s -> names.any { it.isNotBlank() && s.contains(it,true) } } ?: body
        val start = names.map { line.indexOf(it,ignoreCase=true) }.filter { it >= 0 }.minOrNull() ?: 0
        return line.drop((start - 22).coerceAtLeast(0)).trim().take(90).ifBlank { type }
    }
}

// Use the same local clock and next-day placement as the calendar, even after travelling or backdating.
internal val personRecordOrder = compareBy<PersonRecord> { it.date }.thenBy { it.nextDay }
    .thenBy { it.time }.thenBy { it.key }

internal fun personRecords(diaries: List<DiaryEntry>, moments: List<Thought>): List<PersonRecord> {
    val zone = ZoneId.systemDefault()
    return (diaries.map {
        val row = CalendarRecord.Diary(it, zone)
        PersonRecord(row.sourceKey, row.kind.label, row.day, it.createdAt, it.markdown.diaryPreview(),
            listOf(it.title, it.markdown.diaryMentionText()).filter(String::isNotBlank).joinToString("\n"),
            it.markdown.chatPersonIds(),it.markdown.chatRosterIds(),row.time,row.nextDay)
    } + moments.map {
        val row = CalendarRecord.Moment(it)
        val body = listOf(it.foodDetails.shopName, it.foodDetails.drinkName, it.readableThought())
            .filter(String::isNotBlank).joinToString(" · ")
        PersonRecord(row.sourceKey, row.kind.label, row.day, it.createdAt, body,
            if (it.isFood) listOf(body, it.foodDetails.nextOrder).joinToString("\n")
            else if (it.dialogue.isEmpty()) it.text else it.text + "\n" + it.dialogue.diaryMentionText(),
            it.dialogue.chatPersonIds(), it.dialogue.chatRosterIds(), time=row.time)
    }).sortedWith(personRecordOrder.reversed())
}

// Snapshot only what the form edits. Record links and remembered avatars can
// change independently, and may be too large for saved instance state.
private fun Person.profile() = copy(mentions=emptyList(), meetings=emptyList(), excluded=emptyList(), chatAvatars=emptyList())
private val profileSaver = Saver<Person,String>(save={ it.archiveRow().toString() }, restore={ JSONObject(it).personRow() })

private fun Person.mergeProfile(before: Person, edited: Person, conflicts: MutableList<String>): Person {
    fun <T> field(label: String, old: T, mine: T, latest: T): T {
        if (mine == old) return latest
        if (latest != old && latest != mine) conflicts += label
        return mine
    }
    val newName = field("称呼", before.name, edited.name, name)
    // Apply the user's alias additions/removals to the latest set. A nickname
    // forgotten elsewhere must not come back when an older form is saved.
    fun key(alias: String) = alias.trim().lowercase()
    val old = before.aliases.associateBy(::key)
    val live = aliases.associateBy(::key)
    val kept = edited.aliases.mapNotNull { alias ->
        val k = key(alias)
        when {
            k !in old -> alias
            k !in live -> null
            alias == old[k] -> live[k]
            else -> alias
        }
    }
    val merged = (kept + aliases.filter { key(it) !in old }).filterNot { key(it) == key(newName) }.distinctBy(::key)
    return copy(name=newName, aliases=merged,
        relationship=field("关系", before.relationship, edited.relationship, relationship),
        avatar=field("团子头像", before.avatar, edited.avatar, avatar),
        birthday=field("生日", before.birthday, edited.birthday, birthday),
        metDay=field("认识日期", before.metDay, edited.metDay, metDay))
}

@Composable
internal fun PersonalSection(section: String, diaries: List<DiaryEntry>, moments: List<Thought>,
    openRecord: (String, Boolean) -> Unit, initialPerson:String?=null, back: () -> Unit) {
    val app = LocalContext.current.applicationContext as DiaryApplication
    if (section == "健康记录" || section == "就医记录") { VisitScreen(app, back=back); return }
    val database=LocalAnnualDatabase.current ?: app.database
    val dao = database.personal()
    val people by remember(dao) { dao.people() }.collectAsState(initial = null)
    val peopleScroll = rememberLazyListState()
    var selected by rememberSaveable(initialPerson) { mutableStateOf(initialPerson) }
    if(initialPerson!=null && selected!=null && people==null)return
    if(initialPerson!=null && people?.none{it.id==selected}==true){
        LaunchedEffect(Unit){back()}
        return
    }
    var editing by rememberSaveable { mutableStateOf(false) }
    val person = people?.find { it.id == selected }
    val scope = rememberCoroutineScope()
    val write = rememberSaveOperation()
    val records = remember(diaries, moments) { personRecords(diaries, moments) }
    val matches = remember(people, records) { groupPersonRecords(people.orEmpty(), records) }
    var shared by rememberSaveable {mutableStateOf(false)}
    if(shared && people!=null) {SharedMemories(people.orEmpty(),records,matches,{shared=false},openRecord);return}
    if (editing && (selected == null || person != null)) {
        val original = if (person == null) null else rememberSaveable(person.id, saver=profileSaver) { person.profile() }
        var review by remember(selected) { mutableStateOf<Pair<String, () -> Unit>?>(null) }
        fun save(edited: Person, forgotten: List<String>, reviewed: Person? = null) {
            write.run {
                val conflict = database.withTransaction {
                    val current = if (original == null) edited else requireNotNull(dao.person(original.id))
                    val fields = mutableListOf<String>()
                    val merged = if (original == null) edited else current.mergeProfile(original, edited, fields)
                    if (fields.isNotEmpty() && reviewed != current.profile()) {
                        return@withTransaction current.profile() to fields.joinToString("、")
                    }
                    val updated = merged.copy(chatAvatars=current.chatAvatars-forgotten.toSet())
                    dao.save(updated)
                    if(original!=null && database===app.database)withContext(Dispatchers.Main.immediate){
                        app.photos.draftPreferences.forgetChatMemory(current,updated)
                    }
                    null
                }
                if (conflict != null) {
                    review = conflict.second to { save(edited, forgotten, conflict.first) }
                } else {
                    selected = edited.id
                    editing = false
                }
            }
        }
        PersonEditor(original?.copy(chatAvatars=person?.chatAvatars.orEmpty()), { if (!write.busy) { editing = false; write.clearError() } }, { name, aliases, relation, avatar, birthday, metDay, forgotten ->
            save(Person(original?.id ?: UUID.randomUUID().toString(),name,aliases,relation,avatar=avatar,
                birthday=birthday,metDay=metDay), forgotten)
        }, { write.run("删除失败，请重试") { if (person != null) database.recycle(person); editing = false; selected = null } },
            busy=write.busy,error=write.error)
        review?.let { (fields, confirm) ->
            JournalPrompt({review=null}, {Text("人物资料已更新")},
                {TextButton({review=null; confirm()}) {Text("使用我的修改")}},
                {Text("其他地方也改过$fields，保留你这次的修改吗？")},
                {TextButton({review=null}) {Text("继续编辑")}})
        }
    } else if (person != null) {
        var confirmingRemoval by rememberSaveable(person.id) { mutableStateOf(false) }
        if(confirmingRemoval) JournalPrompt(
            {if(!write.busy){confirmingRemoval=false;write.clearError()}},
            {Text("删除「${person.name}」和关联？")},
            {DeleteAction("删除人物",!write.busy) {
                write.run("删除失败，请重试") {
                    database.recycle(person)
                    confirmingRemoval=false
                    selected=null
                }
            }},
            {Column {
                Text("人物和关联可在 30 天内恢复，原来的记录会保留。")
                write.error?.let { Text(it,color=MaterialTheme.colorScheme.error) }
            }},
            {TextButton({confirmingRemoval=false;write.clearError()},enabled=!write.busy){Text("取消")}},
            canDismiss=!write.busy)
        PersonDetail(person, records, matches.getValue(person.id), diaries, moments, { if(initialPerson!=null)back() else selected = null }, { editing = true }, { r ->
            openRecord(r.key.substringAfter('/'), r.type == "日记")
        }, { r, mode -> scope.launch { dao.link(person.id, r.key, mode, excludeMatch = mode == null) } },
            onDelete={write.clearError();confirmingRemoval=true})
    } else {
        FeatureTip(Tip.Person)
        SummaryHeading("人物", back) {
            if(people.orEmpty().size>=2) TextButton({shared=true}){Text("共同回忆")}
            if(!people.isNullOrEmpty())AddPersonal("添加人物") { selected = null; editing = true }
        }
        val list = people.orEmpty()
        LazyColumn(state = peopleScroll, contentPadding = personalInsets, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (people?.isEmpty() == true) item { PersonalEmpty(JournalIcons.Person,"还没有添加人物","添加第一位人物") { editing=true } }
            items(list, key = {it.id}) { p ->
                val linked = matches[p.id]?.linked.orEmpty()
                val recent = linked.firstOrNull()
                Surface(onClick={selected=p.id},shape=personalCard,color=CardPaper) {
                    Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                            EditablePersonAvatar(p)
                            Column(Modifier.weight(1f)) {
                                Text(p.name,style=MaterialTheme.typography.titleMedium)
                                if(p.relationship.isNotBlank()) QuietText(p.relationship)
                            }
                            Text(linked.size.toString()+" 条记录",color=SecondaryInk,style=MaterialTheme.typography.labelMedium)
                        }
                        if(recent!=null) {
                            HorizontalDivider(color=Hairline.copy(alpha=.65f))
                            Text(recent.excerpt(listOf(p.name)+p.aliases),style=MaterialTheme.typography.bodyMedium,
                                fontFamily=if(recent.type=="吃喝") null else journalSerif,maxLines=2,overflow=TextOverflow.Ellipsis)
                            Text(recent.date.compactDate()+" · "+recent.type,color=SecondaryInk,style=MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
    }
}

@Composable internal fun QuietText(value: String) {
    Text(value, style = MaterialTheme.typography.bodyMedium, color = SecondaryInk)
}

@Composable internal fun AddPersonal(label: String, click: () -> Unit) {
    RaisedIconAction(click,surface=Ink,tint=CardPaper) { JournalIcon(JournalIcons.NewRecord, label, Modifier.size(20.dp)) }
}

@Composable internal fun PersonEditor(p: Person?, back: () -> Unit, save: (String,List<String>,String,String,Int?,Long?,List<String>) -> Unit, delete: () -> Unit,
                                     busy: Boolean = false, error: String? = null, initialName:String = "") {
    var name by rememberSaveable { mutableStateOf(p?.name ?: initialName) }
    var aliases by rememberSaveable { mutableStateOf<List<String>>(p?.aliases.orEmpty().toList()) }
    var forgotten by rememberSaveable(p?.id){mutableStateOf<List<String>>(emptyList())}
    var newAlias by rememberSaveable { mutableStateOf("") }
    var birthday by rememberSaveable(p?.id) { mutableStateOf(p?.birthday) }
    var metDay by rememberSaveable(p?.id) { mutableStateOf(p?.metDay) }
    var avatar by rememberSaveable(p?.id) { mutableStateOf(p?.avatar.orEmpty()) }
    var choosingAvatar by rememberSaveable { mutableStateOf(false) }
    if (choosingAvatar) {
        AvatarStudio(avatar, close = { choosingAvatar = false }) { avatar = it; choosingAvatar = false }
    }
    fun allAliases() = (aliases + newAlias.split('、','，',',','\n'))
        .map(String::trim).filter { it.isNotEmpty() && !it.equals(name.trim(), true) }.distinctBy { it.lowercase() }
    fun addAlias() { aliases=ArrayList(allAliases()); newAlias="" }
    var relation by rememberSaveable { mutableStateOf(p?.relationship.orEmpty()) }
    var confirm by rememberSaveable { mutableStateOf(false) }
    val changed = forgotten.isNotEmpty() || name != (p?.name ?: initialName) || relation != p?.relationship.orEmpty() ||
        aliases != p?.aliases.orEmpty() || newAlias.isNotBlank() || avatar != p?.avatar.orEmpty() || birthday != p?.birthday || metDay != p?.metDay
    val exit = editExit(changed, busy, back)
    SummaryPage(if (p == null) "添加人物" else "编辑人物", exit, {
        if(p!=null) DeleteAction("删除人物",!busy){confirm=true}
        ConfirmAction("保存人物", name.isNotBlank() && !busy) {
        save(name.trim(), allAliases(), relation.trim(), avatar, birthday, metDay,forgotten)
    } }) {
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (error != null) Text(error,color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.bodySmall)
        Surface(onClick={choosingAvatar=true},enabled=!busy,shape=personalCard,color=CardPaper) {
            PaperScene(Stationery.Wish,"捏团子头像","",large=true,portrait={
                MochiAvatar(AvatarLook.decode(avatar), Modifier.size(90.dp))
            })
        }
        PersonalPaper {
            EditorLine("称呼",name,"平时怎么称呼对方？",{name=it},enabled=!busy)
            HorizontalDivider(color=Hairline)
            Column(Modifier.fillMaxWidth().padding(vertical=10.dp)) {
                Text("别名",color=SecondaryInk,style=MaterialTheme.typography.labelMedium)
                for (alias in aliases) Row(verticalAlignment=Alignment.CenterVertically) {
                    Text(alias,Modifier.weight(1f),style=MaterialTheme.typography.bodyLarge)
                    IconButton({ aliases=ArrayList(aliases-alias) },enabled=!busy) {
                        JournalIcon(JournalIcons.Close,"移除别名"+alias,Modifier.size(16.dp))
                    }
                }
                Row(verticalAlignment=Alignment.CenterVertically) {
                    RecordInput(newAlias,{newAlias=it},"输入昵称或其他称呼",Modifier.weight(1f).padding(vertical=8.dp),enabled=!busy,maxLines=1)
                    IconButton(::addAlias,enabled=!busy && newAlias.isNotBlank()) {
                        JournalIcon(JournalIcons.Plus,"添加别名",Modifier.size(18.dp))
                    }
                }
            }
            HorizontalDivider(color=Hairline)
            EditorLine("关系",relation,"例如朋友、同学",{relation=it},enabled=!busy)
        }
        if(p!=null && p.chatAvatars.isNotEmpty())PersonalPaper {
            Text("记住的聊天头像",Modifier.padding(vertical=8.dp),color=SecondaryInk,style=MaterialTheme.typography.labelMedium)
            p.chatAvatars.asReversed().forEachIndexed { index,encoded->
                val key=remember(encoded){ChatAvatarKey.read(encoded)} ?: return@forEachIndexed
                val removed=encoded in forgotten
                Row(Modifier.fillMaxWidth().heightIn(min=48.dp),verticalAlignment=Alignment.CenterVertically,
                    horizontalArrangement=Arrangement.spacedBy(10.dp)){
                    Box(Modifier.size(28.dp).background(androidx.compose.ui.graphics.Color(key.swatch),CircleShape))
                    Text(if(removed)"待移除" else key.day.format(fullDateFormat),Modifier.weight(1f),
                        style=MaterialTheme.typography.bodyMedium,color=if(removed)SecondaryInk else Ink)
                    if(removed)TextButton({forgotten=ArrayList(forgotten-encoded)},enabled=!busy){Text("撤销")}
                    else IconButton({forgotten=ArrayList(forgotten+encoded)},enabled=!busy){
                        JournalIcon(JournalIcons.Close,"移除聊天头像 ${index+1}",Modifier.size(16.dp))
                    }
                }
            }
        }
        FriendDatesEditor(birthday,metDay,{birthday=it},{metDay=it},enabled=!busy)
    }
    if (confirm) RemovePrompt("删除人物和关联？", "人物和关联可在 30 天内恢复，原来的记录会保留。", {confirm=false}, { confirm=false; delete() })
}

@Composable internal fun RemovePrompt(title: String, message: String, back: () -> Unit, remove: () -> Unit) {
    JournalPrompt(back, {Text(title)}, { DeleteAction("删除",remove=remove) }, {Text(message)}, {TextButton(back){Text("取消")}})
}

// Do not turn an association changed in another window into a different
// kind of association, or attach a record that has since moved to trash.
internal suspend fun DiaryDatabase.linkPickedRecords(person: Person, keys: List<String>, mode: String) = withTransaction {
    require(keys.isNotEmpty())
    val current=personal().person(person.id) ?: throw RecordChanged()
    val picked=keys.toSet()
    if (current.name!=person.name || current.mentions.any {it in picked} || current.meetings.any {it in picked} ||
        current.excluded.intersect(picked)!=person.excluded.intersect(picked)) throw RecordChanged()
    keepsakes().checkNewLinks(picked)
    personal().linkRecords(person.id,keys,mode)
}

@Composable internal fun PersonDetail(p: Person, records: List<PersonRecord>, matches: PersonMatches, diaries:List<DiaryEntry>, moments:List<Thought>, back: () -> Unit, edit: () -> Unit,
    open: (PersonRecord) -> Unit, link: (PersonRecord,String?) -> Unit, onDelete:(()->Unit)?=null) {
    var picking by rememberSaveable(p.id) { mutableStateOf(false) }
    val write=rememberSaveOperation()
    val db=LocalAnnualDatabase.current ?: (LocalContext.current.applicationContext as DiaryApplication).database
    var active by rememberSaveable { mutableStateOf<String?>(null) }
    val names = listOf(p.name) + p.aliases
    var ourDay by rememberSaveable(p.id){mutableStateOf<Long?>(null)}
    val linked = matches.linked
    val linkedKeys = remember(linked) { linked.mapTo(mutableSetOf()) { it.key } }
    val suggested = matches.ambiguous
    // Keep the source and quotation index alive when opening a particular day.
    val today=currentJournalDay()
    val history=remember(p,linked,diaries,moments,today) { sharedDays(p,linked,diaries,moments,today) }
    val detailState = key(p.id) { rememberSaveableStateHolder() }
    fun showDay(day:LocalDate) { ourDay = day.toEpochDay() }
    val selectedDay=ourDay?.let(LocalDate::ofEpochDay)
    if(selectedDay!=null) {
        SharedDay(p,linked,history,selectedDay,{ourDay=it?.toEpochDay()},open)
        return
    }
    if(picking) {
        val candidates=remember(diaries,moments,linkedKeys){
            revisitRecords(diaries,moments).filterNot{it.source.key in linkedKeys}
        }
        // Both steps share one selection. The confirmation sheet must never
        // restore a different batch from the checked rows underneath it.
        val available=remember(candidates){candidates.map{it.source.key}}
        val choice=rememberLinkChoice("person/"+p.id,available)
        val selected=choice.keys
        var confirming by rememberSaveable(p.id){mutableStateOf(false)}
        RevisitRecordPicker(candidates,emptySet(),true,{if(!write.busy)picking=false},
            requireChoice=true,busy=write.busy,sharedChoice=choice){
            confirming=true
        }
        if(confirming && (choice.review || selected.isEmpty())) {
            LaunchedEffect(Unit){confirming=false;write.clearError()}
        } else if(confirming) {
            fun apply(mode:String) {
                write.run("关联失败，请核对记录后重试") {
                    db.linkPickedRecords(p,selected,mode)
                    confirming=false
                    picking=false
                }
            }
            JournalOptionsSheet("关联 ${selected.size} 条记录",{confirming=false;write.clearError()},canDismiss=!write.busy){
                write.error?.let{QuietText(it)}
                JournalChoiceRow("提到",icon=JournalIcons.Thoughts,enabled=!write.busy){apply("提到")}
                JournalChoiceRow("见面",icon=JournalIcons.Person,enabled=!write.busy){apply("见面")}
            }
        }
    } else {
        var portrait by rememberSaveable(p.id) { mutableStateOf(false) }
        if (portrait) PairStudio(p) { portrait=false }
        androidx.activity.compose.BackHandler(onBack=back)
        CenteredBar(Modifier.padding(horizontal=12.dp,vertical=8.dp),measureTitleText=true,leading={
            RaisedIconAction(back){JournalIcon(JournalIcons.Back,"返回",Modifier.size(21.dp))}
            if(LocalShortcuts.current!=null) {
                Spacer(Modifier.width(4.dp))
                WriteHere("和"+p.name+"记一条",person=p.id)
            }
        },trailing={
            RaisedIconAction({portrait=true}) { JournalIcon(JournalIcons.Photo,"团子合照",Modifier.size(20.dp)) }
            RaisedIconAction(edit) { JournalIcon(JournalIcons.Pencil,"编辑人物",Modifier.size(20.dp)) }
            if(onDelete!=null) RaisedIconAction(onDelete) { JournalIcon(JournalIcons.Trash,"删除人物",Modifier.size(20.dp)) }
        }) { BarTitle(p.name) }
        detailState.SaveableStateProvider(p.id) {
            Together(p,matches,history,today,open,::showDay) {
                item {
                    Row(Modifier.fillMaxWidth().padding(start=4.dp,top=10.dp),verticalAlignment=Alignment.CenterVertically) {
                        Text("共同记录 · ${linked.size}",Modifier.weight(1f),style=MaterialTheme.typography.titleSmall)
                        TextButton({picking=true}) { JournalIcon(JournalIcons.Plus,null,Modifier.size(16.dp)); Text("关联记录") }
                    }
                }
                collectionTimeline(linked,{it.key},{it.date},dayHeading={ SharedDateHeading(it,::showDay) }) { r ->
                    SharedRecordLine(r,history,p,names,{open(r)},{active=r.key})
                }
                if (matches.present.isNotEmpty()) item { PersonalLabel("群聊中未发言") }
                items(matches.present,key={it.key}) { r ->
                    Spacer(Modifier.height(10.dp))
                    PersonEntry(r,names,"仅在场",{open(r)},{active=r.key})
                }
                if (suggested.isNotEmpty()) item { PersonalLabel("同名待确认") }
                items(suggested,key={it.key}) { r ->
                    Spacer(Modifier.height(10.dp))
                    PersonEntry(r,names,"待确认",{active=r.key},openLabel="确认关联")
                }
                if (linked.isEmpty() && suggested.isEmpty() && matches.present.isEmpty()) item { JournalEmptyState("还没有共同记录","",JournalIcons.Person) }
            }
        }
    }
    records.find { it.key == active }?.let { r ->
        JournalOptionsSheet("与"+p.name+"的关联", {active=null}) {
            Text(r.date.compactDate()+" · "+r.type,style=MaterialTheme.typography.labelMedium,color=SecondaryInk)
            Text(r.excerpt(names),Modifier.padding(bottom=8.dp),fontFamily=journalSerif,style=MaterialTheme.typography.bodyLarge)
            if(r.key in linkedKeys)JournalChoiceRow("那天的我们",icon=JournalIcons.Calendar){ourDay=r.date.toEpochDay();active=null}
            JournalChoiceRow("提到",icon=JournalIcons.Thoughts) {link(r,"提到");active=null}
            JournalChoiceRow("见面",icon=JournalIcons.Person) {link(r,"见面");active=null}
            if (r.key in linkedKeys || r in suggested || r in matches.present)
                JournalChoiceRow(if(r.key in linkedKeys) "解除关联" else "不是这个人",icon=JournalIcons.Unlink) {
                    link(r,null);active=null
                }
        }
    }
}

internal fun PersonRecord.linkSource(person:Person) = when {
    key in person.meetings -> "见面"
    key in person.mentions -> "手动关联"
    person.id in chatIds -> "对话发言"
    else -> "正文提及"
}

private val sharedClock = DateTimeFormatter.ofPattern("HH:mm")

@Composable internal fun SharedDateHeading(day:LocalDate, select:(LocalDate)->Unit) {
    Row(Modifier.fillMaxWidth().clip(journalFieldShape).clickable(onClickLabel="那天的我们"){select(day)}
        .heightIn(min=46.dp).padding(start=4.dp).semantics {heading()},
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        Text(day.compactDate(),style=MaterialTheme.typography.titleSmall)
        JournalIcon(JournalIcons.Forward,null,Modifier.size(14.dp),tint=SecondaryInk)
    }
}

@Composable internal fun SharedRecordClock(type:String, source:CalendarRecord?, label:String?=null) {
    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        val icon=when(type) {
            "日记" -> JournalIcons.Diary
            "吃喝" -> JournalIcons.Cup
            else -> JournalIcons.Thoughts
        }
        JournalIcon(icon,type,Modifier.size(15.dp),tint=SecondaryInk)
        source?.let {
            Text((if(it.nextDay)"次日 " else "")+it.time.format(sharedClock),
                style=MaterialTheme.typography.labelMedium,color=Clay)
        }
        if(label!=null) Text(label,style=MaterialTheme.typography.labelMedium,color=SecondaryInk)
    }
}

@Composable private fun SharedRecordLine(row:PersonRecord, history:SharedDays, person:Person, names:List<String>,
    open:()->Unit, editLink:()->Unit) {
    val app=LocalContext.current.applicationContext as DiaryApplication
    val source=history.sources[row.key]
    val picture=source?.pictureRefs()?.firstOrNull()
    val preview=history.quotes[row.key] ?: remember(row,names) { row.excerpt(names) }
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.Top) {
        Row(Modifier.weight(1f).heightIn(min=48.dp).clip(journalFieldShape)
            .combinedClickable(onClickLabel="打开"+row.type,onClick=open,onLongClickLabel="修改关联",onLongClick=editLink),
            horizontalArrangement=Arrangement.spacedBy(10.dp),verticalAlignment=Alignment.Top) {
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                SharedRecordClock(row.type,source,row.linkSource(person))
                if (row.body.isNotBlank() || picture==null)
                    Text(preview,style=MaterialTheme.typography.bodyLarge,fontFamily=if(row.type=="吃喝") null else journalSerif,
                        maxLines=3,overflow=TextOverflow.Ellipsis)
            }
            if(picture!=null) PhotoThumbnail(app.photos,picture,Modifier.size(50.dp).clip(journalFieldShape))
        }
        IconButton(editLink) { JournalIcon(JournalIcons.More,"修改关联",Modifier.size(18.dp),tint=SecondaryInk) }
    }
}

@Composable internal fun PersonEntry(r: PersonRecord,names: List<String>, label: String, open: () -> Unit, actions: (() -> Unit)? = null,
    openLabel:String="打开"+r.type) {
    Surface(shape=journalFieldShape, color=CardPaper) {
        Row(Modifier.fillMaxWidth().combinedClickable(onClick=open,onClickLabel=openLabel,
            onLongClickLabel=if(actions!=null)"修改关联" else null,onLongClick=actions)
            .padding(14.dp),verticalAlignment=Alignment.CenterVertically) {
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(5.dp)) {
                Text(listOf(r.date.compactDate(),r.type,label).filter(String::isNotEmpty).joinToString(" · "),
                    style=MaterialTheme.typography.labelMedium,color=SecondaryInk)
                Text(r.excerpt(names),style=MaterialTheme.typography.bodyLarge,fontFamily=if(r.type=="吃喝") null else journalSerif,maxLines=3,overflow=TextOverflow.Ellipsis)
            }
            if(actions!=null) IconButton(actions) { JournalIcon(JournalIcons.More,"修改关联") }
        }
    }
}


@Composable private fun SharedDay(person:Person,linked:List<PersonRecord>,history:SharedDays,
    day:LocalDate,select:(LocalDate?)->Unit,open:(PersonRecord)->Unit) {
    val app=LocalContext.current.applicationContext as DiaryApplication
    val me=remember {AvatarLook.decode(app.outfitPrefs().getString("me",null) ?: AvatarLook().encode())}
    val days=remember(linked,day){(linked.map{it.date}+day).distinct().sortedDescending()}
    val records=remember(linked,day){linked.filter{it.date==day}.associateBy{it.key}}
    val timeline=remember(history,records) {
        // Header and list run newest first. Within a day, mirror the calendar's chronological order.
        records.keys.mapNotNull { history.sources[it] }
            .sortedWith(compareBy<CalendarRecord> { it.nextDay }.thenBy { it.time }.thenBy { it.key })
    }
    SummaryHeading("那天的我们",{select(null)}) {
        WriteHere("补记这一天",day,person.id)
    }
    LazyColumn(contentPadding=personalInsets) {
        item {
            Box(Modifier.fillMaxWidth().padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
                ClosePortrait(me, remember(person.avatar) { AvatarLook.decode(person.avatar) }, Modifier.width(136.dp))
            }
            Text("我  ·  "+person.name,Modifier.fillMaxWidth().padding(bottom=14.dp),textAlign=androidx.compose.ui.text.style.TextAlign.Center,
                maxLines=1,overflow=TextOverflow.Ellipsis,style=MaterialTheme.typography.titleSmall)
            LazyRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp,Alignment.CenterHorizontally),
                state=rememberLazyListState(days.indexOf(day).coerceAtLeast(0)),contentPadding=PaddingValues(bottom=16.dp)){
                items(days,key={it.toEpochDay()}){date->
                    Surface(selected=day==date,onClick={select(date)},color=if(day==date)CardPaper else Paper,shape=CircleShape){
                        Text(date.compactDate(),Modifier.padding(horizontal=12.dp,vertical=9.dp),
                            style=MaterialTheme.typography.labelLarge,color=if(day==date)Ink else SecondaryInk)
                    }
                }
            }
        }
        if(timeline.isEmpty()) item { JournalEmptyState("这一天没有共同记录","",JournalIcons.Person) }
        items(timeline,key={it.key}){entry->
            TimelineEntry(entry,app.photos,{item->records[item.sourceKey]?.let(open)},false,history.quotes[entry.sourceKey])
        }
    }
}
