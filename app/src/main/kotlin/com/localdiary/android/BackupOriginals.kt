package com.localdiary.android

import androidx.room.withTransaction
import com.localdiary.android.data.DiaryDatabase
import com.localdiary.android.data.LocalPhotos
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

internal fun LocalPhotos.backupOriginal(ref: String): java.io.File {
    require(ref.isOriginalAttachment()) { "附件标识无效" }
    return original(ref)
}

internal enum class OriginalKind(val label: String) {
    Diary("日记"), Version("历史版本"), Thought("碎碎念"), Food("吃喝"),
    Visit("健康记录"), Cover("日历封面"), Favorite("单条收藏"), Other("收藏与专题")
}

// Only routing and display metadata. Do not retain the journal, diagnosis, filenames
// or local attachment IDs in the backup screen or its saved state.
internal data class OriginalGap(
    val kind: OriginalKind, val id: String, val day: LocalDate, val time: String,
    val positions: List<Int>, val savedAt: Long? = null, val validIds: Boolean = true
) {
    val canOpen get() = validIds && when (kind) {
        OriginalKind.Diary, OriginalKind.Version, OriginalKind.Thought, OriginalKind.Food -> true
        OriginalKind.Visit -> id != "new" && id != "new-body"
        else -> false
    }
    val label get() = when (kind) {
        OriginalKind.Version -> "日记 · 历史版本"
        else -> listOf(kind.label, time).filter { it.isNotBlank() }.joinToString(" · ")
    }
    val detail get() = (if (kind == OriginalKind.Version) "$time 修改前\n" else "") +
        (if (kind == OriginalKind.Visit) "报告 " else "附件 ") +
        positions.joinToString("、")
}

internal data class OriginalGaps(val files: Int, val rows: List<OriginalGap>)

private val originalClock = DateTimeFormatter.ofPattern("HH:mm")
private val originalVersionTime = DateTimeFormatter.ofPattern("yyyy/M/d HH:mm:ss")

// Match exportJournal's inclusion rules, including shared originals in version
// history and the deliberate exclusion of postcards of trashed records.
internal suspend fun DiaryDatabase.missingOriginals(photos: LocalPhotos): OriginalGaps? =
    withContext(Dispatchers.IO) {
        val probe = currentCoroutineContext()
        val local = ZoneId.systemDefault()
        val missing = mutableSetOf<String>()
        val checked = mutableSetOf<String>()
        val rows = mutableListOf<OriginalGap>()
        fun checkRefs(refs: List<String>, describe: (List<Int>) -> OriginalGap) {
            if (refs.isEmpty()) return
            val slots = mutableListOf<Int>()
            refs.forEachIndexed { index, ref ->
                probe.ensureActive()
                if (checked.add(ref) && (!ref.isOriginalAttachment() ||
                        photos.original(ref).let { !it.isFile || it.length() == 0L || !it.canRead() })) {
                    missing.add(ref)
                }
                if (ref in missing) slots += index + 1
            }
            if (slots.isNotEmpty()) {
                val row = describe(slots)
                rows += row.copy(validIds = row.validIds && refs.all { it.isOriginalAttachment() })
            }
        }
        withTransaction {
            val sources = diaries().backupSources()
            val owners = sources.asSequence().filter { it.section == "item/postcard" }
                .mapNotNull { it.owners.singleOrNull()?.substringAfter('/') }.distinct().toList()
                .chunked(400).flatMap { keepsakes().activeSources(it) }.toSet()
            val invalid = mutableSetOf<String>()
            for (row in sources) {
                if (row.section == "item/postcard" && row.owners.singleOrNull() !in owners) continue
                checkRefs(row.files) { slots ->
                    val kind = when (row.section) {
                        "diary" -> OriginalKind.Diary
                        "history" -> OriginalKind.Version
                        "food" -> OriginalKind.Food
                        "thought" -> OriginalKind.Thought
                        "visit" -> OriginalKind.Visit
                        "item/cover" -> OriginalKind.Cover
                        "item/favorite" -> OriginalKind.Favorite
                        else -> OriginalKind.Other
                    }
                    val at = Instant.ofEpochMilli(row.stamp).atZone(row.zone?.let(ZoneId::of) ?: local)
                    val clock = when (kind) {
                        OriginalKind.Cover, OriginalKind.Visit -> ""
                        OriginalKind.Version -> at.format(originalVersionTime)
                        else -> at.format(originalClock)
                    }
                    OriginalGap(kind, row.id, row.day?.let(LocalDate::ofEpochDay) ?: at.toLocalDate(),
                        clock, slots, row.stamp.takeIf { kind == OriginalKind.Version })
                }
            }
            // A comparison also renders the current entry.
            rows.filter { !it.validIds && it.kind == OriginalKind.Diary }.mapTo(invalid) { it.id }
            if (invalid.isNotEmpty()) for (index in rows.indices) {
                val row = rows[index]
                if (row.kind == OriginalKind.Version && row.id in invalid) rows[index] = row.copy(validIds = false)
            }
        }
        if (rows.isEmpty()) null else OriginalGaps(missing.size, rows.sortedByDescending { it.day })
    }

internal class UnavailableOriginals : IllegalStateException("有附件无法读取，请查看缺失位置")

// A picker may have stayed open while records changed. Check again BEFORE
// opening the destination in truncate mode. The ZIP writer still checks every file.
internal suspend fun DiaryDatabase.openBackupDestination(
    photos: LocalPhotos, open: suspend () -> java.io.OutputStream
): java.io.OutputStream {
    if (missingOriginals(photos) != null) throw UnavailableOriginals()
    currentCoroutineContext().ensureActive()
    return open()
}
