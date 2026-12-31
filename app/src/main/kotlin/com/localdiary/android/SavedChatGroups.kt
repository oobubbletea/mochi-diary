package com.localdiary.android

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.localdiary.android.data.Person
import org.json.JSONObject
import java.util.UUID

// A local shortcut, independent of diary text, OCR hints, and drafts. Guest IDs
// are meaningful within a single conversation only, never between two diaries.
internal data class SavedChatGroup(
    val title:String, val scene:String, val members:List<ChatMember>
) {
    fun normalized()=copy(members=members.mapIndexed { i,m ->
            if(m.id.startsWith("guest:"))m.copy(id="guest:$i") else m
        })
    fun serialized() = JSONObject().put("title",title).put("scene",scene)
        .put("members",normalized().members.rosterJson()).toString()

    fun missing(ids:Set<String>) = members.filterNot { it.id.startsWith("guest:") || it.id in ids }

    fun freshMembers(ids:Set<String>) = members.map { member ->
        if(member.id.startsWith("guest:") || member.id !in ids)
            member.copy(id="guest:"+UUID.randomUUID())
        else member
    }

    companion object {
        fun parse(value:String) = runCatching {
            val row=JSONObject(value)
            val roster=row.getJSONArray("members")
            val group=SavedChatGroup(row.getString("title"),row.optString("scene"),roster.readRoster())
            require(group.title.isNotBlank() && group.members.size>=2 && group.members.size==roster.length())
            group
        }.getOrNull()
    }
}

private fun SharedPreferences.groups() = all.mapNotNull { (key,value) ->
    (value as? String)?.let(SavedChatGroup::parse)?.let { key to it }
}.sortedBy { it.second.title }.toMap()

@Composable
private fun groupPreferences() = LocalContext.current.applicationContext
    .getSharedPreferences("chat-groups-v1",Context.MODE_PRIVATE)

@Composable
internal fun rememberChatGroups():Map<String,SavedChatGroup> {
    val prefs=groupPreferences()
    var groups by remember(prefs) { mutableStateOf(prefs.groups()) }
    DisposableEffect(prefs) {
        val listener=SharedPreferences.OnSharedPreferenceChangeListener { _,_ -> groups=prefs.groups() }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    return groups
}

@Composable
private fun GroupPreview(group:SavedChatGroup, profiles:Map<String,Person>, showTitle:Boolean,term:String="") {
    // Show the matching member even in a large roster. This is a preview only:
    // loading the saved group preserves its order and the original nicknames.
    val matched=if(term.isEmpty()) emptyList() else group.members.filter { it.matchesChatSearch(term,profiles) }
    val preview=if(matched.isEmpty())group.members else (matched+group.members).distinctBy { it.id }
    val labels=remember(group.members){group.members.speakerLabels()}
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement=Arrangement.spacedBy((-11).dp)) {
            preview.take(3).forEach { member ->
                val profile=profiles[member.id]
                Box(Modifier.size(36.dp).background(CardPaper,CircleShape).padding(2.dp)
                    .background(QuietSurface,CircleShape),contentAlignment=Alignment.Center) {
                    if(profile!=null) MochiAvatar(AvatarLook.decode(profile.avatar),Modifier.fillMaxSize())
                    else Text(member.name.take(Character.charCount(member.name.codePointAt(0))),
                        style=MaterialTheme.typography.labelMedium,color=SecondaryInk)
                }
            }
        }
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)) {
            if(showTitle) Text(group.title,style=MaterialTheme.typography.titleSmall,
                maxLines=2,overflow=TextOverflow.Ellipsis)
            val names=preview.mapIndexed { index,member ->
                val current=if(index<matched.size)profiles[member.id]?.name else null
                val label=labels.getValue(member.id)
                if(current==null || current==member.name)label else "$label（$current）"
            }
            Text(listOf(group.scene,names.joinToString("、"))
                .filter(String::isNotBlank).joinToString(" · "),
                style=MaterialTheme.typography.bodySmall,color=SecondaryInk,
                maxLines=if(showTitle)2 else 4,overflow=TextOverflow.Ellipsis)
        }
    }
}

@Composable
internal fun SaveChatGroup(title:String, scene:String, members:List<ChatMember>,
                           close:()->Unit) {
    val prefs=groupPreferences()
    val prefsContext=LocalContext.current.applicationContext
    val profiles=rememberPeopleList().associateBy { it.id }
    var name by rememberSaveable { mutableStateOf(title) }
    var replace by remember { mutableStateOf<Pair<String,SavedChatGroup>?>(null) }
    val group=SavedChatGroup(name.trim(),scene.trim(),members)
    fun store() {
        val existing=prefs.groups().entries.firstOrNull { it.value.title==group.title }?.toPair()
        if(existing!=null && existing.second!=group.normalized() && existing!=replace) {
            replace=existing
            return
        }
        prefs.edit().putString(existing?.first ?: UUID.randomUUID().toString(),group.serialized()).apply()
        if(group.title!=title)android.widget.Toast.makeText(
            prefsContext,"已存为常用群聊",android.widget.Toast.LENGTH_SHORT
        ).show()
        close()
    }
    JournalFormSheet("存为常用群聊",close,actions={
        ConfirmAction("保存常用群聊",group.title.isNotEmpty(),::store)
    },fullPage=journalWindowSize().height<400.dp) {
        JournalOptionList {
            TextField(name,{name=it.lineSequence().joinToString(" ")},Modifier.fillMaxWidth()
                .semantics { contentDescription="常用群聊名称" },singleLine=true,
                leadingIcon={JournalIcon(JournalIcons.ChatGroup,null,Modifier.size(22.dp))},
                placeholder={Text("群聊名称")},shape=journalFieldShape,colors=journalFieldColors())
            GroupPreview(group,profiles,false)
        }
    }
    replace?.let { (_,old) ->
        JournalPrompt({replace=null},{Text("更新「${old.title}」？")},
            {TextButton(::store){Text("更新")}},
            text={GroupPreview(old,profiles,false)},
            dismissButton={TextButton({replace=null}){Text("取消")}})
    }
}

@Composable
internal fun PickChatGroup(groups:Map<String,SavedChatGroup>, close:()->Unit,
                           use:(SavedChatGroup,List<ChatMember>)->Unit) {
    val people=rememberPeopleSnapshot()
    val profiles=remember(people){people?.associateBy { it.id }}
    var query by remember { mutableStateOf("") }
    var remove by remember { mutableStateOf<Pair<String,SavedChatGroup>?>(null) }
    var unlinked by remember(groups) { mutableStateOf<SavedChatGroup?>(null) }
    val searchable=groups.size>4
    val term=if(searchable)query.trim() else ""
    val shown=remember(groups,profiles,term) {
        groups.filterValues { g -> g.title.contains(term,true) || g.scene.contains(term,true) ||
            g.members.any{ it.matchesChatSearch(term,profiles) } }.toList()
    }
    JournalFormSheet("常用群聊",close,actions={},fullPage=searchable || journalWindowSize().height<500.dp) {
        if(searchable) {
            val focus=LocalFocusManager.current
            CompositionLocalProvider(androidx.compose.runtime.saveable.LocalSaveableStateRegistry provides null) {
                JournalSearch(query,{query=it},"群名或成员",horizontalPadding=0.dp,autoFocus=false,
                    onSearch={focus.clearFocus()})
            }
        }
        if(profiles==null)PeopleLoading()
        else LazyColumn(Modifier.weight(1f,fill=false),state=key(term){androidx.compose.foundation.lazy.rememberLazyListState()}) {
            if(shown.isEmpty())item { QuietText("没有匹配的群聊") }
            items(shown,key={it.first}) { pair ->
                val group=pair.second
                val removeLabel="移除常用群聊「${group.title}」"
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                    Box(Modifier.weight(1f).clip(journalFieldShape).combinedClickable(
                        role=Role.Button,onLongClickLabel=removeLabel,onLongClick={remove=pair},
                        onClick={
                            if(group.missing(profiles.keys).isNotEmpty())unlinked=group
                            else use(group,group.freshMembers(profiles.keys))
                        }
                    ).padding(vertical=14.dp)) { GroupPreview(group,profiles,true,term) }
                    IconButton({remove=pair}) {
                        JournalIcon(JournalIcons.Trash,removeLabel,Modifier.size(18.dp),tint=SecondaryInk)
                    }
                }
            }
        }
    }
    remove?.let { (id,group) -> RemoveChatGroup(id,group){remove=null} }
    if(profiles!=null)unlinked?.let { group ->
        val missing=group.missing(profiles.keys)
        if(missing.isEmpty()) LaunchedEffect(group) { unlinked=null }
        else JournalPrompt({unlinked=null},{Text("有成员已从人物中移除")},
            {TextButton({use(group,group.freshMembers(profiles.keys))}){Text("继续")}},
            text={Text("「${missing.joinToString("、"){it.name}}」在这次对话里只保留称呼。")},
            dismissButton={TextButton({unlinked=null}){Text("取消")}})
    }
}

@Composable
internal fun RemoveChatGroup(id:String,group:SavedChatGroup,close:()->Unit) {
    val prefs=groupPreferences()
    JournalPrompt(close,{Text("从常用群聊移除「${group.title}」？")},
        {TextButton({
            if(prefs.groups()[id]==group)prefs.edit().remove(id).apply()
            close()
        }){Text("移除")}},
        dismissButton={TextButton(close){Text("取消")}})
}
