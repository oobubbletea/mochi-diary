package com.localdiary.android

import android.app.Instrumentation
import androidx.room.Room
import com.localdiary.android.data.DiaryDatabase
import com.localdiary.android.data.DiaryEntry
import com.localdiary.android.data.Keepsake
import com.localdiary.android.data.Person
import com.localdiary.android.data.Thought
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.runBlocking

// Only source metadata is needed. These references have no files on disk.
internal fun Instrumentation.verifyBoothSource() = runBlocking {
    val db = Room.inMemoryDatabaseBuilder(targetContext, DiaryDatabase::class.java).build()
    try {
        val day = LocalDate.of(2027, 1, 1)
        val zone = ZoneId.of("Asia/Shanghai")
        val stamp = day.atTime(0, 5).atZone(zone)
        val refs = List(7) { UUID(1L, it.toLong() + 1L).toString() }
        // The diary was written after midnight. A moment with the same ID
        // lives in another table and its local day differs from its UTC day.
        val id = UUID(2L, 1L).toString()
        val diary = DiaryEntry(id, day.toEpochDay(), stamp.plusDays(1).toInstant().toEpochMilli(),
            "", "夜景", photos = refs.take(3))
        val note = Thought(id, stamp.toInstant().toEpochMilli(), zone.id, "散步", photos = refs.slice(3..4))
        val food = note.copy(id = UUID(2L, 2L).toString(), isFood = true, text = "热茶", photos = refs.takeLast(2))
        val sources = listOf(CalendarRecord.Diary(diary, zone), CalendarRecord.Moment(note), CalendarRecord.Moment(food))
        fun frame(source: CalendarRecord, ref: String) = DayPhoto(ref, source, null, source.time)
        val all = sources.flatMap { owner -> owner.pictureRefs().map { frame(owner, it) } }
        val six = all.take(6)
        val keys = sources.map { it.sourceKey }
        val topic = Keepsake("walks", "topic", "周末", recordKeys = keys)
        val person = Person("leaf", "小禾", meetings = keys, avatar = AvatarLook().encode())
        db.diaries().save(diary)
        db.thoughts().save(note)
        db.thoughts().save(food)
        db.keepsakes().save(topic)
        db.personal().save(person)

        suspend fun valid() {
            check(db.boothSourcesMatch(six))
            check(db.boothSourcesMatch(six, topicId = topic.id))
            check(db.boothSourcesMatch(six, person = person))
        }
        suspend fun stale() {
            check(!db.boothSourcesMatch(six))
            check(!db.boothSourcesMatch(six, topicId = topic.id))
            check(!db.boothSourcesMatch(six, person = person))
        }
        valid()
        for (n in 1..6) check(db.boothSourcesMatch(all.take(n)))
        check(!db.boothSourcesMatch(emptyList()) && !db.boothSourcesMatch(all))
        check(!db.boothSourcesMatch(listOf(six.first(), six.first())))
        val moved = CalendarRecord.Diary(diary.copy(epochDay = day.plusDays(1).toEpochDay()), zone)
        check(!db.boothSourcesMatch(listOf(six.first(), frame(moved, refs[1]))))

        // Text, unrelated attachments, title and relationship changes leave the selected print intact.
        db.diaries().save(diary.copy(markdown = "晚霞"))
        db.thoughts().save(food.copy(photos = food.photos.take(1), text = "新备注"))
        db.keepsakes().save(topic.copy(title = "周末的散步", recordKeys = keys.reversed()))
        db.personal().save(person.copy(relationship = "同学", mentions = listOf("thought/elsewhere")))
        valid()
        db.thoughts().save(food)
        db.diaries().save(diary.copy(epochDay = day.plusDays(1).toEpochDay()))
        stale()
        db.diaries().save(diary.copy(deletedAt = 1L))
        stale()
        db.diaries().save(diary)
        db.thoughts().save(note.copy(zoneId = "UTC"))
        stale()
        db.thoughts().save(note.copy(isFood = true))
        stale()
        db.thoughts().save(note.copy(deletedAt = 2L))
        stale()
        db.thoughts().save(note)
        db.thoughts().save(food.copy(isFood = false))
        stale()
        db.thoughts().save(food.copy(photos = emptyList()))
        stale()
        db.thoughts().save(food)

        // A shared attachment cannot stand in for the originally selected owner.
        val duplicate = note.copy(photos = note.photos + refs.first())
        val newOwner = frame(CalendarRecord.Moment(duplicate), refs.first())
        db.thoughts().save(duplicate)
        check(!db.boothSourcesMatch(listOf(six.first(), newOwner)))
        db.diaries().save(diary.copy(photos = diary.photos.drop(1)))
        stale()
        check(db.boothSourcesMatch(listOf(newOwner) + six.drop(1)))
        db.diaries().delete(id)
        stale()
        db.diaries().save(diary)
        db.thoughts().save(note)
        valid()

        // Another topic or another person with all the same links is not the selected one.
        db.keepsakes().save(topic.copy(id = "other"))
        db.keepsakes().save(topic.copy(recordKeys = keys.drop(1)))
        check(!db.boothSourcesMatch(six, topicId = topic.id))
        check(db.boothSourcesMatch(six.drop(3), topicId = topic.id))
        check(db.boothSourcesMatch(six, person = person))
        db.keepsakes().save(topic.copy(kind = "wish"))
        check(!db.boothSourcesMatch(six, topicId = topic.id))
        db.keepsakes().delete(topic.id)
        check(!db.boothSourcesMatch(six, topicId = topic.id))
        db.keepsakes().save(topic)

        db.personal().save(person.copy(id = "other"))
        db.personal().link(person.id, keys.last(), "提到")
        check(!db.boothSourcesMatch(six, person = person))
        check(db.boothSourcesMatch(six.dropLast(1), person = person))
        db.personal().save(person.copy(excluded = listOf(keys.first())))
        check(!db.boothSourcesMatch(six, person = person))
        db.personal().save(person.copy(avatar = AvatarLook(glasses = AvatarGlasses.ROUND).encode()))
        check(!db.boothSourcesMatch(six, person = person))
        db.personal().remove(person)
        check(!db.boothSourcesMatch(six, person = person))
        check(db.boothSourcesMatch(six) && db.boothSourcesMatch(six, topicId = topic.id))
        db.personal().save(person)
        valid()
    } finally {
        db.close()
    }
}
