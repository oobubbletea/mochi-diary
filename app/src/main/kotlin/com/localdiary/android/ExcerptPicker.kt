package com.localdiary.android

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.triStateToggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.unit.dp

private const val lineEnds="\r\n\u2028\u2029"
private const val sentenceEnds="。！？!?…"
private const val closingMarks="”’」』】）》）\"')]}»"

// Keep offsets in the original String. Two identical sentences may have
// different formatting, and selecting one must never select both.
internal fun String.excerptUnits(sentences:Boolean):List<IntRange> {
    val units=mutableListOf<IntRange>()
    var start=0
    var inUrl=false
    fun finish(end:Int) {
        while(start<end && this[start].isWhitespace())start++
        var limit=end
        while(limit>start && this[limit-1].isWhitespace())limit--
        if(start<limit)units.add(start until limit)
        start=end
    }
    var i=0
    while(i<length) {
        val c=this[i++]
        if(c.isWhitespace())inUrl=false
        else if(sentences && ((c==':' && startsWith("//",i)) ||
            ((c=='w'||c=='W') && startsWith("www.",i-1,true))))inUrl=true
        if(c in lineEnds) {
            finish(i)
            continue
        }
        if(!sentences || (c !in sentenceEnds && c!='.'))continue
        // Keep decimal points, domains, initials and URL queries together.
        if(c=='.' && i<length && (this[i] in 'a'..'z' || this[i] in 'A'..'Z' || this[i].isDigit()))continue
        if((c=='?' || c=='!') && inUrl && i<length && !this[i].isWhitespace())continue
        while(i<length && (this[i] in sentenceEnds || this[i]=='.'))i++
        while(i<length && this[i] in closingMarks)i++
        finish(i)
        inUrl=false
    }
    finish(length)
    return units
}

// Selected spans are independent of the current grouping. Changing from
// sentences to paragraphs should not add the rest of a private paragraph.
private fun String.joinSelections(spans:List<IntRange>):List<IntRange> = buildList {
    for(span in spans.sortedBy { it.first }) {
        if(span.isEmpty() || span.first<0 || span.last>=length)continue
        val previous=lastOrNull()
        if(previous!=null && (previous.last+1 until span.first).all {
                this@joinSelections[it].isWhitespace() && this@joinSelections[it] !in lineEnds
            }) this[lastIndex]=previous.first..maxOf(previous.last,span.last)
        else add(span)
    }
}

private fun String.removeSelection(spans:List<IntRange>,unit:IntRange):List<IntRange> = buildList {
    for(span in spans) {
        if(span.last<unit.first || span.first>unit.last) {
            add(span)
            continue
        }
        var end=unit.first-1
        while(end>=span.first && this@removeSelection[end].isWhitespace())end--
        if(end>=span.first)add(span.first..end)
        var start=unit.last+1
        while(start<=span.last && this@removeSelection[start].isWhitespace())start++
        if(start<=span.last)add(start..span.last)
    }
}

private val selectionSaver=Saver<List<IntRange>,IntArray>(
    save={ ranges->
        // Only offsets in saved state, never a copy of the diary.
        if(ranges.size>4096)IntArray(0) else IntArray(ranges.size*2) { i->
            if(i%2==0)ranges[i/2].first else ranges[i/2].last
        }
    },
    restore={ saved->List(saved.size/2){ saved[2*it]..saved[2*it+1] } }
)

@Composable
internal fun ExcerptPicker(text:String,initial:List<IntRange>,close:()->Unit,apply:(List<IntRange>)->Unit) {
    key(remember(text){versionOf(text)}) {
        var selected by rememberSaveable(stateSaver=selectionSaver){ mutableStateOf(text.joinSelections(initial)) }
        var sentences by rememberSaveable { mutableStateOf(true) }
        val lines=remember(text){ text.excerptUnits(true) }
        val paragraphs=remember(text){ text.excerptUnits(false) }
        val units=if(sentences)lines else paragraphs
        val list=rememberLazyListState()
        JournalPage("选择摘录",close,actions={
            ConfirmAction("使用摘录",selected.isNotEmpty()){apply(selected)}
        }) {
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,
                horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                JournalSegments(listOf(true,false),sentences,{if(it)"按句" else "按段"},Modifier.weight(1f)) { next->
                    if(next!=sentences) {
                        val anchor=units.getOrNull(list.firstVisibleItemIndex)?.first ?: 0
                        val target=if(next)lines else paragraphs
                        list.requestScrollToItem(target.indexOfFirst{it.last>=anchor}.coerceAtLeast(0))
                        sentences=next
                    }
                }
                TextButton({selected=emptyList()},enabled=selected.isNotEmpty()){Text("清空")}
            }
            LazyColumn(Modifier.fillMaxWidth().weight(1f),state=list,
                verticalArrangement=Arrangement.spacedBy(4.dp),contentPadding=PaddingValues(bottom=16.dp)) {
                items(units,key={it.first}) { unit->
                    val overlaps=remember(selected,unit){selected.filter{it.last>=unit.first && it.first<=unit.last}}
                    val state=when {
                        overlaps.isEmpty()->ToggleableState.Off
                        overlaps.first().first<=unit.first && overlaps.first().last>=unit.last->ToggleableState.On
                        else->ToggleableState.Indeterminate
                    }
                    ExcerptLine(text,unit,overlaps,state) {
                        selected=if(state==ToggleableState.On)text.removeSelection(selected,unit)
                            else text.joinSelections(selected+listOf(unit))
                    }
                }
            }
        }
    }
}

@Composable
private fun ExcerptLine(text:String,unit:IntRange,overlaps:List<IntRange>,state:ToggleableState,toggle:()->Unit) {
    val partial=state==ToggleableState.Indeterminate
    val wash=DateWash
    val label=remember(text,unit,overlaps,partial,wash) {
        buildAnnotatedString {
            append(text.substring(unit))
            if(partial)for(span in overlaps)addStyle(SpanStyle(background=wash),
                maxOf(0,span.first-unit.first),minOf(length,span.last-unit.first+1))
        }
    }
    Row(Modifier.fillMaxWidth().clip(journalFieldShape)
        .background(if(state==ToggleableState.On)wash else CardPaper)
        .triStateToggleable(state,role=Role.Checkbox,onClick=toggle)
        .heightIn(min=54.dp).padding(horizontal=12.dp,vertical=14.dp),
        horizontalArrangement=Arrangement.spacedBy(14.dp)) {
        Text(label,Modifier.weight(1f),style=MaterialTheme.typography.bodyLarge.copy(fontFamily=journalSerif))
        if(partial)Box(Modifier.size(24.dp).background(wash,CircleShape),contentAlignment=Alignment.Center) {
            Box(Modifier.size(12.dp,2.dp).background(DateAccent,CircleShape))
        } else JournalSelectionMark(state==ToggleableState.On)
    }
}
