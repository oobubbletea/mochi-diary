package com.localdiary.android

import com.localdiary.android.data.PhotoCapture
import java.io.IOException
import java.time.ZonedDateTime
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

internal fun newShareKey(kind: RecordKind) =
    if (kind == RecordKind.Diary) "new-diary/" + UUID.randomUUID() else freshMomentKey(kind)

internal fun SharedEntry.key() = requireNotNull(diaryKey ?: momentKey)

internal fun shareEntry(kind: RecordKind, key: String, day: Long) =
    if (kind == RecordKind.Diary) SharedEntry(kind, key, day) else SharedEntry(kind, null, day, key)

private fun JSONObject.appendMomentPhotos(key: String, refs: List<String>) {
    if (isQuickDraft(key)) quickDraftStart()?.let { put("start", it.toString()) }
    val existing = if (has("photos")) strings("photos") else emptyList()
    put("photos", JSONArray(existing + refs))
}

// In an existing diary the user hasn't chosen a cursor position. Preserve
// every existing cut, including implicit end-of-text cuts in old drafts.
private fun JSONObject.addToTray(refs: List<String>) {
    val all = strings("photos")
    if (photoOffsets().isEmpty() && attachedPhotos().isNotEmpty()) {
        put("photoOffsets", JSONArray(List(attachedPhotos().size) { optString("body").length }))
    }
    val slots = optJSONArray("traySlots") ?: JSONArray()
    refs.indices.forEach { slots.put(all.size + it) }
    put("photos", JSONArray(all + refs))
    put("traySlots", slots)
    put("trayTail", optInt("trayTail") + refs.size)
}

internal fun incomingPhotoBody(
    kind: RecordKind, key: String, pair: ReadableDraft, refs: List<String>,
    caption: String?, capture: PhotoCapture, now: ZonedDateTime, cutoff: Int, receipt: String
): JSONObject {
    require(refs.isNotEmpty())
    val doc = pair.body ?: JSONObject().put("photos", JSONArray())
    if (kind == RecordKind.Diary) {
        doc.mergeDraftTitle()
        val continuing = pair.body != null || pair.chat != null
        val day = pair.day ?: if (continuing) diaryAttributionDay(now, null, cutoff)
            else capture.time?.toLocalDate() ?: diaryAttributionDay(now, null, cutoff)
        doc.put("day", day.toEpochDay())
        if (continuing) doc.addToTray(refs)
        else {
            doc.put("photos", JSONArray(refs)).put("photoOffsets", JSONArray(List(refs.size) { 0 }))
            if (capture.latitude != null && capture.longitude != null) {
                doc.put("lat", capture.latitude).put("lon", capture.longitude)
            }
        }
    } else doc.appendMomentPhotos(key, refs)
    if (!caption.isNullOrBlank()) {
        val before = doc.optString("body")
        val separator = if (before.isEmpty() || before.endsWith('\n')) "" else "\n"
        doc.put("body", before + separator + caption)
    }
    if (kind == RecordKind.Diary && !doc.has("body")) doc.put("body", "")
    doc.put("photoReceipt", receipt).put("updatedAt", now.toInstant().toEpochMilli())
    checkedDraftPair(key, doc, pair.chat)
    return doc
}

// Called on the main thread. Never hold a writer during the slow provider
// copy. Once claimed, the draft is unavailable to other windows until the
// durable commit is handed directly to the receiving editor.
internal suspend fun DiaryDrafts.publishPhotoDraft(
    kind: RecordKind, requested: String, before: Pair<String?, String?>?,
    refs: List<String>, caption: String?, capture: PhotoCapture, receipt: String,
    commit: (String, String) -> Boolean = { key, json ->
        photos.draftPreferences.edit().putString(key, json).commit()
    }
): SharedEntry {
    val unchanged = before != null && !isEditing(requested) &&
        !isDamaged(requested) && rawDraft(requested) == before
    val key = if (unchanged) requested else newShareKey(kind)
    check(beginWrite(key))
    try {
        val snapshot = rawDraft(key)
        return withContext(Dispatchers.IO + NonCancellable) {
            val pair = checkNotNull(readDraftPair(key, snapshot.first, snapshot.second))
            val now = ZonedDateTime.now()
            val data = incomingPhotoBody(kind, key, pair, refs, caption, capture, now, photos.context.diaryCutoff(), receipt)
            val value = data.toString()
            val entry = shareEntry(kind, key, data.optLong("day", now.toLocalDate().toEpochDay()))
            check(rawDraft(key) == snapshot)
            try {
                if (!commit(key, value)) throw IOException("无法写入草稿")
            } catch (failure: Exception) {
                // A failed commit can still have installed its value in memory.
                if (rawDraft(key) == (value to snapshot.second)) {
                    photos.draftPreferences.edit().putString(key, snapshot.first).commit()
                }
                throw failure
            }
            entry
        }
    } finally {
        endWrite(key)
    }
}
