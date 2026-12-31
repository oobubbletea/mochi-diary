package com.localdiary.android

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray

// Positions count only editable prose, in UTF-16 units like TextFieldValue.
// Photos, gallery delimiters, quoted records and conversations have zero width here.
internal fun List<DiaryPiece>.proseStarts():Map<DiaryPiece.Prose,Int> = buildMap {
    var offset=0
    for(piece in this@proseStarts) if(piece is DiaryPiece.Prose){
        put(piece,offset)
        offset+=piece.end-piece.start
    }
}
internal const val Strong=1
internal const val Slanted=2
internal const val Underlined=4
internal const val Marked=8
private val hues=listOf(0x32363a,0x975055,0x94632e,0x367065,0x3f6589,0x775995)
private val hueNames=listOf("默认","莓红","琥珀","松绿","雾蓝","藤紫")
internal data class InkRun(val from:Int,val until:Int,val bits:Int) {
    val hue get()=bits shr 4
    val argb get()=0xff000000.toInt() or hues[hue]
    fun span()=SpanStyle(
        color=if(hue==0)Color.Unspecified else Color(0xff000000L+hues[hue]),
        fontWeight=if(bits and Strong!=0)FontWeight.Bold else null,
        fontStyle=if(bits and Slanted!=0)FontStyle.Italic else null,
        textDecoration=if(bits and Underlined!=0)TextDecoration.Underline else null,
        background=if(bits and Marked!=0)Color(0xffffebad) else Color.Unspecified)
    fun css()=buildString {
        if(hue!=0)append("color:#"+hues[hue].toString(16)+";")
        if(bits and Strong!=0)append("font-weight:bold;")
        if(bits and Slanted!=0)append("font-style:italic;")
        if(bits and Underlined!=0)append("text-decoration:underline;")
        if(bits and Marked!=0)append("background:#ffebad;")
    }
}
internal fun String.inkRuns():List<InkRun> {
    if(isEmpty())return emptyList()
    return runCatching{
        val rows=JSONArray(this)
        var end=0
        List(rows.length()){i->
            val item=rows.getJSONArray(i)
            val run=InkRun(item.getInt(0),item.getInt(1),item.getInt(2))
            require(run.from>=end && run.until>run.from && run.bits>0 && run.hue in hues.indices)
            end=run.until
            run
        }
    }.getOrDefault(emptyList())
}

internal fun List<InkRun>.encoded():String {
    val clean=mutableListOf<InkRun>()
    for(run in sortedBy{it.from}){
        if(run.from>=run.until || run.bits==0)continue
        val last=clean.lastOrNull()
        if(last!=null && last.until==run.from && last.bits==run.bits)
            clean[clean.lastIndex]=last.copy(until=run.until)
        else clean.add(run)
    }
    return if(clean.isEmpty())"" else clean.joinToString(",","[","]"){"[${it.from},${it.until},${it.bits}]"}
}
internal fun List<InkRun>.bitsAt(at:Int)=firstOrNull{at>=it.from && at<it.until}?.bits ?: 0

internal fun List<InkRun>.clipInk(start:Int,end:Int)=mapNotNull{
    val a=maxOf(start,it.from)
    val b=minOf(end,it.until)
    if(b>a)InkRun(a-start,b-start,it.bits) else null
}

internal fun List<InkRun>.applyInk(range:TextRange,action:Int):String {
    val a=range.min
    val b=range.max
    val middle=clipInk(a,b)
    val unset=action in 1..8 && middle.sumOf{it.until-it.from}==b-a && middle.all{it.bits and action!=0}
    fun transform(bits:Int)=when {
        action==0->0
        action>=16->(bits and 15) or (action-16)
        unset->bits and action.inv()
        else->bits or action
    }
    return buildList<InkRun>{
        for(r in this@applyInk){
            if(r.from<a)add(r.copy(until=minOf(a,r.until)))
            if(r.until>b)add(r.copy(from=maxOf(b,r.from)))
        }
        var last=a
        for(r in middle){
            add(InkRun(last,a+r.from,transform(0)))
            add(InkRun(a+r.from,a+r.until,transform(r.bits)))
            last=a+r.until
        }
        add(InkRun(last,b,transform(0)))
    }.encoded()
}

internal fun List<InkRun>.editInk(start:Int,old:String,next:String,typing:Int?,selection:TextRange?):String {
    if(isEmpty() && typing==null)return ""
    // A caret in repeated characters disambiguates otherwise identical prefix/suffix edits.
    val local=selection?.takeIf{it.min>=start && it.max<=start+old.length}
    val prefix=old.commonPrefixWith(next).length
    val left=minOf(prefix,local?.min?.minus(start) ?: prefix)
    val right=old.substring(left).commonSuffixWith(next.substring(left)).length
    val begin=start+left
    val end=start+old.length-right
    val delta=next.length-old.length
    val inherit=typing ?: bitsAt(if(end>begin || left==0)begin else begin-1)
    return buildList<InkRun>{
        for(r in this@editInk){
            if(r.from<begin)add(r.copy(until=minOf(r.until,begin)))
            if(r.until>end)add(r.copy(from=maxOf(r.from,end)+delta,until=r.until+delta))
        }
        add(InkRun(begin,end+delta,inherit))
    }.encoded()
}
internal fun AnnotatedString.inked(runs:List<InkRun>)=if(runs.isEmpty())this else buildAnnotatedString {
    append(this@inked)
    for(r in runs)if(r.until<=length)addStyle(r.span(),r.from,r.until)
}

// Use the saved version's own prose offsets, even for a photo splitting a
// sentence into two runs. A formatting-only change must be visible in history.
internal fun DiaryPhotoLayout.styledProse(piece: DiaryPiece.Prose, base: Int,
                                         ink: List<InkRun>, match: String? = null): AnnotatedString {
    val body = runs[piece.run].substring(piece.start, piece.end)
    val text = if (match.isNullOrEmpty()) AnnotatedString(body) else highlightMatches(body, listOf(match))
    return text.inked(ink.clipInk(base, base + body.length))
}

@Composable internal fun FormatRibbon(bits:Int,apply:(Int)->Unit,close:()->Unit) {
    var colors by rememberSaveable{mutableStateOf(false)}
    Row(Modifier.fillMaxWidth().padding(horizontal=12.dp,vertical=4.dp).clip(CircleShape).background(QuietSurface)
        .padding(horizontal=5.dp,vertical=3.dp),verticalAlignment=Alignment.CenterVertically) {
        @Composable fun Round(label:String,on:Boolean=false,click:()->Unit,content:@Composable ()->Unit){
            Box(Modifier.weight(1f).heightIn(min=40.dp).clip(CircleShape)
                .background(if(on)CardPaper else Color.Transparent).clickable(onClick=click)
                .semantics{contentDescription=label;selected=on},contentAlignment=Alignment.Center){content()}
        }
        if(colors) {
            hues.forEachIndexed{i,hue->
                Round(hueNames[i],bits shr 4==i,{apply(16+i*16);colors=false}){
                    Box(Modifier.size(19.dp).background(Color(0xff000000L+hue),CircleShape),contentAlignment=Alignment.Center){
                        if(bits shr 4==i)JournalIcon(JournalIcons.Check,null,Modifier.size(13.dp),tint=Color.White)
                    }
                }
            }
        } else {
            Round("加粗",bits and Strong!=0,{apply(Strong)}){Text("B",fontWeight=FontWeight.Bold,fontSize=18.sp)}
            Round("斜体",bits and Slanted!=0,{apply(Slanted)}){Text("I",fontStyle=FontStyle.Italic,fontFamily=FontFamily.Serif,fontSize=19.sp)}
            Round("下划线",bits and Underlined!=0,{apply(Underlined)}){Text("U",textDecoration=TextDecoration.Underline,fontSize=17.sp)}
            Round("高亮",bits and Marked!=0,{apply(Marked)}){Text("ab",Modifier.background(Color(0xffffebad)),fontSize=15.sp)}
            Round("文字颜色",bits shr 4!=0,{colors=true}){
                Column(horizontalAlignment=Alignment.CenterHorizontally){
                    Text("A",fontSize=16.sp)
                    Spacer(Modifier.size(18.dp,3.dp).background(Color(0xff000000L+hues[bits shr 4]),CircleShape))
                }
            }
            Round("清除格式",click={apply(0)}){JournalIcon(JournalIcons.Reset,null,Modifier.size(18.dp))}
        }
        Round(if(colors)"返回格式" else "收起格式",click={if(colors)colors=false else close()}){
            JournalIcon(if(colors)JournalIcons.Back else JournalIcons.Close,null,Modifier.size(17.dp))
        }
    }
}
