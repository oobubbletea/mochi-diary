package com.localdiary.android

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.ViewModelProvider
import com.localdiary.android.data.Keepsake

// The editor stores changes relative to the live row. If the row disappears
// while the editor is parked, a copy still needs its original links and text.
internal data class CollectionSnapshot(val row: Keepsake, val linksMissing: Boolean = false)

internal class CollectionSnapshotStore(private val links: LinkEditStore, private val text: LongTextStore) {
    fun save(snapshot: CollectionSnapshot, candidates: List<String>): Bundle {
        val row = snapshot.row
        val owner = versionOf("collection/${row.kind}/${row.id}")
        return Bundle().apply {
            putString("owner", owner)
            putBundle("links", links.save(owner, candidates, LinkEdits(row.recordKeys, unavailable = snapshot.linksMissing)))
            putBundle("title", text.save("$owner/title", LongTextState(row.title, baseline = "")))
            putBundle("note", text.save("$owner/note", LongTextState(row.note, baseline = "")))
            putString("icon", row.topicIcon?.takeIf { it.length <= 128 })
            putLong("created", row.createdAt)
            row.completedAt?.let { putLong("completed", it) }
            row.epochDay?.let { putLong("day", it) }
        }
    }

    fun restore(kind: String, id: String, candidates: List<String>, saved: Bundle): CollectionSnapshot {
        val owner = versionOf("collection/$kind/$id")
        if (saved.getString("owner") != owner) return missingCollection(kind, id)
        val keys = saved.getBundle("links")?.let { links.restore(owner, candidates, it) }
            ?: LinkEdits(unavailable = true)
        // The editor separately verifies unchanged fields against their hashes
        // and prompts if an over-limit original is gone. Keep edited text intact.
        fun field(name: String) = saved.getBundle(name)?.let { text.restore("$owner/$name", it, "").value }.orEmpty()
        val row = Keepsake(
            id, kind, field("title"), field("note"), recordKeys = keys.added,
            createdAt = saved.getLong("created"), topicIcon = saved.getString("icon"),
            completedAt = if (saved.containsKey("completed")) saved.getLong("completed") else null,
            epochDay = if (saved.containsKey("day")) saved.getLong("day") else null
        )
        return CollectionSnapshot(row, keys.unavailable)
    }
}

private fun missingCollection(kind: String, id: String) =
    CollectionSnapshot(Keepsake(id, kind, "", createdAt = 0L), linksMissing = true)

@Composable
private fun rememberLastCollection(kind: String, id: String, row: Keepsake?, records: List<RevisitRecord>): MutableState<CollectionSnapshot> {
    val activity = LocalActivity.current as ComponentActivity
    val store = remember(activity) {
        val provider = ViewModelProvider(activity)
        CollectionSnapshotStore(provider["collection-links", LinkEditStore::class.java],
            provider["collection-text", LongTextStore::class.java])
    }
    val candidates = remember(records) { records.map { it.source.key } }
    val saver = remember(store, kind, id, candidates) {
        Saver<CollectionSnapshot, Bundle>(
            save = { store.save(it, candidates) },
            restore = { saved -> row?.let { CollectionSnapshot(it) } ?: store.restore(kind, id, candidates, saved) }
        )
    }
    val last = rememberSaveable(kind, id, stateSaver = saver) {
        mutableStateOf(row?.let { CollectionSnapshot(it) } ?: missingCollection(kind, id))
    }
    if (row != null) SideEffect { last.value = CollectionSnapshot(row) }
    return last
}

@Composable
internal fun CollectionEditPage(kind: String, id: String?, row: Keepsake?, records: List<RevisitRecord>,
    busy: Boolean, back: () -> Unit, save: (Keepsake) -> Unit) {
    val last = if (id != null) rememberLastCollection(kind, id, row, records) else null
    val removed = id != null && row == null
    val existing = row ?: last?.value?.row
    val review = removed && last?.value?.linksMissing == true
    if (kind == "topic") TopicEditor(existing, records, busy || review, back, removed, save)
    else WishEditor(existing, records, busy || review, back, removed, save)
    if (review && last != null) {
        val accept = { last.value = last.value.copy(linksMissing = false) }
        JournalPrompt({}, title = { Text("原有关联未能恢复，请重新核对") },
            confirmButton = { TextButton(accept) { Text("核对记录") } }, canDismiss = false)
    }
}
