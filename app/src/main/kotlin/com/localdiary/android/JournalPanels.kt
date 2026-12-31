package com.localdiary.android

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import android.view.WindowManager
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable internal fun CenteredOptions(count:Int, columns:Int, modifier:Modifier=Modifier,
    gap:androidx.compose.ui.unit.Dp=6.dp, alignToColumns:Boolean=false, item:@Composable (Int)->Unit) {
    if(alignToColumns) {
        Column(modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(gap)) {
            for(first in 0 until count step columns) {
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(gap)) {
                    repeat(columns) { col ->
                        Box(Modifier.weight(1f),contentAlignment=Alignment.Center) {
                            if(first+col<count) item(first+col)
                        }
                    }
                }
            }
        }
        return
    }
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val cell=(maxWidth-gap*(columns-1))/columns
        Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(gap)) {
            for (first in 0 until count step columns) {
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(gap,Alignment.CenterHorizontally)) {
                    for(i in first until minOf(count,first+columns)) {
                        Box(Modifier.width(cell),contentAlignment=Alignment.Center) { item(i) }
                    }
                }
            }
        }
    }
}

// Reserve the same space on both sides even when the action count changes.
// The buttons vary with edit history and the date varies by month, locale and
// font scale. Reserve the full line at the smallest allowed size before layout.
@Composable internal fun diaryDateWidth(date:java.time.LocalDate):Int {
    val measurer=androidx.compose.ui.text.rememberTextMeasurer()
    val style=MaterialTheme.typography.titleLarge.copy(fontSize=13.sp)
    return measurer.measure(date.format(fullDateFormat),style=style,maxLines=1,softWrap=false).size.width+1
}

@Composable internal fun CenteredBar(modifier:Modifier=Modifier,
    leading:@Composable RowScope.()->Unit, trailing:@Composable RowScope.()->Unit,
    shortTitle:Boolean=false,minimumTitleWidthPx:Int=0,measureTitleText:Boolean=false,
    title:@Composable ()->Unit) {
    androidx.compose.ui.layout.Layout(modifier=modifier.fillMaxWidth(),content={
        Row(verticalAlignment=Alignment.CenterVertically,content=leading)
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp),content=trailing)
        Box(contentAlignment=Alignment.Center) { title() }
    }) { children, constraints ->
        val width=constraints.maxWidth
        val loose=constraints.copy(minWidth=0,minHeight=0)
        val start=children[0].measure(loose)
        val end=children[1].measure(loose.copy(maxWidth=(width-start.width).coerceAtLeast(0)))
        val room=width-2*maxOf(start.width,end.width)
        // Measure plain headings only. Editors and custom controls need their own minimum.
        val needed=if(measureTitleText) children[2].maxIntrinsicWidth(loose.maxHeight)+16.dp.roundToPx()
            else (if(shortTitle) (76*fontScale).dp else 108.dp).roundToPx()
        val stack=room<maxOf(minimumTitleWidthPx,needed)
        val center=children[2].measure(loose.copy(maxWidth=if(stack) width else room))
        val controls=maxOf(start.height,end.height)
        val height=(if(stack) controls+center.height else maxOf(controls,center.height)).coerceIn(constraints.minHeight,constraints.maxHeight)
        val row=if(stack) controls else height
        layout(width,height) {
            start.placeRelative(0,(row-start.height)/2)
            end.placeRelative(width-end.width,(row-end.height)/2)
            center.placeRelative((width-center.width)/2,if(stack) controls else (height-center.height)/2)
        }
    }
}

@Composable internal fun BarTitle(title:String) {
    Text(title,style=MaterialTheme.typography.titleMedium,textAlign=androidx.compose.ui.text.style.TextAlign.Center,
        maxLines=2,overflow=TextOverflow.Ellipsis)
}

@Composable internal fun PanelHeading(title:String,back:()->Unit,enabled:Boolean=true,actions:@Composable RowScope.()->Unit={}) {
    CenteredBar(Modifier.padding(horizontal=12.dp,vertical=8.dp),leading={
        RaisedIconAction(back,enabled){JournalIcon(JournalIcons.Back,"返回",Modifier.size(21.dp))}
    },trailing=actions,measureTitleText=true) {
        BarTitle(title)
    }
}

@Composable internal fun PanelPage(title:String,back:()->Unit,enabled:Boolean=true,actions:@Composable RowScope.()->Unit={},
    content:@Composable ColumnScope.()->Unit){
    JournalFullScreen(back,enabled,Paper) {
        PanelHeading(title,back,enabled,actions)
        Column(Modifier.fillMaxWidth().weight(1f).padding(horizontal=16.dp),content=content)
    }
}

@Composable internal fun PanelCard(modifier:Modifier=Modifier,content:@Composable ColumnScope.()->Unit){
    Column(modifier.fillMaxWidth().clip(personalCard).background(CardPaper),content=content)
}

@Composable internal fun PanelSection(title:String, note:String=""){
    Row(Modifier.fillMaxWidth().padding(start=18.dp,end=18.dp,top=16.dp,bottom=8.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
        Text(title,style=MaterialTheme.typography.titleSmall)
        if(note.isNotBlank())Text(note,Modifier.weight(1f),style=MaterialTheme.typography.bodySmall,
            color=SecondaryInk,textAlign=androidx.compose.ui.text.style.TextAlign.End)
    }
}

@Composable internal fun PanelRule(start:Int=18){
    HorizontalDivider(Modifier.padding(start=start.dp,end=if(start==0)0.dp else 18.dp),color=Hairline.copy(alpha=.55f),thickness=.65.dp)
}

@Composable internal fun PanelOption(title:String,note:String,icon:ImageVector,enabled:Boolean=true,
    trailing:(@Composable ()->Unit)?=null,action:(()->Unit)?=null){
    Row(Modifier.fillMaxWidth().then(if(action!=null)Modifier.clickable(enabled=enabled,role=Role.Button,onClick=action) else Modifier)
        .heightIn(min=60.dp).padding(horizontal=16.dp,vertical=13.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(13.dp)){
        Box(Modifier.size(36.dp).background(Paper,CircleShape),contentAlignment=Alignment.Center){
            JournalIcon(icon,null,Modifier.size(19.dp),tint=if(enabled)Ink else SecondaryInk)
        }
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(2.dp)){
            Text(title,style=MaterialTheme.typography.bodyLarge,color=if(enabled)Ink else SecondaryInk)
            if(note.isNotBlank())QuietText(note)
        }
        if(trailing!=null)trailing()
        else if(action!=null)JournalIcon(JournalIcons.Chevron,null,Modifier.size(17.dp).rotate(-90f),tint=SecondaryInk)
    }
}

@Composable internal fun PanelButton(label:String,icon:ImageVector,enabled:Boolean=true,onClick:()->Unit) {
    Button(onClick,modifier=Modifier.fillMaxWidth().heightIn(min=48.dp),enabled=enabled,
        colors=ButtonDefaults.buttonColors(containerColor=Ink,contentColor=CardPaper),shape=CircleShape) {
        JournalIcon(icon,null,Modifier.size(19.dp))
        Spacer(Modifier.width(9.dp))
        Text(label,style=MaterialTheme.typography.titleSmall)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun JournalBottomSheet(
    close: () -> Unit, canDismiss: Boolean = true, containerColor: androidx.compose.ui.graphics.Color = CardPaper,
    content: @Composable ColumnScope.() -> Unit
) {
    val allowed = rememberUpdatedState(canDismiss)
    val dismissible = { if (allowed.value) close() }
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true,
        confirmValueChange = { it != SheetValue.Hidden || allowed.value })
    ModalBottomSheet(onDismissRequest = dismissible, sheetState = state, containerColor = containerColor,
        dragHandle = null) {
        JournalSheetHandle(canDismiss, dismissible)
        content()
    }
}

@Composable
internal fun ColumnScope.JournalSheetHandle(enabled: Boolean, close: () -> Unit) {
    // All of our bottom sheets already draw a scrim. On top of a full-screen
    // viewer a second, platform dim layer used to hide the content being edited.
    val window = (LocalView.current.parent as? DialogWindowProvider)?.window
    SideEffect {
        if (window != null && window.attributes.flags and WindowManager.LayoutParams.FLAG_DIM_BEHIND != 0)
            window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
    }
    // Place the grip inside the sheet so mouse hover cannot add a platform
    // tooltip over a second dialog. Retain drag, tap and accessibility dismissal.
    val action = if (!enabled) Modifier else Modifier
        .clickable(interactionSource=null,indication=null,role=Role.Button,onClick=close)
        .semantics { contentDescription="收起面板"; dismiss { close(); true } }
    Box(Modifier.align(Alignment.CenterHorizontally).size(64.dp,32.dp).then(action),
        contentAlignment=Alignment.Center) {
        Box(Modifier.size(36.dp,4.dp).background(SecondaryInk.copy(alpha=.32f),CircleShape))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun PanelSheet(title:String,dismiss:()->Unit,actions:@Composable RowScope.()->Unit={},
    canDismiss:Boolean=true,
    content:@Composable ColumnScope.()->Unit) {
    JournalBottomSheet(dismiss,canDismiss=canDismiss,containerColor=Paper){
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start=16.dp,end=16.dp,bottom=20.dp),
            verticalArrangement=Arrangement.spacedBy(12.dp)){
            Row(Modifier.fillMaxWidth().heightIn(min=44.dp).padding(start=6.dp),verticalAlignment=Alignment.CenterVertically){
                Text(title,Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
                actions()
            }
            content()
        }
    }
}

