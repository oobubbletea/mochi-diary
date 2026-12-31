package com.localdiary.android

import android.app.Instrumentation
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.graphics.Bitmap
import androidx.room.Room
import com.localdiary.android.data.DiaryDatabase
import com.localdiary.android.data.LocalPhotos
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.util.zip.ZipOutputStream

internal fun Instrumentation.verifyDamagedDraftRestore() = runBlocking {
    val dir = File(targetContext.cacheDir, "restore-damaged-" + UUID.randomUUID()).apply { check(mkdirs()) }
    val stores = mutableSetOf<String>()
    var duringCopy: (() -> Unit)? = null
    val context = object : ContextWrapper(targetContext) {
        override fun getFilesDir() = dir
        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences {
            val prefs = super.getSharedPreferences((dir.name + name).also { stores.add(it) }, mode)
            if (name != "draft-attachment-sources") return prefs
            return object : SharedPreferences by prefs {
                override fun edit(): SharedPreferences.Editor {
                    val editor = prefs.edit()
                    return object : SharedPreferences.Editor by editor {
                        override fun putString(key: String, value: String?): SharedPreferences.Editor {
                            editor.putString(key, value)
                            return this // Chaining must reach the interposed commit.
                        }
                        override fun commit(): Boolean {
                            val callback = duringCopy
                            duringCopy = null
                            callback?.invoke()
                            return editor.commit()
                        }
                    }
                }
            }
        }
    }
    val files = LocalPhotos(context)
    val prefs = files.draftPreferences
    val drafts = DiaryDrafts(files)
    val db = Room.inMemoryDatabaseBuilder(targetContext, DiaryDatabase::class.java).build()
    val archive = File(dir, "drafts.zip")
    val diary = "new-diary/local"
    val quick = "quick/local"
    val meal = "moment/new-food/local"
    val chat = "new-diary/chat"
    val choice = "quick/choice"
    val path = "draft-media/0"
    val extra = "draft-media/1"
    fun body(text: String, vararg refs: String) = JSONObject().put("body", text)
        .put("photos", JSONArray(refs.toList())).put("photoReceipt", "old-picker")
    fun talk(input: String) = JSONObject().put("day", 21000).put("items", JSONObject().put("slot",
        JSONObject().put("name", "小禾").put("scene", "路上").put("input", input)
            .put("mine", true).put("lines", JSONArray())))
    fun group(row: JSONObject) = JSONObject().put("body", row)
    // A legacy archive can still include picker receipts. Write the wire data
    // directly so a newer exporter cannot silently normalise the fixture.
    fun writeArchive(groups: JSONObject) {
        ZipOutputStream(archive.outputStream()).use { zip ->
            val record = JSONObject().put("type", "diary").put("id", "unrelated").put("created", 12345L)
                .put("day", 21000).put("body", "diary/one.md").put("photos", JSONArray()).put("moods", JSONArray())
            val manifest = JSONObject().put("format", "localdiary").put("version", 1).put("records", JSONArray().put(record))
            zip.part("journal.json") { it.write(manifest.toString().toByteArray()) }
            zip.part("diary/one.md") { it.write("完整记录".toByteArray()) }
            zip.part("drafts.json") { it.write(groups.toString().toByteArray()) }
            zip.part(path) {
                val image = Bitmap.createBitmap(2, 3, Bitmap.Config.ARGB_8888)
                try { check(image.compress(Bitmap.CompressFormat.PNG, 100, it)) } finally { image.recycle() }
            }
            zip.part(extra) { it.write("attachment".toByteArray()) }
        }
    }
    suspend fun preview() = readJournal(db, files, archive, false)
    fun DiaryConflict.choose(which: RestoreChoice) = id to RestoreDecision(localVersion, backupVersion, which)
    try {
        val oldFile = files.restoreDraftPhoto(UUID.randomUUID().toString(), 3) { "old".byteInputStream() }
        val groups = JSONObject()
            .put(diary, group(body("原文", path, extra).put("day", 21000).put("photoOffsets", JSONArray().put(1))
                .put("trayTail", 1).put("traySlots", JSONArray().put(1))).put("chat", talk("备份未发送")))
            .put(quick, group(body("碎碎念", extra, path).put("sourceIndex", 1).put("source", path)))
            .put(meal, group(body("吃喝", path).put("kind", "Drink").put("drink", "热茶")))
            .put(chat, JSONObject().put("chat", talk("只有对话")))
            .put(choice, group(body("选择备份")))
        writeArchive(groups)
        val normal = body("正常本机").toString()
        check(prefs.edit().putString(diary, """{"photos":["$oldFile"],""")
            .putString("chats/$diary", talk("本机未发送").toString())
            .putString(quick, normal).putString(choice, normal)
            .putString(meal, body("旧饮料").put("start", "not a date").toString())
            .putString(chat, body("完好的本机正文", oldFile).toString()).putString("chats/$chat", "{").commit())
        val initial = preview().conflicts
        val ordinary = initial.single { it.id == "draft/$choice" }
        val soonDamaged = initial.single { it.id == "draft/$quick" }
        fun copy(row: DiaryConflict, n: Int) = "quick/" + restoreCopyId(row.id, row.backupVersion, n)
        val firstSlot = copy(ordinary, 0)
        check(prefs.edit().putInt(quick, 42).putBoolean("chats/$firstSlot", true).commit())
        val original = prefs.all
        val existingFiles = context.getSharedPreferences("draft-attachment-sources", 0).all
        // A reviewed version became unreadable before confirmation. Neither
        // a stale overwrite nor a half-committed independent record is allowed.
        val stale = initial.associate { it.choose(RestoreChoice.Backup) }
        val failure = runCatching { readJournal(db, files, archive, true, stale) }.exceptionOrNull()
        check(failure is IllegalArgumentException && failure.message.orEmpty().contains("已变化"))
        check(prefs.all == original && db.diaries().find("unrelated") == null)
        check(context.getSharedPreferences("draft-attachment-sources", 0).all == existingFiles)

        // This otherwise free generated ID belongs to another incoming draft.
        val reserved = copy(soonDamaged, 0)
        groups.put(reserved, group(body("独立草稿")))
        writeArchive(groups)
        val review = preview()
        check(review.conflicts.single().id == ordinary.id && review.drafts == 5 && review.diaries == 1)
        check(review.draftImages == 3 && prefs.all == original)
        val result = readJournal(db, files, archive, true, mapOf(ordinary.choose(RestoreChoice.Both)))
        check(result.drafts == 6 && result.draftImages == 3 && db.diaries().find("unrelated")?.markdown == "完整记录")
        check(original.all { (key, raw) -> prefs.all[key] == raw })
        check(files.readableFile(oldFile).readText() == "old")
        check(drafts.read(reserved)?.getString("body") == "独立草稿")
        check(drafts.read(copy(ordinary, 1))?.getString("body") == "选择备份")
        val noteKey = copy(soonDamaged, 1)
        val note = checkNotNull(drafts.read(noteKey))
        check(note.getString("source") == note.strings("photos")[1] && !note.has("sourceIndex"))
        val rows = draftSummaries(prefs.all, emptyMap())
        val restored = rows.single { it.preview == "原文" }
        check(isNewDiaryDraft(restored.key) && drafts.conversation(restored.key, "slot")?.input == "备份未发送")
        check(rows.any { drafts.conversation(it.key, "slot")?.input == "只有对话" })
        check(rows.single { it.preview == "吃喝" }.key.startsWith("moment/new-food/"))
        val recovered = checkNotNull(drafts.read(restored.key))
        check(recovered.photoOffsets() == listOf(1) && recovered.attachedPhotos().size == 1)
        check(files.readableFile(recovered.trayPhotos().single()).readText() == "attachment")
        check(files.readableFile(recovered.attachedPhotos().single()).readBytes()
            .contentEquals(files.readableFile(note.getString("source")).readBytes()))
        check(rows.filter { it.key != choice }.none { drafts.read(it.key)?.has("photoReceipt") == true })
        val once = prefs.all
        val onceFiles = context.getSharedPreferences("draft-attachment-sources", 0).all
        check(preview().let { it.total == 0 && it.conflicts.isEmpty() })
        check(readJournal(db, files, archive, true).let { it.total == 0 && it.conflicts.isEmpty() })
        check(prefs.all == once && context.getSharedPreferences("draft-attachment-sources", 0).all == onceFiles)

        // A changed rescue copy is also user data. Allocate the next free
        // slot once; a later preview must recognise that copy.
        drafts.writeMoment(noteKey, body("已改写"))
        check(preview().drafts == 1)
        check(readJournal(db, files, archive, true).drafts == 1)
        check(drafts.read(noteKey)?.getString("body") == "已改写")
        check(drafts.read(copy(soonDamaged, 2))?.getString("body") == "碎碎念")
        check(preview().let { it.total == 0 && it.conflicts.isEmpty() })
        check(original.all { (key, raw) -> prefs.all[key] == raw })

        // Change only the chat half while media is being staged. The late
        // change must survive both an approved overwrite and its rollback.
        val race = "new-diary/changed"
        drafts.write(race, 21000, "本机内容", emptyList(), emptyList(), null)
        writeArchive(JSONObject().put(race, group(body("备份内容", path))))
        val conflict = preview().conflicts.single()
        val before = prefs.all
        val sources = context.getSharedPreferences("draft-attachment-sources", 0).all
        check(readJournal(db, files, archive, true, mapOf(conflict.choose(RestoreChoice.Local))).drafts == 0)
        check(prefs.all == before)
        duringCopy = { check(prefs.edit().putInt("chats/$race", 7).commit()) }
        val late = runCatching {
            readJournal(db, files, archive, true, mapOf(conflict.choose(RestoreChoice.Backup)))
        }.exceptionOrNull()
        check(duringCopy==null) { "Attachment was not staged" }
        check(late is IllegalArgumentException && late.message.orEmpty().contains("已变化")) { "Unexpected restore result $late" }
        check(prefs.getInt("chats/$race", 0) == 7 && prefs.all - "chats/$race" == before)
        check(context.getSharedPreferences("draft-attachment-sources", 0).all == sources)
        check(preview().let { it.conflicts.isEmpty() && it.drafts == 1 })
        check(readJournal(db, files, archive, true).drafts == 1)
        check(prefs.getInt("chats/$race", 0) == 7 && prefs.all[race] == before[race])
        check(preview().total == 0)
    } finally {
        db.close()
        stores.forEach { targetContext.deleteSharedPreferences(it) }
        dir.deleteRecursively()
    }
}
