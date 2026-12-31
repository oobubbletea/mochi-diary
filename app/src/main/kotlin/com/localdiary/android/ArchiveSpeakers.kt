package com.localdiary.android

import com.localdiary.android.data.*
import org.json.JSONArray
import org.json.JSONObject
import java.util.zip.ZipFile

// Keep the archived revision for conflict decisions and deterministic copy IDs.
// Only structured references change, never the words or pictures in a snapshot.
internal fun DiaryEntry.relinkSources(link: (String) -> String): DiaryEntry {
    if ("diary-moment:" !in markdown) return this
    return rewriteLayout { it.relinkMomentSources(link) }
}

internal fun DiaryEntry.relinkSpeakers(resolve: (String) -> String): DiaryEntry {
    if ("diary-chat:" !in markdown) return this
    return rewriteLayout { it.relinkChatMembers(resolve) }
}

private inline fun DiaryEntry.rewriteLayout(edit: (DiaryPhotoLayout) -> DiaryPhotoLayout): DiaryEntry {
    val layout = DiaryPhotoLayout.from(markdown, photos, photoOffsets)
    val next = edit(layout)
    if (next === layout) return this
    return copy(markdown = next.body, photoOffsets = if (photoOffsets.isEmpty()) emptyList() else next.offsets)
}

internal fun DiaryVersion.relinkReferences(plan: RestorePlan): DiaryVersion {
    val row = JSONObject(content)
    val offsets = row.getJSONArray("offsets")
    val layout = DiaryPhotoLayout.from(row.getString("body"), photos, List(offsets.length()) { offsets.getInt(it) })
    val next = layout.relinkMomentSources(plan::link).relinkChatMembers(plan::person)
    if (next === layout) return this
    row.put("body", next.body)
    if (offsets.length() > 0) row.put("offsets", JSONArray(next.offsets))
    return copy(content = row.toString())
}

// A person can explicitly refer to a diary which itself links to that person.
// During a repeat import their new diary ID is not yet known. Recognise only
// deterministic copies of the same archived profile, and still compare the
// complete diary (including photos, formatting, text, and the resulting roster).
internal class PriorSpeakerCopies(private val zip: ZipFile, private val dao: PersonalDao) {
    private val people by lazy {
        if (zip.getEntry("personal.json") == null) emptyMap() else {
            val rows = JSONObject(zip.document("personal.json")).getJSONArray("people")
            List(rows.length()) { rows.getJSONObject(it).personRow() }.associateBy { it.id }
        }
    }
    private val known = mutableMapOf<String, Set<String>>()

    private suspend fun copies(id: String): Set<String> {
        known[id]?.let { return it }
        val source = people[id] ?: return emptySet()
        val revision = versionOf(source.archiveRow().toString())
        val matches = mutableSetOf<String>()
        var index = 0
        while (true) {
            val candidateId = restoreCopyId("person/$id", revision, index++)
            // Match the allocator even when a reserved profile was removed locally.
            if (candidateId in people) continue
            val candidate = dao.person(candidateId) ?: break
            if (candidate.copy(id = id, mentions = source.mentions, meetings = source.meetings,
                    excluded = source.excluded) == source) matches += candidate.id
        }
        known[id] = matches
        return matches
    }

    suspend fun previous(incoming: DiaryEntry, local: DiaryEntry): DiaryEntry? {
        val original = incoming.markdown.chatRosterIds()
        if (original.isEmpty()) return null
        val saved = local.markdown.chatRosterIds()
        val replacements = mutableMapOf<String, String>()
        for (id in original - saved) {
            val copy = copies(id).intersect(saved).singleOrNull() ?: return null
            replacements[id] = copy
        }
        if (replacements.isEmpty()) return null
        return incoming.relinkSpeakers { replacements[it] ?: it }
    }
}
