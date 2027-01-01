package com.localdiary.android
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.unit.dp

import androidx.compose.foundation.background
import com.localdiary.android.data.restore
import com.localdiary.android.data.purgeExpired
import com.localdiary.android.data.retentionMillis
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.Lifecycle
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.delay
import android.app.Application
import android.os.Bundle
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import com.localdiary.android.data.migrateDiaryLocations
import org.mapsforge.map.android.graphics.AndroidGraphicFactory
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.room.Room
import com.localdiary.android.data.DiaryDatabase
import com.localdiary.android.data.DiaryEntry
import com.localdiary.android.data.LocalPhotos
import com.localdiary.android.data.FoodKind
import com.localdiary.android.data.FoodDetails
import com.localdiary.android.data.Thought
import com.localdiary.android.data.migrateDiaryPhotos
import com.localdiary.android.data.migrateThoughtMood
import java.time.LocalDate
import androidx.compose.runtime.LaunchedEffect
import java.time.ZonedDateTime
import java.util.UUID
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.launch

@Composable
private fun UnreadableDraft(back: () -> Unit) {
    JournalPrompt(onDismissRequest = back,
        title = { androidx.compose.material3.Text("暂时无法打开草稿") },
        text = { androidx.compose.material3.Text("草稿和附件已保留，原记录未改动。") },
        confirmButton = { androidx.compose.material3.TextButton(back) { androidx.compose.material3.Text("返回") } })
}

class DiaryApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        restoreAppearance(this)
        AndroidGraphicFactory.createInstance(this)
    }
    internal val placeNames by lazy { PlaceNames(this) }
    internal val amapKeys by lazy { AmapKeys(this) }
    internal val maps by lazy { OfflineMaps(this) }
    val database by lazy { openDatabase("diary.db").also { watchJournalWidgets(it) } }

    internal fun openDatabase(name: String): DiaryDatabase =
        Room.databaseBuilder(this, DiaryDatabase::class.java, name)
            .addMigrations(com.localdiary.android.data.migrateHealthNotes, com.localdiary.android.data.migrateDraftHandoffs)
            .addMigrations(com.localdiary.android.data.migrateVisitLinks)
            .addMigrations(com.localdiary.android.data.migrateOngoingVisits)
            .addMigrations(com.localdiary.android.data.migrateVisitDays)
            .addMigrations(com.localdiary.android.data.migrateThoughtChats)
            .addMigrations(migrateDiaryPhotos, migrateDiaryLocations, com.localdiary.android.data.migrateThoughtLocations, com.localdiary.android.data.migrateDiaryMoods, com.localdiary.android.data.migrateFoodAlbum, com.localdiary.android.data.migrateDrinkDetails, migrateThoughtMood, com.localdiary.android.data.migratePlaceGroups, com.localdiary.android.data.migratePhotoOffsets, com.localdiary.android.data.migrateDiaryTitles, com.localdiary.android.data.migrateRecentlyDeleted, com.localdiary.android.data.migratePersonalRecords, com.localdiary.android.data.migratePersonExclusions)
            .addMigrations(com.localdiary.android.data.migrateAnnualDates, com.localdiary.android.data.migrateRecordComments, com.localdiary.android.data.migratePersonAvatars)
            .addMigrations(com.localdiary.android.data.migrateAnnualCalendar,com.localdiary.android.data.migrateLettering,com.localdiary.android.data.migrateChatAvatars)
            .addMigrations(com.localdiary.android.data.migrateKeepsakes, com.localdiary.android.data.migrateDrinkCategory, com.localdiary.android.data.migrateRemovedItems, com.localdiary.android.data.migrateDrinkTemperature, com.localdiary.android.data.migrateJournalExtras, com.localdiary.android.data.migrateAnniversaryStyle, com.localdiary.android.data.migratePhotoBookmarks, com.localdiary.android.data.migrateDiaryWeather, com.localdiary.android.data.migratePersonDates, com.localdiary.android.data.migrateTopicIcon)
            .build()

    internal val drafts by lazy { DiaryDrafts(this) }
    internal val draftRecovery by lazy { startDraftRecovery() }
    val photos by lazy { LocalPhotos(this) }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        bindDocumentExports()
        val diary = application as DiaryApplication
        enableEdgeToEdge()
        setContent {
            WarmTheme {
                if (!diary.draftsReady()) return@WarmTheme
                FeatureGuideHost(getSharedPreferences("home-guide",0)) {
                    DiaryApp(diary.database, diary.photos, diary.maps)
                }
            }
        }
    }
}



// A record can temporarily disappear while another window moves it to
// Recently Deleted. Keep pending input only for this route, never for the
// next record or for the recovery page. While visiting a person or a place,
// retain the reader's nested lists without keeping the reader composed.
@Composable
internal fun RecordInputScope(owner:String, available:Boolean, covered:Boolean=false, page:@Composable ()->Unit) {
    val inputs = androidx.compose.runtime.key(owner) { rememberSaveableStateHolder() }
    if (covered) return
    if (available) inputs.SaveableStateProvider(owner, page) else page()
}

@Composable
internal fun DiaryApp(database: DiaryDatabase, photos: LocalPhotos, maps: OfflineMaps,
                      share: SharedEntry? = null, quoteId:String?=null, finishShare: () -> Unit = {}) {
    val context=androidx.compose.ui.platform.LocalContext.current
    val placeNames = (androidx.compose.ui.platform.LocalContext.current.applicationContext as DiaryApplication).placeNames
    val drafts = (androidx.compose.ui.platform.LocalContext.current.applicationContext as DiaryApplication).drafts
    val occasions by remember(database) { database.personal().dates() }.collectAsState(initial=emptyList())
    val diaryDao = database.diaries()
    val thoughtDao = database.thoughts()
    // Wait for all three Room snapshots before treating the diary as new.
    val diariesLoaded by remember(diaryDao) { diaryDao.observeAll() }.collectAsState(initial = null)
    val thoughtsLoaded by remember(thoughtDao) { thoughtDao.observeAll() }.collectAsState(initial = null)
    val foodLoaded by remember(thoughtDao) { thoughtDao.observeAll(food = true) }.collectAsState(initial = null)
    val entries=diariesLoaded.orEmpty()
    val thoughts=thoughtsLoaded.orEmpty()
    val food=foodLoaded.orEmpty()
    val messages = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val saveFailed = stringResource(R.string.save_failed)
    val deleteFailed = stringResource(R.string.delete_failed)
    val activity = androidx.activity.compose.LocalActivity.current as ComponentActivity
    val writes = remember(activity) { androidx.lifecycle.ViewModelProvider(activity)[JournalWrites::class.java] }
    val owner = remember { Any() }
    var handled by rememberSaveable { mutableStateOf("") }
    val result = writes.last?.takeUnless { it.ticket.id == handled }
    val saving = writes.running != null || result != null
    val rejoining = (writes.running ?: result?.ticket)?.let { it.owner !== owner } == true
    val diarySave = writes.overlay
    var arrival by remember { mutableStateOf<RecordArrival?>(null) }
    var closingSlip by remember { mutableStateOf(false) }
    LaunchedEffect(arrival,diarySave) {
        if(arrival!=null && diarySave==null) {delay(4200);arrival=null}
    }
    var pendingLocationTime by writes.pendingLocationTime
    var draftNumber by rememberSaveable { mutableStateOf(0) }
    val busy = saving || pendingLocationTime != null
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(database, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            database.trash().oldestDeletion().collectLatest { oldest ->
                if (oldest == null) return@collectLatest
                delay((oldest + retentionMillis - System.currentTimeMillis()).coerceAtLeast(0L))
                while (true) {
                    try { database.purgeExpired(photos); break }
                    catch (_: java.io.IOException) { delay(60_000) }
                }
            }
        }
    }
    var tab by rememberSaveable { mutableStateOf(JournalTab.Diary) }
    val activeTab = when (tab) {
        JournalTab.Profile, JournalTab.Map -> tab
        else -> JournalTab.Diary
    }
    val clock = journalClock()
    val today = currentJournalDay()
    var calendarDay by rememberSaveable { mutableStateOf<Long?>(null) }
    var searchDay by rememberSaveable { mutableStateOf<Long?>(null) }
    var searchRecordKey by rememberSaveable { mutableStateOf<String?>(null) }
    var manuallySelected by rememberSaveable { mutableStateOf(false) }
    var calendarAnchor by rememberSaveable { mutableStateOf(today.toEpochDay()) }
    LaunchedEffect(today) {
        val current = today.toEpochDay()
        if (!keepCalendarSelection(calendarDay, manuallySelected, calendarAnchor, current)) {
            calendarDay = null
            manuallySelected = false
        }
        calendarAnchor = current
    }
    var writingThought by rememberSaveable { mutableStateOf(share?.kind == RecordKind.Thought) }
    var quickKey by rememberSaveable { mutableStateOf(share?.momentKey ?: freshMomentKey(RecordKind.Thought)) }
    val quickFeedback = remember(quickKey, writingThought) { SnackbarHostState() }
    fun editorMessage(key: String, text: String) {
        val host = if (writingThought && key == quickKey) quickFeedback else messages
        scope.launch {
            host.currentSnackbarData?.dismiss()
            host.showSnackbar(text)
        }
    }
    var chooseDraft by rememberSaveable { mutableStateOf<CalendarMomentChoice?>(null) }
    var momentStart by rememberSaveable { mutableStateOf<String?>(null) }
    fun revealDay(epoch: Long) {
        manuallySelected = manuallySelected && calendarDay == epoch
        calendarDay = epoch
    }
    var profileTarget by rememberSaveable { mutableStateOf<String?>(null) }
    var pinTarget by rememberSaveable { mutableStateOf<String?>(null) }
    val visiting=profileTarget!=null || pinTarget!=null
    fun endVisit(){profileTarget=null;pinTarget=null}
    var packages by rememberSaveable { mutableStateOf(false) }
    var newDay by rememberSaveable { mutableStateOf(share?.day ?: LocalDate.now().toEpochDay()) }
    var mapTarget by rememberSaveable { mutableStateOf<String?>(null) }
    val screenState = rememberSaveableStateHolder()
    val profileReturn = remember { ProfileReturn() }
    val returnHome = editExit(profileReturn.dirty > 0, profileReturn.saving > 0) {
        profileReturn.home?.invoke()
    }
    var diaryRoute by rememberSaveable { mutableStateOf(share?.diaryKey) }
    var trail by rememberSaveable { mutableStateOf<List<String>>(emptyList()) }
    var readingId by rememberSaveable { mutableStateOf<String?>(null) }
    var readingFocus by rememberSaveable { mutableStateOf<SearchFocus?>(null) }
    var pendingJump by rememberSaveable { mutableStateOf(false) }
    fun openDiary(id: String, focus: SearchFocus? = null) {
        readingFocus = focus
        pendingJump = focus != null
        readingId = id
    }
    var quoteHandled by rememberSaveable(quoteId){mutableStateOf(false)}
    LaunchedEffect(quoteId,diariesLoaded!=null) {
        if(quoteId==null || quoteHandled || diariesLoaded==null)return@LaunchedEffect
        quoteHandled=true
        val quote=context.deskQuotes().find {it.id==quoteId}
        val entry=entries.find{it.id==quote?.diary}
        val focus=entry?.let {quote?.position(it)}
        if(entry!=null && focus!=null)openDiary(entry.id,focus)
        else {
            (context.applicationContext as DiaryApplication).refreshWidgetStyle()
            messages.showSnackbar("这句原文已更改或移除")
        }
    }
    var commentFocus by rememberSaveable { mutableStateOf<SearchFocus?>(null) }
    var thoughtRoute by rememberSaveable { mutableStateOf(if (share?.kind == RecordKind.Food) (share.momentKey ?: freshMomentKey(RecordKind.Food)).removePrefix("moment/") else null) }
    LaunchedEffect(thoughtRoute){ if(thoughtRoute==null)commentFocus=null }
    val returningToSource = share != null && !writingThought && diaryRoute == null && thoughtRoute == null
    if (returningToSource && diarySave == null) {
        LaunchedEffect(Unit) { finishShare() }
        return
    }

    val readerScroll = readingId?.let { id ->
        val row = entries.firstOrNull { it.id == id }
        val revision = remember(row) { row?.readingRevision() }
        androidx.compose.runtime.key(id, revision) { androidx.compose.foundation.lazy.rememberLazyListState() }
    }

    var editingMoment by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(thoughtRoute) { if (editingMoment != thoughtRoute) editingMoment = null }
    // This sits above the transient loading overlay. The original editor can
    // be gone for several frames on rotation, until its Room query arrives.
    var openedRevision by rememberSaveable(diaryRoute, thoughtRoute, editingMoment) {
        mutableStateOf<String?>(null)
    }
    fun resumeDraft(draft: DraftSummary) {
        if (!drafts.canResume(draft)) {
            scope.launch { messages.showSnackbar("草稿已更新或正在编辑") }
            return
        }
        when {
            isQuickDraft(draft.key) -> { quickKey=draft.key; momentStart = null; writingThought = true }
            draft.key.startsWith("moment/") -> {
                momentStart = null
                thoughtRoute = draft.key.removePrefix("moment/")
                editingMoment=thoughtRoute
            }
            else -> {
                newDay = draft.day?.toEpochDay() ?: LocalDate.now().toEpochDay()
                diaryRoute = draft.key
            }
        }
    }

    fun openDetachedDraft(draft: DraftSummary) {
        diaryRoute = null
        readingId = null
        thoughtRoute = null
        resumeDraft(draft)
    }

    fun changeRecord(
        key: String, errorMessage: String, diaryDay: Long? = null,
        chatTarget: String? = null, cleanup: suspend () -> Unit = {},
        commit: suspend (DiarySaveMoment?, DraftSubmission) -> SavedRoute
    ) {
        if (saving) return
        val moment = diaryDay?.let {
            val now = ZonedDateTime.now()
            val day = LocalDate.ofEpochDay(it)
            DiarySaveMoment(day == now.toLocalDate().minusDays(1) &&
                day == diaryAttributionDay(now, null, context.diaryCutoff()),
                birthday = occasions.any { event -> event.id == birthdayId && event.asAnnualDay().matches(day) })
        }
        val ticket = WriteTicket(key, owner, moment, chatTarget)
        if (writes.start(ticket, drafts, errorMessage, { commit(moment, it) }, { submission ->
                submission.finish(database, drafts)
                cleanup()
            })) {
            arrival = null
        } else editorMessage(key, "这份草稿正在保存")
    }

    fun removeRecord(key: String, move: suspend (Long) -> Unit) {
        if (saving) return
        if (writes.moveToTrash(key, owner, drafts, deleteFailed, move)) arrival = null
        else editorMessage(key, "这份草稿正在保存")
    }

    fun offerUndo(id: String, diary: Boolean, stamp: Long) {
        scope.launch {
            messages.currentSnackbarData?.dismiss()
            if (messages.showSnackbar("已移到最近删除", "撤销", duration = androidx.compose.material3.SnackbarDuration.Long)
                == androidx.compose.material3.SnackbarResult.ActionPerformed) {
                database.trash().restore(id, diary, stamp)
            }
        }
    }
    fun saveThought(time: ZonedDateTime, point: Place?, automaticPlace: Boolean, quickText: String, quickMood: String?, sources: List<String>, links:PeopleChanges, chat:ThoughtTranscript) {
        val thought = Thought(UUID.randomUUID().toString(), time.toInstant().toEpochMilli(),
            time.zone.id, quickText.trim(), mood = quickMood, latitude = point?.lat, longitude = point?.lon, placeName = point?.name, dialogue = chat.blocks)
        val key = quickKey
        val people = links.forCommit()
        val day = time.toLocalDate().toEpochDay()
        changeRecord(key, saveFailed, chatTarget = "moment/" + thought.id, cleanup = {
            sources.forEach(photos::releasePickerAccess)
        }) { _, submission ->
            photos.save(sources, emptyList(), includeCapture = true) { refs ->
                submission.commitTo(database) {
                    thoughtDao.save(thought.copy(photos = refs))
                    people.applyTo(database.personal(), "thought/" + thought.id)
                    database.commitChatHints("thought/" + thought.id, chat.blocks, chat.links)
                }
            }
            if (point != null && point.name.isBlank()) writes.viewModelScope.launch {
                val name = placeNames.recordName(point)
                if (name == null || name == thought.placeName) return@launch
                try { thoughtDao.refineName(thought.id, point.lat, point.lon, thought.placeName, name) }
                catch (_: android.database.SQLException) { /* The original record is already saved. */ }
            }
            SavedRoute(day, RecordArrival("Thought/" + thought.id, day),
                notice = if (automaticPlace && point == null) "已记下。未获取到当前位置，可点开补充。" else null)
        }
    }
    var continuedKey by rememberSaveable { mutableStateOf<String?>(null) }
    // A draft can have an empty body and still contain photos, a mood or a
    // conversation. Only startFresh marks a new entry, including shortcuts.
    var freshLocationKey by remember { mutableStateOf<String?>(null) }
    fun startFresh(day: Long) {
        newDay = day
        continuedKey = null
        diaryRoute = "new-diary/" + UUID.randomUUID()
        freshLocationKey = diaryRoute
    }
    var matchingDrafts by rememberSaveable { mutableStateOf<List<String>>(emptyList()) }
    if (matchingDrafts.isNotEmpty()) {
        val options = remember(matchingDrafts) { drafts.diaryChoices(matchingDrafts) }
        DiaryDraftChoice(liveDraftChoices(options), { matchingDrafts = arrayListOf() },
            { matchingDrafts = arrayListOf(); startFresh(newDay) }, offeredDay = newDay, fixedDay = true) { key ->
                continuedKey = key
                diaryRoute = key
                matchingDrafts = arrayListOf()
            }
    }

    fun startMoment(kind:RecordKind, key:String) {
        chooseDraft=null
        if(kind==RecordKind.Thought) {quickKey=key; writingThought=true}
        else thoughtRoute=key.removePrefix("moment/")
    }
    chooseDraft?.let { choice ->
        CalendarMomentDraftChoice(choice,{chooseDraft=null}) { key, start ->
            momentStart=start?.toString()
            startMoment(choice.kind,key)
        }
    }
    val editingFood = thoughtRoute?.let { id -> isFoodDraft(id) || food.any { it.id == id } } == true
    var guide by rememberHomeGuide(
        preferences=context.getSharedPreferences("home-guide",0),
        ready=diariesLoaded!=null && thoughtsLoaded!=null && foodLoaded!=null,
        empty=entries.isEmpty() && thoughts.isEmpty() && food.isEmpty(),
        home=!visiting && share==null && activeTab==JournalTab.Diary && diaryRoute==null && readingId==null &&
            thoughtRoute==null && !writingThought && searchDay==null && !packages && !returningToSource,
        hasDrafts={ photos.draftPreferences.all.isNotEmpty() }
    )
    val slip=if((editingFood || closingSlip) && android.animation.ValueAnimator.areAnimatorsEnabled()) {
        val layer=androidx.compose.ui.graphics.rememberGraphicsLayer()
        remember(layer){SlipLayer(layer)}
    } else null
    // The saved navigation state may predate a completed transaction. Consume
    // the ticket on the screen that is visible now, not a destroyed Activity.
    LaunchedEffect(result) {
        val finished = result ?: return@LaunchedEffect
        val request = finished.ticket
        val key = request.draftKey
        val saved = finished.saved
        handled = request.id
        writes.acknowledgeFailure(finished)
        if (saved != null) {
            val matches = when {
                isQuickDraft(key) -> writingThought && quickKey == key
                key.startsWith("moment/") -> thoughtRoute == key.removePrefix("moment/")
                else -> diaryRoute == key
            }
            if (matches) {
                when {
                    isQuickDraft(key) -> {
                        pendingLocationTime = null
                        writingThought = false
                        draftNumber++
                    }
                    key.startsWith("moment/") -> {
                        closingSlip = saved.removedAt == null && !rejoining && slip != null
                        thoughtRoute = null
                    }
                    else -> {
                        if (saved.removedAt != null) {
                            readingId = null
                            trail = arrayListOf()
                        }
                        diaryRoute = null
                    }
                }
                saved.day?.let(::revealDay)
                arrival = saved.arrival
                saved.removedAt?.let { offerUndo(key.removePrefix("moment/"), !key.startsWith("moment/"), it) }
            }
        }
        finished.error?.let { editorMessage(key, it) }
        saved?.notice?.let { text ->
            if (share == null) editorMessage(key, text)
            else android.widget.Toast.makeText(context.applicationContext, text, android.widget.Toast.LENGTH_LONG).show()
        }
    }
    androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().background(Paper)) {
    val medals=monitorMedals(context.applicationContext as DiaryApplication,
        diaryRoute==null && readingId==null && thoughtRoute==null && !writingThought &&
            !visiting && !busy && diarySave==null && !closingSlip && !packages && !returningToSource)
    if (rejoining) {
        BackHandler {}
        if (diarySave == null) androidx.compose.material3.CircularProgressIndicator(
            Modifier.align(androidx.compose.ui.Alignment.Center), color = SecondaryInk)
    } else if (!returningToSource) JournalScaffold(
        messages = messages,
        bottomBar = {
            if (diaryRoute == null && readingId == null && thoughtRoute == null && !packages && !visiting) {
                JournalTabs(activeTab, enabled = !busy && profileReturn.saving == 0,
                    canReturnHome = profileReturn.home != null, onSelect = { next ->
                    guide = null
                    if (activeTab == JournalTab.Profile && next == activeTab) returnHome()
                    else tab = next
                })
            }
        },
    ) { insets ->
        val writingNote = thoughtRoute != null && editingMoment == thoughtRoute && !editingFood
        Column(Modifier.fillMaxSize().background(if (diaryRoute != null || (!visiting && (readingId != null || writingNote))) CardPaper else Paper)
            .padding(insets).then(if (diaryRoute != null) Modifier.consumeWindowInsets(insets) else Modifier).imePadding()) {
            val diaryId = diaryRoute
            val thoughtId = thoughtRoute
            val openSearch: (String, Boolean, SearchFocus?) -> Unit = { id, diary, focus ->
                if (diary) openDiary(id, focus) else {commentFocus=focus?.takeIf{it.piece == -2 || it.bookmark}; thoughtRoute=id}
            }
            val viewSearchDay: (PersonRecord) -> Unit = { record ->
                searchDay = record.date.toEpochDay()
                searchRecordKey = record.key
            }
            val previewDay = searchDay
            val showingSearchDay = activeTab == JournalTab.Diary && previewDay != null
            val createOnDay:(RecordKind,LocalDate)->Unit = { kind, selected ->
                val now = clock.now()
                when(kind) {
                    RecordKind.Diary -> {
                        newDay = selected.toEpochDay()
                        val keys = drafts.availableDiaryKeys(newDay)
                        if (keys.size > 1) matchingDrafts = ArrayList(keys)
                        else if (keys.isEmpty()) startFresh(newDay)
                        else { continuedKey = keys.single(); diaryRoute = keys.single() }
                    }
                    RecordKind.Thought, RecordKind.Food -> {
                        val choice = CalendarMomentChoice(kind,momentCreationTime(now,selected))
                        if(drafts.unfinished(kind,selected).isEmpty()) {
                            momentStart=choice.freshTime(now)?.toString()
                            startMoment(kind,freshMomentKey(kind))
                        } else chooseDraft=choice
                    }
                }
            }
            val allMoments=remember(thoughts,food){thoughts+food}
            val shortcuts=RecordShortcuts(
                start={ request ->
                    val now=clock.now()
                    val selected=if(request.kind==RecordKind.Diary)diaryAttributionDay(now,request.day,context.diaryCutoff())
                        else request.day ?: now.toLocalDate()
                    if(!request.hasContext)createOnDay(request.kind,selected)
                    else if(request.kind==RecordKind.Diary) {
                        startFresh(selected.toEpochDay())
                        drafts.seed(requireNotNull(diaryRoute),request,selected,now)
                    } else {
                        val key=freshMomentKey(request.kind)
                        momentStart=null
                        drafts.seed(key,request,selected,now)
                        startMoment(request.kind,key)
                    }
                },
                person={profileTarget=it}, map={pinTarget=it},
                edit={ record ->
                    if(visiting)endVisit()
                    if(record.kind==RecordKind.Diary)diaryRoute=record.id
                    else { thoughtRoute=record.id; editingMoment=record.id }
                },
                locations=remember(entries,allMoments){ lazy {
                    (entries.mapNotNull{it.mapRecord()}+allMoments.mapNotNull{it.mapRecord()}).sortedByDescending{it.createdAt}
                } },
                photoOwners=remember(entries,allMoments){lazy {photoOwners(entries,allMoments)}}
            )
            val page: @Composable () -> Unit = page@{
                when {
                    diaryId != null -> {
                        val existing = entries.firstOrNull { it.id == diaryId }
                        if (remember(diaryId) { drafts.isDamaged(diaryId) }) {
                            UnreadableDraft { diaryRoute = null }
                        } else if (existing != null || isNewDiaryDraft(diaryId)) {
                            val old = remember(diaryId) { existing }
                            val revision = remember(old) { old?.editorRevision() }
                            if (openedRevision == null && revision != null && ChangedDraft(
                                    database, photos, diaryId, true, revision, ::openDetachedDraft,
                                    back = { diaryRoute = null }
                                )) return@page
                            val justCreated = remember(diaryId) { freshLocationKey == diaryId }
                            androidx.compose.runtime.SideEffect {
                                if (freshLocationKey == diaryId) freshLocationKey = null
                                if (openedRevision == null) openedRevision = revision
                            }
                            val originalDay = old?.epochDay ?: newDay
                            var editorDay by rememberSaveable(diaryId) { mutableStateOf(drafts.read(diaryId)?.optLong("day",originalDay)
                                ?: if (existing == null) drafts.conversationDay(diaryId) ?: originalDay else originalDay) }
                            val links = rememberPeopleChanges(drafts,diaryId)
                            androidx.compose.runtime.key(diaryId) { RecordEditor(
                                addedPeople = links.added, removedPeople = links.removed,
                                companions = { text -> RecordPeople("diary/"+diaryId,links,!busy,currentText=text) },
                                recordKey = diaryId,
                                newDiary = justCreated,
                                editorBase = openedRevision ?: revision,
                                writeAnother = if (continuedKey == diaryId && share == null) ({ startFresh(editorDay) }) else null,
                                isDiary = true,
                                existingText = existing?.markdown.orEmpty(),
                                existingPhotos = existing?.photos.orEmpty(),
                                date = LocalDate.ofEpochDay(editorDay), onDateChange = {editorDay=it.toEpochDay()},
                                maps = maps, existing = existing, entries = entries, moments = thoughts + food,
                                photos = photos,
                                busy = busy,
                                onBack = { diaryRoute = null },
                                onSave = { text, sources, point, _, details, _, _, offsets ->
                                    val day = editorDay
                                    val people = links.forCommit()
                                    val base = old ?: DiaryEntry(
                                        id = UUID.randomUUID().toString(), epochDay = day,
                                        createdAt = System.currentTimeMillis(), title = "", markdown = text
                                    )
                                    var obsolete = emptyList<String>()
                                    changeRecord(diaryId, saveFailed, day, chatTarget = base.id, cleanup = {
                                        sources.forEach(photos::releasePickerAccess)
                                        database.releasePast(photos, obsolete)
                                    }) { moment, submission ->
                                        if (openedRevision != revision) throw RecordChanged()
                                        val previous = drafts.read(diaryId)?.takeIf { it.has("previous") }?.strings("previous")
                                        val label = placeNames.recordName(point)
                                        photos.save(sources, old?.photos.orEmpty(), retainForHistory = true) { refs ->
                                            val crops = photos.cropKeys(old?.photos.orEmpty(), sources, refs, details.cropOrigins)
                                            submission.commitTo(database) {
                                                if (old == null) {
                                                    val first = LocalDate.ofEpochDay(day).withDayOfYear(1)
                                                    if (!diaryDao.hasWrittenYear(first.toEpochDay(), first.plusYears(1).toEpochDay()))
                                                        moment?.firstYear = first.year
                                                }
                                                val replacement = base.copy(
                                                    epochDay = day, title = "", markdown = text, photos = refs,
                                                    moods = details.moods, weather = details.weather,
                                                    lettering = details.lettering, photoOffsets = offsets,
                                                    latitude = point?.lat, longitude = point?.lon, placeName = label
                                                )
                                                obsolete = database.commitDiary(old, replacement, crops)
                                                people.applyTo(database.personal(), "diary/" + base.id)
                                                database.commitDiaryLinks(base.id, text, details.links)
                                                previous?.let { database.savePrevious(base.id, it) }
                                            }
                                        }
                                        SavedRoute(day.takeIf { old == null || day != originalDay },
                                            if (old == null) RecordArrival("Diary/" + base.id, day, moment?.night == true) else null)
                                    }
                                },
                                onDelete = old?.let { entry ->
                                    {
                                        removeRecord(diaryId) { stamp ->
                                            if (openedRevision != revision) throw RecordChanged()
                                            database.trashEdited(entry, stamp)
                                        }
                                    }
                                },
                            ) }
                        } else if (diariesLoaded != null && !busy) {
                            UnavailableRecord(database, photos, diaryId, true, ::openDetachedDraft) {
                                diaryRoute = null
                                if (readingId == diaryId) readingId = null
                            }
                        } else BackHandler { if (!busy) diaryRoute = null }
                    }
                    thoughtId != null -> {
                        val unreadable = remember(thoughtId) { drafts.isDamaged("moment/" + thoughtId) }
                        val existing = if (isFoodDraft(thoughtId) && !unreadable) remember(thoughtId) {
                            val current = clock.now()
                            val now = drafts.read("moment/"+thoughtId)?.quickDraftStart(current)
                                ?: momentStart?.let(ZonedDateTime::parse) ?: current
                            Thought(thoughtId, now.toInstant().toEpochMilli(), now.zone.id, "", isFood = true, foodDetails = FoodDetails(FoodKind.Meal))
                        } else thoughts.firstOrNull { it.id == thoughtId } ?: food.firstOrNull { it.id == thoughtId }
                        if(existing!=null && !isFoodDraft(thoughtId)) MarkOpened((if(existing.isFood)"food/" else "thought/")+thoughtId)
                        if (existing != null && !isFoodDraft(thoughtId) && editingMoment != thoughtId) {
                            if (existing.isFood) FoodReader(existing, photos, {thoughtRoute=null}, {editingMoment=thoughtId},commentFocus?.ref)
                            else ThoughtReader(existing, photos, entries, {thoughtRoute=null}, {editingMoment=thoughtId}, commentFocus)
                        } else if (unreadable) {
                            UnreadableDraft {
                                if (existing != null && !isFoodDraft(thoughtId)) editingMoment = null
                                else thoughtRoute = null
                            }
                        } else if (existing != null) {
                            val opened = remember(thoughtId) { existing.takeUnless { isFoodDraft(thoughtId) } }
                            val revision = remember(opened) { opened?.editorRevision() }
                            if (openedRevision == null && revision != null && ChangedDraft(
                                    database, photos, thoughtId, false, revision, ::openDetachedDraft,
                                    back = { editingMoment = null }
                                )) return@page
                            androidx.compose.runtime.SideEffect {
                                if (openedRevision == null) openedRevision = revision
                            }
                            val links = rememberPeopleChanges(drafts,"moment/"+thoughtId)
                            val prefix = if (existing.isFood) "food/" else "thought/"
                            RecordEditor(
                                commentFocus=commentFocus,
                                addedPeople = links.added, removedPeople = links.removed,
                                companions = { text -> RecordPeople(prefix+thoughtId,links,!busy,currentText=text.takeUnless { existing.isFood }) },
                                recordKey = thoughtId,
                                editorBase = openedRevision ?: revision,
                                isDiary = false,
                                existingText = existing.text,
                                existingPhotos = existing.photos,
                                date = thoughtTime(existing).toLocalDate(),
                                maps = maps, entries = entries, thought = existing, foodHistory = food, moments = thoughts,
                                photos = photos,
                                busy = busy,
                                onBack = { if(!isFoodDraft(thoughtId)) editingMoment=null else thoughtRoute = null },
                                onSave = { text, sources, point, time, details, foodDetails, mood, _ ->
                                    val key = "moment/" + thoughtId
                                    val old = opened ?: existing.copy(id = UUID.randomUUID().toString())
                                    val people = links.forCommit()
                                    changeRecord(key, saveFailed, chatTarget = if (old.isFood) null else key, cleanup = {
                                        sources.forEach(photos::releasePickerAccess)
                                        database.releasePast(photos, old.photos - sources.toSet())
                                    }) { _, submission ->
                                        if (openedRevision != revision) throw RecordChanged()
                                        val label = placeNames.recordName(point)
                                        photos.save(sources, old.photos, includeCapture = true, retainForHistory = true) { refs ->
                                            val crops = photos.cropKeys(old.photos, sources, refs, details.cropOrigins)
                                            val next = old.copy(
                                                text = text, photos = refs, foodDetails = foodDetails, mood = mood,
                                                dialogue = details.dialogue,
                                                createdAt = time?.toInstant()?.toEpochMilli() ?: old.createdAt,
                                                zoneId = time?.zone?.id ?: old.zoneId,
                                                latitude = point?.lat, longitude = point?.lon, placeName = label
                                            )
                                            submission.commitTo(database) {
                                                database.commitMoment(opened, next, crops)
                                                people.applyTo(database.personal(), prefix + old.id)
                                                database.commitChatHints(prefix + old.id, details.dialogue, details.links)
                                            }
                                        }
                                        if (opened == null) {
                                            val day = (time ?: thoughtTime(old)).toLocalDate().toEpochDay()
                                            SavedRoute(day, RecordArrival("Food/" + old.id, day))
                                        } else SavedRoute()
                                    }
                                },
                                onDelete = opened?.let { saved ->
                                    {
                                        val key = "moment/" + thoughtId
                                        removeRecord(key) { stamp ->
                                            if (openedRevision != revision) throw RecordChanged()
                                            database.trashEdited(saved, stamp)
                                        }
                                    }
                                },
                            )
                        } else if (thoughtsLoaded != null && foodLoaded != null && !busy) {
                            UnavailableRecord(database, photos, thoughtId, false, ::openDetachedDraft) { thoughtRoute = null }
                        } else BackHandler { if (!busy) thoughtRoute = null }
                    }
                    readingId != null -> {
                        val id = checkNotNull(readingId)
                        val entry = entries.find { it.id == id }
                        if (entry != null) DiaryReader(entry, photos, checkNotNull(readerScroll), readingFocus, pendingJump, { pendingJump=false }, {
                            val last=trail.lastOrNull()
                            trail=ArrayList(trail.dropLast(1))
                            if(last!=null && entries.any {it.id==last})openDiary(last) else readingId=null
                        }, { diaryRoute = entry.id },entries,turn={openDiary(it)}) { target ->
                            trail=if(target==trail.lastOrNull()) ArrayList(trail.dropLast(1)) else ArrayList((trail+entry.id).takeLast(32))
                            openDiary(target)
                        }
                        else if (diariesLoaded != null && !busy) {
                            UnavailableRecord(database, photos, id, true, ::openDetachedDraft) { readingId = null }
                        } else BackHandler { if (!busy) readingId = null }
                    }
                    packages -> PackageScreen(maps, onBack = { packages = false }, onView = {
                        mapTarget = it
                        tab = JournalTab.Map
                        packages = false
                    })
                    tab == JournalTab.Map -> DiaryMapScreen(maps, entries, thoughts, food, photos, mapTarget, { mapTarget = null }, { packages = true }) {
                        if (it.kind == MapKind.Diary) openDiary(it.id) else thoughtRoute = it.id
                    }
                    tab == JournalTab.Profile -> PersonalScreen(entries, thoughts, food, maps, ::resumeDraft, { id, diary -> if (diary) openDiary(id) else thoughtRoute = id },openSearch,
                        replayGuide={
                            searchDay=null
                            searchRecordKey=null
                            guide=GuideStep.WRITE
                            tab=JournalTab.Diary
                        })
                    showingSearchDay -> {
                        SummaryHeading("当天记录", {
                            searchDay = null
                            searchRecordKey = null
                            screenState.removeState("search-day")
                        }) { WriteHere("在这天记录",LocalDate.ofEpochDay(requireNotNull(previewDay))) }
                        var week by rememberSaveable { mutableStateOf(true) }
                        val days = rememberCalendarRecords(entries, thoughts, food)
                        DiaryCalendar(days, photos, requireNotNull(previewDay), { epoch ->
                            searchRecordKey = null
                            searchDay = epoch
                        }, { record ->
                            openSearch(record.id,record.kind==RecordKind.Diary,(record as? CalendarRecord.Later)?.focus())
                        }, week, { week = it }, searchRecordKey,createOnDay=createOnDay,
                            onExcerpt={ id,focus -> openSearch(id,true,focus) })
                    }
                    else -> DiaryScreen(entries, photos, thoughts, food, openSearch, viewSearchDay,
                        previewHistoryDay = { day -> searchRecordKey = null; searchDay = day.toEpochDay() },
                        guide=guide,changeGuide={guide=it},
                        resumeDraft = ::resumeDraft,
                        selectedDay=calendarDay ?: today.toEpochDay(),
                        onSelect={ calendarDay=it; manuallySelected=true },
                        onBrowse={ calendarDay=it.takeUnless { d->d==today.toEpochDay() }; manuallySelected=calendarDay!=null },
                        explicitDay=manuallySelected,
                        onCreate=createOnDay,onEdit={openDiary(it.id)},onMoment={thoughtRoute=it.id})
                }
            }
            androidx.compose.runtime.CompositionLocalProvider(
                LocalProfileReturn provides profileReturn.takeIf { activeTab == JournalTab.Profile && !visiting &&
                    diaryId == null && thoughtId == null && readingId == null && !packages },
                LocalShortcuts provides shortcuts,
                LocalMedals provides medals,
                LocalOpenPhotoSource provides { id,diary,ref ->
                    val target=if(diary)entries.find { it.id==id }?.bookmarkTarget("照片","",ref)
                        else SearchFocus(0,0,"",bookmark=true,ref=ref)
                    if(visiting) {
                        endVisit()
                        if(diary)thoughtRoute=null
                    }
                    openSearch(id,diary,target)
                },
                LocalSlip provides slip,
                LocalArrival provides arrival?.takeIf { !showingSearchDay && diarySave==null && !closingSlip && activeTab==JournalTab.Diary }
            ) {
                val profile=profileTarget
                val pin=pinTarget
                fun openVisited(id:String,isDiary:Boolean) {
                    endVisit()
                    if(isDiary)thoughtRoute=null
                    openSearch(id,isDiary,null)
                }
                val showVisit = visiting && diaryId==null && !isFoodDraft(thoughtId.orEmpty()) && !packages
                if(showVisit) {
                    BackHandler { endVisit() }
                    if(profile!=null) PersonalSection("人物",entries,allMoments,::openVisited,profile,::endVisit)
                    else if(pin!=null) {
                        SummaryHeading("记录地点",::endVisit)
                        DiaryMapScreen(maps,entries,thoughts,food,photos,"record:"+pin,{},{endVisit();readingId=null;thoughtRoute=null;packages=true}){
                            openVisited(it.id,it.kind==MapKind.Diary)
                        }
                    }
                }
                if (diaryId == null && thoughtId != null && !isFoodDraft(thoughtId)) {
                    val available = remember(thoughtId, allMoments) { allMoments.any { it.id == thoughtId } }
                    RecordInputScope("moment/$thoughtId", available, showVisit, page)
                } else if (diaryId == null && thoughtId == null && readingId != null) {
                    val id = checkNotNull(readingId)
                    val available = remember(id, entries) { entries.any { it.id == id } }
                    RecordInputScope("diary/$id", available, showVisit, page)
                } else if (!showVisit) {
                    if (diaryId == null && thoughtId == null && !packages)
                        screenState.SaveableStateProvider(if (showingSearchDay) "search-day" else activeTab.name, page)
                    else page()
                }
                if (writingThought && remember(quickKey) { drafts.isDamaged(quickKey) }) {
                    UnreadableDraft {
                        pendingLocationTime = null
                        writingThought = false
                    }
                } else if (writingThought) {
                    val links = rememberPeopleChanges(drafts,quickKey)
                    QuickThoughtComposer(maps, entries, photos, busy, momentStart?.let(ZonedDateTime::parse),
                        draftNumber, pendingLocationTime, { pendingLocationTime=it.toString() },
                        { stamp, point, automatic, text, mood, refs, chat -> pendingLocationTime=null; saveThought(stamp,point,automatic,text,mood,refs,links,chat) },
                        { if(!busy) writingThought=false },quickKey,links,thoughts,quickFeedback)
                }
            }
        }
    }
    if(closingSlip) {
        if(slip!=null && !editingFood) SlipExit(slip){closingSlip=false}
        else LaunchedEffect(Unit){closingSlip=false;slip?.layer?.alpha=1f}
    }
    diarySave?.let { moment ->
        androidx.compose.runtime.key(moment) {
            DiarySaveOverlay(moment) { if (writes.overlay === moment) writes.overlay = null }
        }
    }
    }
}
