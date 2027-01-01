package com.localdiary.android

import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.localdiary.android.data.LocalPhotos
import kotlinx.coroutines.isActive
import kotlin.math.roundToInt

internal fun List<String>.moving(from:Int,to:Int):ArrayList<String> =
    ArrayList(this).apply { if(from in indices && to in indices && from!=to)add(to,removeAt(from)) }

@Composable
internal fun PhotoOrder(selected:List<String>,photos:LocalPhotos,cache:LruCache<String,Bitmap>,
                        compact:Boolean,openPreview:(()->Unit)?=null,includeVideos:Boolean=false,change:(ArrayList<String>)->Unit){
    if (selected.isEmpty()) return
    var preview by rememberSaveable { mutableStateOf(false) }
    if (preview) {
        PhotoViewer(photos, selected.first(), selected, allowCompare = false) { preview = false }
    }
    val state=rememberLazyListState()
    var held by remember { mutableStateOf<String?>(null) }
    var dragging by remember { mutableStateOf(false) }
    var finger by remember {mutableFloatStateOf(0f)}
    var grab by remember {mutableFloatStateOf(0f)}
    val order by rememberUpdatedState(selected)
    val update by rememberUpdatedState(change)
    val haptics = LocalHapticFeedback.current
    val edge=with(LocalDensity.current){32.dp.toPx()}
    val oneRow = compact || selected.size == 1
    val size=if (oneRow) 48.dp else 60.dp
    val tile=with(LocalDensity.current){size.roundToPx()}
    val step=tile+with(LocalDensity.current){8.dp.roundToPx()}
    // Resolve destinations in content coordinates so dragging across a scrolling edge stays continuous.
    fun position()=state.firstVisibleItemIndex*step+state.firstVisibleItemScrollOffset+finger-grab
    fun move(){
        val from=order.indexOf(held?:return)
        if (from < 0) return
        val to=(position()/step).roundToInt().coerceIn(0,order.lastIndex)
        if(from!=to) {
            // Keep the viewport fixed when its first visible photo is the one
            // being moved. LazyRow would otherwise follow its old key.
            state.requestScrollToItem(state.firstVisibleItemIndex,state.firstVisibleItemScrollOffset)
            update(order.moving(from,to))
        }
    }
    // Only follow newly added photos. Removing one or rotating keeps the user's place.
    var priorCount by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(selected.size) {
        val grew = selected.size > priorCount
        priorCount = selected.size
        val last=state.layoutInfo.visibleItemsInfo.lastOrNull()
        if(grew && held==null && (last==null || last.index!=selected.lastIndex ||
                last.offset+last.size>state.layoutInfo.viewportEndOffset))
            state.animateScrollToItem(selected.lastIndex)
    }
    LaunchedEffect(held,dragging){
        if(held==null || !dragging)return@LaunchedEffect
        var lastFrame=withFrameNanos { it }
        while(isActive) {
            val frame=withFrameNanos { it }
            val elapsed=((frame-lastFrame)/1_000_000_000f).coerceIn(0f,.05f)
            lastFrame=frame
            val limit=state.layoutInfo.viewportSize.width
            val delta=when {
                finger<edge -> finger-edge
                finger>limit-edge -> finger-limit+edge
                else -> 0f
            }
            if(delta!=0f)state.scrollBy(delta.coerceIn(-edge,edge)*12f*elapsed)
            move()
        }
    }
    Column(Modifier.fillMaxWidth().background(CardPaper).padding(horizontal=12.dp)){
        if (!oneRow) Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            val hint = if (LocalDensity.current.fontScale > 1.25f) "" else "  ·  长按拖动排序"
            val unit = if (includeVideos) "项" else "张"
            Text("已选 ${selected.size} $unit$hint", Modifier.weight(1f).padding(start=4.dp), color=SecondaryInk,
                style=MaterialTheme.typography.bodySmall)
            IconButton(openPreview ?: {preview=true}) { JournalIcon(JournalIcons.Preview,"预览",Modifier.size(22.dp)) }
        }
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
        LazyRow(state=state,modifier=Modifier.weight(1f).height(size+14.dp).pointerInput(state,step){
            awaitEachGesture {
                val down=awaitFirstDown(requireUnconsumed=false,pass=PointerEventPass.Initial)
                val tileInfo=state.layoutInfo.visibleItemsInfo.firstOrNull{
                    down.position.x>=it.offset && down.position.x<it.offset+it.size
                }?:return@awaitEachGesture
                // Watch the initial pass. A clickable thumbnail can consume its
                // own press, but only a release, swipe or second finger should
                // cancel a long hold. Taps and ordinary scrolling pass through.
                val cancelled=withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                    while(true) {
                        val changes=awaitPointerEvent(PointerEventPass.Initial).changes
                        val touch=changes.singleOrNull() ?: break
                        if(touch.id!=down.id || !touch.pressed) break
                        val distance=touch.position-down.position
                        if(distance.getDistance()>viewConfiguration.touchSlop) {
                            // A vertical slip on the thumbnail shouldn't fall through
                            // to its remove action. Leave horizontal swipes to the row.
                            if(kotlin.math.abs(distance.y)>kotlin.math.abs(distance.x))touch.consume()
                            break
                        }
                    }
                    true
                }
                if(cancelled==true)return@awaitEachGesture
                val current=state.layoutInfo.visibleItemsInfo.firstOrNull { it.key==tileInfo.key }
                    ?:return@awaitEachGesture
                if(down.position.x<current.offset || down.position.x>=current.offset+current.size)
                    return@awaitEachGesture
                grab=down.position.x-current.offset
                finger=down.position.x
                held=tileInfo.key as String
                try {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    while(true) {
                        val event=awaitPointerEvent(PointerEventPass.Initial)
                        val change=event.changes.firstOrNull{it.id==down.id}?:break
                        change.consume()
                        // Picking up a photo near either end must not make the
                        // strip scroll until the user starts moving it sideways.
                        if (!dragging && kotlin.math.abs(change.position.x-down.position.x)>viewConfiguration.touchSlop)
                            dragging=true
                        if (dragging) finger=change.position.x
                        if(!change.pressed) {
                            if(dragging) move()
                            break
                        }
                    }
                } finally {dragging=false;held=null}
            }
        },verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
            itemsIndexed(selected,key={_,uri->uri}){index,uri->
                val active=held==uri
                val video=includeVideos && pickerVideo(photos,uri)==true
                val positionLabel=if(video) "第${index+1}项，视频" else "第${index+1}张照片"
                Box(Modifier.size(size).zIndex(if(active)1f else 0f).graphicsLayer {
                    if(active){
                        translationX=position()-index*step
                        scaleX=1.08f;scaleY=1.08f
                    }else {translationX=0f;scaleX=1f;scaleY=1f}
                }.clip(RoundedCornerShape(12.dp)).background(QuietSurface).clickable(onClickLabel=if(video)"移除视频" else "移除照片"){change(ArrayList(selected-uri))}.semantics {
                    contentDescription=if(active) "正在移动$positionLabel" else positionLabel
                    customActions=buildList {
                        if(index>0)add(CustomAccessibilityAction("前移"){change(selected.moving(index,index-1));true})
                        if(index<selected.lastIndex)add(CustomAccessibilityAction("后移"){change(selected.moving(index,index+1));true})
                    }
                }){
                    albumBitmap(uri,photos,cache)?.let{Image(it.asImageBitmap(),null,Modifier.fillMaxSize(),contentScale=ContentScale.Crop)}
                    if (video) VideoBadge()
                    Box(Modifier.padding(4.dp).defaultMinSize(19.dp,19.dp).background(Ink.copy(alpha=.8f),CircleShape)
                        .padding(horizontal=4.dp),contentAlignment=Alignment.Center){
                        Text((index+1).toString(),style=MaterialTheme.typography.labelSmall,color=CardPaper,maxLines=1)
                    }
                }
            }
        }
        if (oneRow) IconButton(openPreview ?: {preview=true}) { JournalIcon(JournalIcons.Preview,"预览",Modifier.size(22.dp)) }
        }
    }
}

