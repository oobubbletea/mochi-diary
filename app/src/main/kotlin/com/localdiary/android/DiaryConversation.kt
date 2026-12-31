package com.localdiary.android

import java.io.Serializable
import java.util.UUID

internal data class ChatMember(val id:String,val name:String):Serializable

// Extra labels belong to the UI, never to a person's name, a remembered
// nickname, a message or a preset. Resolve clashes in the original roster order.
internal fun List<ChatMember>.speakerLabels():Map<String,String> {
    val labels=mutableMapOf<String,String>()
    for ((name,group) in groupBy { it.name }) {
        if(group.size==1) {
            labels[group.single().id]=name
            continue
        }
        val (guests,linked)=group.partition { it.id.startsWith("guest:") }
        guests.forEachIndexed { i,m ->
            labels[m.id]=if(guests.size==1)"$name（临时）" else "$name（临时 ${i+1}）"
        }
        linked.forEachIndexed { i,m ->
            labels[m.id]=if(linked.size==1)name else "$name（${i+1}）"
        }
    }
    return labels
}

internal fun List<ChatMember>.defaultChatTitle():String {
    val names=map { it.name }
    return if(names.distinct().size<names.size)"${names.first()}等${size}人" else names.joinToString("、")
}

// Only the original profile can supply extra search terms. A temporary
// speaker (or a deleted person's namesake) is never a profile match.
internal fun ChatMember.matchesChatSearch(term:String, profiles:Map<String,com.localdiary.android.data.Person>?):Boolean {
    if (name.contains(term,ignoreCase=true)) return true
    if (id.startsWith("guest:")) return false
    val person=profiles?.get(id) ?: return false
    return person.name.contains(term,true) || person.aliases.any { it.contains(term,true) }
}

internal data class ChatLine(val mine: Boolean, val text: String,val author:ChatMember?=null) : Serializable {
    val speaker get() = if (mine) "我" else author?.name ?: "对方"
    fun displaySpeaker(labels:Map<String,String>)=if(mine || author==null)speaker else labels[author.id] ?: speaker
}

private const val rosterPrefix="> 参与人："
internal fun List<ChatMember>.rosterJson()=org.json.JSONArray().also { rows->
    for(m in this)rows.put(org.json.JSONArray().put(m.id).put(m.name))
}
internal fun org.json.JSONArray?.readRoster():List<ChatMember> {
    if(this==null)return emptyList()
    return (0 until length()).mapNotNull { i->
        val row=optJSONArray(i) ?: return@mapNotNull null
        ChatMember(row.optString(0),row.optString(1)).takeIf{it.id.isNotBlank() && it.name.isNotBlank()}
    }.distinctBy{it.id}
}
internal fun conversationMembers(content:String):List<ChatMember> {
    if(!content.startsWith(rosterPrefix))return emptyList()
    return runCatching {org.json.JSONArray(content.substringBefore('\n').removePrefix(rosterPrefix)).readRoster()}
        .getOrDefault(emptyList())
}
// Only the roster stores person IDs. Preserve message text, literal names, line
// breaks and speaker indices byte-for-byte. Offsets after a roster may move.
internal fun DiaryPhotoLayout.relinkChatMembers(
    resolve: (String) -> String,
    onShift: (run: Int, end: Int, delta: Int) -> Unit = { _, _, _ -> }
): DiaryPhotoLayout {
    if (runs.none { rosterPrefix in it }) return this
    val updated = runs.mapIndexed { run, text ->
        conversationPattern.replace(text) { match ->
            val content = match.groups[4] ?: return@replace match.value
            val line = content.value.substringBefore('\n')
            if (!line.startsWith(rosterPrefix)) return@replace match.value
            val rows = runCatching { org.json.JSONArray(line.removePrefix(rosterPrefix)) }
                .getOrNull() ?: return@replace match.value
            // Do not rebuild the roster via readRoster(), which filters and deduplicates
            // rows. An index in an old message must still refer to exactly the same row.
            val members = rows.readRoster()
            if (members.size != rows.length()) return@replace match.value
            val linked = members.map { resolve(it.id) }
            if (linked.indices.all { linked[it] == members[it].id }) return@replace match.value
            require(linked.distinct().size == members.size) { "对话成员冲突，请核对人物" }
            linked.forEachIndexed { index, id -> rows.getJSONArray(index).put(0, id) }
            val start = content.range.first
            val end = start + line.length
            val header = rosterPrefix + rows
            onShift(run, end, header.length - (end - start))
            match.value.replaceRange(start - match.range.first, end - match.range.first, header)
        }
    }
    return if (updated == runs) this else copy(runs = updated)
}

internal fun String.chatPersonIds()=if(rosterPrefix !in this) emptySet() else
    conversationPattern.findAll(this).flatMap { conversationLines(it.groupValues[4]) }
        .mapNotNull { it.author?.id }.toSet()

internal fun String.chatRosterIds()=if(rosterPrefix !in this) emptySet() else
    conversationPattern.findAll(this).flatMap { conversationMembers(it.groupValues[4]) }.map { it.id }.toSet()

internal fun List<ChatLine>.anonymousChat():List<ChatLine> {
    val speakers=mapNotNull{it.author?.id}.distinct()
    return map {line->
        val number=speakers.indexOf(line.author?.id)
        val label=if(speakers.size>1 && number>=0)"朋友${number+1}　" else ""
        ChatLine(line.mine,label+line.text)
    }
}

// Standard Markdown quotations stay readable outside the app. Continuations have
// their own prefix so literal speaker labels in a message cannot start a new turn.
internal val conversationPattern = Regex("""\n<!-- diary-chat:([a-f0-9-]{36}) -->\n(?:> 聊天对象：([^\r\n]*)\n)?(?:> 对话场景：([^\r\n]*)\n)?(.*?)\n<!-- /diary-chat -->\n""",RegexOption.DOT_MATCHES_ALL)

internal fun conversationLines(content: String): List<ChatLine> {
    val lines = mutableListOf<ChatLine>()
    val members=conversationMembers(content)
    var author:ChatMember?=null
    var mine = false
    var message: StringBuilder? = null
    for (row in content.lineSequence().drop(if(members.isEmpty())0 else 1)) {
        when {
            row.startsWith("> 我：") || row.startsWith("> 对方：") || row.startsWith("> @") -> {
                message?.let { lines += ChatLine(mine,it.toString(),author) }
                author=if(row.startsWith("> @"))members.getOrNull(row.substringAfter('@').substringBefore('：').toIntOrNull() ?: -1)
                    ?: return emptyList() else null
                mine = row.startsWith("> 我：")
                message = StringBuilder(row.substringAfter('：'))
            }
            row.startsWith(">   ") && message != null -> message.append('\n').append(row.drop(4))
            else -> return emptyList()
        }
    }
    message?.let { lines += ChatLine(mine,it.toString(),author) }
    return lines
}

internal fun DiaryPhotoLayout.writeConversation(run: Int, from: Int, until: Int, id: String, messages: List<ChatLine>, partnerName: String = "", scene: String = "",members:List<ChatMember> = emptyList()): DiaryPhotoLayout {
    val block = if (messages.isEmpty()) "" else buildString {
        append("\n<!-- diary-chat:").append(UUID.fromString(id)).append(" -->\n")
        val name = partnerName.lineSequence().joinToString(" ").trim()
        if (name.isNotEmpty()) append("> 聊天对象：").append(name).append('\n')
        val context = scene.lineSequence().joinToString(" ").trim()
        if (context.isNotEmpty()) append("> 对话场景：").append(context).append('\n')
        val roster=(members+messages.mapNotNull{it.author}).distinctBy{it.id}
        if(roster.isNotEmpty()) append(rosterPrefix).append(roster.rosterJson()).append('\n')
        for (message in messages) {
            val label=if(!message.mine && message.author!=null)"@"+roster.indexOfFirst{it.id==message.author.id} else message.speaker
            append("> ").append(label).append("：")
            append(message.text.lineSequence().joinToString("\n>   ")).append('\n')
        }
        append("<!-- /diary-chat -->\n")
    }
    val value = runs[run]
    var start = from.coerceIn(0,value.length)
    if (start in 1 until value.length && value[start].isLowSurrogate() && value[start-1].isHighSurrogate()) start++
    return write(run,value.replaceRange(start,until.coerceIn(start,value.length),block))
}
