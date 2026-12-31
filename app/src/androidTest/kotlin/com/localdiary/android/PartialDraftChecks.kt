package com.localdiary.android

import android.app.Instrumentation
import android.content.ContextWrapper
import androidx.core.content.FileProvider
import androidx.room.Room
import com.localdiary.android.data.DiaryDatabase
import com.localdiary.android.data.LocalPhotos
import java.io.File
import java.time.LocalDate
import java.util.UUID
import java.util.zip.ZipFile
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject

internal fun Instrumentation.verifyPartialDrafts() = runBlocking {
    val app = targetContext.applicationContext as DiaryApplication
    check(app.packageName.endsWith(".daycheck"))
    val folder = File(app.cacheDir, "partial-" + UUID.randomUUID()).apply { check(mkdirs()) }
    val names = mutableSetOf<String>()
    val photos = LocalPhotos(object : ContextWrapper(app) {
        override fun getFilesDir() = folder
        override fun getSharedPreferences(name: String, mode: Int) =
            super.getSharedPreferences((folder.name + name).also { names.add(it) }, mode)
    })
    val target = Room.inMemoryDatabaseBuilder(app, DiaryDatabase::class.java).build()
    val zip = File.createTempFile("partial-", ".zip", File(app.cacheDir,"story-cards").apply { mkdirs() })
    val earlier = File.createTempFile("existing-", ".zip", zip.parentFile)
    var uri = FileProvider.getUriForFile(app, app.packageName + ".cards", earlier)
    val prefs = app.photos.draftPreferences
    val history = app.getSharedPreferences("backup-history",0)
    val baseline = history.all
    val session = BackupSession(app)
    val key = "new-diary/" + folder.name
    val whenWritten = LocalDate.of(2027, 3, 5).toEpochDay()
    val legacy = JSONObject().put("body","合上伞").put("day",whenWritten).put("photoReceipt","private-receipt")
    val chat = JSONObject().put("items",JSONObject().put("one", JSONObject().put("input","到啦")))
    val lost = "draft:" + UUID.randomUUID()
    val broken = "不能出现在任何备份文件或提示中"
    val rows = linkedMapOf(
        key to legacy.toString(), "chats/$key" to chat.toString(), "chats/$key-alone" to chat.toString(),
        "$key-2" to JSONObject().put("body","回家的路").put("photos",JSONArray().put(lost)).toString(),
        "$key-3" to legacy.toString(), "chats/$key-3" to "{$broken",
        "$key-4" to legacy.put("day",Long.MAX_VALUE).put("body",broken).toString(),
        "$key-5" to """{"body":"$broken"}""", "chats/$key-5" to """{"items":42}"""
    )
    val badType = "$key-type"
    suspend fun save(approved: String?) {
        withContext(Dispatchers.Main) { session.export(uri, 0L, approved) }
        withTimeout(20000) { while (withContext(Dispatchers.Main) { session.busy }) delay(50) }
    }
    try {
        val before = prepareDraftExport(app.photos, prefs.all)
        check(prefs.edit().apply {
            rows.forEach { (k,v) -> putString(k,v) }
            putInt(badType, 3)
        }.commit())
        val snapshot = prefs.all
        val prepared = prepareDraftExport(app.photos,snapshot)
        check(prepared.missing == before.missing + 1 && prepared.unreadable == before.unreadable + 4)
        check(prepared.rows.keys - before.rows.keys == setOf(key,"chats/$key","$key-2","chats/$key-alone"))
        val estimate = estimateBackup(app.database,app.photos,snapshot)
        check(estimate.unreadable == prepared.unreadable && estimate.fingerprint == prepared.fingerprint)
        check(prepareDraftExport(app.photos,snapshot.toSortedMap(reverseOrder())).fingerprint == prepared.fingerprint)
        earlier.writeText("保留原文件")
        save(null)
        check(earlier.readText() == "保留原文件" && session.estimateRevision == 1)
        check("草稿或附件有变化" in session.message)
        // A companion changed while the system file picker was open. Even though
        // the counts match, the previous approval must not truncate the file.
        check(prefs.edit().putString("$key-3","""{"body":"修改后的$broken"}""").commit())
        val updated = prefs.all
        val revised = prepareDraftExport(app.photos,updated)
        check(revised.unreadable == prepared.unreadable && revised.fingerprint != prepared.fingerprint)
        save(prepared.fingerprint)
        check(earlier.readText() == "保留原文件" && session.estimateRevision == 2)
        check("草稿或附件有变化" in session.message)
        save(revised.fingerprint)
        check(earlier.readText() == "保留原文件" && "文件已有内容" in session.message)
        uri = FileProvider.getUriForFile(app, app.packageName + ".cards", zip)
        // The identical file is still missing, but it is now part of a different edit.
        val newText = JSONObject(updated["$key-2"] as String).put("body", broken).toString()
        check(prefs.edit().putString("$key-2", newText).commit())
        save(revised.fingerprint)
        check(zip.length() == 0L && "草稿或附件有变化" in session.message && broken !in session.message)
        check(prefs.edit().putString("$key-2", updated["$key-2"] as String).commit())
        save(revised.fingerprint)
        check(!session.completed && "未标记为完整备份" in session.message && broken !in session.message) { session.message }
        check(prefs.all == updated && history.all == baseline)
        val health = inspectBackup(zip)
        check(!health.full && health.unreadableDrafts == prepared.unreadable && health.missingDraftMedia == prepared.missing)
        check("部分备份" in health.describe() && "份无法读取的草稿" in health.describe())
        ZipFile(zip).use {
            val text = it.document("drafts.json")
            check(broken !in text && "private-receipt" !in text && lost !in text)
            val entry = JSONObject(text).getJSONObject(key)
            check(entry.getJSONObject("chat").getLong("day") == whenWritten)
            check(entry.getJSONObject("body").getJSONArray("photos").length() == 0)
        }
        val preview = readJournal(target, photos, zip, false)
        check(preview.drafts >= 2 && photos.draftPreferences.all.isEmpty())
        readJournal(target, photos, zip, true)
        val store = DiaryDrafts(photos)
        check(store.read(key)?.getString("body") == "合上伞")
        check(store.conversation(key, "one")?.input == "到啦")
        check(store.conversation("$key-alone", "one")?.input == "到啦" && store.conversationDay("$key-alone") == null)
        check(store.read("$key-2")?.getString("body") == "回家的路")
        check(readJournal(target,photos,zip,false).conflicts.isEmpty())
        check(!store.isDamaged(key) && !photos.draftPreferences.contains("$key-3"))
        // No missing attachments at all, just a damaged record, is still partial.
        val damagedOnly = prepareDraftExport(photos, mapOf(key to "{"))
        check(damagedOnly.unreadable == 1 && damagedOnly.missing == 0 && damagedOnly.fingerprint != null)
        writeCompleteBackup(target,photos,zip.outputStream(),history,draftSnapshot=damagedOnly.rows,
            unreadableDrafts=damagedOnly.unreadable) { zip.inputStream() }
        check(inspectBackup(zip).let { !it.full && it.unreadableDrafts == 1 && it.missingDraftMedia == 0 })
        check(history.all == baseline)

        // A second writer has updated the chat after import. Recovery must
        // preserve the entire pair with its file while undoing untouched rows.
        val shared = photos.restoreDraftPhoto(UUID.randomUUID().toString(), 3) { "abc".byteInputStream() }
        val unneeded = photos.restoreDraftPhoto(UUID.randomUUID().toString(), 3) { "def".byteInputStream() }
        val kept = photos.importOriginal("xyz".byteInputStream())
        val obsolete = photos.importOriginal("old".byteInputStream())
        val draft = "new-diary/recovery"
        val pending = "chats/$draft"
        val other = "new-diary/second"
        val written = JSONObject().put("body","还在写").put("photos",JSONArray().put(shared)).toString()
        val initial = mapOf(draft to written, pending to chat.toString(), other to """{"body":"已导入"}""")
        val old = mapOf(draft to null, pending to null, other to """{"body":"原来的"}""")
        val damagedRef = kept.replace("-","\\u002d")
        check(photos.draftPreferences.edit().apply {
            initial.forEach { (k,v) -> putString(k,v) }
            putInt(pending, 123)
            putString("quick/unfinished", """{"photos":["$damagedRef"],"body":""")
        }.commit())
        rollbackDraftArchive(photos,old,initial,listOf(shared,unneeded),listOf(kept,obsolete))
        val result = photos.draftPreferences.all
        check(result[draft]==written && result[pending]==123 && result[other]==old[other])
        check(photos.readableFile(shared).readText()=="abc" && !photos.readableFile(unneeded).exists())
        check(photos.original(kept).readText()=="xyz" && !photos.original(obsolete).exists())
        target.releasePast(photos, listOf(kept))
        check(photos.original(kept).isFile)
    } finally {
        prefs.edit().apply { for (k in rows.keys) remove(k); remove(badType) }.commit()
        target.close()
        zip.delete()
        earlier.delete()
        folder.deleteRecursively()
        names.forEach { app.deleteSharedPreferences(it) }
    }
}
