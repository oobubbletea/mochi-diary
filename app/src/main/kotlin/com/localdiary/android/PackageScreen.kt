package com.localdiary.android

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.util.Locale

@Composable
internal fun PackageScreen(maps: OfflineMaps, onBack: () -> Unit, onView: (String) -> Unit) {
    var section by rememberSaveable { mutableStateOf("") }
    var search by rememberSaveable { mutableStateOf("") }
    var selected by rememberSaveable { mutableStateOf<List<String>>(emptyList()) }
    var removing by remember { mutableStateOf<MapPackage?>(null) }
    val files by maps.installed.collectAsState()
    val progress by maps.progress.collectAsState()
    val errors by maps.failures.collectAsState()
    fun back() { if (section.isEmpty()) onBack() else { section = ""; search = ""; selected = arrayListOf() } }
    SummaryHeading(section.ifEmpty { "离线地图" }, ::back)
    val list = remember(section, search) {
        maps.catalog.filter { when (section) {
            "中国大陆" -> it.mainland
            "下载海外地图" -> !it.mainland && !it.special && !it.bundled
            else -> it.special
        } && (it.name.contains(search.trim(), true) || it.path.contains(search.trim(), true)) }
            .sortedBy { if (it.special) listOf("香港","澳门","台湾").indexOf(it.name).toString() else it.name }
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 22.dp)) {
        if (section.isEmpty()) {
            val usedMb = String.format(Locale.ROOT, "%.1f MB", files.values.sumOf { it.file.length() } / 1048576.0)
            Text("已下载 ${files.size} 个地区 · $usedMb", Modifier.padding(vertical = 12.dp),
                style = MaterialTheme.typography.bodyMedium, color = SecondaryInk)
        } else JournalSearch(search, { search = it }, "搜索地区", horizontalPadding = 0.dp, autoFocus = false)
        LazyColumn(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(10.dp),contentPadding=PaddingValues(bottom=16.dp)) {
            if (section.isEmpty()) item {
                Text("中国", Modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.labelMedium, color = SecondaryInk)
                PackageLink("中国大陆", "按省级地区选择", { section = "中国大陆" })
            }
            if (list.isEmpty()) item { JournalEmptyState("没有找到这个地区","",JournalIcons.Pin) }
            items(list, key = { it.path }) { pkg ->
                val local = pkg.path in files
                val percent = progress[pkg.path]
                val checkable = !local && percent == null && section.isNotEmpty()
                fun toggle() { selected = ArrayList(if (pkg.path in selected) selected - pkg.path else selected + pkg.path) }
              Surface(shape=personalCard,color=CardPaper) {
                Row(Modifier.fillMaxWidth().clickable(enabled = percent == null) {
                    when { local -> onView(pkg.path); checkable -> toggle(); else -> maps.download(pkg) }
                }.padding(horizontal=16.dp,vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(pkg.displayName, style = MaterialTheme.typography.titleSmall)
                        Text((errors[pkg.path] ?: if (pkg.bundled) "随应用提供" else if (local) "已下载" else "预计下载") + " · " + pkg.size + "B",
                            style = MaterialTheme.typography.bodySmall, color = SecondaryInk)
                    }
                    when {
                        local -> {
                            if (!pkg.bundled) TextButton({ removing = pkg }) { Text("移除") }
                            TextButton({ onView(pkg.path) }) { Text("查看") }
                        }
                        percent != null -> Text(if (percent >= 0) "$percent%" else "下载中", color = Clay)
                        checkable -> JournalSelectionMark(pkg.path in selected)
                        else -> TextButton({ maps.download(pkg) }) { Text(if (pkg.path in errors) "重试" else "下载") }
                    }
                }
              }
            }
            if (section.isEmpty()) item {
                Spacer(Modifier.height(17.dp))
                PackageLink("下载海外地图", "按目的地搜索", { section = "下载海外地图" })
                val extra = maps.catalog.filter { !it.special && it.path in files }
                if (extra.isNotEmpty()) {
                    Text("已下载地区", Modifier.padding(top = 16.dp), style = MaterialTheme.typography.labelMedium)
                    extra.forEach { pkg -> PackageLink(pkg.name, "在地图中查看", { onView(pkg.path) }) }
                }
            }
        }
        if (selected.isNotEmpty()) {
            val chosen = maps.catalog.filter { it.path in selected }
            val megabytes = chosen.sumOf {
                val n = it.size.dropLast(1).toDoubleOrNull() ?: 0.0
                when(it.size.last()) { 'G' -> n * 1024; 'K' -> n / 1024; else -> n }
            }
            Button(onClick = { chosen.forEach(maps::download); selected = arrayListOf() }, modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                Text("下载 ${chosen.size} 个地区 · 约 ${String.format(Locale.ROOT, "%.1f", megabytes)} MB")
            }
        }
    }
    removing?.let { pkg -> JournalPrompt(onDismissRequest = { removing = null }, title = { Text("移除${pkg.displayName}地图？") },
        text = { Text("日记和地点会继续保存在手机上。") }, confirmButton = { TextButton({ maps.remove(pkg); removing = null }) { Text("移除") } },
        dismissButton = { TextButton({ removing = null }) { Text("取消") } }) }
}

@Composable
private fun PackageLink(title: String, detail: String, onOpen: () -> Unit) {
    Surface(shape=personalCard,color=CardPaper) {SettingRow(title,detail,symbol=JournalIcons.OfflineMap,click=onOpen)}
}
