package com.localdiary.android

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.localdiary.android.data.RecordComment
import java.util.UUID

internal data class CommentDraft(
    val original: RecordComment? = null,
    val body: String = original?.text.orEmpty(),
    val token: String = UUID.randomUUID().toString(),
    val problem: CommentProblem? = null,
    val unavailable: Boolean = false,
    val source: String? = null,
    // Losing the parent temporarily must not turn “save a copy” into an edit.
    val copyOnly: Boolean = problem?.canCopy == true
)

// A small insertion in a long comment should survive a process restart without
// another copy on disk or a huge parcel. The unchanged parts are taken only
// from the exact version the user opened, never from a newer comment.
private fun Bundle.saveCommentEdit(before: String, after: String) {
    if (before == after) return
    if (after.length <= 8192) {
        putString("body", after)
        return
    }
    val end = minOf(before.length, after.length)
    var prefix = 0
    while (prefix < end && before[prefix] == after[prefix]) prefix++
    if (prefix > 0 && after[prefix - 1].isHighSurrogate()) prefix--
    var suffix = 0
    while (suffix < end - prefix && before[before.lastIndex - suffix] == after[after.lastIndex - suffix]) suffix++
    if (suffix > 0 && after[after.length - suffix].isLowSurrogate()) suffix--
    if (after.length - prefix - suffix > 8192) return
    putInt("prefix", prefix)
    putInt("suffix", suffix)
    putString("insert", after.substring(prefix, after.length - suffix))
    putString("result", versionOf(after))
}

private fun Bundle.restoreCommentEdit(original: String): String? {
    val replacement = getString("insert") ?: return null
    val prefix = getInt("prefix", -1)
    val suffix = getInt("suffix", -1)
    if (prefix !in 0..original.length || suffix !in 0..(original.length - prefix)) return null
    return (original.take(prefix) + replacement + original.takeLast(suffix))
        .takeIf { versionOf(it) == getString("result") }
}

// The original and the edit must travel together. Rebinding a restored draft
// to today's version of the comment would defeat the write conflict check.
internal class CommentDraftStore : ViewModel() {
    // SaveableStateHolder may keep a tab alive after its editor leaves composition.
    // Consume snapshots on restore and bound the number of abandoned entries.
    private data class Snapshot(val owner: String, val serial: String, val draft: CommentDraft)
    private val retained = linkedMapOf<String, Snapshot>()

    fun forget(token: String) { retained.remove(token) }

    fun save(owner: String, draft: CommentDraft): Bundle = Bundle().apply {
        putString("owner", owner)
        putString("token", draft.token)
        forget(draft.token)
        if (draft.unavailable) {
            putBoolean("unavailable", true)
            return@apply
        }
        val old = draft.original
        putString("problem", draft.problem?.name)
        putString("source", draft.source)
        putBoolean("copyOnly", draft.copyOnly)
        // Bound the entire pair to about 32 KiB of UTF-16 payload.
        val length = draft.body.length.toLong() + (old?.text?.length ?: 0) + (old?.id?.length ?: 0) +
            (old?.timestamp?.length ?: 0)
        if (length > 16_384) {
            val serial = UUID.randomUUID().toString()
            putString("snapshot", serial)
            retained[draft.token] = Snapshot(owner, serial, draft)
            if (retained.size > 16) forget(retained.keys.first())
            if (old != null && old.id.length <= 256 && old.timestamp.length <= 256) {
                saveCommentEdit(old.text, draft.body)
                if (old.text != draft.body && !containsKey("body") && !containsKey("insert")) return@apply
                putString("id", old.id)
                putString("timestamp", old.timestamp)
                putString("expected", versionOf(old.text))
            }
        } else {
            putString("body", draft.body)
            if (old != null) {
                putString("id", old.id)
                putString("timestamp", old.timestamp)
                putString("original", old.text)
            }
        }
    }

    fun restore(owner: String, saved: Bundle, comments: List<RecordComment> = emptyList()): CommentDraft? {
        if (saved.getString("owner") != owner) return null
        val token = saved.getString("token") ?: return null
        fun missing() = CommentDraft(token = token, unavailable = true)
        if (saved.getBoolean("unavailable")) return missing()
        val problem = CommentProblem.entries.find { it.name == saved.getString("problem") }
        val source = saved.getString("source")
        val copyOnly = saved.getBoolean("copyOnly") || problem?.canCopy == true
        val body = saved.getString("body")
        val expected = saved.getString("expected")
        if (body == null || expected != null) {
            retained[token]?.takeIf { it.owner == owner && it.serial == saved.getString("snapshot") }?.let {
                forget(token)
                return it.draft
            }
            if (expected == null) return missing()
            val original = comments.singleOrNull { it.id == saved.getString("id") }
            if (original == null || original.timestamp != saved.getString("timestamp") || versionOf(original.text) != expected) {
                // A complete short replacement is still the user's own text.
                // It can be saved separately, but cannot modify the missing original.
                if (body.isNullOrBlank()) return missing()
                val conflict = if (original == null) CommentProblem.Removed else CommentProblem.Changed
                return CommentDraft(body = body, token = token, problem = conflict, source = source)
            }
            val restored = when {
                body != null -> body
                saved.containsKey("result") || saved.containsKey("insert") -> saved.restoreCommentEdit(original.text) ?: return missing()
                else -> original.text
            }
            return CommentDraft(original, restored, token, problem, source = source, copyOnly = copyOnly)
        }
        val original = saved.getString("id")?.let {
            RecordComment(it, saved.getString("timestamp") ?: return null, saved.getString("original") ?: return null)
        }
        return CommentDraft(original, body, token, problem, source = source, copyOnly = copyOnly)
    }
}

@Composable
internal fun rememberCommentDraft(id: String, diary: Boolean, comments: List<RecordComment>): MutableState<CommentDraft?> {
    val activity = LocalActivity.current as ComponentActivity
    val store = remember(activity) { ViewModelProvider(activity)[CommentDraftStore::class.java] }
    val owner = (if (diary) "diary/" else "thought/") + id
    val saver = remember(store, owner, comments) {
        Saver<CommentDraft?, Bundle>(
            save = { draft -> draft?.let { store.save(owner, it) } },
            restore = { saved -> store.restore(owner, saved, comments) }
        )
    }
    val state = rememberSaveable(owner, stateSaver = saver) { mutableStateOf<CommentDraft?>(null) }
    val token = state.value?.token
    DisposableEffect(store, token) {
        onDispose {
            // Explicit cancellation or completion clears the draft. Merely
            // switching tabs or recycling a lazy item must not clear it.
            if (token != null && state.value?.token != token) store.forget(token)
        }
    }
    return state
}
