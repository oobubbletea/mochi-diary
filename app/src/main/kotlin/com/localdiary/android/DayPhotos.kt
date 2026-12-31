package com.localdiary.android

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.localdiary.android.data.*
import java.time.*
import kotlinx.coroutines.*

import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import java.time.format.DateTimeFormatter

internal data class DayPhoto(val ref:String,val source:CalendarRecord,val stamp:ZonedDateTime?,val order:LocalTime,val voice:String?=null)

internal suspend fun dayPhotos(rows:List<CalendarRecord>,photos:LocalPhotos,
    ownerDays:Map<String,LocalDate>?=null)=withContext(Dispatchers.IO) {
    val seen=hashSetOf<String>()
    buildList {
        for(row in rows) {
            val sound=row.photoVoices()
            for(ref in row.pictureRefs()) {
                ensureActive()
                if(ref in sound.values)continue
                if(ownerDays!=null && ownerDays[ref]!=row.day)continue
                if(!seen.add(ref)||!photos.readableImage(ref))continue
                val stamp=photos.capture(ref).time
                add(DayPhoto(ref,row,stamp,stamp?.toLocalTime()?:row.time,sound[ref]))
            }
        }
    }.sortedWith(compareBy<DayPhoto>{it.stamp?.toLocalDate()?:it.source.day}.thenBy{it.order})
}

// Keep the first record's caption, voice and postcard even when the same
// attachment also appears in a newer record. Publish only complete days, so
// an older capture timestamp cannot move a thumbnail under the user's finger.
internal suspend fun monthPhotos(rows:List<CalendarRecord>,photos:LocalPhotos,
    onProgress:suspend (List<DayPhoto>)->Unit):List<DayPhoto> = withContext(Dispatchers.IO) {
    val owners=HashMap<String,LocalDate>()
    val days=rows.filter { row->
        ensureActive()
        val refs=row.pictureRefs()
        for(ref in refs)owners.putIfAbsent(ref,row.day)
        refs.isNotEmpty()
    }.groupBy { it.day }.toSortedMap(reverseOrder()).values
    val result=ArrayList<DayPhoto>()
    var published=0
    for((index,records) in days.withIndex()){
        ensureActive()
        result+=dayPhotos(records,photos,owners).sortedBy { it.order }
        if(index<days.size-1 && result.isNotEmpty() && (published==0 || result.size-published>=24)){
            ensureActive()
            onProgress(result.toList())
            published=result.size
        }
    }
    result
}

// Only visible thumbnails need a postcard lookup. The candidate keys already
// belong to this record, so identical photos in different records do not mix.
internal suspend fun LocalPhotos.albumNote(ref:String,keys:Set<String>):Boolean=withContext(Dispatchers.IO) {
    try {
        val file=original(ref)
        val prefix="${file.length()}:"
        keys.any { it.startsWith(prefix) } && file.photoKey() in keys
    } catch(_:java.io.IOException){false}
      catch(_:IllegalArgumentException){false}
}

private data class AlbumPage(val photos:List<DayPhoto>?=null,val loading:Boolean=true)

@Composable internal fun DayPhotos(date:LocalDate,days:Map<LocalDate,List<CalendarRecord>>,photos:LocalPhotos,close:()->Unit,open:(CalendarRecord)->Unit,initialMonthly:Boolean){
    val jump=LocalOpenPhotoSource.current
    fun visit(row:CalendarRecord,ref:String) {
        if(jump==null)open(row) else jump(row.id,row.kind==RecordKind.Diary,ref)
    }
    val initial=YearMonth.from(date)
    var monthly by rememberSaveable(date){mutableStateOf(initialMonthly)}
    var chosen by rememberSaveable(date){mutableStateOf(initial.toString())}
    val month=YearMonth.parse(chosen)
    val months=remember(days,initial) {
        (days.filterValues { rows -> rows.any {it.pictureRefs().isNotEmpty()} }.keys.map{YearMonth.from(it)}+initial).distinct().sorted()
    }
    val rows=remember(days,monthly,month,date) {
        if(!monthly) days[date].orEmpty()
        else days.filterKeys { YearMonth.from(it)==month }.values.flatten()
    }
    val page by key(month,monthly,rows,photos) { produceState(AlbumPage()) {
        val items=if(monthly)monthPhotos(rows,photos){ value=AlbumPage(it) } else dayPhotos(rows,photos)
        value=AlbumPage(items,loading=false)
    } }
    val pictures=page.photos
    var viewing by rememberSaveable {mutableStateOf<RecordPhoto?>(null)}
    var turnOver by rememberSaveable {mutableStateOf(false)}
    fun view(photo:DayPhoto, back:Boolean){
        turnOver=back
        viewing=RecordPhoto(photo.ref,photo.source.day,photo.source.kind,photo.source.sourceKey,voice=photo.voice)
    }
    val db=LocalAnnualDatabase.current ?: (photos.context.applicationContext as DiaryApplication).database
    val notes by remember(db){db.keepsakes().postcardNotes()}.collectAsState(emptyList())
    val written=remember(notes) {
        val index=mutableMapOf<String,MutableSet<String>>()
        for(note in notes) {
            val owner=note.recordKeys.singleOrNull() ?: continue
            val key=note.sourcePhotoKey ?: continue
            index.getOrPut(owner){mutableSetOf()}.add(key)
        }
        index
    }
    var compare by rememberSaveable { mutableStateOf(false) }
    var booth by rememberSaveable {mutableStateOf(false)}
    JournalPage("照片回顾",close,{
        TextButton({compare=true},enabled=!page.loading) {Text("今昔对比")}
    }) {
        if (!pictures.isNullOrEmpty()) FeatureTip(Tip.DayPhotos)
        val all=pictures.takeUnless { page.loading }
        if(booth)BoothSession(all,photos,month){booth=false}
        if(compare) PhotoCompare(photos, preferred=all.orEmpty().map { it.ref },
            owners=all.orEmpty().associate { it.ref to it.source.sourceKey }) { compare=false }
        DayAlbumGrid(date,monthly,month,months,pictures,photos,written,{monthly=it},{chosen=it.toString()},{booth=true},::view,{visit(it.source,it.ref)},page.loading)
    }
    viewing?.let { opened ->
        val gallery=remember(pictures,opened) {
            pictures?.mapNotNull { photo ->
                val row=photo.source
                if(photo.ref==opened.ref && row.sourceKey!=opened.source) null
                else RecordPhoto(photo.ref,row.day,row.kind,row.sourceKey,voice=photo.voice)
            }
        }
        val pages=rememberViewerPages(opened,gallery,page.loading) ?: return@let
        AlbumViewer(photos,opened,pages,startOnBack=turnOver,onSource={ selected ->
            viewing=null
            days[selected.day]?.find { it.sourceKey==selected.source && selected.ref in it.pictureRefs() }
                ?.let { visit(it,selected.ref) }
        }){viewing=null}
    }
}

@Composable internal fun DayAlbumGrid(date:LocalDate,monthly:Boolean,month:YearMonth,months:List<YearMonth>,
    all:List<DayPhoto>?,photos:LocalPhotos,written:Map<String,Set<String>>,setMonthly:(Boolean)->Unit,
    setMonth:(YearMonth)->Unit,booth:()->Unit,view:(DayPhoto,Boolean)->Unit,visit:(DayPhoto)->Unit,loading:Boolean=false) {
    var choosing by rememberSaveable { mutableStateOf(false) }
    if(choosing)YearMonthPicker(month,{choosing=false}){setMonth(it);choosing=false}
    val grid=key(date,monthly,month){rememberLazyGridState()}
    BoxWithConstraints(Modifier.fillMaxSize()){
        val scale=LocalDensity.current.fontScale.coerceIn(1f,2f)
        val short=maxHeight<(300*scale).dp
        val inline=short && maxWidth>=(340+80*scale).dp
        val columns=when {
            (!loading && all?.size==1) || maxWidth<(220*scale).dp -> 1
            short && maxWidth>=(420*scale).dp -> 3
            else -> 2
        }
        @Composable fun period(modifier:Modifier) {
            if(monthly) {
                val before=months.lastOrNull{it<month}
                val after=months.firstOrNull{it>month}
                Row(modifier,verticalAlignment=Alignment.CenterVertically) {
                    MonthHeading("${month.year}年${month.monthValue}月","选择月份",MaterialTheme.typography.titleMedium){choosing=true}
                    CalendarArrow(false,"向前翻月",before!=null){before?.let(setMonth)}
                    CalendarArrow(true,"向后翻月",after!=null){after?.let(setMonth)}
                }
            } else Text(date.format(fullDateFormat),modifier,style=MaterialTheme.typography.titleMedium)
        }
        @Composable fun controls() {
            Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(if(short) 6.dp else 12.dp)) {
                @Composable fun modes(modifier:Modifier) {
                    JournalSegments(listOf(false,true),monthly,{if(it)"按月看" else "当天"},modifier,onChoice=setMonthly)
                }
                if(inline)Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,
                    horizontalArrangement=Arrangement.spacedBy(16.dp)){
                    modes(Modifier.weight(.42f))
                    period(Modifier.weight(.58f))
                } else {
                    modes(Modifier.fillMaxWidth())
                    period(Modifier.fillMaxWidth())
                }
                if(loading && !all.isNullOrEmpty()) Box(Modifier.fillMaxWidth().height(48.dp),contentAlignment=Alignment.Center) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                } else if(!all.isNullOrEmpty())Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                    val style=MaterialTheme.typography.bodySmall
                    Text("${all.size} 张照片",Modifier.weight(1f),style=style,color=SecondaryInk,maxLines=1,
                        autoSize=TextAutoSize.StepBased(10.sp,style.fontSize,.5.sp))
                    if(monthly)Row(Modifier.heightIn(min=48.dp).clip(CircleShape).clickable(role=androidx.compose.ui.semantics.Role.Button,onClick=booth)
                        .padding(horizontal=10.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                        Image(androidx.compose.ui.res.painterResource(R.drawable.drink_booth_snap),null,Modifier.size(32.dp))
                        Text("拍贴机",style=MaterialTheme.typography.labelLarge,color=MaterialTheme.colorScheme.primary,maxLines=1)
                    }
                }
            }
        }
        // Keep the usual portrait controls fixed. With little height the
        // controls and thumbnails must share a single scrollable viewport.
        Column(Modifier.fillMaxSize(),verticalArrangement=Arrangement.spacedBy(12.dp)) {
            if(!short)controls()
            if(all==null) {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())){
                    if(short)controls()
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                return@Column
            }
            LazyVerticalGrid(columns=GridCells.Fixed(columns),state=grid,modifier=Modifier.fillMaxWidth().weight(1f),
                horizontalArrangement=Arrangement.spacedBy(12.dp),verticalArrangement=Arrangement.spacedBy(if(short) 8.dp else 16.dp)) {
                if(short)item(key="filters",span={GridItemSpan(maxLineSpan)}) { controls() }
                if(all.isEmpty())item(span={GridItemSpan(maxLineSpan)}) {
                    JournalEmptyState(if(monthly)"这个月还没有照片" else "当天还没有照片","",JournalIcons.Photo)
                }
                items(all.size,key={all[it].ref}){i->
                    val photo=all[i]
                    Column {
                        Box(Modifier.fillMaxWidth(),contentAlignment=Alignment.Center) {
                            PhotoThumbnail(photos,photo.ref,Modifier.heightIn(max=if(all.size==1) 410.dp else 255.dp).clip(personalCard).clickable(onClickLabel="查看照片"){view(photo,false)},usePhotoAspect=true)
                            val keys=written[photo.source.sourceKey]
                            val hasNote=if(keys.isNullOrEmpty())false else key(keys,photo,photos) {
                                produceState(false){value=photos.albumNote(photo.ref,keys)}.value
                            }
                            if(hasNote) IconButton({view(photo,true)},Modifier.align(Alignment.TopEnd)){
                                Box(Modifier.size(32.dp).background(CardPaper,CircleShape),contentAlignment=Alignment.Center){
                                    JournalIcon(JournalIcons.Envelope,"查看照片背面留言",Modifier.size(20.dp))
                                }
                            }
                        }
                        Row(Modifier.fillMaxWidth().clip(CircleShape).clickable {visit(photo)}.padding(horizontal=5.dp,vertical=10.dp),
                            verticalAlignment=Alignment.CenterVertically) {
                            Text((if(monthly)photo.source.day.format(DateTimeFormatter.ofPattern("M月d日")) else photo.order.format(DateTimeFormatter.ofPattern("HH:mm")))+" · "+photo.source.kind.label,Modifier.weight(1f),style=MaterialTheme.typography.labelMedium)
                            if(photo.voice!=null)JournalIcon(JournalIcons.Audio,"照片有录音",Modifier.size(17.dp).padding(end=2.dp))
                            JournalIcon(JournalIcons.Forward,"打开原记录",Modifier.size(16.dp),tint=SecondaryInk)
                        }
                    }
                }
            }
        }
    }
}
