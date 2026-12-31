package com.localdiary.android

import androidx.room.withTransaction
import com.localdiary.android.data.DiaryDatabase
import com.localdiary.android.data.Keepsake
import org.json.JSONArray
import org.json.JSONObject
import java.io.Serializable

// Only small, pending changes are stored alongside a local draft. No screenshot
// or avatar keys go in the diary text, share output or exported conversation.
internal class ChatHints(
    names:Map<String,String> = emptyMap(),
    avatars:Map<String,String> = emptyMap()
):Serializable {
    private val pending=PendingChatMemory(names,avatars)
    val names:Map<String,String> get()=pending.names
    val avatars:Map<String,String> get()=pending.avatars
    override fun equals(other:Any?)=other is ChatHints && names==other.names && avatars==other.avatars
    override fun hashCode()=31*names.hashCode()+avatars.hashCode()
    val empty get() = names.isEmpty() && avatars.isEmpty()
    fun only(ids:Set<String>) = ChatHints(names.filterKeys { it in ids },avatars.filterKeys { it in ids })
    fun json()=JSONObject().put("names",JSONObject(names)).put("avatars",JSONObject(avatars))
    companion object {
        fun read(row:JSONObject?)=ChatHints(row?.optJSONObject("names").entriesMap(),row?.optJSONObject("avatars").entriesMap())
    }
}

private fun JSONObject?.entriesMap():Map<String,String> = if(this==null) emptyMap()
    else keys().asSequence().associateWith { getString(it) }

internal data class PendingTopic(val id:String,val title:String,val icon:String?):Serializable
internal data class TopicChanges(
    val added:Set<String> = emptySet(), val removed:Set<String> = emptySet(),
    val created:List<PendingTopic> = emptyList()
):Serializable {
    fun contains(topic:Keepsake,key:String) = topic.id in added || (key in topic.recordKeys && topic.id !in removed)
    fun toggle(topic:Keepsake,key:String):TopicChanges {
        val id=topic.id
        val selected=contains(topic,key)
        return copy(added=if(!selected && key !in topic.recordKeys) added+id else added-id,
            removed=if(selected && key in topic.recordKeys) removed+id else removed-id)
    }
    fun json()=JSONObject().put("add",JSONArray(added)).put("remove",JSONArray(removed))
        .put("create",JSONArray().apply { for(t in created)put(JSONObject().put("id",t.id).put("title",t.title).put("icon",t.icon)) })
    companion object {
        fun read(row:JSONObject?):TopicChanges {
            if(row==null)return TopicChanges()
            val list=row.getJSONArray("create")
            return TopicChanges(row.strings("add").toSet(),row.strings("remove").toSet(),
                List(list.length()){ list.getJSONObject(it).run { PendingTopic(getString("id"),getString("title"),optString("icon").ifBlank{null}) } })
        }
    }
}

internal data class DiaryLinks(
    val topics:TopicChanges = TopicChanges(), val chats:Map<String,ChatHints> = emptyMap(), val wish:String? = null,
    val visitAdds:Set<String> = emptySet(), val visitRemoves:Set<String> = emptySet()
):Serializable {
    val empty get() = topics==TopicChanges() && chats.isEmpty() && wish==null && visitAdds.isEmpty() && visitRemoves.isEmpty()
    fun includesVisit(id:String, saved:Boolean) = id in visitAdds || (saved && id !in visitRemoves)
    fun toggleVisit(id:String, saved:Boolean):DiaryLinks {
        val selected = includesVisit(id,saved)
        return copy(visitAdds=if(!selected && !saved) visitAdds+id else visitAdds-id,
            visitRemoves=if(selected && saved) visitRemoves+id else visitRemoves-id)
    }
    fun withChat(id:String,hints:ChatHints)=copy(chats=if(hints.empty) chats-id else chats+(id to hints))
    fun json()=JSONObject().put("wish",wish).apply {
        if(visitAdds.isNotEmpty()) put("visitAdds",JSONArray(visitAdds))
        if(visitRemoves.isNotEmpty()) put("visitRemoves",JSONArray(visitRemoves))
    }.put("topics",topics.json()).put("chats",JSONObject().apply {
        for((id,hints) in chats)put(id,hints.json())
    })
    companion object {
        fun read(row:JSONObject?):DiaryLinks {
            val items=row?.optJSONObject("chats")
            return DiaryLinks(TopicChanges.read(row?.optJSONObject("topics")),
                items?.keys()?.asSequence()?.associateWith { ChatHints.read(items.optJSONObject(it)) }.orEmpty(),row?.optString("wish")?.ifBlank{null},
                row?.takeIf{it.has("visitAdds")}?.strings("visitAdds").orEmpty().toSet(),
                row?.takeIf{it.has("visitRemoves")}?.strings("visitRemoves").orEmpty().toSet())
        }
    }
}

// Batch edits only add links. Keep one write per destination even for a year of results.
internal suspend fun DiaryDatabase.collectRecords(keys:List<String>,changes:TopicChanges)=withTransaction {
    require(keys.isNotEmpty() && changes.removed.isEmpty())
    val dao=keepsakes()
    val destinations=changes.added.map { id ->
        val fresh=changes.created.find{it.id==id}
        val topic=dao.find(id) ?: fresh?.let { Keepsake(it.id,"topic",it.title,topicIcon=it.icon) }
        require(topic!=null && topic.kind=="topic")
        topic
    }
    val additions=linkedSetOf<String>()
    for(topic in destinations) additions.addAll(keys-topic.recordKeys.toHashSet())
    dao.checkNewLinks(additions)
    for(topic in destinations) {
        val merged=(topic.recordKeys+keys).distinct()
        if(merged!=topic.recordKeys)dao.save(topic.copy(recordKeys=merged))
    }
}

// Apply deltas against the latest version so an old draft cannot replace a topic's other records.
internal suspend fun DiaryDatabase.applyTopics(key:String,changes:TopicChanges)=withTransaction {
    val dao=keepsakes()
    for(id in changes.added+changes.removed){
        val topic=dao.find(id)?.takeIf{it.kind=="topic"} ?: continue
        val keys=if(id in changes.removed)topic.recordKeys-key else (topic.recordKeys+key).distinct()
        if(keys!=topic.recordKeys)dao.save(topic.copy(recordKeys=keys))
    }
    for(t in changes.created)if(t.id in changes.added && dao.find(t.id)==null)
        dao.save(Keepsake(t.id,"topic",t.title,recordKeys=listOf(key),topicIcon=t.icon))
}

internal suspend fun DiaryDatabase.commitDiaryLinks(id:String,text:String,changes:DiaryLinks) {
    if(changes.empty)return
    withTransaction {
        changes.wish?.let { key ->
            keepsakes().find(key)?.takeIf { it.kind=="wish" }?.let { row ->
                keepsakes().save(row.copy(recordKeys=(row.recordKeys+("diary/"+id)).distinct()))
            }
        }
        if(changes.topics!=TopicChanges())applyTopics("diary/"+id,changes.topics)
        for(visitId in changes.visitAdds + changes.visitRemoves) {
            val visit=personal().visit(visitId) ?: continue
            val key="diary/$id"
            val keys=if(visitId in changes.visitRemoves) visit.diaryKeys-key else (visit.diaryKeys+key).distinct()
            if(keys!=visit.diaryKeys) personal().save(visit.copy(diaryKeys=keys))
        }
        if(changes.chats.isNotEmpty()){
            // Resolve conflicts across all surviving conversations before learning
            // any names or avatars. The first block is not more authoritative.
            val names=mutableListOf<Pair<String,String>>()
            val avatars=mutableListOf<Pair<String,ChatAvatarKey>>()
            for(match in conversationPattern.findAll(text)){
                val hints=changes.chats[match.groupValues[1]] ?: continue
                val spoken=conversationLines(match.groupValues[4]).mapNotNull{it.author?.id}.toSet()
                val confirmed=hints.only(spoken)
                names+=confirmed.names.toList()
                for((person,encoded) in confirmed.avatars)
                    ChatAvatarKey.read(encoded)?.let{ avatars+=person to it }
            }
            rememberChatAliases(names,avatars,recordKey="diary/"+id)
        }
    }
}
