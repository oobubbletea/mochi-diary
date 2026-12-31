package com.localdiary.android

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.localdiary.android.data.Person

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.localdiary.android.data.PersonalDao
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

// Store only edits in the draft. New records receive their permanent IDs on save.
internal class PeopleChanges {
    var added by mutableStateOf<List<String>>(emptyList())
    var removed by mutableStateOf<List<String>>(emptyList())

    fun select(id:String, checked:Boolean, originallySelected:Boolean) {
        added = if (checked && !originallySelected) (added + id).distinct() else added - id
        removed = if (!checked && originallySelected) (removed + id).distinct() else removed - id
    }

    suspend fun applyTo(dao:PersonalDao, key:String) {
        val meeting = key.startsWith("food/")
        for (id in added) {
            val person = dao.person(id) ?: continue
            if (!meeting && key in person.meetings) continue
            dao.link(id, key, if (meeting) "见面" else "提到")
        }
        for (id in removed) {
            val person = dao.person(id) ?: continue
            if (meeting && key !in person.meetings) continue
            if (!meeting && key in person.meetings) continue
            dao.link(id,key,null,excludeMatch=true)
        }
    }
}

@Composable internal fun rememberPeopleChanges(store:DiaryDrafts, draftKey:String):PeopleChanges {
    return remember(draftKey,store) {
        val saved = store.read(draftKey)
        PeopleChanges().apply {
            if (saved?.has("added")==true) added = saved.strings("added")
            if (saved?.has("removed")==true) removed = saved.strings("removed")
        }
    }
}

// Selection and matching must wait for the first Room emission. An actual
// empty address book still supports creating a person or using a guest name.
@Composable internal fun rememberPeopleSnapshot():List<Person>? {
    val app = LocalContext.current.applicationContext as DiaryApplication
    val db=LocalAnnualDatabase.current ?: app.database
    return key(db) { remember { db.personal().people() }.collectAsState(initial=null).value }
}

@Composable internal fun rememberPeopleList():List<Person> = rememberPeopleSnapshot().orEmpty()

@Composable internal fun PeopleLoading() {
    LinearProgressIndicator(Modifier.fillMaxWidth().semantics { contentDescription="正在读取人物" })
}

private val LocalNameSelection=compositionLocalOf { "" }

internal fun selectedPersonName(layout:DiaryPhotoLayout,starts:Map<DiaryPiece.Prose,Int>,range:TextRange?):String {
    if(range==null || range.collapsed || range.length>40)return ""
    val (piece,base)=starts.entries.firstOrNull { (piece,start) ->
        range.min>=start && range.max<=start+piece.end-piece.start
    } ?: return ""
    return layout.runs[piece.run].substring(piece.start+range.min-base,piece.start+range.max-base)
        .trim().takeIf { '\n' !in it && it.isNotBlank() }.orEmpty()
}

@Composable internal fun DiaryPeopleButton(layout:DiaryPhotoLayout,starts:Map<DiaryPiece.Prose,Int>,range:TextRange?,
    button:(@Composable ()->Unit)?) {
    if(button!=null) CompositionLocalProvider(LocalNameSelection provides selectedPersonName(layout,starts,range),content=button)
}

internal fun Person.linkedInEditor(key: String, matches: Set<String>) = if (key.startsWith("food/"))
    key in meetings
else key in mentions || (id in matches && key !in meetings && key !in excluded)

@Composable internal fun RecordPeople(key:String, changes:PeopleChanges, enabled:Boolean,
    record:PersonRecord?=null, currentText:String?=null) {
    val roster = rememberPeopleSnapshot()
    val people = roster.orEmpty()
    val food = key.startsWith("food/")
    val search = rememberSaveable(key) { mutableStateOf<String?>(null) }
    val names = remember(people) { lazy { PersonNameMatcher(people) } }
    val matches = remember(key, names, currentText, record) {
        lazy {
            when {
                food || people.isEmpty() -> emptySet()
                currentText != null -> names.value.editorMatches(key, currentText)
                record != null -> names.value.find(record.mentionText ?: record.body, record.chatIds).first
                else -> emptySet()
            }
        }
    }
    // Defer the indicator while typing, but opening the picker must always
    // reflect the last keystroke, even if the background scan hasn't run.
    var preview by remember(key, names) { mutableStateOf(emptySet<String>()) }
    if (!food && people.isNotEmpty()) LaunchedEffect(matches) {
        delay(250)
        preview = withContext(Dispatchers.Default) { matches.value }
    }
    val matched = if (search.value != null) matches.value else preview
    val chosen = remember(people, key, matched, changes.added, changes.removed) {
        people.filter { it.id in changes.added || (it.linkedInEditor(key, matched) && it.id !in changes.removed) }
            .mapTo(hashSetOf()) { it.id }
    }
    PeopleControl(roster,food,enabled,search,{ it.id in chosen }) { p, checked ->
        changes.select(p.id,checked,p.linkedInEditor(key, matched))
    }
}

@Composable internal fun PeopleControl(people:List<Person>?, food:Boolean, enabled:Boolean,
    chosen:(Person)->Boolean, toggle:(Person,Boolean)->Unit) {
    val search = rememberSaveable { mutableStateOf<String?>(null) }
    PeopleControl(people, food, enabled, search, chosen, toggle)
}

@Composable private fun PeopleControl(people:List<Person>?, food:Boolean, enabled:Boolean,
    searchState:MutableState<String?>, chosen:(Person)->Boolean, toggle:(Person,Boolean)->Unit) {
    var search by searchState
    val selection=LocalNameSelection.current
    val focus = LocalFocusManager.current
    val selected = people.orEmpty().filter(chosen)
    fun open(){ search=selection; focus.clearFocus() }
    if (food) {
        TextButton(::open,enabled=enabled) {
            JournalIcon(JournalIcons.Person,null,Modifier.size(17.dp))
            Spacer(Modifier.width(6.dp))
            Text(selected.joinToString("、"){it.name}.ifBlank {"和谁一起"},color=SecondaryInk,
                style=MaterialTheme.typography.labelLarge,maxLines=1,overflow=TextOverflow.Ellipsis)
        }
    } else {
        IconButton(::open,enabled=enabled,modifier=Modifier.size(44.dp)) {
            Box {
                JournalIcon(JournalIcons.Person,"关联人物",Modifier.size(21.dp))
                if(selected.isNotEmpty()) Box(Modifier.align(Alignment.TopEnd).size(7.dp).background(Clay,CircleShape))
            }
        }
    }
    if(search!=null) {
        var edits by rememberSaveable { mutableStateOf<Map<String,Boolean>>(emptyMap()) }
        // Keep existing links within reach, without moving a row when its checkmark changes.
        val ordered = remember(people, selected) {
            if (people == null || selected.isEmpty()) people else {
                val ids = selected.mapTo(hashSetOf()) { it.id }
                selected + people.filterNot { it.id in ids }
            }
        }
        fun confirm(created:Person?=null) {
            if (people == null) return
            for(person in people) edits[person.id]?.let { if(it!=chosen(person))toggle(person,it) }
            if(created!=null)toggle(created,true)
            search=null
        }
        PersonPicker(ordered,if(food)"和谁一起" else "提到的人", {search=null},initial=search.orEmpty(),
            chosen={edits[it.id] ?: chosen(it)},finish={confirm()},onCreated={confirm(it)}) { p ->
            edits=HashMap(edits).apply { put(p.id,!(edits[p.id] ?: chosen(p))) }
        }
    }
}

@Composable internal fun ChatPersonPicker(members:List<ChatMember>,used:Set<String>,suggestion:String,close:()->Unit,
    needsAuthor:Boolean,select:(List<ChatMember>,Map<String,String>,ChatMember?)->Unit) {
    var chosen by rememberSaveable{mutableStateOf<List<ChatMember>>(members.toList())}
    var replaced by rememberSaveable{mutableStateOf<Map<String,String>>(emptyMap())}
    var editing by rememberSaveable{mutableStateOf<ChatMember?>(null)}
    var merge by rememberSaveable{mutableStateOf<ChatMember?>(null)}
    val people=rememberPeopleSnapshot()
    fun toggle(m:ChatMember) {
        chosen=ArrayList(if(chosen.any{it.id==m.id}) chosen.filterNot{it.id==m.id} else chosen+m)
    }
    fun assigned(id:String)=replaced[id] ?: id
    fun required(id:String)=used.any{assigned(it)==id}
    var pickingOriginal by rememberSaveable { mutableStateOf(false) }
    val originalLabel=suggestion.trim().ifBlank { "对方" }
    // A matching label is not proof the newly selected friend said these lines.
    fun hasGuest(label:String)=chosen.any { it.id.startsWith("guest:") && it.name==label }
    val canKeepOriginal=members.isEmpty() && !hasGuest(originalLabel)
    val labels=remember(chosen){chosen.speakerLabels()}
    fun confirm(author:ChatMember?) {select(chosen,replaced,author);close()}
    if(pickingOriginal) {
        key(people!=null) {
            val rows=chosen.size+if(canKeepOriginal)1 else 0
            JournalFormSheet("之前的话是谁说的？",{pickingOriginal=false},actions={},
                fullPage=rows>4 || journalWindowSize().height<500.dp) {
                if (people == null) PeopleLoading() else LazyColumn(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    // Adding a friend need not mean they said the lines already on screen.
                    if(canKeepOriginal)item {
                        JournalChoiceRow("仍用「$originalLabel」",icon=JournalIcons.Conversation) {
                            val guest=ChatMember("guest:"+UUID.randomUUID(),originalLabel)
                            select(listOf(guest)+chosen,replaced,guest)
                            close()
                        }
                    }
                    items(chosen,key={it.id}){ member ->
                        val person=people.find{it.id==member.id}
                        JournalChoiceRow(labels.getValue(member.id),person?.relationship,leading={
                            if(person==null) JournalIcon(JournalIcons.Conversation,null,Modifier.size(24.dp))
                            else MochiAvatar(AvatarLook.decode(person.avatar),Modifier.size(40.dp))
                        }){confirm(member)}
                    }
                }
            }
        }
        return
    }
    val old=editing
    if(old!=null) {
        fun replace(target:ChatMember) {
            replaced=HashMap(members.associate { it.id to if(assigned(it.id)==old.id)target.id else assigned(it.id) })
            // On merge, keep the destination's existing group nickname and position.
            chosen=ArrayList(if(target.id!=old.id && chosen.any{it.id==target.id})
                chosen.filterNot { it.id==old.id }
            else chosen.map { if(it.id==old.id)target else it })
            editing=null
            merge=null
        }
        PersonPicker(people,"关联「${labels.getValue(old.id)}」",{editing=null},searchHint="搜索人物或输入称呼",
            suggestion=old.name.takeUnless{it=="对方" || it.matches(Regex("朋友 [0-9]+"))}.orEmpty(),
            extras={term,_->
                val label=term.ifBlank{old.name}
                if(chosen.size>1 && !old.id.startsWith("guest:") && term.isNotEmpty() && term!=old.name)
                    JournalChoiceRow("群内称呼改为「$term」",icon=JournalIcons.Pencil) {
                        replace(old.copy(name=term))
                    }
                if(!old.id.startsWith("guest:") || term.isNotEmpty())
                    JournalChoiceRow("只用称呼「$label」",icon=JournalIcons.Conversation) {
                        replace(ChatMember("guest:"+UUID.randomUUID(),label))
                    }
            }) { p->
            val destination=chosen.firstOrNull { it.id==p.id && it.id!=old.id }
            if(destination!=null)merge=destination else replace(ChatMember(p.id,p.name))
        }
        merge?.let { target->
            JournalPrompt({merge=null},{Text("合并发言人？")},
                {TextButton({replace(target)}){Text("合并")}},
                text={Text("将「${labels.getValue(old.id)}」的发言都归给「${labels.getValue(target.id)}」。")},
                dismissButton={TextButton({merge=null}){Text("取消")}})
        }
        return
    }
    PersonPicker(people,"对话人物",close,suggestion=suggestion,searchHint="搜索人物或输入称呼",chosen={p->chosen.any{it.id==p.id}},
        finish={
            if(needsAuthor && (chosen.size>1 || (chosen.isNotEmpty() && canKeepOriginal)))pickingOriginal=true
            else confirm(chosen.singleOrNull())
        },extras={term,clear->
            if(term.isNotBlank() && !hasGuest(term))
                JournalChoiceRow("只用称呼「$term」",icon=JournalIcons.Conversation) {
                    toggle(ChatMember("guest:"+UUID.randomUUID(),term));clear()
                }
            if(chosen.isNotEmpty())Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)){
                chosen.forEach{m->
                    val label=labels.getValue(m.id)
                    Row(Modifier.background(DateWash,CircleShape),verticalAlignment=Alignment.CenterVertically) {
                        TextButton({editing=m},Modifier.semantics{contentDescription="关联发言人「$label」"},
                            contentPadding=PaddingValues(horizontal=12.dp)) {
                            Text(label,Modifier.widthIn(max=128.dp),color=DateAccent,maxLines=1,softWrap=false,overflow=TextOverflow.MiddleEllipsis)
                            Spacer(Modifier.width(5.dp));MenuChevron()
                        }
                        if(!required(m.id))IconButton({toggle(m)},Modifier.size(40.dp)){
                            JournalIcon(JournalIcons.Close,"取消选择"+label,Modifier.size(14.dp),tint=DateAccent)
                        }
                    }
                }
            }
        }) { p -> if(required(p.id))editing=chosen.find{it.id==p.id} else toggle(ChatMember(p.id,p.name)) }
}

@Composable internal fun PersonPicker(people:List<Person>?,title:String,close:()->Unit,initial:String="",
    suggestion:String="",allowCreate:Boolean=true,busy:Boolean=false,error:String?=null,
    chosen:((Person)->Boolean)?=null, finish:()->Unit=close,onCreated:((Person)->Unit)?=null,
    extras:(@Composable (String,()->Unit)->Unit)?=null,searchHint:String="姓名或别名",pick:(Person)->Unit) {
    val app = LocalContext.current.applicationContext as DiaryApplication
    val db=LocalAnnualDatabase.current ?: app.database
    var query by rememberSaveable { mutableStateOf(initial) }
    var creating by rememberSaveable { mutableStateOf(false) }
    val term = query.trim()
    val seed=term.ifBlank { suggestion.trim() }
    // Preserve position across rotation and a round trip through the person editor.
    val list = key(term) { rememberLazyListState() }
    val (exact,others) = remember(people,term,seed) {
        people.orEmpty().filter { p -> p.name.contains(term,true) || p.aliases.any{it.contains(term,true)} }
            .partition { p -> seed.isNotEmpty() && (p.name.equals(seed,true) || p.aliases.any{it.equals(seed,true)}) }
    }
    if (creating) {
        val write = rememberSaveOperation()
        fun cancel() { if (!write.busy) {write.clearError();creating=false} }
        JournalFullScreen(::cancel,canDismiss=!write.busy,background=Paper) {
            PersonEditor(null,::cancel,{name,aliases,relation,avatar,birthday,metDay,_ ->
                write.run {
                    val p = Person(UUID.randomUUID().toString(),name,aliases,relation,avatar=avatar,birthday=birthday,metDay=metDay)
                    db.personal().save(p)
                    (onCreated ?: pick)(p)
                    creating=false
                    if(chosen!=null && extras==null)close() else query=""
                }
            },{},busy=write.busy || people==null,error=write.error,initialName=seed)
        }
        return
    }
    val shortScreen=journalWindowSize().height < 500.dp
    val fullPage=extras!=null || shortScreen || people.orEmpty().size>4
    // Don't reuse the progress bar's sheet height after the first database emission.
    if(people==null) {
        JournalFormSheet(title,close,actions={ if(chosen!=null) ConfirmAction("完成选择",false) {} },
            showCloseButton=chosen==null,fullPage=fullPage,canDismiss=!busy) { PeopleLoading() }
        return
    }
    JournalFormSheet(title,close,actions={ if(chosen!=null) ConfirmAction("完成选择",!busy,onClick=finish) },showCloseButton=chosen==null,fullPage=fullPage,canDismiss=!busy) {
        val focus=LocalFocusManager.current
        if(error!=null)Text(error,color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.bodySmall)
        if(extras!=null || people.isNotEmpty() || query.isNotEmpty()) {
            TextField(query,{query=it},Modifier.fillMaxWidth(),singleLine=true,
                keyboardOptions=androidx.compose.foundation.text.KeyboardOptions(imeAction=androidx.compose.ui.text.input.ImeAction.Search),
                keyboardActions=androidx.compose.foundation.text.KeyboardActions(onSearch={focus.clearFocus()}),
                leadingIcon={JournalIcon(JournalIcons.Search,null,Modifier.size(19.dp))},
                trailingIcon=if(query.isEmpty())null else { { IconButton({query=""}) {
                    JournalIcon(JournalIcons.Close,"清空搜索",Modifier.size(16.dp))
                } } },
                placeholder={Text(searchHint)},shape=journalFieldShape,colors=journalFieldColors())
        }
        LazyColumn(Modifier.weight(1f,fill=false),state=list,verticalArrangement=Arrangement.spacedBy(8.dp)) {
            fun LazyListScope.personRows(rows:List<Person>) {
                items(rows,key={it.id}) {p ->
                    JournalChoiceRow(p.name,listOf(p.relationship,p.aliases.joinToString("、")).filter(String::isNotBlank).joinToString(" · "),
                        selected=chosen?.invoke(p),enabled=!busy,leading={MochiAvatar(AvatarLook.decode(p.avatar),Modifier.size(40.dp))}) { pick(p);if(extras!=null)query="" }
                }
            }
            if(extras!=null)item { Column(verticalArrangement=Arrangement.spacedBy(6.dp)){extras(term){query=""}} }
            personRows(exact)
            if(allowCreate)item { JournalChoiceRow(if(seed.isEmpty()) "新建人物" else "新建「$seed」",icon=JournalIcons.AddPerson,enabled=!busy) {creating=true} }
            if(!allowCreate && exact.isEmpty() && others.isEmpty())item { QuietText("没找到对应的人物") }
            personRows(others)
        }
    }
}

