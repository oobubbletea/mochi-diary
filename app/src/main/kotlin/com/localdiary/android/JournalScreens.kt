package com.localdiary.android

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.FloatingActionButton
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableLongStateOf
import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.draw.scale
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.foundation.indication
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.ripple
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import kotlinx.coroutines.launch
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.material3.FilterChip
import com.localdiary.android.data.FoodDetails
import com.localdiary.android.data.DrinkTemperature
import com.localdiary.android.data.DrinkSugar
import com.localdiary.android.data.FoodKind
import com.localdiary.android.data.DiaryEntry
import com.localdiary.android.data.LocalPhotos
import com.localdiary.android.data.Thought
import com.localdiary.android.data.Visit
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

private val navigationShadow = 4.dp

@Composable
internal fun RaisedIconAction(onClick: () -> Unit, enabled: Boolean = true, modifier: Modifier = Modifier,
    surface: Color = CardPaper, tint: Color = SecondaryInk, icon: @Composable () -> Unit) {
    val interactions = remember { MutableInteractionSource() }
    Box(modifier.size(48.dp).clickable(interactionSource = interactions, indication = null,
        role = Role.Button, enabled = enabled, onClick = onClick), contentAlignment = Alignment.Center) {
        Box(Modifier.size(38.dp).shadow(if (enabled) navigationShadow else 0.dp, CircleShape)
            .clip(CircleShape).background(if (enabled) surface else surface.copy(alpha = 0.48f))
            .indication(interactions, ripple()), contentAlignment = Alignment.Center) {
            CompositionLocalProvider(LocalContentColor provides if (enabled) tint else tint.copy(alpha = 0.62f), content = icon)
        }
    }
}

private val tabShape = RoundedCornerShape(12.dp)
private val photoShape = RoundedCornerShape(10.dp)
private val panelShape = RoundedCornerShape(15.dp)
private val monthFormat = DateTimeFormatter.ofPattern("yyyy年M月")
private val timeFormat = DateTimeFormatter.ofPattern("HH:mm")
internal val fullDateFormat = DateTimeFormatter.ofPattern("yyyy年M月d日")
private val monthDayFormat = DateTimeFormatter.ofPattern("M月d日")

internal fun thoughtTime(thought: Thought): ZonedDateTime =
    Instant.ofEpochMilli(thought.createdAt).atZone(ZoneId.of(thought.zoneId))

@Composable
internal fun JournalScaffold(
    messages: SnackbarHostState,
    bottomBar: @Composable () -> Unit,
    content: @Composable (PaddingValues) -> Unit,
) {
    Scaffold(containerColor = Paper, bottomBar = bottomBar, snackbarHost = { SnackbarHost(messages) }, content = content)
}

@Composable
internal fun JournalTabs(tab: JournalTab, enabled: Boolean, canReturnHome: Boolean = false, onSelect: (JournalTab) -> Unit) {
    Column(Modifier.background(Paper).windowInsetsPadding(WindowInsets.navigationBars).padding(horizontal = 40.dp, vertical = 6.dp)) {
        Row(
            Modifier.fillMaxWidth().shadow(navigationShadow, CircleShape).background(CardPaper, CircleShape)
                .padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            for (item in listOf(JournalTab.Diary, JournalTab.Map, JournalTab.Profile)) {
                val selected = item == tab
                val tint = if (selected) Ink else SecondaryInk
                val label = item.label
                val interactions = remember(item) { MutableInteractionSource() }
                val pressed by interactions.collectIsPressedAsState()
                val focused by interactions.collectIsFocusedAsState()
                val hovered by interactions.collectIsHoveredAsState()
                val indicatorColor = when {
                    pressed -> Ink.copy(alpha = 0.18f)
                    focused || hovered -> Ink.copy(alpha = 0.12f)
                    selected -> QuietSurface
                    else -> Color.Transparent
                }
                Column(
                    Modifier.weight(1f)
                        .then(if (canReturnHome && selected && item == JournalTab.Profile) {
                            // An already selected tab is otherwise not actionable to accessibility services.
                            Modifier.clickable(interactionSource = interactions, indication = null, enabled = enabled,
                                role = Role.Button, onClickLabel = "回到我的首页") { onSelect(item) }
                        } else Modifier.selectable(selected, interactionSource = interactions, indication = null,
                            enabled = enabled, role = Role.Tab, onClick = { onSelect(item) }))
                        .heightIn(min = 48.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(Modifier.size(44.dp,26.dp).background(indicatorColor, CircleShape),
                        contentAlignment=Alignment.Center) {
                        JournalIcon(item.icon, null, Modifier.size(19.dp),
                            tint = if (selected) Ink else SecondaryInk.copy(alpha = 0.76f))
                    }
                    Text(label, style = MaterialTheme.typography.labelMedium, color = tint)
                }
            }
        }
    }
}

@Composable
internal fun DiaryScreen(entries: List<DiaryEntry>, photos: LocalPhotos, thoughts: List<Thought>, food: List<Thought>, openSearch: (String, Boolean, SearchFocus?) -> Unit, viewSearchDay: (PersonRecord) -> Unit, resumeDraft: (DraftSummary) -> Unit, selectedDay: Long, onSelect: (Long)->Unit, onBrowse:(Long)->Unit=onSelect, explicitDay:Boolean=true, onCreate: (RecordKind, LocalDate)->Unit, onEdit: (DiaryEntry) -> Unit, onMoment: (Thought) -> Unit,
    guide: GuideStep? = null, changeGuide: (GuideStep?) -> Unit = {}, previewHistoryDay: ((LocalDate) -> Unit)? = null) {
    var summary by rememberSaveable { mutableStateOf(false) }
    var listView by rememberSaveable { mutableStateOf(false) }
    var searching by rememberSaveable { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    fun closeSearch() {
        searching = false
        focus.clearFocus()
    }
    val homeState = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    var week by rememberSaveable { mutableStateOf(true) }
    LaunchedEffect(guide) {
        if (guide != null) {
            summary = false
            listView = false
            closeSearch()
        }
    }
    BackHandler(guide != null) { changeGuide(null) }
    fun seeRecords() { changeGuide(null); listView = true }
    fun seeSummary() { changeGuide(null); summary = true }
    fun toggleSearch() {
        changeGuide(null)
        if (searching) closeSearch() else searching = true
    }
    if (summary) {
        RecordSummaries(entries, thoughts, food, photos, { summary = false }, onEdit, onMoment,
            initialYear = LocalDate.ofEpochDay(selectedDay).year, viewDay = previewHistoryDay)
        return
    }
    val days = rememberCalendarRecords(entries, thoughts, food)
    val openRecord: (CalendarRecord)->Unit = { record ->
        changeGuide(null)
        when(record) {
            is CalendarRecord.Diary -> onEdit(record.entry)
            is CalendarRecord.Moment -> onMoment(record.entry)
            is CalendarRecord.Later -> {
                openSearch(record.parent.id, record.parent is CalendarRecord.Diary, record.focus())
            }
        }
    }
    if(listView) {
        RecordHistory(days,photos,entries,thoughts,food,{listView=false},openRecord,resumeDraft,openSearch,viewSearchDay) { day ->
            if (previewHistoryDay != null) previewHistoryDay(day)
            else {
                listView = false
                onSelect(day.toEpochDay())
            }
        }
        return
    }
    BackHandler(searching) { closeSearch() }
    ScreenHeading("日历") {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            if (!searching) {
                RaisedIconAction(::seeRecords) {
                    JournalIcon(JournalIcons.ListView,"全部记录",tint=SecondaryInk)
                }
            }
            if (!searching) RaisedIconAction(::seeSummary) { JournalIcon(JournalIcons.Statistics, "总结") }
            RaisedIconAction(::toggleSearch) {
                JournalIcon(if (searching) JournalIcons.Close else JournalIcons.Search,
                    stringResource(if (searching) R.string.close else R.string.search_diary), tint = SecondaryInk)
            }
        }
    }
    if (searching) {
        RecordSearch(entries,thoughts,food,null,viewSearchDay,openSearch)
        return
    }
    Box(Modifier.fillMaxSize()) {
        val hint: @Composable (Boolean) -> Unit = { below ->
            if (guide != null) HomeGuideHint(guide, week, below, changeGuide, ::seeRecords, ::seeSummary, ::toggleSearch)
        }
        homeState.SaveableStateProvider("home-calendar") {
            val drafts = rememberDraftSummaries(thoughts,food)
            val unfinished = remember(drafts) {
                drafts.mapNotNull { it.day }.toSet()
            }
            DiaryCalendar(days, photos, selectedDay, { changeGuide(null); onSelect(it) }, openRecord,
                week, { week=it; changeGuide(null) }, guide=guide, hint=hint,
                draftDays=unfinished, dayDrafts=drafts.filter {it.day?.toEpochDay()==selectedDay}, resumeDraft=resumeDraft,
                createOnDay={ kind,date ->
                    changeGuide(null)
                    onSelect(date.toEpochDay())
                    onCreate(kind,date)
                },
                onBrowse={ changeGuide(null); onBrowse(it) },
                onExcerpt={ id,focus -> changeGuide(null); openSearch(id,true,focus) })
        }
        if (guide == GuideStep.WRITE) {
            Box(Modifier.align(Alignment.BottomEnd).padding(horizontal=16.dp).padding(bottom=86.dp)) { hint(true) }
        }
        RecordCreateMenu(Modifier.align(Alignment.BottomEnd).padding(end=20.dp,bottom=16.dp),onCreate,
            selectedDay.takeIf{explicitDay}?.let(LocalDate::ofEpochDay), onOpen={changeGuide(null)})
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun QuickThoughtComposer(
    maps: OfflineMaps,
    entries: List<DiaryEntry>,
    photos: LocalPhotos,
    busy: Boolean,
    fallbackTime: ZonedDateTime?,
    draftNumber: Int,
    pendingLocationTime: String?,
    onAwaitLocation: (ZonedDateTime) -> Unit,
    onSave: (ZonedDateTime, Place?, Boolean, String, String?, List<String>, ThoughtTranscript) -> Unit,
    close: () -> Unit,
    quickKey:String="quick",
    peopleChanges:PeopleChanges?=null,
    history:List<Thought> = emptyList(),
    quickFeedback: SnackbarHostState = remember { SnackbarHostState() },
) {
    val store = (LocalContext.current.applicationContext as DiaryApplication).drafts
    androidx.compose.runtime.DisposableEffect(store, quickKey) {
        store.enterEditor(quickKey)
        onDispose { store.leaveEditor(quickKey) }
    }
    val peopleIds = peopleChanges?.added.orEmpty()
    val removedPeople = peopleChanges?.removed.orEmpty()
    val restored = remember(quickKey,draftNumber) { store.read(quickKey) }
    val chats = remember(quickKey,draftNumber) { ThoughtChats(store, quickKey, restored, "") }
    val initialText = restored?.optString("body").orEmpty()
    var header by remember(quickKey,draftNumber) { mutableStateOf(workNote(initialText)) }
    var body by remember(quickKey,draftNumber) { mutableStateOf(if(header==null) initialText else initialText.substringAfter('\n',"")) }
    val draft=withWork(header,body)
    val pickWork=rememberWorkPicker(header,history) {header=it}
    var mood by remember { mutableStateOf(restored?.optString("mood")?.takeIf { it.isNotEmpty() }) }
    var selected by remember { mutableStateOf(restored?.strings("photos").orEmpty()) }
    val clock = journalClock()
    val start by rememberSaveable(quickKey, draftNumber) { mutableStateOf(restored?.quickDraftStart(clock.now()) ?: fallbackTime) }
    val details = rememberThoughtDetails(photos, selected, null, start, restored)
    var batch by rememberPhotoBatch(quickKey)
    val copying = batch != null
    var error by remember { mutableStateOf<String?>(null) }
    var photoReceipt by remember(quickKey, draftNumber) {
        mutableStateOf(restored?.optString("photoReceipt")?.takeIf { it.isNotEmpty() })
    }
    fun target() = PhotoBatchTarget(quickKey, selected, receipt = photoReceipt)
    fun persist() {
        if (store.writing(quickKey)) return
        val draft = withWork(header, body)
        if (peopleIds.isEmpty() && draft.isEmpty() && chats.value.blocks.isEmpty() && selected.isEmpty() && mood == null && details.draftMetadata == "{}") store.clearBody(quickKey)
        else store.writeMoment(quickKey, chats.value.writeTo(org.json.JSONObject(details.draftMetadata)).put("body", draft)
            .put("photos", org.json.JSONArray(selected)).put("mood", mood).put("added",org.json.JSONArray(peopleIds))
            .apply { if (removedPeople.isNotEmpty()) put("removed", org.json.JSONArray(removedPeople)) }
            .put("start", start?.toString()).put("photoReceipt", photoReceipt))
    }
    LaunchedEffect(draft, selected, mood, details.draftMetadata,peopleIds,removedPeople,chats.value) { persist() }
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_PAUSE) {
        if (!busy) persist()
    }
    LaunchedEffect(pendingLocationTime, details.locating, details.ready) {
        if (pendingLocationTime != null && !details.locating && details.ready) {
            persist()
            onSave(ZonedDateTime.parse(pendingLocationTime), details.place, details.automaticPlace, draft, mood, selected.toList(), chats.value)
        }
    }
    val focus = LocalFocusManager.current
    val quickSession = rememberEditorSession(store, "$quickKey/$draftNumber")
    val forget = photoRemoval(quickSession, { selected }, quickFeedback, busy || copying, details) { selected=it; persist() }
    var viewing by rememberSaveable(quickKey, draftNumber) { mutableStateOf<String?>(null) }
    val repairs = rememberDraftRepairs(quickKey, photos, selected, !busy && !copying && pendingLocationTime == null,
        capture = true, target = ::target, beforePick = ::persist,
        error = { viewing = null; error = it }, submit = { viewing = null; batch = it })
    StageEditorPhotos(batch, photos, ::target, finished = { batch = null; error = it.problem }) { request, staged ->
        photoReceipt = request.id
        val source = request.repair?.ref
        if (source == null) selected = selected + staged
        else {
            val ref = staged.single()
            quickSession.offer(PendingEdit.Photo(selected.indexOf(source), source, ref, "已补回照片"))
            details.replaceSource(source, ref)
            selected = selected.replaceSlot(source, ref)
        }
        persist()
    }
    val pickPhoto = albumPicker(photos, selected, captureLocation = true,
        pickerOwner = quickKey, pickerRevision = { target().revision(PhotoDestination.Moment) }, onCropped={ selected=selected+it;persist() }) { additions ->
        batch = EditorPhotoBatch(ArrayList(additions), PhotoDestination.Moment, capture = true,
            before = target().revision(PhotoDestination.Moment))
    }
    error?.let { message ->
        JournalPrompt({ error = null }, title = { Text(message) },
            confirmButton = { TextButton({ error = null }) { Text("知道了") } })
    }
    JournalPage("碎碎念", { persist(); close() }, canDismiss = !busy && !copying, actions = {
                if(peopleChanges!=null) RecordPeople("thought/"+quickKey,peopleChanges,!busy && !copying && pendingLocationTime==null,
                    currentText=draft + chats.value.blocks)
                val canRecord = !busy && !copying && pendingLocationTime == null && details.ready &&
                    (draft.isNotBlank() || selected.isNotEmpty() || mood != null || chats.value.blocks.isNotEmpty())
                SendAction(stringResource(R.string.record_thought), canRecord, locating = pendingLocationTime != null) {
                    focus.clearFocus()
                    val stamp = details.time ?: clock.now()
                    persist()
                    if (details.locating || details.refreshStalePlace()) onAwaitLocation(stamp)
                    else onSave(stamp, details.place, details.automaticPlace, draft, mood, selected.toList(), chats.value)
                }
        }) {
            FeatureTip(Tip.Thought)
            val canPickWork=!busy && !copying && pendingLocationTime==null
            header?.let{ WorkMark(it,Modifier.fillMaxWidth().clickable(enabled=canPickWork,onClick=pickWork)) }
            val hasChats = chats.chats.isNotEmpty()
            val scroll = rememberScrollState()
            Column(Modifier.fillMaxWidth().weight(1f).then(if (hasChats) Modifier.verticalScroll(scroll) else Modifier),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                RecordInput(body, { body = it }, stringResource(R.string.quick_thought),
                    modifier = Modifier.fillMaxWidth().then(if (hasChats) Modifier.heightIn(min=72.dp) else Modifier.weight(1f))
                        .padding(vertical=12.dp,horizontal=4.dp),
                    style=MaterialTheme.typography.bodyLarge, enabled = !busy, contentFont = journalSerif)
                ThoughtChatAttachments(chats, canPickWork)
                if (selected.isNotEmpty()) Box(Modifier.heightIn(max=110.dp)) {
                    PhotoStrip(photos, selected, size = 64, onView = { viewing = it }, onRemove = if (busy || copying) null else forget)
                }
            }
            // Keep the recovery action in place when a save fails. A separate
            // snackbar would repeat the missing-file warning above the keyboard.
            val feedback = quickFeedback.currentSnackbarData?.visuals
            DraftRepairBar(repairs, feedback?.takeIf { it.actionLabel == null }?.message)
            EditorUndoBar(quickFeedback, inlineError = repairs.slots.isNotEmpty())
            ThoughtControls(details, selected, maps, entries, !busy) {
                IconButton(onClick = pickPhoto, enabled = !busy && !copying) {
                    JournalIcon(JournalIcons.Photo, stringResource(R.string.add_photo), Modifier.size(20.dp), tint = Ink)
                }
                ThoughtChatButton(chats, canPickWork)
                ThoughtMoodPicker(mood, !busy, { mood = it }, compact = true)
                WorkTool(canPickWork,header,pickWork)
            }
    }
    ThoughtChatWindow(chats, photos, quickSession, (details.time ?: clock.now()).toLocalDate(), ::persist)
    var cropping by rememberSaveable { mutableStateOf<String?>(null) }
    viewing?.takeIf { it in selected }?.let { PhotoViewer(photos, it, selected, repairs=repairs, onCrop={cropping=it}, onClose = { viewing = null }) }
    cropping?.let { source ->
        PhotoCrop(photos,source,true,{cropping=null}) { ref ->
            quickSession.offer(PendingEdit.Photo(selected.indexOf(source), source, ref))
            details.replaceSource(source, ref)
            selected=selected.map{if(it==source)ref else it}
            viewing=null;cropping=null;persist()
        }
    }
}

// Validate only fields kept for the current tab. In particular, switching from
// a drink to a meal hides and discards the drink options on save.
internal fun FoodDetails.canSaveFood(key: String, note: String, photos: List<String>, people: List<String>, place: Place?): Boolean =
    (!isFoodDraft(key) && foodKind != null) || note.isNotBlank() || photos.isNotEmpty() ||
        people.isNotEmpty() || place != null || shopName.isNotBlank() ||
        (foodKind == FoodKind.Drink && (drinkName.isNotBlank() || nextOrder.isNotBlank() ||
            !drinkCategory.isNullOrBlank() || drinkTemperature != null || drinkSugar != null))

@Composable
internal fun RecordEditor(
    recordKey: String,
    isDiary: Boolean,
    existingText: String,
    existingPhotos: List<String>,
    date: LocalDate,
    photos: LocalPhotos,
    busy: Boolean,
    onBack: () -> Unit,
    maps: OfflineMaps? = null,
    entries: List<DiaryEntry> = emptyList(),
    existing: DiaryEntry? = null,
    thought: Thought? = null,
    foodHistory: List<Thought> = emptyList(),
    moments: List<Thought> = emptyList(),
    addedPeople: List<String> = emptyList(), removedPeople: List<String> = emptyList(),
    companions: (@Composable (String) -> Unit)? = null,
    commentFocus:SearchFocus?=null,
    onSave: (String, List<String>, Place?, ZonedDateTime?, DiaryDetails, FoodDetails, String?, List<Int>) -> Unit,
    onDelete: (() -> Unit)?,
    onDateChange: ((LocalDate)->Unit)? = null,
    writeAnother: (() -> Unit)? = null,
    editorBase: String? = null,
    newDiary: Boolean = false,
) {
    val context = LocalContext.current
    val drafts = (context.applicationContext as DiaryApplication).drafts
    val draftKey = if (isDiary) recordKey else "moment/"+recordKey
    val draft = remember(draftKey) { drafts.read(draftKey) }
    // A rotation or an external restore must not rebase unsaved edits onto
    // the new record. Only an intentional new draft starts without a parent.
    val baseVersion = remember(draftKey) { draft?.optString("baseVersion")?.ifBlank { null } ?: editorBase }
    val session = rememberEditorSession(drafts, draftKey)
    val document = remember(session) {
        session.document {
            EditorDocument(draft, existingText, existingPhotos, existing?.photoOffsets.orEmpty(), existing?.lettering.orEmpty())
        }
    }
    var diaryLinks by document.links
    val visits=if(isDiary) rememberDiaryVisits() else emptyList()
    fun savedVisit(v:Visit) = existing!=null && "diary/"+existing.id in v.diaryKeys
    val linkedVisits=remember(visits,existing?.id,diaryLinks) {
        visits.filter { diaryLinks.includesVisit(it.id,savedVisit(it)) }
    }
    fun toggleVisit(v:Visit) { diaryLinks=diaryLinks.toggleVisit(v.id,savedVisit(v)) }
    var pickingTopics by rememberSaveable(recordKey) { mutableStateOf(false) }
    val editScope = androidx.compose.runtime.rememberCoroutineScope()
    var photoBatch by rememberPhotoBatch(draftKey)
    var otherCopy by remember { mutableStateOf(false) }
    val copying = photoBatch != null || otherCopy
    var photoProblem by remember(recordKey) { mutableStateOf<String?>(null) }
    var photoReceipt by remember(draftKey) {
        mutableStateOf(draft?.optString("photoReceipt")?.takeIf { it.isNotEmpty() })
    }
    var weather by rememberSaveable(recordKey) { mutableStateOf(
        if (draft?.has("weather") == true) draft.weatherCode() else existing?.weather
    ) }
    var moods by rememberSaveable(recordKey) { mutableStateOf<List<String>>(draft?.optJSONArray("moods")?.let { draft.strings("moods") } ?: existing?.moods.orEmpty().toList()) }
    var text by document.body
    val isFood = thought?.isFood == true
    val momentChats = if (!isDiary && !isFood) remember(draftKey) {
        ThoughtChats(drafts, draftKey, draft, thought?.dialogue.orEmpty())
    } else null
    val peopleButton: (@Composable () -> Unit)? = if (companions == null) null else { { companions(text + momentChats?.value?.blocks.orEmpty()) } }
    // Only split off a header on open or explicit selection. Never move the cursor
    // by reinterpreting a sentence in the middle of typing.
    var workLine by document.workLine(!isDiary && !isFood)
    val workHeader=remember(workLine) {workLine?.let(::workNote)}
    val bodyText=if(workHeader==null) text else text.substringAfter('\n',"")
    val chooseWork=if(!isDiary && !isFood) rememberWorkPicker(workHeader,moments) { next ->
        workLine=next?.line
        text=withWork(next,bodyText)
    } else null
    var momentMood by rememberSaveable(recordKey) { mutableStateOf(if (draft == null) thought?.mood else draft.optString("mood").takeIf { it.isNotEmpty() }) }
    var kind by rememberSaveable(recordKey) { mutableStateOf(draft?.optString("kind")?.takeIf { it.isNotEmpty() }?.let(FoodKind::valueOf) ?: thought?.foodDetails?.foodKind) }
    var shop by remember(recordKey) { mutableStateOf(draft?.optString("shop") ?: thought?.foodDetails?.shopName.orEmpty()) }
    var drink by remember(recordKey) { mutableStateOf(draft?.optString("drink") ?: thought?.foodDetails?.drinkName.orEmpty()) }
    var drinkCategory by rememberSaveable(recordKey) {mutableStateOf(
        if(draft?.has("drinkCategory")==true)draft.optString("drinkCategory").ifBlank{null} else thought?.foodDetails?.drinkCategory)}
    var temperature by rememberSaveable(recordKey) { mutableStateOf(
        if (draft?.has("drinkTemperature") == true) DrinkTemperature.parse(draft.optString("drinkTemperature"))
        else thought?.foodDetails?.drinkTemperature
    ) }
    var sugar by rememberSaveable(recordKey) { mutableStateOf(
        if (draft?.has("drinkSugar")==true) DrinkSugar.parse(draft.optString("drinkSugar"))
        else thought?.foodDetails?.drinkSugar
    ) }
    var nextOrder by remember(recordKey) { mutableStateOf(draft?.optString("nextOrder", thought?.foodDetails?.nextOrder.orEmpty()) ?: thought?.foodDetails?.nextOrder.orEmpty()) }
    var activeField by remember(recordKey) { mutableStateOf<FoodField?>(null) }
    fun trackFocus(field: FoodField, focused: Boolean) {
        if (focused) activeField = field else if (activeField == field) activeField = null
    }
    var selected by document.selected
    val cropOrigins = document.origins
    var tray by document.tray
    var trayOpen by rememberSaveable(recordKey) { mutableStateOf(true) }
    var trayOptions by rememberSaveable(recordKey) { mutableStateOf(false) }
    var leftoverAt by rememberSaveable(recordKey) { mutableStateOf<IntArray?>(null) }
    val remaining = remember(tray, selected) { tray - selected.toSet() }
    val trayVideos by androidx.compose.runtime.key(tray) {
        produceState<Set<String>?>(null) {
            value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                tray.filterNotTo(hashSetOf()) { runCatching { photos.isImage(it) }.getOrDefault(false) }
            }
        }
    }
    val photosOnly = trayVideos?.let { videos -> remaining.none { it in videos } } == true
    var offsets by document.positions
    val layout = remember(text,selected,offsets,isDiary) {
        DiaryPhotoLayout.from(text,if (isDiary) selected else emptyList(),if (isDiary) offsets else emptyList())
    }
    val position = if(isDiary)draft?.optJSONArray("position") else null
    val editorScroll = rememberScrollState(position?.optInt(2,0)?.coerceAtLeast(0) ?: 0)
    val pieces = remember(layout, isDiary) { if (isDiary) layout.pieces() else emptyList() }
    val cursor = remember(document) { document.cursor(layout, pieces, position) }
    var activeRun by cursor.run
    var caret by cursor.caret
    var lettering by document.style
    val drawnLettering=lettering
    val ink=remember(drawnLettering){ drawnLettering.inkRuns() }
    val starts=remember(pieces){ pieces.proseStarts() }
    var showFormat by rememberSaveable(recordKey){ mutableStateOf(false) }
    var range by remember(recordKey){ mutableStateOf<TextRange?>(null) }
    var typing by remember(recordKey){ mutableStateOf<Int?>(null) }
    var jumpToPhoto by remember(recordKey, selected) { mutableStateOf<String?>(null) }
    var jumpToQuote by rememberSaveable(recordKey) { mutableStateOf<String?>(null) }
    var pickingPrevious by rememberSaveable(recordKey) {mutableStateOf(false)}
    var previous by rememberSaveable(recordKey) {mutableStateOf<List<String>?>(draft?.takeIf {it.has("previous")}?.strings("previous"))}
    val savedLinks by if(isDiary && existing!=null) remember(recordKey) {
        (context.applicationContext as DiaryApplication).database.keepsakes().observe()
    }.collectAsState(initial=emptyList()) else remember {mutableStateOf(emptyList<com.localdiary.android.data.Keepsake>())}
    val links=previous ?: previousKeys(savedLinks,recordKey)
    if(pickingPrevious) PreviousPicker(entries,recordKey,date,links,{pickingPrevious=false}) {
        previous=ArrayList(it);pickingPrevious=false
    }
    var pickMoment by rememberSaveable(recordKey) { mutableStateOf(false) }
    var chatSlot by rememberSaveable(recordKey) { mutableStateOf<String?>(null) }
    var chatMenu by rememberSaveable(recordKey) { mutableStateOf(false) }
    val unfinishedChats = remember(recordKey, chatSlot, layout) { isDiary && chatSlot == null && drafts.hasConversations(recordKey) }
    val history = session.history
    var focusAfter by remember(recordKey) { mutableStateOf(if(position==null)null else
        pieces.filterIsInstance<DiaryPiece.Prose>().firstOrNull { it.run==activeRun && caret in it.start..it.end }?.key) }
    val moveMessages = remember(recordKey) { SnackbarHostState() }
    androidx.compose.runtime.DisposableEffect(drafts, draftKey) {
        drafts.enterEditor(draftKey)
        onDispose { drafts.leaveEditor(draftKey) }
    }
    fun applyLayout(next: DiaryPhotoLayout, undoLabel: String? = null, prose: Boolean = false,
                    crop: Pair<String,String>? = null, chat: Pair<String,ChatHints>? = null) {
        if (!prose) { history.reset(); range=null; typing=null }
        if (undoLabel != null) session.offer(PendingEdit.Block(layout, next, activeRun, caret, undoLabel, crop, chat))
        else if (session.pending !is PendingEdit.Tray || !prose) session.dismiss()
        text = next.body
        selected = ArrayList(next.photos)
        offsets = ArrayList(next.offsets)
    }
    val details = if (thought != null) rememberThoughtDetails(photos, selected, thought, draft = draft) else null
    val drinkStamp = details?.time?.toInstant()?.toEpochMilli() ?: thought?.createdAt ?: 0L
    val priorFood = remember(foodHistory,thought?.id,drinkStamp) {
        orderHistory(foodHistory,thought?.id,drinkStamp)
    }
    val lastOrder = remember(foodHistory, shop, drink, thought?.id, drinkStamp) { previousOrder(foodHistory, shop, drink, thought?.id, drinkStamp) }
    val drinkNotes = remember(foodHistory, shop, kind, thought?.id, drinkStamp) {
        if (kind == FoodKind.Drink) previousDrinkNotes(foodHistory, shop, thought?.id, drinkStamp) else emptyMap()
    }
    var lat by rememberSaveable(recordKey) { mutableStateOf(if (draft == null) existing?.latitude else draft.optDouble("lat").takeIf { it.isFinite() }) }
    var lon by rememberSaveable(recordKey) { mutableStateOf(if (draft == null) existing?.longitude else draft.optDouble("lon").takeIf { it.isFinite() }) }
    var placeName by rememberSaveable(recordKey) { mutableStateOf(draft?.optString("place") ?: existing?.placeName.orEmpty()) }
    var pickingLocation by rememberSaveable(recordKey) { mutableStateOf(false) }
    val autoFix = rememberDiaryAutoFix(recordKey,date)
    val point = lat?.let { y -> lon?.let { x -> Place(y, x, placeName) } } ?: autoFix.point
    val locationLabel = displayPlaceName(point)
    fun persistDraft() {
        if (drafts.writing(draftKey)) return
        if (isDiary) {
            if (existing == null) drafts.updateConversationDay(recordKey, date.toEpochDay())
            val changed = !diaryLinks.empty || lettering!=existing?.lettering.orEmpty() || addedPeople.isNotEmpty() || removedPeople.isNotEmpty() || tray.isNotEmpty() || previous!=null || (existing != null && date.toEpochDay()!=existing.epochDay) || offsets != existing?.photoOffsets.orEmpty() || text != existingText || selected != existingPhotos || moods != existing?.moods.orEmpty() || weather != existing?.weather ||
                (existing != null && (lat != existing.latitude || lon != existing.longitude || placeName != existing.placeName.orEmpty())) ||
                (existing == null && (placeName.isNotBlank() || (draft?.has("lat")==true && point!=null)))
            if (changed) drafts.write(recordKey,date.toEpochDay(),text,selected,moods,point,offsets,previous,weather,tray,addedPeople,removedPeople,
                intArrayOf(activeRun,caret,editorScroll.value),cropOrigins,lettering,diaryLinks,photoReceipt,baseVersion)
            else drafts.clearBody(recordKey)
        } else if (thought != null && details != null) {
            val changed = text != existingText || selected != existingPhotos || momentMood != thought.mood ||
                (momentChats != null && (momentChats.value.blocks != thought.dialogue || !momentChats.value.links.empty)) ||
                kind != thought.foodDetails.foodKind || shop != thought.foodDetails.shopName || drink != thought.foodDetails.drinkName || nextOrder != thought.foodDetails.nextOrder || drinkCategory!=thought.foodDetails.drinkCategory ||
                temperature!=thought.foodDetails.drinkTemperature || sugar!=thought.foodDetails.drinkSugar ||
                details.draftMetadata != "{}" || addedPeople.isNotEmpty() || removedPeople.isNotEmpty()
            if (changed) drafts.writeMoment(draftKey, org.json.JSONObject(details.draftMetadata)
                .apply { momentChats?.value?.writeTo(this) }
                .put("body", text).put("photos", org.json.JSONArray(selected)).put("mood", momentMood)
                .put("kind", kind?.name).put("shop", shop).put("drink", drink).put("nextOrder", nextOrder).put("drinkCategory",drinkCategory.orEmpty())
                .put("drinkTemperature",temperature?.name.orEmpty()).put("drinkSugar",sugar?.name.orEmpty()).put("start", thoughtTime(thought).toString())
                .put("added", org.json.JSONArray(addedPeople)).put("removed", org.json.JSONArray(removedPeople))
                .put("photoReceipt", photoReceipt).put("baseVersion",baseVersion).putCropLinks(cropOrigins))
            else drafts.clearBody(draftKey)
        }
    }
    LaunchedEffect(recordKey,diaryLinks,previous,lettering,text,selected,tray,moods,weather,point,offsets,date,kind,shop,drink,nextOrder,drinkCategory,temperature,sugar,momentMood,details?.draftMetadata,addedPeople,removedPeople,momentChats?.value) { persistDraft() }
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_PAUSE) {
        // The very first edit may not have reached the draft store yet.
        if (!busy) persistDraft()
    }
    val auto = locationAction { located ->
        autoFix.complete(located?.takeIf { !busy && !pickingLocation && point == null &&
            date == LocalDate.now() && maps?.autoLocate == true })
    }
    LaunchedEffect(recordKey) {
        if (newDiary && isDiary && existing == null && point == null && maps?.autoLocate == true && date == LocalDate.now()) {
            autoFix.start()
            auto()
        }
    }
    var showingDelete by rememberSaveable(recordKey) { mutableStateOf(false) }
    var viewing by rememberSaveable(recordKey) { mutableStateOf<String?>(null) }
    val focus = LocalFocusManager.current
    fun moveBlock(piece: DiaryPiece) {
        if (busy || copying) return
        val next = layout.moveBlock(piece, activeRun.coerceIn(layout.runs.indices), caret)
        if (next == layout) return
        focus.clearFocus()
        applyLayout(next, "已移动")
        val after = next.pieces().filterIsInstance<DiaryPiece.Prose>().first { it.key == piece.key }
        activeRun = after.run
        caret = after.start
        focusAfter = after.key
        persistDraft()
    }
    if (isDiary) session.UndoMessage(moveMessages, busy || copying) { undo ->
        when (undo) {
            is PendingEdit.Block -> if (layout == undo.expected) {
                focus.clearFocus()
                focusAfter = null
                applyLayout(undo.layout)
                undo.crop?.let { (replacement, source) ->
                    tray = ArrayList(tray.map { if (it == replacement) source else it })
                }
                undo.chat?.let { (id, hints) -> diaryLinks = diaryLinks.withChat(id, hints) }
                activeRun = undo.run
                caret = undo.caret
                persistDraft()
            }
            is PendingEdit.Tray -> if (undo.ref !in tray && (undo.replacement == null || undo.replacement in tray)) {
                tray = if (undo.replacement == null) {
                    ArrayList(tray).apply { add(undo.index.coerceIn(0, size), undo.ref) }
                } else tray.replaceSlot(undo.replacement, undo.ref)
                trayOpen = true
                persistDraft()
            }
            is PendingEdit.Photo -> Unit
        }
    }
    var photoLookStart by remember(recordKey) { mutableLongStateOf(0L) }
    var companionPrint by remember(recordKey) { mutableStateOf<String?>(null) }
    var newPrints by remember(recordKey) { mutableStateOf(emptySet<String>()) }
    LaunchedEffect(newPrints) {
        if(newPrints.isNotEmpty()) { kotlinx.coroutines.delay(1800);newPrints=emptySet() }
    }
    fun attachAtCursor(staged: List<String>, run: Int, position: Int, isPhoto: Boolean, horizontal: Boolean, undoLabel: String? = null) {
        if (staged.isEmpty()) return
        val grouped = horizontal && staged.size > 1
        val next = if (grouped) layout.insertGallery(run, position, staged) else layout.insert(run,position,staged)
        // A delayed IME edit or focus return from the sheet must not move
        // the insertion point, including the point restored by Undo.
        activeRun = run
        caret = position
        applyLayout(next, undoLabel)
        activeRun = run + staged.size
        val after = next.pieces().filterIsInstance<DiaryPiece.Prose>().first { it.run == activeRun }
        caret = after.start
        focusAfter = after.key
        persistDraft()
        if (isPhoto) {
            companionPrint=staged.last()
            newPrints=staged.toSet()
            photoLookStart=android.os.SystemClock.uptimeMillis()
        }
    }
    val captureInfo=!isDiary || context.photoInfoEnabled()
    fun photoTarget() = PhotoBatchTarget(draftKey, selected, tray, text, offsets, photoReceipt)
    val repairs = rememberDraftRepairs(draftKey, photos, selected, !busy && !copying, captureInfo,
        tray, layout.takeIf { isDiary }, cropOrigins.keys, ::photoTarget,
        beforePick = ::persistDraft, error = { viewing = null; photoProblem = it },
        submit = { viewing = null; photoBatch = it })
    val missingRemaining = repairs.slots.any { it.ref in remaining }
    val remainingLabel = when {
        photosOnly -> "${remaining.size} 张照片"
        !missingRemaining && remaining.isNotEmpty() && remaining.all { it in trayVideos.orEmpty() } ->
            "${remaining.size} 段视频"
        else -> "${remaining.size} 项"
    }
    fun remainingReady(): Boolean {
        if (busy || copying || remaining.isEmpty()) return false
        if (!missingRemaining) return true
        trayOpen=true
        photoProblem="请先重新选择或移出托盘中缺失的附件。"
        return false
    }
    fun insertRemaining(horizontal: Boolean = false, byTime: Boolean = false) {
        if (!remainingReady()) return
        val run = activeRun.coerceIn(layout.runs.indices)
        val position = caret
        val batch = tray - selected.toSet()
        if (batch.isEmpty()) return
        fun place(refs: List<String>) {
            attachAtCursor(refs, run, position, photosOnly, horizontal && photosOnly, "已插入 $remainingLabel")
        }
        if (!byTime) return place(batch)
        otherCopy = true
        editScope.launch {
            try {
                place(photos.captureOrder(batch,context,trayVideos))
            } catch (_: java.io.IOException) { photoProblem = PhotoBatchResult.Failed.problem }
            catch (_: SecurityException) { photoProblem = PhotoBatchResult.Failed.problem }
            finally { otherCopy = false }
        }
    }
    fun importPhotos(refs: List<String>, destination: PhotoDestination, chronological: Boolean = false) {
        photoBatch = EditorPhotoBatch(ArrayList(refs), destination, destination != PhotoDestination.Media && captureInfo,
            chronological, activeRun.coerceIn(layout.runs.indices), caret, before = photoTarget().revision(destination))
    }
    StageEditorPhotos(photoBatch, photos, ::photoTarget, finished = {
        photoBatch = null
        photoProblem = it.problem
    }) { batch, staged ->
        photoReceipt = batch.id
        val source = batch.repair?.ref
        if (source != null) {
            val ref = staged.single()
            // Keep voice markers, quote boundaries, lettering and caret exactly
            // where they were. A different photo is never a crop of the original.
            when {
                !isDiary -> {
                    session.offer(PendingEdit.Photo(selected.indexOf(source), source, ref, "已补回照片"))
                    details?.replaceSource?.invoke(source, ref)
                    selected = selected.replaceSlot(source, ref)
                }
                source !in selected -> {
                    session.offer(PendingEdit.Tray(tray.indexOf(source), source, ref))
                    tray = tray.replaceSlot(source, ref)
                    trayOpen = true
                }
                else -> {
                    applyLayout(layout.copy(photos = selected.replaceSlot(source, ref)), "已补回附件", crop = ref to source)
                    if (source in tray) tray = tray.replaceSlot(source, ref)
                }
            }
            persistDraft()
            return@StageEditorPhotos
        }
        when (batch.destination) {
            PhotoDestination.Tray -> {
                tray=ArrayList(tray+staged)
                trayOpen=true
                persistDraft()
            }
            PhotoDestination.Moment -> {
                selected=ArrayList(selected+staged)
                persistDraft()
            }
            PhotoDestination.Media -> attachAtCursor(staged,batch.run,batch.caret,false,false)
            else -> attachAtCursor(staged,batch.run,batch.caret,true,batch.destination == PhotoDestination.Gallery)
        }
    }
    if (trayOptions && remaining.isNotEmpty()) {
        BatchLayoutPicker(remaining.size, close = { trayOptions=false }, photosOnly=photosOnly) { horizontal, byTime ->
            trayOptions=false
            insertRemaining(horizontal,byTime)
        }
    }
    var cropping by rememberSaveable(recordKey) { mutableStateOf<String?>(null) }
    cropping?.let { source ->
        PhotoCrop(photos,source,captureInfo,{cropping=null},link=if(source in existingPhotos || source in cropOrigins)
            { ref,key -> cropOrigins[ref]=cropOrigins[source] ?: key } else null) { ref ->
            val replacement=selected.map { if(it==source)ref else it }
            if(isDiary) {
                applyLayout(layout.copy(photos=replacement), "已裁剪", crop = ref to source)
                tray=ArrayList(tray.map{if(it==source)ref else it})
            } else {
                session.offer(PendingEdit.Photo(selected.indexOf(source), source, ref))
                details?.replaceSource?.invoke(source, ref)
                selected=ArrayList(replacement)
            }
            viewing=null;cropping=null;persistDraft()
        }
    }
    val pickPhoto = albumPicker(photos, selected + remaining, captureLocation = captureInfo, diaryDay = date.takeIf { isDiary },
        diaries=entries, excludeDiary=recordKey.takeIf { isDiary },
        includeVideos = isDiary, pickerOwner = draftKey,
        pickerRevision = { photoTarget().revision(if (isDiary) PhotoDestination.Tray else PhotoDestination.Moment) },
        onCropped={ ref ->
            when {
                isDiary -> { tray=ArrayList(tray+ref);trayOpen=true;persistDraft() }
                else -> { selected=ArrayList(selected+ref);persistDraft() }
            }
        }) { additions ->
        importPhotos(additions,if (isDiary) PhotoDestination.Tray else PhotoDestination.Moment)
    }
    var soundMenu by remember { mutableStateOf(false) }
    var recording by rememberSaveable(recordKey) { mutableStateOf<RecordingTarget?>(null) }
    val pickFile = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            importPhotos(listOf(uri.toString()), PhotoDestination.Media)
        }
    }
    fun startRecording(ref: String? = null) {
        focus.clearFocus()
        recording = RecordingTarget(activeRun.coerceIn(layout.runs.indices), caret, ref)
    }
    fun setVoice(ref:String,sound:String?) {
        val next=layout.withVoice(ref,sound)
        val index=next.photos.indexOf(ref)
        val after=next.pieces().filterIsInstance<DiaryPiece.Prose>().first{it.run>index}
        applyLayout(next, if(sound==null) "已移除录音" else if(ref in layout.voices) "已更换录音" else null)
        activeRun=after.run
        caret=after.start
        persistDraft()
    }
    recording?.let { target ->
        RecordAudioDialog({ recording = null }) { file ->
            photos.acceptRecording(file) { sound ->
                if (target.photo != null) setVoice(target.photo, sound)
                else attachAtCursor(listOf(sound), target.run, target.caret, false, false)
            }
            recording = null
        }
    }
    fun closeEditor() {
        if (busy || copying) return
        persistDraft()
        selected.forEach(photos::releasePickerAccess)
        onBack()
    }
    BackHandler { closeEditor() }
    fun stepHistory(redo:Boolean) {
        if (busy || copying) return
        // Read the current snapshot, even when the heading has not recomposed between edits.
        val step=history.step(DiaryPhotoLayout.from(text,selected,offsets),redo) ?: return
        applyLayout(step.layout,prose=true)
        lettering=step.lettering;range=null;typing=null
        activeRun=step.run
        caret=step.caret
        focusAfter=step.layout.pieces().filterIsInstance<DiaryPiece.Prose>()
            .firstOrNull { it.run==activeRun && caret in it.start..it.end }?.key
    }
    if (momentChats != null) ThoughtChatWindow(momentChats, photos, session, details?.time?.toLocalDate() ?: date, ::persistDraft)
    if (chatMenu) ContinueChatMenu(drafts, recordKey, { chatMenu = false }) {
        chatMenu = false
        chatSlot = it
    }
    chatSlot?.let { slot ->
        val chat = remember(layout,slot) { layout.pieces().filterIsInstance<DiaryPiece.Conversation>().find { it.id==slot } }
        // Older drafts can outlive a previous version of the diary. Insert a detached
        // transcript under a fresh ID, but clear only its original draft slot.
        val id = rememberSaveable(recordKey, slot) { chat?.id ?: java.util.UUID.randomUUID().toString() }
        val pendingChat = remember(recordKey, slot) { drafts.conversation(recordKey, slot) }
        val originalHints = diaryLinks.chats[id]
        val chatSession = remember(session, id) {
            session.conversation(id) { ConversationSession(it, chat, pendingChat, originalHints ?: ChatHints()) }
        }
        ConversationEditor(chat, photos, pendingChat, { draft ->
            drafts.saveConversation(recordKey, date.toEpochDay(), slot, draft)
        }, { session.closeConversation(); chatSlot=null },initialHints=originalHints ?: ChatHints(), session=chatSession,
            stageHints={ hints->diaryLinks=diaryLinks.withChat(id,hints) }) { messages, partnerName, scene,members ->
            val run = chat?.run ?: activeRun.coerceIn(layout.runs.indices)
            val at = chat?.start ?: caret
            val next = layout.writeConversation(run,at,chat?.end ?: at,id,messages,partnerName,scene,members)
            applyLayout(next, if(chat!=null && messages.isEmpty()) "已移除对话" else null,
                chat = originalHints?.let { id to it })
            activeRun=run
            if (messages.isNotEmpty()) {
                val after = next.pieces().filterIsInstance<DiaryPiece.Prose>().first { it.key=="chat/"+id }
                caret=after.start
                focusAfter=after.key
            } else caret=at
            persistDraft()
            drafts.saveConversation(recordKey, date.toEpochDay(), slot, null)
            session.closeConversation()
            chatSlot=null
        }
    }

    if (pickingLocation && maps != null) {
        PlacePicker(maps, entries, point, onBack = { pickingLocation = false }, onSave = {
            autoFix.clear()
            lat = it?.lat
            lon = it?.lon
            placeName = it?.name.orEmpty()
            pickingLocation = false
        })
        return
    }
    fun currentOrder() = if (kind == FoodKind.Drink)
        FoodDetails(kind, shop.trim(), drink.trim(), nextOrder.trim(), drinkCategory, temperature, sugar)
    else FoodDetails(kind, shop.trim())
    val hasContent = if (isFood) currentOrder().canSaveFood(recordKey, text, selected, addedPeople, details?.place)
        else text.isNotBlank() || selected.isNotEmpty() || weather != null || moods.isNotEmpty() || momentMood != null ||
            !momentChats?.value?.blocks.isNullOrEmpty()
    val canSave = !busy && !copying && details?.ready != false && hasContent
    fun saveRecord() {
        focus.clearFocus()
        persistDraft()
        onSave(text, selected.toList(), details?.place ?: point?.copy(name = locationLabel.orEmpty()), details?.time,
            DiaryDetails(moods.toList(),weather,cropOrigins.toMap(),lettering,momentChats?.value?.links ?: diaryLinks,
                momentChats?.value?.blocks.orEmpty()), currentOrder(), momentMood, offsets.toList())
    }
    val forgetPhoto = if (isDiary) null else photoRemoval(session, { selected }, moveMessages, busy || copying, details) {
        selected = ArrayList(it)
        persistDraft()
    }
    fun removeSelectedPhoto(reference: String) { forgetPhoto?.invoke(reference) }
    val rhythm=remember(recordKey) { WritingRhythm() }
    val guests=if(isDiary) rememberBirthdayGuests(date,recordKey) else null
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val insertion = leftoverAt
    if(insertion != null) JournalFormSheet("还有 ${remainingLabel}没插入", { leftoverAt=null },actions={}) {
        fun placeRemaining(horizontal: Boolean) {
            if (leftoverAt == null) return
            leftoverAt=null
            if (!remainingReady()) return
            attachAtCursor(remaining, insertion[0].coerceIn(layout.runs.indices), insertion[1], isPhoto=photosOnly,
                horizontal=horizontal && photosOnly, undoLabel="已插入 $remainingLabel")
        }
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement=Arrangement.spacedBy(12.dp)) {
            QuietText("仅保存正文会清空托盘，手机相册里的原件会保留。")
            JournalChoiceRow("继续编辑",icon=JournalIcons.Pencil) { leftoverAt=null;trayOpen=true }
            if (remaining.size > 1 && photosOnly) {
                JournalChoiceRow("上下铺开",icon=JournalIcons.ListView) { placeRemaining(false) }
                JournalChoiceRow("左右滑动",icon=JournalIcons.Photo) { placeRemaining(true) }
            } else JournalChoiceRow("插入光标处",icon=JournalIcons.Stack) { placeRemaining(false) }
            if(canSave) JournalChoiceRow("仅保存已编辑内容",icon=JournalIcons.DonePage) { leftoverAt=null; saveRecord() }
        }
    }
    when {
        isDiary && tray.isNotEmpty() -> FeatureTip(Tip.Tray)
        isDiary -> FeatureTip(Tip.Diary)
        isFood -> FeatureTip(Tip.Meal)
    }
    EditorContent(isFood, isDiary, tray.isNotEmpty(), showFormat, heading = {
        RecordEditorHeading(isDiary, isFood, date, kind, busy, copying, canSave || (remaining.isNotEmpty() && !busy && !copying), onDelete != null,
            { closeEditor() }, {
                if (remaining.isEmpty()) saveRecord() else {
                    leftoverAt = intArrayOf(activeRun, caret)
                    focusAfter = null
                    focus.clearFocus()
                    keyboard?.hide()
                }
            }, { persistDraft(); showingDelete=true }, { focus.clearFocus(); kind=it },onDateChange,
            history,{ stepHistory(it) },{focus.clearFocus();pickingTopics=true})
        if(isDiary && pickingTopics) TopicShortcut("diary/"+recordKey,{pickingTopics=false},{pickingTopics=false},
            diaryLinks.topics){ changes -> diaryLinks=diaryLinks.copy(topics=changes) }
        if (writeAnother != null) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 22.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("已接着上次的草稿", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = SecondaryInk)
                TextButton(enabled = !busy && !copying, onClick = { persistDraft(); writeAnother() }) { Text("另写一篇") }
            }
        }
        if (isDiary) {
            androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
                val compact=maxWidth<360.dp
                val crowded = maxWidth < (150 + 165 * androidx.compose.ui.platform.LocalDensity.current.fontScale).dp
                val overflow = if (crowded) Modifier.horizontalScroll(rememberScrollState()) else Modifier
                Row(Modifier.fillMaxWidth().then(overflow).padding(horizontal = if(compact) 14.dp else 22.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(if(compact) 3.dp else 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    DiaryMoodPicker(moods, enabled = !busy, onChange = { moods = ArrayList(it) })
                    DiaryWeatherButton(weather, !busy && !copying) { weather = it }
                    TextButton(onClick = { autoFix.cancel(); pickingLocation = true }, modifier=if(crowded) Modifier.widthIn(max=160.dp) else Modifier.weight(1f,fill=false), contentPadding = PaddingValues(horizontal=3.dp), enabled = !busy) {
                        JournalIcon(JournalIcons.Pin, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(locationLabel ?: if (point == null) "添加地点" else "已标记地点", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (crowded && links.isEmpty()) IconButton({focus.clearFocus();pickingPrevious=true},
                        enabled=!busy && !copying,modifier=Modifier.size(40.dp)) {
                        JournalIcon(JournalIcons.Diary,"前情",Modifier.size(18.dp))
                    } else TextButton({focus.clearFocus();pickingPrevious=true},enabled=!busy && !copying) {
                        JournalIcon(JournalIcons.Diary,null,Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if(links.isEmpty()) "前情" else "前情 ${links.size}")
                    }
                }
            }
        }
    }, body = {
        val imeOpen = WindowInsets.ime.getBottom(androidx.compose.ui.platform.LocalDensity.current) > 0
        Column(Modifier.weight(1f).fillMaxWidth()
            .padding(bottom = if (imeOpen && isDiary) 8.dp else 0.dp)
            .verticalScroll(editorScroll)
            .padding(start = if(isFood)16.dp else 22.dp, end = if(isFood)16.dp else 22.dp,
                top = if (isDiary || isFood) 12.dp else 22.dp, bottom = 22.dp),
            verticalArrangement = Arrangement.spacedBy(15.dp)) {
            if (!isDiary) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        if (details != null && maps != null) {
                            ThoughtControls(details, selected, maps, entries, !busy, food = isFood, trailingActions = peopleButton)
                        } else {
                            Text(date.format(fullDateFormat), style = MaterialTheme.typography.bodySmall, color = SecondaryInk)
                            peopleButton?.invoke()
                        }
                    }
                    if (isFood) {
                        val known = remember(shop, priorFood) {
                            val label = drinkShopKey(shop)
                            label.isNotBlank() && priorFood.any { drinkShopKey(it.foodDetails.shopName) == label }
                        }
                        FoodCompanion(kind, shop, drink, Modifier.align(Alignment.Top)
                            .width(106.dp).scale(scaleX = -1f, scaleY = 1f),
                            drinkCategory, text, known, temperature)
                    }
                }
                if (!isFood) Row(verticalAlignment=Alignment.CenterVertically) {
                    Box(Modifier.weight(1f,fill=false)) { ThoughtMoodPicker(momentMood, !busy, { momentMood = it }) }
                    if(chooseWork!=null) WorkTool(!busy && !copying,workHeader,chooseWork)
                }
            }
            if (isFood) {
                FoodSlip(!busy && !copying, addPhoto = { focus.clearFocus(); pickPhoto() }, photos = {
                    PhotoStrip(photos, selected, size = 120, onView = { viewing = it },
                        onRemove = if (busy || copying) null else ::removeSelectedPhoto)
                }) {
                    if(kind==FoodKind.Drink) {
                        DrinkChoices(if(drink.isBlank() && drinkCategory==null) null else drinkType(drink,drinkCategory),enabled=!busy) {
                            drinkCategory=if(drink.isBlank() && drinkCategory==it.name) null else it.name
                        }
                        TemperatureOptions(temperature, !busy) { temperature = it }
                        SugarOptions(sugar, !busy) { sugar=it }
                    }
                    if(kind==FoodKind.Drink && onDelete==null && shop.isBlank() && drink.isBlank() && !busy) {
                        RepeatDrink(priorFood,drinkCategory,details?.time?.toLocalDate() ?: date) { order ->
                            focus.clearFocus()
                            shop=order.shopName
                            drink=order.drinkName
                            drinkCategory=order.drinkCategory
                            if (temperature == null) temperature = order.drinkTemperature
                            if (sugar == null) sugar = order.drinkSugar
                        }
                    }
                    if (kind == FoodKind.Drink) {
                        FoodNameField(FoodField.Drink, drink, { drink = it }, !busy, primary = true) { trackFocus(FoodField.Drink, it) }
                    }
                    if (kind != null) {
                        FoodNameField(FoodField.Shop, shop, { shop = it }, !busy, primary = kind == FoodKind.Meal) { trackFocus(FoodField.Shop, it) }
                    }
                    if(kind==FoodKind.Drink && drink.isNotBlank() && activeField!=FoodField.Drink) {
                        val previous=listOfNotNull(drinkNotes[nameKey(drink)],lastOrder).distinct().joinToString(" · ")
                        if(previous.isNotBlank())Text("上次  "+previous,Modifier.padding(vertical=6.dp),
                            style=MaterialTheme.typography.bodySmall,color=SecondaryInk)
                    }
                    HorizontalDivider(Modifier.padding(vertical=6.dp),color=Paper)
                    OrderField(JournalIcons.Pencil) {
                        RecordInput(text, { text = it }, "备注", fieldLabel = "备注（选填）",
                            modifier = Modifier.fillMaxWidth().heightIn(min = if(kind==FoodKind.Drink)58.dp else 88.dp).padding(vertical = 10.dp),
                            style = MaterialTheme.typography.bodyLarge, enabled = !busy)
                    }
                    if (kind == FoodKind.Drink) {
                        OrderField(JournalIcons.Bookmark) {
                            RecordInput(nextOrder, { nextOrder = it }, "下次怎么点",
                                Modifier.fillMaxWidth().padding(vertical = 12.dp), enabled = !busy, fieldLabel = "下次怎么点（选填）")
                        }
                    }
                }
            }
            if (isDiary) {
                pieces.forEach { piece -> androidx.compose.runtime.key(piece::class, piece.key) {
                    when (piece) {
                        is DiaryPiece.Prose -> {
                            val i = piece.run
                            val run = layout.runs[i]
                            val base=starts.getValue(piece)
                            val value=run.substring(piece.start,piece.end)
                            DiaryTextRun(value, if (piece.key == "start") 0 else 1,
                                !busy && !copying, focusAfter == piece.key, onFocused = { focusAfter = null },
                                focusOffset=if(activeRun==i)caret-piece.start else 0,
                                scroll = editorScroll, onCursor = {
                                    if (leftoverAt == null && (focusAfter == null || focusAfter == piece.key)) {
                                        activeRun = i
                                        caret = piece.start + it
                                    }
                                },
                                ink=ink.clipInk(base,base+value.length),
                                onRange={ if(!it.collapsed)typing=null; range=TextRange(base+it.start,base+it.end) },
                                onText = { previousText,nextText ->
                                    photoLookStart = 0L
                                    guests?.edited(previousText,nextText)
                                    val currentInk=if(lettering==drawnLettering) ink else lettering.inkRuns()
                                    val updated=currentInk.editInk(base,previousText,nextText,typing,range)
                                    history.record(i,piece.start,previousText,nextText,android.os.SystemClock.elapsedRealtime(),lettering,updated)
                                    lettering=updated
                                    rhythm.edit(nextText.length-previousText.length)
                                    applyLayout(layout.write(i,run.replaceRange(piece.start,piece.end,nextText)),prose=true)
                                })
                        }
                        is DiaryPiece.Photo -> {
                            val i = piece.index
                            val ref = layout.photos[i]
                            DiaryPhotoNote(ref,photos,!busy && !copying,fresh=ref in newPrints,onView={ viewing = ref },
                                located=if (jumpToPhoto == ref) ({ if (jumpToPhoto == ref) jumpToPhoto = null }) else null,
                                voice=layout.voices[ref],recordVoice={startRecording(ref)},removeVoice={setVoice(ref,null)},
                                crop={cropping=ref},onMove={moveBlock(piece)},onRemove={
                                applyLayout(layout.withVoice(ref,null).remove(i), "已移除附件")
                                activeRun = i
                                caret = layout.runs[i].length
                                persistDraft()
                            })
                        }
                        is DiaryPiece.Gallery -> DiaryPhotoGallery(piece, photos, enabled = !busy && !copying, fresh=piece.refs.firstOrNull() in newPrints,
                            reveal=jumpToPhoto?.takeIf { it in piece.refs },
                            located={ if (jumpToPhoto in piece.refs) jumpToPhoto = null },
                            voices=layout.voices,recordVoice={ startRecording(it) },removeVoice={setVoice(it,null)},crop={cropping=it},
                            onView = { viewing = it },
                            move = { moveBlock(piece) }, unfold = {
                                applyLayout(layout.unfoldGallery(piece), "已铺开照片")
                                activeRun = piece.lastRun
                                caret = 0
                                focusAfter = piece.refs.lastOrNull()?.let { "photo/" + it }
                                persistDraft()
                            })
                        is DiaryPiece.Moment -> {
                            val quote = remember { BringIntoViewRequester() }
                            var height by remember { mutableIntStateOf(0) }
                            val previewHeight = with(androidx.compose.ui.platform.LocalDensity.current) { 160.dp.roundToPx() }
                            if (jumpToQuote == piece.key && !pickMoment && height > 0 && !copying) LaunchedEffect(piece.key) {
                                androidx.compose.runtime.withFrameNanos { }
                                quote.bringIntoView(Rect(0f, 0f, 1f, minOf(height, previewHeight).toFloat()))
                                jumpToQuote = null
                            }
                            DiaryMomentQuote(piece, photos, !busy && !copying, { viewing = it },
                                modifier = Modifier.bringIntoViewRequester(quote).onSizeChanged { height = it.height }, move = { moveBlock(piece) }) {
                                applyLayout(layout.removeMoment(piece), "已移除引用")
                                activeRun = piece.firstRun
                                caret = piece.from
                                persistDraft()
                            }
                        }
                        is DiaryPiece.Conversation -> DiaryConversation(piece, move = { moveBlock(piece) }, remove = {
                            if (!busy && !copying) {
                                focus.clearFocus()
                                val hints = diaryLinks.chats[piece.id]
                                diaryLinks = diaryLinks.withChat(piece.id, ChatHints())
                                val next = layout.writeConversation(piece.run,piece.start,piece.end,piece.id,emptyList())
                                applyLayout(next, "已移除对话", chat = hints?.let { piece.id to it })
                                activeRun = piece.run
                                caret = piece.start
                                persistDraft()
                                drafts.saveConversation(recordKey, date.toEpochDay(), piece.id, null)
                            }
                        }) {
                            if (!busy && !copying) { focus.clearFocus(); chatSlot = piece.id }
                        }
                    }
                } }
                if(linkedVisits.isNotEmpty()) VisitReferenceRows(linkedVisits,if(busy || copying) null else ::toggleVisit,date)
            } else if (!isFood) {
                if(workHeader!=null && chooseWork!=null) WorkMark(workHeader,Modifier.fillMaxWidth()
                    .clickable(enabled=!busy && !copying,onClick=chooseWork))
                RecordInput(bodyText, { text = withWork(workHeader,it) }, stringResource(R.string.entry_body),
                    Modifier.fillMaxWidth().heightIn(min = 92.dp),
                    style = MaterialTheme.typography.bodyLarge, enabled = !busy, contentFont = journalSerif)
            }
            if (!isDiary && !isFood) {
                if (momentChats != null) ThoughtChatAttachments(momentChats, !busy && !copying)
                PhotoStrip(photos, selected, size = 120, onView = { viewing = it }, onRemove = ::removeSelectedPhoto, initialRef=commentFocus?.ref)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = pickPhoto, enabled = !busy && !copying) {
                        JournalIcon(JournalIcons.Photo, stringResource(R.string.add_photo), Modifier.size(20.dp))
                    }
                    if (momentChats != null) ThoughtChatButton(momentChats, !busy && !copying)
                }
                thought?.let { RecordComments(it.id, false, it.comments,commentFocus,revision = it::editorRevision) }
            }
            if(!isDiary && thought!=null) MomentDiaryLinks(thought.id,entries)
        }
    }, feedback = {
        if (!isDiary && onDelete != null && thought != null && text == existingText && selected == existingPhotos &&
            momentChats?.value?.blocks.orEmpty() == thought.dialogue) {
            val record=revisitRecords(emptyList(), listOf(thought)).single()
            Row(verticalAlignment=Alignment.CenterVertically) {
                KeepRecordAction(record)
                ShareCardAction(record,thought.placeName,listOfNotNull(thoughtMood(thought.mood)))
            }
        }
        DraftRepairBar(repairs)
        EditorUndoBar(moveMessages, session = session)
    }, photoTray = { dense ->
        PhotoTray(photos,tray,selected,trayOpen,!busy && !copying, dense = dense, repairs = repairs,
            locate={ ref -> focusAfter=null; focus.clearFocus(); jumpToPhoto=ref },
            toggle={trayOpen=!trayOpen},add={focus.clearFocus();pickPhoto()},
            videos=trayVideos.orEmpty(), insertAll={insertRemaining()}, layoutOptions={trayOptions=true},
            insert={ ref ->
                if (ref !in selected) attachAtCursor(listOf(ref), activeRun.coerceIn(layout.runs.indices), caret,
                    trayVideos?.contains(ref)==false, false, if(ref in trayVideos.orEmpty())"已插入视频" else "已插入照片")
            },
            remove={ ref ->
                val index = tray.indexOf(ref)
                if (index >= 0) {
                    session.offer(PendingEdit.Tray(index, ref))
                    tray = ArrayList(tray - ref)
                    persistDraft()
                }
            })
    }, ribbon = {
        val picked=range ?: TextRange(0)
        val bits=if(picked.collapsed) typing ?: ink.bitsAt((picked.min-1).coerceAtLeast(0)) else ink.bitsAt(picked.min)
        FormatRibbon(bits,apply={ action->
            if(!busy && !copying) {
                if(picked.collapsed) typing=when {
                    action==0->0
                    action>=16->(bits and 15) or (action-16)
                    else->bits xor action
                } else {
                    val updated=ink.applyInk(picked,action)
                    history.record(activeRun,caret,"","",android.os.SystemClock.elapsedRealtime(),lettering,updated)
                    lettering=updated
                    typing=null
                }
            }
        },close={showFormat=false})
    }, tools = { compact ->
        DiaryKeyboardTools(date, rhythm, photoLookStart, companionPrint?.takeIf { it in selected },weather,guests?.visitor,companions!=null) { slotWidth ->
            // Leave one pixel between touch targets. A fixed-width people
            // button and a flexible tool can round their shared edge differently.
            val gap = with(androidx.compose.ui.platform.LocalDensity.current) { 1.toDp() }
            val toolWidth = (slotWidth - gap).coerceAtLeast(0.dp)
            Row(Modifier.padding(horizontal = 6.dp, vertical = if(compact) 4.dp else 10.dp)
                .shadow(5.dp, CircleShape).background(CardPaper, CircleShape).padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(gap)) {
                IconButton({showFormat=!showFormat}, enabled = !busy && !copying,
                    modifier=Modifier.size(toolWidth,44.dp).semantics { contentDescription="文字格式" }) {
                    androidx.compose.foundation.text.BasicText("Aa",maxLines=1,
                        style=MaterialTheme.typography.titleMedium.copy(color=if(showFormat)SecondaryInk else Ink),
                        autoSize=androidx.compose.foundation.text.TextAutoSize.StepBased(minFontSize=10.sp,maxFontSize=17.sp))
                }
                IconButton({ focus.clearFocus(); pickMoment = true }, enabled = !busy && !copying, modifier=Modifier.size(toolWidth,44.dp)) {
                    JournalIcon(JournalIcons.Stack, "引用当天记录", Modifier.size(21.dp))
                }
                IconButton(onClick = { focus.clearFocus(); pickPhoto() }, enabled = !busy && !copying, modifier=Modifier.size(toolWidth,44.dp)) {
                    JournalIcon(JournalIcons.Photo, "照片与视频", Modifier.size(21.dp))
                }
                Box {
                    IconButton(onClick = { focus.clearFocus(); soundMenu = true }, enabled = !busy && !copying, modifier=Modifier.size(toolWidth,44.dp)) {
                        JournalIcon(JournalIcons.Microphone, "音频与录音", Modifier.size(21.dp))
                    }
                    MediaInsertMenu(soundMenu, { soundMenu = false }) {
                        MediaOption("音频", JournalIcons.Audio, { soundMenu = false; pickFile.launch(arrayOf("audio/*")) }, "选择音频文件")
                        MediaOption("录音", JournalIcons.Microphone, { soundMenu = false; startRecording() })
                    }
                }
                IconButton({
                    focus.clearFocus()
                    if (unfinishedChats) chatMenu = true else chatSlot = NEW_CONVERSATION
                }, enabled = !busy && !copying, modifier=Modifier.size(toolWidth,44.dp)) {
                    Box(Modifier.size(27.dp), contentAlignment = Alignment.Center) {
                        JournalIcon(JournalIcons.Conversation, "对话", Modifier.size(21.dp))
                        if (unfinishedChats) Box(Modifier.align(Alignment.TopEnd).size(9.dp)
                            .background(CardPaper, CircleShape).padding(1.5.dp).background(DateAccent, CircleShape)
                            .semantics { contentDescription = "有未完成的对话" })
                    }
                }
                DiaryPeopleButton(layout,starts,range,peopleButton)
            }
        }
    }, other = {
        activeField?.let { field ->
            if (isFood && !busy) FoodHistoryBar(if(kind==FoodKind.Drink && drinkCategory!=null)priorFood.filter{it.foodDetails.typeOfDrink.name==drinkCategory} else priorFood, field, if (field == FoodField.Shop) shop else drink, shop,
                drinkNotes) {
                if (field == FoodField.Shop) shop = it else {
                    drink = it
                    if(drinkCategory==null) {
                        val key = orderShopKey(shop) to nameKey(drink)
                        drinkCategory = priorFood.firstOrNull { row ->
                            row.foodDetails.branchCupKey() == key
                        }?.foodDetails?.drinkCategory
                    }
                }
            }
        }
    })
    if (pickMoment) {
        val cutoff=context.diaryCutoff()
        val sameDay = remember(moments,date,cutoff) { moments.filter {
            val time=thoughtTime(it)
            inWritingWindow(date,time.toLocalDate(),time.hour,cutoff)
        } }
        val citations = remember(pieces, sameDay) { citedMoments(pieces, sameDay) }
        MomentPicker(sameDay, photos, { pickMoment = false }, citations, { citation ->
            pickMoment = false
            activeRun = citation.lastRun
            caret = citation.until
            jumpToQuote = citation.key
        }, day = date, visits=visits, linked=linkedVisits.mapTo(hashSetOf()) { it.id },
            toggleVisit={ toggleVisit(it); pickMoment=false }) { source, quote, refs ->
            pickMoment = false
            otherCopy = true
            val run = activeRun.coerceIn(layout.runs.indices)
            val position = caret
            editScope.launch {
                try {
                    val staged = photos.stageDraftPhotos(refs)
                    val id = java.util.UUID.randomUUID()
                    val next = layout.insertMoment(run,position,source.quoteTime(date),quote,staged,id,source.mood,source.id,source.isFood)
                    val after = next.pieces().filterIsInstance<DiaryPiece.Prose>().first { it.key == "moment/" + id }
                    applyLayout(next)
                    activeRun = after.run
                    caret = after.start
                    jumpToQuote = after.key
                    focusAfter = null
                    persistDraft()
                } catch (_: java.io.IOException) { photoProblem = PhotoBatchResult.Failed.problem }
                catch (_: SecurityException) { photoProblem = PhotoBatchResult.Failed.problem }
                finally { otherCopy = false }
            }
        }
    }
    photoProblem?.let { message ->
        fun closeError() { photoProblem = null }
        JournalPrompt(onDismissRequest = ::closeError, title = { Text(message) },
            confirmButton = { TextButton(::closeError) { Text("知道了") } })
    }
    if (showingDelete) {
        val hasEdits = remember(draftKey) { drafts.rawDraft(draftKey).let { it.first != null || it.second != null } }
        JournalPrompt(
            onDismissRequest = { showingDelete = false },
            title = { Text(stringResource(R.string.confirm_delete)) },
            text = { Text(if (hasEdits) "原记录可在 30 天内恢复。未保存的修改会留在草稿箱。"
                else "移到「最近删除」后，30 天内可以恢复。") },
            confirmButton = {
                DeleteAction(stringResource(R.string.delete)) {
                    showingDelete = false
                    persistDraft()
                    onDelete?.invoke()
                }
            },
            dismissButton = {
                TextButton(onClick = { showingDelete = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
    // Restore the viewer from the draft, without also saving its entire photo list.
    viewing?.takeIf { it in selected }?.let { ref ->
        val group = remember(pieces, ref, selected) {
            pieces.firstNotNullOfOrNull { piece ->
                when (piece) {
                    is DiaryPiece.Gallery -> piece.refs
                    is DiaryPiece.Moment -> piece.refs
                    else -> null
                }?.takeIf { ref in it }
            } ?: selected
        }
        PhotoViewer(photos, ref, group, voices=layout.voices, repairs=repairs,
        sourceKey=when {
            existing!=null -> "diary/"+existing.id
            thought!=null -> (if(thought.isFood)"food/" else "thought/")+thought.id
            else -> null
        },
        onCrop=if(busy || copying) null else ({ photo -> if(photo in selected)cropping=photo }), onClose = { viewing = null })
    }
}

@Composable
private fun EditorUndoBar(host: SnackbarHostState, inlineError: Boolean = false, session: EditorSession? = null) {
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        SnackbarHost(host) { data ->
            if (inlineError && data.visuals.actionLabel == null) return@SnackbarHost
            // SnackbarHost keeps the outgoing row during the transition. Its
            // Undo must not compete with the newer action, even for TalkBack.
            fun current() = host.currentSnackbarData === data && (session == null ||
                data.visuals.actionLabel == null || session.pending?.message == data.visuals.message)
            val active = current()
            Row(Modifier.then(if (active) Modifier else Modifier.clearAndSetSemantics {})
                .padding(horizontal=14.dp, vertical=2.dp).background(QuietSurface, personalCard)
                .padding(start=16.dp, end=if(data.visuals.actionLabel==null) 16.dp else 4.dp)
                .heightIn(min=44.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(data.visuals.message, Modifier.weight(1f, fill=false), style=MaterialTheme.typography.bodyMedium, color=Ink)
                if (data.visuals.actionLabel != null) TextButton(onClick = { if (current()) data.performAction() }, enabled = active) {
                    JournalIcon(JournalIcons.Undo, null, Modifier.size(17.dp), tint=DateAccent)
                    Spacer(Modifier.width(5.dp))
                    Text(data.visuals.actionLabel.orEmpty(), color=DateAccent)
                }
            }
        }
    }
}

@Composable
private fun EditorContent(
    isFood: Boolean, isDiary: Boolean, hasTray: Boolean, formatting: Boolean,
    heading: @Composable () -> Unit,
    body: @Composable ColumnScope.() -> Unit,
    feedback: @Composable () -> Unit,
    photoTray: @Composable (Boolean) -> Unit,
    ribbon: @Composable () -> Unit,
    tools: @Composable (Boolean) -> Unit,
    other: @Composable () -> Unit
) {
    if (isDiary) {
        WritingViewport(hasTray, formatting, heading, body, feedback, photoTray, ribbon, tools)
        return
    }
    heading()
    Column(Modifier.fillMaxSize().then(if(isFood) Modifier.background(Paper) else Modifier)) {
        body()
        feedback()
        other()
    }
}

@Composable
private fun RecordEditorHeading(isDiary: Boolean, isFood: Boolean, date: LocalDate, kind: FoodKind?,
    busy: Boolean, copying: Boolean, canSave: Boolean, canDelete: Boolean, close: () -> Unit, save: () -> Unit,
    delete: () -> Unit, setKind: (FoodKind) -> Unit,onDateChange: ((LocalDate)->Unit)?,
    history:ProseHistory,step:(Boolean)->Unit,topics:()->Unit) {
    val editingText=isDiary && (history.canUndo || history.canRedo)
    var choosingDay by rememberSaveable { mutableStateOf(false) }
    if(choosingDay && onDateChange!=null) ThoughtCalendarSheet(date,emptySet(),{choosingDay=false}) {onDateChange(it); choosingDay=false}
    CenteredBar(Modifier.then(if(isFood) Modifier.background(Paper) else Modifier)
        .padding(horizontal=12.dp,vertical=6.dp),minimumTitleWidthPx=if(isDiary) diaryDateWidth(date) else 0,leading={
            IconButton(close,enabled=!busy) { JournalIcon(JournalIcons.Back,stringResource(R.string.back),tint=SecondaryInk) }
            if(editingText) IconButton({step(false)},Modifier.size(40.dp),enabled=history.canUndo && !busy && !copying) {
                JournalIcon(JournalIcons.Undo,"撤销输入",Modifier.size(20.dp),tint=if(history.canUndo)DateAccent else Hairline)
            }
        },trailing={
            if(canDelete && !isDiary && !(editingText && history.canRedo)) {
                DeleteAction(stringResource(R.string.delete),!busy && !copying,remove=delete)
            } else if(canDelete || isDiary) {
                var menu by remember { mutableStateOf(false) }
                Box {
                    IconButton({menu=true},enabled=!busy && !copying) {JournalIcon(JournalIcons.More,"更多操作",Modifier.size(19.dp),tint=Ink)}
                    JournalActionMenu(menu,{menu=false}) {
                        if (editingText && history.canRedo) JournalMenuOption("重做输入",icon=JournalIcons.RedoInput) { menu=false;step(true) }
                        if(isDiary) JournalMenuOption("加入专题",icon=JournalIcons.Folder){menu=false;topics()}
                        if(canDelete) JournalMenuOption(stringResource(R.string.delete),destructive=true,icon=JournalIcons.Trash,onClick={menu=false; delete()})
                    }
                }
            }
            ConfirmAction(when { isDiary -> "保存日记"; isFood -> "保存吃喝记录"; else -> "保存碎碎念" },canSave,save)
        }) {
        if(isFood) FoodKindSwitch(kind,!busy,setKind)
        if(!isFood && !isDiary) BarTitle(stringResource(R.string.edit_thought))
        if(isDiary) androidx.compose.foundation.text.BasicText(date.format(fullDateFormat),Modifier
            .clickable(enabled=onDateChange!=null && !busy,onClickLabel="修改归属日期"){choosingDay=true}.padding(vertical=8.dp),
            style=MaterialTheme.typography.titleLarge.copy(color=Ink,textAlign=androidx.compose.ui.text.style.TextAlign.Center),
            maxLines=1,autoSize=androidx.compose.foundation.text.TextAutoSize.StepBased(
                minFontSize=13.sp,maxFontSize=MaterialTheme.typography.titleLarge.fontSize,stepSize=0.5.sp))
    }
}

@Composable
internal fun ScreenHeading(title: String, action: @Composable () -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().padding(start = 22.dp, end = 14.dp, top = 13.dp, bottom = 7.dp).heightIn(min = 54.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(title,Modifier.weight(1f),style=MaterialTheme.typography.headlineSmall,maxLines=1,overflow=TextOverflow.Ellipsis)
        action()
    }
}

@Composable
internal fun SectionLabel(text: String, modifier: Modifier) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(text, style = MaterialTheme.typography.labelLarge, color = SecondaryInk)
    }
}

@Composable
internal fun EmptyMessage(text: String) {
    Text(text, Modifier.padding(vertical = 26.dp), color = SecondaryInk, style = MaterialTheme.typography.bodyMedium)
}

@Composable
internal fun RecordInput(
    value: String,
    onValue: (String) -> Unit,
    placeholder: String,
    modifier: Modifier,
    style: TextStyle = MaterialTheme.typography.bodyMedium,
    enabled: Boolean = true,
    maxLines: Int = Int.MAX_VALUE,
    contentFont: androidx.compose.ui.text.font.FontFamily? = null,
    fieldLabel: String = placeholder,
    onSearch: (() -> Unit)? = null,
) {
    BasicTextField(
        value = value, onValueChange = onValue, enabled = enabled,
        modifier = modifier.semantics { contentDescription = fieldLabel },
        textStyle = style.copy(color = Ink, fontFamily = contentFont ?: style.fontFamily), maxLines = maxLines, singleLine = maxLines == 1,
        cursorBrush = SolidColor(Clay),
        keyboardOptions = if(onSearch==null) androidx.compose.foundation.text.KeyboardOptions.Default
            else androidx.compose.foundation.text.KeyboardOptions(imeAction=androidx.compose.ui.text.input.ImeAction.Search),
        keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch={ onSearch?.invoke() }),
        decorationBox = { field ->
            Box {
                if (value.isEmpty()) Text(placeholder, style = style, color = SecondaryInk)
                field()
            }
        },
    )
}

@Composable
internal fun PhotoStrip(
    photos: LocalPhotos,
    references: List<String>,
    size: Int,
    onView: (String) -> Unit,
    onRemove: ((String) -> Unit)? = null,
    numberPhotos: Boolean = false, initialRef:String?=null,
) {
    if (references.isEmpty()) return
    // A 48dp remove target used to cover the centre of the 64dp preview.
    // Reserve its outer corner even while copying temporarily hides the action.
    val compact = size <= 64
    LazyRow(
        Modifier.fillMaxWidth().padding(vertical = 5.dp),
        state=androidx.compose.foundation.lazy.rememberLazyListState(references.indexOf(initialRef).coerceAtLeast(0)),
        horizontalArrangement = Arrangement.spacedBy(if (compact) 0.dp else 8.dp),
    ) {
        items(references.size, key = { references[it] }) { index ->
            val reference = references[index]
            val description = when {
                numberPhotos -> "引用照片 ${index+1}，共 ${references.size} 张"
                compact -> "照片 ${index+1}，共 ${references.size} 张"
                else -> null
            }
            val label = if (description == null) Modifier else Modifier.semantics { contentDescription = description }
            Box {
                val space = if (compact) Modifier.padding(top = 14.dp, end = 21.dp)
                    .width(size.dp).heightIn(min = size.dp, max = 86.dp) else Modifier
                Box(space, contentAlignment = Alignment.Center) {
                    PhotoThumbnail(photos, reference, Modifier.widthIn(max = size.dp).heightIn(max = (size * 1.5f).dp)
                        .then(label).clip(photoShape).bookmarkArrival(reference==initialRef)
                        .clickable(role = Role.Button, onClickLabel = stringResource(R.string.view_photo)) { onView(reference) },
                        usePhotoAspect = true)
                }
                if (onRemove != null) {
                    IconButton(onClick = { onRemove(reference) }, Modifier.align(Alignment.TopEnd).size(48.dp)) {
                        Box(Modifier.size(25.dp).shadow(navigationShadow, CircleShape).background(CardPaper, CircleShape), contentAlignment = Alignment.Center) {
                            JournalIcon(JournalIcons.Trash, stringResource(R.string.remove_photo), Modifier.size(15.dp), tint = Ink)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun PhotoThumbnail(photos: LocalPhotos, reference: String, modifier: Modifier, usePhotoAspect: Boolean = false,
                            maxSide: Int = 520) {
    var fallback by remember(reference) { mutableStateOf<String?>(null) }
    val bitmap by produceState<Bitmap?>(null, photos, reference, maxSide) {
        value = null
        value = if (reference.startsWith("content:") && android.os.Build.VERSION.SDK_INT >= 27 &&
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { photos.isVideoUri(reference) }) {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                scaledVideoCover(maxSide) { setDataSource(photos.context, android.net.Uri.parse(reference)) }
            }
        } else photos.decode(reference, maxSide)
        if (value == null && !reference.startsWith("content:")) {
            val file = photos.readableFile(reference)
            val media = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { inspectMedia(file) }
            fallback = media?.kind?.label
            if (media?.kind == MediaKind.Video) value = videoCover(file, maxSide)
        }
    }
    val preview = bitmap
    val frame = if (usePhotoAspect) modifier.aspectRatio(preview?.let { it.width.toFloat() / it.height } ?: 1f) else modifier
    Box(if (preview == null) frame.background(ClayWash) else frame, contentAlignment = Alignment.Center) {
        if (preview != null) {
            Image(preview.asImageBitmap(), null, Modifier.matchParentSize(), contentScale = ContentScale.Fit)
        } else if (fallback != null) {
            Text(fallback.orEmpty(), style = MaterialTheme.typography.labelSmall)
        } else {
            JournalIcon(JournalIcons.Photo, null, Modifier.size(18.dp), tint = SecondaryInk)
        }
    }
}
