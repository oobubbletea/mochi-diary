package com.localdiary.android

import android.content.SharedPreferences
import com.localdiary.android.data.Person
import org.json.JSONObject
import java.io.Serializable
import java.util.WeakHashMap

// A stopped editor or its undo history may still hold an earlier confirmation.
// Track only live instances. Never keep a blacklist of forgotten names or faces.
internal class PendingChatMemory(names:Map<String,String>,avatars:Map<String,String>):Serializable {
    @Volatile var names=names
        private set
    @Volatile var avatars=avatars
        private set

    init {
        if(names.isNotEmpty() || avatars.isNotEmpty())synchronized(live){live[this]=Unit}
    }

    companion object {
        private val live=WeakHashMap<PendingChatMemory,Unit>()

        fun forget(id:String,name:(String)->Boolean,avatar:(String)->Boolean)=synchronized(live) {
            for(pending in live.keys){
                if(pending.names[id]?.let(name)==true)pending.names=pending.names-id
                if(pending.avatars[id]?.let(avatar)==true)pending.avatars=pending.avatars-id
            }
        }
    }
}

// Run alongside the editor's other draft writes on the main thread. Change the
// pending suggestions only, leaving the conversation, links and timestamps alone.
internal fun SharedPreferences.forgetChatMemory(before:Person,after:Person) {
    val id=before.id
    val kept=after.aliases+after.name
    val names=(before.aliases+before.name).filterNot { old->kept.any{it.trim().equals(old.trim(),true)} }
    val avatars=(before.chatAvatars-after.chatAvatars.toSet()).mapNotNull(ChatAvatarKey::read)
    if(names.isEmpty() && avatars.isEmpty())return
    fun name(value:String)=names.any{it.trim().equals(value.trim(),true)}
    fun avatar(value:String)=avatars.isNotEmpty() && ChatAvatarKey.read(value)?.let{key->
        avatars.any{it.similar(key)}
    }==true
    PendingChatMemory.forget(id,::name,::avatar)
    val edits=edit()
    var changed=false
    for((key,raw) in all){
        if(raw !is String || id !in raw || ("\"hints\"" !in raw && "\"chats\"" !in raw))continue
        val row=runCatching{JSONObject(raw)}.getOrNull() ?: continue
        val nested=key.startsWith("chats/")
        val items=(if(nested)row.optJSONObject("items") else row.optJSONObject("links")?.optJSONObject("chats"))
            ?: continue
        var dirty=false
        for(slot in items.keys().asSequence().toList()){
            val entry=items.optJSONObject(slot) ?: continue
            val hints=if(nested)entry.optJSONObject("hints") ?: continue else entry
            val aliases=hints.optJSONObject("names")
            val faces=hints.optJSONObject("avatars")
            if(aliases!=null && name(aliases.optString(id))){aliases.remove(id);dirty=true}
            if(faces!=null && avatar(faces.optString(id))){faces.remove(id);dirty=true}
            if(!nested && aliases?.length()==0 && faces?.length()==0)items.remove(slot)
        }
        if(dirty){edits.putString(key,row.toString());changed=true}
    }
    if(changed)edits.apply()
}
