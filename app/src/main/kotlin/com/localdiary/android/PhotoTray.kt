package com.localdiary.android

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.localdiary.android.data.LocalPhotos

@OptIn(ExperimentalFoundationApi::class)
@Composable internal fun PhotoTray(photos:LocalPhotos, tray:List<String>, placed:List<String>,
    open:Boolean, enabled:Boolean, toggle:()->Unit, add:()->Unit, insert:(String)->Unit, remove:(String)->Unit, locate:(String)->Unit,
    dense:Boolean=false, insertAll:(()->Unit)?=null, layoutOptions:(()->Unit)?=null,
    videos: Set<String> = emptySet(), repairs: DraftRepairs? = null) {
    val used = remember(placed) { placed.toSet() }
    var preview by rememberSaveable { mutableStateOf<String?>(null) }
    val missing = remember(repairs?.slots) { repairs?.slots.orEmpty().map { it.ref }.toSet() }
    fun activate(ref: String) {
        when {
            ref in missing -> repairs?.open(ref)?.invoke()
            ref in used -> locate(ref)
            else -> insert(ref)
        }
    }
    val left = tray.count { it !in used }
    val status=if(left==0)"已全部插入" else if(videos.isEmpty())"待插入 $left 张" else "待插入 $left 项"
    Row(Modifier.fillMaxWidth().padding(horizontal=10.dp,vertical=3.dp).clip(personalCard)
        .background(Paper).padding(4.dp),verticalAlignment=Alignment.CenterVertically) {
        if(open){
            Column(Modifier.widthIn(min=48.dp,max=72.dp).heightIn(min=52.dp).clip(personalCard)
                .clickable(role=Role.Button,onClickLabel="收起照片托盘",onClick=toggle)
                .semantics{stateDescription=status;contentDescription="收起照片托盘"},horizontalAlignment=Alignment.CenterHorizontally,
                verticalArrangement=Arrangement.Center) {
                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                    JournalIcon(JournalIcons.Stack,null,Modifier.size(16.dp))
                    Text("$left",Modifier.clearAndSetSemantics{},style=MaterialTheme.typography.labelMedium,maxLines=1)
                }
                JournalIcon(JournalIcons.Chevron,null,Modifier.size(16.dp),tint=SecondaryInk)
            }
            Spacer(Modifier.width(4.dp))
            // Choose a useful starting point on reopen, without scrolling underneath a tap.
            val state=rememberLazyListState(initialFirstVisibleItemIndex=tray.indexOfFirst{it !in used}.coerceAtLeast(0))
            LazyRow(Modifier.weight(1f),state=state,horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                itemsIndexed(tray,key={_,ref->ref}) { i,ref ->
                    val done=ref in used
                    val title=if(ref in missing) "托盘项目 ${i+1}，缺失"
                        else (if(ref in videos)"托盘视频 " else "托盘照片 ") + (i+1) + if(done)"，已插入" else ""
                    Box(Modifier.size(52.dp).clip(RoundedCornerShape(12.dp))
                        .semantics { contentDescription=title }
                        .combinedClickable(enabled=enabled,role=Role.Button,
                            onClickLabel=when(ref){ in missing -> "重新选择"; in used -> "定位到正文"; else -> "插入光标处" },
                            onClick={ activate(ref) },
                            onLongClickLabel="预览或移出托盘",onLongClick={preview=ref})) {
                        if(ref in missing) {
                            Box(Modifier.matchParentSize().background(ClayWash),contentAlignment=Alignment.Center) {
                                JournalIcon(JournalIcons.Folder,null,Modifier.size(22.dp))
                            }
                            return@Box
                        }
                        PhotoThumbnail(photos,ref,Modifier.fillMaxSize())
                        if(ref in videos) VideoBadge()
                        if(done) Box(Modifier.matchParentSize().background(Ink.copy(alpha=.5f)),contentAlignment=Alignment.Center){
                            JournalIcon(JournalIcons.Check,null,Modifier.size(20.dp),tint=Color.White)
                        }
                    }
                }
            }
        } else {
            BoxWithConstraints(Modifier.weight(1f).clip(personalCard)
                .clickable(role=Role.Button,onClickLabel="展开照片托盘",onClick=toggle)) {
                val stacked=maxWidth<(64+120*LocalDensity.current.fontScale).dp
                Row(Modifier.fillMaxWidth().heightIn(min=48.dp).padding(horizontal=8.dp),
                    verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    JournalIcon(JournalIcons.Stack,null,Modifier.size(18.dp))
                    if (dense && stacked) {
                        Text("$left", Modifier.weight(1f).clearAndSetSemantics {
                            contentDescription="照片托盘"
                            stateDescription=status
                        }, style=MaterialTheme.typography.labelMedium,maxLines=1)
                    } else if(stacked)Column(Modifier.weight(1f)){
                        Text("照片托盘",style=MaterialTheme.typography.labelMedium)
                        Text(status,style=MaterialTheme.typography.labelSmall,color=SecondaryInk)
                    } else {
                        Text("照片托盘",style=MaterialTheme.typography.labelMedium)
                        Text(status,Modifier.weight(1f),style=MaterialTheme.typography.bodySmall,color=SecondaryInk)
                    }
                    JournalIcon(JournalIcons.Chevron,null,Modifier.size(16.dp),tint=SecondaryInk)
                }
            }
        }
        if (open && left>0 && insertAll!=null) {
            Spacer(Modifier.width(4.dp))
            Row(Modifier.clip(CircleShape).background(CardPaper),verticalAlignment=Alignment.CenterVertically) {
                Box(Modifier.width(72.dp).height(44.dp).clickable(enabled=enabled,role=Role.Button,onClick=insertAll),
                    contentAlignment=Alignment.Center) {
                    androidx.compose.foundation.text.BasicText("全部插入",Modifier.padding(horizontal=6.dp),maxLines=1,
                        style=MaterialTheme.typography.labelLarge.copy(color=Ink),
                        autoSize=androidx.compose.foundation.text.TextAutoSize.StepBased(
                            minFontSize=9.sp,maxFontSize=14.sp))
                }
                if(left>1 && layoutOptions!=null) {
                    Box(Modifier.width(1.dp).height(14.dp).background(QuietSurface))
                    IconButton(layoutOptions,Modifier.size(38.dp,44.dp),enabled=enabled) {
                        JournalIcon(JournalIcons.Chevron,"插入排版与顺序",Modifier.size(16.dp))
                    }
                }
            }
        } else IconButton(add,enabled=enabled) {JournalIcon(JournalIcons.Plus,"往托盘添加照片",Modifier.size(19.dp))}
    }
    // The viewer belongs to the whole tray, even when the original tile scrolls off screen.
    preview?.let { start ->
        if (start !in tray) {
            LaunchedEffect(start) { preview=null }
            return@let
        }
        CompositionLocalProvider(LocalShortcuts provides null) {
            PhotoViewer(photos,start,tray,allowCompare=false,previewActions={ ref, settled ->
                val available = enabled && settled && ref in tray
                val (label,icon) = when (ref) {
                    in missing -> "重新选择" to JournalIcons.Folder
                    in used -> "定位到正文" to JournalIcons.Forward
                    else -> "插入光标处" to JournalIcons.Plus
                }
                fun finish(action: (String) -> Unit) {
                    if (!available || preview != start) return
                    preview=null
                    action(ref)
                }
                FlowRow(Modifier.fillMaxWidth().padding(horizontal=16.dp,vertical=12.dp),
                    horizontalArrangement=Arrangement.spacedBy(12.dp,Alignment.CenterHorizontally),
                    verticalArrangement=Arrangement.spacedBy(6.dp)) {
                    TextButton({ finish(remove) },enabled=available,modifier=Modifier.heightIn(min=48.dp),
                        colors=ButtonDefaults.textButtonColors(contentColor=SecondaryInk)) {
                        JournalIcon(JournalIcons.Unlink,null,Modifier.size(18.dp))
                        Spacer(Modifier.width(7.dp))
                        Text("移出托盘")
                    }
                    Button({ finish(::activate) },enabled=available && (ref !in missing || repairs?.enabled==true),
                        modifier=Modifier.heightIn(min=48.dp),shape=CircleShape,
                        colors=ButtonDefaults.buttonColors(containerColor=Ink,contentColor=CardPaper)) {
                        JournalIcon(icon,null,Modifier.size(18.dp))
                        Spacer(Modifier.width(7.dp))
                        Text(label)
                    }
                }
            }) { preview=null }
        }
    }
}
