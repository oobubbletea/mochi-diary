package com.localdiary.android

import android.content.SharedPreferences
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.localdiary.android.data.DrinkSugar
import com.localdiary.android.data.DrinkTemperature
import com.localdiary.android.data.FoodKind
import com.localdiary.android.data.LocalPhotos
import com.localdiary.android.data.Thought
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

internal fun SharedPreferences.draftSnapshots() = callbackFlow {
    val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> trySend(Unit) }
    registerOnSharedPreferenceChangeListener(listener)
    trySend(Unit)
    awaitClose { unregisterOnSharedPreferenceChangeListener(listener) }
}.conflate().map { all }.flowOn(Dispatchers.IO)

internal data class DraftSummary(val key: String, val day: LocalDate?, val kind: RecordKind,
    val preview: String, val updated: Long, val detail: String = "", val coverRef: String? = null,
    val foodKind: FoodKind? = null, val inheritedPlace: String? = null)

private fun String.draftExcerpt(limit: Int, from: Int = 0): String {
    val start = if (from > 0 && this[from].isLowSurrogate()) from - 1 else from
    val end = (start + limit).coerceAtMost(length)
    val stop = if (end < length && this[end].isLowSurrogate()) end - 1 else end
    return substring(start, stop)
}

// Only resolve local attachments. Never reopen a picker URI just to show a draft.
private fun JSONObject.coverRef(): String? {
    val files = optJSONArray("photos") ?: return null
    return (0 until files.length()).asSequence().map { files.optString(it) }
        .firstOrNull { it.removePrefix("draft:").isOriginalAttachment() }
}

// Switching to a meal hides drink fields without erasing them. Older drafts can
// lack a kind, so prefer the original record before inferring from drink text.
private fun JSONObject.draftFoodKind(original: FoodKind?): FoodKind? =
    optString("kind").takeIf { it.isNotEmpty() }?.let(FoodKind::valueOf) ?: original
        ?: FoodKind.Drink.takeIf { optString("drink").isNotBlank() || optString("nextOrder").isNotBlank() }

private fun JSONObject.drinkOptions(): List<String> = listOfNotNull(
    DrinkTemperature.parse(optString("drinkTemperature"))?.label,
    DrinkSugar.parse(optString("drinkSugar"))?.label
)

// Mirror the editor's source choice without opening attachments or requesting
// location. An explicit clear, a selected photo or a new photo can change it.
private fun JSONObject.inheritedPlace(original: Thought?): String? {
    if (original == null || original.placeName.isNullOrBlank()) return null
    if (optBoolean("manualPlace") || has("place") || has("sourceIndex")) return null
    val refs = strings("photos")
    if (optString("source") in refs || refs.any { it !in original.photos }) return null
    return original.placeName
}

internal fun draftSummaries(snapshot: Map<String, *>, moments: Map<String, Thought>): List<DraftSummary> {
    return snapshot.keys.map { it.removePrefix("chats/") }.distinct().mapNotNull { key ->
        val pair = readDraftPair(key, snapshot[key], snapshot["chats/$key"]) ?: return@mapNotNull null
        val body = pair.body
        val chat = pair.chat
        val updated = pair.updated
        val moment = if (key.startsWith("moment/")) moments[key.removePrefix("moment/")] else null
        val kind = when {
            isFoodDraft(key.removePrefix("moment/")) || moment?.isFood == true || !body?.optString("kind").isNullOrBlank() -> RecordKind.Food
            isQuickDraft(key) || key.startsWith("moment/") -> RecordKind.Thought
            else -> RecordKind.Diary
        }
        val day = pair.day ?: pair.momentDay ?: moment?.let {
            try { thoughtTime(it).toLocalDate() } catch (_: java.time.DateTimeException) { null }
        }
            ?: updated.takeIf { it > 0 }?.let { Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).toLocalDate() }
        val text = body?.optString("body").orEmpty().diaryPreview().lineSequence().firstOrNull { it.isNotBlank() }?.trim()
        val attachments = body?.optJSONArray("photos")?.length() ?: 0
        val foodKind = if (kind == RecordKind.Food) body?.draftFoodKind(moment?.foodDetails?.foodKind) else null
        val shop = body?.optString("shop").orEmpty().trim()
        val drink = if (foodKind == FoodKind.Drink) body?.optString("drink").orEmpty().trim() else ""
        val preview = text ?: body?.optString("dialogue")?.diaryPreview()?.lineSequence()?.firstOrNull { it.isNotBlank() }
            ?: listOf(body?.optString("title").orEmpty(), drink, shop).firstOrNull { it.isNotBlank() }
            ?: buildList {
                chat?.optJSONObject("items")?.let { items ->
                    val name = items.keys().asSequence().map { items.optJSONObject(it)?.optString("name").orEmpty().trim() }
                        .firstOrNull { it.isNotEmpty() }
                    add(if(name==null) "未插入的对话" else "与${name}的对话")
                }
                if(attachments>0) add("$attachments 个附件")
            }.joinToString(" · ").ifBlank { kind.label + "草稿" }
        val detail = buildList {
            if (kind == RecordKind.Food) {
                addAll(listOf(shop,drink).filter { it.isNotEmpty() && it!=preview })
                if (foodKind == FoodKind.Drink) addAll(body?.drinkOptions().orEmpty())
            }
            if (chat!=null && (text!=null || !body?.optString("title").isNullOrBlank())) add("有待插入的对话")
            if (attachments>0 && !preview.contains("个附件")) add(attachments.toString()+" 个附件")
        }.joinToString(" · ")
        DraftSummary(key, day, kind, preview.draftExcerpt(64), updated, detail.draftExcerpt(80), body?.coverRef(),
            foodKind, body?.inheritedPlace(moment))
    }.sortedWith(compareByDescending<DraftSummary> { it.updated }.thenByDescending { it.day }.thenBy { it.key })
}

private data class DraftField(val text: String, val secondary: Boolean = false)

// Inspect only readable draft fields while the user is searching. No persistent index or second media copy.
internal fun matchingDrafts(drafts: List<DraftSummary>, snapshot: Map<String,*>, query: String): List<DraftSummary> {
    val terms = recordSearchTerms(query)
    if (terms.isEmpty()) return drafts
    return drafts.mapNotNull { draft ->
        val remaining = terms.filterNot { (word, date) ->
            date?.matches(draft.day) == true || draft.kind.label.contains(word, true) ||
                draft.preview.contains(word, true) || draft.detail.contains(word, true)
        }.keys.toMutableSet()
        if (remaining.isEmpty()) return@mapNotNull draft
        val pair = readDraftPair(draft.key, snapshot[draft.key], snapshot["chats/"+draft.key]) ?: return@mapNotNull null
        val body = pair.body
        val items = pair.chat?.optJSONObject("items")
        val fields = sequence {
            if (body!=null) {
                yield(DraftField(body.optString("body").diaryPreview()))
                yield(DraftField(body.optString("place", draft.inheritedPlace.orEmpty()), true))
                for (key in listOf("shop","title")) yield(DraftField(body.optString(key), true))
                when (draft.kind) {
                    RecordKind.Diary -> {
                        yield(DraftField(DiaryWeather.label(body.optString("weather")), true))
                        if (body.has("moods")) yield(DraftField(resolveDiaryMoods(body.strings("moods")).joinToString(" · ") { it.label }, true))
                    }
                    RecordKind.Thought -> {
                        thoughtMood(body.optString("mood"))?.let { yield(DraftField(it.label, true)) }
                        if (body.has("dialogue")) yield(DraftField(body.optString("dialogue").diaryPreview()))
                    }
                    RecordKind.Food -> if (body.draftFoodKind(draft.foodKind) == FoodKind.Drink) {
                        val drink = body.optString("drink")
                        yield(DraftField(drink, true))
                        yield(DraftField(body.optString("nextOrder")))
                        if (drink.isNotBlank() || body.optString("drinkCategory").isNotBlank()) {
                            yield(DraftField(drinkType(drink, body.optString("drinkCategory")).label, true))
                        }
                        for (label in body.drinkOptions()) yield(DraftField(label, true))
                    }
                }
            }
            if (items!=null) for (key in items.keys()) {
                val chat=items.optJSONObject(key) ?: continue
                for (field in listOf("name","scene","input")) yield(DraftField(chat.optString(field), field != "input"))
                for (member in chat.optJSONArray("members").readRoster()) yield(DraftField(member.name, true))
                val lines=chat.optJSONArray("lines") ?: continue
                for(i in 0 until lines.length()) yield(DraftField(lines.optJSONArray(i)?.optString(1).orEmpty()))
            }
        }
        // Centre the snippet on a term not already visible in the summary. In a long
        // diary the date or an earlier word may also occur far before the actual hit.
        var preview = draft.preview
        val details = mutableListOf<String>()
        for ((field, secondary) in fields) {
            var at = Int.MAX_VALUE
            remaining.removeAll { word ->
                val index = field.indexOf(word, ignoreCase = true)
                if (index >= 0) at = minOf(at, index)
                index >= 0
            }
            if (at == Int.MAX_VALUE) continue
            val offset = (at - 12).coerceAtLeast(0)
            val snippet = (if (offset > 0) "…" else "") + field.draftExcerpt(80, offset).replace('\n',' ')
            if (secondary) details += snippet else preview = snippet
            if (remaining.isEmpty()) return@mapNotNull draft.copy(preview = preview,
                detail = (details + draft.detail).filter(String::isNotBlank).distinct().joinToString(" · ").draftExcerpt(80))
        }
        null
    }
}

@Composable
internal fun ArchiveHeading(title: String, back: () -> Unit, hint: String, available: Boolean): String {
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    fun cancel() { query=""; searching=false }
    androidx.activity.compose.BackHandler(enabled = searching) { cancel() }
    SummaryHeading(title, { if(searching) cancel() else back() }) {
        if (available || searching) RaisedIconAction({ if(searching) cancel() else searching=true }) {
            JournalIcon(if(searching) JournalIcons.Close else JournalIcons.Search,
                if(searching) "关闭搜索" else "搜索"+title, Modifier.size(20.dp))
        }
    }
    if (searching) JournalSearch(query, { query=it }, hint, 16.dp)
    return query.trim()
}

@Composable
internal fun rememberDraftSummaries(thoughts: List<Thought>, food: List<Thought>): List<DraftSummary> {
    val app = LocalContext.current.applicationContext as DiaryApplication
    val summaries = remember(app, thoughts, food) {
        val moments = (thoughts + food).associateBy { it.id }
        app.photos.draftPreferences.draftSnapshots().map { draftSummaries(it, moments) }.flowOn(Dispatchers.Default)
    }
    return summaries.collectAsState(initial = emptyList()).value.filterNot { app.drafts.isEditing(it.key) }
}

// A widget, shared photo or second window can outlive the chooser's list.
// Only refresh the offered keys. A new unrelated draft should never replace
// a row under the user's finger.
@Composable
internal fun liveDraftChoices(options: List<DraftSummary>, sameDay: Boolean = true): List<DraftSummary> {
    val app = LocalContext.current.applicationContext as DiaryApplication
    val stream = remember(options, sameDay) {
        val offered = options.associateBy { it.key }
        app.photos.draftPreferences.draftSnapshots().map { data ->
            draftSummaries(data.filterKeys { it.removePrefix("chats/") in offered }, emptyMap()).filter { row ->
                val previous = offered[row.key]
                previous != null && row.kind == previous.kind && (!sameDay || row.day == previous.day)
            }
        }.flowOn(Dispatchers.Default)
    }
    val current by stream.collectAsState(initial = options)
    return current.filterNot { app.drafts.isEditing(it.key) }
}

internal fun DiaryDrafts.canResume(row: DraftSummary): Boolean {
    if (isEditing(row.key)) return false
    val pair = readPair(row.key) ?: return false
    return (pair.body != null || pair.chat != null) && row.updated == pair.updated
}

@Composable
private fun DraftCover(photos: LocalPhotos, ref: String, modifier: Modifier = Modifier) {
    key(ref) {
        PhotoThumbnail(photos, ref, modifier.size(40.dp).clip(RoundedCornerShape(10.dp)), maxSide = 160)
    }
}

private fun DraftSummary.leadingPhoto(photos: LocalPhotos): (@Composable () -> Unit)? {
    val ref = coverRef ?: return null
    return { DraftCover(photos, ref) }
}

@Composable
internal fun DiaryDraftChoice(options:List<DraftSummary>,close:()->Unit,another:()->Unit,resume:(String)->Unit) {
    DiaryDraftChoice(options, close, another, offeredDay = null, resume = resume)
}

@Composable
internal fun DiaryDraftChoice(options: List<DraftSummary>, close: () -> Unit, another: () -> Unit,
    offeredDay: Long?, fixedDay: Boolean = false, resume: (String) -> Unit) {
    val app = LocalContext.current.applicationContext as DiaryApplication
    val store = app.drafts
    val dates = currentJournalDates(app.diaryCutoff())
    // The calendar pins both actions to the selected date. The widget only
    // pins the existing drafts, and starts a new diary using the live cutoff.
    val offered = offeredDay?.let(LocalDate::ofEpochDay)
    val otherDay = offered?.takeUnless { it == dates.today }?.compactDate(dates.today)
    val title = if (otherDay == null) "选择当天的草稿" else "${otherDay}的草稿"
    val fresh = if (!fixedDay && offered != null && offered != dates.diaryDay)
        "另写一篇 · " + dates.diaryDay.compactDate(dates.today) else "另写一篇"
    JournalFormSheet(title, close, actions = {}) {
        LazyColumn(verticalArrangement=Arrangement.spacedBy(10.dp)) {
            item { JournalChoiceRow(fresh,icon=JournalIcons.ComposeNew,onClick=another) }
            items(options,key={it.key}) { draft ->
                val lastEdit = draft.updated.takeIf { it>0 }?.let {
                    val stamp=Instant.ofEpochMilli(it).atZone(dates.zone)
                    val time=stamp.format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"))
                    if(stamp.toLocalDate()==dates.today) time else stamp.toLocalDate().compactDate(dates.today)+" "+time
                }
                JournalChoiceRow(draft.preview, lastEdit?.let{"上次编辑 · $it"}, JournalIcons.Pencil,
                    leading = draft.leadingPhoto(app.photos)) { if (store.canResume(draft)) resume(draft.key) }
            }
        }
    }
}

// A calendar choice pins the date. Keep the time of the original tap too, so
// 23:59 on the chosen date cannot become 00:01 at the start of that same day.
internal data class CalendarMomentChoice(val kind: RecordKind, val stamp: ZonedDateTime) : java.io.Serializable {
    fun freshTime(now: ZonedDateTime) = stamp.takeUnless {
        it.toLocalDate() == now.toLocalDate() && it.zone == now.zone
    }
}

@Composable
internal fun CalendarMomentDraftChoice(choice: CalendarMomentChoice, close: () -> Unit,
    pick: (String, ZonedDateTime?) -> Unit) {
    val app = LocalContext.current.applicationContext as DiaryApplication
    val clock = journalClock()
    val day = choice.stamp.toLocalDate()
    val options = remember(choice) { app.drafts.unfinished(choice.kind,day) }
    MomentDraftChoice(choice.kind, liveDraftChoices(options), close, day, fixedDay = true) { key ->
        val resume = options.any { it.key == key }
        pick(key, if (resume) null else choice.freshTime(clock.now()))
    }
}

@Composable
internal fun MomentDraftChoice(kind:RecordKind, drafts:List<DraftSummary>, close:()->Unit, pick:(String)->Unit) =
    MomentDraftChoice(kind,drafts,close,offeredDay=null,pick=pick)

@Composable
internal fun MomentDraftChoice(kind:RecordKind, drafts:List<DraftSummary>, close:()->Unit,
    offeredDay:LocalDate?, fixedDay:Boolean=false, pick:(String)->Unit) {
    val app = LocalContext.current.applicationContext as DiaryApplication
    val store = app.drafts
    val diary = kind == RecordKind.Diary
    val icon = when (kind) {
        RecordKind.Diary -> JournalIcons.Diary
        RecordKind.Food -> JournalIcons.Cup
        RecordKind.Thought -> JournalIcons.Thoughts
    }
    val today = currentJournalDay()
    val otherDay = offeredDay?.takeUnless { it == today }
    val heading = when {
        diary -> "照片放到哪里"
        fixedDay && otherDay != null -> otherDay.compactDate(today) + " · " + kind.label
        else -> "继续写"+kind.label+"？"
    }
    val fresh = when {
        diary -> "另写一篇"
        !fixedDay && otherDay != null -> "另记一条 · " + today.compactDate(today)
        else -> "另记一条"
    }
    JournalFormSheet(heading,close,actions={}) {
        LazyColumn(verticalArrangement=Arrangement.spacedBy(10.dp)) {
            item { JournalChoiceRow(fresh,icon=JournalIcons.ComposeNew){pick(newShareKey(kind))} }
            items(drafts,key={it.key}) { draft ->
                val title = if (diary) "加入照片托盘" else "接着写"
                val day = draft.day?.takeUnless { fixedDay && it == otherDay }
                val summary = if (kind == RecordKind.Food && draft.detail.isNotBlank())
                    draft.preview + " · " + draft.detail else draft.preview
                JournalChoiceRow(title + day?.let{" · "+it.compactDate(today)}.orEmpty(), summary, icon,
                    leading = draft.leadingPhoto(app.photos)) {
                    if (store.canResume(draft)) pick(draft.key)
                }
            }
        }
    }
}

@Composable
internal fun DraftShortcut(drafts: List<DraftSummary>, openBox: () -> Unit, resume: (DraftSummary) -> Unit) {
    val first = drafts.first()
    Row(Modifier.fillMaxWidth().padding(bottom = 8.dp).background(CardPaper, RoundedCornerShape(16.dp))
        .padding(end = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) {
            val date = first.day?.let { " · " + it.compactDate() }.orEmpty()
            SettingRow("继续上次" + date, first.preview, symbol=JournalIcons.Pencil) { resume(first) }
        }
        IconButton(openBox) { JournalIcon(JournalIcons.Folder, "草稿箱", Modifier.size(20.dp)) }
    }
}

// Keep the exact pair the user confirmed in memory only. A later edit may
// have the same title, preview and even the same millisecond timestamp.
internal class DraftRemoval(val key: String, private val expected: Pair<String?, String?>) {
    fun claim(store: DiaryDrafts): Boolean =
        !store.isEditing(key) && !store.isDamaged(key) && store.rawDraft(key) == expected && store.beginWrite(key)
}

internal data class DraftIssues(val damaged: Int, val missing: Map<String, Int>)

internal fun draftIssues(photos: com.localdiary.android.data.LocalPhotos, snapshot: Map<String, *>, visible: Set<String>): DraftIssues {
    var damaged = 0
    val missing = mutableMapOf<String, Int>()
    for (key in snapshot.keys.map { it.removePrefix("chats/") }.distinct()) {
        val pair = readDraftPair(key, snapshot[key], snapshot["chats/$key"])
        if (pair == null) {
            damaged++
        } else if (key in visible && pair.body != null) {
            val count = missingDraftCount(photos, pair.body)
            if (count > 0) missing[key] = count
        }
    }
    return DraftIssues(damaged, missing)
}

@Composable
internal fun DraftBox(drafts: List<DraftSummary>, back: () -> Unit, resume: (DraftSummary) -> Unit,
                      missingFirst: Boolean = false) {
    val app = LocalContext.current.applicationContext as DiaryApplication
    val scope = rememberCoroutineScope()
    var deleting by remember { mutableStateOf<DraftRemoval?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    if (drafts.isNotEmpty()) FeatureTip(Tip.Drafts)
    val query = ArchiveHeading("草稿箱", { if(!busy) back() }, "搜索草稿、对话或地点", drafts.isNotEmpty())
    val words = remember(query) { recordSearchWords(query).distinct() }
    var missingOnly by rememberSaveable { mutableStateOf(missingFirst) }
    val issues by produceState<DraftIssues?>(null, app, drafts) {
        val keys = drafts.mapTo(hashSetOf()) { it.key }
        app.photos.draftPreferences.draftSnapshots().collectLatest { snapshot ->
            value = withContext(Dispatchers.IO) { draftIssues(app.photos, snapshot, keys) }
        }
    }
    val damaged = issues?.damaged ?: 0
    val missing = remember(issues, drafts) {
        val keys = drafts.mapTo(hashSetOf()) { it.key }
        issues?.missing.orEmpty().filterKeys { it in keys }
    }
    val filtered = missingOnly && missing.isNotEmpty()
    val matches = if(query.isEmpty()) drafts else {
        val hits by key(query, drafts) { produceState<List<DraftSummary>?>(null) {
            value = withContext(Dispatchers.IO) { matchingDrafts(drafts, app.photos.draftPreferences.all, query) }
        } }
        hits ?: return
    }
    val visible = if(filtered) matches.filter { it.key in missing } else matches
    if (missingOnly && issues == null) {
        LinearProgressIndicator(Modifier.fillMaxWidth(),color=Ink,trackColor=Paper)
        return
    }
    if (missing.isNotEmpty()) Box(Modifier.padding(horizontal=16.dp,vertical=6.dp)) {
        JournalSegments(listOf(false,true),filtered,{ if(it) "附件缺失 · ${missing.size}" else "全部 · ${drafts.size}" }) {
            missingOnly = it
        }
    }
    val listState = key(filtered, query) { rememberLazyListState() }
    LazyColumn(state=listState, contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (damaged > 0 && query.isEmpty()) item {
            QuietText("有 $damaged 份草稿暂时无法读取，原内容已保留。")
        }
        if (drafts.isEmpty() && damaged == 0) item { JournalEmptyState("草稿箱是空的","",JournalIcons.Pencil) }
        if(visible.isEmpty() && drafts.isNotEmpty()) item { JournalEmptyState("没找到这份草稿","",JournalIcons.Search) }
        if(drafts.isNotEmpty() && query.isEmpty() && !filtered)item {
            Surface(shape=personalCard,color=CardPaper) {
                PaperScene(Stationery.Dusk,"写到一半的故事","${drafts.size} 份草稿  ·  最近修改在前")
            }
        }
        items(visible, key = { it.key }) { draft ->
            Surface(shape=personalCard,color=CardPaper) {
                Row(Modifier.fillMaxWidth().padding(end=6.dp),verticalAlignment=Alignment.CenterVertically) {
                    Row(Modifier.weight(1f).clickable(enabled=!busy) {resume(draft)}.padding(start=16.dp,end=6.dp,top=14.dp,bottom=14.dp),
                        verticalAlignment=Alignment.CenterVertically, horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                      draft.coverRef?.let { DraftCover(app.photos, it) }
                      Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                            JournalIcon(when(draft.kind){
                                RecordKind.Diary->JournalIcons.Diary
                                RecordKind.Food->JournalIcons.Cup
                                RecordKind.Thought->JournalIcons.Thoughts
                            },null,Modifier.size(16.dp),tint=SecondaryInk)
                            Text(listOfNotNull(draft.kind.label,draft.day?.compactDate()).joinToString(" · "),
                                color=SecondaryInk,style=MaterialTheme.typography.labelMedium)
                        }
                        Text(highlightMatches(draft.preview,words),style=MaterialTheme.typography.bodyLarge,maxLines=2,overflow=TextOverflow.Ellipsis,
                            fontFamily=if(draft.kind==RecordKind.Food)null else journalSerif)
                        if(draft.detail.isNotBlank())Text(highlightMatches(draft.detail,words),
                            style=MaterialTheme.typography.bodySmall,color=SecondaryInk,maxLines=1,overflow=TextOverflow.Ellipsis)
                        missing[draft.key]?.let { count ->
                            Text("$count 个附件无法读取", style=MaterialTheme.typography.bodySmall,
                                color=androidx.compose.ui.graphics.Color(0xff895939))
                        }
                      }
                    }
                    IconButton({
                        if (app.drafts.canResume(draft))
                            deleting = DraftRemoval(draft.key, app.drafts.rawDraft(draft.key))
                    }, enabled = !busy) {
                        JournalIcon(JournalIcons.Trash,"删除草稿",Modifier.size(18.dp),tint=SecondaryInk)
                    }
                }
            }
        }
    }
    deleting?.let { removal ->
        val key = removal.key
        JournalPrompt(onDismissRequest = { if (!busy) deleting = null }, canDismiss = !busy,
            title = { Text("删除这份草稿？") },
            text = {
                Column(verticalArrangement=Arrangement.spacedBy(10.dp)) {
                    drafts.find { it.key==key }?.let { draft ->
                        Surface(shape=journalFieldShape,color=Paper) {
                            Column(Modifier.fillMaxWidth().padding(14.dp),verticalArrangement=Arrangement.spacedBy(5.dp)) {
                                QuietText(listOfNotNull(draft.kind.label,draft.day?.compactDate()).joinToString(" · "))
                                Text(draft.preview,maxLines=2,overflow=TextOverflow.Ellipsis)
                            }
                        }
                    }
                    Text("草稿和它独有的附件会永久删除，无法从最近删除恢复。")
                }
            },
            confirmButton = { TextButton(enabled = !busy, onClick = {
                if (busy) return@TextButton
                scope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
                    if (!removal.claim(app.drafts)) {
                        deleting = null
                        android.widget.Toast.makeText(app, "草稿已变动，未删除", android.widget.Toast.LENGTH_SHORT).show()
                        return@launch
                    }
                    busy = true
                    try {
                        withContext(Dispatchers.IO + kotlinx.coroutines.NonCancellable) {
                            val draft = app.drafts.read(key)
                            val originals = draft?.optJSONArray("photos")?.let {
                                draft.strings("photos").filter { it.isOriginalAttachment() }
                            }.orEmpty()
                            app.drafts.clear(key)
                            app.database.releasePast(app.photos, originals)
                        }
                        deleting = null
                    }
                    catch (_: IllegalStateException) { error = true; deleting = null }
                    finally {
                        app.drafts.endWrite(key)
                        busy = false
                    }
                }
            }) { Text("删除草稿") } },
            dismissButton = { TextButton({ deleting = null }, enabled = !busy) { Text("取消") } })
    }
    if (error) JournalPrompt(onDismissRequest = { error = false }, title = { Text("草稿删除失败") },
        confirmButton = { TextButton({ error = false }) { Text("知道了") } })
}

internal fun missingDraftCount(photos: com.localdiary.android.data.LocalPhotos, draft: JSONObject): Int {
    val refs = draft.optJSONArray("photos") ?: return 0
    return (0 until refs.length()).map { refs.optString(it) }.distinct().count { photos.draftAttachmentMissing(it) }
}
