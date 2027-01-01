package com.localdiary.android

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.Color
import java.time.ZonedDateTime
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import com.localdiary.android.data.DiaryEntry
import com.localdiary.android.data.LocalPhotos
import com.localdiary.android.data.Thought
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal enum class RecordKind(val label: String) { Diary("日记"), Thought("碎碎念"), Food("吃喝") }

internal sealed class CalendarRecord(val id: String, val day: LocalDate, val time: LocalTime, val kind: RecordKind) {
    open val nextDay = false
    open val key = kind.name + "/" + id
    val sourceKey get()=kind.name.lowercase()+"/"+id
    class Diary(val entry: DiaryEntry, zone: ZoneId): CalendarRecord(entry.id, LocalDate.ofEpochDay(entry.epochDay),
        Instant.ofEpochMilli(entry.createdAt).atZone(zone).toLocalTime(),RecordKind.Diary) {
        override val nextDay = Instant.ofEpochMilli(entry.createdAt).atZone(zone).toLocalDate() == day.plusDays(1)
    }
    class Later(val parent: CalendarRecord, val comment: com.localdiary.android.data.RecordComment,
        stamp: ZonedDateTime = comment.time()): CalendarRecord(parent.id, stamp.toLocalDate(), stamp.toLocalTime(), parent.kind) {
        override val key = parent.key + "/comment/" + comment.id
        fun focus(): SearchFocus? {
            val comments = when (parent) {
                is Diary -> parent.entry.comments
                is Moment -> parent.entry.comments
                is Later -> return null
            }
            val index = comments.indexOfFirst { it.id == comment.id }
            return if (index < 0) null else SearchFocus(-2, 0, "", message=index,
                commentTarget = CommentTarget(parent.sourceKey, comment.id))
        }
    }
    class Moment(val entry: Thought, stamp: java.time.ZonedDateTime = thoughtTime(entry)): CalendarRecord(entry.id,
        stamp.toLocalDate(),stamp.toLocalTime(),if(entry.isFood) RecordKind.Food else RecordKind.Thought)
}

@Composable
internal fun rememberCalendarRecords(diaries: List<DiaryEntry>, thoughts: List<Thought>, food: List<Thought>): Map<LocalDate,List<CalendarRecord>> {
    val zone = currentJournalDates().zone
    return remember(diaries, thoughts, food, zone) { calendarRecords(diaries, thoughts, food, zone) }
}

internal fun calendarRecords(diaries: List<DiaryEntry>, thoughts: List<Thought>, food: List<Thought>,
                             zone: ZoneId = ZoneId.systemDefault()): Map<LocalDate,List<CalendarRecord>> {
    return buildList {
        for (entry in diaries) {
            val parent = CalendarRecord.Diary(entry, zone)
            add(parent)
            entry.comments.forEach { add(CalendarRecord.Later(parent, it)) }
        }
        for (entry in thoughts) {
            val parent = CalendarRecord.Moment(entry)
            add(parent)
            entry.comments.forEach { add(CalendarRecord.Later(parent, it)) }
        }
        food.forEach { add(CalendarRecord.Moment(it)) }
    }.sortedWith(compareByDescending<CalendarRecord> { it.day }.thenBy { it.nextDay }.thenBy { it.time }.thenBy { it.key }).groupBy { it.day }
}

// Saving reveals a record for the rest of the day. Only an intentional visit to
// a different date should stay pinned when the app wakes up on another day.
internal fun keepCalendarSelection(selected: Long?, explicit: Boolean, lastToday: Long, today: Long) =
    lastToday == today || (explicit && selected != null && selected != lastToday && selected != today)

internal fun diaryAttributionDay(now: ZonedDateTime, selected: LocalDate?, cutoff:Int=4): LocalDate =
    selected ?: if (now.hour < cutoff) now.toLocalDate().minusDays(1) else now.toLocalDate()

internal fun momentCreationTime(now: ZonedDateTime, selected: LocalDate?): ZonedDateTime =
    if (selected == null || selected == now.toLocalDate()) now
    else ZonedDateTime.of(selected, now.toLocalTime(), now.zone)

@Composable internal fun RecordCreateMenu(modifier: Modifier, create: (RecordKind, LocalDate)->Unit, selected:LocalDate?=null,
    onOpen:()->Unit={}) {
    var expanded by key(selected) { rememberSaveable { mutableStateOf(false) } }
    Box(modifier) {
        FloatingActionButton(onClick={if(!expanded) onOpen();expanded=!expanded},shape=CircleShape,containerColor=Ink,contentColor=Color.White) {
            JournalIcon(if (expanded) JournalIcons.Close else JournalIcons.NewRecord,
                if (expanded) "关闭新建菜单" else "新建记录")
        }
        JournalActionMenu(expanded, { expanded = false }, offset = DpOffset(0.dp, (-14).dp)) {
            RecordCreationOptions(selected) { kind, date ->
                expanded = false
                create(kind,date)
            }
        }
    }
}

@Composable internal fun RecordCreationOptions(selected: LocalDate?, showDateOnce:Boolean=false, create: (RecordKind, LocalDate)->Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val clock = journalClock()
    val dates = currentJournalDates(context.diaryCutoff())
    val today = dates.today
    val diaryDay = selected ?: dates.diaryDay
    if(showDateOnce && selected!=null) Text(selected.compactDate(today),Modifier.padding(start=18.dp,top=6.dp,bottom=4.dp),
        style=MaterialTheme.typography.labelMedium,color=SecondaryInk)
    for (kind in RecordKind.entries) {
        val icon = when (kind) {
            RecordKind.Diary -> JournalIcons.Diary
            RecordKind.Thought -> JournalIcons.Thoughts
            RecordKind.Food -> JournalIcons.Cup
        }
        val date = if (kind == RecordKind.Diary) diaryDay else selected ?: today
        val stamp = if (showDateOnce || date == today) "" else " · " + date.compactDate(today)
        JournalMenuOption(kind.label+stamp, icon = icon) {
            val chosen = selected ?: diaryAttributionDay(clock.now(), null,
                if (kind == RecordKind.Diary) context.diaryCutoff() else 0)
            create(kind, chosen)
        }
    }
}

private val clockFormat = DateTimeFormatter.ofPattern("HH:mm")

@Composable internal fun TimelineEntry(record: CalendarRecord, photos: LocalPhotos, open: (CalendarRecord)->Unit) =
    TimelineEntry(record,photos,open,false)

@Composable internal fun TimelineEntry(record: CalendarRecord, photos: LocalPhotos, open: (CalendarRecord)->Unit, goodnight:Boolean,quote:String?=null,
    bookmarked:Boolean=false) {
    val shortcuts=LocalShortcuts.current
    var actions by rememberSaveable(record.key){mutableStateOf(false)}
    if(actions && shortcuts!=null)TimelineActions(record,shortcuts){actions=false}
    val diary = (record as? CalendarRecord.Diary)?.entry
    val moment = (record as? CalendarRecord.Moment)?.entry
    val icon = when(record.kind) {
        RecordKind.Diary -> JournalIcons.Diary
        RecordKind.Thought -> JournalIcons.Thoughts
        RecordKind.Food -> JournalIcons.Cup
    }
    var viewing by rememberSaveable { mutableStateOf<String?>(null) }
    Box(Modifier.fillMaxWidth().padding(start=8.dp,end=6.dp).drawBehind {
        val x=4.dp.toPx()
        drawLine(Hairline,Offset(x,0f),Offset(x,size.height),1.dp.toPx())
        drawCircle(Clay,3.dp.toPx(),Offset(x,15.dp.toPx()))
    }.padding(start=20.dp,bottom=18.dp)) {
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).combinedClickable(
            onLongClickLabel="记录操作",onLongClick=if(shortcuts!=null && record !is CalendarRecord.Later)({actions=true}) else null,
            onClick={open(record)}).padding(top=5.dp,bottom=3.dp),verticalAlignment=Alignment.CenterVertically,
            horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(7.dp)) {
                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                    JournalIcon(if (record is CalendarRecord.Later) JournalIcons.Conversation else icon,record.kind.label,Modifier.size(15.dp),tint=SecondaryInk)
                    Text((if(record.nextDay) "次日 " else "")+record.time.format(clockFormat),color=Clay,style=MaterialTheme.typography.labelMedium)
                    moment?.mood?.let(::thoughtMood)?.let { ThoughtSticker(it,Modifier.size(20.dp)) }
                    if (record is CalendarRecord.Diary) DiaryWeatherIcons(record.entry.weather)
                    val place = diary?.placeName ?: moment?.placeName
                    if(!place.isNullOrBlank()) Text(place,color=SecondaryInk,style=MaterialTheme.typography.bodySmall,maxLines=1,overflow=TextOverflow.Ellipsis)
                }
                if (record is CalendarRecord.Later) {
                    Text(record.comment.text, fontFamily = journalSerif, style = MaterialTheme.typography.bodyMedium)
                    Text("评论 · " + record.parent.day.compactDate() + "的" + record.kind.label,
                        style = MaterialTheme.typography.bodySmall, color = SecondaryInk)
                } else if(diary!=null) {
                    if(quote!=null)Row(verticalAlignment=Alignment.Top,horizontalArrangement=Arrangement.spacedBy(6.dp)){
                        JournalIcon(if(bookmarked) JournalIcons.Bookmark else JournalIcons.Conversation,
                            if(bookmarked) "收藏的文字" else null,Modifier.padding(top=3.dp).size(16.dp))
                        Text(quote,fontFamily=journalSerif,style=MaterialTheme.typography.bodyMedium,maxLines=3,overflow=TextOverflow.Ellipsis)
                    }
                    else if(diary.markdown.isNotBlank()) Text(diary.markdown.diaryPreview(),fontFamily=journalSerif,style=MaterialTheme.typography.bodyMedium,maxLines=2,overflow=TextOverflow.Ellipsis)
                    MoodSummary(diary.moods)
                } else if(moment!=null && moment.isFood) {
                    val (title,subtitle) = foodListText(moment)
                    Text(title,style=MaterialTheme.typography.bodyMedium,maxLines=2,overflow=TextOverflow.Ellipsis)
                    if(subtitle.isNotBlank() && subtitle!=title) Text(subtitle,style=MaterialTheme.typography.bodySmall,color=SecondaryInk,maxLines=1,overflow=TextOverflow.Ellipsis)
                } else if(moment!=null) {
                    val work=remember(moment.text){workNote(moment.text)}
                    if(work!=null) WorkMark(work,Modifier.fillMaxWidth())
                    val caption=if(work==null) moment.text else moment.text.substringAfter('\n',"")
                    if(caption.isNotBlank()) Text(caption,fontFamily=journalSerif,style=MaterialTheme.typography.bodyMedium)
                    if(moment.dialogue.isNotEmpty()) ThoughtChatTimeline(moment)
                    PhotoStrip(photos,moment.photos,size=122,onView={viewing=it})
                }
            }
            if(diary!=null)SleepyGoodnight(goodnight)
            val cover = diary?.photos?.firstOrNull() ?: moment?.takeIf { it.isFood }?.photos?.firstOrNull()
            if(cover!=null) PhotoThumbnail(photos,cover,Modifier.size(50.dp).clip(RoundedCornerShape(8.dp)))
        }
    }
    viewing?.let { PhotoViewer(photos,it,moment?.photos.orEmpty(),sourceKey=record.sourceKey){viewing=null} }
}

@Composable internal fun RecordHistory(days: Map<LocalDate,List<CalendarRecord>>, photos: LocalPhotos, diaries: List<DiaryEntry>, thoughts: List<Thought>, food: List<Thought>, back: ()->Unit, open: (CalendarRecord)->Unit, resumeDraft: (DraftSummary)->Unit, openSearch: (String, Boolean, SearchFocus?) -> Unit, viewSearchDay: (PersonRecord) -> Unit, viewDay: (LocalDate)->Unit) {
    var category by rememberSaveable { mutableStateOf(RecordKind.Diary) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var showingPhotos by rememberSaveable { mutableStateOf(false) }
    var shelf by rememberSaveable { mutableStateOf(false) }
    val works=remember(category,thoughts){if(category==RecordKind.Thought) workMemories(thoughts) else emptyList()}
    val historyState=androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    if(shelf){
        WorkShelf(works,{shelf=false}) {open(CalendarRecord.Moment(it))}
        return
    }
    if (showingPhotos) {
        RecordPhotoGallery(days, photos, { showingPhotos = false }, viewDay)
        return
    }
    val drafts = rememberDraftSummaries(thoughts, food).filter { it.kind == category }
    var draftBox by rememberSaveable { mutableStateOf(false) }
    if (draftBox) {
        DraftBox(drafts, { draftBox=false }, resumeDraft)
        return
    }
    fun closeSearch() {
        searching = false
    }
    SummaryHeading("全部记录", { if (searching) closeSearch() else back() }) {
        if (!searching) RaisedIconAction({ showingPhotos = true }) {
            JournalIcon(JournalIcons.Photo, "记录照片")
        }
        RaisedIconAction({ if (searching) closeSearch() else searching=true }) {
            JournalIcon(if (searching) JournalIcons.Close else JournalIcons.Search, if (searching) "关闭搜索" else "搜索"+category.label)
        }
    }
    if (searching) {
        RecordSearch(diaries,thoughts,food,category,viewSearchDay,openSearch)
        return
    }
    FeatureTip(Tip.History)
    JournalSegments(RecordKind.entries,category,{it.label},Modifier.padding(horizontal=16.dp,vertical=6.dp)) { category=it }
    val grouped = remember(days,category) {
        days.mapValues { (_,rows) -> rows.asReversed().filter { it.kind==category && it !is CalendarRecord.Later } }.filterValues { it.isNotEmpty() }
    }
    historyState.SaveableStateProvider(category.name) {
        LazyColumn(Modifier.fillMaxSize(),contentPadding=PaddingValues(horizontal=16.dp,vertical=10.dp),verticalArrangement=Arrangement.Top) {
            if(works.isNotEmpty()) item(key="media-shelf") {
                JournalChoiceRow("书影音",icon=JournalIcons.MediaShelf) { shelf=true }
            }
            if (drafts.isNotEmpty()) item(key = "resume-draft") {
                DraftShortcut(drafts, { draftBox = true }, resumeDraft)
            }
            if(grouped.isEmpty()) item { EmptyMessage("还没有"+category.label+"记录") }
            for((day,rows) in grouped) {
                item(key=day.toString()) {
                    TimelineDayHeading(day, viewDay)
                }
                items(rows,key={it.key}) { TimelineEntry(it,photos,open) }
            }
        }
    }
}

@Composable
internal fun TimelineDayHeading(day: LocalDate, viewDay: ((LocalDate) -> Unit)?, label: String = day.compactDate()) {
    val action = if (viewDay == null) Modifier else Modifier.clip(RoundedCornerShape(12.dp))
        .clickable(onClickLabel="查看当天", role=androidx.compose.ui.semantics.Role.Button) { viewDay(day) }
    Row(Modifier.fillMaxWidth().then(action).heightIn(min=48.dp).padding(horizontal=8.dp),
        verticalAlignment=Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style=MaterialTheme.typography.labelLarge, color=SecondaryInk)
        if (viewDay != null) JournalIcon(JournalIcons.Forward, null, Modifier.size(16.dp), tint=SecondaryInk)
    }
}

