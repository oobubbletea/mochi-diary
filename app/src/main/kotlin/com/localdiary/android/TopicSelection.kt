package com.localdiary.android

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import java.util.UUID

// An edit changes membership only for the records the user touched. A second
// window can keep adding and removing links while this page is parked.
internal data class LinkEdits(
    val added: List<String> = emptyList(),
    val removed: List<String> = emptyList(),
    val unavailable: Boolean = false
) {
    fun applyTo(initial: Collection<String>): List<String> =
        ((initial - removed.toHashSet()) + added).distinct()

    fun checked(available: Set<String>) = copy(added = added.filter { it in available }, unavailable = false)

    companion object {
        fun between(initial: Collection<String>, selected: Collection<String>) =
            LinkEdits(selected - initial.toHashSet(), initial - selected.toHashSet())
    }
}

private fun List<String>.dictionaryStamp() = versionOf(buildString {
    for (key in this@dictionaryStamp) append(key.length).append(':').append(key)
})

// Most edits fit in a handful of stable, typed source keys. A selection of
// thousands can use compact indices, but only in the exact same dictionary.
internal class LinkEditStore : ViewModel() {
    private val retained = linkedMapOf<String, Pair<String, LinkEdits>>()

    fun save(owner: String, candidates: List<String>, edit: LinkEdits) = Bundle().apply {
        putString("owner", versionOf(owner))
        if (edit.unavailable) return@apply
        val keys = edit.added + edit.removed
        putInt("adds", edit.added.size)
        if (keys.size <= 1024 && keys.sumOf { it.length.toLong() } <= 8192) {
            putStringArrayList("keys", ArrayList(keys))
            return@apply
        }
        val token = UUID.randomUUID().toString()
        retained[token] = owner to edit
        if (retained.size > 6) retained.remove(retained.keys.first())
        putString("token", token)
        if (keys.size > 8192) return@apply
        val dictionary = candidates.distinct().sorted()
        val indices = IntArray(keys.size) { dictionary.binarySearch(keys[it]) }
        if (indices.any { it < 0 }) return@apply
        putString("dictionary", dictionary.dictionaryStamp())
        putIntArray("indices", indices)
    }

    fun restore(owner: String, candidates: List<String>, saved: Bundle): LinkEdits {
        val missing = LinkEdits(unavailable = true)
        return try {
            if (saved.getString("owner") != versionOf(owner)) return missing
            saved.getString("token")?.let { token ->
                retained[token]?.takeIf { it.first == owner }?.let { return it.second }
            }
            val keys = saved.getStringArrayList("keys") ?: run {
                val indices = saved.getIntArray("indices") ?: return missing
                val dictionary = candidates.distinct().sorted()
                if (indices.size > 8192 || saved.getString("dictionary") != dictionary.dictionaryStamp()) return missing
                indices.map { dictionary[it] }
            }
            val adds = saved.getInt("adds", -1)
            if (adds !in 0..keys.size || keys.distinct().size != keys.size) return missing
            LinkEdits(keys.take(adds), keys.drop(adds))
        } catch (_: Exception) { missing }
    }
}

internal class LinkChoice(val keys: List<String>, val review: Boolean, val change: (Collection<String>) -> Unit)

@Composable
internal fun rememberLinkChoice(
    owner: String,
    candidates: List<String>,
    initial: Collection<String> = emptyList()
): LinkChoice {
    val activity = LocalActivity.current as ComponentActivity
    val store = remember(activity) { ViewModelProvider(activity)[LinkEditStore::class.java] }
    val saver = remember(store, owner, candidates) {
        Saver<LinkEdits, Bundle>(
            save = { store.save(owner, candidates, it) },
            restore = { store.restore(owner, candidates, it) }
        )
    }
    var edits by rememberSaveable(owner, stateSaver = saver) { mutableStateOf(LinkEdits()) }
    val available = remember(candidates) { candidates.toHashSet() }
    val checked = remember(edits, available) { edits.checked(available) }
    val keys = remember(initial, checked) { checked.applyTo(initial) }
    return LinkChoice(keys, edits != checked) { next -> edits = LinkEdits.between(initial, next) }
}

@Composable
internal fun LinkChoice.reviewPrompt() {
    if (!review) return
    val accept = { change(keys) }
    JournalPrompt(accept, title = { Text("部分选择已失效，请重新核对") },
        confirmButton = { TextButton(accept) { Text("核对记录") } })
}
