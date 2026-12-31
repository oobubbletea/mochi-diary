package com.localdiary.android

import android.graphics.Bitmap
import com.localdiary.android.data.DiaryEntry
import com.localdiary.android.data.Keepsake
import com.localdiary.android.data.Person
import kotlinx.coroutines.runBlocking
import java.time.LocalDate
import java.util.UUID

internal fun verifySearchRefinements(app: DiaryApplication) {
    val jan = LocalDate.of(2024, 1, 3)
    val mar = LocalDate.of(2024, 3, 1)
    val base = SearchFilters(moods = setOf(MoodFilter(RecordKind.Diary, "calm")))
    val recent = RecentSearch("小夏", RecordKind.Diary, base.during(SearchPeriod.Month, jan), pinned = true)
    val restored = RecentSearch.read(recent.json())
    check(restored == recent && "本月" in restored.labels())
    val updated = restored.filters.asOf(mar)
    check(updated.accepts(mar) && !updated.accepts(mar.minusDays(1)) && updated.moods == base.moods)
    check(restored.identity() == recent.copy(filters = updated, pinned = false).identity())
    val thisYear = base.during(SearchPeriod.Year, jan)
    check(thisYear.from == recent.filters.from && thisYear.to == recent.filters.to)
    check(thisYear.asOf(mar).accepts(jan) && !updated.accepts(jan))
    check(recent.copy(filters = thisYear).identity() != recent.identity())
    val legacy = recent.json().apply { remove("period") }
    val absolute = RecentSearch.read(legacy)
    check(absolute.filters.asOf(mar) == recent.filters.copy(period = null))
    check(absolute.identity() != recent.identity())
    val photoSearch = recent.copy(filters = recent.filters.copy(photoBacks = true))
    check(RecentSearch.read(photoSearch.json()) == photoSearch)
    check(photoSearch.identity() != recent.identity() && "照片背面" in photoSearch.labels())
    check(SearchFilters(photoBacks = true).forCategory(RecordKind.Food).active)
    val lastMonth = base.during(SearchPeriod.LastMonth, jan)
    check(lastMonth.from == LocalDate.of(2023, 12, 1).toEpochDay())
    check(lastMonth.to == LocalDate.of(2023, 12, 31).toEpochDay())
    val leap = lastMonth.asOf(mar)
    check(leap.from == LocalDate.of(2024, 2, 1).toEpochDay())
    check(leap.to == LocalDate.of(2024, 2, 29).toEpochDay())
    check(leap.during(null, mar) == base)
    val lastYear = base.during(SearchPeriod.LastYear, jan)
    check(lastYear.from == LocalDate.of(2023, 1, 1).toEpochDay() && lastYear.to == lastMonth.to)
    val week = base.during(SearchPeriod.Week, jan).asOf(mar)
    check(week.accepts(mar.minusDays(6)) && !week.accepts(mar.minusDays(7)))

    // The relative range moves, but the same checked rows and pending topic
    // belong to this search until the user changes its actual criteria.
    val rolling=recent.copy(filters=week)
    val nextDay=rolling.copy(filters=week.asOf(mar.plusDays(1)))
    check(rolling.filters!=nextDay.filters && rolling.batchOwner()==nextDay.batchOwner())
    val batch=listOf("diary/today","diary/yesterday")
    val saved=LinkEditStore().save(rolling.batchOwner(),batch,LinkEdits(added=batch))
    val choices=LinkEditStore().restore(nextDay.batchOwner(),batch,saved)
    check(!choices.unavailable && choices.added==batch)
    check(choices.checked(setOf(batch.first())).added==batch.take(1))
    check(rolling.batchOwner()!=rolling.copy(filters=week.copy(period=null)).batchOwner())
    check(rolling.batchOwner()!=rolling.copy(query="小禾").batchOwner())
    check(rolling.batchOwner()!=rolling.copy(category=RecordKind.Thought).batchOwner())
    check(rolling.batchOwner()!=rolling.copy(filters=week.copy(moods=emptySet())).batchOwner())
    check(recent.batchOwner()!=recent.copy(filters=thisYear).batchOwner())

    val ref = UUID.randomUUID().toString()
    val file = app.photos.original(ref)
    val feb = DiaryEntry("feb", LocalDate.of(2024, 2, 3).toEpochDay(), 100, "", "小夏捡到一只贝壳。",
        moods = listOf("calm"), photos = listOf(ref))
    val dec = feb.copy(id = "dec", epochDay = LocalDate.of(2024, 12, 13).toEpochDay(), photos = emptyList())
    val early = feb.copy(id = "early", createdAt = 50, markdown = "风筝", photos = emptyList())
    val other = dec.copy(id = "other", markdown = "2月要去看花。")
    val person = Person("friend", "小夏", listOf("Xia Lin"))
    val index = RecordSearchIndex(listOf(feb, dec, early, other), emptyList(), emptyList(), listOf(person))
    check(index.search("2月　贝壳").single().record.key == "diary/feb")
    check(index.search("3日 小夏").single().record.key == "diary/feb")
    check(index.search("2月 看花").single().record.key == "diary/other")
    for (date in listOf("2024-02-03", "2024/2/3", "2024年02月03号", "2月3日", "2/3")) {
        check(index.search("$date 小夏").single().record.key == "diary/feb")
    }
    check(index.search("贝壳", leap).single().record.key == "diary/feb")
    try {
        file.parentFile?.mkdirs()
        val image = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)
        file.outputStream().use { check(image.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        image.recycle()
        val back = Keepsake("back", "postcard", "照片背面", "风筝飞上去了。", listOf("diary/feb"),
            sourcePhotoKey = file.photoKey())
        runBlocking {
            val hits = index.searchIncludingBacks("风筝", leap, app.photos, null, listOf(back))
            check(hits.map { it.resultKey } == listOf("back/back", "diary/early"))
            val match = index.searchIncludingBacks("Xia Lin　2月 风筝", leap, app.photos, null, listOf(back)).single()
            check(match.backId == "back" && match.previewRef == ref)
            check(index.searchIncludingBacks("12月 风筝", leap, app.photos, null, listOf(back)).isEmpty())
            check(index.searchIncludingBacks("风筝", leap, app.photos, RecordKind.Thought, listOf(back)).isEmpty())
            val onlyBacks = leap.copy(photoBacks = true)
            val backs = listOf(back, back.copy(id = "missing", sourcePhotoKey = "invalid"),
                back.copy(id = "removed", recordKeys = listOf("diary/removed")), back.copy(id = "empty", note = ""))
            val all = index.searchIncludingBacks("", onlyBacks, app.photos, null, backs).single()
            check(all.backId == "back" && all.snippet == back.note)
            check(index.searchIncludingBacks("贝壳", onlyBacks, app.photos, null, backs).single().backId == "back")
            check(index.searchIncludingBacks("不存在", onlyBacks, app.photos, null, backs).isEmpty())
            check(index.searchIncludingBacks("", onlyBacks, app.photos, RecordKind.Food, backs).isEmpty())
        }
    } finally {
        file.delete()
    }
}
