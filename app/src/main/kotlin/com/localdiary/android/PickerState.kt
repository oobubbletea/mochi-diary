package com.localdiary.android

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.util.UUID

// A document selected in the system picker can also appear in the grid.
// It belongs to the file set only while it is actually selected.
internal data class PickerSelection(
    val refs: List<String> = emptyList(),
    val files: Set<String> = emptySet(),
    val unavailable: Boolean = false
) {
    fun select(next: List<String>): PickerSelection {
        val kept = if (files.isEmpty()) files else files.intersect(next.toHashSet())
        return copy(refs = next, files = kept)
    }

    fun addDocuments(picked: List<String>, attached: List<String>): PickerSelection {
        val additions = picked.distinct() - attached.toSet()
        return copy(refs = (refs + additions).distinct(), files = files + additions)
    }
}

// Consecutive MediaStore references commonly differ only in their final digits.
// Store each URI once, plus a flag for picks that need no album permission.
private const val pickerBytes = 32 * 1024
private const val maxUriLength = 8192
private const val maxCharacters = 256 * 1024

internal fun PickerSelection.pack(): ByteArray? {
    if (unavailable || refs.size > pickerBytes / 5) return null
    val bytes = ByteArrayOutputStream()
    var characters = 0
    var previous = ""
    DataOutputStream(bytes).use { output ->
        output.writeInt(refs.size)
        for (ref in refs) {
            if (ref.isEmpty() || ref.length > maxUriLength) return null
            characters += ref.length
            if (characters > maxCharacters) return null
            val common = previous.commonPrefixWith(ref).length
            output.writeShort(common)
            output.writeUTF(ref.substring(common))
            output.writeBoolean(ref in files)
            if (bytes.size() > pickerBytes) return null
            previous = ref
        }
    }
    return bytes.toByteArray()
}

private fun unpackSelection(bytes: ByteArray): PickerSelection = DataInputStream(bytes.inputStream()).use { input ->
    val count = input.readInt()
    require(count in 0..pickerBytes / 5)
    val refs = ArrayList<String>(count)
    val files = mutableSetOf<String>()
    var characters = 0
    var previous = ""
    repeat(count) {
        val common = input.readUnsignedShort()
        require(common <= previous.length)
        val ref = previous.substring(0, common) + input.readUTF()
        characters += ref.length
        require(ref.length in 1..maxUriLength && characters <= maxCharacters)
        refs.add(ref)
        if (input.readBoolean()) files.add(ref)
        previous = ref
    }
    require(input.available() == 0)
    PickerSelection(refs, files)
}

// Only one picker stage is visible at a time. Unusually large selections can
// still rotate without putting the list in the Binder transaction or on disk.
internal class PickerStore : ViewModel() {
    private val retained = linkedMapOf<String, Pair<String, PickerSelection>>()

    fun save(owner: String, selection: PickerSelection, target: String? = null) = Bundle().apply {
        putString("owner", versionOf(owner))
        if (target != null) putString("target", target)
        if (selection.unavailable) return@apply
        val bytes = selection.pack()
        if (bytes == null) {
            val token = UUID.randomUUID().toString()
            retained[token] = owner to selection
            if (retained.size > 4) retained.remove(retained.keys.first())
            putString("token", token)
        } else {
            putByteArray("selection", bytes)
            putString("digest", bytes.inputStream().contentHash())
        }
    }

    fun restore(owner: String, saved: Bundle, target: String? = null): PickerSelection {
        val missing = PickerSelection(unavailable = true)
        return try {
            if (saved.getString("owner") != versionOf(owner)) return missing
            val token = saved.getString("token")
            val choice = if (token != null) {
                retained.remove(token)?.takeIf { it.first == owner }?.second ?: return missing
            } else {
                val bytes = saved.getByteArray("selection") ?: return missing
                if (bytes.size > pickerBytes || bytes.inputStream().contentHash() != saved.getString("digest")) return missing
                unpackSelection(bytes)
            }
            if (saved.getString("target") == target) choice else choice.copy(unavailable = true)
        } catch (_: Exception) { missing }
    }
}

@Composable
internal fun rememberPickerStore(): PickerStore {
    val activity = LocalActivity.current as ComponentActivity
    return remember(activity) { ViewModelProvider(activity)[PickerStore::class.java] }
}

@Composable
internal fun rememberPickerSelection(owner: String, revision: () -> String, saveEmpty: Boolean = false): MutableState<PickerSelection> {
    val store = rememberPickerStore()
    val current by rememberUpdatedState(revision)
    val saver = remember(store, owner) {
        Saver<PickerSelection, Bundle>(
            save = { choice ->
                if (!saveEmpty && choice.refs.isEmpty() && !choice.unavailable) null
                else store.save(owner, choice, current())
            },
            restore = { saved -> store.restore(owner, saved, current()) }
        )
    }
    return rememberSaveable(owner, stateSaver = saver) { mutableStateOf(PickerSelection()) }
}

@Composable
internal fun PickerLost(dismiss: () -> Unit) {
    JournalPrompt(dismiss, title = { Text("未能恢复所选照片，请重新选择") },
        confirmButton = { TextButton(dismiss) { Text("知道了") } })
}

// Duplicate review needs the full ordered list,
// or nothing at all. A missing list must not turn into an empty insertion.
@Composable
internal fun rememberPickerPhotos(owner: String, revision: () -> String): MutableState<ArrayList<String>?> {
    val selection = rememberPickerSelection(owner, revision)
    val app = LocalContext.current.applicationContext as DiaryApplication
    val activity = LocalActivity.current
    DisposableEffect(selection, activity) {
        onDispose {
            // Handoff clears the list synchronously. Only an abandoned review
            // still has references when this editor goes away.
            if (activity?.isChangingConfigurations != true) {
                selection.value.refs.forEach(app.photos::releasePickerAccess)
            }
        }
    }
    if (selection.value.unavailable) {
        val rejected = selection.value.refs
        LaunchedEffect(rejected) { rejected.forEach(app.photos::releasePickerAccess) }
        PickerLost { selection.value = PickerSelection() }
    }
    return remember(selection) {
        object : MutableState<ArrayList<String>?> {
            private val current by derivedStateOf {
                val picked = selection.value
                if (picked.unavailable || picked.refs.isEmpty()) null else ArrayList(picked.refs)
            }
            override var value: ArrayList<String>?
                get() = current
                set(next) { selection.value = PickerSelection(next.orEmpty()) }
            override fun component1() = value
            override fun component2(): (ArrayList<String>?) -> Unit = { value = it }
        }
    }
}
