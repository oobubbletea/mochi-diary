package com.localdiary.android

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import com.localdiary.android.data.*
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collectLatest
import androidx.compose.foundation.lazy.LazyRow

internal data class PrintInfo(val ref:String, val day:LocalDate?, val site:Pair<Double,Double>?=null,
                              val usesRecordDate:Boolean=false,val owner:String?=null)
internal fun List<PrintInfo>.companionsOf(photo:PrintInfo?, preferred:List<String>):List<Pair<String,List<PrintInfo>>> {
    val prior=preferred.toHashSet()
    val choices=filterNot { it.ref==photo?.ref }
    val (here,rest)=choices.partition { photo?.site!=null && it.site==photo.site }
    // Small GPS offsets are common on repeat visits. Suggest these separately,
    // without changing the user's map groups or merging the places.
    val (nearby,elsewhere)=rest.partition { row ->
        val from=photo?.site
        val to=row.site
        from!=null && to!=null && nearSite(from,to)
    }
    val (near,remaining)=elsewhere.partition { it.ref in prior }
    val day=photo?.day
    val (anniversaries,others)=remaining.partition { row ->
        val date=row.day
        day!=null && date!=null && date.year!=day.year &&
            date.month==day.month && date.dayOfMonth==day.dayOfMonth
    }
    return buildList {
        if(here.isNotEmpty())add("同一地点" to here)
        if(nearby.isNotEmpty())add("附近 100 米内" to nearby)
        if(near.isNotEmpty())add("当前相册" to near)
        if(day!=null && anniversaries.isNotEmpty())add("历年的${day.monthValue}月${day.dayOfMonth}日" to anniversaries)
        others.groupBy { it.day?.let(YearMonth::from) }.forEach { (m,items) ->
            add((if(m==null)"其他照片" else "${m.year}年${m.monthValue}月") to items)
        }
    }
}

private fun nearSite(a:Pair<Double,Double>,b:Pair<Double,Double>):Boolean {
    if(kotlin.math.abs(a.first-b.first)>.001)return false
    val meters=FloatArray(1)
    android.location.Location.distanceBetween(a.first,a.second,b.first,b.second,meters)
    return meters[0]<=100f
}

internal fun LocalPhotos.hasAlbumImage(ref:String)=runCatching {
    original(ref).isFile && isImage(ref)
}.getOrDefault(false)

private data class ComparisonBoard(val first:ComparisonPick?=null,val second:ComparisonPick?=null,
    val ordered:Boolean=false):java.io.Serializable

@Composable internal fun PhotoCompare(photos:LocalPhotos, initial:ComparisonStart?=null,
    preferred:List<String> = emptyList(), owners:Map<String,String> = emptyMap(),
    memory:MemoryComparison?=null, close:()->Unit) {
    val db=LocalAnnualDatabase.current ?: (LocalContext.current.applicationContext as DiaryApplication).database
    var refresh by remember { mutableIntStateOf(0) }
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_STOP){ refresh++ }
    val index by produceState<ComparisonCatalog?>(null,db,photos,owners,initial,refresh) {
        val extra=when(initial?.owner?.substringBefore('/')) {
            "history" -> arrayOf("diary_history")
            "favorite" -> arrayOf("keepsakes")
            else -> emptyArray()
        }
        db.invalidationTracker.createFlow("diary_entries","thoughts",*extra).collectLatest {
            value=comparisonCatalog(db,photos,owners,initial)
        }
    }
    var board by rememberSaveable(initial,memory){
        mutableStateOf(memory?.let { ComparisonBoard(it.before,it.after,ordered=true) })
    }
    val dateSetting=rememberSaveable(initial){ mutableStateOf(true) }
    val navigation=androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    fun back() {
        val current=board
        when {
            current?.second!=null && memory!=null -> close()
            current?.second!=null -> board=ComparisonBoard(current.first)
            initial==null && current?.first!=null -> board=ComparisonBoard()
            else -> close()
        }
    }
    JournalPage("今昔对比",::back,{ if(board?.first!=null) TextButton({board=ComparisonBoard()}) {Text("重选")} }) {
        FeatureTip(Tip.Compare)
        val catalog=index
        if(catalog==null){LinearProgressIndicator(Modifier.fillMaxWidth());return@JournalPage}
        val state=board ?: ComparisonBoard(initial?.let {
            catalog.initial(it)?.pick() ?: ComparisonPick(it.ref,it.owner,null)
        }).also { start -> SideEffect { board=start } }
        val a=catalog.resolve(state.first)
        val b=catalog.resolve(state.second)
        if(a!=null && b!=null) {
            key(a.pick(),b.pick()) {
                ComparisonPair(a,b,photos,ordered=state.ordered,db=db,choices=catalog.choices,preferred=preferred,dateSetting=dateSetting,
                    replace={left,right -> board=ComparisonBoard(left,right,ordered=true)})
            }
        }else{
            // If an owner disappeared, keep the other photo in its original
            // slot. Never let another diary silently take the missing slot.
            val kept=a ?: b
            val missing=(a==null && state.first!=null) || state.second!=null
            navigation.SaveableStateProvider(if(kept==null)"start" else "next") {
                ComparisonPicker(photos,catalog.choices,preferred,kept,missing) { next ->
                    board=when {
                        a!=null -> ComparisonBoard(a.pick(),next.pick(),state.ordered)
                        b!=null -> ComparisonBoard(next.pick(),b.pick(),state.ordered)
                        else -> ComparisonBoard(next.pick())
                    }
                }
            }
        }
    }
}

@Composable private fun ColumnScope.ComparisonPicker(photos:LocalPhotos,list:List<PrintInfo>,preferred:List<String>,
    a:PrintInfo?,missing:Boolean=false,choose:(PrintInfo)->Unit) {
    val first=a?.ref
    val months=remember(list,first) {
        if(list.size<30)emptyList() else list.asSequence().filter { it.ref!=first }
            .mapNotNull { it.day?.let(YearMonth::from) }.distinct().toList()
    }
    var filter by rememberSaveable(first){mutableStateOf<String?>(null)}
    val selectedMonth=filter?.takeIf { saved->months.size>1 && months.any {it.toString()==saved} }
    if(filter!=null && selectedMonth==null) SideEffect{filter=null}
    val groups=remember(list,a,preferred,selectedMonth) {
        val month=selectedMonth?.let(YearMonth::parse)
        val subset=if(month==null)list else list.filter { it.day?.let(YearMonth::from)==month }
        subset.companionsOf(a,preferred)
    }
    ComparisonViewport(heading = {
        Row(Modifier.fillMaxWidth().background(Paper,personalCard).padding(14.dp),
            horizontalArrangement=Arrangement.spacedBy(14.dp),verticalAlignment=Alignment.CenterVertically) {
            if(a!=null)PhotoThumbnail(photos,a.ref,Modifier.size(64.dp).clip(journalFieldShape))
            else JournalIcon(JournalIcons.Photo,null,Modifier.size(30.dp))
            Column(verticalArrangement=Arrangement.spacedBy(4.dp)) {
                Text(if(missing)"照片已变更，请重新选择" else if(a==null)"选第一张照片" else "再选一张照片",style=MaterialTheme.typography.titleSmall)
                a?.day?.let { QuietText("记录于  "+it.format(fullDateFormat)) }
            }
        }
        if(months.size>1)key(first) {
            LazyRow(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                items(months.size+1) { i ->
                    val month=months.getOrNull(i-1)
                    val active=selectedMonth==month?.toString()
                    Surface(onClick={filter=month?.toString()},shape=CircleShape,
                        color=if(active)DateWash else Paper,contentColor=if(active)DateAccent else SecondaryInk) {
                        Text(if(month==null)"全部" else "${month.year}年${month.monthValue}月",
                            Modifier.padding(horizontal=14.dp,vertical=10.dp),style=MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
    }) {
        if(groups.isEmpty()) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                JournalEmptyState("还需要更多照片","",JournalIcons.Photo)
            }
        } else key(first,selectedMonth) {
            val preview = rememberPhotoPreview(photos, { ref ->
                PreviewCheck(false, label="选择这张照片") { list.firstOrNull { it.ref==ref }?.let(choose) }
            }) { groups.flatMap { (_, rows) -> rows.map { it.ref } } }
            LazyVerticalGrid(GridCells.Fixed(3),horizontalArrangement=Arrangement.spacedBy(6.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                groups.forEach { (heading,rows) ->
                    val monthHeading=rows.firstOrNull()?.day?.let { heading=="${it.year}年${it.monthValue}月" }==true
                    if(selectedMonth==null || !monthHeading) item(span={GridItemSpan(maxLineSpan)}) {
                        Text(heading,Modifier.padding(vertical=8.dp),style=MaterialTheme.typography.titleSmall)
                    }
                    itemsIndexed(rows,key={_,photo->photo.ref}) { index,photo ->
                        Box(Modifier.aspectRatio(.9f).clip(journalFieldShape).background(Paper).semantics {
                            contentDescription=photo.day?.format(fullDateFormat).orEmpty()+"的照片，第 ${index+1} 张"
                        }.clickable {
                            choose(photo)
                        }) {
                            PhotoThumbnail(photos,photo.ref,Modifier.fillMaxSize())
                            PhotoPreviewButton("$heading 第 ${index+1} 张") { preview(photo.ref) }
                            photo.day?.takeIf { index%3==0 || rows[index-1].day!=it }?.let { date ->
                                Text(date.compactDate(),Modifier.align(Alignment.TopStart).padding(5.dp)
                                    .background(Ink.copy(alpha=.65f),CircleShape).padding(horizontal=7.dp,vertical=2.dp),
                                    color=Color.White,style=MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }
        }
    }
}

private data class ComparedImage(val photo:PrintInfo,val image:ImageBitmap?,val stamp:String?)

@Composable internal fun ColumnScope.ComparisonPair(a:PrintInfo,b:PrintInfo,photos:LocalPhotos,ordered:Boolean=false,
    db:DiaryDatabase?=null,choices:List<PrintInfo> = emptyList(),preferred:List<String> = emptyList(),
    dateSetting:MutableState<Boolean>?=null,replace:((ComparisonPick,ComparisonPick)->Unit)?=null) {
    var retry by remember { mutableIntStateOf(0) }
    var wasAway by remember { mutableStateOf(false) }
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_STOP) { wasAway=true }
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
        if(wasAway) { wasAway=false;retry++ }
    }
    val pair by key(photos,a.pick(),b.pick(),retry) { produceState<List<ComparedImage>?>(null) {
        value=listOf(a,b).map { item ->
            val stamp=photos.comparisonStamp(item)
            val taken=photos.capture(item.ref).time?.toLocalDate()
            val image=stamp?.let { photos.decode(item.ref,1600) }
            val stable=if(image!=null && stamp==photos.comparisonStamp(item))image.asImageBitmap() else null
            ComparedImage(item.copy(day=taken?:item.day,usesRecordDate=taken==null && item.day!=null),stable,stamp)
        }
    } }
    var swapped by rememberSaveable(a.ref,b.ref){mutableStateOf(false)}
    var fill by rememberSaveable {mutableStateOf(false)}
    var card by rememberSaveable { mutableStateOf(false) }
    var changingLeft by rememberSaveable { mutableStateOf<Boolean?>(null) }
    val raw=pair
    if(raw==null){LinearProgressIndicator(Modifier.fillMaxWidth());return}
    val loaded=if(ordered)raw else raw.sortedBy {it.photo.day}
    val (left,right)=if(swapped)loaded.reversed() else loaded
    fun original(side:ComparedImage)=if(side.photo.ref==a.ref)a else b
    val dates=loaded.mapNotNull {it.photo.day}
    val changing=changingLeft
    if(changing!=null && replace!=null) {
        val kept=original(if(changing)right else left)
        JournalPage(if(changing)"更换左图" else "更换右图",{changingLeft=null},{}) {
            ComparisonPicker(photos,choices,preferred,kept) { picked ->
                changingLeft=null
                if(picked.ref!=original(if(changing)left else right).ref) {
                    if(changing)replace(picked.pick(),kept.pick()) else replace(kept.pick(),picked.pick())
                }
            }
        }
    }
    if(left.image==null || right.image==null) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),horizontalAlignment=Alignment.CenterHorizontally){
            JournalEmptyState("照片暂不可用","",JournalIcons.Photo)
            TextButton({retry++}){Text("重新加载")}
            if(replace!=null && (left.image!=null || right.image!=null))TextButton({changingLeft=left.image==null}){
                Text(if(left.image==null)"更换左图" else "更换右图")
            }
        }
        return
    }
    if(card) CompareCard(left.image.asAndroidBitmap(),right.image.asAndroidBitmap(),left.photo.day,right.photo.day,
        valid={ db!=null && db.comparisonCurrent(photos,listOf(a,b),raw.map { checkNotNull(it.stamp) }) },
        dateSetting=dateSetting) {card=false}
    ComparisonViewport(heading = {
        Text(dayGap(dates.firstOrNull(),dates.getOrNull(1))?:"日期不详",
            style=MaterialTheme.typography.titleLarge,modifier=Modifier.align(Alignment.CenterHorizontally))
        Row(Modifier.fillMaxWidth(), horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            listOf(left,right).forEachIndexed { i, photo ->
                val option=if(replace==null)Modifier else Modifier.clip(journalFieldShape)
                    .clickable{changingLeft=i==0}.heightIn(min=44.dp)
                Row(Modifier.weight(1f).then(option),verticalAlignment=Alignment.CenterVertically,
                    horizontalArrangement=Arrangement.spacedBy(6.dp,if(i==0)Alignment.Start else Alignment.End)) {
                    if(replace!=null && i==0)JournalIcon(JournalIcons.Photo,"更换左图",Modifier.size(17.dp),tint=DateAccent)
                    Text(photo.photo.day?.format(fullDateFormat)?:"未记录日期",Modifier.weight(1f),
                        textAlign=if(i==0)TextAlign.Start else TextAlign.End,
                        style=MaterialTheme.typography.bodyMedium,color=SecondaryInk)
                    if(replace!=null && i==1)JournalIcon(JournalIcons.Photo,"更换右图",Modifier.size(17.dp),tint=DateAccent)
                }
            }
        }
    }, actions = {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            // Keep the two display options together when large text needs a second row.
            val labelSize = MaterialTheme.typography.labelLarge.fontSize
            val stacked = maxWidth < with(LocalDensity.current) { labelSize.toDp() * 12 } + 102.dp
            val postcard: @Composable () -> Unit = {
                Button({card=true},modifier=if(stacked) Modifier.fillMaxWidth() else Modifier,
                    colors=ButtonDefaults.buttonColors(containerColor=Ink,contentColor=CardPaper)){
                    Text("做明信片")
                }
            }
            Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,
                    horizontalArrangement=Arrangement.SpaceBetween) {
                    val button = if (stacked) Modifier.weight(1f) else Modifier
                    IconButton({swapped=!swapped},button){JournalIcon(JournalIcons.SwapSides,"交换左右",Modifier.size(22.dp))}
                    if(!stacked) postcard()
                    TextButton({fill=!fill},button){Text(if(fill)"完整显示" else "铺满画面",textAlign=TextAlign.Center)}
                }
                if(stacked) postcard()
            }
        }
        val source = when {
            left.photo.usesRecordDate && right.photo.usesRecordDate -> "两张照片均用记录日期"
            left.photo.usesRecordDate -> "左图用记录日期"
            right.photo.usesRecordDate -> "右图用记录日期"
            else -> null
        }
        if(source!=null) Text(source,Modifier.align(Alignment.CenterHorizontally),
            style=MaterialTheme.typography.bodySmall,color=SecondaryInk)
    }) {
        BoxWithConstraints(Modifier.fillMaxSize(),contentAlignment=Alignment.Center) {
            val ratios=loaded.map { (_,image)->checkNotNull(image).let { it.width.toFloat()/it.height } }
            val ratio=(maxWidth/maxHeight).coerceIn(ratios.min(),ratios.max())
            val frame=if(fill)Modifier.fillMaxSize() else Modifier.aspectRatio(ratio)
            PhotoWipe(left.image,right.image,fill,frame)
        }
    }
}

// Keep the normal full-height grid or preview. Wrapped text can scroll instead of squeezing it away.
@Composable private fun ColumnScope.ComparisonViewport(
    heading: @Composable ColumnScope.() -> Unit,
    actions: (@Composable ColumnScope.() -> Unit)? = null,
    pictures: @Composable () -> Unit
) {
    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
        val viewport = constraints.maxHeight
        Layout(modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), content = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp), content = heading)
            Box(Modifier.fillMaxWidth(), propagateMinConstraints = true) { pictures() }
            if (actions != null) Column(verticalArrangement = Arrangement.spacedBy(12.dp), content = actions)
        }) { children, limits ->
            val gap = 12.dp.roundToPx()
            val top = children[0].measure(limits)
            val bottom = children.getOrNull(2)?.measure(limits)
            val start = top.height + gap
            val end = if (bottom != null) bottom.height + gap else 0
            val height = (viewport - start - end).coerceAtLeast(152.dp.roundToPx())
            val image = children[1].measure(limits.copy(minHeight=height,maxHeight=height))
            layout(limits.maxWidth, start + image.height + end) {
                top.placeRelative(0, 0)
                image.placeRelative(0, start)
                bottom?.placeRelative(0, start + image.height + gap)
            }
        }
    }
}

@Composable internal fun PhotoWipe(left:ImageBitmap,right:ImageBitmap,fill:Boolean,modifier:Modifier) {
    var fraction by rememberSaveable { mutableFloatStateOf(.5f) }
    val scale=if(fill)ContentScale.Crop else ContentScale.Fit
    Box(modifier.clip(personalCard).background(Paper).semantics {
        contentDescription="左右拖动对比照片"
        progressBarRangeInfo=ProgressBarRangeInfo(fraction,0f..1f)
        setProgress { fraction=it.coerceIn(0f,1f); true }
    }.pointerInput(Unit) {
        detectTapGestures { fraction=(it.x/size.width).coerceIn(0f,1f) }
    }.pointerInput(Unit) {
        detectHorizontalDragGestures { change,_ -> change.consume(); fraction=(change.position.x/size.width).coerceIn(0f,1f) }
    }) {
        Image(right,"右图",Modifier.fillMaxSize(),contentScale=scale)
        Image(left,"左图",Modifier.fillMaxSize().drawWithContent {
            clipRect(right=size.width*fraction){this@drawWithContent.drawContent()}
        }.background(Paper),contentScale=scale)
        Canvas(Modifier.fillMaxSize()) {
            val x=size.width*fraction
            val mid=center.y
            drawLine(Ink.copy(alpha=.13f),center.copy(x=x,y=0f),center.copy(x=x,y=size.height),4.dp.toPx())
            drawLine(Color.White,center.copy(x=x,y=0f),center.copy(x=x,y=size.height),2.dp.toPx())
            val r=17.dp.toPx()
            val cx=x.coerceIn(r,size.width.coerceAtLeast(2*r)-r)
            drawCircle(Color.White,r,center.copy(x=cx))
            for(dir in listOf(-1,1))for(i in listOf(-1,1))
                drawLine(Ink,center.copy(x=cx+dir*r*.47f),center.copy(x=cx+dir*r*.22f,y=mid+i*r*.26f),2.dp.toPx(),StrokeCap.Round)
        }
    }
}
