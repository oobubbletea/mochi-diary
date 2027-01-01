package com.localdiary.android

import com.localdiary.android.data.FoodKind
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.time.LocalDate
import java.time.ZonedDateTime
import java.util.UUID

// Body and pending conversations share a key. Never offer half of a broken
// pair to an editor: its first autosave would replace the other half.
internal class ReadableDraft(
    val body: JSONObject?, val chat: JSONObject?, val day: LocalDate?, val momentDay: LocalDate?
) {
    val updated = maxOf(body?.optLong("updatedAt") ?: 0L, chat?.optLong("updatedAt") ?: 0L)
}

private val draftUnicodeEscape = Regex("""\\u([0-9a-fA-F]{4})""")

// A malformed or truncated draft can still be the last owner of a photo.
// Consider both the stored text and JSON escapes without having to parse it.
internal fun unusedByDrafts(snapshot: Map<String, *>, refs: Collection<String>): Set<String> {
    val unused = refs.toMutableSet()
    for (value in snapshot.values) {
        if (unused.isEmpty()) break
        fun protect(text: String) {
            unused.removeAll { it in text }
            if (unused.isNotEmpty() && "\\u" in text) {
                val decoded = draftUnicodeEscape.replace(text) { it.groupValues[1].toInt(16).toChar().toString() }
                unused.removeAll { it in decoded }
            }
        }
        when (value) {
            is String -> protect(value)
            is Set<*> -> value.filterIsInstance<String>().forEach(::protect)
        }
    }
    return unused
}

private fun draftObject(value: Any?): JSONObject? {
    if (value == null) return null
    require(value is String)
    val input = JSONTokener(value)
    val row = input.nextValue()
    require(row is JSONObject && input.nextClean() == '\u0000')
    return row
}

private fun JSONObject.draftDay() =
    if (has("day")) LocalDate.ofEpochDay(get("day").toString().toLong()) else null

private fun JSONObject.checkText(vararg fields: String) {
    for (key in fields) if (has(key)) require(get(key) is String)
}

private fun JSONObject.checkLocalBody(key: String) {
    checkText("body", "title", "start", "manualTime", "kind")
    if (!has("photos")) {
        // Some early, text-only drafts predate the attachment list.
        require((has("body") || has("title")) && !has("source") && !has("sourceIndex") && !has("traySlots") && !has("trayTail"))
        put("photos", JSONArray())
    }
    val refs = getJSONArray("photos")
    for (index in 0 until refs.length()) {
        val ref = refs.get(index)
        require(ref is String && ref.isNotBlank())
        if (ref.startsWith("draft:")) UUID.fromString(ref.removePrefix("draft:"))
    }
    for (field in listOf("moods", "added", "removed", "previous")) if (has(field)) {
        val array = getJSONArray(field)
        for (i in 0 until array.length()) require(array.get(i) is String)
    }
    if (has("photoOffsets")) getJSONArray("photoOffsets")
    checkDraftMedia(key)
    if (has("dialogue")) require(getString("dialogue").validThoughtDialogue())
    if (key.startsWith("moment/")) {
        // The shared document editor reads these even for non-diary entries.
        if (has("trayTail")) attachedPhotos()
        if (has("traySlots")) trayPhotos()
        if (has("photoOffsets")) photoOffsets()
    }
    if (has("links")) {
        val links = getJSONObject("links")
        if (links.has("topics")) TopicChanges.read(links.getJSONObject("topics"))
        for(field in listOf("visitAdds","visitRemoves")) if(links.has(field)) {
            val ids=links.getJSONArray(field)
            for(i in 0 until ids.length()) require(ids.get(i) is String && ids.getString(i).isNotBlank())
        }
    }
    optString("kind").takeIf { it.isNotEmpty() }?.let(FoodKind::valueOf)
}

private fun JSONObject.checkLocalChats() {
    val items = getJSONObject("items")
    for (slot in items.keys()) {
        val entry = items.getJSONObject(slot)
        entry.checkText("name", "scene", "input")
        if (entry.has("mine")) entry.getBoolean("mine")
        if (!entry.has("lines")) continue // Older unsent inputs may have no transcript.
        val lines = entry.getJSONArray("lines")
        for (i in 0 until lines.length()) {
            val line = lines.getJSONArray(i)
            line.getBoolean(0)
            require(line.get(1) is String)
        }
    }
}

// Null means damaged. An absent draft is a valid, empty pair for a new editor.
internal fun readDraftPair(key: String, rawBody: Any?, rawChat: Any?): ReadableDraft? = try {
    checkedDraftPair(key, draftObject(rawBody), draftObject(rawChat))
} catch (_: Exception) {
    null
} catch (_: StackOverflowError) {
    // Android's JSONTokener recursively descends into arrays and objects.
    null
}

// Apply the same checks to incoming drafts before allocating new attachment IDs.
// Legacy pending messages may legitimately be undated.
internal fun checkedDraftPair(key: String, body: JSONObject?, chat: JSONObject?): ReadableDraft {
    require(key.isNotBlank() && !key.startsWith("chats/"))
    val day = body?.draftDay()
    val chatDay = chat?.draftDay()
    body?.checkLocalBody(key)
    chat?.checkLocalChats()
    fun time(field: String) = body?.optString(field)?.takeIf { it.isNotEmpty() }?.let {
        val time = ZonedDateTime.parse(it)
        time.toInstant().toEpochMilli() // The moment editor stores this value as a Long.
        time.toLocalDate()
    }
    // Check both timestamps: the editor also parses start when manualTime wins.
    val start = time("start")
    return ReadableDraft(body, chat, day ?: chatDay, time("manualTime") ?: start)
}
