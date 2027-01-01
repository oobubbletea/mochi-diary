package com.localdiary.android

import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.room.withTransaction
import java.util.UUID
import kotlinx.coroutines.launch
import org.mapsforge.core.model.LatLong

@Composable
internal fun PlaceMemoryDialog(records: List<MapRecord>, anchor: MapRecord, onClose: () -> Unit, onFocus: (Place) -> Unit) {
    val db = (LocalContext.current.applicationContext as DiaryApplication).database
    val members = remember(anchor.key, records) {
        val sites = MapSites(records)
        val point = sites.pinFor(anchor)
        sites.groups(records)[point.lat to point.lon].orEmpty().map { it.key }.toSet()
    }
    var chosen by remember(anchor.key) { mutableStateOf(members) }
    var query by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val ordered = remember(records, anchor.key) {
        val here = LatLong(anchor.point.lat, anchor.point.lon)
        records.sortedWith(compareByDescending<MapRecord> { it.key in members }.thenBy { here.sphericalDistance(LatLong(it.point.lat, it.point.lon)) })
    }
    val matches = ordered.filter { (it.title + it.point.name + it.note).contains(query.trim(), true) }
    JournalFormSheet("整理同一地点", { if (!busy) onClose() },actions = {
        ConfirmAction("保存", enabled = !busy && chosen != members) {
            busy = true
            scope.launch {
                val group = anchor.placeGroup ?: UUID.randomUUID().toString()
                try {
                    db.withTransaction {
                        records.filter { it.key in (members + chosen) }.forEach {
                            // Keep explicit splits separate even if the two fixes are only metres apart.
                            val target = if (it.key in chosen) group else UUID.randomUUID().toString()
                            if (it.kind == MapKind.Diary) db.diaries().group(it.id, target) else db.thoughts().group(it.id, target)
                        }
                    }
                    onFocus(records.filter { it.key in chosen }.minByOrNull { it.key }?.point ?: anchor.point)
                    onClose()
                } catch (e: android.database.SQLException) { error = true } finally { busy = false }
            }
        }
    },fullPage=true,canDismiss=!busy) {
        Text("勾选同一地点的记录，取消勾选可解除关联。", style = MaterialTheme.typography.bodySmall)
        JournalSearch(query,{query=it},"搜索地点或记录",horizontalPadding=0.dp,autoFocus=false)
        Text("已选 ${chosen.size} 条",style=MaterialTheme.typography.labelMedium,color=SecondaryInk)
        LazyColumn(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            if (matches.isEmpty()) item {
                Text("没有找到匹配的记录", Modifier.padding(vertical = 12.dp),
                    style = MaterialTheme.typography.bodySmall, color = SecondaryInk)
            }
            items(matches, key = { it.key }) { row ->
                JournalChoiceRow(row.title,listOf(row.date.toString(),row.kind.label,row.point.name).filter{it.isNotBlank()}.joinToString(" · "),
                    JournalIcons.Pin,selected=row.key in chosen,enabled=!busy) {
                    chosen=if(row.key in chosen) chosen-row.key else chosen+row.key
                }
            }
        }
        if (error) Text("保存失败，请重试", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
    }
}

