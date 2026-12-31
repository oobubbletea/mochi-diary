package com.localdiary.android

import android.graphics.Bitmap
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.pager.*
import androidx.compose.foundation.interaction.DragInteraction
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import java.time.format.DateTimeFormatter
import kotlin.math.exp
import kotlin.math.sqrt
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.localdiary.android.data.LocalPhotos
import java.time.LocalDate
import kotlinx.coroutines.*

internal fun photoInk(image:Bitmap):Int? {
    val pixels=IntArray(image.width*image.height)
    image.getPixels(pixels,0,image.width,0,0,image.width,image.height)
    val coverage=DoubleArray(512)
    val channels=Array(3){DoubleArray(512)}
    // Count nearby shades together, giving the centre a gentle preference over the edges.
    for((i,px) in pixels.withIndex()){
        if(px ushr 24 < 128)continue
        val r=px ushr 16 and 255
        val g=px ushr 8 and 255
        val b=px and 255
        val x=2.0*((i%image.width)+.5)/image.width-1
        val y=2.0*((i/image.width)+.5)/image.height-1
        val weight=1+2.5*(1-x*x)*(1-y*y)
        val bucket=(r shr 5)*64+(g shr 5)*8+(b shr 5)
        coverage[bucket]+=weight
        channels[0][bucket]+=r*weight
        channels[1][bucket]+=g*weight
        channels[2][bucket]+=b*weight
    }
    val total=coverage.sum()
    if(total==0.0)return null
    // Keep the chosen shade faithful to the photo. Reduce the advantage of large shadows
    // and highlights, but avoid choosing a tiny speck of colour in an otherwise grey photo.
    var best=coverage.indices.maxBy{coverage[it]}
    var top=0.0
    for(bucket in coverage.indices){
        val area=coverage[bucket]
        if(area<total*.004)continue
        val r=channels[0][bucket]/area
        val g=channels[1][bucket]/area
        val b=channels[2][bucket]/area
        val chroma=maxOf(r,g,b)-minOf(r,g,b)
        val light=(.30*r+.59*g+.11*b-161)/72
        val clarity=.06+minOf(chroma,125.0)/100
        val score=sqrt(area)*clarity*(.045+exp(-light*light))
        if(score>top){top=score;best=bucket}
    }
    fun mean(i:Int)=(channels[i][best]/coverage[best]+.5).toInt().coerceIn(0,255)
    return android.graphics.Color.rgb(mean(0),mean(1),mean(2))
}

private data class Swatch(val day:LocalDate,val ref:String,val ink:Color,val aspect:Float)

// A manually chosen calendar cover is a copy. Resolve just the current picture,
// against records from its own day. Never use a different day's matching bytes.
internal suspend fun LocalPhotos.coverOrigin(ref:String,rows:List<CalendarRecord>):PhotoOrigin? {
    val direct=rows.filter{ref in it.pictureRefs()}.distinctBy {it.sourceKey}
    if(direct.isNotEmpty())return direct.singleOrNull()?.let {PhotoOrigin(it.sourceKey,ref)}
    if(rows.isEmpty())return null
    return withContext(Dispatchers.IO){
        val fingerprint=try {original(ref).photoKey()} catch(_:java.io.IOException){return@withContext null}
            catch(_:IllegalArgumentException){return@withContext null}
        var match:PhotoOrigin?=null
        for(row in rows) {
            ensureActive()
            val original=resolveBookmark(row.pictureRefs(),fingerprint) ?: continue
            val candidate=PhotoOrigin(row.sourceKey,original)
            if(match!=null && match!=candidate)return@withContext null
            match=candidate
        }
        match
    }
}

@Composable internal fun MonthColors(fronts:List<Pair<LocalDate,String>>,photos:LocalPhotos,
    records:(LocalDate,String)->List<CalendarRecord> ={_,_->emptyList()},visit:((LocalDate)->Unit)?=null) {
    val samples by key(fronts,photos) {
        produceState<List<Swatch>>(emptyList()){
            value=withContext(Dispatchers.Default){
                fronts.mapNotNull { (date,ref) ->
                    ensureActive()
                    val small=try { photos.decode(ref,48) } catch(e:CancellationException){throw e}
                        catch(_:Exception){null} ?: return@mapNotNull null
                    try { photoInk(small)?.let{Swatch(date,ref,Color(it),small.width.toFloat()/small.height)} } finally {small.recycle()}
                }
            }
        }
    }
    val panelMonth=fronts.firstOrNull()?.first?.withDayOfMonth(1)
    var expanded by rememberSaveable(panelMonth){mutableStateOf(false)}
    if(samples.isEmpty())return
    Row(Modifier.fillMaxWidth().clip(CircleShape).clickable{expanded=true}.padding(horizontal=13.dp).heightIn(min=40.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
        Text("本月拾色",style=MaterialTheme.typography.labelMedium,color=SecondaryInk)
        Row(Modifier.weight(1f).height(21.dp),horizontalArrangement=Arrangement.spacedBy(1.dp,Alignment.End)){
            samples.forEachIndexed {i,s ->
                Canvas(Modifier.weight(1f,fill=false).width(34.dp).fillMaxHeight()){
                    val c=drawContext.canvas.nativeCanvas
                    val save=c.save()
                    c.scale(size.width/20f,size.height/20f)
                    c.rotate(if(i%2==0)-3f else 2f,10f,10f)
                    val paint=android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
                    paint.color=lerp(s.ink,Ink,.055f).toArgb()
                    val shape=android.graphics.Path().apply{
                        moveTo(3f,3f);quadTo(10f,1f,20f,2f);lineTo(17f,17f)
                        quadTo(6f,19f,0f,18f);lineTo(1.5f,12f);close()
                    }
                    c.drawPath(shape,paint)
                    c.restoreToCount(save)
                }
            }
        }
        JournalIcon(JournalIcons.Forward,null,Modifier.size(14.dp))
    }
    if(expanded)ColorAlbum(samples,photos,records,visit){expanded=false}
}

@Composable private fun ColorAlbum(samples:List<Swatch>,photos:LocalPhotos,
    records:(LocalDate,String)->List<CalendarRecord>,visit:((LocalDate)->Unit)?,back:()->Unit){
    val pager=rememberPagerState(pageCount={samples.size})
    val rail=rememberLazyListState()
    val scope=rememberCoroutineScope()
    val focus=samples[pager.currentPage.coerceIn(0,samples.lastIndex)]
    val tint by animateColorAsState(focus.ink,label="照片主色")
    val group=remember(samples){samples.map{it.ref}.distinct()}
    var viewing by rememberSaveable {mutableStateOf<String?>(null)}
    var calendar by rememberSaveable { mutableStateOf(false) }
    var playing by remember {mutableStateOf(false)}
    val lifecycle=LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle){
        val observer=LifecycleEventObserver{_,event -> if(event==Lifecycle.Event.ON_PAUSE)playing=false}
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(pager,rail){
        launch { pager.interactionSource.interactions.collect {if(it is DragInteraction.Start) playing=false} }
        rail.interactionSource.interactions.collect {if(it is DragInteraction.Start) playing=false}
    }
    LaunchedEffect(playing){
        if(!playing)return@LaunchedEffect
        try {
            if(pager.settledPage==samples.lastIndex)pager.scrollToPage(0)
            while(playing){
                delay(3200L)
                if(!playing || pager.settledPage>=samples.lastIndex) break
                pager.animateScrollToPage(pager.settledPage+1)
            }
        } finally { playing=false }
    }
    LaunchedEffect(pager.settledPage){
        val index=pager.settledPage
        val info=rail.layoutInfo
        val tile=info.visibleItemsInfo.firstOrNull()?.size ?: return@LaunchedEffect
        rail.animateScrollToItem(index,-((info.viewportSize.width-tile)/2-info.beforeContentPadding).coerceAtLeast(0))
    }
    JournalFullScreen(back,background=lerp(Paper,tint,.08f)){
        FeatureTip(Tip.Colors)
        PanelHeading("${focus.day.monthValue} 月拾色",back){
            RaisedIconAction({playing=false;calendar=true}) {
                JournalIcon(JournalIcons.Calendar,"拾色月历",Modifier.size(20.dp))
            }
            if(samples.size>1) RaisedIconAction({playing=!playing},enabled=playing || !pager.isScrollInProgress) {
                JournalIcon(if(playing)JournalIcons.Pause else JournalIcons.Play,
                    if(playing)"暂停拾色" else if(pager.settledPage==samples.lastIndex)"重新播放" else "播放本月拾色",
                    Modifier.size(19.dp))
            }
        }
        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)){
            val compact=maxHeight<430.dp
            Column(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(
                lerp(Paper,tint,.08f),lerp(CardPaper,tint,.22f),lerp(Paper,tint,.08f))))){
                HorizontalPager(pager,Modifier.weight(1f).fillMaxWidth(),pageSpacing=12.dp,
                    contentPadding=PaddingValues(horizontal=22.dp),key={samples[it].day.toEpochDay()}){i->
                    val sample=samples[i]
                    val image by produceState<Bitmap?>(null,sample.ref){value=photos.decode(sample.ref,1100)}
                    BoxWithConstraints(Modifier.fillMaxSize(),contentAlignment=Alignment.Center){
                        val ratio=image?.let { it.width.toFloat()/it.height } ?: sample.aspect
                        val margin=if(compact)8.dp else 12.dp
                        val footer=if(compact)48.dp else 80.dp
                        val available=(maxHeight-footer-margin-22.dp).coerceAtLeast(1.dp)
                        val maxPaper=minOf(maxWidth,450.dp)
                        val width=(available*ratio+margin*2).coerceIn(minOf(205.dp,maxPaper),maxPaper)
                        val photoHeight=minOf(available,((width-margin*2)/ratio).coerceAtLeast(1.dp))
                        Surface(Modifier.width(width),shape=RoundedCornerShape(10.dp),
                            color=Color(0xfffffefb),shadowElevation=4.dp){
                            Column(Modifier.padding(start=margin,top=margin,end=margin)){
                                Box(Modifier.fillMaxWidth().height(photoHeight)
                                    .clip(RoundedCornerShape(3.dp)).background(lerp(CardPaper,sample.ink,.055f))
                                    .clickable(onClickLabel="查看原图"){playing=false;viewing=sample.ref},
                                    contentAlignment=Alignment.Center){
                                    image?.let {Image(it.asImageBitmap(),"查看${sample.day.dayOfMonth}日原图",Modifier.fillMaxSize())}
                                }
                                val dayLink=if(visit==null) Modifier else Modifier
                                    .clickable(onClickLabel="回到当天"){playing=false;back();visit(sample.day)}
                                    .semantics {contentDescription="查看${sample.day.dayOfMonth}日记录"}
                                ColorSignature(sample,Modifier.fillMaxWidth().height(footer).then(dayLink),compact || width<262.dp)
                            }
                        }
                    }
                }
                Text("${pager.currentPage+1}  /  ${samples.size}",Modifier.align(Alignment.CenterHorizontally).padding(bottom=4.dp),
                    color=SecondaryInk,style=MaterialTheme.typography.labelMedium)
                LazyRow(Modifier.fillMaxWidth().padding(bottom=if(compact)6.dp else 24.dp),state=rail,
                    contentPadding=PaddingValues(horizontal=22.dp,vertical=5.dp),
                    horizontalArrangement=Arrangement.spacedBy(9.dp)){
                    itemsIndexed(samples,key={_,sample->sample.day.toEpochDay()}){i,sample->
                        val active=i==pager.currentPage
                        val edge=RoundedCornerShape(15.dp)
                        Column(Modifier.width(if(compact)46.dp else 60.dp).clip(edge)
                            .clickable{playing=false;scope.launch{pager.animateScrollToPage(i)}}
                            .semantics{contentDescription="选中${sample.day.dayOfMonth}日"}
                            .then(if(active)Modifier.border(2.dp,Ink,edge) else Modifier)
                            .padding(4.dp).clip(RoundedCornerShape(11.dp)).background(CardPaper)){
                            if(!compact) PhotoThumbnail(photos,sample.ref,Modifier.fillMaxWidth().aspectRatio(1f))
                            Spacer(Modifier.fillMaxWidth().height(if(compact)28.dp else 17.dp).background(sample.ink))
                        }
                    }
                }
            }
        }
        if(calendar) {
            val shades=remember(samples){ samples.associate { it.day to it.ink.toArgb() } }
            ColorCalendar(shades,{calendar=false}) { day ->
                calendar=false
                val index=samples.indexOfFirst{it.day==day}
                if(index>=0) scope.launch { pager.scrollToPage(index) }
            }
        }
        viewing?.let{ref->
            PhotoViewer(photos,ref,group,showSource=true,resolveSource={selected->
                val day=if(selected==focus.ref)focus.day else samples.firstOrNull{it.ref==selected}?.day
                day?.let {photos.coverOrigin(selected,records(it,selected))}
            }){viewing=null}
        }
    }
}

@Composable private fun ColorSignature(sample:Swatch,modifier:Modifier,small:Boolean){
    val painter=remember{PalettePainter()}
    Box(modifier){
        Canvas(Modifier.matchParentSize()){
            painter.draw(drawContext.canvas.nativeCanvas,size.width,size.height,sample.ink.toArgb())
        }
        Row(Modifier.align(Alignment.CenterStart).padding(start=5.dp,bottom=if(small)7.dp else 12.dp),
            horizontalArrangement=Arrangement.spacedBy(10.dp)){
            Text(sample.day.format(DateTimeFormatter.ofPattern("MM.dd")),modifier=Modifier.alignByBaseline(),
                fontFamily=journalSerif,fontWeight=FontWeight.SemiBold,fontSize=if(small)18.sp else 24.sp,
                color=Color(0xff393533))
            if(!small)Text("星期"+"一二三四五六日"[sample.day.dayOfWeek.value-1],modifier=Modifier.alignByBaseline(),
                style=MaterialTheme.typography.labelMedium,color=SecondaryInk)
        }
    }
}

// An ink sample painted by the same sleepy character as the writing companion.
internal class PalettePainter:MochiBrush(){
    fun draw(c:android.graphics.Canvas,w:Float,h:Float,color:Int)=with(c){
        val save=save()
        val k=minOf(h/210f,w/630f)
        translate(w-k*510f,(h-k*200f)/2)
        scale(k,k)
        val pigment=color.toLong()
        val left=520f-w/k
        // Let the bristles trail right under the date, with a few dry gaps at the left.
        fill(pigment){
            moveTo(left+34f,138f)
            cubicTo(left+100f,132f,155f,125f,240f,139f)
            quadTo(257f,147f,235f,157f)
            cubicTo(105f,143f,left+163f,164f,left+9f,158f)
            lineTo(left+53f,152f);lineTo(left+4f,150f);lineTo(left+72f,142f)
            lineTo(left+16f,144f)
        }
        line(pigment,2.6f){moveTo(left+45f,164f);quadTo(left+141f,164f,84f,155f)}
        line(pigment,1.7f){moveTo(left+5f,161f);lineTo(left+39f,161f)}
        save()
        translate(174f,-115f)
        head(tilt=-6f,dx=-28f,dy=7f)
        restore()
        save()
        translate(435f,49f)
        rotate(19f)
        box(-5f,-40f,11f,22f,5f,0xff56545a)
        fill(0xff56545a){
            moveTo(-60f,-2f);cubicTo(-60f,-39f,57f,-39f,58f,1f)
            quadTo(58f,18f,0f,15f);quadTo(-58f,16f,-60f,-2f)
        }
        restore()
        line(0xffb38156,14f){moveTo(265f,129f);lineTo(337f,56f)}
        line(0xff898b91,19f){moveTo(262f,132f);lineTo(277f,117f)}
        fill(pigment){moveTo(270f,140f);quadTo(263f,159f,219f,151f);quadTo(247f,122f,254f,124f)}
        save()
        translate(302f,95f)
        scale(1.45f,1.45f)
        paw(0f,0f,21f)
        restore()
        paw(425f,173f,-7f)
        restoreToCount(save)
    }
}
