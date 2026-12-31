package com.localdiary.android

import android.app.Application
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel

@Composable
internal fun backupSession(): BackupSession {
    val activity = LocalActivity.current as ComponentActivity
    return remember(activity) { ViewModelProvider(activity)[BackupSession::class.java] }
}

// A ZIP may take minutes to write and verify. A tab change or screen rotation must not
// interrupt the stream, start a second export or retain a reference to the old activity.
internal class BackupSession(application: Application) : AndroidViewModel(application) {
    private val app = application as DiaryApplication
    private val history = app.getSharedPreferences("backup-history", 0)
    var lastExport by mutableLongStateOf(history.getLong("lastCompleteExport", 0L))
        private set
    var estimateRevision by mutableIntStateOf(0)
        private set
    var busy by mutableStateOf(false)
        private set
    var completed by mutableStateOf(false)
        private set
    var progress by mutableStateOf<BackupProgress?>(null)
        private set
    var message by mutableStateOf("")
        private set

    fun notice(text: String = "") {
        if (busy) return
        message = text
        completed = false
    }

    fun recheck() {
        if (busy) return
        notice()
        estimateRevision++
    }

    private fun runJob(action: suspend () -> String) {
        if (busy || review != null) return
        notice()
        busy = true
        viewModelScope.launch {
            try {
                message = action()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (progress != null) estimateRevision++
                message = "操作失败：" + e.backupFeedback(progress)
            } finally {
                progress = null
                busy = false
            }
        }
    }

    fun inspect(uri: Uri) = runJob {
        app.withBackupCopy(uri, true) { file, health ->
            readJournal(app.database, app.photos, file, false)
            health.describe()
        }
    }

    fun export(uri: Uri, size: Long, approved: String?) = runJob {
        progress = BackupProgress(0L, size)
        val (stamp, gaps) = withContext(Dispatchers.IO) {
            val snapshot = prepareDraftExport(app.photos, app.photos.draftPreferences.all)
            if (snapshot.fingerprint != approved) {
                throw BackupTargetProblem("草稿或附件有变化，请核对更新后的提示再导出")
            }
            val stream = app.database.openBackupDestination(app.photos) {
                app.contentResolver.requireNewDocument(uri)
                requireNotNull(app.contentResolver.openOutputStream(uri, "wt"))
            }
            writeCompleteBackup(app.database, app.photos, stream, history, size, { progress = it },
                snapshot.rows, snapshot.missing, snapshot.unreadable) {
                requireNotNull(app.contentResolver.openInputStream(uri)) { "无法回读，请手动检查文件" }
            } to draftGaps(snapshot.missing, snapshot.unreadable)
        }
        lastExport = stamp
        completed = gaps.isEmpty()
        "已导出 ${progress?.bytes?.space().orEmpty()} · 回读校验通过" +
            if (gaps.isNotEmpty()) "。未包含 $gaps，未标记为完整备份。" else ""
    }

    var review: RestoreReview? = null
        private set

    fun open(uri: Uri): RestoreReview {
        val current = review
        if (current != null && current.uri == uri) return current
        check(!busy && current?.busy != true)
        current?.cancel()
        notice()
        return RestoreReview(app, uri, viewModelScope).also { review = it }
    }

    fun close(current: RestoreReview) {
        if (review !== current || current.busy) return
        current.cancel()
        review = null
    }
}

// Bind decisions to one private copy. Rotating keeps that exact file and its choices,
// but cancelling and picking even the same URI again always starts a fresh review.
internal class RestoreReview(app: DiaryApplication, val uri: Uri, scope: CoroutineScope) {
    private data class Request(val decisions: Map<String, RestoreDecision>, val reading: Boolean)
    private val requests = Channel<Request>(1)
    val choices = mutableStateMapOf<String, RestoreChoice>()
    var preview by mutableStateOf<ArchiveCount?>(null)
        private set
    var unreadable by mutableIntStateOf(0)
        private set
    var missing by mutableIntStateOf(0)
        private set
    var error by mutableStateOf("")
        private set
    var busy by mutableStateOf(false)
        private set
    var result by mutableStateOf<String?>(null)
        private set

    private val job = scope.launch {
        try {
            val count = app.withBackupCopy(uri, false) { file, health ->
                var done: ArchiveCount? = null
                while (done == null) {
                    val next = readJournal(app.database, app.photos, file, false)
                    withContext(Dispatchers.Main) {
                        choices.clear()
                        missing = health.missingDraftMedia
                        unreadable = health.unreadableDrafts
                        preview = next
                        busy = false
                    }
                    val request = requests.receive()
                    try {
                        // Once explicitly confirmed, finish the transaction and attachment cleanup together.
                        done = withContext(NonCancellable) {
                            readJournal(app.database, app.photos, file, true, request.decisions,
                                restoreReading = request.reading)
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        withContext(Dispatchers.Main) { error = when {
                                e is RestoreEditorBusy -> e.message.orEmpty()
                                e is IllegalArgumentException && e.message?.contains("已变化") == true ->
                                    "本机内容有变化，请重新选择要保留的版本。"
                                else -> "恢复未完成，请重新核对预览。"
                            } }
                    }
                }
                checkNotNull(done)
            }
            result = "已恢复 ${count.total} 项，跳过 ${count.skipped} 项" +
                if (count.separatedDrafts > 0) "，其中 ${count.separatedDrafts} 份备份草稿已另存" else ""
            busy = false
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            preview = null
            busy = false
            error = e.backupFeedback(null)
        }
    }

    fun confirm(reading: Boolean) {
        val snapshot = preview ?: return
        val conflicts = snapshot.visibleConflicts(choices)
        if (busy || result != null || !job.isActive || conflicts.any { it.id !in choices }) return
        val decisions = conflicts.associate { c ->
            c.id to RestoreDecision(c.localVersion, c.backupVersion, choices.getValue(c.id))
        }
        error = ""
        busy = requests.trySend(Request(decisions, reading)).isSuccess
    }

    fun cancel() = job.cancel()
}
