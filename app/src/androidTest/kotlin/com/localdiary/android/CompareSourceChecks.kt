package com.localdiary.android

import android.app.Instrumentation
import android.content.ContextWrapper
import android.graphics.Bitmap
import androidx.room.Room
import com.localdiary.android.data.DiaryDatabase
import com.localdiary.android.data.DiaryEntry
import com.localdiary.android.data.Keepsake
import com.localdiary.android.data.LocalPhotos
import com.localdiary.android.data.Thought
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.runBlocking

internal fun Instrumentation.verifyCompareSources() = runBlocking {
    check(targetContext.packageName.endsWith(".daycheck"))
    val folder = File(targetContext.cacheDir, "compare-" + UUID.randomUUID()).apply { check(mkdir()) }
    val stores = mutableSetOf<String>()
    val isolated = object : ContextWrapper(targetContext) {
        override fun getFilesDir() = folder
        override fun getSharedPreferences(name: String, mode: Int) =
            super.getSharedPreferences((folder.name + name).also { stores.add(it) }, mode)
    }
    val db = Room.inMemoryDatabaseBuilder(isolated, DiaryDatabase::class.java).build()
    try {
        val photos = LocalPhotos(isolated)
        fun image(color: Int): String {
            val bitmap = Bitmap.createBitmap(24, 18, Bitmap.Config.ARGB_8888)
            val out = ByteArrayOutputStream()
            try {
                bitmap.eraseColor(color)
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out))
            } finally {
                bitmap.recycle()
            }
            return out.toByteArray().inputStream().use { photos.importOriginal(it) }
        }
        val shared = image(0xff344566.toInt())
        val other = image(0xff9ead73.toInt())
        val spare = image(0xffefa874.toInt())
        val day = LocalDate.of(2027, 1, 1)
        val zone = ZoneId.of("Asia/Shanghai")
        val midnight = day.atTime(0, 5).atZone(zone).toInstant().toEpochMilli()
        // Same id in two tables and the very same photo, but on distinct days and at distinct sites.
        val diary = DiaryEntry("Twin", day.minusDays(2).toEpochDay(), midnight - 60_000, "", "旧照",
            photos = listOf(shared), latitude = 22.5, longitude = 114.0)
        val note = Thought(diary.id, midnight, zone.id, "散步", photos = listOf(shared),
            latitude = 23.0, longitude = 113.0)
        val food = Thought("Cafe", midnight + 60_000, zone.id, "拿铁", isFood = true, photos = listOf(other))
        db.diaries().save(diary)
        db.thoughts().save(note)
        db.thoughts().save(food)

        suspend fun selected(owner: String): PrintInfo {
            val index = comparisonIndex(db, photos, mapOf(shared to owner))
            check(index.size == 2)
            return index.single { it.ref == shared }.also { check(it.owner == owner) }
        }
        val original = selected("diary/Twin")
        val moment = selected("thought/Twin")
        check(original.day == day.minusDays(2) && original.site == (22.5 to 114.0))
        check(moment.day == day && moment.site == (23.0 to 113.0))
        val album = comparisonIndex(db, photos)
        check(album.size == 2 && album.single { it.ref == shared } == moment)
        val drink = album.single { it.ref == other }
        check(drink.owner == "food/Cafe" && drink.day == day)

        suspend fun stamps(pair: List<PrintInfo>) = pair.map { checkNotNull(photos.comparisonStamp(it)) }
        val pair = listOf(original, drink)
        val alternate = listOf(moment, drink)
        val saved = stamps(pair)
        val alternateStamps = stamps(alternate)
        suspend fun current() = db.comparisonCurrent(photos, pair, saved)
        suspend fun otherCurrent() = db.comparisonCurrent(photos, alternate, alternateStamps)
        check(current() && otherCurrent())
        check(!db.comparisonCurrent(photos, pair.take(1), saved.take(1)))
        check(!db.comparisonCurrent(photos, pair, saved.take(1)))
        check(!db.comparisonCurrent(photos, listOf(original, moment), listOf(saved[0], alternateStamps[0])))
        check(!db.comparisonCurrent(photos, listOf(original.copy(owner = null), drink), saved))

        db.diaries().save(diary.copy(markdown = "更新文字", photos = listOf(spare, shared)))
        check(current())
        db.diaries().save(diary.copy(epochDay = day.toEpochDay()))
        check(!current() && otherCurrent())
        db.diaries().save(diary.copy(deletedAt = midnight))
        check(!current() && otherCurrent())
        db.diaries().save(diary.copy(photos = listOf(spare)))
        // Even a different owner on the *same* day cannot substitute for the selected diary.
        db.diaries().save(diary.copy(id = "Other"))
        check(!current() && otherCurrent())
        db.diaries().save(diary)
        db.thoughts().save(note.copy(zoneId = "UTC"))
        check(current() && !otherCurrent())
        db.thoughts().save(note.copy(isFood = true))
        check(current() && !otherCurrent())
        db.thoughts().save(note)
        db.thoughts().save(food.copy(isFood = false))
        check(!current() && !otherCurrent())
        db.thoughts().save(food.copy(photos = emptyList()))
        check(!current())
        db.thoughts().save(food.copy(deletedAt = midnight))
        check(!current())
        db.thoughts().save(food)
        check(current() && otherCurrent())

        // Special entry points can contribute the opening image only. They must not
        // put a draft, favorite or historical attachment into the general picker.
        suspend fun extraCurrent(item: PrintInfo): Boolean {
            val selection = listOf(item, drink)
            return db.comparisonCurrent(photos, selection, stamps(selection))
        }
        val before = day.minusDays(5)
        val version = diary.copy(epochDay = before.toEpochDay(), photos = listOf(spare)).asVersion(midnight)
        val favorite = Keepsake("Kept", "favorite", "照片", photos = listOf(spare))
        db.versions().add(version)
        db.keepsakes().save(favorite)
        val historical = PrintInfo(spare, before, owner = "history/$midnight/${diary.id}")
        val kept = PrintInfo(spare, null, owner = "favorite/${favorite.id}")
        val draft = PrintInfo("draft:" + UUID.randomUUID(), null, owner = "editing")
        photos.original(spare).copyTo(photos.readableFile(draft.ref))
        check(extraCurrent(historical) && extraCurrent(kept) && extraCurrent(draft))
        check(!extraCurrent(kept.copy(owner = "editing")))
        check(comparisonIndex(db, photos).none { it.ref == spare || it.ref == draft.ref })
        db.versions().remove(listOf(version))
        check(!extraCurrent(historical) && extraCurrent(kept))
        db.keepsakes().delete(favorite.id)
        check(!extraCurrent(kept))

        // Restore a different valid image at the same path without changing any database row.
        val file = photos.original(shared)
        check(photos.original(spare).renameTo(file))
        check(!current() && !otherCurrent())
        val refreshed = stamps(pair)
        check(refreshed.first() != saved.first() && db.comparisonCurrent(photos, pair, refreshed))
        check(photos.original(other).delete())
        check(photos.comparisonStamp(drink) == null)
        check(!db.comparisonCurrent(photos, pair, refreshed))
    } finally {
        db.close()
        stores.forEach { targetContext.deleteSharedPreferences(it) }
        folder.deleteRecursively()
    }
}
