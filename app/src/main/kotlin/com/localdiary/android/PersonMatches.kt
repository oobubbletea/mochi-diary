package com.localdiary.android

import com.localdiary.android.data.Person

internal data class PersonMatches(val linked: List<PersonRecord>, val ambiguous: List<PersonRecord>,
    val meetingOnly: Set<String> = emptySet(), val present:List<PersonRecord> = emptyList())

// Keep the name pattern across edits. The picker and the saved-record view
// share the same spelling, ambiguity and speaker rules.
internal class PersonNameMatcher(people: List<Person>) {
    private val owners = mutableMapOf<String,MutableSet<String>>().apply {
        for (person in people) for (name in listOf(person.name) + person.aliases) {
            val token = name.trim().lowercase()
            if (token.isNotEmpty()) getOrPut(token) { mutableSetOf() }.add(person.id)
        }
    }
    val empty get() = owners.isEmpty()
    // Match the longest name at a position, so 林禾 does not also match a second person's 禾.
    private fun latinWord(c: Char) = c in 'a'..'z' || c in '0'..'9' || c == '_'
    private val pattern = if (empty) null else owners.keys.sortedByDescending(String::length).joinToString("|") { token ->
        (if (latinWord(token.first())) "(?<![a-z0-9_])" else "") + Regex.escape(token) +
            (if (latinWord(token.last())) "(?![a-z0-9_])" else "")
    }.toRegex(RegexOption.IGNORE_CASE)

    fun find(text: String, speakers: Set<String> = emptySet()): Pair<Set<String>, Set<String>> {
        val certain = speakers.toMutableSet()
        val possible = mutableSetOf<String>()
        if (pattern != null) for (hit in pattern.findAll(text)) {
            val ids = owners[hit.value.lowercase()] ?: continue
            if (ids.size == 1) certain.addAll(ids) else possible.addAll(ids)
        }
        return certain to possible
    }

    fun editorMatches(key: String, text: String): Set<String> = when {
        empty || text.isBlank() || key.startsWith("food/") -> emptySet()
        key.startsWith("diary/") || (key.startsWith("thought/") && conversationPattern.containsMatchIn(text)) ->
            find(text.diaryMentionText(), text.chatPersonIds()).first
        else -> find(text).first
    }
}

internal fun groupPersonRecords(people: List<Person>, records: List<PersonRecord>, includeMeetingOnly: Boolean = true): Map<String, PersonMatches> {
    val matcher = PersonNameMatcher(people)
    if (matcher.empty) return emptyMap()
    val linked = people.associate { it.id to mutableListOf<PersonRecord>() }
    val present = people.associate { it.id to mutableListOf<PersonRecord>() }
    val ambiguous = people.associate { it.id to mutableListOf<PersonRecord>() }
    val meetingOnly = people.associate { it.id to mutableSetOf<String>() }
    val mentions = people.associate { it.id to it.mentions.toSet() }
    val meetings = people.associate { it.id to it.meetings.toSet() }
    val excluded = people.associate { it.id to it.excluded.toSet() }
    for (record in records) {
        val (certain, possible) = matcher.find(record.mentionText ?: record.body, record.chatIds)
        for (p in people) when {
            record.key in mentions.getValue(p.id) -> linked.getValue(p.id).add(record)
            record.key in meetings.getValue(p.id) && (p.id in certain || p.id in possible) -> linked.getValue(p.id).add(record)
            record.key in meetings.getValue(p.id) && includeMeetingOnly -> {
                linked.getValue(p.id).add(record)
                meetingOnly.getValue(p.id).add(record.key)
            }
            record.key in excluded.getValue(p.id) -> continue
            p.id in certain -> linked.getValue(p.id).add(record)
            p.id in possible -> ambiguous.getValue(p.id).add(record)
            p.id in record.rosterIds -> present.getValue(p.id).add(record)
        }
    }
    return people.associate { it.id to PersonMatches(linked.getValue(it.id),ambiguous.getValue(it.id),meetingOnly.getValue(it.id),present.getValue(it.id)) }
}

