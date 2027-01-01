package com.localdiary.android

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.localdiary.android.data.LocalPhotos
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlin.math.min

// Only follow an explicitly identified diary. The same image may be silent in
// another diary, and editors and past versions own their own (even empty) map.
@Composable
private fun savedPhotoVoice(photos: LocalPhotos, origin: PhotoOrigin): String? {
    if (!origin.key.startsWith("diary/") || origin.ref.isPendingPhoto()) return null
    val db = LocalAnnualDatabase.current ?: (photos.context.applicationContext as DiaryApplication).database
    return key(db, origin) {
        val voice = remember {
            db.diaries().watchActive(origin.key.substringAfter('/'))
                .map { entry -> entry?.photoVoices()?.get(origin.ref) }
                .catch { emit(null) }
                .flowOn(Dispatchers.Default)
        }
        voice.collectAsState(initial = null).value
    }
}

@Composable
internal fun PhotoViewer(photos: LocalPhotos, reference: String, group: List<String> = listOf(reference),
                         onViewDay: (() -> Unit)? = null, onSource: ((String)->Unit)?=null, allowCompare:Boolean=true, voices:Map<String,String>? = null,
                         onCrop:((String)->Unit)?=null, startOnBack:Boolean=false,sourceKey:String?=null,showSource:Boolean=false,
                         ownerOf:((String)->String?)?=null,resolveSource:(suspend (String)->PhotoOrigin?)?=null,
                         repairs: DraftRepairs? = null, album:ViewerPages?=null, compareOwner:String?=null,
                         pickerControl: (@Composable (String) -> Unit)? = null,
                         pickerFooter: (@Composable (String?) -> Unit)? = null, pickerAvailable: ((String)->Boolean)? = null,
                         previewActions: (@Composable (ref: String, settled: Boolean) -> Unit)? = null,
                         onClose: () -> Unit) {
    val refs = album?.refs ?: remember(group, reference, voices) {
        val recordings = voices.orEmpty().values
        if (reference in group && reference !in recordings) group.filterNot { it in recordings } else listOf(reference)
    }
    val pager = album?.pager ?: key(reference,sourceKey) {
        rememberPagerState(initialPage = refs.indexOf(reference), pageCount = { refs.size })
    }
    var zoomedPage by remember(pager) { mutableIntStateOf(-1) }
    var comparing by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<ComparisonStart?>(null) }
    var reverse by key(reference,sourceKey) {
        androidx.compose.runtime.saveable.rememberSaveable{mutableStateOf(reference.takeIf{startOnBack})}
    }
    // An unlinked photo no longer belongs to this album. Let an open postcard
    // editor finish its save/discard flow before returning to the gallery.
    if(album?.missing==true && reverse==null) {
        LaunchedEffect(Unit) { onClose() }
        return
    }
    val leave=remember{mutableStateOf<(() -> Unit)?>(null)}
    val turn by androidx.compose.animation.core.animateFloatAsState(if(reverse==null)0f else 180f,
        androidx.compose.animation.core.tween(430),label="翻转照片")
    val showing=if(turn>90f) reverse ?: refs.getOrNull(pager.currentPage) else null
    val editor=if(showing==null) null else key(reference,showing,sourceKey) {
        rememberPostcardEditor(showing,sourceKey,ownerOf)
    }
    Dialog(onDismissRequest = {
        if(reverse!=null) leave.value?.invoke() else if(turn==0f)onClose()
    }, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        JournalDialogBars()
        Box(Modifier.fillMaxSize().background(Paper).graphicsLayer {
            cameraDistance=14*density
            rotationY=if(turn>90f)turn-180f else turn
        }){
        if(editor!=null) {
            key(editor.ref,sourceKey) {
                PostcardBack(photos,editor,{zoomedPage=-1;reverse=null},leave,resolveSource)
            }
        } else Column(Modifier.fillMaxSize().background(CardPaper).safeDrawingPadding()) {
            val current=refs.getOrNull(pager.currentPage)
            val shortcuts=LocalShortcuts.current
            val jump=LocalOpenPhotoSource.current
            // A photo reused in two records belongs to the open gallery's source.
            // The final bookmark write checks that it is still attached to that record.
            val origin=if(current==null)null
                else if(resolveSource!=null)key(current){
                    produceState<PhotoOrigin?>(null){value=resolveSource(current)}.value
                } else {
                    val key=if(ownerOf!=null)ownerOf(current) else sourceKey ?: shortcuts?.photoOwners?.value?.get(current)
                    key?.let{PhotoOrigin(it,current)}
                }
            val go:((String)->Unit)?=onSource ?: if(showSource && origin!=null && jump!=null)({_->
                onClose()
                jump(origin.key.substringAfter('/'),origin.key.startsWith("diary/"),origin.ref)
            }) else null
            CenteredBar(Modifier.heightIn(min=52.dp).padding(horizontal=8.dp),shortTitle=true,leading={
                if (pickerControl != null) IconButton(onClose) { JournalIcon(JournalIcons.Close, stringResource(R.string.close)) }
                else if(go!=null && current!=null) TextButton({go(current)}){Text("查看原记录")}
                else if (onViewDay != null) IconButton(onViewDay) { JournalIcon(JournalIcons.Calendar,"查看当天",Modifier.size(20.dp)) }
            },trailing={
                if(shortcuts!=null && origin!=null && onCrop==null)IconButton(rememberBookmark(origin.key,origin.ref)){
                    JournalIcon(JournalIcons.Bookmark,"收藏当前内容",Modifier.size(20.dp))
                }
                if (pickerControl == null) IconButton(onClose) { JournalIcon(JournalIcons.Close, stringResource(R.string.close)) }
                else if (current != null) pickerControl(current)
            }) {
                if (refs.size > 1) Text("${pager.currentPage + 1} / ${refs.size}",
                    style = MaterialTheme.typography.labelMedium, color = SecondaryInk)
            }
            key(pager) {
            HorizontalPager(pager, Modifier.fillMaxWidth().weight(1f), userScrollEnabled = zoomedPage != pager.currentPage,
                key=if(album==null)null else { index -> album.source.photos.getOrNull(index)?.key ?: index }) { index ->
                val ref = (if(album==null)refs.getOrNull(index) else album.source.photos.getOrNull(index)?.ref)
                    ?: return@HorizontalPager
                if (pickerAvailable?.invoke(ref)==false) {
                    // Stop playback and discard the cached bitmap if access was
                    // revoked while the viewer was open. Let a zoomed user page away.
                    LaunchedEffect(index) { if(zoomedPage==index) zoomedPage=-1 }
                    Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center) { QuietText("此项已无法访问") }
                    return@HorizontalPager
                }
                if (ref.startsWith("content:") && pickerControl != null) {
                    when (pickerVideo(photos, ref)) {
                        null -> return@HorizontalPager
                        true -> {
                            if (index == pager.currentPage) PickerVideoPlayer(ref)
                            return@HorizontalPager
                        }
                        false -> Unit
                    }
                }
                val media by rememberDiaryMedia(photos, ref)
                val image by produceState<Pair<Boolean, Bitmap?>>(false to null, photos, ref) {
                    value = true to photos.decode(ref, 2560)
                }
                var playMotion by remember(ref) { mutableStateOf(false) }
                val clip = media
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    when {
                        clip != null && (clip.kind != MediaKind.Motion || playMotion) && index == pager.currentPage ->
                            DiaryPlayback(photos.readableFile(ref), clip,
                                autoPlay = playMotion || (previewActions == null && clip.kind != MediaKind.Audio))
                        image.second != null -> ZoomablePhoto(image.second!!,if(allowCompare) ({reverse=ref}) else null) { zoomed ->
                            zoomedPage = if (zoomed) index else -1
                        }
                        image.first && clip == null -> {
                            val repair = repairs?.open(ref)
                            if (previewActions != null) JournalEmptyState("附件暂不可用","",JournalIcons.Search)
                            else if (repair == null) EmptyMessage("图片暂不可用")
                            else TextButton(repair) {
                                JournalIcon(JournalIcons.Folder, null, Modifier.size(19.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("重新选择")
                            }
                        }
                    }
                    if (clip?.kind == MediaKind.Motion && !playMotion) TextButton(onClick = {
                        zoomedPage = -1
                        playMotion = true
                    }, modifier = Modifier.align(Alignment.BottomCenter).padding(12.dp)) { Text("播放动态照片") }
                }
            }
            }
            pickerFooter?.invoke(current)
            if (current != null && previewActions != null) {
                previewActions(current, !pager.isScrollInProgress && pager.currentPage == pager.settledPage)
            }
            val comparable by key(current,allowCompare) {
                produceState(false) {
                    value=allowCompare && current!=null && kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        runCatching { photos.isImage(current) }.getOrDefault(false)
                    }
                }
            }
            val sound = when {
                current == null -> null
                voices != null -> voices[current]
                origin != null && (sourceKey != null || ownerOf != null || resolveSource != null) ->
                    savedPhotoVoice(photos, origin)
                else -> null
            }
            if (sound != null) key(current,origin,sound) { PhotoSound(photos,sound) }
            if(comparable) Row(Modifier.align(Alignment.CenterHorizontally),verticalAlignment=Alignment.CenterVertically,
                horizontalArrangement=Arrangement.spacedBy(if(onCrop!=null) 2.dp else 16.dp)) {
                if(go!=null && onViewDay!=null)IconButton(onViewDay){JournalIcon(JournalIcons.Calendar,"查看当天",Modifier.size(20.dp))}
                if(onCrop!=null && current!=null) IconButton({onCrop(current)}) {JournalIcon(JournalIcons.Crop,"裁剪照片",Modifier.size(21.dp))}
                TextButton({reverse=current}) {
                    JournalIcon(JournalIcons.Pencil,null,Modifier.size(18.dp))
                    Spacer(Modifier.width(7.dp))
                    Text("翻到背面")
                }
                TextButton({
                    if(current!=null)comparing=when {
                        compareOwner!=null -> ComparisonStart(current,compareOwner)
                        (repairs!=null || onCrop!=null) && current.isPendingPhoto() ->
                            ComparisonStart(current,"editing")
                        origin!=null -> ComparisonStart(origin.ref,origin.key)
                        else -> ComparisonStart(current,null)
                    }
                },enabled=current!=null && ((resolveSource==null && ownerOf==null) || origin!=null)) {
                    JournalIcon(JournalIcons.Photo,null,Modifier.size(18.dp))
                    Spacer(Modifier.width(7.dp))
                    Text("今昔对比")
                }
            }
        }
        }
    }
    comparing?.let { start ->
        if(start.owner=="editing" && start.ref !in refs) LaunchedEffect(start){comparing=null}
        else {
            val owners=album?.byRef?.mapValues { it.value.source } ?: when {
                ownerOf!=null -> refs.mapNotNull { ref->ownerOf(ref)?.let { ref to it } }.toMap()
                sourceKey!=null && compareOwner==null -> refs.associateWith { sourceKey }
                else -> emptyMap()
            }
            PhotoCompare(photos,start,refs,owners) { comparing=null }
        }
    }
}

private data class PhotoRecording(val file:java.io.File, val stamp:PhotoFileStamp, val audio:DiaryMedia)

@Composable internal fun PhotoSound(photos:LocalPhotos,ref:String,autoPlay:Boolean=false){
    val lifecycle=androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    var foreground by remember(lifecycle) {
        mutableStateOf(lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED))
    }
    var attempt by remember { mutableIntStateOf(0) }
    // Returning to the same ref after a switch is a new session, not another
    // explicit "听照片" gesture. Retries and foreground returns stay paused too.
    val session=remember(photos,ref,attempt,lifecycle) { Any() }
    val requested=remember { session.takeIf { autoPlay && foreground } }
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_PAUSE) {
        foreground=false
        attempt++
    }
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_RESUME) { foreground=true }
    if(!foreground)return
    key(session) {
        var failed by remember { mutableStateOf(false) }
        var recording by remember { mutableStateOf<PhotoRecording?>(null) }
        LaunchedEffect(Unit) {
            recording=kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching {
                    val file=photos.readableFile(ref)
                    val stamp=file.photoStamp()
                    val audio=inspectMedia(file) ?: return@runCatching null
                    if(audio.kind==MediaKind.Audio && photos.readableFile(ref).photoStamp()==stamp)
                        PhotoRecording(file,stamp,audio) else null
                }.getOrNull()
            }
            failed=recording==null
        }
        val sound=recording
        when {
            failed -> Row(Modifier.fillMaxWidth().padding(horizontal=16.dp),
                verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                Text("暂时无法播放这段录音",Modifier.weight(1f),style=MaterialTheme.typography.bodyMedium,color=SecondaryInk)
                TextButton({attempt++}) { Text("重新检查") }
            }
            sound==null -> LinearProgressIndicator()
            else -> DiaryPlayback(sound.file,sound.audio,autoPlay && requested===session,
                sourceCurrent={runCatching { photos.readableFile(ref).photoStamp()==sound.stamp }.getOrDefault(false)},
                onUnavailable={failed=true})
        }
    }
}

@Composable
internal fun ZoomablePhoto(bitmap: Bitmap, flip:(()->Unit)?=null, zoomChanged: (Boolean) -> Unit) {
    var scale by remember(bitmap) { mutableFloatStateOf(1f) }
    var offset by remember(bitmap) { mutableStateOf(Offset.Zero) }
    var area by remember { mutableStateOf(IntSize.Zero) }
    fun transform(next: Float, pan: Offset) {
        val fit = min(area.width.toFloat() / bitmap.width, area.height.toFloat() / bitmap.height)
        val limitX = ((bitmap.width * fit * next - area.width) / 2f).coerceAtLeast(0f)
        val limitY = ((bitmap.height * fit * next - area.height) / 2f).coerceAtLeast(0f)
        offset = Offset(pan.x.coerceIn(-limitX, limitX), pan.y.coerceIn(-limitY, limitY))
        scale = next
        zoomChanged(next > 1f)
    }
    val state = rememberTransformableState { zoom, pan, _ ->
        val next = (scale * zoom).coerceIn(1f, 5f)
        transform(next, offset * (next / scale) + pan)
    }
    Box(Modifier.fillMaxSize().clipToBounds().onSizeChanged { area = it }
        .pointerInput(bitmap) {
            detectTapGestures(onLongPress=flip?.let { action -> { _:Offset -> action() } },onDoubleTap = { point ->
                if (scale > 1f) transform(1f, Offset.Zero)
                else transform(2.5f, (Offset(size.width / 2f, size.height / 2f) - point) * 1.5f)
            })
        }.transformable(state = state, canPan = { scale > 1f })) {
        Image(bitmap.asImageBitmap(), "照片", Modifier.fillMaxSize().semantics { stateDescription = "缩放 " + (scale * 100).toInt() + "%" }.graphicsLayer {
            scaleX = scale
            scaleY = scale
            translationX = offset.x
            translationY = offset.y
        }, contentScale = ContentScale.Fit)
    }
}
