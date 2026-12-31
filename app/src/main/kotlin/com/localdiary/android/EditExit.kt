package com.localdiary.android

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

// Only the active profile branch registers a shortcut. Tab switching keeps its saved state.
internal class ProfileReturn {
    var home by mutableStateOf<(() -> Unit)?>(null)
    var dirty by mutableIntStateOf(0)
    var saving by mutableIntStateOf(0)
}
internal val LocalProfileReturn = staticCompositionLocalOf<ProfileReturn?> { null }

@Composable
internal fun guardProfileReturn(changed: Boolean, busy: Boolean) {
    val controller = LocalProfileReturn.current ?: return
    if (!changed && !busy) return
    DisposableEffect(controller, changed, busy) {
        if (changed) controller.dirty++
        if (busy) controller.saving++
        onDispose {
            if (changed) controller.dirty--
            if (busy) controller.saving--
        }
    }
}

// Editors without automatic draft storage use the same exit path for the arrow and system Back.
// Only the question is transient. The editor owns its fields until the user actually leaves.
@Composable
internal fun editExit(changed: Boolean, busy: Boolean, leave: () -> Unit): () -> Unit {
    guardProfileReturn(changed, busy)
    var asking by remember { mutableStateOf(false) }
    if (asking && changed) JournalPrompt(
        onDismissRequest = { asking = false },
        title = {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("还没保存")
                    Text("退出后，这次改动会丢失。", style = MaterialTheme.typography.bodyMedium, color = SecondaryInk)
                }
                MemoryCompanion(Pose.Thinking, Modifier.width(82.dp))
            }
        },
        confirmButton = { TextButton({ asking = false }) { Text("继续编辑") } },
        dismissButton = {
            TextButton({ asking = false; leave() }, enabled = !busy) { Text("放弃修改") }
            Spacer(Modifier.width(8.dp))
        }
    )
    return { if (!busy) { if (changed) asking = true else leave() } }
}
