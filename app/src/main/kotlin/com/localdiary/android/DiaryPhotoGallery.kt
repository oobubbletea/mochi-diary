package com.localdiary.android

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.vector.ImageVector
import com.localdiary.android.data.LocalPhotos

@Composable
internal fun PhotoLayoutPicker(count:Int,close:()->Unit,choose:(Boolean)->Unit) =
    BatchLayoutPicker(count,close){ horizontal, _ -> choose(horizontal) }

@Composable
internal fun BatchLayoutPicker(count: Int, close: () -> Unit, photosOnly: Boolean=true, onLayout: (Boolean,Boolean) -> Unit) {
    JournalFormSheet(if (photosOnly) batchLayoutTitle(count,journalWindowSize().width) else "插入 $count 项",close,actions={}) {
        BatchLayoutChoices(photosOnly,onLayout)
    }
}

@Composable internal fun batchLayoutTitle(count:Int,width:Dp):String {
    val full="插入 $count 张照片"
    // JournalFormSheet centers the title between two 40 dp slots, with 22 dp outer insets.
    val room=with(LocalDensity.current){ (width-124.dp).roundToPx() }
    val measured=rememberTextMeasurer().measure(full,style=MaterialTheme.typography.titleMedium)
    return if(measured.size.width<=room)full else "$count 张照片"
}

@Composable internal fun BatchLayoutChoices(photosOnly:Boolean,onLayout:(Boolean,Boolean)->Unit) {
    var byTime by androidx.compose.runtime.saveable.rememberSaveable {mutableStateOf(false)}
    BoxWithConstraints(Modifier.fillMaxWidth()){
        val compact=maxWidth<(114+110*LocalDensity.current.fontScale).dp
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
            verticalArrangement=Arrangement.spacedBy(12.dp)) {
            JournalSegments(listOf(false,true),byTime,{if(it)"按拍摄时间" else "按选择顺序"}) { byTime=it }
            if(byTime) Text(if(compact)"从早到晚，没有时间的放最后" else "从早到晚，没有拍摄时间的排在最后",
                style=MaterialTheme.typography.bodySmall,color=SecondaryInk)
            LayoutOption(JournalIcons.ListView, "上下铺开") { onLayout(false,byTime) }
            if(photosOnly) LayoutOption(JournalIcons.Photo, "左右滑动") { onLayout(true,byTime) }
        }
    }
}

@Composable
private fun LayoutOption(icon: ImageVector, label: String, choose: () -> Unit) {
    JournalChoiceRow(label,icon=icon,onClick=choose)
}

@Composable
internal fun DiaryPhotoGallery(group: DiaryPiece.Gallery, photos: LocalPhotos, onView: (String) -> Unit,
    unfold: (() -> Unit)? = null, move: (() -> Unit)? = null, enabled: Boolean = true, fresh:Boolean=false, initialRef:String?=null,
    voices:Map<String,String> = emptyMap(),recordVoice:((String)->Unit)?=null,removeVoice:((String)->Unit)?=null,
    crop:((String)->Unit)?=null, reveal:String?=null, located:()->Unit={}) {
    if (group.refs.isEmpty()) return
    val pager = key(group.key, initialRef) {
        rememberPagerState(initialPage=group.refs.indexOf(initialRef).coerceAtLeast(0)) { group.refs.size }
    }
    if (reveal != null) LaunchedEffect(reveal, group.refs) {
        val page = group.refs.indexOf(reveal)
        if (page >= 0) pager.scrollToPage(page)
    }
    val current = group.refs.getOrNull(pager.currentPage)
    var menu by remember(group.key, current, enabled) { mutableStateOf(false) }
    val openOptions: (() -> Unit)? = if (enabled && unfold != null && move != null) {
        { menu = true }
    } else null
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        HorizontalPager(pager, modifier = Modifier.fillMaxWidth(), key = { it.toString()+"/"+group.refs[it] }) { i ->
            val ref = group.refs[i]
            DiaryPhotoNote(ref, photos, enabled, onView = { onView(ref) },fresh=fresh && i==0,voice=voices[ref],
                onGroupOptions = openOptions?.takeIf { i == pager.currentPage },
                located=if (ref==reveal && i==pager.currentPage) located else null)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("${pager.currentPage + 1} / ${group.refs.size}", style = MaterialTheme.typography.labelMedium, color = SecondaryInk)
            if (unfold != null && move != null) {
                Box {
                    IconButton({ menu = true }, enabled = enabled) {
                        JournalIcon(JournalIcons.More, "照片组排版", Modifier.size(18.dp))
                    }
                    JournalActionMenu(menu, { menu = false }) {
                        if (current == null) return@JournalActionMenu
                        if(crop!=null) JournalMenuOption("裁剪照片",icon=JournalIcons.Crop){menu=false;crop(current)}
                        if(recordVoice!=null) JournalMenuOption(if(current in voices)"重新录音" else "给照片录音",icon=JournalIcons.Microphone){ menu=false;recordVoice(current) }
                        if(current in voices && removeVoice!=null)
                            JournalMenuOption("移除录音",destructive=true,icon=JournalIcons.Trash){menu=false;removeVoice(current)}
                        JournalMenuOption("上下铺开", icon=JournalIcons.Unfold) { menu = false; unfold() }
                        JournalMenuOption("移到光标处", icon=JournalIcons.MoveToCursor) { menu = false; move() }
                    }
                }
            }
        }
    }
}
