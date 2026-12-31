package com.localdiary.android

import androidx.room.withTransaction
import com.localdiary.android.data.DiaryDatabase
import com.localdiary.android.data.LocalPhotos
import com.localdiary.android.data.Person
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// A topic or meeting can change in another window before its flow reaches
// this screen. Validate only the records which actually appear on the strip.
internal suspend fun DiaryDatabase.boothSourcesMatch(
    rows: List<DayPhoto>, person: Person? = null, topicId: String? = null
): Boolean {
    if (rows.size !in 1..6 || rows.distinctBy { it.ref }.size != rows.size) return false
    return withTransaction {
        val topic = if (topicId == null) null else keepsakes().find(topicId)
            ?.takeIf { it.kind == "topic" } ?: return@withTransaction false
        val partner = if (person == null) null else personal().person(person.id)
            ?.takeIf { it.avatar == person.avatar } ?: return@withTransaction false
        for ((key, group) in rows.groupBy { it.source.sourceKey }) {
            if (topic != null && key !in topic.recordKeys) return@withTransaction false
            if (partner != null && (key !in partner.meetings || key in partner.excluded)) return@withTransaction false
            val source = group.first().source
            val current = when (source) {
                is CalendarRecord.Diary -> diaries().find(source.id)?.takeIf { it.deletedAt == null }
                    ?.let { CalendarRecord.Diary(it, java.time.ZoneOffset.UTC) }
                is CalendarRecord.Moment -> thoughts().find(source.id)?.takeIf { it.deletedAt == null }
                    ?.let { CalendarRecord.Moment(it) }
                is CalendarRecord.Later -> null
            } ?: return@withTransaction false
            if (current.sourceKey != key || group.any { it.source.day != current.day || it.ref !in current.pictureRefs() }) {
                return@withTransaction false
            }
        }
        true
    }
}

internal class MissingStripPhoto(val ref: String) : IOException()

// Keep file identity, not a second copy of a photo. Restoring a backup may
// replace a file at the very same path while the user is looking at a preview.
internal suspend fun LocalPhotos.stripFiles(rows: List<DayPhoto>) = withContext(Dispatchers.IO) {
    rows.map { photo ->
        try { original(photo.ref).photoStamp() }
        catch (_: IOException) { throw MissingStripPhoto(photo.ref) }
        catch (_: IllegalArgumentException) { throw MissingStripPhoto(photo.ref) }
    }
}
