package com.localdiary.android

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import java.io.File

internal fun Long.space() = when {
    this>=1073741824L -> "%.2f GB".format(this/1073741824.0)
    this>=1048576 -> "%.1f MB".format(this/1048576.0)
    this>=1024 -> "%.1f KB".format(this/1024.0)
    else -> "$this B"
}

private suspend fun DiaryApplication.attachmentSizes(): List<Long> = withContext(Dispatchers.IO) {
    val sizes=MutableList(4){0L}
    fun files(dir:String)=File(filesDir,dir).listFiles().orEmpty().filter{it.isFile}
    for(file in files("photos")){
        ensureActive()
        val index=when(inspectMedia(file)?.kind){
            MediaKind.Motion->1
            MediaKind.Video->2
            MediaKind.Audio->3
            null->0
        }
        sizes[index]+=file.length()
    }
    sizes
}

private class StorageSummary(val sizes: List<Long>, val cache: List<OldCache>)

private suspend fun DiaryApplication.storageSummary() = withContext(Dispatchers.IO) {
    fun files(dir: String) = File(filesDir, dir).listFiles().orEmpty().filter { it.isFile }
    val maps = files("maps").filter { it.extension == "map" }.sumOf { it.length() }
    val drafts = (files("draft-photos") + files("draft-sources")).sumOf { it.length() }
    val cache = oldCache()
    StorageSummary(listOf(maps, drafts, cache.sumOf { it.bytes }), cache)
}

@Composable internal fun StoragePage(maps:OfflineMaps,back:()->Unit,drafts:()->Unit){
    val app=LocalContext.current.applicationContext as DiaryApplication
    val installed by maps.installed.collectAsState()
    var revision by remember{mutableIntStateOf(0)}
    // Clearing a few temporary files shouldn't probe every video again.
    val attachments by produceState<List<Long>?>(null, app) { value = app.attachmentSizes() }
    val summary by produceState<StorageSummary?>(null, installed, revision) { value = app.storageSummary() }
    val values = attachments.orEmpty() + summary?.sizes.orEmpty()
    val complete = attachments != null && summary != null
    val labels=listOf("照片与文档","动态照片","视频","音频与录音","离线地图","草稿独占附件","可清理缓存")
    val colors=listOf(0xff90a9c1,0xff9cb7aa,0xffc4aba5,0xffb8aac9,0xff9098a7,0xffdabe8a,0xffc7cecd).map{Color(it)}
    var mapPath by remember { mutableStateOf<String?>(null) }
    var clearing by remember { mutableStateOf<List<OldCache>?>(null) }
    val operation=rememberSaveOperation()
    var status by remember{mutableStateOf("")}
    SummaryPage("存储空间", { if (!operation.busy) back() }) {
        PaperScene(Stationery.Dusk, if (complete) values.sum().space() else "正在整理…",
            "本机附件、地图与缓存", Modifier.clip(personalCard), large = true)
        PersonalPaper {
            SettingRow("查看草稿箱", horizontalPadding=0.dp, symbol=JournalIcons.Pencil,
                enabled = !operation.busy, click = drafts)
            val cache = summary?.cache.orEmpty()
            SettingRow("清理旧缓存", horizontalPadding=0.dp, symbol=JournalIcons.Trash,
                enabled=cache.isNotEmpty() && !operation.busy) { clearing = cache }
        }
        if (status.isNotEmpty()) QuietText(status)
        operation.error?.let { QuietText(it) }
        PersonalPaper {
            Column(Modifier.padding(vertical=16.dp), verticalArrangement=Arrangement.spacedBy(14.dp)) {
                Row(Modifier.fillMaxWidth().height(9.dp), horizontalArrangement=Arrangement.spacedBy(2.dp)) {
                    if (complete && values.sum() > 0L) values.forEachIndexed { i, bytes ->
                        if (bytes > 0) Spacer(Modifier.fillMaxHeight().weight(bytes.toFloat()).background(colors[i], CircleShape))
                    } else Spacer(Modifier.fillMaxSize().background(QuietSurface, CircleShape))
                }
                labels.forEachIndexed { i, label ->
                    val size = if (i < 4) attachments?.get(i) else summary?.sizes?.get(i - 4)
                    Row(verticalAlignment=Alignment.CenterVertically, horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                        Spacer(Modifier.size(10.dp).background(colors[i], CircleShape))
                        Text(label,Modifier.weight(1f))
                        QuietText(size?.space() ?: "…")
                    }
                }
            }
        }
        val removable=maps.catalog.filter{!it.bundled && it.path in installed}
        if(removable.isNotEmpty()){
            PersonalLabel("可以重新下载的地图")
            PersonalPaper {removable.forEach{pkg->
                SettingRow(pkg.displayName,installed[pkg.path]?.file?.length()?.space().orEmpty(),horizontalPadding=0.dp,symbol=JournalIcons.OfflineMap,enabled=!operation.busy){mapPath=pkg.path}
            }}
        }
    }
    clearing?.let { files ->
        CachePrompt(files, dismiss = { clearing = null }) { chosen ->
            clearing = null
            status = ""
            operation.run("部分缓存未能清理，请重试") {
                try {
                    val freed = withContext(Dispatchers.IO) { clearOldCache(chosen) }
                    status = if (freed > 0) "已清理 ${freed.space()}" else "没有可清理的旧文件"
                } finally { revision++ }
            }
        }
    }
    maps.catalog.find { it.path == mapPath && !it.bundled && it.path in installed }?.let { pkg ->
        JournalPrompt({ mapPath = null }, title = { Text("移除${pkg.displayName}的离线地图？") },
            text = { Text("记录和定位会保留，可以随时重新下载地图。") },
            confirmButton = { TextButton({
                mapPath = null
                status = ""
                operation.run("移除失败，请重试") {
                    withContext(Dispatchers.IO) { maps.remove(pkg); check(pkg.path !in maps.installed.value) }
                    status = "已移除离线地图"
                    revision++
                }
            }) { Text("移除") } }, dismissButton = { TextButton({ mapPath = null }) { Text("取消") } })
    }
}

@Composable
internal fun CachePrompt(files: List<OldCache>, dismiss: () -> Unit, clear: (List<OldCache>) -> Unit) {
    val (recordings, temporary) = remember(files) { files.partition { it.file.extension == "m4a" } }
    var includeAudio by remember(files) { mutableStateOf(false) }
    val chosen = if (includeAudio) files else temporary
    JournalPrompt(dismiss, title = { Text("清理旧缓存？") }, text = {
        Text("只清理超过一天的闲置文件。原件和草稿都会保留。")
        if (temporary.isNotEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("临时文件", Modifier.weight(1f))
                QuietText(temporary.sumOf { it.bytes }.space())
            }
        }
        if (recordings.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().clickable { includeAudio = !includeAudio }.heightIn(min = 52.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("未插入的录音")
                    QuietText("${recordings.size} 段 · ${recordings.sumOf { it.bytes }.space()}")
                }
                JournalToggle(includeAudio, { includeAudio = it })
            }
        }
    }, confirmButton = {
        TextButton({ clear(chosen) }, enabled = chosen.isNotEmpty()) { Text("清理") }
    }, dismissButton = { TextButton(dismiss) { Text("取消") } })
}
