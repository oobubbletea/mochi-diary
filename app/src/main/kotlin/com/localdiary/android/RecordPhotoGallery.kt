package com.localdiary.android

import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.localdiary.android.data.DiaryEntry
import com.localdiary.android.data.LocalPhotos
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

internal data class RecordPhoto(val ref: String, val day: LocalDate, val kind: RecordKind, val source:String,
                                val occurrence:Int = 0, val voice:String? = null) : java.io.Serializable {
    val key = "$source/$ref/$occurrence"
}

internal fun CalendarRecord.photoVoices() = (this as? CalendarRecord.Diary)?.entry?.photoVoices().orEmpty()

internal fun DiaryEntry.photoVoices():Map<String,String> {
    if(DiaryPhotoLayout.voiceMarker !in markdown)return emptyMap()
    return DiaryPhotoLayout.from(markdown,photos,photoOffsets).voices
}

// A recording belongs to the occurrence in its diary. Two diaries can share
// a photo while carrying different recordings, or only one may have a voice.
internal suspend fun CalendarRecord.albumPictures(visible:suspend (String)->Boolean):List<RecordPhoto> {
    val sound=photoVoices()
    val occurrences=mutableMapOf<String,Int>()
    return buildList {
        for(ref in pictureRefs()){
            currentCoroutineContext().ensureActive()
            if(ref in sound.values || !visible(ref))continue
            val occurrence=occurrences[ref] ?: 0
            occurrences[ref]=occurrence+1
            add(RecordPhoto(ref,day,kind,sourceKey,occurrence,sound[ref]))
        }
    }
}

@Composable internal fun BoxScope.AlbumThumbnail(photos:LocalPhotos,photo:RecordPhoto) {
    key(photo.key){ PhotoThumbnail(photos,photo.ref,Modifier.fillMaxSize()) }
    if(photo.voice!=null) Box(Modifier.align(Alignment.BottomEnd).padding(5.dp)
        .size(24.dp).background(CardPaper.copy(alpha=.93f),CircleShape),contentAlignment=Alignment.Center) {
        JournalIcon(JournalIcons.Audio,"照片有录音",Modifier.size(15.dp),tint=DateAccent)
    }
}

// The dialog and the album are separate compositions. The pager may ask
// for a new page key before the dialog has received its next parameters.
// Read keys, refs and page count from the same snapshot even in that frame.
internal class ViewerPager(first:Int, initial:List<RecordPhoto>) {
    var photos by mutableStateOf(initial)
    val state=PagerState(first){ photos.size }
}

internal class ViewerPages(val items:List<RecordPhoto>, val source:ViewerPager, val missing:Boolean) {
    val pager get()=source.state
    val refs = items.map { it.ref }
    val byRef = items.associateBy { it.ref }
    val voices = items.mapNotNull { photo -> photo.voice?.let { photo.ref to it } }.toMap()
}

// Save only the visible photo and its owner. An index can point to a different
// record after a reload, or be clamped when just the first batch has arrived.
@Composable
internal fun rememberViewerPages(entry:RecordPhoto, loaded:List<RecordPhoto>?, loading:Boolean=false):ViewerPages? {
    var saved by rememberSaveable(entry.key) { mutableStateOf(entry) }
    var previous by remember(entry.key) { mutableStateOf<ViewerPages?>(null) }
    val last=previous
    val visible=last?.let { it.items.getOrNull(it.pager.currentPage) } ?: saved
    val position=loaded?.indexOfFirst { it.ref==visible.ref && it.source==visible.source } ?: -1
    val pending=loaded==null || (loading && (position<0 || loaded.size < (last?.items?.size ?: 0)))
    val missing=if(pending) last?.missing==true else position<0
    val items=when {
        pending -> last?.items ?: return null
        missing -> listOf(visible)
        else -> loaded.orEmpty()
    }
    val result=remember(entry.key,items,missing) {
        // Append to an in-progress gesture, but replace a reordered or
        // shortened pager instead of reusing indices that have changed.
        val index=if(pending) last?.pager?.currentPage ?: 0 else position.coerceAtLeast(0)
        val append=last!=null && last.pager.currentPage==index && items.size>=last.items.size &&
            last.items.indices.all { i->items[i].key==last.items[i].key }
        val source=if(append)checkNotNull(last).source else ViewerPager(index,items)
        ViewerPages(items,source,missing)
    }
    SideEffect { result.source.photos=items; previous=result; saved=visible }
    return result
}

@Composable
internal fun AlbumViewer(photos:LocalPhotos, entry:RecordPhoto, pages:ViewerPages,
                         startOnBack:Boolean=false, onViewDay:(()->Unit)?=null,
                         onSource:((RecordPhoto)->Unit)?=null, onClose:()->Unit) {
    PhotoViewer(photos,entry.ref,sourceKey=entry.source,album=pages,
        startOnBack=startOnBack, onViewDay=onViewDay, showSource=onSource==null,
        voices=pages.voices, ownerOf={pages.byRef[it]?.source},
        onSource=onSource?.let { visit -> { ref -> pages.byRef[ref]?.let(visit) } },
        onClose=onClose)
}

// When an attachment occurs in two records, keep the record the user entered from
// for all of its photos, including shared ones reached by swiping.
internal fun galleryDay(month: List<RecordPhoto>, selected: RecordPhoto): List<RecordPhoto> {
    val day = month.filter { it.day == selected.day }
    val preferred = day.filter { it.source == selected.source }.associateBy { it.ref }
    return day.distinctBy { it.ref }.map { preferred[it.ref] ?: it }
}

@Composable
internal fun RecordPhotoGallery(days: Map<LocalDate, List<CalendarRecord>>, photos: LocalPhotos,
                                back: () -> Unit, viewDay: (LocalDate) -> Unit) {
    val groups = remember(days) { days.keys.sortedDescending().groupBy { YearMonth.from(it) }.entries.toList() }
    val months = remember(days) { mutableStateListOf<Pair<YearMonth, List<RecordPhoto>>>() }
    var next by remember(days) { mutableIntStateOf(0) }
    val grid = rememberLazyGridState()
    var visibleThrough by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(grid) {
        snapshotFlow { grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index }.collect { last ->
            if (last != null) visibleThrough = last + 1
        }
    }
    var selected by rememberSaveable { mutableStateOf<RecordPhoto?>(null) }
    var compare by rememberSaveable { mutableStateOf(false) }
    if (months.isNotEmpty()) FeatureTip(Tip.Gallery)
    SummaryHeading("记录照片", back) {
        if(months.isNotEmpty()) androidx.compose.material3.TextButton({ compare=true }) { Text("今昔对比") }
    }
    if(compare) PhotoCompare(photos) { compare=false }
    LaunchedEffect(days, photos, grid) {
        // Publish enough months together on return so the grid does not clamp the
        // restored scroll position to the end of the first month.
        val restoreCount = visibleThrough
        val pending = mutableListOf<Pair<YearMonth, List<RecordPhoto>>>()
        var cellCount = 0
        val openMonth=selected?.let{YearMonth.from(it.day)}
        val through=groups.indexOfFirst { it.key==openMonth }
        for ((index, group) in groups.withIndex()) {
            if (index>through && cellCount > 0 && pending.isEmpty()) snapshotFlow {
                val layout = grid.layoutInfo
                layout.totalItemsCount == cellCount && (layout.visibleItemsInfo.lastOrNull()?.index ?: -1) >= cellCount - 6
            }.first { it }
            val (month, dates) = group
            val pictures = withContext(Dispatchers.IO) {
                buildList {
                    for (day in dates) for (record in days.getValue(day).asReversed()) {
                        addAll(record.albumPictures { photos.hasAlbumImage(it) })
                    }
                }
            }
            if (pictures.isNotEmpty()) {
                pending.add(month to pictures)
                cellCount += 1 + pictures.size
            }
            if (pending.isNotEmpty() && (cellCount >= restoreCount || index == groups.lastIndex)) {
                months.addAll(pending)
                pending.clear()
            }
            // A scanned month is not available yet if it is waiting in the
            // restoration batch. Do not close its viewer as if it were empty.
            if(pending.isEmpty()) next = index + 1
        }
    }
    if (months.isEmpty() && next == groups.size) JournalEmptyState("还没有记录照片","",JournalIcons.Photo)
    LazyVerticalGrid(GridCells.Fixed(3), state = grid, contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        for ((month, group) in months) {
            item(key = month.toString(), span = { GridItemSpan(maxLineSpan) }) {
                Text("${month.year}年${month.monthValue}月", Modifier.padding(vertical = 8.dp),
                    style = MaterialTheme.typography.titleSmall)
            }
            items(group, key = { it.key }) { image ->
                Box(Modifier.aspectRatio(1f).clip(RoundedCornerShape(8.dp)).clickable { selected = image }
                    .semantics { contentDescription = "${image.day} · ${image.kind.label}照片" }) {
                    AlbumThumbnail(photos,image)
                }
            }
        }
    }
    selected?.let { opened ->
        val month = months.firstOrNull { it.first == YearMonth.from(opened.day) }?.second
        val monthIndex=remember(groups,opened.day){groups.indexOfFirst { it.key==YearMonth.from(opened.day) }}
        val waiting=month==null && monthIndex>=next
        val loaded = remember(month, opened, waiting) {
            if (waiting) null
            else galleryDay(month.orEmpty(), opened).filter { it.ref != opened.ref || it.source == opened.source }
        }
        val sameDay = rememberViewerPages(opened, loaded) ?: return@let
        key(opened.key) {
            AlbumViewer(photos, opened, sameDay, onViewDay = {
                selected = null
                viewDay(opened.day)
            }) { selected = null }
        }
    }
}
