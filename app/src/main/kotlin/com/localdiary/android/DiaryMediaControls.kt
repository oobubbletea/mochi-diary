package com.localdiary.android

import android.Manifest
import android.content.pm.PackageManager
import android.media.MediaPlayer
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.LocalActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.io.File
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.localdiary.android.data.LocalPhotos

@Composable
internal fun MediaInsertMenu(open: Boolean, close: () -> Unit, options: @Composable RowScope.() -> Unit) {
    if (!open) return
    Popup(popupPositionProvider = MediaMenuPosition, onDismissRequest = close,
        properties = PopupProperties(focusable = true)) {
        Surface(Modifier.padding(8.dp), shape = RoundedCornerShape(24.dp), color = CardPaper, shadowElevation = 5.dp) {
            Row(Modifier.padding(horizontal = 8.dp, vertical = 4.dp), content = options)
        }
    }
}

private object MediaMenuPosition : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection,
        popupContentSize: IntSize): IntOffset {
        val x = anchorBounds.center.x - popupContentSize.width / 2
        val y = anchorBounds.top - popupContentSize.height
        return IntOffset(x.coerceIn(0, (windowSize.width - popupContentSize.width).coerceAtLeast(0)),
            if (y >= 0) y else anchorBounds.bottom.coerceAtMost((windowSize.height - popupContentSize.height).coerceAtLeast(0)))
    }
}

@Composable
internal fun MediaOption(label: String, icon: ImageVector, onClick: () -> Unit, description: String = label) {
    Column(Modifier.widthIn(min = 56.dp).clip(RoundedCornerShape(16.dp))
        .clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = description }
        .heightIn(min = 52.dp).padding(horizontal = 5.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically)) {
        JournalIcon(icon, null, Modifier.size(18.dp), tint = Ink)
        Text(label, style = MaterialTheme.typography.labelMedium, color = Ink)
    }
}

@Composable
internal fun rememberDiaryMedia(photos: LocalPhotos, reference: String) =
    produceState<DiaryMedia?>(null, photos, reference) {
        value = withContext(Dispatchers.IO) {
            if (reference.startsWith("content:")) null else inspectMedia(photos.readableFile(reference))
        }
    }

@Composable
internal fun pickerVideo(photos: LocalPhotos, ref: String): Boolean? = key(ref) {
    produceState<Boolean?>(null) {
        value = withContext(Dispatchers.IO) {
            if (ref.startsWith("content:")) photos.isVideoUri(ref)
            else inspectMedia(photos.readableFile(ref))?.kind == MediaKind.Video
        }
    }.value
}

internal fun LocalPhotos.isVideoUri(ref: String): Boolean {
    val uri = android.net.Uri.parse(ref)
    if (uri.authority == android.provider.MediaStore.AUTHORITY && uri.pathSegments.getOrNull(1) == "video") return true
    return runCatching { context.contentResolver.getType(uri)?.startsWith("video/") == true }.getOrDefault(false)
}

@Composable
internal fun PickerVideoPlayer(ref: String) {
    val context = LocalContext.current
    MediaPlayback(ref, MediaKind.Video, 0, false, null, null) {
        setDataSource(context, android.net.Uri.parse(ref))
    }
}

@Composable
internal fun DiaryPlayback(file: File, media: DiaryMedia, autoPlay:Boolean=media.kind != MediaKind.Audio,
                           sourceCurrent:(()->Boolean)?=null, onUnavailable:(()->Unit)?=null) {
    MediaPlayback(file,media.kind,media.duration,autoPlay,sourceCurrent,onUnavailable) {
        file.inputStream().use { setDataSource(it.fd, media.offset, media.length) }
    }
}

@Composable
private fun MediaPlayback(source: Any, kind: MediaKind, durationHint: Long, autoPlay: Boolean,
                          sourceCurrent: (() -> Boolean)?, onUnavailable: (() -> Unit)?,
                          load: MediaPlayer.() -> Unit) {
    val player = remember(source) { MediaPlayer() }
    var durationMs by remember(source) { mutableLongStateOf(durationHint) }
    var ready by remember(source) { mutableStateOf(false) }
    var playing by remember(source) { mutableStateOf(false) }
    var failed by remember(source) { mutableStateOf(false) }
    var position by remember(source) { mutableIntStateOf(0) }
    var aspect by remember(source) { mutableFloatStateOf(16f / 9f) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    fun unavailable() {
        failed = true
        ready = false
        playing = false
        onUnavailable?.invoke()
    }
    fun start() {
        // A prepared descriptor can still play an old file after replacement.
        if(sourceCurrent!=null) {
            if(!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))return
            if(!sourceCurrent()) { unavailable(); return }
        }
        runCatching { player.start(); playing = true }.onFailure { unavailable() }
    }
    DisposableEffect(player, lifecycle) {
        var automatic = autoPlay
        player.setOnPreparedListener {
            if (it.duration > 0) durationMs = it.duration.toLong()
            ready = true
            if (automatic && lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) start()
            else if (kind == MediaKind.Video) it.seekTo(0)
        }
        player.setOnVideoSizeChangedListener { _, w, h -> if (h > 0 && w > 0) aspect = w.toFloat() / h }
        player.setOnCompletionListener { playing = false; position = 0; it.seekTo(0) }
        player.setOnErrorListener { _, _, _ -> unavailable(); true }
        runCatching {
            player.load()
            player.prepareAsync()
        }.onFailure { unavailable() }
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP || (sourceCurrent!=null && event==Lifecycle.Event.ON_PAUSE)) {
                automatic = false
                if (playing) { runCatching { player.pause() }; playing = false }
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            player.setOnPreparedListener(null)
            player.setOnErrorListener(null)
            player.setOnCompletionListener(null)
            player.release()
        }
    }
    LaunchedEffect(player,playing) {
        while (playing) {
            if(sourceCurrent!=null && !withContext(Dispatchers.IO) { sourceCurrent() }) {
                runCatching { player.pause() }
                unavailable()
                break
            }
            position = player.currentPosition
            delay(200)
        }
    }
    Column(Modifier.fillMaxWidth()) {
        if (failed) { JournalEmptyState("暂时无法播放","这台设备无法读取此媒体格式。",JournalIcons.Audio); return@Column }
        if (kind != MediaKind.Audio) {
            AndroidView(factory = { context -> SurfaceView(context).apply {
                holder.addCallback(object : SurfaceHolder.Callback {
                    override fun surfaceCreated(holder: SurfaceHolder) { player.setDisplay(holder) }
                    override fun surfaceChanged(holder: SurfaceHolder, format: Int, w: Int, h: Int) = Unit
                    override fun surfaceDestroyed(holder: SurfaceHolder) { runCatching { player.setDisplay(null) } }
                })
            } }, modifier = Modifier.fillMaxWidth().heightIn(max = 350.dp).aspectRatio(aspect).background(Color.Black))
        }
        Row(Modifier.padding(horizontal=14.dp,vertical=10.dp),verticalAlignment = Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            FilledIconButton(enabled = ready, onClick = {
                if (playing) { player.pause(); playing = false } else start()
            },colors=IconButtonDefaults.filledIconButtonColors(containerColor=Ink,contentColor=CardPaper)) {JournalIcon(if(playing) JournalIcons.Pause else JournalIcons.Play,if(playing) "暂停" else "播放",Modifier.size(20.dp))}
            Slider(position.toFloat(), { position = it.toInt(); player.seekTo(position) },
                Modifier.weight(1f), enabled = ready, valueRange = 0f..durationMs.coerceAtLeast(1).toFloat())
            Text(mediaTime(durationMs), style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
internal fun RecordAudioDialog(dismiss: () -> Unit, insert: (File) -> Unit) {
    val cache = LocalContext.current.cacheDir
    val id = rememberSaveable { java.util.UUID.randomUUID().toString() }
    var expected by rememberSaveable(id) { mutableStateOf(false) }
    val take = remember(id) { EditorRecording(cache, id, expected) }
    val pending = take.active != null || take.ready
    SideEffect { if (pending) expected = true }
    RecordingSheet(take, dismiss, insert)
}

@Composable
internal fun RecordingSheet(take: EditorRecording, dismiss: () -> Unit, insert: (File) -> Unit) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var asking by rememberSaveable { mutableStateOf(false) }
    var insertAfterCheck by remember(take) { mutableStateOf(false) }
    var retry by remember(take) { mutableIntStateOf(0) }
    val currentInsert by rememberUpdatedState(insert)
    var denied by remember { mutableStateOf(false) }
    var requesting by remember { mutableStateOf(false) }
    var elapsed by rememberSaveable { mutableLongStateOf(0L) }
    val levels = remember { mutableStateListOf<Float>() }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        denied = !granted
        if (requesting && granted && lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) take.start()
        requesting = false
    }
    DisposableEffect(lifecycle, take) {
        take.attach()
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                insertAfterCheck = false
                if (event == Lifecycle.Event.ON_STOP) requesting = false
                take.stop()
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            requesting = false
            take.detach(recreating = activity?.isChangingConfigurations == true,
                stopped = !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED),
                finishing = activity?.isFinishing == true)
        }
    }
    val recorder = take.active
    LaunchedEffect(recorder) {
        val engine = recorder ?: return@LaunchedEffect
        levels.clear()
        val since = android.os.SystemClock.elapsedRealtime()
        while (take.active === engine) {
            elapsed = android.os.SystemClock.elapsedRealtime() - since
            if (levels.size == 41) levels.removeAt(0)
            val peak = try { engine.peak() } catch (_: RuntimeException) { take.stop(); break }
            levels.add(kotlin.math.sqrt((peak / 32767f).coerceIn(0f, 1f)))
            delay(100)
        }
    }
    LaunchedEffect(take, take.ready, retry) {
        if (!take.ready) {
            asking = false
            return@LaunchedEffect
        }
        take.inspect()
        if (insertAfterCheck) {
            insertAfterCheck = false
            if (!asking && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) take.confirm(currentInsert)
        }
    }
    val idle = recorder == null && !take.ready
    fun discard() {
        requesting = false
        insertAfterCheck = false
        asking = false
        if (take.discard()) dismiss()
    }
    JournalFormSheet("录音", { if (take.active == null && !take.ready) discard() },
        showCloseButton = idle, canDismiss = idle, actions = {
        if (!idle) ConfirmAction(if (take.ready) "插入录音" else "结束并插入",
            enabled = !asking && (recorder != null || take.audio != null)) {
            if (take.active != null) {
                take.stop()
                insertAfterCheck = take.ready
            } else take.confirm(insert)
        }
    }) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (take.ready) {
                val audio = take.audio
                if (!asking && audio != null) {
                    DiaryPlayback(take.file, audio)
                } else {
                    Text(mediaTime(audio?.duration ?: elapsed), Modifier.padding(vertical = 14.dp),
                        style = MaterialTheme.typography.headlineMedium)
                }
            } else {
                Text(mediaTime(if (idle) 0 else elapsed), style = MaterialTheme.typography.headlineMedium)
                Canvas(Modifier.widthIn(max = 310.dp).fillMaxWidth().height(40.dp)) {
                    val step = size.width / 41
                    repeat(41) { index ->
                        val level = levels.getOrNull(index - (41 - levels.size)) ?: 0f
                        val half = maxOf(1.dp.toPx(), level * size.height * .45f)
                        val x = (index + .5f) * step
                        drawLine(if (idle) Hairline else Ink, Offset(x, center.y-half),
                            Offset(x, center.y+half), 2.dp.toPx(), StrokeCap.Round)
                    }
                }
                FilledIconButton(enabled = !requesting, onClick = {
                    if (!idle) take.stop()
                    else {
                        denied = false
                        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) take.start()
                        else { requesting = true; permission.launch(Manifest.permission.RECORD_AUDIO) }
                    }
                }, modifier = Modifier.size(54.dp), shape = CircleShape,
                    colors = IconButtonDefaults.filledIconButtonColors(containerColor = Ink, contentColor = CardPaper)) {
                    if (idle) JournalIcon(JournalIcons.Microphone, "开始录音")
                    else Box(Modifier.size(18.dp).background(CardPaper, RoundedCornerShape(4.dp))
                        .semantics { contentDescription = "停止录音" })
                }
            }
            val error = if (denied) "允许使用麦克风后即可录音" else take.error
            if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            if (!idle) Row(verticalAlignment = Alignment.CenterVertically) {
                if (take.ready && take.audio == null && take.error.isNotEmpty()) {
                    TextButton({ retry++ }) { Text("重新检查") }
                }
                TextButton({ insertAfterCheck = false; take.stop(); asking = take.ready }) { Text("放弃录音") }
            }
        }
    }
    if (asking && take.ready) JournalPrompt({ asking = false }, title = { Text("放弃这段录音？") },
        confirmButton = { TextButton({ discard() }) {
            Text("放弃录音", color = MaterialTheme.colorScheme.error)
        } }, dismissButton = { TextButton({ asking = false }) { Text("保留录音") } })
}
