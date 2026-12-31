package com.localdiary.android

import android.content.Context
import android.graphics.*
import android.text.StaticLayout
import android.text.TextPaint
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.localdiary.android.data.LocalPhotos
import kotlinx.coroutines.*
import java.time.LocalDate
import java.time.format.DateTimeFormatter

internal enum class LetterStamp(val label:String,val pose:StripPose,val paper:Long,val stamp:Long,val ink:Long) {
    Post("寄信",StripPose.Mail,0xfffcfaf4,0xfff3dfd6,0xff975d51),
    Bloom("花开",StripPose.Bloom,0xfff7faf4,0xffd9eadb,0xff476c60),
    Hum("哼歌",StripPose.Hum,0xfff4f8fb,0xffd5e5f1,0xff496783),
    Wish("晚安",StripPose.Wish,0xfffaf8fc,0xffe6e0f1,0xff74668b)
}

private fun Canvas.postage(context:Context,art:LetterStamp,x:Float,y:Float) {
    val pen=Paint(Paint.ANTI_ALIAS_FLAG)
    save()
    translate(x,y)
    rotate(7f)
    pen.color=art.ink.toInt()
    pen.alpha=64
    drawRect(-96f,-96f,96f,96f,pen)
    pen.color=Color.WHITE
    drawRect(-94f,-94f,94f,94f,pen)
    pen.color=art.paper.toInt()
    repeat(4) {
        repeat(12) { drawCircle(-88f+16f*it,-96f,5.1f,pen) }
        rotate(90f)
    }
    pen.color=art.stamp.toInt()
    drawRect(-81f,-81f,81f,81f,pen)
    androidx.core.content.ContextCompat.getDrawable(context,art.pose.res)?.mutate()?.apply {
        setBounds(-80,-71,80,71)
        draw(this@postage)
    }
    restore()
    save()
    translate(x-146f,y+80f)
    scale(.72f,.82f)
    rotate(-8f)
    pen.color=art.ink.toInt()
    pen.alpha=145
    pen.strokeWidth=3.5f
    pen.style=Paint.Style.STROKE
    pen.strokeCap=Paint.Cap.ROUND
    val wave=Path().apply {
        moveTo(0f,0f)
        rCubicTo(29f,-17f,50f,17f,79f,0f)
        rCubicTo(29f,-17f,50f,17f,79f,0f)
    }
    repeat(3) {drawPath(wave,pen); translate(0f,15f)}
    restore()
}

// Keep a single measured layout, even for long notes. Only materialise the visible page.
internal class PostcardLayout(context:Context,note:String) {
    private val text=TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface=context.resources.getFont(R.font.noto_serif_sc)
        textSize=42f
        color=0xff34363a.toInt()
    }
    val lines=StaticLayout.Builder.obtain(note,0,note.length,text,690)
        .setIncludePad(true).setLineSpacing(18f,1f).build()
    private val perPage=9
    val count=(lines.lineCount+perPage-1)/perPage

    fun render(context:Context,photo:Bitmap,art:LetterStamp,day:LocalDate?,page:Int):Bitmap {
        require(page in 0 until count)
        val first=page*perPage
        val last=minOf(first+perPage,lines.lineCount)
        val top=lines.getLineTop(first)
        val bottom=lines.getLineBottom(last-1)
        val scale=minOf(1000f/photo.width,1320f/photo.height)
        val w=photo.width*scale
        val h=photo.height*scale
        val y=40f+h+62f
        val foot=y+maxOf(208,bottom-top)+42
        val card=Bitmap.createBitmap(1080,foot.toInt()+100,Bitmap.Config.ARGB_8888)
        val c=Canvas(card)
        c.drawColor(art.paper.toInt())
        val pen=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        c.drawBitmap(photo,null,RectF(540f-w/2,40f,540f+w/2,40f+h),pen)
        c.postage(context,art,914f,y+95f)
        c.save()
        c.translate(68f,y-top)
        c.clipRect(-8,top,700,bottom)
        lines.draw(c)
        c.restore()
        pen.color=art.ink.toInt()
        pen.alpha=70
        c.drawRect(68f,foot,1012f,foot+2,pen)
        pen.color=art.ink.toInt()
        pen.textSize=26f
        pen.letterSpacing=.14f
        pen.typeface=context.resources.getFont(R.font.oppo_sans_4)
        c.drawText("POSTCARD",68f,foot+59f,pen)
        pen.textAlign=Paint.Align.RIGHT
        pen.letterSpacing=.06f
        val label=listOfNotNull(day?.format(DateTimeFormatter.ofPattern("yyyy.MM.dd")),
            if(count>1) "${page+1} / $count" else null).joinToString("     ·     ")
        if(label.isNotEmpty())c.drawText(label,1012f,foot+59f,pen)
        else repeat(3){c.drawCircle(958f+it*24,foot+48,5f,pen)}
        return card
    }
}

@Composable internal fun PostcardStudio(photos:LocalPhotos,ref:String,note:String,day:LocalDate,
    verify:(suspend ()->Boolean)?=null,close:()->Unit) {
    val context=photos.context
    var art by rememberSaveable(ref){mutableStateOf(LetterStamp.Post)}
    var dated by rememberSaveable(ref){mutableStateOf(false)}
    var page by rememberSaveable(ref,note){mutableIntStateOf(0)}
    var failed by remember(ref){mutableStateOf(false)}
    val source by key(ref,note){produceState<Pair<Bitmap,PostcardLayout>?>(null) {
        try {
            value=withContext(Dispatchers.Default) {
                checkNotNull(photos.decode(ref,1480)) to PostcardLayout(context,note)
            }
        } catch(e:CancellationException){throw e}
        catch(_:Exception){failed=true}
    }}
    val pages=source?.second?.count ?: 1
    val current=page.coerceIn(0,pages-1)
    val print by key(source,art,dated,day,current){produceState<Bitmap?>(null) {
        val (photo,layout)=source ?: return@produceState
        value=withContext(Dispatchers.Default){layout.render(context,photo,art,day.takeIf{dated},current)}
    }}
    PanelPage("明信片",close,actions={ PrintActions(print,if(pages>1)"明信片-${current+1}" else "明信片",verify) }) {
        Box(Modifier.weight(1f).fillMaxWidth().padding(vertical=10.dp),contentAlignment=Alignment.Center) {
            val bitmap=print
            if(bitmap!=null) Image(bitmap.asImageBitmap(),"明信片预览",Modifier.fillMaxSize(),contentScale=ContentScale.Fit)
            else if(failed) QuietText("暂时无法读取照片") else CircularProgressIndicator()
        }
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            Text("记录日期",style=MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.width(8.dp))
            JournalToggle(dated,{dated=it})
            Spacer(Modifier.weight(1f))
            if(pages>1) {
                IconButton({page=current-1},enabled=current>0){JournalIcon(JournalIcons.Chevron,"上一张",Modifier.size(17.dp).rotate(90f))}
                Text("${current+1} / $pages",style=MaterialTheme.typography.labelMedium)
                IconButton({page=current+1},enabled=current+1<pages){JournalIcon(JournalIcons.Chevron,"下一张",Modifier.size(17.dp).rotate(-90f))}
            }
        }
        Row(Modifier.fillMaxWidth().padding(vertical=12.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            LetterStamp.entries.forEach { stamp ->
                Column(Modifier.weight(1f).clip(RoundedCornerShape(18.dp))
                    .background(if(art==stamp) CardPaper else androidx.compose.ui.graphics.Color.Transparent)
                    .selectable(art==stamp){art=stamp}.padding(vertical=8.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                    Image(painterResource(stamp.pose.res),null,Modifier.size(46.dp))
                    Text(stamp.label,style=MaterialTheme.typography.labelMedium,color=if(art==stamp)DateAccent else Ink)
                }
            }
        }
    }
}
