package com.localdiary.android

import android.app.Instrumentation
import android.content.ContextWrapper
import android.graphics.Bitmap
import androidx.room.Room
import com.localdiary.android.data.*
import java.io.File
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject

internal fun Instrumentation.verifyBackupLongevity() = runBlocking {
    val dir = File(targetContext.cacheDir, "backup-count-" + UUID.randomUUID()).apply { mkdirs() }
    val prefs = mutableSetOf<String>()
    val ctx = object : ContextWrapper(targetContext) {
        override fun getFilesDir() = dir
        override fun getSharedPreferences(name: String, mode: Int) =
            super.getSharedPreferences((dir.name + name).also { prefs.add(it) }, mode)
    }
    val photos = LocalPhotos(ctx)
    val db = Room.inMemoryDatabaseBuilder(targetContext, DiaryDatabase::class.java).build()
    val backup = File(dir, "copy.zip")
    val history = ctx.getSharedPreferences("backup-history", 0)
    val shops = ctx.drinkArtPrefs()
    val cities = ctx.cityArtPrefs()
    fun changed() = changedRecords(artworkSignatures(shops.all, cities.all),
        history.getString("artBaseline", null)?.let(::JSONObject))
    fun stamp(color: Int) = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888).let {
        try {
            it.eraseColor(color)
            it.stampData()
        } finally { it.recycle() }
    }
    try {
        checkOrderTransfer(db, photos, backup)
        val day = LocalDate.of(2026, 12, 27)
        val pink = stamp(0xffefc9cc.toInt())
        val blue = stamp(0xff939fb0.toInt())
        val shop = ShopDrawing("小店", pink, blue)
        ctx.mergeDrawings(listOf(shop))
        ctx.mergeCityArt(mapOf("小店" to pink))
        // Legacy backups have no baseline. A shop and a city may share the same key.
        check(changed() == 2)
        db.personal().save(Person("p", "小雨"))
        db.personal().save(Visit("v", day.toEpochDay(), "", selfRecorded = true, temperatureTenths = 378))
        db.personal().save(AnnualDate("anniversary", "初见", 4, 25))
        db.keepsakes().save(Keepsake("topic", "topic", "看海"))
        writeCompleteBackup(db, photos, backup.outputStream(), history) {
            cities.edit().putString("小店", blue).apply()
            backup.inputStream()
        }
        val inventory = inspectBackup(backup)
        check(inventory.full && inventory.records == 0)
        check(readJournal(db, photos, backup, false).total == 0)
        for (name in listOf("人物", "健康记录", "生日与纪念日", "收藏与专题等", "店铺图案", "城市邮戳")) {
            check(inventory.inventory[name] == 1 && "$name 1" in inventory.describe())
        }
        check("0 条记录" !in inventory.describe() && "小雨" !in inventory.describe())
        // Verification can take minutes. A concurrent edit must still show as pending.
        check(changed() == 1)
        cities.edit().putString("小店", pink).apply()
        check(changed() == 0)
        val key = artKey(shop.name)
        shops.edit().putString(key, shop.copy(seal = pink).json()).apply()
        check(changed() == 1)
        cities.edit().remove("小店").apply()
        check(changed() == 2)
        check(PendingBackup(2, 1 to 2, changed()).total == 7)
        check(PendingBackup(2, 1 to 2, -1).total == 0)
        check(runCatching {
            writeCompleteBackup(db, photos, backup.outputStream(), history) { byteArrayOf(0).inputStream() }
        }.isFailure)
        check(changed() == 2)
        writeCompleteBackup(db, photos, backup.outputStream(), history, missingDraftMedia = 1) { backup.inputStream() }
        check(changed() == 2)
        check(inspectBackup(backup).describe().startsWith("部分备份"))
        db.diaries().save(DiaryEntry("d", day.toEpochDay(), 12345L, "", "一束花"))
        val thought = Thought("t", 12345L, "Asia/Shanghai", "早安")
        db.thoughts().save(thought)
        db.thoughts().save(thought.copy(id = "f", isFood = true, text = "面包"))
        writeCompleteBackup(db, photos, backup.outputStream(), history) { backup.inputStream() }
        check(changed() == 0)
        val mixed = inspectBackup(backup)
        check(mixed.records == 3 && listOf("日记", "碎碎念", "吃喝").all { mixed.inventory[it] == 1 })
        backup.outputStream().use { exportJournal(db, photos, it, diaryYear = day.year) }
        val annual = inspectBackup(backup)
        check(!annual.full && annual.records == 1 && annual.describe().startsWith("记录包"))
        check("健康记录" !in annual.describe() && "店铺图案" !in annual.describe())
        checkCoverTransfer(db, photos, backup, day, android.util.Base64.decode(pink, android.util.Base64.NO_WRAP))
    } finally {
        db.close()
        prefs.forEach { targetContext.deleteSharedPreferences(it) }
        dir.deleteRecursively()
    }
}

private suspend fun checkOrderTransfer(db: DiaryDatabase, photos: LocalPhotos, backup: File) {
    val details = FoodDetails(FoodKind.Drink, "小店", "抹茶")
    val row = Thought("order", 12345L, "Asia/Shanghai", "下午茶", true, details)
    fun note(text: String) = row.copy(foodDetails = details.copy(nextOrder = text))
    fun oldVersion(vararg fields: String) = versionOf(JSONArray(listOf<Any?>(
        row.createdAt, row.zoneId, row.text, true, "Drink", "小店", "抹茶", emptyList<String>(),
        null, null, null, null, null
    ) + fields.toList()).toString())
    val incoming = note("MilkTea")
    val local = row.copy(foodDetails = details.copy(drinkCategory = "MilkTea"))
    val comment = RecordComment("c", "2026-12-27T12:00:00+08:00", "好喝")
    val comments = listOf(comment)
    val variants = listOf(
        incoming to local,
        note("sugar=Three") to row.copy(foodDetails = details.copy(drinkSugar = DrinkSugar.Three)),
        note("temperature=LessIce") to row.copy(foodDetails = details.copy(drinkTemperature = DrinkTemperature.LessIce)),
        note(PhotoReferences().encodeComments(comments)) to row.copy(comments = comments)
    )
    for ((a, b) in variants) {
        val old = oldVersion(a.foodDetails.nextOrder)
        check(a.revision(emptyList()) != b.revision(emptyList()))
        check(a.revision(emptyList()) != old && b.revision(emptyList()) != old)
    }
    check(row.revision(emptyList()) == oldVersion())
    val pair = row.copy(foodDetails = details.copy(nextOrder = "换燕麦奶", drinkCategory = "MilkTea"))
    check(pair.revision(emptyList()) == oldVersion("换燕麦奶", "MilkTea"))

    val history = photos.context.getSharedPreferences("order-history", 0)
    val topic = Keepsake("cups", "topic", "下午茶", recordKeys = listOf("food/order"))
    db.thoughts().save(incoming)
    db.keepsakes().save(topic)
    writeCompleteBackup(db, photos, backup.outputStream(), history) { backup.inputStream() }
    val baseline = JSONObject(checkNotNull(history.getString("baseline", null)))
    fun pending(value: Thought) = changedRecords(backupSignatures(emptyList(), listOf(value)), baseline)
    check(pending(incoming) == 0 && pending(local) == 1)
    db.thoughts().save(local)
    db.keepsakes().delete(topic.id)
    suspend fun preview() = readJournal(db, photos, backup, false)
    val conflict = preview().conflicts.single()
    check(conflict.id == "food/order" && "点单信息" in conflict.differences)
    db.thoughts().save(row)
    check(preview().let { it.conflicts.isEmpty() && it.food == 1 })
    db.thoughts().save(local)

    // Previous releases allocated the copy ID using the packed fields. A related
    // topic must still find that copy when restoring the same archive again.
    val seed = oldVersion("MilkTea")
    val oldCopy = UUID.nameUUIDFromBytes("journal/food/order/$seed/0".toByteArray()).toString()
    db.thoughts().save(incoming.copy(id = oldCopy))
    check(preview().let { it.conflicts.isEmpty() && it.food == 0 })
    check(readJournal(db, photos, backup, true).food == 0)
    check(db.keepsakes().find(topic.id)?.recordKeys == listOf("food/$oldCopy"))
    // Clearing the original order must not cause automatic supplementation to
    // overwrite it with the contents of a copy already kept on this phone.
    db.thoughts().save(row)
    check(row.canSupplement(incoming) && readJournal(db, photos, backup, true).total == 0)
    check(db.thoughts().find(row.id) == row)
    db.thoughts().save(local)
    db.keepsakes().delete(topic.id)

    // Editing that copy to the other interpretation must not hide the conflict.
    db.thoughts().save(local.copy(id = oldCopy))
    check(preview().conflicts.single() == conflict)
    val both = RestoreDecision(conflict.localVersion, conflict.backupVersion, RestoreChoice.Both)
    check(readJournal(db, photos, backup, true, mapOf(conflict.id to both)).food == 1)
    val added = db.thoughts().snapshot().single { it.foodDetails == incoming.foodDetails }
    check(added != incoming && db.keepsakes().find(topic.id)?.recordKeys == listOf("food/${added.id}"))
    check(db.thoughts().find(row.id) == local && db.thoughts().find(oldCopy) == local.copy(id = oldCopy))
    check(preview().let { it.conflicts.isEmpty() && it.total == 0 })
    check(readJournal(db, photos, backup, true).total == 0 && db.thoughts().snapshot().size == 3)
    db.keepsakes().delete(topic.id)
    listOf(row.id, oldCopy, added.id).forEach { db.thoughts().delete(it) }
}

private suspend fun Instrumentation.checkCoverTransfer(
    db: DiaryDatabase, photos: LocalPhotos, backup: File, day: LocalDate, picture: ByteArray
) {
    val epoch = day.toEpochDay()
    val noon = day.atTime(12, 0).atZone(java.time.ZoneId.of("Asia/Shanghai")).toInstant().toEpochMilli()
    fun image() = photos.importOriginal(picture.inputStream())
    val diary = DiaryEntry("flowers", epoch, noon, "", "买到了洋桔梗。", photos = listOf(image()))
    val thought = Thought("market", noon, "Asia/Shanghai", "花市", photos = listOf(image()))
    val cover = Keepsake("cover/$epoch", "cover", "日历封面", recordKeys = listOf("diary/flowers", "thought/market"),
        photos = listOf(image()), epochDay = epoch)
    db.diaries().save(diary)
    db.thoughts().save(thought)
    db.keepsakes().save(cover)
    val bookmarks = photos.context.getSharedPreferences("bookmarks", 0)
    val originalMark = "${diary.readingRevision()},1,24,$noon"
    bookmarks.edit().putString(diary.id, originalMark).apply()
    suspend fun export(source: DiaryDatabase) {
        backup.outputStream().use { exportJournal(source, photos, it) }
    }
    export(db)
    val edited = diary.copy(markdown = "买到了白色的洋桔梗。")
    val localMark = "${edited.readingRevision()},1,37,${noon + 1}"
    db.diaries().save(edited)
    bookmarks.edit().putString(edited.id, localMark).apply()
    val conflict = readJournal(db, photos, backup, false).conflicts.single()
    check(conflict.id == diary.id)
    val keepBoth = RestoreDecision(conflict.localVersion, conflict.backupVersion, RestoreChoice.Both)
    readJournal(db, photos, backup, true, mapOf(conflict.id to keepBoth))
    val copy = db.diaries().snapshot().single { it.markdown == diary.markdown }
    check(copy.id != diary.id)
    val expected = cover.copy(recordKeys = cover.recordKeys + "diary/${copy.id}")
    suspend fun verify(source: DiaryDatabase) {
        val saved = source.keepsakes().coversBetween(epoch, epoch + 1).single()
        check(saved == expected.copy(photos = saved.photos))
        check(photos.original(saved.photos.single()).readBytes().contentEquals(picture))
        check(source.diaries().find(copy.id)?.markdown == diary.markdown)
        check(source.diaries().find(diary.id)?.markdown == "买到了白色的洋桔梗。")
    }
    verify(db)
    check(db.keepsakes().find(cover.id)?.photos == cover.photos)
    // The first import kept local preferences. Restoring them later must find
    // the copy, without moving the reader's place in the edited original.
    check(!bookmarks.contains(copy.id) && bookmarks.getString(diary.id, null) == localMark)
    check(readJournal(db, photos, backup, true, restoreReading = true).keepsakes == 0)
    check(bookmarks.getString(copy.id, null) == originalMark && originalMark.validReadingMark(copy))
    check(bookmarks.getString(diary.id, null) == localMark)
    verify(db)
    export(db)
    suspend fun transfer() {
        val next = Room.inMemoryDatabaseBuilder(targetContext, DiaryDatabase::class.java).build()
        try {
            check(readJournal(next, photos, backup, false).conflicts.isEmpty())
            readJournal(next, photos, backup, true)
            verify(next)
            check(readJournal(next, photos, backup, false).total == 0)
            export(next)
        } finally { next.close() }
    }
    // The second phone must be able to export a restorable backup of its own.
    repeat(2) { transfer() }

    // Recreate the extra row written by older releases; only its derived id is accepted.
    val legacy = cover.copy(recordKeys = listOf("diary/" + copy.id, "thought/market"), photos = listOf(image()))
    val revision = versionOf(legacy.archiveRow(listOf(picture.inputStream().contentHash())).toString())
    val derived = UUID.nameUUIDFromBytes("related/${cover.id}/$revision".toByteArray()).toString()
    db.keepsakes().save(cover)
    db.keepsakes().save(legacy.copy(id = derived))
    export(db)
    transfer()
    db.keepsakes().delete(derived)
    db.keepsakes().save(legacy.copy(id = "unexpected"))
    export(db)
    check(runCatching { readJournal(db, photos, backup, false) }.exceptionOrNull() is IllegalArgumentException)
}
