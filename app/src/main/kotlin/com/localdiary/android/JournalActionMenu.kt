package com.localdiary.android

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp

@Composable
internal fun JournalActionMenu(open: Boolean, dismiss: () -> Unit, offset: DpOffset = DpOffset.Zero,
                              content: @Composable ColumnScope.() -> Unit) {
    DropdownMenu(expanded = open, onDismissRequest = dismiss, modifier = Modifier.widthIn(min = 172.dp, max = 300.dp),
        shape = RoundedCornerShape(18.dp), containerColor = CardPaper, tonalElevation = 0.dp,
        shadowElevation = 4.dp, offset = offset, content = content)
}

@Composable
internal fun JournalMenuOption(label: String, selected: Boolean? = null, destructive: Boolean = false,
                              icon: ImageVector, onClick: () -> Unit) {
    val action = if (selected == null) Modifier.clickable(role = Role.Button, onClick = onClick)
        else Modifier.selectable(selected, role = Role.RadioButton, onClick = onClick)
    Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp).clip(RoundedCornerShape(12.dp))
        .background(if (selected == true) QuietSurface else Color.Transparent).then(action)
        .heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        if (icon === JournalIcons.Trash) {
            Box(Modifier.fillMaxWidth(),contentAlignment=Alignment.Center) {
                JournalIcon(icon,label,Modifier.size(21.dp))
            }
            return@Row
        }
        JournalIcon(icon, null, Modifier.size(20.dp), tint = Ink)
        Spacer(Modifier.width(12.dp))
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
            color = if (destructive) MaterialTheme.colorScheme.error else Ink)
        if (selected == true) {
            Spacer(Modifier.width(10.dp))
            JournalIcon(JournalIcons.Check, null, Modifier.size(17.dp), tint = Ink)
        }
    }
}

@Composable
internal fun MenuChevron() {
    Spacer(Modifier.width(5.dp))
    JournalIcon(JournalIcons.Chevron, null, Modifier.size(15.dp), tint = SecondaryInk)
}
