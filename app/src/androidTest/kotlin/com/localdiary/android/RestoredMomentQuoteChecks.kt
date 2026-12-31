package com.localdiary.android

import android.app.Instrumentation
import android.content.ContextWrapper
import android.graphics.Bitmap
import androidx.room.Room
import com.localdiary.android.data.*
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.UUID
import kotlinx.coroutines.runBlocking

internal fun Instrumentation.verifyRestoredMomentQuotes() = runBlocking {
    checkQuoteTransfer(RestoreChoice.Both, withChat = false)
    checkQuoteTransfer(RestoreChoice.Backup, withChat = true)
}

private suspend fun Instrumentation.checkQuoteTransfer(diaryChoice: RestoreChoice, withChat: Boolean) {
    val dir = File(targetContext.cacheDir, "quote-" + UUID.randomUUID()).apply { check(mkdirs()) }
    val prefs = mutableSetOf<String>()
    val context = object : ContextWrapper(targetContext) {
        override fun getFilesDir() = dir
        override fun getCacheDir() = dir
        override fun getSharedPreferences(name: String, mode: Int) =
            super.getSharedPreferences((dir.name + name).also { prefs.add(it) }, mode)
    }
    val app = Instrumentation.newApplication(DiaryApplication::class.java, context) as DiaryApplication
    val photos = app.photos
    val source = Room.inMemoryDatabaseBuilder(targetContext, DiaryDatabase::class.java).build()
    val dest = Room.inMemoryDatabaseBuilder(targetContext, DiaryDatabase::class.java).build()
    fun image(color: Int): String {
        val bitmap = Bitmap.createBitmap(12, 12, Bitmap.Config.ARGB_8888)
        val bytes = ByteArrayOutputStream()
        try {
            bitmap.eraseColor(color)
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, bytes))
        } finally { bitmap.recycle() }
        return photos.importOriginal(bytes.toByteArray().inputStream())
    }
    try {
        val day = LocalDate.of(2027, 2, 1)
        val stamp = day.atTime(14, 32).toInstant(ZoneOffset.UTC).toEpochMilli()
        val pictures = listOf(image(0xff82acbf.toInt()), image(0xffa0ccba.toInt()))
        val tail = image(0xffb5bbca.toInt())
        val note = Thought("n/原文 +% 42", stamp, "UTC", "后来改过的碎碎念", photos = pictures)
        val food = Thought("f", stamp, "UTC", "燕麦拿铁", true, FoodDetails(FoodKind.Drink))
        val oldNote = note.copy(text = "本机碎碎念", photos = emptyList())
        val oldFood = food.copy(text = "本机吃喝")
        val person = Person("p", "小雨")
        val noteBlock = UUID.randomUUID()
        val mealBlock = UUID.randomUUID()
        val chat = UUID.randomUUID().toString()
        val privateText = "只在引用中出现的私密留言"
        val literal = " source=" + android.net.Uri.encode(note.id)
        // Two equal offsets sit just before the first closing marker. The next photo
        // and the draft caret must move by the sum of all edits in the last text run.
        fun layout(label: String, n: String, f: String, speaker: String): DiaryPhotoLayout {
            val before = label + "🍧" + literal
            var result = DiaryPhotoLayout(listOf(before, "后文"), listOf(tail))
                .insertMoment(0, before.length, "14:32", privateText + "\n" + literal, pictures,
                    noteBlock, thoughtMoods.first().id, n)
            result = result.insertMoment(2, result.runs[2].length, "次日 01:05", "吃喝快照",
                emptyList(), mealBlock, sourceId = f, food = true)
            if (withChat) {
                val end = result.runs[2].length
                result = result.writeConversation(2, end, end, chat,
                    listOf(ChatLine(false, "明天见", ChatMember(speaker, person.name))))
            }
            return result
        }
        fun diary(label: String): DiaryEntry {
            val text = layout(label, note.id, food.id, person.id)
            return DiaryEntry("shared", day.toEpochDay(), stamp, "", text.body, text.offsets, photos = text.photos)
        }
        val incoming = diary("备份日记")
        val local = diary("本机日记")
        source.diaries().save(incoming)
        source.versions().add(diary("曾经的版本").asVersion(stamp - 1))
        source.thoughts().save(note)
        source.thoughts().save(food)
        dest.diaries().save(local)
        dest.thoughts().save(oldNote)
        dest.thoughts().save(oldFood)
        if (withChat) {
            source.personal().save(person)
            dest.personal().save(person.copy(name = "本机朋友"))
        }
        val draft = layout("继续编辑", note.id, food.id, person.id)
        app.drafts.write(incoming.id, incoming.epochDay, draft.body, draft.photos, emptyList(), null,
            draft.offsets, position = intArrayOf(2, draft.runs[2].length, 31))
        val marks = context.getSharedPreferences("bookmarks", 0)
        marks.edit().putString(incoming.id, incoming.readingRevision().toString() + ",1,23,100").apply()
        val backup = File(dir, "quotes.zip")
        backup.outputStream().use { exportJournal(source, photos, it) }
        app.drafts.clear(incoming.id)
        marks.edit().clear().apply()
        suspend fun preview() = readJournal(dest, photos, backup, false)
        val conflicts = preview().conflicts
        val keys = setOf("shared", "thought/" + note.id, "food/" + food.id)
        check(conflicts.map { it.id }.toSet() == if (withChat) keys + "person/p" else keys)
        check(dest.diaries().snapshot() == listOf(local) && photos.draftPreferences.all.isEmpty())
        val choices = conflicts.associate {
            val choice = if (it.id == incoming.id) diaryChoice else RestoreChoice.Both
            it.id to RestoreDecision(it.localVersion, it.backupVersion, choice)
        }
        val count = readJournal(dest, photos, backup, true, choices, restoreReading = true)
        check(count.diaries == 1 && count.food == 1 && count.thoughts == 1 && count.drafts == 1)
        val restored = dest.diaries().snapshot().single { it.markdown.startsWith("备份日记") }
        val moments = dest.thoughts().snapshot()
        check(moments.size == 4 && oldNote in moments && oldFood in moments)
        val copied = moments.single { it.text == note.text }
        val meal = moments.single { it.text == food.text }
        val speaker = if (withChat) dest.personal().allPeople().single { it.name == person.name }.id else person.id
        check(copied.id != note.id && meal.id != food.id && (!withChat || speaker != person.id))
        fun expected(label: String) = layout(label, copied.id, meal.id, speaker)
        fun verify(entry: DiaryEntry, label: String) {
            val expected = expected(label)
            check(entry.markdown == expected.body && entry.photoOffsets == expected.offsets)
            check(entry.photos.size == expected.photos.size && entry.photos.indices.all { i ->
                photos.original(entry.photos[i]).readBytes().contentEquals(photos.original(expected.photos[i]).readBytes())
            })
        }
        verify(restored, "备份日记")
        val prior = dest.versions().list(restored.id).single()
        if (diaryChoice == RestoreChoice.Both) {
            check(restored.id != local.id && dest.diaries().find(local.id) == local)
            verify(prior.applyTo(restored), "曾经的版本")
        } else {
            check(restored.id == local.id && prior.applyTo(restored) == local)
        }
        val mark = restored.readingRevision().toString() + ",1,23,100"
        check(marks.getString(restored.id, null) == mark)
        val pending = checkNotNull(app.drafts.read(restored.id))
        val edited = expected("继续编辑")
        check(pending.getString("body") == edited.body && pending.photoOffsets() == edited.offsets)
        check(pending.getJSONArray("position").getInt(1) == edited.runs[2].length)

        val pieces = DiaryPhotoLayout.from(restored.markdown, restored.photos, restored.photoOffsets).pieces()
        val cited = citedMoments(pieces, moments)
        check(cited.keys == setOf(copied.id, meal.id))
        val quote = cited.getValue(copied.id)
        check(quote.key == "moment/" + noteBlock && quote.refs == restored.photos.take(2))
        check(cited.getValue(meal.id).key == "moment/" + mealBlock)
        val rows = revisitRecords(listOf(restored), listOf(copied))
        val excluded = StoryOptions(excluded = setOf("thought/" + copied.id))
        check(!excluded.includes(quote) && StoryOptions(excluded = setOf("thought/" + note.id)).includes(quote))
        check(photos.storyPhotoChoices(rows, excluded).single().ref == restored.photos.last())
        val all = photos.storyPhotoChoices(rows, StoryOptions())
        check(all.hiddenPhotos(setOf(copied.photos.first())) == setOf(copied.photos.first(), quote.refs.first()))
        val page = app.storyHtml(rows, excluded)
        try {
            val html = page.file.readText()
            check(privateText !in html && note.text !in html && "吃喝快照" in html)
            check(page.photos == 1 && page.records == 1 && page.missing == 0)
        } finally { page.discard() }
        val drafts = photos.draftPreferences.all
        check(preview().let { it.total == 0 && it.conflicts.isEmpty() })
        marks.edit().clear().apply()
        check(readJournal(dest, photos, backup, true, restoreReading = true).total == 0)
        check(marks.getString(restored.id, null) == mark && photos.draftPreferences.all == drafts)
        check(dest.versions().list(restored.id) == listOf(prior))
        // Keep distinct edits visible even when the only change is the source URI.
        val changed = layout("备份日记", UUID.randomUUID().toString(), meal.id, speaker)
        dest.diaries().save(restored.copy(markdown = changed.body, photoOffsets = changed.offsets))
        check(preview().conflicts.any { it.id == incoming.id })
    } finally {
        source.close()
        dest.close()
        prefs.forEach { targetContext.deleteSharedPreferences(it) }
        dir.deleteRecursively()
    }
}
