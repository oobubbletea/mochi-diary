package com.localdiary.android

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.localdiary.android.data.LocalPhotos

internal val PhotoPreviewTarget = 40.dp

@Composable
internal fun BoxScope.PhotoPreviewButton(label: String, onClick: () -> Unit) {
    Box(Modifier.align(Alignment.BottomEnd).size(PhotoPreviewTarget).clip(CircleShape)
        .clickable(role = Role.Button, onClick = onClick), contentAlignment = Alignment.Center) {
        Box(Modifier.size(25.dp).background(Color.Black.copy(alpha = .48f), CircleShape),
            contentAlignment = Alignment.Center) {
            JournalIcon(JournalIcons.ZoomIn, "放大预览$label", Modifier.size(17.dp), tint = Color.White)
        }
    }
}

// Keep one viewer outside lazy items. Only the starting reference needs to survive recreation.
@Composable
internal fun rememberPhotoPreview(photos: LocalPhotos, control: (@Composable (String) -> Unit)? = null,
                                  footer: (@Composable (String?) -> Unit)? = null,
                                  available: ((String) -> Boolean)? = null,
                                  group: () -> List<String>): (String) -> Unit {
    var active by rememberSaveable { mutableStateOf<String?>(null) }
    active?.let { start ->
        val refs = remember(start) { group() }
        CompositionLocalProvider(LocalShortcuts provides null) {
            PhotoViewer(photos, start, refs, allowCompare = false, pickerControl = control, pickerFooter = footer,
                pickerAvailable=available) { active = null }
        }
    }
    return { active = it }
}

@Composable
internal fun PreviewCheck(checked: Boolean, number: Int? = null, enabled: Boolean = true,
                          label: String? = null, toggle: () -> Unit) {
    val description = label ?: if (checked) "取消选择当前项" else "选择当前项"
    Box(Modifier.size(48.dp).clip(CircleShape)
        .toggleable(checked, enabled, role = Role.Checkbox) { toggle() }
        .semantics { contentDescription = description }, contentAlignment = Alignment.Center) {
        val fill = if (checked) Clay else Color.Transparent
        Box(Modifier.defaultMinSize(26.dp,26.dp).background(fill,CircleShape)
            .border(1.6.dp, if (checked) Clay else if (enabled) SecondaryInk else SecondaryInk.copy(alpha=.32f), CircleShape)
            .padding(horizontal=4.dp),
            contentAlignment=Alignment.Center) {
            if (checked && number != null) Text(number.toString(),style=MaterialTheme.typography.labelMedium,color=Color.White)
            else if (checked) JournalIcon(JournalIcons.Check,null,Modifier.size(17.dp),tint=Color.White)
        }
    }
}
