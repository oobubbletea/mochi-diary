package com.localdiary.android

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.layout
import kotlin.math.roundToInt
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.input.pointer.pointerInput
import kotlin.math.abs
import kotlinx.coroutines.launch
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.Image
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.localdiary.android.data.DiaryEntry
import com.localdiary.android.data.LocalPhotos
import java.time.LocalDate
import java.time.YearMonth

internal enum class JournalTab(val label: String, val icon: ImageVector) {
    Diary("日历", JournalIcons.Calendar), Thoughts("碎碎念", JournalIcons.Thoughts), Food("吃喝", JournalIcons.Cup),
    // Keep the old tab name readable in saved activity state after upgrading.
    Calendar("日历", JournalIcons.Calendar), Map("地图", JournalIcons.Pin), Profile("我的", JournalIcons.Person)
}

internal fun YearMonth.browseDay(preferred:Int): LocalDate = atDay(minOf(preferred,lengthOfMonth()))

@Composable
internal fun DiaryCalendar(days: Map<LocalDate,List<CalendarRecord>>, photos: LocalPhotos, selected: Long,
    onSelect: (Long) -> Unit, onOpen: (CalendarRecord) -> Unit, week: Boolean, setWeek: (Boolean)->Unit, initialRecord: String? = null,
    guide:GuideStep?=null, hint:@Composable (Boolean)->Unit={}, draftDays:Set<LocalDate> = emptySet(),
    createOnDay:((RecordKind,LocalDate)->Unit)?=null, dayDrafts:List<DraftSummary> = emptyList(),
    resumeDraft:(DraftSummary)->Unit={}, onBrowse:(Long)->Unit=onSelect,
    onExcerpt:((String,SearchFocus)->Unit)?=null) {
    val calendarTime = currentJournalDates()
    val today = calendarTime.today
    val day = LocalDate.ofEpochDay(selected)
    val health = key(calendarTime.zone) { calendarHealth(day) }
    val month = YearMonth.from(day)
    // Keep the intended day through shorter months. Explicit selections reset it.
    var monthAnchor by rememberSaveable { mutableIntStateOf(day.dayOfMonth) }
    var lastPage by rememberSaveable { mutableLongStateOf(selected) }
    fun browseMonth(target:YearMonth) {
        if(lastPage!=selected)monthAnchor=day.dayOfMonth
        lastPage=target.browseDay(monthAnchor).toEpochDay()
        onBrowse(lastPage)
    }
    fun browseDate(date:LocalDate,select:(Long)->Unit) {
        monthAnchor=date.dayOfMonth
        lastPage=date.toEpochDay()
        select(lastPage)
    }
    val datesDao = annualDateDao()
    val healthRows by key(datesDao,selected,today) {
        remember { datesDao.visitsOn(selected,today.toEpochDay()) }.collectAsState(initial=emptyList())
    }
    val persons by remember(datesDao){datesDao.people()}.collectAsState(initial=emptyList())
    val calendarScope=rememberCoroutineScope()
    val personalDates by remember(datesDao) { datesDao.dates() }.collectAsState(initial = emptyList())
    val monthStart = month.atDay(1)
    val leadingDays = monthStart.dayOfWeek.value - 1
    val expanded by animateFloatAsState(if(week)0f else 1f,tween(320),label="月历展开")
    val compactGrid=week && expanded==0f
    val first = if (compactGrid) day.minusDays(day.dayOfWeek.value - 1L) else monthStart.minusDays(leadingDays.toLong())
    val rows = if(compactGrid)1 else (leadingDays + month.lengthOfMonth() + 6) / 7
    val anchorRow=if(compactGrid)0 else (leadingDays+day.dayOfMonth-1)/7
    val occasions = remember(first, rows, personalDates) { calendarOccasions(first, rows * 7, personalDates) }
    val birthdays = remember(first, rows, persons) {
        val last = first.plusDays(rows*7L-1)
        persons.flatMap { person ->
            val birth = person.birthday?.let { AnnualDay.fromKey(it) } ?: return@flatMap emptyList()
            birth.occurrences(first,last).map { it to person }
        }.groupBy({it.first},{it.second})
    }
    val weekdays = "一二三四五六日"
    val state = key(selected) { rememberLazyListState() }
    val daily = days[day].orEmpty()
    // A restored chooser may belong to yesterday. Never populate it with
    // today's drafts after a background date change.
    var pickingDraft by key(selected) { rememberSaveable { mutableStateOf(false) } }
    val draftRows=if(dayDrafts.isEmpty())0 else 1
    if(pickingDraft && dayDrafts.isNotEmpty()) {
        JournalFormSheet("当天的草稿",{pickingDraft=false},actions={}) {
            LazyColumn(verticalArrangement=Arrangement.spacedBy(10.dp)) {
                items(dayDrafts,key={it.key}){draft->
                    val icon=when(draft.kind){
                        RecordKind.Diary->JournalIcons.Diary
                        RecordKind.Thought->JournalIcons.Thoughts
                        RecordKind.Food->JournalIcons.Cup
                    }
                    JournalChoiceRow(draft.kind.label,draft.preview,icon){
                        pickingDraft=false
                        resumeDraft(draft)
                    }
                }
            }
        }
    }
    var photoMode by rememberSaveable { mutableStateOf(false) }
    var createDate by remember(selected,week,photoMode) { mutableStateOf<LocalDate?>(null) }
    var coverDay by rememberSaveable { mutableStateOf<Long?>(null) }
    // The mood calendar only needs to know whether today's album can be opened.
    val covers = rememberCalendarPictures(days, if (photoMode) first else day,
        if (photoMode) rows * 7 else 1, photos, firstOnly = true)
    val app = androidx.compose.ui.platform.LocalContext.current.applicationContext as DiaryApplication
    val storage=LocalAnnualDatabase.current ?: app.database
    val savedCovers by remember(storage) { storage.keepsakes().observe() }.collectAsState(initial = emptyList())
    val mail = remember(savedCovers,today) { savedCovers.filter { it.canOpen(today) }.groupBy {it.epochDay} }
    val arrival=LocalArrival.current?.takeIf { it.day==selected }
    val newIndex=if(arrival==null)-1 else daily.indexOfFirst { it.key==arrival.key }
    LaunchedEffect(arrival,newIndex) {
        if(newIndex>=0 && arrival!=null && android.animation.ValueAnimator.areAnimatorsEnabled()) {
            withFrameNanos { }
            val info=state.layoutInfo
            val row=info.visibleItemsInfo.find {it.key==arrival.key}
            if(!state.isScrollInProgress && (row==null || row.offset+minOf(row.size,140)>info.viewportEndOffset)) {
                state.scrollToItem(newIndex+1+mail[selected].orEmpty().size+draftRows)
            }
        }
    }
    var envelope by rememberSaveable {mutableStateOf<String?>(null)}
    envelope?.let { id -> savedCovers.find { it.id == id && it.kind == "letter" && it.epochDay != null } }?.let {
        ReadLetter(app,it,savedCovers,visit={entry->onOpen(CalendarRecord.Diary(entry,calendarTime.zone))}) { envelope=null }
    }
    val previous = remember(days,day) { days.keys.filter { it.year < day.year && it.month==day.month && it.dayOfMonth==day.dayOfMonth }.sortedDescending() }
    var flashback by key(selected) { rememberSaveable { mutableStateOf(false) } }
    var comparingDays by rememberSaveable { mutableStateOf<MemoryComparison?>(null) }
    comparingDays?.let { pair -> PhotoCompare(photos, memory=pair) { comparingDays=null } }
    val selectedCovers = remember(savedCovers, first, rows, photoMode) {
        if (!photoMode) emptyMap() else savedCovers.filter {
            it.kind == "cover" && it.epochDay != null && it.epochDay >= first.toEpochDay() &&
                it.epochDay < first.plusDays(rows * 7L).toEpochDay()
        }.associateBy { it.epochDay }
    }
    val validCovers by produceState<Map<Long,String>>(emptyMap(),selectedCovers) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            selectedCovers.mapNotNull { (day, item) -> item.photos.firstOrNull()?.takeIf {
                photos.readableImage(it)
            }?.let { ref -> day?.let { it to ref } } }.toMap()
        }
    }
    // An open album or cover picker must keep the original date even if the
    // calendar behind it rolls into another month.
    var albumDay by rememberSaveable { mutableStateOf<Long?>(null) }
    var choosingHealthDay by rememberSaveable { mutableStateOf<Long?>(null) }
    var detailHealthDay by rememberSaveable { mutableStateOf<Long?>(null) }
    var visitId by rememberSaveable { mutableStateOf<String?>(null) }
    fun openVisit(id: String, epoch: Long) {
        detailHealthDay = epoch
        visitId = id
    }
    val openId = visitId
    if (openId != null) {
        val close = { visitId=null }
        JournalFullScreen(close,canDismiss=false,background=Paper) {
            VisitScreen(app,openId,detailHealthDay,back=close)
        }
    } else choosingHealthDay?.let { epoch ->
        val rows by remember(datesDao,epoch,today) { datesDao.visitsOn(epoch,today.toEpochDay()) }.collectAsState(initial=null)
        val date = LocalDate.ofEpochDay(epoch)
        if (rows?.isEmpty()==true) LaunchedEffect(epoch) { choosingHealthDay=null }
        else JournalFormSheet("当天健康记录",{choosingHealthDay=null},actions={}) {
            LazyColumn(verticalArrangement=Arrangement.spacedBy(10.dp)) {
                items(rows.orEmpty(),key={it.id}) { visit ->
                    JournalChoiceRow(visit.referenceLabel(),visit.summaryFor(date),JournalIcons.Heart) {
                        openVisit(visit.id,epoch)
                    }
                }
            }
        }
    }
    if (photoMode && guide == null && albumDay == null && coverDay == null) FeatureTip(Tip.CalendarPhoto)
    albumDay?.let { epoch ->
        val date = LocalDate.ofEpochDay(epoch)
        DayPhotos(date,days,photos,{albumDay=null},onOpen,initialMonthly=covers[date].isNullOrEmpty())
    }
    coverDay?.let { epoch ->
        val date = LocalDate.ofEpochDay(epoch)
        val current = savedCovers.find { it.kind == "cover" && it.epochDay == epoch }
        CalendarCoverPicker(date, days[date].orEmpty(), photos, current) { coverDay = null }
    }

    var positioned by rememberSaveable(selected, initialRecord) { mutableStateOf(false) }
    LaunchedEffect(initialRecord, daily, positioned) {
        if (initialRecord != null && !positioned) {
            val index = daily.indexOfFirst { it !is CalendarRecord.Later && it.kind.name.lowercase() + "/" + it.id == initialRecord }
            if (index >= 0) {
                state.scrollToItem(index + 1 + mail[selected].orEmpty().size+draftRows)
                positioned = true
            }
        }
    }
    val threshold = with(LocalDensity.current) { 26.dp.toPx() }
    val compact by rememberUpdatedState(week)
    val change by rememberUpdatedState(setWeek)
    val connection = remember(state,threshold) {
        object : NestedScrollConnection {
            var drag = 0f
            var changedMode = false
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                val y = available.y
                if (source != NestedScrollSource.UserInput || y == 0f) return Offset.Zero
                if (changedMode) return Offset(0f,y)
                val folding = !compact && y < 0
                val unfolding = compact && y > 0 && !state.canScrollBackward
                if (!folding && !unfolding) { drag=0f; return Offset.Zero }
                drag += y
                if (kotlin.math.abs(drag) >= threshold) { changedMode=true; change(folding); drag=0f }
                return Offset(0f,y)
            }
            override suspend fun onPreFling(available: Velocity): Velocity {
                drag=0f
                val consumed = if (changedMode) Velocity(0f,available.y) else Velocity.Zero
                changedMode=false
                return consumed
            }
        }
    }
    var choosingMonth by rememberSaveable { mutableStateOf(false) }
    if (choosingMonth) YearMonthPicker(month, onDismiss={choosingMonth=false},onApply={ target ->
        browseMonth(target)
        choosingMonth=false
    })
    val page by rememberUpdatedState<(Long) -> Unit> { step ->
        if(week) browseDate(day.plusWeeks(step),onBrowse) else browseMonth(month.plusMonths(step))
    }
    BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal=16.dp).padding(top=6.dp)) {
        // Reserve the same date and sticker slots even on a week with no entries.
        val rowHeight = ((maxHeight - 180.dp) / 6).coerceIn(48.dp, 75.dp)
        // Keep the date and mood slots stable as selection moves between days.
        val dateDiameter = minOf(40.dp, rowHeight * .54f)
        val tight = maxWidth.value / LocalDensity.current.fontScale < 290f
        val datesAbove = guide == GuideStep.DATES && (!week || maxHeight < 450.dp)
        val hintHeight = (maxHeight - 88.dp).coerceAtLeast(0.dp)
        Column(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(CardPaper)
                .pointerInput(threshold) {
                    var distance = Offset.Zero
                    var axis: Orientation? = null
                    var folded = false
                    val pageThreshold = 40.dp.toPx()
                    detectDragGestures(
                        onDragStart = { distance = Offset.Zero; axis = null; folded = false },
                        onDragEnd = {
                            if (axis == Orientation.Horizontal && abs(distance.x) >= pageThreshold)
                                page(if (distance.x < 0) 1 else -1)
                        }
                    ) { pointer, amount ->
                        pointer.consume()
                        distance += amount
                        if (axis == null && distance.getDistance() >= viewConfiguration.touchSlop)
                            axis = if (abs(distance.x) > abs(distance.y)) Orientation.Horizontal else Orientation.Vertical
                        if (axis == Orientation.Vertical && !folded && abs(distance.y) >= threshold) {
                            val showWeek = distance.y < 0
                            if (compact != showWeek) change(showWeek)
                            folded = true
                        }
                    }
                }
                .padding(horizontal=10.dp).padding(top=10.dp)) {
                Row(Modifier.fillMaxWidth().padding(start = if (tight) 8.dp else 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    MonthHeading(month.year.toString()+"年"+month.monthValue+"月","选择年月",MaterialTheme.typography.titleMedium) { choosingMonth=true }
                    TextButton({browseDate(today,onBrowse)}, contentPadding = if (tight) PaddingValues(horizontal = 4.dp)
                        else ButtonDefaults.TextButtonContentPadding) { Text("今天", maxLines = 1) }
                    CalendarViewSwitch(photoMode) { photoMode=it }
                }
                Row { weekdays.forEach { label ->
                    Box(Modifier.weight(1f).height(28.dp),contentAlignment=Alignment.Center) {
                        Text(label.toString(),style=MaterialTheme.typography.bodySmall,color=SecondaryInk)
                    }
                } }
                // Slide the other weeks away around the selected week, keeping the weekday header still.
                Column(Modifier.fillMaxWidth().clipToBounds().layout { measurable, constraints ->
                    val grid=measurable.measure(constraints.copy(minHeight=0,maxHeight=androidx.compose.ui.unit.Constraints.Infinity))
                    val rowPx=grid.height/rows
                    val visible=(rowPx+(grid.height-rowPx)*expanded).roundToInt()
                    layout(grid.width,visible.coerceIn(constraints.minHeight,constraints.maxHeight)) {
                        grid.placeRelative(0,-(anchorRow*rowPx*(1-expanded)).roundToInt())
                    }
                }) {
                repeat(rows) { row ->
                    Row(Modifier.height(rowHeight)) {
                        repeat(7) { col ->
                            val date = first.plusDays((row*7+col).toLong())
                            if (date.month != month.month && (!week || row!=anchorRow)) Spacer(Modifier.weight(1f))
                            else {
                                val records=days[date].orEmpty()
                                val moods=remember(records) { resolveDiaryMoods(records.filterIsInstance<CalendarRecord.Diary>().flatMap {it.entry.moods}) }
                                val types=records.map {it.kind.label}.distinct()
                                val hasLetter = date.toEpochDay() in mail
                                val born=birthdays[date].orEmpty()
                                val description=(if(types.isEmpty()) "无记录" else (types + moods.map {it.label}).joinToString("、")) + if(hasLetter) "，有来信" else ""
                                Column(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(8.dp))
                                    .combinedClickable(interactionSource=remember { MutableInteractionSource() }, indication=null,
                                        onLongClickLabel="在这天记录",onLongClick=if(createOnDay==null)null else {{createDate=date}}) {
                                        if(date==day && born.isNotEmpty()) calendarScope.launch { state.animateScrollToItem(0) }
                                        browseDate(date,onSelect)
                                    }.semantics {
                                        this.selected = date == day
                                        contentDescription = (listOf(date.toString()) + occasions[date].orEmpty().map { it.name } + description + born.map{it.name+"的生日"} + listOfNotNull("有草稿".takeIf { date in draftDays })).joinToString("，")
                                    },
                                    horizontalAlignment=Alignment.CenterHorizontally) {
                                    val picture = if(records.any { it !is CalendarRecord.Later }) validCovers[date.toEpochDay()] ?: covers[date]?.firstOrNull() else null
                                    if(photoMode && picture!=null) {
                                        Box(Modifier.fillMaxWidth()) {
                                            CalendarPictureCell(date, date==day, picture, photos, occasions[date]?.firstOrNull()?.icon,hasLetter)
                                            if(date in draftDays) DraftPencil(Modifier.align(Alignment.TopStart))
                                            if(born.isNotEmpty()) PartyHat(Modifier.align(Alignment.BottomEnd).size(16.dp).background(CardPaper,CircleShape))
                                        }
                                    } else {
                                        Box(Modifier.fillMaxWidth(),contentAlignment=Alignment.Center) {
                                            CalendarDayNumber(date.dayOfMonth,date==day,date==today,
                                                occasions[date]?.firstOrNull()?.icon,dateDiameter)
                                            if(date in draftDays) DraftPencil(Modifier.align(Alignment.TopStart))
                                            if(born.isNotEmpty()) PartyHat(Modifier.align(Alignment.TopEnd).size(14.dp))
                                        }
                                        if(moods.isNotEmpty()) {
                                            Box(Modifier.fillMaxWidth()) {
                                                CalendarMoodIcons(moods)
                                                if(hasLetter) Image(painterResource(R.drawable.occasion_letter),null,
                                                    Modifier.align(Alignment.TopEnd).size(15.dp).background(CardPaper,CircleShape))
                                            }
                                        } else if(hasLetter) Image(painterResource(R.drawable.occasion_letter),null,Modifier.size(25.dp))
                                        else if(records.isNotEmpty()) Box(Modifier.padding(top=6.dp).size(4.dp).background(Clay,CircleShape))
                                    }
                                    if (createDate==date && createOnDay!=null) {
                                        JournalActionMenu(true,{createDate=null}) {
                                            RecordCreationOptions(date,showDateOnce=true) { kind,chosen ->
                                                createDate=null
                                                createOnDay(kind,chosen)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                }
                if(photoMode && expanded==1f && !week){
                    val fronts=remember(month,days,covers,validCovers){
                        (1..month.lengthOfMonth()).mapNotNull { number ->
                            val date=month.atDay(number)
                            if(days[date].orEmpty().none { it !is CalendarRecord.Later })null
                            else (validCovers[date.toEpochDay()] ?: covers[date]?.firstOrNull())?.let { date to it }
                        }
                    }
                    if(fronts.isNotEmpty())MonthColors(fronts,photos,records={date,ref->
                        val keys=selectedCovers[date.toEpochDay()]?.takeIf{ref in it.photos}?.recordKeys.orEmpty()
                        val options=days[date].orEmpty()
                        if(keys.isEmpty())options else options.filter{it.sourceKey in keys}
                    }){date->browseDate(date,onSelect);setWeek(true)}
                }
                val toggleLabel=if(week) "展开月历" else "收起为周历"
                val weather=remember(days,day){ weatherVisitor(day,days) }
                Box(Modifier.fillMaxWidth().height(32.dp).clickable(onClickLabel=toggleLabel){setWeek(!week)}
                    .semantics {contentDescription=toggleLabel},contentAlignment=Alignment.Center) {
                    Spacer(Modifier.size(26.dp,3.dp).background(Hairline,CircleShape))
                    if(weather!=null) WeatherVisitor(weather,Modifier.align(Alignment.CenterEnd).padding(end=24.dp))
                }
            }
            if (guide == GuideStep.DATES && !datesAbove) {
                Box(Modifier.fillMaxWidth().padding(top=16.dp), contentAlignment=Alignment.TopCenter) { hint(false) }
            }
            LazyColumn(Modifier.fillMaxWidth().weight(1f).nestedScroll(connection),state=state,
                verticalArrangement=Arrangement.Top,contentPadding=PaddingValues(top=18.dp,bottom=84.dp)) {
                item(key="date") {
                    DailyDateHeader(day.monthValue.toString()+"月"+day.dayOfMonth+"日 · 星期"+weekdays[day.dayOfWeek.value-1],
                        health, Modifier.fillMaxWidth().padding(start=8.dp,end=4.dp,bottom=12.dp))
                    val hasPictures=!covers[day].isNullOrEmpty()
                    if(photoMode || hasPictures || healthRows.isNotEmpty()) FlowRow {
                        if(photoMode || hasPictures) TextButton({albumDay=selected}) {
                            JournalIcon(JournalIcons.Photo,null,Modifier.size(17.dp))
                            Spacer(Modifier.width(6.dp));Text(if(hasPictures)"当天照片" else "月相册")
                        }
                        if (photoMode && (hasPictures || selected in selectedCovers)) {
                            TextButton({ coverDay = selected }) { Text("挑选当天封面") }
                        }
                        if (healthRows.isNotEmpty()) TextButton({
                            val single = healthRows.singleOrNull()
                            if (single!=null) openVisit(single.id,selected) else choosingHealthDay=selected
                        }) {
                            JournalIcon(JournalIcons.Heart,null,Modifier.size(17.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if(healthRows.size==1)"健康记录" else "健康记录 · ${healthRows.size}")
                        }
                    }
                    BirthdayList(birthdays[day].orEmpty(),LocalShortcuts.current?.person)
                    occasions[day]?.let { marks -> OccasionRows(marks) }
                }
                items(mail[selected].orEmpty(),key={"letter/"+it.id}) { letter ->
                    Surface(onClick={envelope=letter.id},modifier=Modifier.padding(bottom=12.dp),shape=personalCard,color=CardPaper) { LetterLine(letter,today) }
                }
                if(dayDrafts.isNotEmpty())item(key="unfinished/$selected") {
                    val draft=dayDrafts.first()
                    val multiple=dayDrafts.size>1
                    Row(Modifier.fillMaxWidth().padding(bottom=12.dp).clip(journalFieldShape)
                        .clickable(onClickLabel=if(multiple)"选择草稿" else "继续写"+draft.kind.label){
                            if(multiple)pickingDraft=true else resumeDraft(draft)
                        }
                        .heightIn(min=44.dp).padding(horizontal=8.dp,vertical=9.dp),verticalAlignment=Alignment.CenterVertically,
                        horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                        JournalIcon(JournalIcons.Pencil,null,Modifier.size(17.dp),tint=DateAccent)
                        Text(if(multiple)"${dayDrafts.size} 份草稿" else draft.kind.label+"草稿",style=MaterialTheme.typography.labelMedium,color=DateAccent)
                        Text(draft.preview,Modifier.weight(1f),style=MaterialTheme.typography.bodyMedium,color=SecondaryInk,
                            maxLines=1,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        JournalIcon(JournalIcons.Forward,null,Modifier.size(15.dp),tint=SecondaryInk)
                    }
                }
                if(guide==null && daily.isEmpty() && dayDrafts.isEmpty() && mail[selected].isNullOrEmpty() && healthRows.isEmpty()) item(key="empty/$selected") {
                    EmptyDayCompanion(day, today)
                }
                items(daily,key={it.key}) { row ->
                    NewRecordMotion(arrival?.takeIf { it.key==row.key }) { sleeping ->
                        TimelineEntry(row,photos,onOpen,sleeping)
                    }
                }
                if(previous.isNotEmpty()) {
                    item {
                        Surface(onClick={flashback=!flashback},color=CardPaper,shape=personalCard,modifier=Modifier.padding(top=14.dp)) {
                            Row(Modifier.fillMaxWidth().padding(horizontal=16.dp,vertical=14.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                                val pastItems=days[previous.first()].orEmpty()
                                val print by produceState<android.graphics.Bitmap?>(null,pastItems,photos) {
                                    value=null
                                    for(entry in pastItems) {
                                        for(ref in entry.pictureRefs()) {
                                            value=photos.decode(ref,160) ?: continue
                                            return@produceState
                                        }
                                    }
                                }
                                key(day,flashback){
                                    val hug=remember { flashback && kotlin.random.Random.nextInt(8)==0 }
                                    MemoryCompanion(if(hug && print!=null)Pose.HugPhoto else Pose.OldPhoto,Modifier.width(60.dp),print)
                                }
                                Text("往年的今天",Modifier.weight(1f),style=MaterialTheme.typography.titleSmall)
                                Text(if(flashback)"收起" else "${day.year-previous.first().year} 年前",color=SecondaryInk,style=MaterialTheme.typography.bodySmall)
                                JournalIcon(JournalIcons.Chevron,null,Modifier.size(15.dp),tint=SecondaryInk)
                            }
                        }
                    }
                    if(flashback) previous.forEach { past ->
                        item(key="flashback/$past") {
                            MemoryDayHeading(past,days[past].orEmpty(),daily,photos) { comparingDays=it }
                        }
                        items(days[past].orEmpty(),key={"past/"+it.key}) { record ->
                            val diary = (record as? CalendarRecord.Diary)?.entry
                            val focus = if (diary==null) null else key(diary,savedCovers) {
                                produceState<SearchFocus?>(null) {
                                    value=kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                                        diary.flashbackFocus(savedCovers)
                                    }
                                }.value
                            }
                            TimelineEntry(record,photos,{ row ->
                                if(focus!=null && onExcerpt!=null) onExcerpt(row.id,focus) else onOpen(row)
                            },false,quote=focus?.word,bookmarked=focus!=null)
                        }
                    }
                }
            }
        }
        // Float over the month without changing the grid's measurements or touch targets.
        if (guide == GuideStep.FIND || datesAbove) {
            Box(Modifier.matchParentSize().background(Paper.copy(alpha=.55f)))
            Box(Modifier.align(if (datesAbove) Alignment.TopCenter else Alignment.TopEnd)
                .heightIn(max=hintHeight).padding(top=8.dp)) { hint(datesAbove) }
        }
    }
}

@Composable
private fun DraftPencil(modifier:Modifier) {
    JournalIcon(JournalIcons.Pencil,null,modifier.size(15.dp).background(CardPaper,CircleShape).padding(1.dp))
}

@Composable
private fun OccasionRows(marks: List<CalendarOccasion>) {
    var preview by remember { mutableStateOf<CalendarOccasion?>(null) }
    Column(Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
        marks.forEach { mark ->
            Row(
                Modifier.clip(CircleShape)
                    .clickable(onClickLabel = "查看团子动画") { preview = mark }
                    .heightIn(min = 44.dp).padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Image(painterResource(mark.icon), null, Modifier.size(22.dp))
                Text(mark.name, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.bodyMedium)
                JournalIcon(JournalIcons.Play, null, Modifier.size(13.dp), tint = SecondaryInk.copy(alpha = .68f))
            }
        }
    }
    preview?.takeIf { it in marks }?.let { mark ->
        JournalFormSheet(mark.name, { preview = null }, actions = {}) {
            Box(Modifier.fillMaxWidth().padding(bottom = 16.dp), contentAlignment = Alignment.Center) {
                OccasionCompanion(mark.icon, Modifier.widthIn(max = 212.dp).fillMaxWidth())
            }
        }
    }
}

@Composable
internal fun CalendarDayNumber(number: Int, selected: Boolean, today: Boolean,
    @androidx.annotation.DrawableRes icon: Int? = null, diameter: Dp = 32.dp) {
    val highlight = when {
        selected -> Modifier.background(DateWash, CircleShape)
        today -> Modifier.border(1.dp, Hairline, CircleShape)
        else -> Modifier
    }
    Box(Modifier.width(diameter).aspectRatio(1f).then(highlight),
        contentAlignment = Alignment.Center) {
        if (icon != null) Image(painterResource(icon), null, Modifier.size(minOf(28.dp,diameter * .82f)))
        else {
            val style = if (selected) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium
            val size = with(LocalDensity.current) { minOf(style.fontSize.toDp(), diameter * .72f).toSp() }
            Text(number.toString(), style = style, fontSize = size, maxLines = 1,
                color = if (selected || today) DateAccent else Ink)
        }
    }
}

@Composable
private fun CalendarMoodIcons(moods: List<Mood>) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (moods.size == 1) {
            DiaryFace(moods.first(),
                Modifier.align(Alignment.Center).size(minOf(38.dp, maxWidth, maxHeight)))
        } else {
            // Stagger the two faces so both stay legible within a single date cell.
            val size = minOf(34.dp, maxWidth * 0.61f, maxHeight / 1.27f)
            val offset = size * 0.27f
            val width = minOf(maxWidth, size * 2)
            Box(Modifier.align(Alignment.Center).width(width).height(size + offset)) {
                DiaryFace(moods[0], Modifier.align(Alignment.TopStart).size(size))
                DiaryFace(moods[1], Modifier.align(Alignment.BottomEnd).size(size))
                if (moods.size > 2) {
                    Text("+${moods.size - 2}", Modifier.align(Alignment.BottomStart)
                        .background(CardPaper, CircleShape).padding(horizontal = 2.dp),
                        color = Ink, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                }
            }
        }
    }
}

@Composable
internal fun PersonalScreen(entries: List<DiaryEntry>, thoughts: List<com.localdiary.android.data.Thought>, food: List<com.localdiary.android.data.Thought>, maps: OfflineMaps, resumeDraft: (DraftSummary) -> Unit, openRecord: (String, Boolean) -> Unit, jumpTo: ((String,Boolean,SearchFocus?)->Unit)?=null, replayGuide:(()->Unit)?=null) {
    var section by rememberSaveable { mutableStateOf("") }
    var draftOrigin by rememberSaveable { mutableStateOf("") }
    var showingTrash by rememberSaveable { mutableStateOf(false) }
    var showFontLicense by rememberSaveable { mutableStateOf(false) }
    val profileReturn = LocalProfileReturn.current
    if (section.isNotEmpty() || showingTrash || showFontLicense) DisposableEffect(profileReturn) {
        profileReturn?.home = {
            section = ""
            draftOrigin = ""
            showingTrash = false
            showFontLicense = false
        }
        onDispose { profileReturn?.home = null }
    }
    if(section=="小成就"){ MedalShelf {section=""};return }
    if(section=="团子的衣柜"){ Wardrobe {section=""};return }
    if(section=="外观"){AppearancePage {section=""};return}
    if(section=="给未来的信") {
        LetterBox(androidx.compose.ui.platform.LocalContext.current.applicationContext as DiaryApplication,
            visit={openRecord(it.id,true)}) {section=""}
        return
    }
    if (section in revisitSections || section in listOf("那段日子","我的收藏","专题")) {
        RevisitScreen(if(section == "那段日子") "专题" else section, entries, thoughts + food, openRecord, { section = "" },jumpTo)
        return
    }
    if (section in listOf("人物","健康记录","就医记录","草稿箱","生日与纪念日")) {
        if (section == "草稿箱") {
            DraftBox(rememberDraftSummaries(thoughts, food), { section = draftOrigin }, resumeDraft,
                missingFirst = draftOrigin == "备份与恢复")
            return
        }
        if (section == "生日与纪念日") {
            AnnualDatesScreen { section = "" }
            return
        }
        PersonalSection(section, entries, thoughts + food, openRecord) { section = "" }
        return
    }
    if (showingTrash) {
        RecentlyDeleted(onBack = { showingTrash = false })
        return
    }
    if (showFontLicense) {
        val resources = androidx.compose.ui.platform.LocalResources.current
        val notice = remember(resources) {
            resources.openRawResource(R.raw.oppo_sans_4_license).bufferedReader(Charsets.UTF_8).use { it.readText() }
        }
        SummaryPage("字体许可", onBack = { showFontLicense = false }) {
            PersonalPaper { Text(notice, Modifier.padding(vertical=16.dp),style = MaterialTheme.typography.bodyMedium) }
        }
        return
    }
    if(section=="存储空间") {
        StoragePage(maps,{section="设置"},{draftOrigin="存储空间";section="草稿箱"})
        return
    }
    if(section=="使用指引" && replayGuide!=null) {
        GuideLibrary({section="设置"}) { section=""; replayGuide() }
        return
    }
    if(section=="桌面摘句"){ DeskQuotePage {section="设置"};return }
    if(section=="设置") {
        SummaryPage("设置",{section=""}) {
            SettingsGroup("写日记") {
                DiaryCutoffSetting()
                SettingRow("桌面摘句",symbol=JournalIcons.Diary){section="桌面摘句"}
            }
            SettingsGroup("地图与定位") {
                AmapSettingsRow()
                var auto by remember { mutableStateOf(maps.autoLocate) }
                val names = (androidx.compose.ui.platform.LocalContext.current.applicationContext as DiaryApplication).placeNames
                var online by remember { mutableStateOf(names.onlineNames) }
                Row(Modifier.fillMaxWidth().padding(horizontal=16.dp,vertical=4.dp),verticalAlignment=Alignment.CenterVertically) {
                    JournalIcon(JournalIcons.Locate,null,Modifier.size(20.dp))
                    Spacer(Modifier.width(14.dp))
                    Text("新建日记时定位",Modifier.weight(1f),style=MaterialTheme.typography.bodyLarge)
                    JournalToggle(auto,{ auto=it; maps.autoLocate=it })
                }
                Row(Modifier.fillMaxWidth().padding(horizontal=16.dp,vertical=4.dp),verticalAlignment=Alignment.CenterVertically) {
                    JournalIcon(JournalIcons.OfflineMap,null,Modifier.size(20.dp))
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text("联网识别地点名称", style=MaterialTheme.typography.bodyLarge)
                        Text("本地未收录场所时，用坐标向高德查询", style=MaterialTheme.typography.bodySmall,color=SecondaryInk)
                    }
                    JournalToggle(online,{ online=it; names.onlineNames=it })
                }
            }
            SettingsGroup("本机数据") {
                SettingRow("存储空间",symbol=JournalIcons.Folder){section="存储空间"}
            }
            SettingsGroup("关于应用") {
                if(replayGuide!=null) SettingRow("使用指引",symbol=JournalIcons.Diary){section="使用指引"}
                SettingRow("字体许可","OPPO Sans 4.0",symbol=JournalIcons.FontLicense,click={ showFontLicense=true })
            }
        }
        return
    }
    if(section=="备份与恢复") {
        androidx.activity.compose.BackHandler { section="" }
        BackupPage(reviewDrafts = { draftOrigin="备份与恢复"; section="草稿箱" }, openRecord = openRecord) { section="" }
        return
    }
    FeatureTip(Tip.Profile)
    ScreenHeading("我的") {
        RaisedIconAction({section="设置"}) { JournalIcon(JournalIcons.Settings,"设置",Modifier.size(21.dp)) }
    }
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal=18.dp,vertical=8.dp),
        verticalArrangement=Arrangement.spacedBy(16.dp)) {
        Box(Modifier.padding(horizontal=12.dp)) {
            val totalDays=remember(entries,thoughts,food) {
                (entries.map{it.epochDay} + (thoughts+food).map{thoughtTime(it).toLocalDate().toEpochDay()}).distinct().size
            }
            RecordCounts(listOf("天有记录" to totalDays,"条生活记录" to entries.size+thoughts.size+food.size))
        }
        SettingsGroup("关于我") {
            SettingRow("外观",appearance.label,symbol=JournalIcons.AppearanceIcon){section="外观"}
            SettingRow("团子的衣柜",symbol=JournalIcons.Smile) { section="团子的衣柜" }
            SettingRow("人物",symbol=JournalIcons.Person) { section="人物" }
            SettingRow("生日与纪念日",symbol=JournalIcons.Calendar) { section="生日与纪念日" }
            SettingRow("健康记录",symbol=JournalIcons.Heart) { section="健康记录" }
        }
        SettingsGroup("收集与回忆") {
            SettingRow("小成就",symbol=JournalIcons.Statistics) { section="小成就" }
            SettingRow("收藏与专题",symbol=JournalIcons.Bookmark) { section="收藏与专题" }
            SettingRow("想做的小事",symbol=JournalIcons.DonePage) { section="想做的小事" }
            SettingRow("给未来的信",symbol=JournalIcons.Envelope) { section="给未来的信" }
            SettingRow("随便翻翻",symbol=JournalIcons.Diary) { section="随便翻翻" }
        }
        SettingsGroup("记录管理") {
            SettingRow("草稿箱",symbol=JournalIcons.Pencil) { draftOrigin=""; section="草稿箱" }
            SettingRow("最近删除",symbol=JournalIcons.Trash) { showingTrash=true }
            ProfileBackup { section="备份与恢复" }
        }
    }
}
