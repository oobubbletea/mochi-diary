package com.localdiary.android

import android.app.Instrumentation
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.graphics.RectF
import androidx.lifecycle.SavedStateHandle
import androidx.room.Room
import com.localdiary.android.data.*
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.UUID
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject

internal fun Instrumentation.verifyStorageClaims() = runBlocking {
    val app = targetContext.applicationContext as DiaryApplication
    check(app.packageName.endsWith(".daycheck"))
    val made = mutableSetOf<File>()
    val id = UUID.randomUUID().toString()
    val partial = File(app.filesDir, "attachment-work").apply { mkdirs() }
    val cards = File(app.cacheDir, "story-cards").apply { mkdirs() }
    val exported = File(app.cacheDir, "pending-prints").apply { mkdirs() }
    fun old(dir: File, name: String) = File(dir, name).apply {
        check(createNewFile())
        made.add(this)
        writeText("样本")
        check(setLastModified(12345678L))
    }
    val take = EditorRecording(app.cacheDir, id)
    val chunk = old(partial, "$id.part")
    val other = old(partial, id)
    val html = old(cards, "diary-1760001.html")
    val png = old(cards, "diary-$id-001.png")
    val unrelated = old(cards, "diary-$id.png")
    val target = old(exported, id)
    val wav = old(app.cacheDir, take.file.name)
    try {
        // Selecting 'clear' and actually confirming may be separated by a
        // picker, an app switch, or another window reopening a recording.
        val snapshot = app.oldCache().filter { it.file in made }
        check(snapshot.map { it.file }.toSet() == setOf(html, png, chunk, wav, target))
        val pending = withContext(Dispatchers.Main) {
            DocumentExport(app, SavedStateHandle(mapOf("pickerFile" to id)))
        }
        take.attach()
        try {
            CacheUse(chunk).use {
                val first = CacheUse(html)
                CacheUse(html).use {
                    first.close()
                    first.close()
                    png.appendText("更新")
                    check(png.setLastModified(12345678L))
                    check(clearOldCache(snapshot) == 0L)
                    check(made.all(File::exists))
                    check(app.disposableFiles().filter { it in made } == listOf(png))
                    cards.clearExpiredCards()
                    exported.clearExpiredPrints()
                    check(html.exists() && unrelated.exists() && target.exists() && !png.exists())
                }
            }
            check(clearOldCache(snapshot) == "样本".toByteArray().size * 2L)
            check(!chunk.exists() && !html.exists() && other.exists() && wav.exists())
            check(target.exists() && unrelated.exists())
        } finally {
            take.detach(recreating = true)
            withContext(Dispatchers.Main) { pending.finish(null) }
        }
        check(!target.exists() && wav in app.disposableFiles())

        val before = File(app.filesDir, "photos").list().orEmpty().toSet()
        val parts = partial.listFiles().orEmpty().toSet()
        var interrupted = false
        val broken = object : InputStream() {
            override fun read() = error("bulk copy expected")
            override fun read(buffer: ByteArray, off: Int, len: Int): Int {
                if (interrupted) throw IOException("模拟导入中断")
                val active = (partial.listFiles().orEmpty().toSet() - parts).single()
                check(active.setLastModified(12345678L))
                check(active !in app.disposableFiles())
                check(File(app.filesDir, "photos").list().orEmpty().toSet() == before)
                interrupted = true
                return minOf(16, len)
            }
        }
        check(runCatching { app.photos.importOriginal(broken) }.exceptionOrNull() is IOException)
        check(interrupted && partial.listFiles().orEmpty().toSet() == parts)
        check(File(app.filesDir, "photos").list().orEmpty().toSet() == before)
        val photo = context.assets.open("sample-coffee.png").use(app.photos::importOriginal)
        val staged = app.photos.stageCrop(photo, RectF(.2f, .2f, .7f, .7f), true)
        val cropped = app.photos.readableFile(staged)
        try {
            check(app.photos.isImage(staged) && partial.listFiles().orEmpty().toSet() == parts)
            val drafts = app.drafts
            drafts.holdForUndo(id, listOf(staged))
            check(cropped.setLastModified(12345678L))
            val original = app.photos.original(photo)
            check(original.setLastModified(12345678L))
            check(app.disposableFiles().none { it == cropped || it == original })
            drafts.write("new", 21000, "托盘", emptyList(), emptyList(), null, emptyList(), tray = listOf(staged))
            drafts.clear("new")
            check(cropped.length() > 0)
            drafts.holdForUndo(id, emptyList())
            check(!cropped.exists() && original.length() > 0)
        } finally {
            app.drafts.holdForUndo(id, emptyList())
            app.photos.discardDraftPhoto(staged)
            app.photos.remove(photo)
        }
    } finally {
        made.forEach { it.delete() }
    }
    verifyLastOwner()
}

// Expiry can leave an edit draft as sole owner of its original attachment.
// A restore may replace this draft without replacing the long-gone record.
private suspend fun Instrumentation.verifyLastOwner() {
    val dir = File(targetContext.cacheDir, UUID.randomUUID().toString()).apply { check(mkdirs()) }
    val stores = mutableSetOf<String>()
    val photos = LocalPhotos(object : ContextWrapper(targetContext) {
        override fun getFilesDir() = dir
        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
            super.getSharedPreferences((dir.name + name).also(stores::add), mode)
    })
    val source = Room.inMemoryDatabaseBuilder(targetContext, DiaryDatabase::class.java).build()
    val dest = Room.inMemoryDatabaseBuilder(targetContext, DiaryDatabase::class.java).build()
    try {
        val drafts = DiaryDrafts(photos)
        val refs = List(9) { photos.importOriginal("样本-$it".byteInputStream()) }
        val files = refs.map(photos::original)
        val key = "moment/expired"
        val root = Thought("expired", 0L, "UTC", "旧记录", photos = refs)
        dest.thoughts().save(root)
        drafts.writeMoment(key, JSONObject().put("body", "旧稿").put("photos", JSONArray(refs)))
        check(dest.trash().trashThought(root.id, 1L) == 1)
        dest.purgeExpired(photos, retentionMillis + 1L)
        check(files.all(File::exists))
        val diary = DiaryEntry("d", 21000, 2, "", "当前", photos = listOf(refs[1]))
        dest.diaries().save(diary)
        dest.versions().add(diary.copy(photos = listOf(refs[2])).asVersion(1))
        dest.thoughts().save(root.copy(id = "trashed", photos = listOf(refs[3]), deletedAt = 3L))
        dest.personal().save(Visit("v", 21000, "备注", reports = listOf(refs[4]), reportNames = listOf("报告")))
        dest.keepsakes().save(Keepsake("c", "cover", "封面", photos = listOf(refs[5])))
        dest.trash().keep(RemovedItem("r", "就医", "报告", listOf(refs[6]), 4L, "{}"))
        drafts.writeMoment("quick", JSONObject().put("body", "仍在写").put("photos", JSONArray(listOf(refs[7]))))
        val alias = photos.stageDraftPhotos(listOf(refs[8])).single()
        drafts.writeMoment("quick/shared", JSONObject().put("body", "副本").put("photos", JSONArray(listOf(alias))))
        val incoming = JSONObject().put("body", "备份稿").put("photos", JSONArray())
        val zip = File(dir, "restore.zip")
        zip.outputStream().use { exportJournal(source, photos, it, draftSnapshot = mapOf(key to incoming.toString())) }
        val conflict = readJournal(dest, photos, zip, false).conflicts.single()
        check(files.all(File::exists))
        val decision = RestoreDecision(conflict.localVersion, conflict.backupVersion, RestoreChoice.Backup)
        readJournal(dest, photos, zip, true, mapOf(conflict.id to decision))
        check(drafts.read(key)?.getString("body") == "备份稿")
        check(!files.first().exists())
        for (index in 1..7) check(files[index].readText() == "样本-$index")
        check(!files[8].exists())
        val retained = photos.readableFile(alias)
        check(retained.readText() == "样本-8")
        drafts.clear("quick/shared")
        check(!retained.exists())
    } finally {
        source.close()
        dest.close()
        stores.forEach { targetContext.deleteSharedPreferences(it) }
        dir.deleteRecursively()
    }
}
