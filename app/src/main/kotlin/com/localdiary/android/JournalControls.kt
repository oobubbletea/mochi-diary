package com.localdiary.android

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp

@Composable
internal fun JournalToggle(checked:Boolean,onCheckedChange:((Boolean)->Unit)?,enabled:Boolean=true) {
    Switch(checked,onCheckedChange,enabled=enabled,colors=SwitchDefaults.colors(
        checkedTrackColor=DateAccent,checkedThumbColor=CardPaper,checkedBorderColor=DateAccent,
        uncheckedTrackColor=QuietSurface,uncheckedThumbColor=SecondaryInk.copy(alpha=.75f),
        uncheckedBorderColor=Hairline))
}

@Composable
internal fun SendAction(label: String, enabled: Boolean, locating: Boolean = false, onClick: () -> Unit) {
    IconButton(enabled = enabled, onClick = onClick) {
        Box(Modifier.size(32.dp).background(if (enabled) Ink else QuietSurface, CircleShape),
            contentAlignment = Alignment.Center) {
            if (locating) CircularProgressIndicator(Modifier.size(16.dp).semantics { contentDescription = "定位中" },
                color = SecondaryInk, strokeWidth = 2.dp)
            else JournalIcon(JournalIcons.Send, label, Modifier.size(18.dp),
                tint = if (enabled) CardPaper else SecondaryInk.copy(alpha = 0.55f))
        }
    }
}

@Composable
internal fun JournalSearch(query: String, onChange: (String) -> Unit, hint: String, horizontalPadding: androidx.compose.ui.unit.Dp = 18.dp,
                           autoFocus: Boolean = true, onSearch:(()->Unit)?=null) {
    val focus = remember { FocusRequester() }
    Row(Modifier.fillMaxWidth().padding(horizontal=horizontalPadding).background(QuietSurface,RoundedCornerShape(18.dp))
        .heightIn(min=48.dp).padding(start=14.dp,end=4.dp),verticalAlignment=Alignment.CenterVertically) {
        JournalIcon(JournalIcons.Search,null,Modifier.size(18.dp),tint=SecondaryInk)
        Spacer(Modifier.width(9.dp))
        RecordInput(query,onChange,hint,Modifier.weight(1f).focusRequester(focus).padding(vertical=10.dp),maxLines=1,onSearch=onSearch)
        if (query.isNotEmpty()) IconButton({ onChange(""); focus.requestFocus() }) {
            JournalIcon(JournalIcons.Close,"清空搜索",Modifier.size(16.dp))
        }
    }
    LaunchedEffect(autoFocus) { if (autoFocus) focus.requestFocus() }
}

@Composable
internal fun <T> JournalSegments(options: List<T>, current: T?, label: (T) -> String, modifier: Modifier = Modifier,
                                 enabled: Boolean = true, onChoice: (T) -> Unit) {
    JournalSwitch(options,current,modifier.fillMaxWidth(),enabled,onChoice) { option, selected ->
        Text(label(option),color=if (selected) DateAccent else SecondaryInk,style=MaterialTheme.typography.labelLarge,
            fontWeight=if (selected) androidx.compose.ui.text.font.FontWeight.SemiBold else null,
            textAlign=androidx.compose.ui.text.style.TextAlign.Center)
    }
}

@Composable
internal fun <T> JournalSwitch(options:List<T>,current:T?,modifier:Modifier,enabled:Boolean,
    onChoice:(T)->Unit, compact:Boolean=false, square:Boolean=false, content:@Composable (T,Boolean)->Unit) {
    val height=if (compact) 36.dp else 42.dp
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides height) {
        Row(modifier.clip(CircleShape).background(QuietSurface).selectableGroup()
            .padding(if (compact) 2.dp else 3.dp),horizontalArrangement=Arrangement.spacedBy(2.dp)) {
            options.forEach { option ->
                val selected = current == option
                Surface(selected=selected,onClick={onChoice(option)},enabled=enabled,shape=CircleShape,
                    color=if(selected) CardPaper else Color.Transparent,
                    shadowElevation=if(selected) 1.dp else 0.dp,
                    modifier=if (square) Modifier.size(height) else Modifier.weight(1f).heightIn(min=height)) {
                    Box(contentAlignment=Alignment.Center) { content(option,selected) }
                }
            }
        }
    }
}

@Composable
internal fun SettingsGroup(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement=Arrangement.spacedBy(6.dp)) {
        Text(title,Modifier.padding(start=4.dp),style=MaterialTheme.typography.labelLarge,color=SecondaryInk)
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(CardPaper),content=content)
    }
}

@Composable
internal fun SettingRow(title: String, detail: String = "", enabled: Boolean = true,
                        horizontalPadding: Dp = 16.dp, @androidx.annotation.DrawableRes icon: Int? = null, symbol: androidx.compose.ui.graphics.vector.ImageVector? = null, click: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(enabled=enabled,role=Role.Button,onClick=click)
        .heightIn(min=52.dp).padding(horizontal=horizontalPadding,vertical=8.dp),verticalAlignment=Alignment.CenterVertically) {
        if (symbol != null) {
            JournalIcon(symbol,null,Modifier.size(20.dp),tint=SecondaryInk)
            Spacer(Modifier.width(14.dp))
        }
        if (icon != null) {
            androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(icon), null, Modifier.size(28.dp))
            Spacer(Modifier.width(10.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title,style=MaterialTheme.typography.bodyLarge,color=if(enabled) Ink else SecondaryInk)
            if(detail.isNotEmpty()) Text(detail,style=MaterialTheme.typography.bodySmall,color=SecondaryInk)
        }
        JournalIcon(JournalIcons.Chevron,null,Modifier.size(16.dp).rotate(-90f),tint=SecondaryInk)
    }
}

@Composable
internal fun RecordCounts(values: List<Pair<String,Int>>) {
    if (values.size == 4) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val wrap = maxWidth < 248.dp * androidx.compose.ui.platform.LocalDensity.current.fontScale
            Column {
                values.chunked(if (wrap) 2 else 4).forEach { RecordCountRow(it) }
            }
        }
    } else RecordCountRow(values)
}

@Composable
private fun RecordCountRow(values: List<Pair<String,Int>>) {
    Row(Modifier.fillMaxWidth().padding(vertical=6.dp), horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        for ((label,value) in values) Column(Modifier.weight(1f)) {
            Text(value.toString(),style=MaterialTheme.typography.headlineSmall,color=Ink)
            Text(label,style=MaterialTheme.typography.bodySmall,color=SecondaryInk,maxLines=1,overflow=TextOverflow.Ellipsis)
        }
    }
}

