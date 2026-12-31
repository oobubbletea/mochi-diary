package com.localdiary.android

import android.app.Instrumentation
import android.os.Bundle
import android.os.Parcel
import androidx.room.Room
import com.localdiary.android.data.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import java.time.LocalDate
import java.util.UUID

@Suppress("DEPRECATION")
private fun savedCommentFocus(focus: SearchFocus): SearchFocus {
    val parcel = Parcel.obtain()
    try {
        parcel.writeBundle(Bundle().apply { putSerializable("focus", focus) })
        check(parcel.dataSize() < 2048)
        parcel.setDataPosition(0)
        val saved = checkNotNull(parcel.readBundle(SearchFocus::class.java.classLoader))
        return saved.getSerializable("focus") as SearchFocus
    } finally { parcel.recycle() }
}

internal fun Instrumentation.verifyFollowupIdentity() = runBlocking {
    val app = targetContext.applicationContext as DiaryApplication
    val db = Room.inMemoryDatabaseBuilder(targetContext, DiaryDatabase::class.java).build()
    try {
        // Both record types can have the same ID. A restored copy can also carry
        // all of its original parent's comment IDs and timestamps.
        val id = "shared"
        val date = LocalDate.of(2026, 12, 9)
        val time = date.atTime(14, 20).atZone(java.time.ZoneId.of("Asia/Shanghai"))
        val stamp = time.minusDays(1).toInstant().toEpochMilli()
        val note = Thought(id, stamp, time.zone.id, "应排除的碎碎念", placeName = "隐藏定位")
        val quote = DiaryPhotoLayout(listOf("小巷散步"), emptyList()).insertMoment(
            0, 0, "14:20", "不公开的旧引用", emptyList(), UUID.randomUUID(), sourceId = note.id)
        val diary = DiaryEntry(id, date.minusDays(1).toEpochDay(), stamp, "", quote.body, placeName = "隐藏定位")
        db.diaries().save(diary)
        db.thoughts().save(note)
        for (diaryRow in listOf(true, false)) {
            val word = if (diaryRow) "第一朵" else "第二朵"
            val comments = listOf("私密留言甲", word + "私密留言".repeat(2048), "私密留言丙")
            comments.forEachIndexed { n, text ->
                val comment = RecordComment("c$n", time.plusMinutes(n.toLong()).toString(), text)
                repeat(2) { db.appendComment(id, diaryRow, comment) }
            }
        }
        val entries = db.diaries().snapshot()
        val thoughts = db.thoughts().snapshot()
        val later = calendarRecords(entries, thoughts, emptyList()).getValue(date).filterIsInstance<CalendarRecord.Later>()
        check(later.size == 6 && later.distinctBy { it.key }.size == 6)
        val index = RecordSearchIndex(entries, thoughts, emptyList(), emptyList())
        val topic = Keepsake("topic", "topic", "花开")
        val favorite = Keepsake("favorite", "favorite", "文字", "散步", recordKeys = listOf("diary/$id"))
        db.keepsakes().save(topic)
        db.keepsakes().save(favorite)
        val owners = listOf("diary/$id", "thought/$id")
        db.collectRecords(owners + owners, TopicChanges(added = setOf(topic.id)))
        val collection = checkNotNull(db.keepsakes().find(topic.id))
        check(collection.recordKeys == owners)
        suspend fun rows() = revisitRecords(db.diaries().snapshot(), db.thoughts().snapshot())
        suspend fun comments(diaryRow: Boolean) = if (diaryRow) checkNotNull(db.diaries().find(id)).comments
            else checkNotNull(db.thoughts().find(id)).comments
        for ((n, key) in owners.withIndex()) {
            val diaryRow = n == 0
            val selected = later.single { it.sourceKey == key && it.comment.id == "c1" }
            val dayFocus = savedCommentFocus(checkNotNull(selected.focus()))
            val term = if (diaryRow) "第一朵" else "第二朵"
            val hit = index.search(term).single()
            val searchFocus = savedCommentFocus(checkNotNull(hit.focus))
            check(hit.record.key == key && searchFocus.word == term)
            check(dayFocus.message == 1 && dayFocus.commentTarget == CommentTarget(key, "c1"))
            check(searchFocus.commentTarget == dayFocus.commentTarget)
            db.changeComment(id, diaryRow, "c0", null)
            db.changeComment(id, diaryRow, "c1", "私密留言已编辑")
            val now = System.currentTimeMillis()
            check((if (diaryRow) db.trash().trashDiary(id, now) else db.trash().trashThought(id, now)) == 1)
            check(collectionRecords(collection, rows()).none { it.source.key == key })
            check(db.trash().restore(id, diaryRow, now) && !db.trash().restore(id, diaryRow, now))
            val current = comments(diaryRow)
            check(current.map { it.id } == listOf("c1", "c2"))
            for (focus in listOf(dayFocus, searchFocus)) {
                check(focus.focusedComment(id, diaryRow, current) == current.first())
                check(focus.focusedComment(id, !diaryRow, current) == null)
                check(focus.focusedComment("copy", diaryRow, current) == null)
                check(focus.focusedComment(id, diaryRow, current + current.first()) == null)
                check(focus.copy(commentTarget = null).focusedComment(id, diaryRow, current) == null)
                check(focus.copy(piece = 0).focusedComment(id, diaryRow, current) == null)
            }
            db.changeComment(id, diaryRow, "c1", null)
            val after = comments(diaryRow)
            check(after.single().id == "c2" && dayFocus.focusedComment(id, diaryRow, after) == null)
        }
        for (item in listOf(collection, favorite)) {
            db.recycle(item)
            val deleted = db.trash().observe().first().single()
            db.restorePersonal(deleted)
            db.restorePersonal(deleted)
            check(db.keepsakes().find(item.id) == item)
        }
        val linked = collectionRecords(collection, rows())
        check(linked.size == 2 && linked.map { it.source.key }.toSet() == owners.toSet())
        check(collectionRecords(favorite, rows()).single().source.key == "diary/$id")
        check(linked.none { "私密留言" in it.source.body || "私密留言" in it.excerpt })
        val sharing = StoryOptions(dates = false, photos = false, maskedWords = "小巷", excluded = setOf("thought/$id"))
        val story = app.storyHtml(linked, sharing, collection.title)
        try {
            val html = story.file.readText()
            check(story.records == 1 && "＊＊散步" in html)
            for (secret in listOf("私密留言", "小巷", note.text, "不公开的旧引用", "隐藏定位", "14:20")) {
                check(secret !in html)
            }
        } finally { story.discard() }
        verifySplitPhotoChoices(app)
    } finally { db.close() }
}

private suspend fun Instrumentation.verifySplitPhotoChoices(app: DiaryApplication) {
    val refs = mutableListOf<String>()
    try {
        repeat(3) { context.assets.open("sample-coffee.png").use { refs += app.photos.importOriginal(it) } }
        val (first, second, copy) = refs
        val source = Thought("source", 123L, "UTC", "一杯咖啡", photos = listOf(first, second))
        val layout = DiaryPhotoLayout(listOf("散步"), emptyList()).insertMoment(
            0, 0, "12:34", source.text, listOf(copy), UUID.randomUUID(), sourceId = source.id)
        val page = DiaryEntry("quoted", 20_000L, 0L, "", layout.body, layout.offsets, photos = layout.photos)
        val rows = revisitRecords(listOf(page), listOf(source))
        val group = app.photos.storyPhotoChoices(rows, StoryOptions()).single()
        check(group.copies == refs.toSet())
        val omitted = group.updateOmissions(emptyList(), selected = false)
        check(omitted.toSet() == refs.toSet())
        check(group.updateOmissions(omitted, selected = true).isEmpty())
        for (options in listOf(StoryOptions(quotes = false), StoryOptions(excluded = setOf("diary/quoted")))) {
            val split = app.photos.storyPhotoChoices(rows, options)
            check(split.map { it.ref }.toSet() == setOf(first, second))
            val hidden = split.hiddenPhotos(omitted.toSet())
            val privatePage = app.storyHtml(rows, options.copy(omitted = hidden))
            try {
                check(privatePage.photos == 0 && "data:image/jpeg" !in privatePage.file.readText())
            } finally { privatePage.discard() }
            val allowed = split.single { it.ref == second }.updateOmissions(omitted, selected = true)
            check(allowed.toSet() == setOf(first, copy))
            val one = app.storyHtml(rows, options.copy(omitted = split.hiddenPhotos(allowed.toSet())))
            try { check(one.photos == 1) } finally { one.discard() }
        }
    } finally { refs.forEach(app.photos::remove) }
}
