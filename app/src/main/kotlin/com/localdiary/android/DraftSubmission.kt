package com.localdiary.android

import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.room.withTransaction
import com.localdiary.android.data.DiaryDatabase
import com.localdiary.android.data.DraftHandoff
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

// The editor and Room use different stores. A process death after Room commits
// must not turn a finished new entry back into an invitation to insert it again.
internal class DraftSubmission(ticket: WriteTicket, snapshot: Pair<String?, String?>) {
    private val receipt by lazy {
        val (body, chat) = snapshot
        if (body == null && chat == null) null
        else DraftHandoff(ticket.draftKey, ticket.id, body?.let(::versionOf),
            chat?.let(::versionOf), ticket.chatTarget)
    }

    suspend fun commitTo(database: DiaryDatabase, save: suspend () -> Unit) {
        database.withTransaction {
            save()
            receipt?.let { database.handoffs().record(it) }
        }
    }

    // JournalWrites already compared both raw values on the UI thread.
    suspend fun finish(database: DiaryDatabase, drafts: DiaryDrafts) {
        val saved = receipt ?: return
        drafts.finishSaved(saved.draftKey, saved.chatTarget)
        database.handoffs().acknowledge(saved.draftKey, saved.operation)
    }
}

// Called once before any editor, restore screen or draft picker is opened.
// A later draft, including a change just to a pending chat, wins in full.
internal suspend fun DiaryDatabase.recoverSubmissions(drafts: DiaryDrafts) {
    for (saved in handoffs().pending()) {
        val key = saved.draftKey
        try {
            if (drafts.isEditing(key)) continue
            if (!drafts.isDamaged(key)) {
                val (body, chat) = drafts.rawDraft(key)
                if (body?.let(::versionOf) == saved.bodyVersion && chat?.let(::versionOf) == saved.chatVersion)
                    drafts.finishSaved(key, saved.chatTarget)
            }
            handoffs().acknowledge(key, saved.operation)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            // Leave the receipt for next launch. Other drafts can still open.
        }
    }
}

internal fun DiaryApplication.startDraftRecovery() = CoroutineScope(Dispatchers.IO).launch {
    try {
        database.recoverSubmissions(drafts)
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (_: android.database.SQLException) {
        // If storage is temporarily unavailable, keep every draft intact.
    }
}

@Composable
internal fun DiaryApplication.draftsReady(): Boolean {
    val recovery = draftRecovery
    return produceState(recovery.isCompleted, recovery) {
        recovery.join()
        value = true
    }.value
}
