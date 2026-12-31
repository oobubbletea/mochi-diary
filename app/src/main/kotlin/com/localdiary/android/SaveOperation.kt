package com.localdiary.android

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Gate immediately, before launching, so two taps cannot enqueue two writes. */
internal class SaveOperation(private val scope: CoroutineScope) {
    var busy by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    fun clearError() { error = null }

    fun run(failure: String = "未能保存，输入已保留，请重试", action: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = null
        scope.launch {
            try { action() }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { error = failure }
            finally { busy = false }
        }
    }
}

@Composable
internal fun rememberSaveOperation(): SaveOperation {
    val scope = rememberCoroutineScope()
    val operation = remember(scope) { SaveOperation(scope) }
    guardProfileReturn(false, operation.busy)
    BackHandler(enabled = operation.busy) { }
    return operation
}
