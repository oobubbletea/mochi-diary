package com.localdiary.android

import androidx.room.withTransaction
import com.localdiary.android.data.DiaryDatabase
import com.localdiary.android.data.Keepsake
import com.localdiary.android.data.KeepsakeDao

// Validate only newly made links. Existing links to the recycle bin are
// intentional and should work again if the original is restored.
internal suspend fun KeepsakeDao.checkNewLinks(added: Collection<String>) {
    if (added.isEmpty()) return
    val remaining = added.toMutableSet()
    // Each bind is used twice, once in each source table.
    added.map { it.substringAfter('/') }.distinct().chunked(400).forEach { ids ->
        remaining.removeAll(activeSources(ids).toSet())
    }
    if (remaining.isNotEmpty()) throw RecordChanged()
}

// A new link must still have a live, typed source. A fresh title, note or
// icon from another editor must not be overwritten, but a new completion
// date or an unrelated membership change should survive our own edits.
internal suspend fun DiaryDatabase.editCollection(before: Keepsake?, next: Keepsake) = withTransaction {
    require(next.kind == "topic" || next.kind == "wish")
    val dao = keepsakes()
    val current = dao.find(next.id)
    if (before == null) {
        if (current != null) {
            // A successful insert may outlive its editor during rotation.
            if (current.copy(createdAt = next.createdAt) != next) throw RecordChanged()
            return@withTransaction
        }
        dao.checkNewLinks(next.recordKeys)
        dao.save(next)
    } else {
        require(next.id == before.id && next.kind == before.kind)
        if (current == null || current.kind != before.kind || current.createdAt != before.createdAt ||
            current.title != before.title || current.note != before.note || current.topicIcon != before.topicIcon
        ) throw RecordChanged()
        val removed = before.recordKeys.toSet() - next.recordKeys.toHashSet()
        val added = next.recordKeys - before.recordKeys.toHashSet()
        if (added.isNotEmpty()) dao.checkNewLinks(added - current.recordKeys.toHashSet())
        val updated = current.copy(
            title = next.title, note = next.note,
            topicIcon = if (current.kind == "topic") next.topicIcon else current.topicIcon,
            recordKeys = ((current.recordKeys - removed) + added).distinct()
        )
        if (current != updated) dao.save(updated)
    }
}
