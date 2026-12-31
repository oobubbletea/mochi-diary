package com.localdiary.android

import android.graphics.Bitmap
import android.graphics.RectF
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.localdiary.android.data.LocalPhotos
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlin.math.abs

private val ratios=listOf("自由" to 0f,"1:1" to 1f,"3:4" to .75f,"4:3" to 4f/3,"9:16" to 9f/16)
internal fun fitCrop(ratio:Float):Rect {
    val w=if(ratio<=0f)1f else minOf(1f,ratio)
    val h=if(ratio<=0f)1f else minOf(1f,1f/ratio)
    return Rect((1-w)/2,(1-h)/2,(1+w)/2,(1+h)/2)
}

internal fun dragCrop(box:Rect,delta:Offset,dx:Int,dy:Int,ratio:Float):Rect {
    if(dx==0 && dy==0) return box.translate(Offset(delta.x.coerceIn(-box.left,(1-box.right).coerceAtLeast(-box.left)),
        delta.y.coerceIn(-box.top,(1-box.bottom).coerceAtLeast(-box.top))))
    val ax=if(dx<0)box.right else box.left
    val ay=if(dy<0)box.bottom else box.top
    val maxW=if(dx<0)ax else 1-ax
    val maxH=if(dy<0)ay else 1-ay
    var w=box.width+dx*delta.x
    var h=box.height+dy*delta.y
    if(ratio>0) {
        val limit=minOf(maxW,maxH*ratio)
        w=(if(abs(delta.x)>abs(delta.y*ratio))w else h*ratio).coerceIn(minOf(.1f,limit),limit)
        h=w/ratio
    } else {
        w=w.coerceIn(minOf(.1f,maxW),maxW)
        h=h.coerceIn(minOf(.1f,maxH),maxH)
    }
    return Rect(if(dx<0)ax-w else ax,if(dy<0)ay-h else ay,if(dx<0)ax else ax+w,if(dy<0)ay else ay+h)
}

@Composable internal fun PhotoCrop(photos:LocalPhotos,source:String,capture:Boolean,close:()->Unit,
    link:((String,String)->Unit)?=null,save:(String)->Unit) {
    var index by rememberSaveable(source){mutableIntStateOf(0)}
    var bounds by rememberSaveable(source){mutableStateOf(RectF(0f,0f,1f,1f))}
    val box=Rect(bounds.left,bounds.top,bounds.right,bounds.bottom)
    val scope=rememberCoroutineScope()
    var busy by remember{mutableStateOf(false)}
    var failure by remember{mutableStateOf(false)}
    val loaded by produceState<Pair<Boolean,Bitmap?>>(false to null,source) {
        value=true to photos.decode(source,1600)
    }
    val bitmap=loaded.second
    val aspect=if(bitmap==null) 1f else bitmap.width.toFloat()/bitmap.height
    fun setBox(b:Rect){bounds=RectF(b.left,b.top,b.right,b.bottom)}
    JournalPage("裁剪照片",close,actions={
        IconButton({index=0;setBox(fitCrop(0f))},enabled=!busy){JournalIcon(JournalIcons.Reset,"重置",Modifier.size(20.dp))}
        ConfirmAction("应用裁剪",bitmap!=null && !busy && box!=fitCrop(0f)) {
            busy=true
            scope.launch {
                val ref=try {
                    val key=if(link==null)null else kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        photos.readableFile(source).photoKey()
                    }
                    photos.stageCrop(source,bounds,capture).also { if(key!=null)link?.invoke(it,key) }
                }
                    catch(e:CancellationException){throw e}
                    catch(_:Exception){failure=true;busy=false;return@launch}
                save(ref)
            }
        }
    },canDismiss=!busy) {
        Box(Modifier.weight(1f).fillMaxWidth().padding(6.dp),contentAlignment=Alignment.Center) {
            if(bitmap!=null) {
                Box(Modifier.aspectRatio(aspect)) {
                    Image(bitmap.asImageBitmap(),null,Modifier.fillMaxSize())
                    val ratio=ratios[index].second/aspect
                    val latest by rememberUpdatedState(box)
                    Canvas(Modifier.fillMaxSize().semantics { contentDescription="裁剪框" }
                        .pointerInput(ratio,busy){
                            if(busy)return@pointerInput
                            var dx=0;var dy=0
                            var start=latest
                            var total=Offset.Zero
                            detectDragGestures(onDragStart={ p ->
                                start=latest
                                total=Offset.Zero
                                fun edge(pixels:Float,a:Float,b:Float):Int {
                                    val margin=minOf(28.dp.toPx(),(b-a)*.36f)
                                    return when {pixels<a+margin -> -1;pixels>b-margin -> 1;else -> 0}
                                }
                                dx=edge(p.x,start.left*size.width,start.right*size.width)
                                dy=edge(p.y,start.top*size.height,start.bottom*size.height)
                                if(ratio>0 && dx*dy==0){dx=0;dy=0}
                            }){ change,amount ->
                                change.consume()
                                total+=Offset(amount.x/size.width,amount.y/size.height)
                                setBox(dragCrop(start,total,dx,dy,ratio))
                            }
                        }) {
                        val a=Offset(box.left*size.width,box.top*size.height)
                        val b=Offset(box.right*size.width,box.bottom*size.height)
                        val w=b.x-a.x;val h=b.y-a.y
                        val shade=Color.Black.copy(alpha=.56f)
                        drawRect(shade,Offset.Zero,Size(size.width,a.y))
                        drawRect(shade,Offset(0f,b.y),Size(size.width,(size.height-b.y).coerceAtLeast(0f)))
                        drawRect(shade,Offset(0f,a.y),Size(a.x.coerceAtLeast(0f),h))
                        drawRect(shade,Offset(b.x,a.y),Size((size.width-b.x).coerceAtLeast(0f),h))
                        drawRect(Color.Black.copy(alpha=.4f),a,Size(w,h),style=Stroke(2.dp.toPx()))
                        drawRect(Color.White,a,Size(w,h),style=Stroke(1.dp.toPx()))
                        for(i in 1..2) {
                            val line=Color.White.copy(alpha=.65f)
                            val x=a.x+w*i/3;val y=a.y+h*i/3
                            drawLine(line,Offset(x,a.y),Offset(x,b.y),1.dp.toPx())
                            drawLine(line,Offset(a.x,y),Offset(b.x,y),1.dp.toPx())
                        }
                        for(x in listOf(a.x,b.x))for(y in listOf(a.y,b.y)) {
                            drawCircle(Ink,7.dp.toPx(),Offset(x,y))
                            drawCircle(CardPaper,5.dp.toPx(),Offset(x,y))
                        }
                    }
                }
            } else if(loaded.first) QuietText("无法读取这张照片")
            if(!loaded.first || busy)CircularProgressIndicator()
        }
        if(failure)QuietText("裁剪失败，原图已保留")
        else QuietText("裁剪为静态照片，保留原图")
        JournalSegments(ratios.indices.toList(),index,{ratios[it].first},enabled=bitmap!=null && !busy) {
            index=it
            setBox(fitCrop(ratios[it].second/aspect))
        }
    }
}
