package com.localdiary.android

import com.localdiary.android.data.LocalPhotos
import com.localdiary.android.data.DiaryDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

// An edit draft can refer directly to originals still attached to its record.
// Once a restore replaces those originals, give the draft its own references
// before the old files are retired. The saved record's undo chain stays intact.
internal class DisplacedDraftSources(private val editors: DiaryDrafts? = null) {
    private val affected = mutableSetOf<String>()
    private val removed = mutableMapOf<String, Set<String>>()

    fun replacing(key: String, before: List<String>, after: List<String>) {
        // A paused editor still holds the old originals and the old record.
        // Updating only its persisted draft would be undone by the next pause.
        if (editors?.isEditing(key) == true) throw RestoreEditorBusy()
        if (editors != null) affected += key
        if (before.isEmpty() || before == after) return
        val lost = before.toSet() - after.toSet()
        if (lost.isNotEmpty()) removed[key] = lost
    }

    suspend fun retain(
        photos: LocalPhotos, staged: MutableList<String>, inserted: MutableMap<String, String>,
        previous: MutableMap<String, String?>
    ) {
        if (removed.isEmpty()) {
            if (affected.isNotEmpty()) editors.publishRestore(affected) {}
            return
        }
        val prefs = photos.draftPreferences
        val snapshot = prefs.all
        val edit = prefs.edit()
        val changed = mutableMapOf<String, String>()
        for ((key, lost) in removed) {
            // The draft conflict decision has already been applied. Imported
            // drafts own staged attachments, and an omitted body stays omitted.
            if (key in previous) continue
            val raw = snapshot[key] as? String ?: continue
            val row = readDraftPair(key, raw, snapshot["chats/$key"])?.body ?: continue
            if (!row.has("photos")) continue
            val refs = row.strings("photos")
            val originals = refs.distinct().filter { it in lost && !photos.draftAttachmentMissing(it) }
            if (originals.isEmpty()) continue
            photos.borrowForDraft(row, originals, staged)
            val next = row.toString()
            changed[key] = next
            edit.putString(key, next)
        }
        editors.publishRestore(affected) {
            if (changed.isEmpty()) return@publishRestore
            val latest = prefs.all
            require(changed.keys.all { latest[it] == snapshot[it] && latest["chats/$it"] == snapshot["chats/$it"] }) {
                "本机草稿已变化，请重新预览备份"
            }
            for ((key, next) in changed) {
                previous[key] = snapshot[key] as String
                inserted[key] = next
            }
            check(edit.commit()) { "无法保存草稿" }
        }
    }
}

private suspend fun LocalPhotos.borrowForDraft(row: JSONObject, originals: List<String>, staged: MutableList<String>) {
    if (originals.isEmpty()) return
    val aliases = stageDraftPhotos(originals)
    staged.addAll(aliases)
    val replacements = originals.zip(aliases).toMap()
    // Slot-based tray, crop and voice metadata retain their positions.
    row.put("photos", JSONArray(row.strings("photos").map { replacements[it] ?: it }))
    replacements[row.optString("source")]?.let { row.put("source", it) }
}

// An editing draft may have arrived without its original in an old backup.
// Keep it a draft. Never silently resurrect a deleted record or its comments.
internal suspend fun DiaryDatabase.detachDraft(
    files: LocalPhotos, id: String, diary: Boolean, changedFrom: String? = null
): DraftSummary =
    withContext(Dispatchers.IO + NonCancellable) {
        val key = if (diary) id else "moment/$id"
        val prefs = files.draftPreferences
        val body = prefs.getString(key, null)
        val chat = prefs.getString("chats/$key", null)
        val draft = draftSummaries(mapOf(key to body, "chats/$key" to chat).filterValues { it != null }, emptyMap()).single()
        val next = if (diary) "new-diary/" + java.util.UUID.randomUUID() else freshMomentKey(draft.kind)
        check(key != next && (diary || chat == null))
        val raw = body?.let(::JSONObject)
        if (changedFrom != null) check(raw?.optString("baseVersion") == changedFrom)
        raw?.remove("baseVersion")
        val originals = raw?.optJSONArray("photos")?.let {
            raw.strings("photos").distinct().filter { ':' !in it && !files.draftAttachmentMissing(it) }
        }.orEmpty()
        val staged = mutableListOf<String>()
        try {
            if (raw != null) files.borrowForDraft(raw, originals, staged)
            val parent = if (diary) diaries().find(id)?.editorRevision() else thoughts().find(id)?.editorRevision()
            if (changedFrom == null) check(parent == null)
            else check(parent != null && parent != changedFrom)
            val editing = (files.context.applicationContext as DiaryApplication).drafts
            val edit = prefs.edit().remove(key).remove("chats/$key")
            if (raw != null) edit.putString(next, raw.toString())
            if (chat != null) edit.putString("chats/$next", chat)
            editing.publishRestore(listOf(key, next)) {
                check(prefs.getString(key, null) == body && prefs.getString("chats/$key", null) == chat &&
                    !files.hasUnfinishedEntry(next))
                if (!edit.commit()) {
                    prefs.edit().remove(next).remove("chats/$next")
                        .putString(key, body).putString("chats/$key", chat).commit()
                    error("未能转存草稿")
                }
            }
        } catch (failure: Throwable) {
            staged.forEach(files::discardDraftPhoto)
            throw failure
        }
        releasePast(files, originals)
        draft.copy(key = next)
    }
