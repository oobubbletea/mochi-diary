package com.localdiary.android

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.ZonedDateTime

// A new note uses the live clock. On a later day keep the time shown by the
// draft box as a fallback, leaving manual and photo times free to override it.
internal fun JSONObject.quickDraftStart(now: ZonedDateTime = ZonedDateTime.now()): ZonedDateTime? {
    optString("start").takeIf { it.isNotBlank() }?.let { return ZonedDateTime.parse(it) }
    val updated = optLong("updatedAt").takeIf { it > 0 } ?: return null
    val written = Instant.ofEpochMilli(updated).atZone(now.zone)
    return written.takeUnless { it.toLocalDate() == now.toLocalDate() }
}

// Text-only quick drafts may predate the attachment list. Keep validation strict
// for existing arrays and for records that explicitly refer to a photo.
internal fun JSONObject.withQuickDefaults(key: String) = apply {
    if (isQuickDraft(key) && has("body") && !has("photos") && !has("source") && !has("sourceIndex")) {
        put("photos", JSONArray())
    }
}

// Compare and open old drafts in the same form. A caret is relative to its
// text run, so the title usually moves only the caret before the first photo.
internal fun JSONObject.mergeDraftTitle(): Boolean {
    val title = optString("title")
    if (title.isEmpty()) return false
    val body = optString("body")
    val offsets = photoOffsets()
    val content = com.localdiary.android.data.mergeDiaryTitle(title, body, offsets)
    optJSONArray("position")?.let { position ->
        val run = position.optInt(0, -1)
        if (run in 0..offsets.size && position.length() >= 2) {
            val oldStart = offsets.getOrNull(run - 1) ?: 0
            val start = content.offsets.getOrNull(run - 1) ?: 0
            val end = content.offsets.getOrNull(run) ?: content.body.length
            val shift = content.body.length - body.length + oldStart - start
            position.put(1, (position.optInt(1) + shift).coerceIn(0, end - start))
        }
    }
    put("body", content.body)
    put("photoOffsets", JSONArray(content.offsets))
    remove("title")
    return true
}

// Unplaced photos share the draft attachment list, so backup, restore and cleanup
// handle them exactly once. Indexes keep the tray order when restore rewrites IDs.
internal fun JSONObject.attachedPhotos(): List<String> {
    val refs = strings("photos")
    val count = optInt("trayTail")
    require(count in 0..refs.size)
    return refs.dropLast(count)
}

internal fun JSONObject.trayPhotos(): List<String> {
    val slots = optJSONArray("traySlots") ?: return emptyList()
    val refs = strings("photos")
    return List(slots.length()) { refs[slots.getInt(it)] }
}

internal class DiaryDrafts(internal val photos: com.localdiary.android.data.LocalPhotos) {
    constructor(app: DiaryApplication) : this(app.photos)
    private val prefs = photos.draftPreferences
    // A share or widget can open over an editing activity. Keep open drafts out
    // of the second editor, including while the first activity is stopped.
    private val editors = androidx.compose.runtime.mutableStateMapOf<String, Int>()
    fun enterEditor(key: String) { editors[key] = (editors[key] ?: 0) + 1 }
    fun leaveEditor(key: String) {
        val count = editors[key] ?: return
        if (count == 1) editors.remove(key) else editors[key] = count - 1
    }
    private val writers = androidx.compose.runtime.mutableStateMapOf<String, Boolean>()
    fun isEditing(key: String) = key in editors || key in writers
    // All claims and releases happen on the main thread. Open pickers also
    // observe this map while the prior editor is being recreated.
    fun beginWrite(key: String): Boolean {
        if (key in writers || isDamaged(key)) return false
        writers[key] = true
        return true
    }
    fun endWrite(key: String) { writers.remove(key) }
    fun writing(key: String) = key in writers
    fun rawDraft(key: String) = prefs.getString(key, null) to prefs.getString(chatsKey(key), null)
    internal fun readPair(key: String): ReadableDraft? = try {
        val (body, chat) = rawDraft(key)
        readDraftPair(key, body, chat)
    } catch (_: ClassCastException) {
        null // Non-string SharedPreferences values aren't empty drafts.
    }
    fun isDamaged(key: String) = readPair(key) == null

    // A short-lived undo holds references only. Never duplicate a photo or a recording.
    private val held = mutableMapOf<String, Set<String>>()
    fun holdForUndo(key: String, refs: Collection<String>) {
        val next = refs.filterTo(mutableSetOf()) { it.startsWith("draft:") }
        // A draft-box deletion in a second window runs on the IO dispatcher.
        val old = synchronized(held) {
            if (next.isEmpty()) held.remove(key) else held.put(key, next)
        }
        if (!old.isNullOrEmpty()) discardUnused(old.toMutableSet())
    }

    private fun writeChanged(key: String, value: JSONObject) {
        val stored = readPair(key.removePrefix("chats/")) ?: return
        val old = if (key.startsWith("chats/")) stored.chat else stored.body
        val timestamp = old?.remove("updatedAt")
        value.remove("updatedAt")
        // While typing, a changed body rules out a no-op without having to encode
        // the entire old and new diary twice on every keystroke.
        val position = value.remove("position")
        val previous = old?.remove("position")
        val same = old != null && old.optString("body") == value.optString("body") &&
            old.toString() == value.toString()
        if (same && previous?.toString() == position?.toString()) return
        if (position != null) value.put("position", position)
        // Moving the caret alone should not reorder unfinished entries.
        value.put("updatedAt", if (same && timestamp != null) timestamp else System.currentTimeMillis())
        val edit = prefs.edit().putString(key, value.toString())
        val before = old?.optJSONArray("photos")
        val after = value.optJSONArray("photos")
        if (before == null || after == null || before.toString() == after.toString()) {
            edit.apply()
            return
        }
        val removed = draftRefs(before)
        for (i in 0 until after.length()) removed.remove(after.getString(i))
        if (removed.isEmpty()) edit.apply()
        else if (edit.commit()) discardUnused(removed)
    }

    // An editor keeps its key when redated, even if another draft already uses the target day.
    // "new" is the single draft slot used by earlier versions.
    fun unfinished(kind: RecordKind, day: java.time.LocalDate? = null): List<DraftSummary> =
        draftSummaries(prefs.all, emptyMap()).filter {
            !isEditing(it.key) && (day == null || it.day == day) && when (kind) {
                RecordKind.Thought -> isQuickDraft(it.key)
                RecordKind.Food -> isFoodDraft(it.key.removePrefix("moment/")) && it.key.startsWith("moment/")
                RecordKind.Diary -> isNewDiaryDraft(it.key)
            }
        }

    // The inventory includes active drafts. Only the picker excludes editors
    // that are still on screen, even during a closing transition.
    fun availableDiaryKeys(day: Long) = newKeysForDay(day).filterNot(::isEditing)

    fun newKeysForDay(day: Long): List<String> {
        val snapshot = prefs.all
        return snapshot.keys.asSequence().map { it.removePrefix("chats/") }.filter(::isNewDiaryDraft).distinct()
            .filter { key ->
                val draft = readDraftPair(key, snapshot[key], snapshot[chatsKey(key)]) ?: return@filter false
                draft.day?.toEpochDay() == day || (key == "new" && draft.day == null && draft.body != null)
            }.sorted().toList()
    }

    fun diaryChoices(keys: Collection<String>): List<DraftSummary> {
        val selected=keys.toSet()
        return draftSummaries(prefs.all.filterKeys { it.removePrefix("chats/") in selected },emptyMap())
    }

    fun updateConversationDay(record: String, day: Long) {
        val key = chatsKey(record)
        if (!prefs.contains(key)) return
        val chat = readPair(record)?.chat ?: return
        if (!chat.has("day") || chat.getLong("day") != day) writeChanged(key, chat.put("day", day))
    }
    fun read(key: String): JSONObject? = readPair(key)?.body?.apply {
        if (mergeDraftTitle()) prefs.edit().putString(key, toString()).apply()
    }
    fun write(key: String, day: Long, body: String, photos: List<String>, moods: List<String>, place: Place?, offsets: List<Int> = emptyList(), previous: List<String>? = null, weather: String? = null, tray: List<String> = emptyList(),
              added:List<String> = emptyList(), removed:List<String> = emptyList(),
              position:IntArray?=null,crops:Map<String,String> = emptyMap(),lettering:String="",links:DiaryLinks=DiaryLinks(),
              photoReceipt:String?=null, baseVersion:String?=null) {
        val obj = JSONObject().put("day",day).put("body",body)
        obj
            .put("photoOffsets",JSONArray(offsets)).put("photos",JSONArray(photos)).put("moods",JSONArray(moods)).put("weather",weather.orEmpty())
            .put("lat",place?.lat).put("lon",place?.lon).put("place",place?.name)
        if (tray.isNotEmpty()) {
            val all = photos + (tray - photos.toSet())
            val slots = all.withIndex().associate { it.value to it.index }
            obj.put("photos", JSONArray(all)).put("trayTail", all.size - photos.size)
                .put("traySlots", JSONArray(tray.map { slots.getValue(it) }))
        }
        if(previous!=null) obj.put("previous",JSONArray(previous))
        if(added.isNotEmpty()) obj.put("added",JSONArray(added))
        if(removed.isNotEmpty()) obj.put("removed",JSONArray(removed))
        obj.putCropLinks(crops)
        obj.put("lettering",lettering)
        if(!links.empty)obj.put("links",links.json())
        if(position!=null)obj.put("position",JSONArray(position.toList()))
        if (photoReceipt != null) obj.put("photoReceipt", photoReceipt)
        if (baseVersion != null) obj.put("baseVersion", baseVersion)
        writeChanged(key, obj)
    }
    fun writeMoment(key: String, data: JSONObject) {
        val source = data.optString("source")
        if (source.isNotEmpty() && data.has("photos") && source !in data.strings("photos")) {
            data.remove("source")
            data.remove("sourceIndex")
        }
        writeChanged(key, data)
    }


    private fun chatsKey(record: String) = "chats/" + record

    fun hasConversations(record: String) = prefs.contains(chatsKey(record)) && !isDamaged(record)

    fun conversationChoices(record: String): List<ChatContinuation> {
        val items = readPair(record)?.chat?.getJSONObject("items") ?: return emptyList()
        return items.keys().asSequence().map { slot ->
            val entry = items.getJSONObject(slot)
            val lines = entry.optJSONArray("lines")
            val pending = entry.optString("input").trim()
            val snippet = pending.ifBlank {
                lines?.optJSONArray(lines.length() - 1)?.optString(1).orEmpty().trim()
            }
            val name = entry.optString("name").trim().ifBlank { entry.optString("scene").trim() }
            ChatContinuation(slot, name.ifBlank { "未命名对话" }, snippet.lineSequence().first().take(60))
        }.sortedByDescending { it.slot == NEW_CONVERSATION }.toList()
    }

    fun conversationDay(record: String): Long? = readPair(record)?.chat?.takeIf { it.has("day") }?.getLong("day")

    fun conversation(record: String, slot: String): ChatDraft? {
        val draft = readPair(record)?.chat?.getJSONObject("items")?.optJSONObject(slot) ?: return null
        val lines = draft.optJSONArray("lines") ?: JSONArray()
        val members=draft.optJSONArray("members").readRoster()
        return ChatDraft(draft.optString("name"), draft.optString("scene"), List(lines.length()) { i ->
            val line = lines.getJSONArray(i)
            ChatLine(line.getBoolean(0), line.getString(1),members.find{it.id==line.optString(2)})
        }, draft.optString("input"), draft.optBoolean("mine"),members,draft.optString("speaker"),ChatHints.read(draft.optJSONObject("hints")))
    }

    fun saveConversation(record: String, day: Long, slot: String, draft: ChatDraft?) {
        val key = chatsKey(record)
        val stored = readPair(record) ?: return
        val old = stored.chat
        if (old == null && draft == null) return
        val items = old?.getJSONObject("items") ?: JSONObject()
        if (draft == null) items.remove(slot) else {
            val lines = JSONArray()
            draft.lines.forEach { lines.put(JSONArray().put(it.mine).put(it.text).put(it.author?.id.orEmpty())) }
            items.put(slot, JSONObject().put("name", draft.name).put("scene", draft.scene)
                .put("members",draft.members.rosterJson()).put("speaker",draft.speaker)
                .put("hints",draft.hints.json()).put("lines", lines).put("input", draft.input).put("mine", draft.mine))
        }
        if (items.length() == 0) prefs.edit().remove(key).apply()
        else writeChanged(key, JSONObject().put("day", day).put("items", items))
    }

    // SharedPreferences.commit waits for outstanding apply calls to reach disk.
    suspend fun flushPending() = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        check(prefs.edit().commit()) { "无法写入草稿" }
    }

    // Move an uninserted chat and retire the saved body in one preference
    // update. Never overwrite a separate chat already attached to the target.
    suspend fun finishSaved(key: String, chatTarget: String?) {
        val stored = checkNotNull(readPair(key))
        val edit = prefs.edit().remove(key)
        when {
            chatTarget == null -> edit.remove(chatsKey(key))
            chatTarget != key && stored.chat != null && !prefs.contains(chatsKey(chatTarget)) &&
                !isDamaged(chatTarget) && !isEditing(chatTarget) -> {
                edit.putString(chatsKey(chatTarget), prefs.getString(chatsKey(key), null))
                    .remove(chatsKey(key))
            }
        }
        val candidates = draftRefs(stored.body?.optJSONArray("photos"))
        // Publish now, without yielding between the snapshot check and removal.
        // A commit waits for pending apply writes before we forget the receipt.
        edit.apply()
        flushPending()
        if (candidates.isNotEmpty()) discardUnused(candidates)
    }

    fun clear(key: String) = removeDraft(key, includeChat = true)
    fun clearBody(key: String) = removeDraft(key, includeChat = false)

    private fun removeDraft(key: String, includeChat: Boolean) {
        val stored = readPair(key) ?: return
        if (stored.body == null && (!includeChat || stored.chat == null)) return
        val edit = prefs.edit().remove(key)
        if (includeChat) edit.remove(chatsKey(key))
        val refs = stored.body?.optJSONArray("photos")
        val candidates = draftRefs(refs)
        // The draft box also retires bare original IDs immediately after clear().
        // Persist removal first, even if no staged attachments are involved.
        if (candidates.isEmpty() && (!includeChat || refs == null || refs.length() == 0)) {
            edit.apply()
            return
        }
        check(edit.commit()) { "无法移除草稿" }
        discardUnused(candidates)
    }

    private fun draftRefs(refs: JSONArray?): MutableSet<String> = mutableSetOf<String>().apply {
        if (refs != null) for (i in 0 until refs.length()) {
            val ref = refs.getString(i)
            if (ref.startsWith("draft:")) add(ref)
        }
    }

    // Only release staged files after the updated reference list is durable.
    private fun discardUnused(candidates: MutableSet<String>) {
        synchronized(held) { held.values.forEach { candidates.removeAll(it) } }
        if (candidates.isEmpty()) return
        val unused = unusedByDrafts(prefs.all, candidates)
        unused.forEach(photos::discardDraftPhoto)
    }
}

internal fun isQuickDraft(key:String) = key=="quick" || key.startsWith("quick/")
internal fun isFoodDraft(id:String) = id=="new-food" || id.startsWith("new-food/")
internal fun freshMomentKey(kind:RecordKind) =
    (if(kind==RecordKind.Thought) "quick/" else "moment/new-food/") + java.util.UUID.randomUUID()

internal fun isNewDiaryDraft(key: String) = key == "new" || key.startsWith("new-diary/")

internal data class ChatDraft(val name: String, val scene: String, val lines: List<ChatLine>, val input: String, val mine: Boolean,
    val members:List<ChatMember> = emptyList(),val speaker:String="",val hints:ChatHints=ChatHints())
