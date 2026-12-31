package com.localdiary.android

import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.repeatOnLifecycle
import java.util.UUID
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// One undo per open editor. A photo and its voice track are pinned by reference,
// never copied to a second file or saved in the activity's instance-state bundle.
internal sealed class PendingEdit(val message: String, val retained: List<String>) {
    class Photo(val index: Int, val ref: String, val replacement: String? = null,
                label: String = if (replacement == null) "已移除照片" else "已裁剪") :
        PendingEdit(label, listOf(ref))
    class Tray(val index: Int, val ref: String, val replacement: String? = null) :
        PendingEdit(if (replacement == null) "已移出托盘" else "已补回照片", listOf(ref))
    class Block(val layout: DiaryPhotoLayout, val expected: DiaryPhotoLayout, val run: Int, val caret: Int,
                message: String, val crop: Pair<String, String>? = null, val chat: Pair<String, ChatHints>? = null) :
        PendingEdit(message, layout.photos - expected.photos.toSet())
}

// Keep the text and its attachment offsets together. A cold start must not mix
// an older saved-instance-state offset list with a more recent on-disk draft.
internal class EditorDocument(draft: org.json.JSONObject?, text: String, photos: List<String>,
                              offsets: List<Int>, lettering: String) {
    val body = mutableStateOf(draft?.optString("body") ?: text)
    val selected = mutableStateOf<List<String>>(draft?.attachedPhotos() ?: photos.toList())
    val tray = mutableStateOf<List<String>>(draft?.trayPhotos().orEmpty().toList())
    val positions = mutableStateOf<List<Int>>(draft?.photoOffsets() ?: offsets.toList())
    val style = mutableStateOf(if (draft?.has("lettering") == true) draft.optString("lettering") else lettering)
    val origins = draft.cropLinks().toMutableMap()
    val links = mutableStateOf(DiaryLinks.read(draft?.optJSONObject("links")))
    // Work titles, even pasted long ones, are already part of the persisted
    // text. Only keep the explicit editing choice across a live rotation.
    private var header: MutableState<String?>? = null
    fun workLine(enabled: Boolean): MutableState<String?> =
        header ?: mutableStateOf(if (enabled) workNote(body.value)?.line else null).also { header = it }

    private var cursor: EditorCursor? = null

    fun cursor(layout: DiaryPhotoLayout, pieces: List<DiaryPiece>, position: org.json.JSONArray?): EditorCursor =
        cursor ?: layout.restoreCursor(position, pieces).also { cursor = it }
}

internal class EditorCursor(run: Int, caret: Int) {
    val run = mutableIntStateOf(run)
    val caret = mutableIntStateOf(caret)
}

// Positions belong to a particular text/attachment snapshot. Older backups or a
// partial restore can point inside a gallery, voice marker or chat transcript.
// Pick a writable boundary without splitting the metadata (or a surrogate pair).
internal fun DiaryPhotoLayout.restoreCursor(
    position: org.json.JSONArray?,
    pieces: List<DiaryPiece> = pieces()
): EditorCursor {
    if (position == null) return EditorCursor(runs.lastIndex, runs.last().length)
    val run = position.optInt(0, -1)
    if (run !in runs.indices) return EditorCursor(runs.lastIndex, runs.last().length)
    val text = runs[run]
    val offset = position.optInt(1, 0).coerceIn(0, text.length)
    val at = if (offset in 1 until text.length && text[offset].isLowSurrogate() &&
        text[offset - 1].isHighSurrogate()) offset + 1 else offset
    for (piece in pieces) {
        if (piece !is DiaryPiece.Prose) continue
        if (piece.run > run) return EditorCursor(piece.run, piece.start)
        if (piece.run == run && at <= piece.end) return EditorCursor(run, maxOf(piece.start, at))
    }
    return EditorCursor(runs.lastIndex, runs.last().length)
}

internal class EditorSession(private val drafts: DiaryDrafts, private val token: String,
                             private val scope: kotlinx.coroutines.CoroutineScope) {
    private var chat: Pair<String, ConversationSession>? = null
    fun conversation(id: String, create: (kotlinx.coroutines.CoroutineScope) -> ConversationSession): ConversationSession {
        chat?.takeIf { it.first == id }?.let { return it.second }
        closeConversation()
        return create(scope).also { chat = id to it }
    }
    fun closeConversation() {
        chat?.second?.close()
        chat = null
    }
    fun close() { closeConversation(); dismiss() }

    val history = ProseHistory()
    private var document: EditorDocument? = null
    fun document(create: () -> EditorDocument) = document ?: create().also { document = it }
    var pending by mutableStateOf<PendingEdit?>(null)
        private set

    fun offer(edit: PendingEdit) {
        drafts.holdForUndo(token, edit.retained)
        pending = edit
    }

    fun finish(edit: PendingEdit, restore: (() -> Unit)? = null) {
        if (pending !== edit) return
        pending = null
        // Persist the recovered references before allowing draft cleanup to run.
        try { restore?.invoke() } finally {
            if (pending == null) drafts.holdForUndo(token, emptyList())
        }
    }

    fun dismiss() { pending?.let { finish(it) } }
}

// A new editor of the same record gets a fresh token. Only the token survives
// process death; the draft is the authoritative source on a cold start.
internal class EditorSessions : ViewModel() {
    private val sessions = mutableMapOf<String, EditorSession>()
    private val release = mutableMapOf<String, Job>()

    fun obtain(token: String, drafts: DiaryDrafts) =
        sessions.getOrPut(token) { EditorSession(drafts, token, viewModelScope) }

    fun attach(token: String) { release.remove(token)?.cancel() }

    fun detach(token: String, rotating: Boolean) {
        attach(token)
        if (!rotating) {
            sessions.remove(token)?.close()
            return
        }
        // The replacement may not reopen an editor (e.g. a deleted record).
        release[token] = viewModelScope.launch {
            delay(30_000)
            release.remove(token)
            sessions.remove(token)?.close()
        }
    }

    override fun onCleared() {
        sessions.values.forEach { it.close() }
        sessions.clear()
        release.clear()
    }
}

@Composable
internal fun rememberEditorSession(drafts: DiaryDrafts, key: String): EditorSession {
    val activity = LocalActivity.current as ComponentActivity
    val owner = remember(activity) { ViewModelProvider(activity)[EditorSessions::class.java] }
    val token = rememberSaveable(key) { UUID.randomUUID().toString() }
    val session = remember(owner, token) { owner.obtain(token, drafts) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    DisposableEffect(owner, token, lifecycle) {
        owner.attach(token)
        var timeout: Job? = null
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                timeout?.cancel()
                timeout = scope.launch {
                    delay(30_000)
                    session.dismiss()
                }
            } else if (event == Lifecycle.Event.ON_START) timeout?.cancel()
        }
        lifecycle.addObserver(observer)
        onDispose {
            timeout?.cancel()
            lifecycle.removeObserver(observer)
            owner.detach(token, activity.isChangingConfigurations)
        }
    }
    return session
}

@Composable
internal fun EditorSession.UndoMessage(host: SnackbarHostState, disabled: Boolean, restore: (PendingEdit) -> Unit) {
    val carried = remember(host) { pending?.let { java.lang.ref.WeakReference(it) } }
    val edit = pending ?: return
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val onRestore by rememberUpdatedState(restore)
    LaunchedEffect(edit, disabled, host, lifecycle) {
        if (disabled) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            // Time spent reconstructing the editor mustn't eat the undo window.
            withFrameNanos { }
            if (pending !== edit) return@repeatOnLifecycle
            val duration = if (carried?.get() === edit) SnackbarDuration.Long else SnackbarDuration.Short
            val result = host.showSnackbar(edit.message, "撤销", duration = duration)
            if (result == SnackbarResult.ActionPerformed) finish(edit) { onRestore(edit) }
            else finish(edit)
        }
    }
}
