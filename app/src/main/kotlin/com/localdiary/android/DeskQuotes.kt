package com.localdiary.android

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.localdiary.android.data.*
import java.time.LocalDate

import android.content.Context
import android.graphics.Canvas
import android.text.StaticLayout
import android.text.TextPaint
import android.text.Layout
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.TextRange
import org.json.JSONObject
import java.util.UUID

internal data class DeskQuote(val id:String,val diary:String,val line:String)
private fun Context.deskPrefs()=getSharedPreferences("desk-quotes",Context.MODE_PRIVATE)
internal fun Context.deskQuotes()=deskPrefs().all.mapNotNull { (id,raw)->
    runCatching { val row=JSONObject(raw as String)
        DeskQuote(id,row.getString("diary"),row.getString("line"))
    }.getOrNull()
}.sortedBy {it.id}

internal fun DiaryApplication.keepQuote(entry:DiaryEntry,line:String) {
    require(line.isNotBlank() && line.length<=28 && entry.markdown.contains(line))
    if(deskQuotes().none{it.diary==entry.id && it.line==line})
        deskPrefs().edit().putString(UUID.randomUUID().toString(),JSONObject().put("diary",entry.id).put("line",line).toString()).apply()
    refreshWidgetStyle()
}

internal fun DeskQuote.position(entry:DiaryEntry):SearchFocus? {
    if(entry.id!=diary || entry.deletedAt!=null || line.isBlank())return null
    val layout=DiaryPhotoLayout.from(entry.markdown,entry.photos,entry.photoOffsets)
    layout.readablePieces().forEachIndexed { i,piece ->
        if(piece is DiaryPiece.Prose) {
            val offset=layout.runs[piece.run].substring(piece.start,piece.end).indexOf(line)
            if(offset>=0)return SearchFocus(i,offset,line,bookmark=true)
        }
    }
    return null
}

internal suspend fun List<DeskQuote>.quoteOn(day:LocalDate,dao:DiaryDao):DeskQuote? {
    for(i in indices) {
        val quote=this[(day.toEpochDay()+i).mod(size)]
        val source=dao.find(quote.diary) ?: continue
        if(quote.position(source)!=null)return quote
    }
    return null
}

internal fun Context.paintDeskQuote(canvas:Canvas,line:String) {
    val ink=TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        color=0xff33383e.toInt()
        typeface=resources.getFont(R.font.noto_serif_sc)
    }
    for(size in 32 downTo 16) {
        ink.textSize=size.toFloat()
        val block=StaticLayout.Builder.obtain(line,0,line.length,ink,438).setIncludePad(false)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL).setLineSpacing(5f,1f).build()
        if(block.height>134 && size>16)continue
        canvas.save();canvas.translate(16f,(180-block.height)/2f)
        block.draw(canvas);canvas.restore();break
    }
}

internal fun sentenceAt(text:String,offset:Int):String {
    if(text.isBlank())return ""
    val i=offset.coerceIn(0,text.lastIndex)
    val ends=charArrayOf('。','！','？','!','?','\n')
    val a=text.lastIndexOfAny(ends,i-1)+1
    val b=text.indexOfAny(ends,i).let {if(it<0)text.length else it+1}
    return text.substring(a,b).trim()
}

@Composable internal fun QuotePicker(entry:DiaryEntry,initial:String,close:()->Unit) {
    val app=LocalContext.current.applicationContext as DiaryApplication
    val op=rememberSaveOperation()
    var value by rememberSaveable(stateSaver=TextFieldValue.Saver){mutableStateOf(TextFieldValue(initial,TextRange(initial.length)))}
    val range=value.selection
    val quote=(if(range.collapsed)value.text else value.text.substring(range.min,range.max)).trim()
    val valid=quote.isNotBlank() && initial.contains(quote)
    val fits=valid && quote.length<=28 && '\n' !in quote && entry.markdown.contains(quote)
    JournalFormSheet("摘一句",close,canDismiss=!op.busy,actions={
        TextButton({
            op.run {
                app.saveKeepsake(Keepsake(UUID.randomUUID().toString(),"favorite","文字",quote,listOf("diary/"+entry.id)))
                close()
            }
        },enabled=valid && !op.busy){Text("收藏")}
    }){
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)){
            Row(Modifier.fillMaxWidth().background(Paper,personalCard).padding(horizontal=16.dp,vertical=12.dp),
                verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
                androidx.compose.foundation.text.BasicTextField(value,{value=it},readOnly=true,
                    modifier=Modifier.weight(1f).heightIn(max=176.dp),
                    textStyle=MaterialTheme.typography.bodyLarge.copy(fontFamily=journalSerif,color=Ink))
                MemoryCompanion(Pose.Read,Modifier.width(84.dp))
            }
            if(!fits) QuietText("长按选取 28 字以内的片段")
            else {
                Button({app.keepQuote(entry,quote);close()
                    android.widget.Toast.makeText(app,"已加入桌面摘句",android.widget.Toast.LENGTH_SHORT).show()
                },Modifier.align(Alignment.CenterHorizontally),enabled=!op.busy,
                    colors=ButtonDefaults.buttonColors(containerColor=DateWash,contentColor=DateAccent)){Text("加入桌面摘句")}
            }
            op.error?.let {Text(it,color=MaterialTheme.colorScheme.error)}
        }
    }
}

@Composable internal fun DeskQuotePage(close:()->Unit) {
    val app=LocalContext.current.applicationContext as DiaryApplication
    var rows by remember{mutableStateOf(app.deskQuotes())}
    PanelPage("桌面摘句",close){
        if(rows.isEmpty())JournalEmptyState("还没有摘句","读日记时长按一句话，就能选给中号桌面组件。",JournalIcons.Diary)
        else LazyColumn(verticalArrangement=Arrangement.spacedBy(8.dp)){
            items(rows,key={it.id}){row->
                Row(Modifier.fillMaxWidth().background(CardPaper,personalCard).padding(start=16.dp,top=8.dp,bottom=8.dp),
                    verticalAlignment=Alignment.CenterVertically){
                    Text(row.line,Modifier.weight(1f),fontFamily=journalSerif)
                    IconButton({
                        app.deskPrefs().edit().remove(row.id).apply()
                        rows=app.deskQuotes();app.refreshWidgetStyle()
                    }){JournalIcon(JournalIcons.Close,"移出桌面",Modifier.size(17.dp))}
                }
            }
        }
    }
}
