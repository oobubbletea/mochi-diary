package com.localdiary.android
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.remember
import kotlinx.coroutines.launch

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

internal val thoughtMoods = listOf(
    Mood("happy", "开心", R.drawable.thought_happy),
    Mood("hopeful", "期待", R.drawable.thought_hopeful),
    Mood("relaxed", "放松", R.drawable.thought_relaxed),
    Mood("irritated", "烦躁", R.drawable.thought_irritated),
    Mood("hurt", "委屈", R.drawable.thought_hurt),
    Mood("tired", "好累", R.drawable.thought_tired),
)

internal fun thoughtMood(id: String?) = thoughtMoods.firstOrNull { it.id == id }

@Composable
internal fun ThoughtSticker(mood: Mood, modifier: Modifier, description: String? = mood.label) {
    Image(painterResource(requireNotNull(mood.icon)), description, modifier)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ThoughtMoodPicker(value: String?, enabled: Boolean, onChange: (String?) -> Unit, compact: Boolean = false) {
    var open by rememberSaveable { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val selected = thoughtMood(value)
    val bounce=remember{androidx.compose.animation.core.Animatable(1f)}
    val scope=rememberCoroutineScope()
    val response=Modifier.graphicsLayer{scaleX=bounce.value;scaleY=bounce.value}
    val showPicker = { focus.clearFocus(); open = true }
    if (compact) {
        IconButton(onClick = showPicker, enabled = enabled) {
            if (selected == null) JournalIcon(JournalIcons.Smile, "选择心情", Modifier.size(20.dp))
            else ThoughtSticker(selected, Modifier.size(26.dp).then(response), "修改心情，${selected.label}")
        }
    } else {
        TextButton(onClick = showPicker, enabled = enabled, contentPadding = PaddingValues(horizontal = 4.dp)) {
            if (selected == null) {
                JournalIcon(JournalIcons.Plus, null, Modifier.size(15.dp))
                Spacer(Modifier.width(4.dp))
                Text("此刻心情")
            } else {
                ThoughtSticker(selected, Modifier.size(28.dp).then(response), null)
                Text(selected.label)
            }
        }
    }
    if (!open) return
    JournalBottomSheet({ open = false }) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 22.dp, end = 22.dp, bottom = 20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("此刻心情", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                TextButton(onClick = { onChange(null); open = false }) { Text("不标记") }
            }
            CenteredOptions(thoughtMoods.size,3) { index ->
                val mood=thoughtMoods[index]
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                    .background(if (value == mood.id) ClayWash else CardPaper)
                    .selectable(value == mood.id, role = Role.RadioButton, onClick = {
                        onChange(mood.id); open = false
                        if(android.animation.ValueAnimator.areAnimatorsEnabled()) scope.launch {
                            bounce.snapTo(.72f)
                            bounce.animateTo(1f,androidx.compose.animation.core.spring(dampingRatio=.38f,stiffness=330f))
                        }
                    })
                    .padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    ThoughtSticker(mood, Modifier.size(50.dp), null)
                    Text(mood.label, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}
