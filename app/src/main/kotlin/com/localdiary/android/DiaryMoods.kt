package com.localdiary.android

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp

internal data class Mood(val id: String, val label: String, val icon: Int?=null)
internal val diaryMoods = listOf(
    Mood("calm", "平静"),
    Mood("happy", "开心"),
    Mood("content", "满足"),
    Mood("hopeful", "期待"),
    Mood("tired", "疲惫"),
    Mood("irritated", "烦躁"),
    Mood("anxious", "焦虑"),
    Mood("low", "低落"),
)
internal fun resolveDiaryMoods(ids: List<String>): List<Mood> =
    ids.distinct().mapNotNull { id -> diaryMoods.find { it.id == id } }

private const val maxMoods = 2

@Composable
internal fun MoodSummary(selected: List<String>,play:Boolean=false) {
    if (selected.isEmpty()) return
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        selected.forEach { id ->
            diaryMoods.find { it.id == id }?.let { mood ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    DiaryFace(mood, Modifier.size(25.dp),play=play)
                    Text(mood.label, color = SecondaryInk, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DiaryMoodPicker(selected: List<String>, enabled: Boolean, onChange: (List<String>) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    TextButton(onClick = { focus.clearFocus(); open = true }, enabled = enabled,
        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)) {
        if (selected.isEmpty()) {
            JournalIcon(JournalIcons.Plus, null, Modifier.size(15.dp))
            Spacer(Modifier.width(4.dp))
            Text("心情", style = MaterialTheme.typography.bodyMedium)
        }
        else Row(Modifier.semantics { contentDescription="心情，"+resolveDiaryMoods(selected).joinToString("、"){it.label} },horizontalArrangement=Arrangement.spacedBy(3.dp)) {
            resolveDiaryMoods(selected).forEach { DiaryFace(it,Modifier.size(26.dp)) }
        }
    }
    if (!open) return
    var pending by rememberSaveable { mutableStateOf<List<String>>(selected.toList()) }
    JournalBottomSheet({ open = false }) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 18.dp, end = 18.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("今日心情", style = MaterialTheme.typography.titleMedium, color = Ink)
                    Text("最多选两种 · 已选 ${pending.size} 种", style = MaterialTheme.typography.bodySmall, color = SecondaryInk)
                }
                ConfirmAction("完成") { onChange(pending.toList()); open = false }
            }
            CenteredOptions(diaryMoods.size,4) { index ->
                val mood=diaryMoods[index]
                val checked = mood.id in pending
                val available = checked || pending.size < maxMoods
                val shape = RoundedCornerShape(12.dp)
                Column(Modifier.fillMaxWidth().clip(shape)
                    .background(if (checked) ClayWash else CardPaper)
                    .then(if (checked) Modifier.border(1.dp, Clay, shape) else Modifier)
                    .toggleable(value = checked, enabled = available, role = Role.Checkbox) {
                        pending = ArrayList(if (checked) pending - mood.id else pending + mood.id)
                    }.alpha(if (available) 1f else .45f).padding(vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    DiaryFace(mood, Modifier.size(52.dp),play=checked)
                    Text(mood.label, style = MaterialTheme.typography.bodySmall, color = Ink)
                }
            }
        }
    }
}
