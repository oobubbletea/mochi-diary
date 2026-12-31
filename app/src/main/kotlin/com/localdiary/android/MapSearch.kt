package com.localdiary.android

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import kotlinx.coroutines.CancellationException
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

internal data class MapMatch(val title: String, val detail: String, val point: Place, val zoom: Int, val recordKey: String? = null, val kind: MapKind? = null, val note: String = "")

@Composable
internal fun MapSearchButton(label: String = "搜索地点或记录", onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(bottom = 9.dp).clip(RoundedCornerShape(12.dp))
        .background(QuietSurface).clickable(onClick = onClick).heightIn(min = 44.dp).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        JournalIcon(JournalIcons.Search, null, Modifier.size(18.dp), tint = SecondaryInk)
        Text(label, style = MaterialTheme.typography.bodyMedium, color = SecondaryInk)
    }
}

@Composable
internal fun MapSearch(records: List<MapRecord>, maps: OfflineMaps, center: Place, placesOnly: Boolean = false, onClose: () -> Unit, onSelect: (MapMatch) -> Unit) {
    val names = (LocalContext.current.applicationContext as DiaryApplication).placeNames
    val files by maps.installed.collectAsState()
    var localInput by rememberSaveable { mutableStateOf("") }
    var amapInput by rememberSaveable { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val key = (LocalContext.current.applicationContext as DiaryApplication).amapKeys.web
    var online by rememberSaveable { mutableStateOf(placesOnly && key.isNotBlank()) }
    val input = if (online) amapInput else localInput
    val query = input.trim()
    val changeInput: (String) -> Unit = { if (online) amapInput = it else localInput = it }
    var config by rememberSaveable { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    var amapHits by remember(online, key, query, retry) { mutableStateOf<List<MapMatch>?>(null) }
    var amapProblem by remember(online, key, query, retry) { mutableStateOf<String?>(null) }
    LaunchedEffect(online, key, query, retry) {
        if (online && key.isNotEmpty() && query.isNotEmpty()) {
            delay(400)
            try { amapHits = searchAmap(key, query) }
            catch (error: CancellationException) { throw error }
            catch (error: AmapError) { amapProblem = error.message }
            catch (_: java.io.IOException) { amapProblem = "暂时连不上高德，仍可使用离线结果" }
            catch (_: org.json.JSONException) { amapProblem = "高德返回的数据暂时无法读取" }
        }
    }
    if (config) AmapSettings({ config = false }) { config = false }
    BackHandler(onBack = onClose)
    LaunchedEffect(Unit) { focus.requestFocus() }

    // Entries saved before automatic labels were added still participate in place-name searches.
    val recordRows by produceState<List<MapMatch>?>(null, records, placesOnly) {
        value = withContext(Dispatchers.IO) {
            val labels = mutableMapOf<Pair<Double, Double>, String>()
            records.mapNotNull { entry ->
                val (lat, lon) = entry.point
                val label = entry.point.name.takeIf { it.isNotBlank() } ?: labels.getOrPut(lat to lon) {
                    try { names.find(lat, lon).orEmpty() }
                    catch (_: java.io.IOException) { "" }
                    catch (_: android.database.SQLException) { "" }
                }
                if (placesOnly) {
                    if (label.isBlank()) return@mapNotNull null
                    return@mapNotNull MapMatch(label, "最近去过", Place(lat, lon), 15)
                }
                val detail = listOf(entry.kind.label, entry.date.toString(), label).filter { it.isNotEmpty() }.joinToString(" · ")
                MapMatch(entry.title, detail, Place(lat, lon), 15, entry.key, entry.kind, entry.note)
            }.let { rows -> if (placesOnly) {
                fun spot(it:MapMatch)=Triple(it.title,Math.round(it.point.lat*1000),Math.round(it.point.lon*1000))
                val counts=rows.groupingBy(::spot).eachCount()
                val unique=rows.distinctBy(::spot)
                val frequent=unique.filter{counts.getValue(spot(it))>1}.sortedByDescending{counts[spot(it)]}.take(2)
                if(frequent.isEmpty()) unique else (unique.take(3)+frequent+unique).distinct().map{
                    if(it in frequent)it.copy(detail="常去") else it
                }
            } else rows }
        }
    }
    val matches = remember(recordRows, query) {
        if (query.isEmpty()) recordRows.orEmpty().take(5) else recordRows.orEmpty().filter { it.title.contains(query, true) || it.detail.contains(query, true) || it.note.contains(query, true) }
    }
    val indexing by maps.features.progress.collectAsState()
    val installedNames = remember(files) { maps.catalog.filter { it.path in files }.associate { it.path to it.displayName } }
    var localHits by remember(query, files) { mutableStateOf<List<MapMatch>?>(null) }
    var featureError by remember(query) { mutableStateOf(false) }
    LaunchedEffect(query, installedNames, indexing.revision, center) {
        if (query.isNotEmpty()) {
            delay(150)
            featureError = false
            localHits = try { maps.features.search(query, center, installedNames, names) }
                catch (_: java.io.IOException) { featureError = true; emptyList() }
                catch (_: android.database.SQLException) { featureError = true; emptyList() }
        }
    }
    val regions = remember(files, query) {
        maps.catalog.filter { it.path in files && it.displayName.contains(query, true) }.map { pkg ->
            val point = when (pkg.path) { WestLake -> LakeCenter; Starter -> MacauCenter; else -> files.getValue(pkg.path).center }
            MapMatch(pkg.displayName, "已下载底图", point, if (pkg.bundled) 13 else 9)
        }
    }
    var places by remember(query) { mutableStateOf<List<MapMatch>?>(null) }
    var failed by remember(query) { mutableStateOf(false) }
    LaunchedEffect(query) {
        if (query.isNotEmpty()) {
            delay(180)
            places = try { names.search(query) }
            catch (_: java.io.IOException) { failed = true; emptyList() }
            catch (_: android.database.SQLException) { failed = true; emptyList() }
        }
    }
    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            JournalSegments(listOf(false,true),online,
                { if (it) "高德地点" else if (placesOnly) "离线地点" else "本地搜索" },Modifier.weight(1f)) { online=it }
            if (online) TextButton({ config = true }) { Text(if (key.isEmpty()) "设置 Key" else "设置") }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextField(input, changeInput, singleLine = true,colors = journalFieldColors(),
                modifier = Modifier.weight(1f).focusRequester(focus),
                textStyle = MaterialTheme.typography.bodyMedium,
                placeholder = { Text(when { online -> "搜公园、车站、店名…"; placesOnly -> "搜索地点"; else -> "搜索地点或记录" }, style = MaterialTheme.typography.bodyMedium) },
                leadingIcon = { JournalIcon(JournalIcons.Search, null, Modifier.size(18.dp)) },
                trailingIcon = if (input.isEmpty()) null else {
                    { IconButton({ changeInput("") }) { JournalIcon(JournalIcons.Close, "清空搜索", Modifier.size(16.dp)) } }
                },
                shape = RoundedCornerShape(12.dp), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }))
            TextButton(onClose) { Text(if (placesOnly) "收起搜索" else "取消") }
        }
        LazyColumn(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(8.dp),contentPadding=PaddingValues(bottom=16.dp)) {
            if (online && key.isEmpty()) item { ResultSection("设置高德 Key 后可联网搜地点，当前可用离线结果。") }
            if (online && key.isNotEmpty() && query.isNotEmpty()) {
                item { ResultSection(amapProblem ?: when {
                    amapHits == null -> "正在搜索高德地点…"
                    amapHits.isNullOrEmpty() -> "高德未找到匹配地点"
                    else -> "高德地图"
                }) }
                if (amapProblem != null) item { TextButton({ retry++ }) { Text("重试高德搜索") } }
                items(amapHits.orEmpty()) { MapSearchRow(it, onSelect) }
            }
            if (query.isNotEmpty() && localHits == null && !featureError) item { ResultSection("正在查找具体地点…") }
            if (query.isNotEmpty() && indexing.message.isNotEmpty()) item {
                ResultSection(indexing.message)
                if (indexing.failed) TextButton(onClick = maps::retryIndex) { Text("重试") }
            }
            if (!localHits.isNullOrEmpty()) {
                item { ResultSection(if (online) "离线地点" else "具体地点") }
                items(localHits.orEmpty()) { MapSearchRow(it, onSelect) }
            }
            if (matches.isNotEmpty()) {
                item { ResultSection(if (placesOnly) "最近与常去" else "我的记录") }
                items(matches) { MapSearchRow(it, onSelect) }
            }
            val locations = regions + places.orEmpty()
            if (query.isNotEmpty() && localHits?.isEmpty() == true && locations.isNotEmpty() && !featureError && indexing.message.isEmpty())
                item { ResultSection("当前离线数据只匹配到地区。可以输入具体地点名，或下载所在地的详细底图。") }
            if (locations.isNotEmpty()) {
                item { ResultSection(if (query.isEmpty()) "已下载地区" else "地区与城市") }
                items(locations) { MapSearchRow(it, onSelect) }
            }
            if (failed) item { ResultSection("暂时无法读取离线地名") }
            if (featureError) item { ResultSection("暂时无法读取地点索引") }
            if (!failed && !featureError && indexing.message.isEmpty() && query.isNotEmpty() && recordRows != null && localHits?.isEmpty() == true && places != null && matches.isEmpty() && locations.isEmpty())
                item { ResultSection("离线数据中没有找到「$query」。") }
        }
    }
}

@Composable
private fun ResultSection(title: String) {
    Text(title, Modifier.padding(start = 4.dp, top = 14.dp, bottom = 5.dp),
        color = SecondaryInk, style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun MapSearchRow(match: MapMatch, onSelect: (MapMatch) -> Unit) {
    Surface(onClick={onSelect(match)},shape=personalCard,color=CardPaper) {
    Row(Modifier.fillMaxWidth().padding(vertical = 14.dp, horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        JournalIcon(match.kind?.icon ?: JournalIcons.Pin, null, Modifier.size(18.dp), tint = Clay)
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)) {
            Text(match.title, fontFamily = if (match.kind?.isJournal == true && match.note.isNotBlank()) journalSerif else null,
                style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(match.detail, style = MaterialTheme.typography.bodySmall, color = SecondaryInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
    }
}
