package com.localdiary.android
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.rotate
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.localdiary.android.data.DiaryEntry
import com.localdiary.android.data.Thought
import java.time.LocalDate
import java.time.format.DateTimeFormatter

@Composable
internal fun RecordSearch(entries:List<DiaryEntry>, thoughts:List<Thought>, food:List<Thought>,
    initial: RecordKind?, viewDay:(PersonRecord)->Unit, open:(String,Boolean,SearchFocus?)->Unit) {
    var category by rememberSaveable { mutableStateOf(initial) }
    var query by rememberSaveable { mutableStateOf("") }
    var firstVisit by rememberSaveable { mutableStateOf(true) }
    var filters by rememberSaveable { mutableStateOf(SearchFilters()) }
    val today = currentJournalDay()
    val applied = filters.asOf(today)
    var show by rememberSaveable {mutableStateOf(false)}
    val focus=androidx.compose.ui.platform.LocalFocusManager.current
    val context=androidx.compose.ui.platform.LocalContext.current
    val memory=remember { SearchMemory(context) }
    var recent by remember { mutableStateOf(memory.read()) }
    var showRecent by rememberSaveable { mutableStateOf(false) }
    fun leaveInput() {
        firstVisit=false
        focus.clearFocus()
    }
    fun commitSearch() {
        leaveInput()
        if(query.isNotBlank() || filters.active) recent=memory.save(recent,RecentSearch(query.trim(),category,filters.asOf(today)))
    }
    if(showRecent) RecentSearchSheet(recent,{showRecent=false},{ recent=memory.replace(it) }) {
        category=it.category;query=it.query;filters=it.filters
        showRecent=false
        commitSearch()
    }
    Row(Modifier.fillMaxWidth().padding(horizontal=18.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
        Box(Modifier.weight(1f)){JournalSearch(query, { query=it }, category?.let { "搜索"+it.label } ?: "搜索所有记录",0.dp,autoFocus=firstVisit,onSearch=::commitSearch)}
        if(recent.isNotEmpty()) RaisedIconAction({ leaveInput();showRecent=true }) {
            JournalIcon(JournalIcons.Clock,"最近搜索",Modifier.size(20.dp))
        }
        RaisedIconAction({leaveInput();show=true},
            surface=if(filters.active)DateWash else CardPaper,tint=if(filters.active)DateAccent else Ink){
            JournalIcon(JournalIcons.Filter,"筛选记录",Modifier.size(20.dp))
        }
    }
    if (!show) FeatureTip(Tip.Search)
    if(show)FilterSheet(applied,{show=false},{filters=it;show=false;commitSearch()},category)
    JournalSegments(listOf(null)+RecordKind.entries, category, { it?.label ?: "全部" },
        Modifier.padding(horizontal=18.dp,vertical=8.dp)) { next ->
        category=next
        filters=filters.forCategory(next)
        leaveInput()
    }
    if (applied.active) ActiveFilters(applied, category) { filters=it }
    AllRecordResults(entries,thoughts,food,query,{ commitSearch(); viewDay(it) },category,applied,onFlip={commitSearch()}) { id,diary,hit ->
        commitSearch()
        open(id,diary,hit)
    }
}

@Composable
private fun ActiveFilters(filters: SearchFilters, category: RecordKind?, update: (SearchFilters) -> Unit) {
    val from=filters.from?.let(LocalDate::ofEpochDay)
    val to=filters.to?.let(LocalDate::ofEpochDay)
    Row(Modifier.fillMaxWidth().padding(start=18.dp,end=8.dp),verticalAlignment=Alignment.CenterVertically) {
        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(7.dp)) {
            if (from!=null || to!=null) {
                val range=when {
                    from==null -> "至 "+to!!.compactDate()
                    to==null -> "从 "+from.compactDate()
                    from==to -> from.compactDate()
                    else -> from.compactDate()+" – "+to.compactDate()
                }
                RemovableFilter(filters.period?.label ?: range) { update(filters.copy(from=null,to=null,period=null)) }
            }
            for (id in listOfNotNull(filters.sky,filters.feel)) {
                RemovableFilter(DiaryWeather.label(id),{ DiaryWeatherIcons(id) }) {
                    update(if (id==filters.sky) filters.copy(sky=null) else filters.copy(feel=null))
                }
            }
            for (type in filters.required) RemovableFilter(type.label) { update(filters.copy(required=filters.required-type)) }
            if(filters.photoBacks)RemovableFilter("照片背面", { JournalIcon(JournalIcons.Envelope,null,Modifier.size(17.dp)) }) {
                update(filters.copy(photoBacks=false))
            }
            for ((source,choices) in filterMoodGroups(category)) for (mood in choices) {
                val key=MoodFilter(source,mood.id)
                if(key in filters.moods) RemovableFilter(mood.label, {
                    if(source==RecordKind.Diary) DiaryFace(mood,Modifier.size(23.dp))
                    else ThoughtSticker(mood,Modifier.size(23.dp),null)
                }) { update(filters.copy(moods=filters.moods-key)) }
            }
        }
        TextButton({update(SearchFilters())}) { Text("清除") }
    }
}

@Composable private fun RemovableFilter(label:String, art:(@Composable ()->Unit)?=null, remove:()->Unit) {
    Row(Modifier.clip(CircleShape).background(CardPaper).clickable(role=Role.Button,onClickLabel="移除"+label,onClick=remove)
        .heightIn(min=38.dp).padding(horizontal=12.dp),verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.spacedBy(5.dp)) {
        art?.invoke()
        Text(label,style=MaterialTheme.typography.labelMedium)
        JournalIcon(JournalIcons.Close,null,Modifier.size(13.dp),tint=SecondaryInk)
    }
}

internal fun highlightMatches(text: String, words: List<String>) = androidx.compose.ui.text.buildAnnotatedString {
    append(text)
    for (word in words.filter(String::isNotBlank)) {
        var start = text.indexOf(word, ignoreCase = true)
        while (start >= 0) {
            addStyle(androidx.compose.ui.text.SpanStyle(fontWeight = androidx.compose.ui.text.font.FontWeight.Bold), start, start + word.length)
            start = text.indexOf(word, start + word.length, ignoreCase = true)
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
// A rolling period is the user's selection. Resolving its dates again at
// midnight refreshes the hits without discarding the open topic picker.
internal fun RecentSearch.batchOwner(): String = with(identity()) {
    "search/$category/$filters/" + versionOf(query)
}

private class SearchPosition(val scroll: LazyListState, var pendingKey: String? = null)

@Composable
private fun rememberSearchPosition(): SearchPosition {
    val scroll = rememberLazyListState()
    // Keep the usual index and offset as a fallback. Only add the key of the
    // actual first row, which can differ from the pinned day heading.
    return rememberSaveable(saver = Saver<SearchPosition, String>(
        save = { position ->
            position.pendingKey ?: (scroll.layoutInfo.visibleItemsInfo
                .firstOrNull { it.index == scroll.firstVisibleItemIndex }?.key as? String)
        },
        restore = { SearchPosition(scroll, it) }
    )) { SearchPosition(scroll) }
}

private fun Map<LocalDate, List<RecordHit>>.indexOfSearchKey(key: String): Int {
    var index = 0
    for ((day, hits) in this) {
        if (key == "day/$day") return index
        index++ // Every date contributes a sticky heading to the list.
        val row = hits.indexOfFirst { it.resultKey == key }
        if (row >= 0) return index + row
        index += hits.size
    }
    return -1
}

@Composable
internal fun AllRecordResults(entries: List<DiaryEntry>, thoughts: List<Thought>, food: List<Thought>,
    query: String, viewDay: (PersonRecord) -> Unit, category:RecordKind?=null, filters:SearchFilters=SearchFilters(),
    onFlip:()->Unit={},open: (String, Boolean, SearchFocus?) -> Unit) {
    val app = androidx.compose.ui.platform.LocalContext.current.applicationContext as DiaryApplication
    val db=LocalAnnualDatabase.current ?: app.database
    val dao = db.personal()
    val people by remember(dao) { dao.people() }.collectAsState(initial = null)
    val index by key(entries, thoughts, food, people) { produceState<RecordSearchIndex?>(null) {
        val known = people ?: return@produceState
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { RecordSearchIndex(entries, thoughts, food, known) }
    } }
    var readingBack by rememberSaveable {mutableStateOf<String?>(null)}
    var readingBackOwner by rememberSaveable {mutableStateOf<String?>(null)}
    readingBack?.let { ref ->
        PhotoViewer(app.photos,ref,startOnBack=true,sourceKey=readingBackOwner) {
            readingBack=null
            readingBackOwner=null
        }
    }
    val notes by remember(db) {db.keepsakes().postcardNotes()}.collectAsState(initial=null)
    val results by key(index, query, category,filters,notes) { produceState<Map<LocalDate, List<RecordHit>>?>(null) {
        val current = index ?: return@produceState
        val backs = notes ?: return@produceState
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { current.searchIncludingBacks(query,filters,app.photos,category,backs).groupBy { it.record.date } }
    } }
    val search = remember(query,category,filters) { RecentSearch(query,category,filters).identity() }
    val owner = remember(search) { search.batchOwner() }
    // Only the current query and filters own scroll positions. Switching tabs
    // keeps each tab's place, without retaining old searches or their selections.
    val position = key(search.query, search.filters.toString()) {
        var active = rememberSearchPosition()
        for (kind in RecordKind.entries) {
            val tab = key(kind) { rememberSearchPosition() }
            if (category == kind) active = tab
        }
        active
    }
    val scroll = position.scroll
    val days = results
    // The async index can briefly disappear on a database update. Keep the
    // selection above that loading branch, and recheck it against the new hits.
    val universe=remember(entries,thoughts,food) {
        entries.map{"diary/"+it.id} + (thoughts+food).map{(if(it.isFood)"food/" else "thought/")+it.id}
    }
    val selection=rememberLinkChoice(owner,universe)
    var choosing by rememberSaveable(owner){mutableStateOf(false)}
    val chooser=key(owner){androidx.compose.runtime.saveable.rememberSaveableStateHolder()}
    if(days==null) {
        if(filters.photoBacks)LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal=18.dp),color=DateAccent)
        return
    }
    if (days.isNotEmpty()) position.pendingKey?.let { savedKey ->
        val target = days.indexOfSearchKey(savedKey)
        SideEffect {
            if (target >= 0 && target != scroll.firstVisibleItemIndex) {
                scroll.requestScrollToItem(target, scroll.firstVisibleItemScrollOffset)
            }
            position.pendingKey = null
        }
    }
    val keys=remember(days){days.values.flatten().map{it.record.key}.distinct()}
    val chosen=remember(keys,selection.keys){selection.keys.intersect(keys.toSet())}
    val review=selection.review || chosen.size!=selection.keys.size
    fun dismissChooser() {
        choosing=false
        chooser.removeState("topics")
    }
    if(review) {
        // Retain a half-written topic for the surviving selection. Show the
        // remaining rows for review before returning to the topic picker.
        val accept={
            if(chosen.isEmpty()) dismissChooser() else choosing=false
            selection.change(chosen)
        }
        JournalPrompt(accept,title={Text("部分选择已失效，请重新核对")},
            confirmButton={TextButton(accept){Text("核对记录")}})
    }
    if(chosen.isEmpty() && !review) LaunchedEffect(chooser) { dismissChooser() }
    fun toggle(key:String) { selection.change(if(key in chosen) chosen-key else chosen+key) }
    if(chosen.isNotEmpty()){
        androidx.activity.compose.BackHandler(!choosing){selection.change(emptyList())}
        Row(Modifier.fillMaxWidth().padding(horizontal=14.dp),verticalAlignment=Alignment.CenterVertically){
            IconButton({selection.change(emptyList())}){JournalIcon(JournalIcons.Close,"取消多选",Modifier.size(18.dp))}
            Text("已选 "+chosen.size,Modifier.weight(1f),style=MaterialTheme.typography.labelLarge)
            if(chosen.size<keys.size) TextButton({selection.change(keys)}){Text("全选")}
            TextButton({choosing=true}){Text("加入专题")}
        }
        if(choosing&&!review)chooser.SaveableStateProvider("topics"){
            TopicShortcut("batch",::dismissChooser,{dismissChooser();selection.change(emptyList())},batchKeys=chosen.toList())
        }
    }
    LazyColumn(state = scroll, contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (days.isEmpty()) item { JournalEmptyState(if (query.isBlank()&&!filters.active) "还没有记录" else "没有找到匹配的记录",if(filters.active)"试试去掉一个筛选条件，关键词会保留。" else "",JournalIcons.Search) }
        for ((day, records) in days) {
            stickyHeader(key = "day/" + day) {
                Row(Modifier.fillMaxWidth().background(Paper).clip(RoundedCornerShape(12.dp))
                    .clickable(enabled=chosen.isEmpty(),onClickLabel = "查看当天", role = Role.Button) {
                        // Results run newest first, but the timeline runs oldest first.
                        // Start at the earliest visible match so the rest follow it.
                        val visible = scroll.layoutInfo.visibleItemsInfo.mapTo(hashSetOf()) { it.key }
                        viewDay((records.lastOrNull { it.resultKey in visible } ?: records.first()).record)
                    }
                    .heightIn(min = 48.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(day.format(searchDate), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = Ink)
                    Text(records.size.toString()+if(filters.photoBacks)" 张" else " 条",style=MaterialTheme.typography.bodySmall,color=SecondaryInk)
                    Spacer(Modifier.width(6.dp))
                    JournalIcon(JournalIcons.Chevron, null, Modifier.size(18.dp).rotate(-90f), tint = SecondaryInk)
                }
            }
            items(records, key = { it.resultKey }) { row ->
                Row(Modifier.fillMaxWidth().clip(personalCard).background(CardPaper)
                    .combinedClickable(role=Role.Button,onLongClickLabel="多选记录",onLongClick={toggle(row.record.key)},
                        onClickLabel=if(chosen.isEmpty() && row.backId!=null)"查看照片背面留言" else null) {
                        if(chosen.isNotEmpty())toggle(row.record.key)
                        else if(row.backId!=null) {
                            onFlip()
                            readingBackOwner=row.record.key
                            readingBack=row.previewRef
                        }
                        else open(row.record.key.substringAfter('/'), row.record.type == "日记", row.focus)
                    }
                    .padding(horizontal=16.dp,vertical=14.dp),verticalAlignment=Alignment.CenterVertically,
                    horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                    if(chosen.isNotEmpty())Checkbox(row.record.key in chosen,null,Modifier.size(20.dp))
                    Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                            Text(row.record.type,style=MaterialTheme.typography.labelMedium)
                            Text(row.clock,style=MaterialTheme.typography.bodySmall,color=SecondaryInk)
                            DiaryWeatherIcons(row.weather)
                            row.moods.forEach { key ->
                                if(key.source==RecordKind.Diary) diaryMoods.find { it.id==key.id }?.let { DiaryFace(it,Modifier.size(21.dp)) }
                                else thoughtMood(key.id)?.let { ThoughtSticker(it,Modifier.size(21.dp),null) }
                            }
                        }
                        if (row.snippet.isNotBlank()) Text(highlightMatches(row.snippet, row.words), style = MaterialTheme.typography.bodyLarge,
                            fontFamily = if (row.record.type == "吃喝") null else journalSerif, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        val detail=(row.associatedNames + row.place).filter(String::isNotBlank).joinToString(" · ")
                        if(detail.isNotBlank()) Text(highlightMatches(detail,row.words),style=MaterialTheme.typography.bodySmall,
                            color=SecondaryInk,maxLines=1,overflow=TextOverflow.Ellipsis)
                    }
                    row.previewRef?.let { ref ->
                        key(ref) { PhotoThumbnail(app.photos,ref,Modifier.size(56.dp).clip(journalFieldShape)) }
                    }
                }
            }
        }
    }
}
