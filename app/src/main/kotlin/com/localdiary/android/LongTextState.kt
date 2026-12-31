package com.localdiary.android

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import java.util.UUID

/** Only a text change or an explicit choice accepts a fallback after process loss. */
internal class LongTextState(
    initial: String,
    selection: TextRange = TextRange.Zero,
    unavailable: Boolean = false,
    val token: String = UUID.randomUUID().toString(),
    internal val baseline: String = initial
) : MutableState<String> {
    internal val baselineVersion by lazy { versionOf(baseline) }
    private var contents by mutableStateOf(TextFieldValue(initial, selection))
    var unavailable by mutableStateOf(unavailable)
        private set

    fun acknowledge() { unavailable = false }

    var field: TextFieldValue
        get() = contents
        set(next) {
            if (next.text != contents.text) acknowledge()
            contents = next
        }

    override var value: String
        get() = contents.text
        set(next) {
            if (next != contents.text) {
                contents = TextFieldValue(next)
                acknowledge()
            }
        }

    override operator fun component1() = value
    override operator fun component2(): (String) -> Unit = { value = it }
}

// Several fields can be open together. Bound each to 16 KiB of UTF-16 text in
// saved state. Larger drafts stay in memory through a configuration change.
internal class LongTextStore : ViewModel() {
    // A tab can leave composition while its SaveableStateHolder still needs
    // this value. Consume it on restore and bound abandoned snapshots instead
    // of dropping them on every disposal.
    private val retained = linkedMapOf<String, Pair<String, String>>()

    fun save(owner: String, state: LongTextState): Bundle = Bundle().apply {
        putString("owner", owner)
        putString("token", state.token)
        val input = state.field
        retained.remove(state.token)
        if (!state.unavailable) {
            when {
                input.text == state.baseline -> putString("initial", state.baselineVersion)
                input.text.length <= 8192 -> putString("text", input.text)
                else -> {
                    retained[state.token] = owner to input.text
                    if (retained.size > 24) retained.remove(retained.keys.first())
                }
            }
            putInt("start", input.selection.start)
            putInt("end", input.selection.end)
        }
    }

    fun restore(owner: String, saved: Bundle, initial: String): LongTextState {
        val token = saved.getString("token")
        if (saved.getString("owner") != owner || token == null) return LongTextState(initial, unavailable = true)
        val text = saved.getString("text") ?: saved.getString("initial")?.let { stamp ->
            initial.takeIf { versionOf(it) == stamp }
        } ?: retained.remove(token)?.takeIf { it.first == owner }?.second
            ?: return LongTextState(initial, unavailable = true)
        val selection = TextRange(saved.getInt("start").coerceIn(0, text.length), saved.getInt("end").coerceIn(0, text.length))
        return LongTextState(text, selection, token = token, baseline = initial)
    }
}

@Composable
internal fun rememberLongText(owner: String, initial: String = ""): LongTextState {
    val activity = LocalActivity.current as ComponentActivity
    val store = remember(activity) { ViewModelProvider(activity)[LongTextStore::class.java] }
    val saver = remember(store, owner, initial) {
        Saver<LongTextState, Bundle>(
            save = { store.save(owner, it) },
            restore = { store.restore(owner, it, initial) }
        )
    }
    return rememberSaveable(owner, saver = saver) { LongTextState(initial) }
}
