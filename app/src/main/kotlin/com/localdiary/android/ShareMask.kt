package com.localdiary.android

import android.graphics.Bitmap
import android.os.Bundle
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlin.math.*

// Preserve only the boxes during a configuration change. Never reuse them
// after a process restart (the renderer or fonts might have changed).
private val maskSession=java.util.UUID.randomUUID().toString()

internal fun List<CardContent>.maskVersion(owner:String):String {
    val digest=java.security.MessageDigest.getInstance("SHA-256")
    fun part(value:String?) {
        val bytes=value?.toByteArray()
        digest.update((bytes?.size ?: -1).toString().toByteArray())
        digest.update(':'.code.toByte())
        if(bytes!=null)digest.update(bytes)
    }
    part(maskSession);part(owner);part(java.util.Locale.getDefault().toLanguageTag())
    for(p in this){
        part("${p.page}/${p.total}/${p.portrait}/${p.mascot}")
        part(p.text);part(p.date);part(p.place);part(p.partner)
        part(p.moods.size.toString())
        p.moods.forEach {part(it.id);part(it.icon?.toString())}
        part(p.photos.size.toString())
        p.photos.forEachIndexed {i,ref->part(ref);part(p.photoVersions.getOrNull(i))}
        part(p.chat.size.toString())
        p.chat.forEach {part(it.mine.toString());part(it.text)}
    }
    return android.util.Base64.encodeToString(digest.digest(),android.util.Base64.NO_WRAP)
}

internal class CardMasks(val version:String="",count:Int=0,private val lost:Boolean=false) {
    val areas=List(count){mutableStateListOf<Rect>()}
    val protected get()=lost || areas.any{it.isNotEmpty()}
    fun matches(layout:String,count:Int)= !lost && layout==version && count==areas.size

    // At most 5 KiB of coordinates per open composer. On overflow or
    // malformed state discard the whole set and require another review.
    fun save()=Bundle().apply {
        if(!protected)return@apply
        putBoolean("masked",true)
        val count=areas.sumOf{it.size}
        if(lost || count !in 1..256 || areas.size>2048)return@apply
        val data=FloatArray(count*5)
        var i=0
        areas.forEachIndexed {page,rects->for(rect in rects){
            data[i++]=page.toFloat()
            data[i++]=rect.left;data[i++]=rect.top;data[i++]=rect.right;data[i++]=rect.bottom
        }}
        putString("layout",version)
        putInt("pages",areas.size)
        putFloatArray("boxes",data)
    }
    companion object {
        fun restore(saved:Bundle):CardMasks {
            if(!saved.getBoolean("masked"))return CardMasks()
            val invalid=CardMasks(lost=true)
            val key=saved.getString("layout") ?: return invalid
            val data=saved.getFloatArray("boxes") ?: return invalid
            val count=saved.getInt("pages")
            if(count !in 1..2048 || data.size !in 5..1280 || data.size%5!=0 || !data.all{it.isFinite()})return invalid
            val result=CardMasks(key,count)
            for(i in data.indices step 5){
                val page=data[i].toInt()
                val rect=Rect(data[i+1],data[i+2],data[i+3],data[i+4])
                if(page !in result.areas.indices || page.toFloat()!=data[i] || rect.isEmpty)return invalid
                result.areas[page].add(rect)
            }
            return result
        }
        val saver=Saver<CardMasks,Bundle>(save={it.save()},restore={restore(it)})
    }
}

internal fun coveredCopy(original: Bitmap, masks:List<Rect>): Bitmap {
    if(masks.isEmpty()) return original
    val flat=original.copy(Bitmap.Config.ARGB_8888,true)
    val canvas=android.graphics.Canvas(flat)
    val paint=android.graphics.Paint().apply { color=0xff41454c.toInt() }
    for(r in masks) canvas.drawRect(floor(r.left),floor(r.top),ceil(r.right),ceil(r.bottom),paint)
    return flat
}

@Composable internal fun MaskPreview(image:Bitmap,areas:MutableList<Rect>,page:Int,count:Int,
    needsReview:Boolean,enabled:Boolean,onDrawing:(Boolean)->Unit,turn:(Int)->Unit) {
    var drawing by remember(image) { mutableStateOf(false) }
    var live by remember(image) { mutableStateOf<Rect?>(null) }
    val change by rememberUpdatedState(turn)
    val busy by rememberUpdatedState(onDrawing)
    val available=enabled && live==null
    @Composable fun tools(){
        if(needsReview)Text("原遮挡已失效，请重新检查"+if(count>1)"要分享的页面" else "",
            color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.bodySmall)
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            JournalSegments(listOf(false,true),drawing,{if(it)"遮挡" else "翻看"},Modifier.weight(1f),enabled=available){
                drawing=it
            }
            IconButton({areas.removeLastOrNull()},enabled=available && areas.isNotEmpty()){
                JournalIcon(JournalIcons.Undo,"撤销遮挡",Modifier.size(21.dp),tint=if(areas.isEmpty())Hairline else DateAccent)
            }
        }
    }
    @Composable fun navigation(){
        if(count>1)Row(Modifier.background(Paper,CircleShape),
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)) {
            IconButton({turn(page-1)},enabled=page>0 && available){
                JournalIcon(JournalIcons.Chevron,"上一页",Modifier.size(19.dp).rotate(90f),tint=if(page>0)DateAccent else Hairline)
            }
            Text("${page+1} / $count",style=MaterialTheme.typography.labelLarge,color=DateAccent)
            IconButton({turn(page+1)},enabled=page<count-1 && available){
                JournalIcon(JournalIcons.Chevron,"下一页",Modifier.size(19.dp).rotate(-90f),tint=if(page<count-1)DateAccent else Hairline)
            }
        }
    }
    val swipe=if(!enabled || drawing || count==1)Modifier else Modifier.pointerInput(image) {
        var dx=0f
        val threshold=48.dp.toPx()
        detectHorizontalDragGestures(onDragStart={dx=0f},onDragEnd={
            if(abs(dx)>threshold)change(page+if(dx<0)1 else -1)
        }){_,delta->dx+=delta}
    }
    @Composable fun picture(modifier:Modifier){
        Column(modifier.then(swipe).verticalScroll(rememberScrollState(),enabled=!drawing),
            verticalArrangement=Arrangement.Center) {
            Box(Modifier.fillMaxWidth().aspectRatio(image.width.toFloat()/image.height)) {
                Image(image.asImageBitmap(),"卡片预览",Modifier.matchParentSize(),contentScale=ContentScale.FillBounds)
                Canvas(Modifier.matchParentSize().then(if(!enabled || !drawing) Modifier else Modifier.pointerInput(image) {
                    fun point(p:Offset)=Offset((p.x/size.width).coerceIn(0f,1f)*image.width,
                        (p.y/size.height).coerceIn(0f,1f)*image.height)
                    // Slop decides whether this is a drag, not where the mask starts.
                    // A fast first move can span an entire word on a scaled card.
                    awaitEachGesture {
                        val down=awaitFirstDown()
                        val origin=point(down.position)
                        fun mask(position:Offset):Rect {
                            val p=point(position)
                            return Rect(floor(min(origin.x,p.x)-9),floor(min(origin.y,p.y)-9),
                                ceil(max(origin.x,p.x)+9),ceil(max(origin.y,p.y)+9))
                        }
                        val start=awaitTouchSlopOrCancellation(down.id){change,_->change.consume()}
                            ?: return@awaitEachGesture
                        busy(true)
                        try {
                            live=mask(start.position)
                            while(true){
                                val pointer=awaitPointerEvent().changes.firstOrNull{it.id==down.id} ?: break
                                if(pointer.isConsumed)break
                                val rect=mask(pointer.position)
                                pointer.consume()
                                if(!pointer.pressed){areas.add(rect);break}
                                live=rect
                            }
                        } finally {
                            live=null
                            busy(false)
                        }
                    }
                })) {
                    val sx=size.width/image.width
                    val sy=size.height/image.height
                    for(r in areas+listOfNotNull(live))drawRect(Color(0xff41454c),Offset(r.left*sx,r.top*sy),
                        androidx.compose.ui.geometry.Size(r.width*sx,r.height*sy))
                }
            }
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize()){
        // In a short window, fixed rows for the warning, tools and page selector
        // can consume the entire viewport, leaving no image to inspect or mask.
        if(maxHeight<248.dp){
            val rail=minOf(maxWidth*.53f,(138+48*LocalDensity.current.fontScale).dp)
            Row(Modifier.fillMaxSize(),horizontalArrangement=Arrangement.spacedBy(12.dp)){
                picture(Modifier.weight(1f).fillMaxHeight())
                Column(Modifier.width(rail).fillMaxHeight().verticalScroll(rememberScrollState()),
                    horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(8.dp,Alignment.CenterVertically)){
                    tools()
                    navigation()
                }
            }
        } else Column(Modifier.fillMaxSize(),horizontalAlignment=Alignment.CenterHorizontally,
            verticalArrangement=Arrangement.spacedBy(12.dp)) {
            tools()
            picture(Modifier.weight(1f).fillMaxWidth())
            navigation()
        }
    }
}
