package com.localdiary.android

import android.Manifest
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.localdiary.android.data.DiaryEntry

import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

// An automatic fix belongs to the day that requested it. It never takes
// ownership of a saved location or of a point chosen explicitly on the map.
internal class DiaryAutoFix(private var waiting:Boolean=false, initial:Place?=null) {
    var point by mutableStateOf(initial)
        private set

    fun start() { waiting=true }
    fun cancel() { waiting=false }
    fun complete(located:Place?) {
        if (waiting) point=located?.copy(name="")
        waiting=false
    }
    fun clear() { cancel(); point=null }

    companion object {
        val saver=androidx.compose.runtime.saveable.Saver<DiaryAutoFix,android.os.Bundle>(
            save={fix -> android.os.Bundle().apply {
                putBoolean("waiting",fix.waiting)
                fix.point?.let {putDouble("lat",it.lat); putDouble("lon",it.lon)}
            }},
            restore={saved -> DiaryAutoFix(saved.getBoolean("waiting"),
                if(saved.containsKey("lat") && saved.containsKey("lon"))
                    Place(saved.getDouble("lat"),saved.getDouble("lon")) else null)}
        )
    }
}

@Composable
internal fun rememberDiaryAutoFix(key:String,day:java.time.LocalDate)=
    rememberSaveable(key,day,saver=DiaryAutoFix.saver){ DiaryAutoFix() }

@Composable
internal fun locationAction(
    askPermission: Boolean = true,
    onFailure: ((String) -> Unit)? = null,
    onResult: (Place?) -> Unit,
): () -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val result by rememberUpdatedState(onResult)
    val failure by rememberUpdatedState(onFailure)
    var pending by remember { mutableStateOf<Job?>(null) }
    fun failed(hint: String) {
        val callback = failure
        if (callback != null) callback(hint) else result(null)
    }
    fun locate() {
        pending?.cancel()
        pending = scope.launch {
            val fix = try { currentDevicePlace(context) }
                catch (_: SecurityException) { LocationFix(hint = "请检查应用的位置权限后重试") }
            if (fix.point != null) result(fix.point) else failed(fix.hint)
        }
    }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        locate()
    }
    return {
        if (hasLocationPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION)) locate()
        else if (askPermission) request.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION))
        else failed("请在应用权限中允许访问位置，再点一次定位")
    }
}

@Composable
internal fun PlacePicker(maps: OfflineMaps, entries: List<DiaryEntry>, existing: Place?, onBack: () -> Unit, onSave: (Place?) -> Unit) {
    val files by maps.installed.collectAsState()
    var lat by rememberSaveable { mutableStateOf(existing?.lat) }
    var lon by rememberSaveable { mutableStateOf(existing?.lon) }
    var name by rememberSaveable { mutableStateOf(existing?.name.orEmpty()) }
    var nameEdited by rememberSaveable { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    val point = lat?.let { y -> lon?.let { x -> Place(y, x, name.trim()) } }
    val app = LocalContext.current.applicationContext as DiaryApplication
    var lookupAttempt by remember { mutableIntStateOf(0) }
    val needsName = point != null && point.name.isBlank() && !nameEdited
    var resolving by remember(lat, lon, needsName, lookupAttempt) { mutableStateOf(needsName) }
    LaunchedEffect(lat, lon, needsName, lookupAttempt) {
        if (point == null || !needsName) return@LaunchedEffect
        val label = try { app.placeNames.find(point.lat, point.lon, detailedOnline = true) }
            catch (_: java.io.IOException) { null } catch (_: android.database.SQLException) { null }
        if (!nameEdited && lat == point.lat && lon == point.lon && name.isBlank()) name = label.orEmpty()
        resolving = false
    }
    fun select(latNew: Double, lonNew: Double) {
        if ((lat != latNew || lon != lonNew) && !nameEdited) name = ""
        lat = latNew
        lon = lonNew
    }
    var move by remember { mutableIntStateOf(0) }
    var regionMenu by remember { mutableStateOf(false) }
    var startLat by rememberSaveable { mutableDoubleStateOf((existing ?: LakeCenter).lat) }
    var startLon by rememberSaveable { mutableDoubleStateOf((existing ?: LakeCenter).lon) }
    var zoom by rememberSaveable { mutableIntStateOf(if (existing == null) 13 else 15) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var waitingForLocation by remember { mutableStateOf(false) }
    val locate = locationAction(onFailure = { hint ->
        if (waitingForLocation) {
            waitingForLocation = false
            status = hint
        }
    }) {
        if (!waitingForLocation) return@locationAction
        waitingForLocation = false
        if (it != null) {
            lookupAttempt++
            if (!nameEdited) name = ""
            select(it.lat, it.lon); startLat = it.lat; startLon = it.lon; zoom = 15; move++
            status = ""
        }
    }
    var downloading by rememberSaveable { mutableStateOf(false) }
    if(downloading) JournalFullScreen({downloading=false},background=Paper) {
        PackageScreen(maps,{downloading=false}) { path ->
            maps.installed.value[path]?.let { local ->
                val center=when(path){ Starter->MacauCenter; WestLake->LakeCenter; else->local.center }
                startLat=center.lat; startLon=center.lon; zoom=when(path){Starter->15; WestLake->13;else->9}; move++
            }
            downloading=false
        }
    }
    fun back() { if (searching) searching = false else onBack() }
    FeatureTip(Tip.Place)
    SummaryHeading("选择地点", ::back)
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 6.dp)) {
        if (searching) {
            val origin = remember { Place(startLat, startLon) }
            MapSearch(LocalShortcuts.current?.locations?.value ?: remember(entries) { entries.mapNotNull { it.mapRecord() } }, maps, origin, placesOnly = true, onClose = { searching = false }, onSelect = { result ->
                lat = result.point.lat
                lon = result.point.lon
                name = result.title
                nameEdited = false
                startLat = result.point.lat
                startLon = result.point.lon
                zoom = result.zoom
                move++
                status = ""
                searching = false
            })
            return@Column
        }
        MapSearchButton("搜索地点") {
            waitingForLocation = false
            status = ""
            searching = true
        }
        Row {
            Box {
                TextButton({ regionMenu = true }, enabled = files.isNotEmpty()) { Text("已下载地区"); MenuChevron() }
                JournalActionMenu(regionMenu, { regionMenu = false }) {
                    maps.catalog.filter { it.path in files }.forEach { pkg ->
                        JournalMenuOption(pkg.displayName, icon=JournalIcons.OfflineMap, onClick = {
                            val center = when (pkg.path) { Starter -> MacauCenter; WestLake -> LakeCenter; else -> files.getValue(pkg.path).center }
                            startLat = center.lat; startLon = center.lon; zoom = when (pkg.path) { WestLake -> 13; Starter -> 15; else -> 9 }
                            waitingForLocation = false; status = ""; move++; regionMenu = false
                        })
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            IconButton({ waitingForLocation = true; status = "正在定位…"; locate() }, enabled = !waitingForLocation) {
                JournalIcon(JournalIcons.Locate,"使用当前位置",Modifier.size(22.dp))
            }
        }
        Box(Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(14.dp))) {
            DiaryBasemap(files, Camera(Place(startLat, startLon), zoom, move),
                point?.let { listOf(DiaryPin(Place(it.lat, it.lon), 1)) }.orEmpty(), onPick = {
                    waitingForLocation = false
                    select(it.lat, it.lon); status = ""
                }, openDownloads = { waitingForLocation=false;status="";downloading=true },
                onCamera = { pos, z -> startLat = pos.lat; startLon = pos.lon; zoom = z })
        }
        val hint = status.ifBlank { when {
            point == null -> "轻点地图选择地点"
            resolving -> "正在识别地点名称…"
            else -> ""
        } }
        Spacer(Modifier.height(8.dp))
        if (hint.isNotEmpty()) Text(hint, Modifier.padding(bottom = 8.dp), style = MaterialTheme.typography.bodySmall, color = SecondaryInk)
        TextField(name, { name = it; nameEdited = true }, label = { Text("地点名称") }, colors = journalFieldColors(), shape = journalFieldShape,
            placeholder = { Text("例如：家附近的公园") },
            singleLine = true, modifier = Modifier.fillMaxWidth())
        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            if(point!=null || existing!=null) DeleteAction("清除地点") { onSave(null) }
            else Spacer(Modifier.width(48.dp))
            ConfirmAction("使用此地点", enabled = point != null && !waitingForLocation && !resolving) {
                onSave(point)
            }
        }
    }
}
