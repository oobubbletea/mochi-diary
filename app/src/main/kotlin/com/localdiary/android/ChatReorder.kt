package com.localdiary.android

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import kotlin.math.roundToInt

@Composable
internal fun ChatLineActions(ready:Boolean, first:Boolean, last:Boolean,
                             insert:(Boolean)->Unit, move:(Int)->Unit) {
    var menu by remember { mutableStateOf(false) }
    Box {
        IconButton({menu=true}, enabled=ready, modifier=Modifier.size(44.dp)) {
            JournalIcon(JournalIcons.Plus,"插入一句",Modifier.size(20.dp))
        }
        JournalActionMenu(menu,{menu=false}) {
            JournalMenuOption("在上方插入",icon=JournalIcons.InsertBefore) { menu=false;insert(false) }
            JournalMenuOption("在下方插入",icon=JournalIcons.InsertAfter) { menu=false;insert(true) }
        }
    }
    IconButton({move(-1)}, enabled=ready && !first, modifier=Modifier.size(44.dp)) {
        JournalIcon(JournalIcons.Send,"上移一句",Modifier.size(18.dp))
    }
    IconButton({move(1)}, enabled=ready && !last, modifier=Modifier.size(44.dp)) {
        JournalIcon(JournalIcons.Send,"下移一句",Modifier.size(18.dp).rotate(180f))
    }
}

// Keep the gesture on the viewport. The source row can leave composition during
// edge scrolling. Commit exactly once on release, and never on cancellation.
@Composable
internal fun ReorderTranscript(edit:ConversationSession,list:LazyListState,ready:Boolean,
                               labels:Map<String,String>,content:@Composable (Int)->Unit) {
    val messages = edit.lines.value
    val haptics=LocalHapticFeedback.current
    val enabled=ready && messages.size>1 && edit.removed==null
    var source by remember(edit) { mutableIntStateOf(-1) }
    var finger by remember(edit) { mutableFloatStateOf(0f) }
    var marker by remember(edit) { mutableFloatStateOf(0f) }
    val gesture=if(!enabled)Modifier else Modifier.pointerInput(edit,list,messages) {
        val edge=minOf(46.dp.toPx(),size.height/4f)
        val step=12.dp.toPx()
        coroutineScope {
            var scroll:Job?=null
            var destination=-1
            fun locate() {
                val info=list.layoutInfo
                val rows=info.visibleItemsInfo
                if(rows.isEmpty())return
                val y=finger+info.viewportStartOffset
                val below=rows.firstOrNull { y < it.offset+it.size/2f }
                val gap=below?.index ?: (rows.last().index+1)
                destination=if(gap>source)gap-1 else gap
                val half=info.mainAxisItemSpacing/2f
                marker=(below?.let { it.offset-half } ?: rows.last().let{it.offset+it.size+half})-info.viewportStartOffset
            }
            fun end(commit:Boolean) {
                scroll?.cancel()
                val from=source
                source=-1
                if(commit && from>=0 && edit.removed==null && edit.lines.value===messages) {
                    edit.moveLine(from,destination)
                }
            }
            awaitEachGesture {
                val down=awaitFirstDown(requireUnconsumed=false)
                val info=list.layoutInfo
                val y=down.position.y+info.viewportStartOffset
                val row=info.visibleItemsInfo.firstOrNull { y>=it.offset && y<it.offset+it.size }
                    ?: return@awaitEachGesture
                if(row.index==edit.editing.value || row.index !in messages.indices)return@awaitEachGesture
                val held=awaitLongPressOrCancellation(down.id) ?: return@awaitEachGesture
                source=row.index
                finger=held.position.y
                locate()
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                var commit=false
                var moved=false
                try {
                    scroll=launch {
                        while(isActive) {
                            delay(24)
                            if(!moved)continue
                            val height=list.layoutInfo.viewportSize.height
                            val speed=when {
                                finger<edge -> (finger-edge)/edge
                                finger>height-edge -> (finger-height+edge)/edge
                                else -> 0f
                            }
                            if(speed!=0f && list.scrollBy(step*speed.coerceIn(-1f,1f))!=0f)locate()
                        }
                    }
                    // Once held, take the first move before the scrollable child
                    // can claim it. Ordinary swipes still scroll the transcript.
                    while(true) {
                        val event=awaitPointerEvent(PointerEventPass.Initial)
                        val change=event.changes.singleOrNull() ?: break
                        if(change.id!=down.id || change.isConsumed)break
                        change.consume()
                        finger=change.position.y
                        if(kotlin.math.abs(finger-down.position.y)>viewConfiguration.touchSlop)moved=true
                        locate()
                        if(!change.pressed) {
                            commit=moved
                            break
                        }
                    }
                } finally { end(commit) }
            }
        }
    }
    Box(Modifier.fillMaxSize().clipToBounds().then(gesture)) {
        content(source)
        val line=messages.getOrNull(source)
        if(line!=null) {
            val shape=RoundedCornerShape(14.dp)
            val color=if(line.mine) Color(0xFFDFEAD9) else Color(0xFFEEEAE4)
            Box(Modifier.padding(horizontal=10.dp).fillMaxWidth()
                .offset { IntOffset(0, (marker-1.dp.toPx()).roundToInt()) }
                .height(2.dp).background(DateAccent,shape))
            Text(line.displaySpeaker(labels)+"："+line.text,
                Modifier.align(if(line.mine)Alignment.TopEnd else Alignment.TopStart)
                    .offset { IntOffset(0,(finger-52.dp.toPx()).roundToInt().coerceAtLeast(0)) }
                    .padding(horizontal=10.dp).widthIn(max=270.dp)
                    .shadow(5.dp,shape).background(color).padding(horizontal=13.dp,vertical=9.dp),
                maxLines=1,overflow=TextOverflow.Ellipsis,color=Ink,fontFamily=journalSerif,
                style=MaterialTheme.typography.bodyMedium)
        }
    }
}
