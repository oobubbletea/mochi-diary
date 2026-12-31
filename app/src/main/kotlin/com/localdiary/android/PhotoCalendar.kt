package com.localdiary.android

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.localdiary.android.data.*
import kotlinx.coroutines.*
import java.time.LocalDate

@Composable internal fun CalendarViewSwitch(photoMode: Boolean, change: (Boolean) -> Unit) {
    JournalSwitch(listOf(false,true),photoMode,Modifier,true,change,compact=true,square=true) { photo,_ ->
        CalendarModeArtwork(photo,Modifier.size(25.dp))
    }
}

internal suspend fun LocalPhotos.readableImage(ref: String): Boolean = runCatching {
    if (!original(ref).isFile) false else decode(ref, 32)?.let { it.recycle(); true } ?: false
}.getOrElse { if (it is CancellationException) throw it else false }

internal fun CalendarRecord.pictureRefs(): List<String> = when(this) {
    is CalendarRecord.Diary -> entry.photos
    is CalendarRecord.Moment -> entry.photos
    is CalendarRecord.Later -> emptyList()
}

// Keep owner and diary date together. A single photo can belong to several
// entries, and comparison must never substitute the date of another entry.
internal data class MemoryComparison(val before: ComparisonPick, val after: ComparisonPick) : java.io.Serializable

internal suspend fun memoryComparison(past: List<CalendarRecord>, current: List<CalendarRecord>,
                                      readable: suspend (String) -> Boolean): MemoryComparison? {
    suspend fun first(rows: List<CalendarRecord>, except: String? = null): ComparisonPick? {
        for (row in rows) for (ref in row.pictureRefs()) {
            currentCoroutineContext().ensureActive()
            if (ref!=except && readable(ref)) return ComparisonPick(ref,row.sourceKey,row.day)
        }
        return null
    }
    val before=first(past) ?: return null
    val after=first(current) ?: return null
    if (before.ref!=after.ref) return MemoryComparison(before,after)
    first(current,before.ref)?.let { return MemoryComparison(before,it) }
    return first(past,after.ref)?.let { MemoryComparison(it,after) }
}

@Composable internal fun MemoryDayHeading(date: LocalDate, past: List<CalendarRecord>, current: List<CalendarRecord>,
                                          photos: LocalPhotos, compare: (MemoryComparison) -> Unit) {
    val ready=past.any { it.pictureRefs().isNotEmpty() } && current.any { it.pictureRefs().isNotEmpty() }
    val pair=if (!ready) null else key(past,current,photos) {
        produceState<MemoryComparison?>(null) {
            value=withContext(Dispatchers.IO) {
                memoryComparison(past,current) { ref -> photos.hasAlbumImage(ref) && photos.readableImage(ref) }
            }
        }.value
    }
    Row(Modifier.fillMaxWidth().padding(start=8.dp).heightIn(min=if(ready)48.dp else 36.dp),
        verticalAlignment=Alignment.CenterVertically) {
        Text(date.format(fullDateFormat),Modifier.weight(1f),style=MaterialTheme.typography.labelLarge,color=SecondaryInk)
        if(pair!=null) TextButton({compare(pair)}) {
            JournalIcon(JournalIcons.Photo,null,Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text("今昔对比")
        }
    }
}

internal suspend fun calendarImages(records: List<CalendarRecord>, firstOnly: Boolean,
    readable: suspend (String) -> Boolean): List<String> {
    val seen = hashSetOf<String>()
    val result = mutableListOf<String>()
    for (record in records) for (ref in record.pictureRefs()) {
        currentCoroutineContext().ensureActive()
        if (seen.add(ref) && readable(ref)) {
            result.add(ref)
            if (firstOnly) return result
        }
    }
    return result
}

@Composable internal fun rememberCalendarPictures(days: Map<LocalDate,List<CalendarRecord>>, first: LocalDate,
    count: Int, photos: LocalPhotos, firstOnly: Boolean = false): Map<LocalDate,List<String>> {
    val selected = remember(days, first, count) {
        buildMap {
            repeat(count) { i ->
                val day = first.plusDays(i.toLong())
                days[day]?.let { put(day, it) }
            }
        }
    }
    val pictures by produceState<Map<LocalDate,List<String>>>(emptyMap(), selected, photos, firstOnly) {
        value = withContext(Dispatchers.IO) {
            selected.mapValues { (_, records) -> calendarImages(records, firstOnly, photos::readableImage) }
        }
    }
    return pictures
}

@Composable internal fun CalendarPictureCell(day: LocalDate,selected: Boolean,ref: String,photos: LocalPhotos,occasion: Int?,hasLetter:Boolean=false) {
    Box(Modifier.padding(2.dp).fillMaxWidth().aspectRatio(.88f).clip(RoundedCornerShape(9.dp))
        .background(QuietSurface).then(if(selected) Modifier.border(2.dp,DateAccent,RoundedCornerShape(9.dp)) else Modifier)) {
        PhotoThumbnail(photos,ref,Modifier.fillMaxSize())
        Text(day.dayOfMonth.toString(),Modifier.align(Alignment.BottomStart).background(Ink.copy(alpha=.72f),RoundedCornerShape(topEnd=7.dp)).padding(horizontal=4.dp,vertical=1.dp),
            color=CardPaper,style=MaterialTheme.typography.labelSmall)
        if(occasion!=null) Image(painterResource(occasion),null,Modifier.align(Alignment.TopEnd).size(18.dp).background(CardPaper.copy(alpha=.8f),RoundedCornerShape(8.dp)))
        if(hasLetter) Image(painterResource(R.drawable.occasion_letter),null,Modifier.align(Alignment.TopStart).size(16.dp).background(CardPaper.copy(alpha=.86f),RoundedCornerShape(8.dp)))
    }
}

@Composable internal fun CalendarCoverPicker(day: LocalDate,records: List<CalendarRecord>,photos: LocalPhotos,current: Keepsake?,close: ()->Unit) {
    val app=LocalContext.current.applicationContext as DiaryApplication
    val loaded = rememberCalendarPictures(mapOf(day to records),day,1,photos)[day]
    val pictures = loaded.orEmpty()
    var selected by rememberSaveable(day) {mutableStateOf<String?>(null)}
    var busy by remember {mutableStateOf(false)}
    var error by remember {mutableStateOf(false)}
    val scope=rememberCoroutineScope()
    fun change(block:suspend ()->Unit) {if(!busy){busy=true;scope.launch{
        try {block();close()} catch(e:CancellationException){throw e} catch(e:Exception){error=true} finally{busy=false}
    }}}
    val choice = selected?.takeIf { it in pictures }
    JournalFormSheet(day.compactDate()+"的照片", close, canDismiss = !busy, actions = {
        if (pictures.isNotEmpty()) ConfirmAction("保存封面", choice != null && !busy) {
            val ref = choice ?: return@ConfirmAction
            val keys = records.filter { ref in it.pictureRefs() }.map { it.kind.name.lowercase() + "/" + it.id }
            val cover = Keepsake("cover/${day.toEpochDay()}", "cover", "日历封面", recordKeys = keys,
                epochDay = day.toEpochDay())
            change { app.saveKeepsake(cover, ref) }
        }
    }, fullPage = pictures.size > 6) {
        if(error) Text("保存失败，请重试",color=MaterialTheme.colorScheme.error)
        if (loaded == null) {
            CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally).size(24.dp))
        } else if (pictures.isEmpty()) JournalEmptyState("这一天还没有照片","",JournalIcons.Photo)
        val preview = rememberPhotoPreview(photos, { ref ->
            PreviewCheck(selected==ref, enabled=!busy, label=if(selected==ref)"已选封面" else "设为封面") { selected=ref }
        }) { pictures }
        LazyVerticalGrid(GridCells.Fixed(3),Modifier.weight(1f,fill=false),horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            itemsIndexed(pictures, key = { _, ref -> ref }) { i, ref -> Box(Modifier.aspectRatio(1f).clip(personalCard).clickable(enabled = !busy){selected=ref}){
                PhotoThumbnail(photos,ref,Modifier.fillMaxSize())
                PhotoPreviewButton("照片 ${i+1}") { preview(ref) }
                if(selected==ref) JournalIcon(JournalIcons.Check,"已选",Modifier.align(Alignment.TopEnd).padding(5.dp).background(Ink,RoundedCornerShape(12.dp)).padding(3.dp),tint=CardPaper)
            }}
        }
        if(current!=null) TextButton({change{app.removeKeepsake(current)}},enabled=!busy){Text("恢复自动封面")}
    }
}
