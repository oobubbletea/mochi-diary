package com.localdiary.android

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.localdiary.android.data.Thought
import java.time.format.DateTimeFormatter

internal enum class WorkKind(val verb:String, val hint:String, val creditHint:String) {
    Book("在读","书名","作者"), Film("在看","电影或剧名","导演或集数"), Song("在听","歌名","歌手")
}

// The header is a line of ordinary prose. Quotes, search, old readers and exports
// can all use the same text without a side table or an external catalogue.
internal data class WorkNote(val kind:WorkKind, val title:String, val credit:String="") {
    val line get() = kind.verb + "《" + title + "》" + if(credit.isEmpty()) "" else " · " + credit

    // A film credit can be an episode. Keep it on the original entry, never in its lookup key.
    // For a song or book the credit distinguishes works that share a title.
    val work:WorkNote get() = if(kind==WorkKind.Film && credit.isNotEmpty()) copy(credit="") else this
}

internal fun workNote(text:String):WorkNote? {
    val kind=WorkKind.entries.firstOrNull {text.startsWith(it.verb+"《")} ?: return null
    val first=text.substringBefore('\n')
    val end=first.lastIndexOf('》')
    if(end<=3) return null
    val rest=first.substring(end+1)
    if(rest.isNotEmpty() && (!rest.startsWith(" · ") || rest.length==3)) return null
    val title=first.substring(3,end)
    val credit=rest.removePrefix(" · ")
    if(title.isBlank() || title!=title.trim() || credit!=credit.trim() || '》' in title || '《' in title) return null
    return WorkNote(kind,title,credit).takeIf { it.line==first }
}

internal fun withWork(note:WorkNote?,body:String):String =
    if(note==null) body else if(body.isEmpty()) note.line else note.line+"\n"+body

@Composable internal fun WorkMark(note:WorkNote,modifier:Modifier=Modifier,total:Int?=null) {
    Row(modifier,verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(9.dp)) {
        WorkIllustration(note.kind,Modifier.size(if(total==null)48.dp else 66.dp))
        Column(Modifier.weight(1f)) {
            Text(note.title,style=if(total==null) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleMedium,
                maxLines=2,overflow=TextOverflow.Ellipsis)
            Text(listOfNotNull(note.kind.verb,note.credit.takeIf{it.isNotEmpty()},total?.let{"$it 条"}).joinToString(" · "),
                style=MaterialTheme.typography.bodySmall,color=SecondaryInk,maxLines=1,overflow=TextOverflow.Ellipsis)
        }
    }
}

@Composable internal fun rememberWorkPicker(note:WorkNote?, history:List<Thought>, edit:(WorkNote?)->Unit):()->Unit {
    var choosing by rememberSaveable { mutableStateOf(false) }
    val focus=LocalFocusManager.current
    if(choosing) WorkPicker(note,{choosing=false},history) { edit(it); choosing=false }
    return { focus.clearFocus(); choosing=true }
}

@Composable internal fun WorkTool(enabled:Boolean, note:WorkNote?, open:()->Unit) {
    IconButton(open,enabled=enabled) {
        JournalIcon(JournalIcons.MediaShelf,if(note==null)"添加书影音" else "编辑书影音",Modifier.size(21.dp))
    }
}

// Use the title hash only to narrow the search. Match the entire work,
// including its kind and credit, without putting a long title in saved state.
internal fun WorkNote.workKey() = title.hashCode().toString() + "/" + versionOf(line)

internal fun Sequence<WorkNote>.findWork(key:String):WorkNote? {
    val hash = key.substringBefore('/').toIntOrNull() ?: return null
    return firstOrNull { it.title.hashCode() == hash && it.workKey() == key }
}

private class WorkFields(val title:LongTextState, val credit:LongTextState, selection:MutableState<String?>) {
    var selected by selection
    val changed get() = selected != null || title.value != title.baseline || credit.value != credit.baseline
}

// Keep each tab's input intact while previewing a suggestion. Committing the
// preview only on the next keystroke also makes undo possible after rotation.
@Composable private fun workFields(tab:WorkKind, initial:WorkNote?):WorkFields {
    val original = initial?.takeIf { it.kind == tab }
    val title = rememberLongText("work/" + tab.name + "/title", original?.title.orEmpty())
    val credit = rememberLongText("work/" + tab.name + "/credit", original?.credit.orEmpty())
    val selection = rememberSaveable(tab) { mutableStateOf<String?>(null) }
    return remember(title, credit, selection) { WorkFields(title, credit, selection) }
}

private enum class WorkExit { Cancel, Remove }

@Composable internal fun WorkPicker(note:WorkNote?,close:()->Unit,history:List<Thought>,choose:(WorkNote?)->Unit) {
    var kind by rememberSaveable {mutableStateOf(note?.kind ?: WorkKind.Song)}
    val version = remember(note) { note?.workKey().orEmpty() }
    val expected = rememberSaveable { version }
    val stale = expected != version
    val drafts = WorkKind.entries.map { tab -> key(tab) { workFields(tab, note) } }
    val tab = kind
    val fields = drafts[tab.ordinal]
    val titleState = fields.title
    val creditState = fields.credit
    val selected = fields.selected
    val suggestion = remember(history, tab, selected) {
        selected?.let { knownWorks(history, tab).findWork(it) }
    }
    val missing = selected != null && suggestion == null
    val title = suggestion?.title ?: titleState.value
    // Existing credits belong to the original title. When explicitly choosing
    // another film, drop its old episode but keep progress typed in this sheet.
    val originalCredit = note != null && note.kind == tab && creditState.value == note.credit && !creditState.unavailable
    val fillCredit = suggestion != null && (tab != WorkKind.Film || (originalCredit && suggestion.title != note?.title))
    val credit = if (fillCredit) checkNotNull(suggestion).credit else creditState.value
    fun edit(input:LongTextState, value:String) {
        if (kind != tab || fields.selected != selected) return
        if (fields.selected != null) {
            if (suggestion != null) {
                titleState.value = suggestion.title
                titleState.acknowledge()
                if (fillCredit) {
                    creditState.value = suggestion.credit
                    creditState.acknowledge()
                }
            }
            fields.selected = null
        }
        input.value = value.replace('\n',' ').replace('\r',' ')
    }
    // A preview may replace a missing field, but undo must still reveal the warning.
    val missingTitle = suggestion == null && titleState.unavailable
    val missingCredit = !fillCredit && creditState.unavailable
    val unavailable = missingTitle || missingCredit
    val clean=title.trim().removeSurrounding("《","》").trim()
    val validTitle='《' !in clean && '》' !in clean && '》' !in credit
    val changed = drafts.any { it.changed }
    guardProfileReturn(changed, false)
    var asking by remember { mutableStateOf<WorkExit?>(null) }
    fun exit(reason:WorkExit) {
        if (drafts.any { it.changed }) asking = reason
        else if (reason == WorkExit.Cancel) close() else if (!stale) choose(null)
    }
    // Back and dragging can already have hidden the sheet by the time its
    // close callback runs. Recreate the sheet on Continue with all drafts intact.
    if (asking != null) {
        val removing = asking == WorkExit.Remove && !stale
        JournalPrompt({ asking = null }, title = { Text(if (removing) "移除书影音？" else "放弃这次修改？") },
            text = { Text("这次填写的书影音不会保留。") },
            confirmButton = { TextButton({ asking = null }) { Text("继续编辑") } },
            dismissButton = { TextButton({ if (removing) choose(null) else close() }) {
                if(removing) JournalIcon(JournalIcons.Trash,"确认移除") else Text("放弃修改")
            } })
        return
    }
    JournalFormSheet("书影音",{ exit(WorkExit.Cancel) },actions={
        ConfirmAction("放入碎碎念",!stale && !missing && !unavailable && validTitle && clean.isNotEmpty()) {
            if (kind != tab || fields.selected != selected) return@ConfirmAction
            if (suggestion == null && titleState.value != title || !fillCredit && creditState.value != credit) return@ConfirmAction
            val next = WorkNote(tab,clean,credit.trim())
            if (next == note && drafts.any { it !== fields && it.changed }) exit(WorkExit.Cancel)
            else choose(next)
        }
    }) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            val focus=LocalFocusManager.current
            JournalSegments(WorkKind.entries,kind,{it.verb}) {
                if(it!=kind) {focus.clearFocus();kind=it}
            }
            key(kind) {
                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(14.dp)) {
                    WorkIllustration(kind,Modifier.size(86.dp))
                    Column(Modifier.weight(1f)){
                        RecordInput(title,{edit(titleState,it)},kind.hint,
                            Modifier.fillMaxWidth().padding(vertical=14.dp),style=MaterialTheme.typography.titleMedium,
                            maxLines=1,enabled=!stale)
                        HorizontalDivider(color=Hairline)
                        RecordInput(credit,{edit(creditState,it)},kind.creditHint+"（选填）",
                            Modifier.fillMaxWidth().padding(vertical=14.dp),maxLines=1,enabled=!stale)
                    }
                }
            }
            if (stale) QuietText("原来的书影音已更新，请重新打开。")
            else if (unavailable) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("上次输入的长文字未能恢复", Modifier.weight(1f),
                        style=MaterialTheme.typography.bodySmall, color=SecondaryInk)
                    TextButton({
                        if (missingTitle) titleState.acknowledge()
                        if (missingCredit) creditState.acknowledge()
                    }) { Text("使用当前内容") }
                }
            }
            if(!validTitle)Text("去掉书名号后再试",color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.bodySmall)
            val empty=title.isBlank() && credit.isBlank()
            val suggestions=when {
                selected != null || stale -> emptyList()
                empty -> remember(history,kind) { recentWorks(history,kind) }
                !validTitle || (note!=null && note.kind==kind && title==note.title && credit==note.credit) -> emptyList()
                else -> {
                    val works=remember(history,kind) { knownWorks(history,kind).toList() }
                    // Typing a different title should find the book even if the
                    // previous author's name is still in the second field.
                    val creditFilter = if (originalCredit && clean != note?.title) "" else credit.trim()
                    remember(works,kind,clean,creditFilter) { matchingWorks(works,WorkNote(kind,clean,creditFilter)) }
                }
            }
            val next = if (tab==WorkKind.Film && !missing && !stale && !unavailable && credit.isBlank() && clean.isNotEmpty())
                remember(history,clean) { nextEpisode(history,clean) } else null
            if (selected != null || next != null) FlowRow(Modifier.fillMaxWidth(),
                horizontalArrangement=Arrangement.spacedBy(8.dp),itemVerticalAlignment=Alignment.CenterVertically) {
                if (missing) Text("历史作品已变更，请重新选择。", Modifier.weight(1f),
                    style=MaterialTheme.typography.bodySmall, color=SecondaryInk)
                if (next!=null) TextButton({
                    if (creditState.value.isBlank() || fillCredit) edit(creditState,next)
                },colors=ButtonDefaults.textButtonColors(containerColor=DateWash,contentColor=DateAccent),
                    modifier=Modifier.semantics { contentDescription="填入$next" }) {
                    JournalIcon(JournalIcons.Play,null,Modifier.size(14.dp),tint=DateAccent)
                    Spacer(Modifier.width(5.dp))
                    Text(next)
                }
                if(selected!=null) TextButton({fields.selected=null}) { Text("撤销填入") }
            }
            if(suggestions.isNotEmpty()) key(kind,clean,credit) {
                LazyRow(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                    items(suggestions) { item ->
                        TextButton({ fields.selected=item.workKey() },contentPadding=PaddingValues(horizontal=12.dp,vertical=4.dp),
                            colors=ButtonDefaults.textButtonColors(containerColor=QuietSurface,contentColor=Ink)){
                            Column(Modifier.widthIn(max=134.dp)) {
                                Text(item.title,maxLines=1,overflow=TextOverflow.Ellipsis)
                                if(item.credit.isNotEmpty())
                                    Text(item.credit,style=MaterialTheme.typography.bodySmall,color=SecondaryInk,
                                        maxLines=1,overflow=TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
            if(note!=null) DeleteAction("移除书影音",!stale){exit(WorkExit.Remove)}
        }
    }
}

// ThoughtDao.observeAll supplies newest-first history. Carry only public credits, never a note or place.
private fun knownWorks(history:List<Thought>,kind:WorkKind)=history.asSequence()
    .filter{!it.isFood && it.deletedAt==null}.mapNotNull{workNote(it.text)}
    .filter{it.kind==kind}.map{it.work}.distinct()

internal fun recentWorks(history:List<Thought>,kind:WorkKind)=knownWorks(history,kind).take(5).toList()

// Only suggest a next episode for an explicit, unambiguous position. A film
// credit can just as easily be a year, a director, or a range of episodes.
private val seriesNumber = Regex("""(?:第[ \t　]*[0-9]{1,3}[ \t　]*季[ \t　]*)?第[ \t　]*([0-9]{1,4})[ \t　]*[集话期]""")
private val episodeCode = Regex("""(?:S[0-9]{1,3})?EP?\.?[ \t　]*([0-9]{1,4})""",RegexOption.IGNORE_CASE)

internal fun nextEpisode(history: List<Thought>, title: String): String? {
    val credit = history.asSequence().filter { !it.isFood && it.deletedAt==null }
        .mapNotNull { workNote(it.text) }
        .firstOrNull { it.kind==WorkKind.Film && it.title==title }?.credit ?: return null
    val match = seriesNumber.matchEntire(credit) ?: episodeCode.matchEntire(credit) ?: return null
    val number = match.groups[1] ?: return null
    val previous = number.value.toInt()
    if(previous !in 1..9998) return null
    val next = (previous+1).toString().padStart(number.value.length,'0')
    return credit.replaceRange(number.range,next)
}

internal fun matchingWorks(works:List<WorkNote>,input:WorkNote):List<WorkNote> {
    val query=input.work
    return works.asSequence().filter { item ->
        item.kind==query.kind && item!=query && item.title.contains(query.title,true) &&
            item.credit.contains(query.credit,true)
    }.take(5).toList()
}

internal data class WorkMemory(val entry:Thought, val note:WorkNote) {
    val work=note.work
    val stamp=thoughtTime(entry)
    val date=stamp.toLocalDate()
    val body=entry.text.substringAfter('\n',"")
}

internal fun workMemories(rows:List<Thought>) = rows.mapNotNull { row ->
    if(row.isFood || row.deletedAt!=null) null else workNote(row.text)?.let { WorkMemory(row,it) }
}.sortedWith(compareByDescending<WorkMemory>{it.date}.thenByDescending{it.stamp.toLocalTime()}
    .thenByDescending{it.entry.id})

internal fun WorkNote.continueToday()=RecordStart(kind=RecordKind.Thought,work=work)

private val workSeparators = Regex("[\\s　《》·]+")
// Keep an episode number intact before splitting a query into words. Three
// independent hits for 第, 6 and 集 would also select 第16集.
private val episodeNumber = Regex("""第[ \t　]*([0-9]+)[ \t　]*([集季话期])""")
internal fun String.compactEpisodes(): String = if ('第' !in this || none { it.isWhitespace() }) this else
    episodeNumber.replace(this) { "第" + it.groupValues[1] + it.groupValues[2] }
private fun WorkNote.creditMatches(term:String) = credit.contains(term,true) ||
    (kind == WorkKind.Film && term.any(Char::isDigit) && credit.any(Char::isWhitespace) &&
        credit.filterNot(Char::isWhitespace).contains(term,true))

internal fun shelfRows(memories:List<WorkMemory>,kind:WorkKind?,query:String):List<WorkMemory> {
    val terms = query.compactEpisodes().split(workSeparators).filter { it.isNotBlank() }.distinct()
    return memories.filter { item ->
        (kind == null || kind == item.note.kind) && terms.all { term ->
            item.note.title.contains(term,ignoreCase=true) || item.note.creditMatches(term)
        }
    }
}

@Composable internal fun WorkShelf(memories:List<WorkMemory>,close:()->Unit,open:(Thought)->Unit){
    val actions=LocalShortcuts.current
    var selected by rememberSaveable {mutableStateOf<WorkKind?>(null)}
    var focusKey by rememberSaveable { mutableStateOf<String?>(null) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var focusSearch by remember { mutableStateOf(false) }
    var query by rememberLongText("shelf/search")
    val grouped=remember(memories){memories.groupBy{it.work}}
    val sharedTitles=remember(grouped){grouped.keys.groupingBy{it.title}.eachCount().filterValues{it>1}.keys}
    val focus=remember(grouped,focusKey) { focusKey?.let { grouped.keys.asSequence().findWork(it) } }
    val positions=rememberSaveableStateHolder()
    val focused=focus?.let { grouped[it] }
    fun leaveHistory() {
        positions.removeState("history")
        focusKey=null
    }
    if(focus!=null && !focused.isNullOrEmpty()) {
        positions.SaveableStateProvider("history") {
            WorkHistory(focus,focused,::leaveHistory,open)
        }
        return
    }
    // After deleting or renaming the last entry, show the shelf. A temporary empty
    // history while Room reconnects should still restore a previously opened work.
    if(focusKey!=null && memories.isNotEmpty()) LaunchedEffect(focusKey) { leaveHistory() }
    val active=selected?.takeIf{kind -> memories.any{it.note.kind==kind}}
    val needle = if (searching) query.trim() else ""
    val rows=remember(memories,active,needle){shelfRows(memories,active,needle)}
    val keyboard=LocalFocusManager.current
    fun closeSearch() {
        keyboard.clearFocus()
        positions.removeState("search")
        searching=false
        focusSearch=false
        query=""
    }
    SummaryHeading("书影音",{ if(searching) closeSearch() else close() }) {
        if (!searching && memories.isNotEmpty()) RaisedIconAction({ searching=true; focusSearch=true }) {
            JournalIcon(JournalIcons.Search,"搜索书影音")
        }
    }
    if(searching) JournalSearch(query,{query=it},"作品、创作者或集数",horizontalPadding=16.dp,
        autoFocus=focusSearch,onSearch={keyboard.clearFocus()})
    val kinds=WorkKind.entries.filter {kind->memories.any{it.note.kind==kind}}
    if(kinds.size>1) JournalSegments(listOf(null)+kinds,active,{it?.verb ?: "全部"},
        Modifier.padding(horizontal=16.dp,vertical=6.dp)){selected=it}
    // Keep one search position, in addition to the unfiltered tab positions.
    // A query is never a key in the saved instance state.
    positions.SaveableStateProvider(if(searching)"search" else active?.name ?: "all") {
        val list=rememberSaveable(active,needle,saver=LazyListState.Saver){ LazyListState() }
        if(rows.isEmpty()) {
            Box(Modifier.padding(horizontal=22.dp)) {
                EmptyMessage(if(needle.isNotEmpty()) "没有找到作品" else "还没有书影音记录")
            }
            return@SaveableStateProvider
        }
        LazyColumn(Modifier.fillMaxSize(),state=list,contentPadding=PaddingValues(start=22.dp,end=22.dp,bottom=36.dp)) {
            collectionTimeline(rows,{it.entry.id},{it.date}) { item ->
                val count=grouped.getValue(item.work).size
                val detail=if(item.note.title in sharedTitles) {
                    "，"+item.work.kind.verb+item.work.credit.takeIf{it.isNotBlank()}?.let{"，$it"}.orEmpty()
                } else ""
                Column(Modifier.fillMaxWidth().clickable(onClickLabel="打开碎碎念"){open(item.entry)},
                    verticalArrangement=Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        WorkMark(item.note, Modifier.weight(1f))
                        if(count>1) TextButton({focusSearch=false;focusKey=item.work.workKey()},
                            modifier=Modifier.semantics {contentDescription="回顾《${item.work.title}》的 $count 条记录$detail"},
                            contentPadding=PaddingValues(horizontal=5.dp)) {
                            Text("$count 条",style=MaterialTheme.typography.labelMedium,color=DateAccent)
                            JournalIcon(JournalIcons.Forward,null,Modifier.size(13.dp),tint=DateAccent)
                        }
                        if(actions!=null) IconButton({actions.start(item.note.continueToday())}) {
                            JournalIcon(JournalIcons.Pencil,"接着记《${item.note.title}》$detail",Modifier.size(18.dp),tint=SecondaryInk)
                        }
                    }
                    if(item.body.isNotBlank())Text(item.body,fontFamily=journalSerif,style=MaterialTheme.typography.bodyMedium,
                        maxLines=3,overflow=TextOverflow.Ellipsis)
                }
            }
        }
    }
}

private val workClock=DateTimeFormatter.ofPattern("HH:mm")

internal fun WorkMemory.matchesNote(terms:Map<String,DateTerm?>) = terms.all { (term,day) ->
    day?.matches(date)==true || entry.placeName.orEmpty().contains(term,true) ||
        (note.kind==WorkKind.Film && note.creditMatches(term)) || body.contains(term,true)
}

@Composable private fun WorkHistory(work:WorkNote,rows:List<WorkMemory>,close:()->Unit,open:(Thought)->Unit) {
    val actions=LocalShortcuts.current
    val photos=(LocalContext.current.applicationContext as DiaryApplication).photos
    var searching by rememberSaveable { mutableStateOf(false) }
    var focusSearch by remember { mutableStateOf(false) }
    var query by rememberLongText("shelf/history")
    val keyboard=LocalFocusManager.current
    fun cancelSearch() {
        keyboard.clearFocus()
        searching=false
        focusSearch=false
        query=""
    }
    SummaryHeading(if(searching) work.title else "书影音",{ if(searching) cancelSearch() else close() }) {
        if(!searching && rows.size>1) RaisedIconAction({ searching=true; focusSearch=true }) {
            JournalIcon(JournalIcons.Search,"搜索这部作品的记录")
        }
        if(!searching && actions!=null) RaisedIconAction({actions.start(work.continueToday())}) {
            JournalIcon(JournalIcons.Pencil,"接着记《${work.title}》",Modifier.size(19.dp))
        }
    }
    if(searching) JournalSearch(query,{query=it},
        if(work.kind==WorkKind.Film) "正文、集数、地点或日期" else "正文、地点或日期",
        horizontalPadding=16.dp,autoFocus=focusSearch,onSearch={keyboard.clearFocus()})
    else WorkMark(work,Modifier.fillMaxWidth().padding(horizontal=22.dp,vertical=8.dp),total=rows.size)
    val terms=remember(query,work.kind) { recordSearchTerms(if(work.kind==WorkKind.Film) query.compactEpisodes() else query) }
    val words=remember(terms) { terms.keys.toList() }
    val visible=remember(rows,terms) { if(terms.isEmpty()) rows else rows.filter { it.matchesNote(terms) } }
    val timeline=rememberLazyListState()
    val results=rememberSaveable(terms,searching,saver=LazyListState.Saver) { LazyListState() }
    LazyColumn(Modifier.fillMaxSize(),state=if(searching) results else timeline,
        contentPadding=PaddingValues(start=22.dp,end=22.dp,bottom=36.dp)) {
        if (visible.isEmpty()) item { EmptyMessage("没有找到记录") }
        collectionTimeline(visible,{it.entry.id},{it.date}) { item ->
            Row(Modifier.fillMaxWidth().heightIn(min=48.dp)
                .clickable(onClickLabel="打开碎碎念"){focusSearch=false;keyboard.clearFocus();open(item.entry)},
                horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                        Text(item.stamp.format(workClock),style=MaterialTheme.typography.labelMedium,color=Clay)
                        thoughtMood(item.entry.mood)?.let { ThoughtSticker(it,Modifier.size(20.dp)) }
                        val episode=item.note.credit.takeIf {work.kind==WorkKind.Film && it.isNotBlank()}
                        val detail=listOfNotNull(episode,item.entry.placeName?.takeIf{it.isNotBlank()}).joinToString(" · ")
                        if(detail.isNotEmpty())Text(highlightMatches(detail.searchExcerpt(words),words),style=MaterialTheme.typography.bodySmall,
                            color=SecondaryInk,maxLines=1,overflow=TextOverflow.Ellipsis)
                    }
                    if(item.body.isNotBlank()) Text(highlightMatches(item.body.searchExcerpt(words),words),
                        fontFamily=journalSerif,style=MaterialTheme.typography.bodyMedium,
                        maxLines=3,overflow=TextOverflow.Ellipsis)
                }
                item.entry.photos.firstOrNull()?.let { PhotoThumbnail(photos,it,Modifier.size(54.dp).clip(journalFieldShape)) }
            }
        }
    }
}

@Composable internal fun WorkIllustration(kind:WorkKind,modifier:Modifier) {
    val artist=remember{WorkPainter()}
    Canvas(modifier) {artist.draw(drawContext.canvas.nativeCanvas,minOf(size.width,size.height)/250f,kind)}
}

internal class WorkPainter:MochiBrush(){
    fun draw(c:android.graphics.Canvas,k:Float,kind:WorkKind)=with(c){
        val base=save()
        scale(k,k)
        translate(-97f,-100f)
        when(kind) {
            WorkKind.Song -> {
                head(tilt=-8f,dx=-8f,dy=-6f)
                line(0xff656975,14f){moveTo(127f,233f);cubicTo(111f,122f,278f,73f,313f,207f)}
                save();rotate(-15f,222f,223f)
                box(111f,192f,38f,72f,17f,0xff737b8e)
                box(297f,190f,36f,72f,17f,0xff737b8e)
                box(116f,201f,19f,50f,9f,0xffa6b9d0)
                box(314f,200f,13f,50f,7f,0xffa6b9d0)
                restore()
                dot(294f,148f,11f,0xff829f93)
                line(0xff829f93,8f){moveTo(301f,148f);lineTo(298f,112f);lineTo(320f,115f)}
            }
            WorkKind.Book -> {
                head(dx=-10f,dy=6f)
                fill(0xfffff7df){moveTo(148f,236f);quadTo(189f,228f,220f,262f);quadTo(244f,232f,294f,235f);lineTo(279f,296f);lineTo(220f,327f);lineTo(157f,295f)}
                fill(0xff79998e){moveTo(134f,244f);lineTo(220f,271f);lineTo(219f,337f);lineTo(142f,308f)}
                fill(0xff9ab6ab){moveTo(220f,271f);lineTo(307f,243f);lineTo(300f,309f);lineTo(219f,337f)}
                line(0xffcb8982,8f){moveTo(254f,247f);lineTo(255f,278f)}
                paw(144f,278f,18f);paw(302f,279f,-17f)
            }
            WorkKind.Film -> {
                head(dx=6f,dy=-7f,round=1f)
                line(0xff555963,8f){moveTo(150f,211f);lineTo(308f,211f)}
                box(164f,193f,67f,45f,13f,0xff555963);box(246f,193f,65f,45f,13f,0xff555963)
                box(172f,200f,50f,30f,9f,0xffb97975);box(254f,200f,49f,30f,9f,0xff89acc0)
                fill(0xffc48876){moveTo(159f,263f);lineTo(243f,263f);lineTo(233f,335f);lineTo(172f,335f)}
                for(x in listOf(182f,212f))line(0xfffff0d9,11f){moveTo(x,266f);lineTo(x+3f,332f)}
                for(i in 0..4)dot(163f+i*19f,263f-(i%2)*10,13f,if(i%2==1)0xffe8b369 else 0xffffda93)
                paw(157f,298f,29f);paw(249f,295f,-32f)
            }
        }
        restoreToCount(base)
    }
}
