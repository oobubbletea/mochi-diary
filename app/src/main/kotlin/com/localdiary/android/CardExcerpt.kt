package com.localdiary.android

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp

internal fun RevisitRecord.cardExcerpt()=diary?.markdown?.cardProse() ?: excerpt

// The long-text store can fall back to its baseline after process loss.
// An unconfirmed original must never replace a hand-edited, shorter excerpt.
internal fun LongTextState.cardField()=if(unavailable)TextFieldValue() else field

internal fun TextFieldValue.cardSelection()=text.substring(selection.min,selection.max).trim()

@Composable internal fun ShareWordsField(words:String,modifier:Modifier=Modifier,enabled:Boolean=true,change:(String)->Unit) {
    BoxWithConstraints(modifier.fillMaxWidth().padding(horizontal=16.dp,vertical=3.dp)){
        @Composable fun label() { Text("遮住文字",style=MaterialTheme.typography.bodyMedium) }
        @Composable fun input(bounds:Modifier) {
            RecordInput(words,change,"人名、地址等，用逗号隔开",bounds.padding(vertical=12.dp),
                enabled=enabled,maxLines=3)
        }
        if(maxWidth<220.dp*LocalDensity.current.fontScale) {
            Column(Modifier.padding(top=10.dp)) { label();input(Modifier.fillMaxWidth()) }
        } else Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
            label()
            input(Modifier.weight(1f))
        }
    }
}

@Composable internal fun CardExcerpt(state:LongTextState,original:String,changed:Boolean,
    enabled:Boolean,maskInput:LongTextState,accept:()->Unit) {
    val field=state.cardField()
    val selection=field.cardSelection()
    val focus=LocalFocusManager.current
    fun replace(text:String){
        focus.clearFocus()
        state.field=TextFieldValue(text)
        state.acknowledge()
        accept()
    }
    var picking by rememberSaveable { mutableStateOf(false) }
    if(picking && field.text.isNotBlank() && !state.unavailable){
        ExcerptPicker(field.text,emptyList(),{picking=false}) { ranges->
            replace(ranges.joinToString("\n"){field.text.substring(it)})
            picking=false
        }
    }
    FlowRow(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.Center){
        Text("摘录",Modifier.align(Alignment.CenterVertically).padding(end=8.dp),style=MaterialTheme.typography.titleSmall)
        if(field.text.isNotBlank() && !state.unavailable)
            TextButton({focus.clearFocus();picking=true},enabled=enabled){Text("选句选段")}
        if(original.isNotBlank() && field.text!=original)
            TextButton({replace(original)},enabled=enabled){Text(if(state.unavailable)"使用原文" else "恢复原文")}
        if(field.text.isNotEmpty() || state.unavailable)
            TextButton({replace("")},enabled=enabled){Text("清空")}
    }
    if(state.unavailable)QuietText("未恢复上次的摘录，请重新填写或清空。")
    else if(changed)Row(verticalAlignment=Alignment.CenterVertically){
        Box(Modifier.weight(1f)){QuietText("原文已更新，请核对摘录。")}
        TextButton(accept,enabled=enabled){Text("保留摘录")}
    }
    val hint="写一句，或只放照片和对话"
    BasicTextField(field,{next->
        if(next.text!=field.text){
            state.field=next
            state.acknowledge()
            accept()
        } else if(!state.unavailable)state.field=next
    },Modifier.fillMaxWidth().background(Paper,personalCard).padding(16.dp)
        .heightIn(min=116.dp).semantics{contentDescription=hint},
        enabled=enabled,maxLines=6,cursorBrush=SolidColor(Clay),
        textStyle=MaterialTheme.typography.bodyMedium.copy(color=Ink,fontFamily=journalSerif),
        decorationBox={input->
            Box {
                if(field.text.isEmpty())Text(hint,color=SecondaryInk,style=MaterialTheme.typography.bodyMedium)
                input()
            }
        })
    if(selection.isNotEmpty())FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,
        verticalArrangement=Arrangement.spacedBy(4.dp)){
        Text("已选 "+selection.codePointCount(0,selection.length)+" 字",Modifier.align(Alignment.CenterVertically),
            style=MaterialTheme.typography.bodySmall,color=SecondaryInk)
        FlowRow(horizontalArrangement=Arrangement.End) {
            val added=maskInput.value.addShareWord(selection)
            if(!maskInput.unavailable && added!=null) {
                TextButton({
                    maskInput.value=added
                    state.field=field.copy(selection=TextRange(field.selection.max))
                    focus.clearFocus()
                },enabled=enabled && added!=maskInput.value){Text(if(added==maskInput.value)"已遮住" else "遮住同词")}
            }
            Button({replace(selection)},enabled=enabled,
                colors=ButtonDefaults.buttonColors(containerColor=Ink,contentColor=CardPaper)){
                Text("只留选中")
            }
        }
    }
    if(maskInput.unavailable) Row(verticalAlignment=Alignment.CenterVertically) {
        Box(Modifier.weight(1f)){QuietText("遮住的字词未恢复，请重新核对。")}
        TextButton({maskInput.acknowledge()},enabled=enabled){Text("重新填写")}
    } else ShareWordsField(maskInput.value,Modifier.background(Paper,personalCard),enabled){maskInput.value=it}
}
