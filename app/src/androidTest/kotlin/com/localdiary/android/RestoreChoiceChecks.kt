package com.localdiary.android

import android.app.Instrumentation
import androidx.room.Room
import com.localdiary.android.data.*
import java.io.File

internal suspend fun Instrumentation.verifyRestoreChoices() {
    val source = Room.inMemoryDatabaseBuilder(targetContext, DiaryDatabase::class.java).build()
    val dest = Room.inMemoryDatabaseBuilder(targetContext, DiaryDatabase::class.java).build()
    val zip = File.createTempFile("restore-choices", ".zip", targetContext.cacheDir)
    val photos = LocalPhotos(targetContext)
    val refs = mutableSetOf<String>()
    fun attachment(value: String) = photos.importOriginal(value.byteInputStream()).also(refs::add)
    try {
        val incoming = DiaryEntry("choice", 2, 123, "", "凌晨补记", photos = listOf(attachment("AAAA")))
        val local = incoming.copy(markdown = "本机原稿", photos = listOf(attachment("BBBB")))
        source.diaries().save(incoming)
        zip.outputStream().use { exportJournal(source, photos, it, draftSnapshot = emptyMap<String, String>()) }
        dest.diaries().save(local)
        suspend fun preview() = readJournal(dest, photos, zip, false).conflicts.single()
        val conflict = preview()
        check("正文" in conflict.differences && "附件" in conflict.differences)
        suspend fun choose(choice: RestoreChoice) = readJournal(dest, photos, zip, true, mapOf(local.id to
            RestoreDecision(conflict.localVersion, conflict.backupVersion, choice)))
        check(choose(RestoreChoice.Local).skipped == 1 && dest.diaries().find(local.id) == local)
        dest.diaries().save(local.copy(markdown = "预览后有修改"))
        check(runCatching { choose(RestoreChoice.Backup) }.isFailure)
        check(dest.diaries().find(local.id)?.markdown == "预览后有修改")
        dest.diaries().save(local)
        check(choose(RestoreChoice.Both).diaries == 1)
        val copy = dest.diaries().snapshot().single { it.id != local.id }
        refs += copy.photos
        check(copy.markdown == incoming.markdown && photos.original(copy.photos.single()).readText() == "AAAA")
        check(dest.diaries().find(local.id) == local && readJournal(dest, photos, zip, true).skipped == 1)
        dest.diaries().delete(copy.id)
        check(choose(RestoreChoice.Backup).diaries == 1)
        val replaced = dest.diaries().find(local.id)!!
        refs += replaced.photos
        check(replaced.markdown == incoming.markdown && photos.original(replaced.photos.single()).readText() == "AAAA")
        check(dest.versions().list(local.id).single().applyTo(replaced) == local)
        check(photos.original(local.photos.single()).readText() == "BBBB")
        check(readJournal(dest, photos, zip, true).skipped == 1)
        dest.replaceFromHistory(photos, replaced, null)
        check(!photos.original(local.photos.single()).exists())
    } finally {
        source.close()
        dest.close()
        zip.delete()
        refs.forEach(photos::remove)
    }
}
