package com.localdiary.android

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.drawable.BitmapDrawable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.localdiary.android.data.DiaryEntry
import com.localdiary.android.data.Thought
import androidx.compose.ui.text.style.TextOverflow
import com.localdiary.android.data.LocalPhotos
import org.mapsforge.core.model.*
import org.mapsforge.map.android.graphics.AndroidGraphicFactory
import org.mapsforge.map.android.util.AndroidUtil
import org.mapsforge.map.android.view.MapView
import org.mapsforge.map.datastore.MultiMapDataStore
import org.mapsforge.map.layer.Layer
import org.mapsforge.map.layer.cache.InMemoryTileCache
import org.mapsforge.map.layer.overlay.Marker
import org.mapsforge.map.reader.MapFile
import org.mapsforge.map.rendertheme.StreamRenderTheme
import kotlin.math.pow

private fun Place.latLong() = LatLong(lat, lon)
internal data class DiaryPin(val point: Place, val count: Int, val kind: MapKind? = null, val isCurrent:Boolean=false)
internal fun DiaryPin.bitmap(context: android.content.Context): Bitmap {
    val density = context.resources.displayMetrics.density
    val sz = (36 * density).toInt().coerceAtLeast(32)
    val bmp = Bitmap.createBitmap(sz, sz, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp).apply { scale(sz / 36f, sz / 36f) }
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = kind?.color ?: 0xFF565F69.toInt() }
    if(isCurrent) {
        paint.color=0x40506D80
        canvas.drawCircle(18f,18f,16f,paint)
        paint.color=0xFFFFFFFF.toInt()
        canvas.drawCircle(18f,18f,9f,paint)
        paint.color=0xFF506D80.toInt()
        canvas.drawCircle(18f,18f,6.5f,paint)
        return bmp
    }
    val path = Path().apply { moveTo(18f, 35f); cubicTo(15f, 29f, 4f, 22f, 4f, 15f)
        cubicTo(4f, -2f, 32f, -2f, 32f, 15f); cubicTo(32f, 22f, 22f, 30f, 18f, 35f); close() }
    canvas.drawPath(path, paint)
    paint.style = Paint.Style.STROKE; paint.strokeWidth = 1.5f; paint.color = 0xFFFFFFFF.toInt(); canvas.drawPath(path, paint)
    paint.style = Paint.Style.FILL
    if (count < 2) canvas.drawCircle(18f, 14f, 4.2f, paint)
    else {
        val number = count.toString()
        paint.textAlign = Paint.Align.CENTER
        paint.typeface = android.graphics.Typeface.DEFAULT_BOLD
        paint.textSize = 14f
        paint.textSize *= (23f / paint.measureText(number)).coerceAtMost(1f)
        canvas.drawText(number, 18f, 14.5f - (paint.ascent() + paint.descent()) / 2, paint)
    }
    return bmp
}

internal data class Camera(val point: Place, val zoom: Int, val move: Int = 0)

@Composable
internal fun DiaryMapScreen(maps: OfflineMaps, entries: List<DiaryEntry>, thoughts: List<Thought>, food: List<Thought>, photos: LocalPhotos, target: String?,
                           consumeTarget: () -> Unit, packages: () -> Unit, onOpen: (MapRecord) -> Unit) {
    val files by maps.installed.collectAsState()
    val records = remember(entries, thoughts, food) {
        (entries.mapNotNull { it.mapRecord() } + thoughts.mapNotNull { it.mapRecord() } + food.mapNotNull { it.mapRecord() })
            .sortedWith(compareByDescending<MapRecord> { it.date }.thenByDescending { it.createdAt }.thenBy { it.key })
    }
    var filter by rememberSaveable { mutableStateOf<MapKind?>(null) }
    val relevant = remember(records, filter) { records.filter { filter == null || it.kind == filter } }
    val dates=remember(relevant){relevant.map { it.date }.distinct().asReversed()}
    var travelDay by rememberSaveable { mutableStateOf<Long?>(null) }
    var framedDay by rememberSaveable { mutableStateOf<Long?>(null) }
    var playing by remember {mutableStateOf(false)}
    val inTime = travelDay != null
    val step = playbackStep(dates, travelDay)
    val until = dates.getOrNull(step)
    val filtered = remember(relevant,until) { if(until==null)relevant else relevant.filter{it.date<=until} }
    val dayRecords = remember(filtered,until) { filtered.takeWhile { it.date == until } }
    val anchors = remember(records) {
        records.filter { it.placeGroup != null }.groupBy { it.placeGroup }.mapValues { (_, members) -> members.minBy { it.key }.point }
    }
    fun pinFor(record: MapRecord) = anchors[record.placeGroup] ?: record.point
    val groups = remember(filtered, anchors) { filtered.groupBy { pinFor(it).let { point -> point.lat to point.lon } } }
    var focusLat by rememberSaveable { mutableStateOf<Double?>(null) }
    var focusLon by rememberSaveable { mutableStateOf<Double?>(null) }
    // The review belongs to a pin, not to whichever rows Room has emitted so far.
    var editingGroup by remember(focusLat,focusLon) { mutableStateOf(false) }
    var album by rememberSaveable(focusLat,focusLon) {mutableStateOf(false)}
    val pins = remember(groups) { groups.map { (key, items) -> DiaryPin(Place(key.first, key.second), items.size, items.first().kind.takeIf { kind -> items.all { it.kind == kind } }) } }
    var searching by rememberSaveable { mutableStateOf(false) }
    var searchName by rememberSaveable { mutableStateOf<String?>(null) }
    var searchLat by rememberSaveable { mutableStateOf<Double?>(null) }
    var searchLon by rememberSaveable { mutableStateOf<Double?>(null) }
    var preferredRecord by rememberSaveable { mutableStateOf<String?>(null) }
    var radius by remember { mutableDoubleStateOf(0.0) }
    val clusters = remember(pins, radius) { clusterPins(pins, radius) }
    val byAnchor = remember(clusters) { clusters.associateBy { it.pin.point } }
    var showCluster by rememberSaveable { mutableStateOf(false) }
    val focused = focusLat?.let { lat -> focusLon?.let { lon -> Place(lat, lon) } }
    val activeCluster = if (showCluster && focused != null) clusters.firstOrNull { c -> c.sites.any { it.point == focused } } else null
    val multiSite = (activeCluster?.sites?.size ?: 0) > 1
    val selected = remember(groups, focused, activeCluster, preferredRecord) {
        if (activeCluster != null) activeCluster.sites.flatMap { groups[it.point.lat to it.point.lon].orEmpty() }
            .sortedWith(compareByDescending<MapRecord> { it.date }.thenByDescending { it.createdAt })
        else groups[focusLat to focusLon].orEmpty().sortedByDescending { preferredRecord != null && it.key == preferredRecord }
    }
    if (editingGroup && selected.isNotEmpty()) PlaceMemoryDialog(records, selected.first(), onClose = { editingGroup = false }, onFocus = { point -> focusLat = point.lat; focusLon = point.lon })
    val showingAlbum=album && !multiSite && selected.isNotEmpty()
    fun openRecord(row: MapRecord) {
        playing = false
        onOpen(row)
    }
    if(showingAlbum) PlaceAlbum(selected,photos,{album=false},::openRecord)
    val searchPoint = searchLat?.let { y -> searchLon?.let { x -> Place(y, x) } }
    val shownPins = remember(clusters, searchName, searchPoint) {
        val markers = clusters.map { it.pin }
        if (searchName != null && searchPoint != null && markers.none { it.point == searchPoint }) markers + DiaryPin(searchPoint, 0) else markers
    }
    var cameraLat by rememberSaveable { mutableStateOf<Double?>(null) }
    var cameraLon by rememberSaveable { mutableStateOf<Double?>(null) }
    var cameraZoom by rememberSaveable { mutableIntStateOf(if (pins.isEmpty()) 13 else 15) }
    var moves by remember { mutableIntStateOf(0) }
    val initial = pins.firstOrNull()?.point ?: LakeCenter
    val camera = Camera(Place(cameraLat ?: initial.lat, cameraLon ?: initial.lon), cameraZoom, moves)
    var visible by remember { mutableStateOf(camera.point) }
    fun center(point: Place, zoom: Int) {
        cameraLat = point.lat; cameraLon = point.lon; cameraZoom = zoom; moves++
    }
    var locating by remember { mutableStateOf(false) }
    var here by remember { mutableStateOf<Place?>(null) }
    var hint by remember { mutableStateOf("") }
    var browsing by rememberSaveable { mutableStateOf(false) }
    fun clearLocation() {
        here=null; hint=""; locating=false
    }
    fun resetFocus(){
        clearLocation()
        browsing=false
        album=false
        preferredRecord=null; focusLat=null; focusLon=null; searchName=null; showCluster=false
    }
    fun focusRecord(row: MapRecord) {
        playing = false
        resetFocus()
        val point = pinFor(row)
        preferredRecord = row.key
        focusLat = point.lat
        focusLon = point.lon
        center(point, 16)
    }
    val locate=locationAction(onFailure={ if(locating){ locating=false;hint=it } }) { fix ->
        if(locating && fix!=null) {
            resetFocus()
            here=fix
            center(fix,16)
        }
    }
    val mapPins=remember(shownPins,here) {
        here?.let { shownPins+DiaryPin(it,0,isCurrent=true) } ?: shownPins
    }
    val app=LocalContext.current.applicationContext as DiaryApplication
    val city by produceState<String?>(null,here) {
        value=null
        here?.let { point -> value=kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            app.placeNames.recordedCity(point.lat,point.lon)
        } }
    }
    val targetRecord = remember(target, records) {
        if (target?.startsWith("record:") == true) records.find { it.key == target.removePrefix("record:") } else null
    }
    var appliedTarget by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(targetRecord?.key) {
        // A record can arrive after the map. Re-selecting a restored pin would
        // close its album on a transient empty emission from the database.
        if (targetRecord != null && appliedTarget != targetRecord.key) {
            appliedTarget = targetRecord.key
            if (filter != targetRecord.kind) filter = null
            focusRecord(targetRecord)
        }
    }
    LaunchedEffect(target, files) {
        val local = files[target] ?: return@LaunchedEffect
        resetFocus(); searching = false
        center(when (target) { Starter -> MacauCenter; WestLake -> LakeCenter; else -> local.center }, when (target) { WestLake -> 13; Starter -> 15; else -> 9 })
        consumeTarget()
    }

    fun showDay(index: Int) {
        val date = dates.getOrNull(index) ?: return
        resetFocus()
        travelDay = date.toEpochDay()
        framedDay = null
    }
    fun returnToDay() {
        resetFocus()
        framedDay = null
    }
    fun finishTravel(){ playing=false;travelDay=null;framedDay=null;resetFocus() }
    val showingPlaces = browsing && filtered.isNotEmpty()
    val showingLocation = locating || hint.isNotEmpty() || here != null
    androidx.activity.compose.BackHandler(enabled=inTime && !showingAlbum && !editingGroup && !showingPlaces) {
        if (selected.isNotEmpty() || showingLocation) returnToDay() else finishTravel()
    }
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_PAUSE) { playing = false }
    LaunchedEffect(playing,step,dates,inTime) {
        if(!playing)return@LaunchedEffect
        if(step<0 || step>=dates.lastIndex){playing=false;return@LaunchedEffect}
        kotlinx.coroutines.delay((17000L/dates.size).coerceIn(280L,1150L))
        if (playing) showDay(step + 1)
    }
    var passport by rememberSaveable {mutableStateOf(false)}
    if(passport)CityPassport(records,{passport=false}) { record -> passport=false;onOpen(record) }
    if (!passport && !searching && !showingAlbum && !editingGroup && !locating && selected.isEmpty()) FeatureTip(if (inTime) Tip.Travel else Tip.Map)
    val title = if (target?.startsWith("record:") == true) null else if (inTime) "地图时光机" else "地图"
    val actions: @Composable () -> Unit = {
        if(!inTime && !searching)RaisedIconAction({locating=false;passport=true}) { JournalIcon(JournalIcons.Postmark,"城市邮戳") }
        if((inTime || dates.size>1) && !searching)RaisedIconAction({
            if(inTime)finishTravel() else showDay(0)
        }){JournalIcon(if(inTime)JournalIcons.Close else JournalIcons.Clock, if(inTime)"退出时光机" else "地图时光机")}
        if(!inTime)RaisedIconAction({locating=false;packages()}) { JournalIcon(JournalIcons.Folder, "离线地图") }
    }
    if (searching) {
        if (title != null) ScreenHeading(title, actions)
        Column(Modifier.fillMaxSize().padding(horizontal = 14.dp)) {
            val searchOrigin = remember { visible }
            MapSearch(filtered, maps, searchOrigin, onClose = { searching = false }, onSelect = { match ->
                searching = false
                clearLocation()
                album = false
                preferredRecord = match.recordKey
                showCluster = false
                val destination = filtered.firstOrNull { it.key == match.recordKey }?.let(::pinFor) ?: match.point
                focusLat = destination.lat
                focusLon = destination.lon
                searchName = match.title.takeIf { match.recordKey == null }
                searchLat = match.point.lat
                searchLon = match.point.lon
                center(destination, match.zoom)
            })
        }
        return
    }
    MapWorkspace(title, actions, controls = {
        if (inTime) {
            if (until != null) MapPlaybackControls(dates, step, pins.size, playing, toggle = {
                if (playing) playing = false else {
                    showDay(if (step == dates.lastIndex) 0 else step)
                    playing = true
                }
            }, seek = { value ->
                playing = false
                if (value != step) showDay(value)
            })
        } else MapSearchButton { locating=false; searching = true }
        MapFilters(filter) { kind ->
            playing=false
            resetFocus()
            filter=kind
            if (inTime) framedDay = null
            else records.firstOrNull { kind == null || it.kind == kind }?.let { center(pinFor(it), cameraZoom) }
        }
    }, viewport = {
        BoxWithConstraints(Modifier.fillMaxSize().clip(RoundedCornerShape(16.dp))) {
            // Fit the actual day's stops, leaving a manually chosen viewport
            // untouched when coming back from a record or a place album.
            if (until != null && framedDay != until.toEpochDay() && dayRecords.isNotEmpty()) {
                LaunchedEffect(until, dayRecords, maxWidth, maxHeight) {
                    val view = footprintCamera(dayRecords.map(::pinFor), maxWidth.value, maxHeight.value, followDay = true)
                    center(view.point, view.zoom)
                    framedDay = until.toEpochDay()
                }
            }
            if(showingPlaces) MapFootprints(filtered,selected.firstOrNull(),{browsing=false}) { visits ->
                browsing=false
                resetFocus()
                val points=visits.map(::pinFor)
                val view=footprintCamera(points,maxWidth.value,maxHeight.value)
                if(points.all { it.lat == points.first().lat && it.lon == points.first().lon }) {
                    preferredRecord=visits.first().key
                    focusLat=points.first().lat;focusLon=points.first().lon
                }
                center(view.point,view.zoom)
            }
            DiaryBasemap(files, camera, mapPins, null, openDownloads = {locating=false;playing=false;packages()}, onPin = {
                clearLocation()
                album = false
                playing=false
                focusLat = it.lat; focusLon = it.lon; preferredRecord = null
                showCluster = byAnchor.containsKey(it)
                if (showCluster) searchName = null
            },
                onPinRadius = { if (it > 0) radius = it },
                onCamera = { point, zoom -> visible = point; cameraLat = point.lat; cameraLon = point.lon; cameraZoom = zoom })
            val low = maxHeight < 190.dp
            Column(Modifier.align(Alignment.BottomEnd).padding(if (low) 4.dp else 9.dp),
                verticalArrangement = Arrangement.spacedBy(if (low) 0.dp else 6.dp)) {
                if(pins.isNotEmpty()) RaisedIconAction({
                    playing=false;locating=false;browsing=true
                }) { JournalIcon(JournalIcons.Pin,"查看足迹") }
                RaisedIconAction({
                    if(!locating) { playing=false;resetFocus();locating=true;locate() }
                }) {
                    if(locating) CircularProgressIndicator(Modifier.size(18.dp),strokeWidth=2.dp)
                    else JournalIcon(JournalIcons.Locate,"定位到我")
                }
            }
        }
    }, focus = focused, showingLocation = showingLocation) {
        item {
            Column(Modifier.fillMaxWidth().padding(horizontal = 7.dp).padding(top = 10.dp)) {
                if (searchName != null) Text(searchName.orEmpty(), style = MaterialTheme.typography.titleMedium)
                if(showingLocation) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(when {locating->"正在定位…";here!=null->"当前位置";else->"暂时无法定位"},
                            Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
                        if (inTime) IconButton(::returnToDay) {
                            JournalIcon(JournalIcons.Close, "返回当天足迹", Modifier.size(17.dp))
                        }
                    }
                    Text(here?.let { p -> listOfNotNull(city,java.lang.String.format(java.util.Locale.ROOT,"%.5f, %.5f",p.lat,p.lon)).joinToString(" · ") }
                        ?: hint.ifEmpty { "正在获取手机的位置" },style=MaterialTheme.typography.bodySmall,color=SecondaryInk)
                } else if (selected.isEmpty() && dayRecords.isNotEmpty()) {
                    MapDayRecords(dayRecords, filtered.size, ::focusRecord, ::openRecord)
                } else if (selected.isEmpty() && searchName == null) {
                    Text(if (pins.isEmpty()) "还没有带地点的${filter?.label ?: "记录"}" else "记录了 ${pins.size} 个地点",
                        style = MaterialTheme.typography.titleMedium)
                    Text(if (pins.isEmpty()) "保存地点后，就能在地图上回看。" else "点地图上的标记，回看在这里留下的记录。",
                        style = MaterialTheme.typography.bodySmall, color = SecondaryInk)
                } else if (selected.isNotEmpty()) {
                    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                        itemVerticalAlignment = Alignment.CenterVertically) {
                        Text(selected.map { it.date }.distinct().size.toString() + " 个记录日 · " + selected.size + " 条记录",
                            style = MaterialTheme.typography.labelMedium, color = Clay)
                        FlowRow(itemVerticalAlignment = Alignment.CenterVertically) {
                            if (multiSite) {
                                if (cameraZoom < 19) TextButton({ activeCluster?.let { center(it.pin.point, (cameraZoom+2).coerceAtMost(19)) } }) { Text("放大查看") }
                            } else {
                                if(!inTime) WriteHere("在这里记一条",place=selected.first().point)
                                TextButton({album=true},contentPadding=PaddingValues(horizontal=5.dp)){ Text("回顾") }
                                TextButton({ editingGroup = true },contentPadding=PaddingValues(horizontal=5.dp)) { Text("整理同一地点",style=MaterialTheme.typography.labelMedium) }
                            }
                            if (inTime) IconButton(::returnToDay) {
                                JournalIcon(JournalIcons.Close, "返回当天足迹", Modifier.size(17.dp))
                            }
                        }
                    }
                    if (!multiSite && !inTime) {
                        val today = java.time.LocalDate.now()
                        val previous = lastPlaceRecord(selected, today)
                        if (previous != null) {
                            val elapsed = java.time.temporal.ChronoUnit.DAYS.between(previous.date, today)
                            val relative = when (elapsed) {
                                0L -> "今天"
                                1L -> "昨天"
                                else -> "${elapsed} 天前"
                            }
                            val date = previous.date.compactDate()
                            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                                .clickable(onClickLabel = "打开上次的记录") { onOpen(previous) }
                                .heightIn(min = 48.dp).padding(horizontal = 10.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Text("上次来 · $date（$relative）", Modifier.weight(1f),
                                    style = MaterialTheme.typography.bodyMedium, color = Ink)
                                JournalIcon(JournalIcons.Chevron, null, Modifier.size(18.dp).rotate(-90f), tint = SecondaryInk)
                            }
                        }
                    }
                }
            }
        }
        if (!showingLocation) items(selected, key = { it.key }) { entry ->
            Row(Modifier.fillMaxWidth().clickable { openRecord(entry) }.padding(horizontal = 7.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                JournalIcon(entry.kind.icon, null, Modifier.size(19.dp), tint = androidx.compose.ui.graphics.Color(entry.kind.color))
                Column(Modifier.weight(1f)) {
                    Text(listOf(entry.kind.label, entry.date.toString(), entry.point.name).filter { it.isNotBlank() }.joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall, color = SecondaryInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(entry.title, fontFamily = if (entry.kind.isJournal && entry.note.isNotBlank()) journalSerif else null,
                        style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                entry.photos.firstOrNull()?.let { PhotoThumbnail(photos, it, Modifier.size(44.dp).clip(RoundedCornerShape(6.dp))) }
            }
        }
    }
}

@Composable
internal fun LocalBasemap(files: Map<String, LocalMap>, camera: Camera, pins: List<DiaryPin>, onPick: ((Place) -> Unit)?,
                          onPin: (Place) -> Unit = {}, onCamera: (Place, Int) -> Unit = { _, _ -> },
                          onPinRadius: ((Double) -> Unit)? = null, reserveActions: Boolean = false) {
    val context = LocalContext.current
    val pick by rememberUpdatedState(onPick)
    val select by rememberUpdatedState(onPin)
    val moved by rememberUpdatedState(onCamera)
    val scale by rememberUpdatedState(onPinRadius)
    val paper = lerp(CardPaper, DateAccent, .085f).toArgb()
    val line = lerp(CardPaper, DateAccent, .235f).toArgb()
    val density = androidx.compose.ui.platform.LocalDensity.current.density
    val resources = androidx.compose.ui.platform.LocalResources.current
    var ruler by remember(files) { mutableStateOf<OfflineScale?>(null) }
    Box(Modifier.fillMaxSize().background(ClayWash)) {
        key(files, paper, line, density) {
            val view = remember { MapView(context).apply {
                setBuiltInZoomControls(false)
                mapScaleBar = null
                setZoomLevelMin(3); setZoomLevelMax(19)
                setCenter(camera.point.latLong()); setZoomLevel(camera.zoom.toByte())
                if(files.isNotEmpty()) {
                    val data = MultiMapDataStore(MultiMapDataStore.DataPolicy.RETURN_ALL)
                    files.values.forEach { data.addMapDataStore(MapFile(it.file, "zh"), false, false) }
                    val theme = StreamRenderTheme("", context.assets.open("warm-map.xml"))
                    addLayer(AndroidUtil.createTileRendererLayer(InMemoryTileCache(40), model.mapViewPosition, data, theme))
                }
                addLayer(OfflineMapPaper(files.values.map { it.bounds }, paper, line, density))
                addLayer(object : Layer() {
                    override fun draw(b: BoundingBox, z: Byte, c: org.mapsforge.core.graphics.Canvas, p: Point, r: Rotation) {}
                    override fun onTap(latLong: LatLong, layerXY: Point?, tapXY: Point): Boolean {
                        val handler = pick ?: return false
                        handler(Place(latLong.latitude, latLong.longitude))
                        return true
                    }
                })
            } }
            DisposableEffect(view) {
                var pending = false
                val dispatch = Runnable {
                    pending = false
                    val pos = view.model.mapViewPosition.mapPosition
                    ruler = if (view.height > 190 * density && files.values.none { it.bounds.contains(pos.latLong) })
                        offlineScale(pos.latLong.latitude, pos.zoom, view.model.displayModel.tileSize, 76f * density)
                        else null
                    scale?.invoke(stablePinRadius(44.0 * density /
                        (view.model.displayModel.tileSize * 2.0.pow(pos.zoom))))
                    moved(Place(pos.latLong.latitude, pos.latLong.longitude), pos.zoomLevel.toInt())
                }
                val observer = org.mapsforge.map.model.common.Observer {
                    if (!pending) { pending = true; view.post(dispatch) }
                }
                view.model.mapViewPosition.addObserver(observer)
                view.post(dispatch)
                onDispose {
                    view.model.mapViewPosition.removeObserver(observer)
                    view.removeCallbacks(dispatch)
                    view.destroyAll()
                }
            }
            LaunchedEffect(view, camera.move) {
                view.setCenter(camera.point.latLong()); view.setZoomLevel(camera.zoom.toByte())
            }
            DisposableEffect(view, pins) {
                val markers = pins.map { pin ->
                    val bmp = pin.bitmap(context)
                    val graphic = AndroidGraphicFactory.convertToBitmap(BitmapDrawable(resources, bmp))
                    object : Marker(pin.point.latLong(), graphic, 0, if(pin.isCurrent) 0 else -bmp.height / 2) {
                        override fun onTap(latLong: LatLong, layerXY: Point, tapXY: Point): Boolean {
                            if (pin.isCurrent || pick != null || !contains(layerXY, tapXY, view)) return false
                            select(pin.point); return true
                        }
                    }
                }
                view.layerManager.layers.addAll(markers)
                onDispose { markers.forEach { if (view.layerManager.layers.remove(it)) it.onDestroy() } }
            }
            AndroidView({ view }, Modifier.fillMaxSize())
        }
        val uri = androidx.compose.ui.platform.LocalUriHandler.current
        Column(Modifier.align(Alignment.BottomStart).padding(6.dp).padding(end = if (reserveActions) 54.dp else 0.dp)) {
            ruler?.let { OfflineRuler(it) }
            Text("© OpenStreetMap 贡献者", Modifier.background(CardPaper.copy(alpha = .88f), RoundedCornerShape(4.dp))
                .clickable { uri.openUri("https://www.openstreetmap.org/copyright") }.padding(horizontal = 4.dp),
                style = MaterialTheme.typography.bodySmall, color = SecondaryInk)
        }
    }
}
