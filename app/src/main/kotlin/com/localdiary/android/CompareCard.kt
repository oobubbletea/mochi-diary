package com.localdiary.android

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import kotlin.math.roundToInt

internal fun dayGap(a:LocalDate?,b:LocalDate?):String? {
    if(a==null || b==null)return null
    val days=abs(a.toEpochDay()-b.toEpochDay())
    return if(days==0L)"同一天" else "相隔 $days 天"
}

private class PostcardArt:MochiBrush() {
    fun draw(c:Canvas) = with(c) {
        // Peering above the paper, leaving the photographs untouched.
        save()
        clipRect(950f,0f,1420f,184f)
        translate(1184f,168f)
        scale(1.54f,1.54f)
        translate(-222f,-224f)
        head(tilt=-6f,dx=-11f,dy=-10f,smile=.85f)
        restore()
        save()
        translate(1184f,185f)
        scale(1.7f,1.7f)
        paw(-57f,0f,14f)
        paw(52f,0f,-16f)
        restore()
        for(i in 0..1){
            save()
            translate(998f-36f*i,70f+46f*i)
            rotate(10f)
            if(i==1)scale(.6f,.6f)
            fill(0xffdba569) {
                moveTo(0f,-27f);quadTo(5f,-4f,23f,0f);quadTo(5f,3f,0f,27f)
                quadTo(-6f,3f,-23f,0f);quadTo(-6f,-4f,0f,-27f)
            }
            restore()
        }
    }
}

// Render from pixels only. Never copy location, EXIF, file names or record text.
internal fun comparisonPostcard(a:Bitmap,b:Bitmap,first:LocalDate?,second:LocalDate?,showDates:Boolean):Bitmap {
    val photos=listOf(a,b)
    val ratios=photos.map { it.width.toFloat()/it.height }
    val stack=ratios.all {it>1.12f}
    val fieldHeight=if(stack)0f else (1280f/ratios.sum()).coerceIn(400f,1360f)
    val largest=if(stack)ratios.map {1320f/it} else listOf(fieldHeight)
    // The heading and captions must use the same redacted dates.
    val dates=if(showDates)listOf(first,second) else listOf(null,null)
    val captions=dates.any {it!=null}
    val labelHeight=if(captions)76f else 0f
    val height=236f+largest.sum()+labelHeight*largest.size+62f+(largest.size-1)*34f
    val out=Bitmap.createBitmap(1440,height.roundToInt(),Bitmap.Config.ARGB_8888)
    val c=Canvas(out)
    val p=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    c.drawColor(0xfffdfcf9.toInt())
    p.color=0xffe4eceb.toInt()
    c.drawRect(0f,0f,1440f,184f,p)
    PostcardArt().draw(c)
    p.color=0xff344845.toInt()
    p.textSize=68f
    p.typeface=Typeface.create("sans-serif-medium",Typeface.NORMAL)
    c.drawText(dayGap(dates[0],dates[1])?:"两张照片",64f,120f,p)
    p.textSize=36f
    p.color=0xff566663.toInt()
    p.typeface=Typeface.create("sans-serif",Typeface.NORMAL)
    p.textAlign=Paint.Align.CENTER
    var x=60f
    var y=236f
    val dateFormat=DateTimeFormatter.ofPattern("yyyy  /  MM  /  dd")
    val width=if(stack)1320f else (1280f*ratios[0]/ratios.sum()).coerceIn(325f,955f)
    photos.forEachIndexed { i,image->
        val w=if(stack || i==0)width else 1280f-width
        val h=if(stack)largest[i] else fieldHeight
        val scale=minOf(w/image.width,h/image.height)
        val left=x+(w-image.width*scale)/2f
        val top=y+(h-image.height*scale)/2f
        c.drawBitmap(image,null,RectF(left,top,left+image.width*scale,top+image.height*scale),p)
        dates[i]?.let {c.drawText(it.format(dateFormat),x+w/2f,y+h+58f,p)}
        if(stack)y+=h+labelHeight+34f else x+=w+40f
    }
    return out
}

internal fun Bitmap.writePostcard(stream:java.io.OutputStream) {
    check(compress(Bitmap.CompressFormat.JPEG,94,stream))
}

@Composable internal fun CompareCard(a:Bitmap,b:Bitmap,first:LocalDate?,second:LocalDate?,
                                     valid:suspend ()->Boolean={true},dateSetting:MutableState<Boolean>?=null,close:()->Unit) {
    val export=LocalDocumentExport.current
    val context=LocalContext.current.applicationContext
    val scope=rememberCoroutineScope()
    var checking by remember {mutableStateOf(false)}
    val dates:MutableState<Boolean> = dateSetting ?: rememberSaveable {mutableStateOf(true)}
    val showDates=dates.value
    val preview by key(a,b,first,second,showDates) { produceState<Bitmap?>(null) {
        value=withContext(Dispatchers.Default){comparisonPostcard(a,b,first,second,showDates)}
    } }
    val card=preview
    val checkPrint=rememberPrintCheck(card,"今昔明信片")
    val busy=checking || export.busy
    fun save(){
        // The checkbox may have changed before Compose has drawn the replacement card.
        if(card==null || checking || export.busy || showDates!=dates.value)return
        checking=true
        scope.launch {
            try {
                if(!valid() || showDates!=dates.value)throw CardChanged("照片已变化，请重新预览")
                checkPrint()
                export.save("今昔明信片.jpg","image/jpeg",preview=checkPrint){out->
                    card.writePostcard(out)
                    // Retire a stale private copy before opening the picker. Once the
                    // picker is open, DocumentExport owns the exact approved snapshot.
                    withContext(Dispatchers.Main.immediate){
                        if(checkPrint.current && !valid())checkPrint.invalidate()
                    }
                }
            } catch(cancel:CancellationException){throw cancel}
              catch(e:Exception) {
                  val message=if(e is CardChanged)e.message else "照片暂时无法读取，请重新预览"
                  android.widget.Toast.makeText(context,message,android.widget.Toast.LENGTH_SHORT).show()
              } finally { checking=false }
        }
    }
    JournalPage("今昔明信片",close,actions={
        ConfirmAction("保存明信片",card!=null && !busy,::save)
    },canDismiss=!busy) {
        if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
        CompareCardBody(card,first!=null || second!=null,showDates,busy){dates.value=it}
    }
}

@Composable internal fun CompareCardBody(card:Bitmap?,hasDate:Boolean,showDates:Boolean,busy:Boolean,
                                         onDates:(Boolean)->Unit) {
    val preview:@Composable (Modifier)->Unit={modifier->
        Box(modifier.padding(vertical=12.dp,horizontal=2.dp),contentAlignment=Alignment.Center) {
            if(card==null)CircularProgressIndicator() else {
                Image(card.asImageBitmap(),"明信片预览",Modifier.aspectRatio(card.width.toFloat()/card.height)
                    .shadow(7.dp,RoundedCornerShape(5.dp)))
            }
        }
    }
    val options:@Composable ()->Unit={
        if(hasDate)Row(Modifier.clip(CircleShape).toggleable(showDates,enabled=!busy,role=Role.Checkbox,onValueChange=onDates)
            .heightIn(min=48.dp).padding(horizontal=12.dp,vertical=6.dp),verticalAlignment=Alignment.CenterVertically,
            horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            JournalSelectionMark(showDates)
            Text("显示日期",style=MaterialTheme.typography.labelLarge)
        }
        QuietText("保存为 JPG，不附带定位信息。")
    }
    BoxWithConstraints(Modifier.fillMaxSize()){
        val short=maxHeight<226.dp || (maxHeight<286.dp && LocalDensity.current.fontScale>=1.5f)
        val space=Arrangement.spacedBy(12.dp)
        if(short && maxWidth>=340.dp) {
            val optionWidth=(maxWidth*.36f).coerceIn(176.dp,248.dp)
            Row(Modifier.fillMaxSize(),horizontalArrangement=space,verticalAlignment=Alignment.CenterVertically) {
                preview(Modifier.weight(1f).fillMaxHeight())
                Column(Modifier.width(optionWidth).verticalScroll(rememberScrollState()),
                    verticalArrangement=space) {options()}
            }
        } else if(short) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),verticalArrangement=space) {
                preview(Modifier.fillMaxWidth().height(150.dp))
                options()
            }
        } else {
            Column(Modifier.fillMaxSize(),verticalArrangement=space) {
                preview(Modifier.weight(1f).fillMaxWidth())
                options()
            }
        }
    }
}
