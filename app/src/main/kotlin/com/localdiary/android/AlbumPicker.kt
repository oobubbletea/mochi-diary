package com.localdiary.android

import android.Manifest.permission
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.util.Size
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.localdiary.android.data.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private val imagePermission get() = if (Build.VERSION.SDK_INT >= 33) permission.READ_MEDIA_IMAGES else permission.READ_EXTERNAL_STORAGE
private val videoPermission get() = if (Build.VERSION.SDK_INT >= 33) permission.READ_MEDIA_VIDEO else permission.READ_EXTERNAL_STORAGE
private fun Context.hasGrant(name: String) = checkSelfPermission(name) == PackageManager.PERMISSION_GRANTED

@Composable
internal fun albumPicker(photos: LocalPhotos, attached: List<String>, captureLocation: Boolean, diaryDay: LocalDate? = null,
    diaries:List<DiaryEntry> = emptyList(), excludeDiary:String?=null,
    pickerOwner: String? = null, pickerRevision: () -> String = { versionOf(org.json.JSONArray(attached).toString()) },
    includeVideos: Boolean = false, onCropped: ((String)->Unit)?=null, onAdd: (List<String>) -> Unit): () -> Unit {
    val context = LocalContext.current
    val owner = pickerOwner ?: rememberSaveable { java.util.UUID.randomUUID().toString() }
    var open by rememberSaveable(owner) { mutableStateOf(false) }
    var asked by rememberSaveable { mutableStateOf(false) }
    var revision by remember { mutableIntStateOf(0) }
    val permissions = remember(captureLocation,includeVideos) {
        buildList {
            add(imagePermission)
            if (includeVideos && Build.VERSION.SDK_INT >= 33) add(videoPermission)
            if (Build.VERSION.SDK_INT >= 34) add(permission.READ_MEDIA_VISUAL_USER_SELECTED)
            if (captureLocation && Build.VERSION.SDK_INT >= 29) add(permission.ACCESS_MEDIA_LOCATION)
        }.toTypedArray()
    }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { revision++ }
    var pending by rememberPickerPhotos("duplicates/$owner", pickerRevision)
    pending?.let { batch ->
        DuplicateReview(photos, attached, batch, { pending=null }, onAdd, includeVideos)
    }
    if (open) {
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        DisposableEffect(lifecycle, includeVideos) {
            val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) revision++ }
            lifecycle.addObserver(observer)
            val changes = object : ContentObserver(Handler(Looper.getMainLooper())) {
                override fun onChange(selfChange: Boolean) { revision++ }
            }
            context.contentResolver.registerContentObserver(Uri.parse("content://media/external/images/media"), true, changes)
            if (includeVideos) context.contentResolver.registerContentObserver(Uri.parse("content://media/external/video/media"), true, changes)
            onDispose {
                lifecycle.removeObserver(observer)
                context.contentResolver.unregisterContentObserver(changes)
            }
        }
        val images = context.hasGrant(imagePermission)
        val videos = includeVideos && context.hasGrant(videoPermission)
        val limited = Build.VERSION.SDK_INT >= 34 && context.hasGrant(permission.READ_MEDIA_VISUAL_USER_SELECTED)
        val full = images && (!includeVideos || videos)
        val partial = !full && (limited || images || videos)
        AlbumSheet(photos, attached, full, partial, revision, diaryDay,
            includeVideos=includeVideos, loadAlbums={ loadDeviceAlbums(it, images || limited, videos || (includeVideos && limited)) },
            diaries=diaries,excludeDiary=excludeDiary,
            pickerOwner=owner, pickerRevision=pickerRevision,
            cropCapture=captureLocation,onCropped=onCropped?.let { insert -> { ref -> open=false;insert(ref) } },
            onPermission = { request.launch(permissions) }, onClose = { open = false },
            onAdd = { pending = ArrayList(it); open = false })
    }
    return {
        open = true
        if (!asked && (!context.hasGrant(imagePermission) || (includeVideos && !context.hasGrant(videoPermission)) ||
                (captureLocation && Build.VERSION.SDK_INT >= 29 && !context.hasGrant(permission.ACCESS_MEDIA_LOCATION)))) {
            asked = true
            request.launch(permissions)
        }
    }
}

// Also offer the following early morning without hiding anything from the selected date.
internal fun inWritingWindow(day:LocalDate, actual:LocalDate, hour:Int, cutoff:Int) =
    actual==day || (hour in 0 until cutoff && actual==day.plusDays(1))

internal fun AlbumImage.inWindow(date:LocalDate,cutoff:Int):Boolean {
    if(day==date)return true
    if(cutoff==0 || stamp<=0 || day!=date.plusDays(1))return false
    val local=java.time.Instant.ofEpochMilli(stamp).atZone(java.time.ZoneId.systemDefault())
    return inWritingWindow(date,local.toLocalDate(),local.hour,cutoff)
}
internal fun defaultPhotoDay(day: LocalDate?, images: List<AlbumImage>, cutoff:Int=0) =
    day!=null && images.any { it.inWindow(day,cutoff) }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AlbumSheet(photos: LocalPhotos, attached: List<String>, full: Boolean, partial: Boolean,
    revision: Int, diaryDay: LocalDate?, onPermission: () -> Unit, onClose: () -> Unit, onAdd: (List<String>) -> Unit,
    loadAlbums:suspend (Context)->DeviceAlbums = { loadDeviceAlbums(it) },cropCapture:Boolean=false,onCropped:((String)->Unit)?=null,
    diaries:List<DiaryEntry> = emptyList(),excludeDiary:String?=null,
    pickerOwner: String = "album", pickerRevision: () -> String = { versionOf(org.json.JSONArray(attached).toString()) },
    includeVideos: Boolean = false) {
    val context = LocalContext.current
    val cutoff=remember(context){context.diaryCutoff()}
    var activeId by rememberSaveable { mutableStateOf<String?>(null) }
    var choice by rememberPickerSelection("album/$pickerOwner", pickerRevision, saveEmpty = true)
    val selected = choice.refs
    val files = choice.files
    var menu by rememberSaveable { mutableStateOf(false) }
    var unavailable by rememberSaveable { mutableIntStateOf(0) }
    fun reconcile(available: Set<String>) {
        val kept = choice.refs.filter { it in available || it in choice.files }
        if (kept.size != choice.refs.size) {
            unavailable += choice.refs.size - kept.size
            choice = choice.select(kept)
        }
    }
    var dayChoice by rememberSaveable(diaryDay) { mutableStateOf<Boolean?>(null) }
    var lastSelectionEdit by remember { mutableLongStateOf(0L) }
    var catalog by remember { mutableStateOf<DeviceAlbums?>(null) }
    var failure by remember { mutableStateOf(false) }
    var retries by remember { mutableIntStateOf(0) }
    // Keep the old grid in place during refresh, but check picks against the
    // latest complete catalogue, including photos outside the current folder.
    var accessible by remember(full,partial,revision,retries) { mutableStateOf<Set<String>>(emptySet()) }
    var reloading by remember(full,partial,revision,retries) { mutableStateOf(full || partial) }
    LaunchedEffect(full, partial, revision, retries) {
        if (!full && !partial) { catalog = null; reconcile(emptySet()); return@LaunchedEffect }
        delay(100)
        failure = false
        val latest = try { loadAlbums(context) }
            catch (_: SecurityException) { null }
            catch (_: android.database.SQLException) { null }
        catalog = latest
        reloading = false
        failure = latest == null
        if (latest != null) {
            val available = latest.recent.mapTo(HashSet()) { it.uri }
            accessible = available
            if(dayChoice==null)dayChoice=defaultPhotoDay(diaryDay,latest.recent,cutoff)
            reconcile(available)
            if (latest.folders.none { it.id == activeId }) activeId = null
        }
    }
    val fileTypes = if (includeVideos) arrayOf("image/*", "video/*") else arrayOf("image/*")
    val documents = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty() && !choice.unavailable) {
            menu=false
            choice = choice.addDocuments(uris.map(Uri::toString), attached)
            lastSelectionEdit=android.os.SystemClock.elapsedRealtime()
        }
    }
    if (choice.unavailable) {
        PickerLost(onClose)
        return
    }
    val active = catalog?.folders?.find { it.id == activeId }
    val onlyDay = dayChoice==true
    val allLabel = if (includeVideos) "照片与视频" else "全部照片"
    // The selection can change while paging. Keep its original order and
    // document grants even when the user rotates after deselecting a file.
    var previewBatch by rememberPickerSelection("preview/$pickerOwner",pickerRevision)
    fun canPick(ref:String) = ref in accessible || ref in choice.files || ref in previewBatch.files
    fun toggle(ref: String) {
        if (ref in attached) return
        val current = choice.refs
        choice = when {
            ref in current -> choice.select(current - ref)
            ref in previewBatch.files -> choice.addDocuments(listOf(ref),attached)
            ref in accessible -> choice.select(current + ref)
            else -> return
        }
        lastSelectionEdit = android.os.SystemClock.elapsedRealtime()
    }
    val check: @Composable (String) -> Unit = { ref ->
        val order = choice.refs.indexOf(ref)
        when {
            ref in attached -> PreviewCheck(true, enabled=false, label="已添加") {}
            order<0 && !canPick(ref) -> Spacer(Modifier.size(48.dp))
            else -> PreviewCheck(order >= 0, order + 1) { toggle(ref) }
        }
    }
    val images = remember(active, catalog, onlyDay, diaryDay,cutoff) {
        val source = active?.images ?: catalog?.recent.orEmpty()
        if (onlyDay && diaryDay!=null) source.filter { it.inWindow(diaryDay,cutoff) } else source
    }
    // Save a position per folder and day filter, independent of the async catalogue.
    val positions = rememberSaveableStateHolder()
    val usage by produceState<DiaryImageUsage?>(null,diaries,excludeDiary,revision) {
        value=withContext(Dispatchers.IO) { DiaryImageUsage(photos,diaries,excludeDiary) }
    }
    val cache = remember(full, partial, revision) { object : LruCache<String, Bitmap>(12 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    } }
    val confirm: @Composable () -> Unit = {
        val ready = selected.all { it in files || it in accessible }
        ConfirmAction(if (selected.isEmpty()) "添加" else "添加（${selected.size}）", enabled = selected.isNotEmpty() && ready) {
            val confirmed = choice
            if (confirmed.unavailable || confirmed.refs.isEmpty() || confirmed.refs != selected) return@ConfirmAction
            if (confirmed.refs.any { it !in confirmed.files && it !in accessible }) return@ConfirmAction
            // A memory-only batch cannot name its grants after process death.
            if (confirmed.files.isNotEmpty() && confirmed.pack() != null)
                confirmed.files.forEach { photos.retainPickerAccess(Uri.parse(it)) }
            onAdd(confirmed.refs.toList())
        }
    }
    val previewFooter: @Composable (String?) -> Unit = {
        // Keep the image and zoom origin still when the first item is selected.
        Row(Modifier.fillMaxWidth().padding(horizontal=14.dp).height(56.dp),
            verticalAlignment=Alignment.CenterVertically) {
            Box(Modifier.size(70.dp,54.dp)) {
                AlbumSelectionCompanion(selected,lastSelectionEdit,photos,cache)
            }
            if(selected.isNotEmpty()) Text("已选 ${selected.size} " + if(includeVideos)"项" else "张",
                Modifier.weight(1f).padding(horizontal=8.dp),style=MaterialTheme.typography.labelLarge,
                maxLines=1,overflow=TextOverflow.Ellipsis,color=SecondaryInk)
            else Spacer(Modifier.weight(1f))
            confirm()
        }
    }
    JournalFullScreen(onClose) {
        if (previewBatch.refs.isNotEmpty()) CompositionLocalProvider(LocalShortcuts provides null) {
            PhotoViewer(photos,previewBatch.refs.first(),previewBatch.refs,allowCompare=false,pickerAvailable={reloading || canPick(it)},
                pickerControl=check,pickerFooter=previewFooter) { previewBatch=PickerSelection() }
        }
        var cropping by rememberSaveable { mutableStateOf(false) }
        val single = selected.singleOrNull()
        val video = if (includeVideos && single != null && onCropped != null) pickerVideo(photos,single) else false
        val canCrop = onCropped != null && single != null && video == false
        val crop = single?.takeIf { cropping && canCrop }
        LaunchedEffect(crop,video) { if (video != null && crop == null) cropping = false }
        if (onCropped != null && crop == null && images.isNotEmpty()) FeatureTip(Tip.Album)
        if(onCropped!=null) crop?.let { source ->
            PhotoCrop(photos,source,cropCapture,{cropping=false},save=onCropped)
        }
        BoxWithConstraints(Modifier.fillMaxSize()) {
        val compact = maxHeight < (280 + 58 * LocalDensity.current.fontScale).dp
        val narrow = maxWidth < 348.dp || LocalDensity.current.fontScale > 1.35f
        Column(Modifier.fillMaxSize()) {
            if (menu) JournalBottomSheet({menu=false}) {
                AlbumFolders(catalog, activeId, photos, cache,
                    onBack = { menu = false },
                    onFolder = { activeId = it; menu = false },
                    onFiles = { documents.launch(fileTypes) },
                    includeVideos = includeVideos)
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = if(narrow) 4.dp else 12.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClose) { JournalIcon(JournalIcons.Back, "返回") }
                Box(Modifier.weight(1f)) {
                    TextButton(onClick = { menu = true }) {
                        Text(active?.title ?: if(includeVideos)"最近项目" else "最近照片", style = MaterialTheme.typography.titleMedium, color = Ink,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                        MenuChevron()
                    }
                }
                val smallCompanion = narrow || compact
                Box(if(smallCompanion) Modifier.sizeIn(maxWidth=60.dp,maxHeight=46.dp) else Modifier) {
                    AlbumSelectionCompanion(selected, lastSelectionEdit, photos, cache)
                }
                if(canCrop) IconButton({cropping=true}) {
                    JournalIcon(JournalIcons.Crop,"裁剪照片",Modifier.size(21.dp))
                } else if (selected.isNotEmpty() && compact) Text(selected.size.toString(), style = MaterialTheme.typography.labelMedium)
                confirm()
            }
            val controls: @Composable () -> Unit = {
                Column(Modifier.fillMaxWidth()) {
                    if (unavailable > 0) {
                        Text(if(includeVideos) "有 $unavailable 项已无法访问" else "有 ${unavailable} 张照片已无法访问，请重新选择", Modifier.padding(horizontal = 16.dp),
                            style = MaterialTheme.typography.bodySmall, color = SecondaryInk)
                    }
                    if (diaryDay != null && (full || partial)) {
                        JournalSegments(listOf(false,true),onlyDay,{ if (it) "${diaryDay.monthValue}月${diaryDay.dayOfMonth}日" + if(cutoff>0)"及次日凌晨" else "拍摄" else allLabel },
                            Modifier.padding(horizontal=18.dp, vertical=8.dp)) { dayChoice=it }
                    }
                    if (partial && !full) TextButton(onClick = onPermission, modifier = Modifier.padding(start = 10.dp)) {
                        Text(if(includeVideos)"管理照片与视频权限" else "管理可访问的照片", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            if (!compact) controls()
            Box(Modifier.fillMaxWidth().weight(1f)) {
            if (images.isEmpty()) {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    if (compact) controls()
                    Text(when {
                        !full && !partial -> if (includeVideos) "允许访问照片和视频后，可在这里浏览手机相册" else "允许访问照片后，可在这里浏览手机相册"
                        failure -> "照片暂时无法读取"
                        catalog == null -> "正在读取相册…"
                        onlyDay -> if(includeVideos)"这一天没有可见的照片或视频" else "这一天没有可见的照片"
                        includeVideos -> "还没有可显示的照片或视频"
                        else -> "还没有可显示的照片"
                    }, Modifier.padding(horizontal=24.dp), color = SecondaryInk, style = MaterialTheme.typography.bodyMedium)
                    if (!full && !partial) TextButton(onPermission) { Text("选择访问范围") }
                    if (failure) TextButton({ retries++ }) { Text("重试") }
                    TextButton({ documents.launch(fileTypes) }) { Text("从文件选择") }
                }
            } else positions.SaveableStateProvider("$onlyDay/${activeId.orEmpty()}") {
                val gridState = rememberLazyGridState()
                val grouped = remember(images) { images.groupBy { it.day } }
                val refs = remember(grouped) { grouped.values.flatMap { day -> day.map { it.uri } } }
                val ranges = remember(refs, attached) { AlbumRanges(refs, attached.toSet()) }
                val preview = rememberPhotoPreview(photos, check, previewFooter, available={ reloading || canPick(it) }) { refs }
                val today = currentJournalDay()
                val selectionNow by rememberUpdatedState(selected)
                LazyVerticalGrid(GridCells.Fixed(3), state = gridState, modifier = Modifier.fillMaxSize()
                    .sweepPhotos(gridState,ranges,LocalLayoutDirection.current == LayoutDirection.Rtl,{selectionNow}) { next ->
                        choice=choice.select(next)
                        lastSelectionEdit=android.os.SystemClock.elapsedRealtime()
                    },
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(3.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    if (compact) item(key = "filters", span = { GridItemSpan(maxLineSpan) }) { controls() }
                    grouped.forEach { (day, group) ->
                        item(key = day.toString(), span = { GridItemSpan(maxLineSpan) }) {
                            Text(when {
                                onlyDay && diaryDay!=null && day>diaryDay -> "次日凌晨 · $cutoff 点前"
                                day==today -> "今天"
                                day==today.minusDays(1) -> "昨天"
                                else -> day.format(DateTimeFormatter.ofPattern("yyyy年M月d日"))
                            }, Modifier.padding(start = 12.dp, top = 11.dp, bottom = 5.dp),
                                style = MaterialTheme.typography.labelMedium, color = SecondaryInk)
                        }
                        items(group, key = { it.uri }) { photo ->
                            val existing = photo.uri in attached
                            val order = selected.indexOf(photo.uri)
                            val used by produceState(false,photo,usage) {
                                value=photo.videoDuration==null && usage?.contains(photo)==true
                            }
                            Box(Modifier.aspectRatio(1f).clickable(enabled = !existing) {
                                toggle(photo.uri)
                            }.semantics { contentDescription = photo.name + when {
                                existing -> "，已添加"; order >= 0 -> "，已选"; else -> ""
                            } + if(used)"，其他日记已用" else "" }) {
                                AlbumThumbnail(photo, photos, cache, Modifier.fillMaxSize())
                                if (photo.videoDuration != null) VideoBadge(photo.videoDuration)
                                else if(used) Box(Modifier.align(Alignment.BottomStart).padding(6.dp).size(24.dp)
                                    .background(CardPaper.copy(alpha=.94f),CircleShape),contentAlignment=Alignment.Center) {
                                    JournalIcon(JournalIcons.Diary,null,Modifier.size(16.dp))
                                }
                                val marked = existing || order >= 0
                                Box(Modifier.align(Alignment.TopEnd).padding(7.dp).defaultMinSize(20.dp,20.dp)
                                    .background(if (marked) Clay else Color.Black.copy(alpha = .14f), CircleShape)
                                    .border(1.4.dp, Color.White, CircleShape).padding(horizontal=4.dp), contentAlignment = Alignment.Center) {
                                    if (marked) Text(if (existing) "✓" else (order+1).toString(),
                                        style = MaterialTheme.typography.labelSmall, color = Color.White, maxLines = 1)
                                }
                                PhotoPreviewButton(photo.name) { preview(photo.uri) }
                            }
                        }
                    }
                }
            }
            }
            if(selected.isNotEmpty())PhotoOrder(selected,photos,cache,compact, openPreview={ previewBatch=choice },includeVideos=includeVideos){
                choice=choice.select(it)
            }
        }
        }
    }
}

@Composable
internal fun AlbumFolders(catalog: DeviceAlbums?, activeId: String?, photos: LocalPhotos, cache: LruCache<String, Bitmap>,
    onBack: () -> Unit, onFolder: (String?) -> Unit, onFiles: () -> Unit, includeVideos:Boolean=false) {
    androidx.activity.compose.BackHandler(onBack = onBack)
    Column(Modifier.fillMaxWidth().heightIn(max = 480.dp).padding(horizontal = 18.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onBack, Modifier.size(48.dp)) { JournalIcon(JournalIcons.Back, "返回照片", Modifier.size(19.dp)) }
            Text("选择相册", Modifier.weight(1f), maxLines=1, overflow=TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleMedium)
            if (LocalDensity.current.fontScale > 1.35f) {
                IconButton(onFiles) { JournalIcon(JournalIcons.Folder,"从文件选择",Modifier.size(20.dp)) }
            } else TextButton(onFiles) {
                JournalIcon(JournalIcons.Folder, null, Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("从文件选择", style = MaterialTheme.typography.labelMedium)
            }
        }
        LazyVerticalGrid(GridCells.Fixed(3), Modifier.weight(1f, fill = false),
            contentPadding = PaddingValues(top = 8.dp, bottom = 18.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item(key = "recent") {
                AlbumCover(if(includeVideos)"最近项目" else "最近照片", catalog?.recent.orEmpty(), true, activeId == null, photos, cache) { onFolder(null) }
            }
            items(catalog?.folders.orEmpty(), key = { it.id }) { album ->
                AlbumCover(album.title, album.images, false, album.id == activeId, photos, cache) { onFolder(album.id) }
            }
        }
    }
}

@Composable
private fun AlbumCover(title: String, images: List<AlbumImage>, recent: Boolean, active: Boolean, photos: LocalPhotos,
    cache: LruCache<String, Bitmap>, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
        .selectable(active, role = Role.RadioButton, onClick = onClick)) {
        BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(1.6f)
            .clip(RoundedCornerShape(14.dp)).background(if (recent) Color(0xFFE7E9EE) else Color(0xFFE7EBEF)),
            contentAlignment = Alignment.Center) {
            val cover = images.firstOrNull()
            if (recent) {
                val print = Modifier.width(maxWidth * .57f).height(maxHeight * .72f)
                Box(print.offset(x = (-5).dp, y = (-2).dp).rotate(-9f)
                    .background(Color(0xFFBFC5CF), RoundedCornerShape(4.dp)))
                Box(print.offset(x = 4.dp, y = 2.dp).rotate(4f).background(CardPaper, RoundedCornerShape(4.dp))
                    .padding(3.dp), contentAlignment = Alignment.Center) {
                    if (cover != null) AlbumThumbnail(cover, photos, cache, Modifier.fillMaxSize(), Alignment.TopCenter)
                    else JournalIcon(JournalIcons.Photo, null, tint = SecondaryInk)
                }
            } else {
                val width = maxWidth * .69f
                val height = maxHeight * .62f
                Box(Modifier.width(width).height(height)) {
                    Box(Modifier.offset(y = (-5).dp).width(width * .39f).height(12.dp)
                        .background(Color(0xFFA7B1BF), RoundedCornerShape(topStart = 5.dp, topEnd = 5.dp)))
                    Box(Modifier.fillMaxSize().background(Color(0xFFBAC2CD), RoundedCornerShape(6.dp)))
                    if (cover != null) AlbumThumbnail(cover, photos, cache,
                        Modifier.fillMaxSize().padding(start = 5.dp, end = 5.dp, top = 4.dp, bottom = 3.dp)
                            .clip(RoundedCornerShape(3.dp)), Alignment.TopCenter)
                }
            }
            if (active) Box(Modifier.align(Alignment.TopEnd).padding(4.dp).size(18.dp)
                .background(Ink, CircleShape), contentAlignment = Alignment.Center) {
                JournalIcon(JournalIcons.Check, null, Modifier.size(12.dp), tint = CardPaper)
            }
        }
        Text(title, Modifier.fillMaxWidth().padding(start = 2.dp, end = 2.dp, top = 6.dp),
            style = MaterialTheme.typography.labelLarge, color = Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text("${images.size} 张", Modifier.padding(start = 2.dp, bottom = 4.dp),
            style = MaterialTheme.typography.bodySmall, color = SecondaryInk)
    }
}

@Composable
private fun AlbumThumbnail(image: AlbumImage, photos: LocalPhotos, cache: LruCache<String, Bitmap>, modifier: Modifier,
                           alignment: Alignment = Alignment.Center) {
    val bitmap = albumBitmap(image.uri, photos, cache)
    Box(modifier.background(ClayWash)) {
        bitmap?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), alignment = alignment, contentScale = ContentScale.Crop) }
    }
}

@Composable
internal fun BoxScope.VideoBadge(duration: Long? = null) {
    Row(Modifier.align(Alignment.BottomStart).padding(5.dp).background(Color.Black.copy(alpha=.54f),CircleShape)
        .padding(horizontal=4.dp,vertical=3.dp),verticalAlignment=Alignment.CenterVertically) {
        JournalIcon(JournalIcons.Play,"视频",Modifier.size(12.dp),tint=Color.White)
        if (duration != null && duration > 0) Text(mediaTime(duration),Modifier.padding(start=2.dp),
            style=MaterialTheme.typography.labelSmall,color=Color.White,maxLines=1)
    }
}

@Composable
internal fun albumBitmap(uri: String, photos: LocalPhotos, cache: LruCache<String, Bitmap>): Bitmap? {
    val resolver = LocalContext.current.contentResolver
    val bitmap by produceState(cache.get(uri), uri, cache) {
        value = cache.get(uri) ?: withContext(Dispatchers.IO) {
            // Document providers need not implement loadThumbnail. Decode a small frame directly.
            val source = Uri.parse(uri)
            val thumb = if (Build.VERSION.SDK_INT >= 29 && source.authority == android.provider.MediaStore.AUTHORITY) runCatching {
                resolver.loadThumbnail(source, Size(320, 320), null)
            }.getOrNull() else null
            val result = thumb ?: if (photos.isVideoUri(uri)) {
                if (Build.VERSION.SDK_INT >= 27) scaledVideoCover(320) { setDataSource(photos.context, source) }
                else runCatching {
                    @Suppress("DEPRECATION")
                    android.provider.MediaStore.Video.Thumbnails.getThumbnail(resolver,
                        android.content.ContentUris.parseId(source),android.provider.MediaStore.Video.Thumbnails.MINI_KIND,null)
                }.getOrNull()
            } else photos.decode(uri, 320)
            result?.also { cache.put(uri, it) }
        }
    }
    return bitmap
}

