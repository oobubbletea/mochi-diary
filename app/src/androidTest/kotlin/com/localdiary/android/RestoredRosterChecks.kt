package com.localdiary.android

import android.app.Instrumentation
import android.content.ContextWrapper
import android.graphics.Bitmap
import androidx.room.Room
import com.localdiary.android.data.*
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.runBlocking

internal fun Instrumentation.verifyRestoredRoster() = runBlocking {
    val dir = File(targetContext.cacheDir, "roster-" + UUID.randomUUID()).apply { check(mkdirs()) }
    val prefs = mutableSetOf<String>()
    val isolated = object : ContextWrapper(targetContext) {
        override fun getFilesDir() = dir
        override fun getSharedPreferences(name: String, mode: Int) =
            super.getSharedPreferences((dir.name + name).also { prefs.add(it) }, mode)
    }
    val photos = LocalPhotos(isolated)
    val source = Room.inMemoryDatabaseBuilder(targetContext, DiaryDatabase::class.java).build()
    val dest = Room.inMemoryDatabaseBuilder(targetContext, DiaryDatabase::class.java).build()
    fun image(color: Int): String {
        val bitmap = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
        val bytes = ByteArrayOutputStream()
        try {
            bitmap.eraseColor(color)
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, bytes))
        } finally { bitmap.recycle() }
        return photos.importOriginal(bytes.toByteArray().inputStream())
    }
    try {
        checkPersonalCopyRoundTrip(dir, photos)
        val day = LocalDate.of(2027, 1, 2).toEpochDay()
        val local = Person("p", "本机朋友")
        val friend = Person("p", "备份朋友", mentions = listOf("diary/shared"))
        val quiet = Person("q", "旁听朋友")
        val guest = ChatMember(quiet.id, "听众")
        val chat = UUID.randomUUID().toString()
        val refs = listOf(image(0xff80aabb.toInt()), image(0xffaabbcc.toInt()))
        fun speaker(id: String) = ChatMember(id, "小雨")
        fun lines(id: String) = listOf(ChatLine(false, "p 还是 p\n明天见", speaker(id)), ChatLine(true, "好呀"))
        // The speaker is at index 1. A short ID becoming a UUID moves only the second image.
        fun layout(id: String, label: String) = DiaryPhotoLayout(
            listOf("🍧p", label + "尾", "后一张"), refs
        ).writeConversation(1, label.length, label.length, chat, lines(id), "群聊", "散步",
            listOf(guest, speaker(id)))
        fun entry(key: String, label: String): DiaryEntry {
            val text = layout(friend.id, label)
            return DiaryEntry(key, day, 12345L, "", text.body, photos = refs, photoOffsets = text.offsets)
        }
        val incoming = entry("shared", "正文")
        val original = entry("shared", "本机")
        val fresh = entry("fresh", "新记录")
        source.personal().save(friend)
        source.personal().save(quiet)
        source.diaries().save(incoming)
        source.diaries().save(fresh)
        source.versions().add(entry("shared", "之前的版本").asVersion(12344L))
        dest.personal().save(local)
        dest.diaries().save(original)

        val drafts = DiaryDrafts(photos)
        val hints = ChatHints(mapOf("p" to "雨", "q" to "晴"), mapOf("p" to "first", "q" to "second"))
        val pending = ChatDraft("群聊", "散步", lines(friend.id), "还没发 p", false,
            listOf(guest, speaker(friend.id)), friend.id, hints)
        val unfinished = "new-diary/pending"
        drafts.saveConversation(unfinished, day, "pending", pending)
        val body = layout(friend.id, "草稿")
        drafts.write(incoming.id, day, body.body, refs, emptyList(), null, body.offsets,
            added = listOf(friend.id), position = intArrayOf(1, body.runs[1].length, 27),
            links = DiaryLinks().withChat(chat, hints))
        val marks = isolated.getSharedPreferences("bookmarks", 0)
        marks.edit().putString(incoming.id, incoming.readingRevision().toString() + ",1,37,100").apply()
        val backup = File(dir, "roster.zip")
        backup.outputStream().use { exportJournal(source, photos, it) }
        val localMark = original.readingRevision().toString() + ",2,42,110"
        marks.edit().putString(original.id, localMark).apply()
        drafts.clear(unfinished)
        drafts.clear(incoming.id)
        suspend fun preview() = readJournal(dest, photos, backup, false)
        val plan = preview()
        check(plan.conflicts.map { it.id }.toSet() == setOf("shared", "person/p"))
        check(dest.diaries().snapshot() == listOf(original) && photos.draftPreferences.all.isEmpty())
        val choices = plan.conflicts.associate { it.id to
            RestoreDecision(it.localVersion, it.backupVersion, RestoreChoice.Both) }
        val count = readJournal(dest, photos, backup, true, choices)
        check(count.diaries == 2 && count.people == 2 && count.drafts == 2)
        val copy = dest.diaries().snapshot().single { it.id != original.id && it.id != fresh.id }
        val people = dest.personal().allPeople()
        val person = people.single { it.name == friend.name }
        val id = person.id
        check(id != local.id && person.mentions == listOf("diary/" + copy.id))
        check(dest.personal().person(local.id) == local && dest.diaries().find(original.id) == original)
        check(dest.versions().list(original.id).isEmpty())
        fun verifyLayout(text: String, offsets: List<Int>, media: List<String>, label: String) {
            val expected = layout(id, label)
            check(text == expected.body && offsets == expected.offsets)
            check(text.chatPersonIds() == setOf(id) && text.chatRosterIds() == setOf(quiet.id, id))
            check(media.size == 2 && media.indices.all { i ->
                photos.readableFile(media[i]).readBytes().contentEquals(photos.original(refs[i]).readBytes())
            })
        }
        fun verifyEntry(record: DiaryEntry, label: String) =
            verifyLayout(record.markdown, record.photoOffsets, record.photos, label)
        verifyEntry(copy, "正文")
        val added = checkNotNull(dest.diaries().find(fresh.id))
        verifyEntry(added, "新记录")
        val prior = dest.versions().list(copy.id).single()
        check(prior.savedAt == 12344L)
        verifyEntry(prior.applyTo(copy), "之前的版本")
        val record = personRecords(listOf(added), emptyList()).single()
        val matches = groupPersonRecords(people, listOf(record))
        check(matches.getValue(id).linked == listOf(record) && matches.getValue(local.id).linked.isEmpty())
        check(matches.getValue(quiet.id).present == listOf(record))

        val safeHints = hints.only(setOf(quiet.id))
        check(drafts.read(original.id) == null && drafts.read(unfinished) == null)
        check(drafts.conversation(unfinished, "pending") == pending.copy(lines = lines(id),
            members = listOf(guest, speaker(id)), speaker = id, hints = safeHints))
        val restored = checkNotNull(drafts.read(copy.id))
        verifyLayout(restored.getString("body"), restored.photoOffsets(), restored.attachedPhotos(), "草稿")
        check(restored.strings("added") == listOf(id))
        check(DiaryLinks.read(restored.optJSONObject("links")).chats == mapOf(chat to safeHints))
        val cursor = restored.getJSONArray("position")
        check(cursor.getInt(0) == 1 && cursor.getInt(1) == layout(id, "草稿").runs[1].length && cursor.getInt(2) == 27)

        val before = photos.draftPreferences.all
        check(preview().let { it.conflicts.isEmpty() && it.total == 0 })
        check(!marks.contains(copy.id))
        check(readJournal(dest, photos, backup, true, restoreReading = true).total == 0)
        check(marks.getString(copy.id, null) == copy.readingRevision().toString() + ",1,37,100")
        check(marks.getString(original.id, null) == localMark)
        check(dest.diaries().snapshot().size == 3 && dest.personal().allPeople().size == 3)
        check(dest.versions().list(copy.id) == listOf(prior) && photos.draftPreferences.all == before)
        // Same names and messages, different speaker. Roster IDs must still affect equality.
        val edited = layout(UUID.randomUUID().toString(), "正文")
        dest.diaries().save(copy.copy(markdown = edited.body, photoOffsets = edited.offsets))
        check(preview().conflicts.any { it.id == original.id })
    } finally {
        source.close()
        dest.close()
        prefs.forEach { targetContext.deleteSharedPreferences(it) }
        dir.deleteRecursively()
    }
}

private suspend fun checkPersonalCopyRoundTrip(dir: File, photos: LocalPhotos) {
    fun database() = Room.inMemoryDatabaseBuilder(photos.context, DiaryDatabase::class.java).build()
    val source = database()
    val existing = database()
    val fresh = database()
    val file = File(dir, "personal-copies.zip")
    suspend fun export() = file.outputStream().use { exportJournal(source, photos, it) }
    suspend fun merge(target: DiaryDatabase) {
        val preview = readJournal(target, photos, file, false)
        check(preview.conflicts.map { it.id }.toSet() == setOf("person/0", "visit/0", "date/0"))
        val decisions = preview.conflicts.associate {
            it.id to RestoreDecision(it.localVersion, it.backupVersion, RestoreChoice.Both)
        }
        readJournal(target, photos, file, true, decisions)
    }
    try {
        // The short original IDs sort before any generated UUID. A single-pass
        // allocator would claim the copies' IDs before even reading those rows.
        val person = Person("0", "小夏")
        val report = photos.importOriginal("%PDF-original".byteInputStream())
        val visit = Visit("0", LocalDate.of(2027, 3, 8).toEpochDay(), "复查",
            reports = listOf(report), reportNames = listOf("复查.pdf"))
        val date = AnnualDate("0", "初见", 3, 8)
        val localPerson = person.copy(name = "本机好友")
        val localVisit = visit.copy(note = "本机记录", reports = emptyList(), reportNames = emptyList())
        val localDate = date.copy(day = 9)
        with(source.personal()) { save(person); save(visit); save(date) }
        for (target in listOf(existing, fresh)) with(target.personal()) {
            save(localPerson); save(localVisit); save(localDate)
        }
        export()
        merge(existing)
        val prior = existing.personal()
        val sameName = prior.allPeople().single { it.id != person.id }
        val earlier = prior.allVisits().single { it.id != visit.id }.copy(note = "另一次检查",
            reports = listOf(photos.importOriginal("%PDF-other".byteInputStream())))
        val anniversary = prior.allDates().single { it.id != date.id }.copy(day = 10)
        for (db in listOf(source, existing)) with(db.personal()) {
            save(sameName); save(earlier); save(anniversary)
        }
        val chat = DiaryPhotoLayout.from("", emptyList(), emptyList()).writeConversation(
            0, 0, 0, UUID.randomUUID().toString(), listOf(
                ChatLine(false, "明天见", ChatMember(person.id, "小夏")),
                ChatLine(false, "好呀", ChatMember(sameName.id, "夏夏"))))
        source.diaries().save(DiaryEntry("group", visit.day, 12345L, "", chat.body))
        export()
        // Import when the old copies already exist, and when all three IDs are vacant.
        for (target in listOf(existing, fresh)) {
            merge(target)
            val dao = target.personal()
            val next = dao.allPeople().single { it.id != person.id && it.id != sameName.id }
            check(next.copy(id = person.id) == person && dao.person(person.id) == localPerson)
            check(dao.person(sameName.id) == sameName)
            val stored = checkNotNull(target.diaries().find("group"))
            check(stored.markdown.chatPersonIds() == setOf(next.id, sameName.id))
            val saved = dao.allVisits().single { it.id != visit.id && it.id != earlier.id }
            check(dao.visit(visit.id) == localVisit && saved.copy(id = visit.id, reports = visit.reports) == visit)
            check(photos.original(saved.reports.single()).readText() == "%PDF-original")
            val other = checkNotNull(dao.visit(earlier.id))
            check(other.copy(reports = earlier.reports) == earlier)
            check(photos.original(other.reports.single()).readText() == "%PDF-other")
            val added = dao.allDates().single { it.id != date.id && it.id != anniversary.id }
            check(dao.date(date.id) == localDate && dao.date(anniversary.id) == anniversary && added.copy(id = date.id) == date)
            // A missing first candidate must not hide a later, already matched speaker.
            dao.remove(sameName)
            for (apply in listOf(false, true)) {
                val repair = readJournal(target, photos, file, apply)
                check(repair.conflicts.isEmpty() && repair.total == 1 && repair.people == 1)
            }
            check(dao.person(sameName.id) == sameName && target.diaries().snapshot() == listOf(stored))
            for (apply in listOf(false, true)) {
                val repeat = readJournal(target, photos, file, apply)
                check(repeat.conflicts.isEmpty() && repeat.total == 0)
            }
        }
    } finally {
        fresh.close()
        existing.close()
        source.close()
    }
}
