package com.localdiary.android

import androidx.room.withTransaction
import com.localdiary.android.data.DiaryDatabase
import com.localdiary.android.data.DiaryEntry
import com.localdiary.android.data.Thought
import com.localdiary.android.data.Visit

internal class RecordChanged : IllegalStateException("原记录已变动，未覆盖")

// Rebuilding an editor must not silently adopt another window's newer body
// as the baseline for our older draft. Comments and geocoding can arrive
// independently, just as they can during a normal write.
internal fun DiaryEntry.editorRevision() = backupSignatures(
    listOf(copy(placeGroup = null, placeName = null, comments = emptyList())), emptyList()
).values.single()

internal fun Thought.editorRevision() = backupSignatures(
    emptyList(), listOf(copy(placeGroup = null, placeName = null, comments = emptyList()))
).values.single()

internal suspend fun DiaryDatabase.trashEdited(row: DiaryEntry, stamp: Long) = withTransaction {
    val live = diaries().find(row.id)
    if (live == null || live.deletedAt != null ||
        live.copy(comments = row.comments, placeGroup = row.placeGroup, placeName = row.placeName) != row ||
        trash().trashDiary(row.id, stamp) != 1) throw RecordChanged()
}

internal suspend fun DiaryDatabase.trashEdited(row: Thought, stamp: Long) = withTransaction {
    val live = thoughts().find(row.id)
    if (live == null || live.deletedAt != null ||
        live.copy(comments = row.comments, placeGroup = row.placeGroup, placeName = row.placeName) != row ||
        trash().trashThought(row.id, stamp) != 1) throw RecordChanged()
}

// Resolve the editor snapshot only after staging media. Comments and location
// refinements can arrive independently, even while the picker is open.
internal suspend fun DiaryDatabase.commitDiary(
    expected: DiaryEntry?, edited: DiaryEntry, crops: Map<String, String>
): List<String> = withTransaction {
    require(edited.deletedAt == null && (expected == null || expected.id == edited.id))
    val live = diaries().find(edited.id)
    val next = if (expected == null) {
        if (live != null) throw RecordChanged()
        edited
    } else {
        if (live == null || live.deletedAt != null || live.copy(
                comments = expected.comments, placeGroup = expected.placeGroup, placeName = expected.placeName
            ) != expected) throw RecordChanged()
        val samePlace = live.latitude == edited.latitude && live.longitude == edited.longitude
        edited.copy(
            comments = live.comments,
            placeGroup = live.placeGroup.takeIf { samePlace },
            placeName = if (samePlace && edited.placeName == expected.placeName) live.placeName else edited.placeName
        )
    }
    val retired = if (live == null) emptyList() else rememberPrior(live, next, crops)
    moveCropLinks("diary/" + next.id, crops)
    diaries().save(next)
    retired
}

internal suspend fun DiaryDatabase.commitMoment(
    expected: Thought?, edited: Thought, crops: Map<String, String>
) = withTransaction {
    require(edited.deletedAt == null && (expected == null ||
        expected.id == edited.id && expected.isFood == edited.isFood))
    val live = thoughts().find(edited.id)
    val next = if (expected == null) {
        if (live != null) throw RecordChanged()
        edited
    } else {
        if (live == null || live.deletedAt != null || live.copy(
                comments = expected.comments, placeGroup = expected.placeGroup, placeName = expected.placeName
            ) != expected) throw RecordChanged()
        val samePlace = live.latitude == edited.latitude && live.longitude == edited.longitude
        edited.copy(
            comments = live.comments,
            placeGroup = live.placeGroup.takeIf { samePlace },
            placeName = if (samePlace && edited.placeName == expected.placeName) live.placeName else edited.placeName
        )
    }
    moveCropLinks((if (next.isFood) "food/" else "thought/") + next.id, crops)
    thoughts().save(next)
}

internal suspend fun DiaryDatabase.commitVisit(expected: Visit?, edited: Visit?) = withTransaction {
    val id = requireNotNull(expected?.id ?: edited?.id)
    require(edited == null || edited.id == id)
    if (personal().visit(id) != expected) throw RecordChanged()
    for(key in edited?.diaryKeys.orEmpty() - expected?.diaryKeys.orEmpty().toSet()) {
        if(!key.startsWith("diary/") || diaries().find(key.removePrefix("diary/"))?.let { it.deletedAt==null }!=true)
            throw RecordChanged()
    }
    if (edited == null) recycle(requireNotNull(expected)) else personal().save(edited)
}
