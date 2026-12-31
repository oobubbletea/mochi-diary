package com.localdiary.android

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

// Keep the result small. In particular it must not retain a screen, the body,
// attachment list or preview bitmap once a write has completed.
internal data class SavedRoute(
    val day: Long? = null,
    val arrival: RecordArrival? = null,
    val removedAt: Long? = null,
    val notice: String? = null
)

internal class WriteTicket(val draftKey: String, val owner: Any, val overlay: DiarySaveMoment?, val chatTarget: String? = null) {
    val id = UUID.randomUUID().toString()
}

internal class WriteResult(val ticket: WriteTicket, val saved: SavedRoute?, val error: String?)

// Room and the private copies already finish once started. Keep the draft
// handoff in the same lifetime, including while an Activity is recreated.
internal class JournalWrites : ViewModel() {
    // Keep a send waiting for location across rotation, but never replay a
    // saved request when Android recreates a process with a newer draft.
    val pendingLocationTime = mutableStateOf<String?>(null)
    var running by mutableStateOf<WriteTicket?>(null)
        private set
    var last by mutableStateOf<WriteResult?>(null)
        private set
    var overlay by mutableStateOf<DiarySaveMoment?>(null)

    fun acknowledgeFailure(result: WriteResult) {
        if (last === result && result.error != null) last = null
    }

    // Trash contains the last committed revision. Keep the editor's newer
    // body, pending conversations and staged files available after restore.
    // Use the usual write lock and flush, without a saved-draft receipt.
    fun moveToTrash(key: String, owner: Any, drafts: DiaryDrafts, failure: String,
                    move: suspend (Long) -> Unit): Boolean =
        start(WriteTicket(key, owner, null), drafts, failure, commit = {
            val stamp = System.currentTimeMillis()
            move(stamp)
            SavedRoute(removedAt = stamp)
        })

    fun start(
        ticket: WriteTicket, drafts: DiaryDrafts, failure: String,
        commit: suspend (DraftSubmission) -> SavedRoute, cleanup: suspend (DraftSubmission) -> Unit = {}
    ): Boolean {
        if (running != null || !drafts.beginWrite(ticket.draftKey)) return false
        running = ticket
        overlay = ticket.overlay
        val key = ticket.draftKey
        val snapshot = drafts.rawDraft(key)
        viewModelScope.launch {
            try {
                withContext(NonCancellable) {
                    // Let the last keystroke reach disk before Room acknowledges
                    // this exact snapshot, even when there is no media to copy.
                    if (snapshot.first != null || snapshot.second != null) drafts.flushPending()
                    val submission = DraftSubmission(ticket, snapshot)
                    val saved = commit(submission)
                    // A failed cleanup is not a failed insert. Retrying the latter
                    // would create a second record, or trash an unrelated edit.
                    val notice = try {
                        if (drafts.rawDraft(key) == snapshot) {
                            cleanup(submission)
                            saved.notice
                        } else if (saved.removedAt == null) "已保存，较新的草稿已保留"
                        else "已移到最近删除，较新的草稿已保留"
                    } catch (_: Exception) {
                        if (saved.removedAt == null) "记录已保存，草稿清理未完成"
                        else "已移到最近删除，草稿清理未完成"
                    }
                    ticket.overlay?.complete()
                    last = WriteResult(ticket, saved.copy(notice = notice), null)
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Exception) {
                val message = when {
                    error is com.localdiary.android.data.MissingDraftAttachment ->
                        "第 ${error.number} 个附件无法读取，记录未保存"
                    error !is RecordChanged -> failure
                    drafts.readPair(key)?.body?.has("baseVersion") == true -> "原记录已更新，重新打开草稿可另存"
                    else -> error.message ?: failure
                }
                last = WriteResult(ticket, null, message)
            } finally {
                if (ticket.overlay?.committed == false) overlay = null
                drafts.endWrite(key)
                running = null
            }
        }
        return true
    }
}

internal fun PeopleChanges.forCommit() = PeopleChanges().also {
    it.added = added.toList()
    it.removed = removed.toList()
}
