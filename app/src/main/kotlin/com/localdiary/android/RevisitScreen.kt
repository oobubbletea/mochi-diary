package com.localdiary.android

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.getSelectedText
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.unit.dp
import com.localdiary.android.data.*
import kotlinx.coroutines.*
import java.time.LocalDate
import java.util.UUID

internal val revisitSections = listOf("收藏与专题", "想做的小事", "随便翻翻")
internal data class RevisitRecord(val source: PersonRecord, val photos: List<String>, val chats: List<String>, val excerpt:String=source.body,
    val diary:DiaryEntry?=null, val moment:Thought?=null)
internal val revisitRecordOrder: Comparator<RevisitRecord> = compareBy(personRecordOrder) { it.source }

internal fun collectionRecords(row: Keepsake, records: List<RevisitRecord>): List<RevisitRecord> {
    val keys = row.recordKeys.toHashSet()
    return records.filter { it.source.key in keys }.sortedWith(revisitRecordOrder)
}

internal fun revisitRecords(diaries: List<DiaryEntry>, moments: List<Thought>): List<RevisitRecord> {
    val d = diaries.associateBy { it.id }; val m = moments.associateBy { it.id }
    return personRecords(diaries, moments).map { r ->
        val entry = d[r.key.substringAfter('/')].takeIf { r.type == "日记" }
        val moment = if(r.type=="日记") null else m[r.key.substringAfter('/')]
        RevisitRecord(r, entry?.photos ?: moment?.photos.orEmpty(),
            (entry?.markdown ?: moment?.dialogue)?.let { conversationPattern.findAll(it).map { match -> match.value }.toList() }.orEmpty(),
            entry?.markdown?.let { conversationPattern.replace(it,"\n").diaryPreview() }
                ?: moment?.takeIf { it.dialogue.isNotEmpty() }?.text ?: r.body,entry,moment)
    }
}
// One shuffled pass, reversible without saving the whole library to activity state.
internal fun memoryDeck(records:List<RevisitRecord>,seed:Int)=records.shuffled(kotlin.random.Random(seed))

// One ticket per day, even on days containing dozens of short notes.
internal fun memoryDays(pool:List<RevisitRecord>,seed:Int)=
    pool.map { it.source.date }.distinct().sorted().shuffled(kotlin.random.Random(seed))

@Composable internal fun RevisitScreen(section: String, diaries: List<DiaryEntry>, moments: List<Thought>,
    open: (String, Boolean) -> Unit, back: () -> Unit, jumpTo: ((String,Boolean,SearchFocus?)->Unit)?=null) {
    val app = LocalContext.current.applicationContext as DiaryApplication
    val records = remember(diaries, moments) { revisitRecords(diaries, moments) }
    val sources = remember(records) { records.associateBy { it.source.key } }
    if (section == "随便翻翻") { ShuffleMemories(app, records, diaries, moments, open, back, jumpTo); return }
    val rows by remember(app) { app.database.keepsakes().observe() }.collectAsState(initial = null)
    var topics by rememberSaveable(section) { mutableStateOf(section=="专题") }
    val kind = if(section=="想做的小事") "wish" else if(topics) "topic" else "favorite"
    var selected by rememberSaveable(section) { mutableStateOf<String?>(null) }
    var editing by rememberSaveable(section) { mutableStateOf(false) }
    var chooseFavorite by rememberSaveable { mutableStateOf(false) }
    var favoriteSource by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedFilter by rememberSaveable(section) { mutableStateOf("全部") }
    val options = when(kind) {
        "wish" -> listOf("全部","想做","做到了")
        "favorite" -> listOf("全部","文字","照片","对话","音频","视频")
        else -> emptyList()
    }
    val filter=selectedFilter.takeIf { it in options } ?: "全部"
    // Keep the list and the open topic alive while editors or pickers replace them.
    // Each tab/filter gets just one index and offset, never a copy of its records.
    val listPositions=androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    val topicPosition=key(selected) { rememberLazyListState() }
    var query by remember(section) { mutableStateOf<String?>(null) }
    var focusSearch by remember(section) { mutableStateOf(false) }
    val terms=remember(query) { recordSearchTerms(query.orEmpty()) }
    val searchPositions=remember(terms) { mutableMapOf<Pair<String,String>,LazyListState>() }
    val keyboard=androidx.compose.ui.platform.LocalFocusManager.current
    val row = rows?.find { it.id == selected && it.kind==kind }
    val scope = rememberCoroutineScope()
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    fun change(block: suspend () -> Unit) { if (!busy) { busy = true; scope.launch {
        try { block() } catch(e: CancellationException) { throw e }
        catch(e: RecordChanged) { error = "记录已变动，请核对后再保存" }
        catch(e: Exception) { error = "没有保存成功，请重试" } finally { busy = false }
    } } }
    fun visit(item:Keepsake,id:String,diary:Boolean,ref:String?=null) {
        if(item.kind!="favorite" || jumpTo==null) {open(id,diary);return}
        val target=if(diary) diaries.find {it.id==id}?.bookmarkTarget(item.title,item.note,ref)
            else ref?.let { SearchFocus(0,0,"",bookmark=true,ref=it) }
        jumpTo(id,diary,target)
    }
    if (editing && kind!="favorite" && (selected==null || rows!=null)) {
        // A saved collection can disappear underneath an editor. Never turn
        // its stale ID into an upsert, even if the original was in the bin.
        CollectionEditPage(kind,selected,row,records,busy,{editing=false}) { next -> change {
            app.database.editCollection(row,next)
            selected=next.id
            editing=false
        } }
    } else if (row != null) {
        KeepsakeDetail(row, records, app, busy, {id,d,ref->visit(row,id,d,ref)}, { selected = null }, { editing = true },
            { next, saved -> change {
                app.database.updateWishDetail(row, next)
                saved()
            } }, { change { app.database.recycle(row); selected = null } },topicPosition)
    } else {
        val inCollection=kind!="wish"
        val available=remember(rows,kind){rows.orEmpty().filter { it.kind==kind }}
        val matches=rememberCollectionResults(available,terms)
        val waiting=remember(matches){matches.orEmpty().filter { it.kind=="wish" && it.completedAt==null }}
        // A filtered draw must never silently reopen with the entire library.
        var drawing by if(terms.isEmpty()) rememberSaveable(section) { mutableStateOf(false) }
            else remember(terms) { mutableStateOf(false) }
        val search=query
        fun defocus() { keyboard.clearFocus(); focusSearch=false }
        fun beginSearch() { focusSearch=true; query="" }
        fun closeSearch() { defocus(); query=null }
        fun openItem(item:Keepsake) { defocus(); selected=item.id }
        fun editItem(item:Keepsake) { openItem(item); editing=true }
        fun removeItem(item:Keepsake) = change { app.database.recycle(item) }
        val add:()->Unit={
            if(kind=="favorite") chooseFavorite=true else {selected=null;editing=true}
        }
        if(search==null) FeatureTip(if (inCollection) Tip.Favorite else Tip.Wish)
        SummaryHeading(if(inCollection) "收藏与专题" else section,{if(search!=null)closeSearch() else back()}) {
            if(inCollection && search==null && available.isNotEmpty()) RaisedIconAction(::beginSearch) {
                JournalIcon(JournalIcons.Search,"搜索收藏与专题",Modifier.size(21.dp))
            }
            if(waiting.size>1 && filter!="做到了") RaisedIconAction({defocus();drawing=true}) {
                JournalIcon(JournalIcons.Dice,"抽一件小事",Modifier.size(22.dp))
            }
            if(search==null && available.isNotEmpty()) AddPersonal(when(kind) {
                "favorite" -> "添加收藏"
                "topic" -> "新建专题"
                else -> "记下小事"
            },add)
        }
        if(search!=null) CollectionSearchBar(kind,search,focusSearch){query=it}
        if(inCollection) JournalSegments(listOf(false,true),topics,{if(it) "专题收藏" else "单条收藏"},
            Modifier.padding(horizontal=16.dp,vertical=8.dp),enabled=!busy) {
            defocus()
            topics=it
        }
        if(available.isNotEmpty() && options.isNotEmpty()) Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { RevisitChips(options, filter) { defocus(); selectedFilter=it } }
            if(!inCollection && search==null) IconButton(::beginSearch,Modifier.padding(end=12.dp)) {
                JournalIcon(JournalIcons.Search,"搜索小事",Modifier.size(20.dp),tint=SecondaryInk)
            }
        }
        val shown = matches.orEmpty().filter {
            when(filter) { "想做" -> it.completedAt == null; "做到了" -> it.completedAt != null
                "文字","照片","对话","音频","视频" -> it.title.startsWith(filter); else -> true }
        }
        if(drawing && waiting.isNotEmpty()) WishDraw(waiting,{drawing=false}){drawing=false;openItem(it)}
        if(rows==null) { QuietText("正在打开…"); return }
        if(matches==null)return
        val words=remember(terms){terms.keys.toList()}
        listPositions.SaveableStateProvider("$kind/$filter") {
            val position=rememberLazyListState()
            // A private search should not survive leaving the screen.
            val scroll=if(search==null)position else searchPositions.getOrPut(kind to filter){LazyListState()}
            LazyColumn(Modifier.fillMaxSize(), state=scroll, contentPadding=personalInsets) {
                if(search!=null && shown.isEmpty()) item {
                    EmptyMessage(when(kind){"wish" -> "没有找到小事";"topic" -> "没有找到专题";else -> "没有找到收藏"})
                }
                else if(available.isEmpty()) item {
                    PersonalEmpty(if(kind=="favorite") JournalIcons.Bookmark else JournalIcons.Diary,
                        null,
                        if(kind=="favorite") "从记录中收藏" else if(kind=="topic") "新建专题" else "记下第一件",add)
                }
                else if(shown.isEmpty()) item { JournalEmptyState("暂无$filter","",JournalIcons.Bookmark) }
                if(inCollection) collectionTimeline(shown,{it.id},{localDay(it.createdAt)}) { item ->
                    when {
                        topics -> TopicCollectionRow(item,records,words,busy,{editItem(item)},{removeItem(item)}){openItem(item)}
                        item.title in bookmarkMediaLabels ->
                            MediaBookmarkRow(item, sources[item.recordKeys.singleOrNull()], app.photos, busy, open,
                                { openItem(item) }, { removeItem(item) }, {id,d,ref->visit(item,id,d,ref)})
                        else -> {
                            val source=sources[item.recordKeys.singleOrNull()]?.source
                            TextBookmarkRow(item,app.photos,words,busy,source?.let { r -> {
                                defocus()
                                visit(item,r.key.substringAfter('/'),r.type=="日记")
                            } },{removeItem(item)}) { openItem(item) }
                        }
                    }
                } else wishTimeline(shown,app.photos,filter=="全部",words,busy,::editItem,::removeItem,::openItem)
            }
        }
    }
    if(chooseFavorite) RevisitRecordPicker(records,emptySet(),false,{chooseFavorite=false}) { keys ->
        favoriteSource=keys.singleOrNull(); chooseFavorite=false
    }
    records.find { it.source.key == favoriteSource }?.let { record ->
        FavoriteComposer(record,app.photos,busy,{favoriteSource=null}) { title,note,picture -> change {
            val keep=Keepsake(UUID.randomUUID().toString(),"favorite",title,note,listOf(record.source.key))
            val added = app.saveKeepsake(keep,picture)
            if (picture == null) selected = keep.id else {
                selectedFilter = title
                if (!added) android.widget.Toast.makeText(app, "已收藏过这份内容", android.widget.Toast.LENGTH_SHORT).show()
            }
            favoriteSource=null
        } }
    }
    if(error!=null) JournalFormSheet("暂时没有保存",{error=null},actions={}) { Text(error!!); TextButton({error=null}) { Text("知道了") } }
}

@Composable
internal fun TextBookmarkRow(item: Keepsake, photos: LocalPhotos, words:List<String> = emptyList(),
    busy:Boolean=false, viewSource:(()->Unit)?=null, remove:(()->Unit)?=null, open: () -> Unit) {
    var menu by remember(item.id) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().combinedClickable(role=Role.Button,onClick=open,
        onLongClickLabel="收藏操作",onLongClick=if(remove!=null && !busy) {{menu=true}} else null).heightIn(min=48.dp),
        verticalArrangement=Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            JournalIcon(if(item.title=="对话") JournalIcons.Conversation else JournalIcons.Bookmark,
                null,Modifier.size(15.dp),tint=SecondaryInk)
            Text(item.title,style=MaterialTheme.typography.labelMedium,color=SecondaryInk)
        }
        item.photos.firstOrNull()?.let {
            PhotoThumbnail(photos,it,Modifier.fillMaxWidth().height(150.dp).clip(personalCard))
        }
        if(item.note.isNotBlank()) Text(item.note.diaryPreview().searchExcerpt(words),fontFamily=journalSerif,
            style=MaterialTheme.typography.bodyLarge,maxLines=3,overflow=TextOverflow.Ellipsis)
        if(remove!=null) BookmarkMenu(item.id,menu,{menu=false},busy,remove,viewSource)
    }
}

@Composable private fun BookmarkMenu(id:String,menu:Boolean,close:()->Unit,busy:Boolean,remove:()->Unit,
    viewSource:(()->Unit)?,viewSaved:(()->Unit)?=null) {
    var deleting by rememberSaveable(id) { mutableStateOf(false) }
    JournalActionMenu(menu && !busy,close) {
        if(viewSource!=null) JournalMenuOption("查看原记录",icon=JournalIcons.Diary) { close(); viewSource() }
        if(viewSaved!=null) JournalMenuOption("查看已存照片",icon=JournalIcons.Photo) { close(); viewSaved() }
        JournalMenuOption("取消收藏",destructive=true,icon=JournalIcons.Unsave) { close(); deleting=true }
    }
    if (deleting) JournalPrompt({ deleting = false }, title = { Text("取消收藏？") },
        text = { Text("原记录和里面的附件都会保留。") },
        confirmButton = { TextButton({ deleting = false; remove() }, enabled = !busy) { Text("取消收藏") } },
        dismissButton = { TextButton({ deleting = false }) { Text("保留") } })
}

// An older favorite has its own copy of the file. Its ID is useful for the
// preview only. The reader needs a unique attachment in the current record.
internal data class BookmarkDestination(val preview: String?, val target: String?)

internal suspend fun LocalPhotos.bookmarkDestination(item: Keepsake, refs: List<String>): BookmarkDestination =
    withContext(Dispatchers.IO) {
        val saved = item.photos.firstOrNull()
        val fallback = BookmarkDestination(saved, null)
        if (refs.isEmpty()) return@withContext fallback
        val fingerprint = item.sourcePhotoKey ?: saved?.let { ref ->
            try {
                original(ref).takeIf { it.isFile && it.length() > 0L }?.photoKey()
            } catch (_: java.io.IOException) { null }
              catch (_: IllegalArgumentException) { null }
        } ?: return@withContext fallback
        val first = resolveBookmark(refs, fingerprint) ?: return@withContext fallback
        val remaining = refs.subList(refs.indexOf(first) + 1, refs.size)
        val unique = remaining.isEmpty() || resolveBookmark(remaining, fingerprint) == null
        BookmarkDestination(saved ?: first, first.takeIf { unique })
    }

@Composable
private fun rememberBookmarkDestination(item: Keepsake, record: RevisitRecord?, photos: LocalPhotos): BookmarkDestination? {
    val saved = item.photos.firstOrNull()
    val refs = record?.photos.orEmpty()
    if (item.title !in bookmarkMediaLabels || refs.isEmpty() || (saved == null && item.sourcePhotoKey == null))
        return BookmarkDestination(saved, null)
    return key(photos, item.id, item.sourcePhotoKey, saved, record?.source?.key, refs) {
        produceState<BookmarkDestination?>(null) { value = photos.bookmarkDestination(item, refs) }.value
    }
}

@Composable
internal fun MediaBookmarkRow(
    item: Keepsake, record: RevisitRecord?, photos: LocalPhotos, busy: Boolean,
    open: (String, Boolean) -> Unit, showLegacy: () -> Unit, remove: () -> Unit, jumpTo: ((String,Boolean,String?)->Unit)?=null
) {
    val owner = record?.takeIf { it.source.key in item.recordKeys }
    val source = owner?.source
    val saved = item.photos.firstOrNull()
    val destination = rememberBookmarkDestination(item, owner, photos)
    val pending = destination == null
    var menu by remember(item.id) { mutableStateOf(false) }
    val go: () -> Unit = {
        if (source != null) {
            val id=source.key.substringAfter('/')
            val diary=source.key.startsWith("diary/")
            if(jumpTo==null)open(id,diary) else jumpTo(id,diary,destination?.target)
        }
        else if (saved != null) showLegacy()
    }
    val hasTarget = source != null || saved != null
    Column(Modifier.fillMaxWidth().combinedClickable(enabled = !pending && (hasTarget || !busy),
        role=Role.Button,onClickLabel=if(hasTarget) null else "收藏操作",
        onClick={ if(hasTarget) go() else menu=true },
        onLongClickLabel="收藏操作",onLongClick=if(busy)null else {{menu=true}})) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            JournalIcon(bookmarkIcon(item.title), null, Modifier.size(18.dp), tint = SecondaryInk)
            Spacer(Modifier.width(9.dp))
            Text(source?.let { it.type + "  ·  " + it.date.compactDate() } ?: item.title,
                Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = SecondaryInk)
            if (source != null) JournalIcon(JournalIcons.Forward,"查看原记录",Modifier.size(16.dp),tint=SecondaryInk)
            Box {
                IconButton({ menu = true }, enabled = !busy) {
                    JournalIcon(JournalIcons.More, "更多操作", Modifier.size(20.dp), tint = SecondaryInk)
                }
                BookmarkMenu(item.id,menu,{menu=false},busy,remove,
                    go.takeIf { source!=null && !pending },showLegacy.takeIf { saved!=null })
            }
        }

        val ref = destination?.preview ?: saved
        if (ref != null) {
            when (item.title) {
                "音频", "视频" -> key(ref) {
                    val info by rememberDiaryMedia(photos, ref)
                    BookmarkClip(item.title, ref, info, photos)
                }
                else -> PhotoThumbnail(photos, ref, Modifier.fillMaxWidth().clip(personalCard),usePhotoAspect=true)
            }
        } else if (pending) {
            Spacer(Modifier.fillMaxWidth().height(if (item.title == "照片") 168.dp else 76.dp).background(QuietSurface, personalCard))
        } else if (source != null) {
            QuietText("原记录中已找不到" + when(item.title) { "照片" -> "这张照片"; "视频" -> "这段视频"; else -> "这段音频" })
        }
        if (source == null) QuietText("原记录已删除或暂不可用")
    }
}

internal fun localDay(stamp: Long): LocalDate = java.time.Instant.ofEpochMilli(stamp).atZone(java.time.ZoneId.systemDefault()).toLocalDate()

@Composable internal fun KeepRecordAction(record: RevisitRecord) {
    val app=LocalContext.current.applicationContext as DiaryApplication
    var showing by rememberSaveable(record.source.key) {mutableStateOf(false)}
    var busy by remember {mutableStateOf(false)}
    var status by remember {mutableStateOf("")}
    val scope=rememberCoroutineScope()
    var menu by remember {mutableStateOf(false)}
    var topic by rememberSaveable(record.source.key){mutableStateOf(false)}
    Box {
        IconButton({menu=true},enabled=!busy) {JournalIcon(JournalIcons.Bookmark,"收藏",Modifier.size(21.dp))}
        JournalActionMenu(menu,{menu=false}) {
            JournalMenuOption("收藏一个细节",icon=JournalIcons.Bookmark){menu=false;showing=true}
            JournalMenuOption("加入专题",icon=JournalIcons.Folder){menu=false;topic=true}
        }
    }
    if(topic)TopicShortcut(record.source.key,{topic=false},{topic=false;status="专题已更新"})
    LaunchedEffect(status) {
        if(status.isNotBlank()){
            android.widget.Toast.makeText(app,status,android.widget.Toast.LENGTH_SHORT).show()
            status=""
        }
    }
    if(showing) FavoriteComposer(record,app.photos,busy,{showing=false}) {title,note,picture->
        if(!busy) {busy=true;scope.launch {
            try {
                val added = app.saveKeepsake(Keepsake(UUID.randomUUID().toString(),"favorite",title,note,listOf(record.source.key)),picture)
                showing=false
                status=if (added) "已放进单条收藏" else "已经收藏过了"
            }
            catch(e:CancellationException){throw e} catch(e:Exception){status="未能收藏，请重试"} finally{busy=false}
        }}
    }
}

@Composable internal fun RevisitChips(options: List<String>, value: String, change: (String)->Unit) {
    val list = rememberLazyListState()
    LaunchedEffect(options, value) {
        val index = options.indexOf(value)
        if (index >= 0 && list.layoutInfo.visibleItemsInfo.none {
                it.index == index && it.offset >= 0 && it.offset + it.size <= list.layoutInfo.viewportEndOffset
            }) list.scrollToItem(index)
    }
    LazyRow(state=list,contentPadding=PaddingValues(horizontal=18.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        items(options) { label ->
            Surface(onClick={change(label)},selected=value==label,
                shape=androidx.compose.foundation.shape.CircleShape,
                color=if(value==label) DateWash else QuietSurface,
                contentColor=if(value==label) DateAccent else SecondaryInk,
                modifier=Modifier.padding(vertical=6.dp)) {
                Text(label,Modifier.padding(horizontal=16.dp,vertical=10.dp),style=MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@Composable private fun KeepsakeDetail(row: Keepsake, records: List<RevisitRecord>, app: DiaryApplication, busy: Boolean,
    open: (String,Boolean,String?)->Unit, back: ()->Unit, edit: ()->Unit,
    saveWish: (Keepsake, ()->Unit)->Unit, remove: ()->Unit,topicPosition:LazyListState) {
    val openRecord = { id:String, diary:Boolean -> open(id,diary,null) }
    if(row.kind=="topic") {TopicDetail(row,records,busy,openRecord,back,edit,remove,topicPosition);return}
    if(row.kind=="wish") {WishDetail(row,records,busy,openRecord,back,edit,saveWish,remove);return}
    var deleting by rememberSaveable(row.id) { mutableStateOf(false) }
    var viewing by rememberSaveable(row.id) { mutableStateOf(false) }
    SummaryPage("单条收藏",back,{IconButton({deleting=true},enabled=!busy){ JournalIcon(JournalIcons.Bookmark,"取消收藏",Modifier.size(20.dp)) }}) {
        Surface(shape=personalCard,color=CardPaper) {
        Column {
            PaperScene(Stationery.Album,row.title,"收藏于 "+localDay(row.createdAt).compactDate())
            Column(Modifier.padding(horizontal=18.dp,vertical=6.dp)) {
            row.photos.firstOrNull()?.let { ref -> PhotoThumbnail(app.photos,ref,Modifier.fillMaxWidth().clip(personalCard).clickable {viewing=true},usePhotoAspect=true) }
            val chat = remember(row.note) { DiaryPhotoLayout.from(row.note,emptyList(),emptyList()).readablePieces().filterIsInstance<DiaryPiece.Conversation>().firstOrNull() }
            if(chat!=null) DiaryConversation(chat)
            else if(row.note.isNotBlank()) Text(row.note,Modifier.padding(vertical=16.dp),fontFamily=journalSerif,style=MaterialTheme.typography.bodyLarge)
            }
        }
        }
        PersonalLabel("来自这条记录")
        val byKey=records.associateBy { it.source.key }
        row.recordKeys.mapNotNull { byKey[it] }.sortedWith(revisitRecordOrder).forEach { r ->
            FavoriteSourceRow(row,r,app.photos,open)
        }
        val missing=row.recordKeys.count {it !in byKey}
        if(missing>0) QuietText("$missing 条原记录已删除或暂不可用")
    }
    if(viewing) row.photos.firstOrNull()?.let { PhotoViewer(app.photos,it,row.photos,compareOwner="favorite/"+row.id) {viewing=false} }
    if(deleting) JournalPrompt({deleting=false},title={Text("取消这份收藏？")},
        text={Text("关联的原记录会保留。")},confirmButton={DeleteAction("删除",!busy){deleting=false;remove()}},dismissButton={TextButton({deleting=false}){Text("取消")}})
}

@Composable internal fun FavoriteSourceRow(item: Keepsake, record: RevisitRecord, photos: LocalPhotos,
    open: (String,Boolean,String?)->Unit) {
    val destination = rememberBookmarkDestination(item, record, photos)
    val source = record.source
    val go = { open(source.key.substringAfter('/'), source.key.startsWith("diary/"), destination?.target) }
    if (source.body.trim() == item.note.trim()) PersonalPaper {
        SettingRow(source.date.compactDate(), source.type, enabled = destination != null,
            symbol = JournalIcons.Bookmark, horizontalPadding = 0.dp, click = go)
    } else Surface(shape = personalCard, color = CardPaper) {
        val preview = if (item.title == "照片") record.copy(photos = listOfNotNull(destination?.target)) else record
        Box(Modifier.revisitActions(record,destination!=null,go)) { TopicRecordPreview(preview) }
    }
}

internal fun matchingRevisitRecords(records: List<RevisitRecord>, type: String, query: String): List<RevisitRecord> {
    val terms = recordSearchTerms(query)
    return records.filter { record ->
        (type == "全部" || type == record.source.type) && terms.all { (word, date) ->
            date?.matches(record.source.date) == true || record.source.body.contains(word, true) ||
                record.diary?.title?.contains(word, true) == true
        }
    }.sortedWith(revisitRecordOrder.reversed())
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun RevisitRecordPicker(records: List<RevisitRecord>, initial: Set<String>, multi: Boolean,
    close: ()->Unit, diaryOnly:Boolean=false, requireChoice:Boolean=false,
    owner:String="links/$diaryOnly/$multi", busy:Boolean=false, error:String?=null,
    sharedChoice:LinkChoice?=null, diaryDay:LocalDate?=null, diaryUntil:LocalDate?=null,
    select: (List<String>)->Unit) = key(owner, diaryOnly, multi) {
    val choice=sharedChoice ?: rememberLinkChoice(owner,remember(records) { records.map { it.source.key } },initial)
    val chosen=choice.keys
    val marked=remember(chosen) { chosen.toHashSet() }
    var query by rememberSaveable {mutableStateOf("")}
    var type by rememberSaveable {mutableStateOf("全部")}
    val roster=rememberPeopleSnapshot()
    val people=roster.orEmpty()
    var friend by rememberSaveable {mutableStateOf<String?>(null)}
    var choosingFriend by rememberSaveable {mutableStateOf(false)}
    val filtered=remember(friend,people,records){
        if(friend==null)records else groupPersonRecords(people,records.map{it.source})[friend]?.linked.orEmpty()
            .mapTo(hashSetOf()){it.key}.let{keys->records.filter{it.source.key in keys}}
    }
    val matches=remember(filtered,type,query,diaryDay,diaryUntil){
        val rows=matchingRevisitRecords(filtered,type,query)
        if(diaryDay==null) rows else rows.sortedBy { it.source.date !in diaryDay..(diaryUntil ?: diaryDay) }
    }
    // Re-entering the same search should keep its position. Changing a filter
    // starts a fresh list, even if the results share their first visible key.
    val list=rememberSaveable(friend,type,query,saver=LazyListState.Saver){LazyListState()}
    JournalFullScreen(close,canDismiss=!busy,background=Paper) {
        choice.reviewPrompt()
        if(choosingFriend)PersonPicker(roster,"按人物筛选",{choosingFriend=false},allowCreate=false) {
            friend=it.id
            choosingFriend=false
        }
        CenteredBar(Modifier.padding(horizontal=12.dp,vertical=10.dp),
            leading={IconButton(close,enabled=!busy) { JournalIcon(JournalIcons.Back,"返回",Modifier.size(22.dp)) }},
            trailing={if(multi) ConfirmAction("确认关联",!busy && !choice.review && (!requireChoice || chosen.isNotEmpty())){select(chosen.toList())}}) {
            val title=if(diaryDay!=null) "关联日记" else if(diaryOnly) "前情提要" else if(multi) "关联记录" else "选择一条记录"
            Text(if(multi && chosen.isNotEmpty()) "$title · ${chosen.size}" else title,style=MaterialTheme.typography.titleMedium)
        }
        if(error!=null) Text(error,Modifier.padding(horizontal=20.dp,vertical=6.dp),color=SecondaryInk,style=MaterialTheme.typography.bodySmall)
        Row(Modifier.padding(horizontal=20.dp).fillMaxWidth().heightIn(min=52.dp).background(CardPaper,journalFieldShape).padding(horizontal=14.dp),
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            JournalIcon(JournalIcons.Search,null,Modifier.size(19.dp),tint=SecondaryInk)
            RecordInput(query,{query=it},"查找日期、内容",Modifier.weight(1f),maxLines=1)
            if(query.isNotEmpty()) IconButton({query=""},Modifier.size(28.dp)){JournalIcon(JournalIcons.Close,"清空搜索",Modifier.size(16.dp))}
            if(people.isNotEmpty())IconButton({choosingFriend=true},Modifier.size(40.dp)){
                JournalIcon(JournalIcons.Person,"按人物筛选",Modifier.size(20.dp),tint=if(friend!=null)DateAccent else SecondaryInk)
            }
        }
        if(friend!=null) {
            val person=people.find{it.id==friend}
            Row(Modifier.fillMaxWidth().padding(horizontal=20.dp,vertical=4.dp),verticalAlignment=Alignment.CenterVertically) {
                Surface(onClick={friend=null},shape=androidx.compose.foundation.shape.CircleShape,color=DateWash,
                    modifier=Modifier.weight(1f,fill=false)) {
                    Row(Modifier.padding(start=8.dp,end=12.dp,top=6.dp,bottom=6.dp),
                        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)){
                        if(person!=null)MochiAvatar(AvatarLook.decode(person.avatar),Modifier.size(28.dp))
                        Text(person?.name ?: "人物",Modifier.weight(1f,fill=false),color=DateAccent,style=MaterialTheme.typography.labelLarge,
                            maxLines=1,overflow=TextOverflow.Ellipsis)
                        JournalIcon(JournalIcons.Close,"清除人物筛选",Modifier.size(15.dp),tint=DateAccent)
                    }
                }
                if(multi && matches.isNotEmpty()){
                    val keys=remember(matches){matches.mapTo(linkedSetOf()){it.source.key}}
                    val all=remember(marked,keys){marked.containsAll(keys)}
                    TextButton({choice.change(if(all)chosen-keys else (chosen+keys).distinct())},enabled=!busy){
                        Text(if(all)"取消全选" else "全选这 ${keys.size} 条")
                    }
                }
            }
        } else Spacer(Modifier.height(8.dp))
        if(!diaryOnly) RevisitChips(listOf("全部","日记","碎碎念","吃喝"),type){type=it}
        // A one-row placeholder would clamp a restored position to the top
        // before Room has supplied the people or records for the filter.
        if(friend!=null && roster==null) {
            PeopleLoading()
            return@JournalFullScreen
        }
        val visibleList=if(matches.isEmpty()) rememberLazyListState() else list
        LazyColumn(Modifier.weight(1f),state=visibleList,contentPadding=PaddingValues(20.dp,0.dp,20.dp,20.dp)) {
            if(matches.isEmpty()) item {
                JournalEmptyState(when { records.isNotEmpty()->"没有找到相符的记录";diaryDay!=null->"还没有日记";diaryOnly->"还没有更早的日记";else->"还没有可以关联的记录" },
                    when { records.isEmpty() -> ""; diaryOnly -> "换个日期或关键词试试"; else -> "换个词，或切换记录类型试试" },
                    if(diaryOnly)JournalIcons.Diary else JournalIcons.Photo)
            }
            collectionTimeline(matches,{it.source.key},{it.source.date}) {record ->
                val selected=record.source.key in marked
                val change={if(!multi) select(listOf(record.source.key)) else choice.change(if(selected) chosen-record.source.key else chosen+record.source.key)}
                Box(Modifier.fillMaxWidth().then(
                    if(multi) Modifier.toggleable(selected,enabled=!busy,role=Role.Checkbox){change()} else Modifier.clickable(enabled=!busy,onClick=change))) {
                    TopicRecordPreview(record,timeline=true) {
                        if(multi) JournalSelectionMark(selected)
                    }
                }
            }
        }
    }
}

@Composable internal fun FavoriteComposer(record: RevisitRecord, photos: LocalPhotos, busy: Boolean,close: ()->Unit,
    save: (String,String,String?)->Unit) {
    var requestedMode by rememberSaveable(record.source.key) { mutableStateOf<String?>(null) }
    val excerpt = rememberLongText("favorite/" + record.source.key, record.source.body)
    val field = excerpt.field
    val text=field.text
    val selection=field.getSelectedText().text.trim()
    val exit=editExit(text!=record.source.body,busy,close)
    var picture by rememberSaveable(record.source.key) {mutableStateOf<String?>(null)}
    var selectedChat by rememberSaveable(record.source.key) { mutableIntStateOf(-1) }
    var chatVersion by rememberSaveable(record.source.key) { mutableStateOf<String?>(null) }
    val candidate = record.chats.getOrNull(selectedChat)
    val chatIndex = remember(candidate, selectedChat, chatVersion) {
        if (candidate != null && versionOf(candidate) == chatVersion) selectedChat else -1
    }
    val media by key(record.photos) { produceState<List<BookmarkMedia>?>(null) {
        value = withContext(Dispatchers.IO) {
            record.photos.distinct().mapNotNull { ref ->
                val item = photos.bookmarkMedia(ref) ?: return@mapNotNull null
                item.takeIf { it.label != "照片" || photos.readableImage(ref) }
            }
        }
    } }
    val options = buildList {
        if (record.source.body.isNotBlank() || text.isNotBlank() || excerpt.unavailable) add("文字")
        if (record.chats.isNotEmpty()) add("对话")
        addAll(bookmarkMediaLabels.filter { label -> media.orEmpty().any { it.label == label } })
    }
    // While attachments reload, never silently switch a photo selection to the full text.
    val mode = (requestedMode ?: options.firstOrNull())?.takeIf { it in options }.orEmpty()
    val choices = media.orEmpty().filter { it.label == mode }
    val chosen = if (picture == null) choices.singleOrNull()?.ref
        else picture?.takeIf { ref -> choices.any { it.ref == ref } }
    LaunchedEffect(mode, chosen) {
        if (mode.isNotEmpty() && requestedMode == null) requestedMode = mode
        if (chosen != null && picture == null && requestedMode == mode) picture = chosen
    }
    val canSave = when(mode) {
        "文字" -> !excerpt.unavailable && text.isNotBlank()
        "对话" -> chatIndex in record.chats.indices
        else -> chosen != null
    }
    JournalFormSheet("留住一个细节",exit,actions={ConfirmAction("保存收藏",!busy && canSave) {
        save(mode,when(mode){"文字"->text.trim();"对话"->record.chats[chatIndex];else->""},chosen)
    }},fullPage=true,canDismiss=!busy) {
        if (options.size>1 || (mode.isEmpty() && options.isNotEmpty() && media != null)) {
            JournalSegments(options,mode,{ it },Modifier.fillMaxWidth(),enabled=!busy) {
                if (requestedMode != it) picture = null
                requestedMode=it
            }
        }
        when(mode) {
            "文字" -> {
                Letterhead(Stationery.Album,record.source.date.compactDate()+"  ·  "+record.source.type,"只修改收藏，原记录会保留")
                if (excerpt.unavailable) QuietText("未恢复上次的摘录，请重新选取或确认使用原文。")
                BasicTextField(field,{excerpt.field=it},Modifier.fillMaxWidth().weight(1f)
                    .padding(horizontal=6.dp).semantics { contentDescription="想留下的话" },
                    enabled=!busy,textStyle=MaterialTheme.typography.bodyLarge.copy(fontFamily=journalSerif,color=Ink),
                    cursorBrush=SolidColor(Clay),decorationBox={ input ->
                        Box {
                            if(text.isEmpty())Text("想留下的话",style=MaterialTheme.typography.bodyLarge,color=SecondaryInk)
                            input()
                        }
                    })
                HorizontalDivider(color=Hairline.copy(alpha=.5f))
                Row(Modifier.fillMaxWidth().heightIn(min=50.dp).padding(horizontal=6.dp),
                    verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    Text(if(selection.isNotEmpty()) "已选 "+selection.codePointCount(0,selection.length)+" 字"
                        else if(text!=record.source.body) "已编辑" else "长按选出想留下的文字",
                        Modifier.weight(1f),style=MaterialTheme.typography.bodySmall,color=SecondaryInk)
                    if(selection.isNotEmpty()) {
                        Button({excerpt.field=TextFieldValue(selection);excerpt.acknowledge()},enabled=!busy,
                            colors=ButtonDefaults.buttonColors(containerColor=Ink,contentColor=CardPaper)) {
                            Text("只留选中")
                        }
                    } else if(text!=record.source.body || excerpt.unavailable) {
                        TextButton({excerpt.field=TextFieldValue(record.source.body);excerpt.acknowledge()},enabled=!busy) {
                            JournalIcon(JournalIcons.Reset,null,Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (excerpt.unavailable) "使用原文" else "恢复原文")
                        }
                    }
                }
            }
            in bookmarkMediaLabels -> {
                Letterhead(Stationery.Album,record.source.date.compactDate()+"  ·  "+record.source.type,
                    "点收藏回到原记录，文件只存一份")
                BookmarkPicker(mode, choices, chosen, photos, busy) { picture = it }
            }
            "" -> when {
                media == null -> QuietText("正在读取附件…")
                options.isNotEmpty() -> QuietText("原来的选择已失效，请重新选择。")
                else -> JournalEmptyState("暂时没有可收藏的内容","请检查原记录中的附件是否可用。",JournalIcons.Bookmark)
            }
            else -> LazyColumn(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                item { Letterhead(Stationery.Post,record.source.date.compactDate()+"  ·  "+record.source.type,"选一段想留住的对话") }
                items(record.chats.size) {i ->
                    Surface(onClick={
                        selectedChat=i
                        chatVersion=versionOf(record.chats[i])
                    }, enabled=!busy,shape=personalCard,color=if(chatIndex==i) QuietSurface else Paper) {
                        Row(Modifier.padding(12.dp),verticalAlignment=Alignment.CenterVertically) {
                            Text(record.chats[i].diaryPreview(),Modifier.weight(1f),maxLines=5,overflow=TextOverflow.Ellipsis)
                            Spacer(Modifier.width(12.dp));JournalSelectionMark(chatIndex==i)
                        }
                    }
                }
            }
        }
    }
}

// Keep only a rolling month of local record IDs and dates. No content or media is copied.
private const val historyStore="recent-reading-days"
@Composable internal fun MarkOpened(key:String) {
    val app=LocalContext.current.applicationContext
    val today=currentJournalDay().toEpochDay()
    LaunchedEffect(key,today) {
        withContext(Dispatchers.IO) {
            val prefs=app.getSharedPreferences(historyStore,0)
            if(prefs.getLong(key,-1L)==today)return@withContext
            val change=prefs.edit()
            for((id,day) in prefs.all) if(day !is Long || day<=today-30)change.remove(id)
            change.putLong(key,today).apply()
        }
    }
}

internal fun longUnseen(source:PersonRecord, today:Long, lastRead:Long?) =
    source.date.toEpochDay()<=today-30 && (lastRead==null || lastRead<=today-30)

@Composable private fun ShuffleMemories(app: DiaryApplication, records: List<RevisitRecord>,
    diaries:List<DiaryEntry>, moments:List<Thought>,open: (String,Boolean)->Unit,back: ()->Unit,
    jumpTo: ((String,Boolean,SearchFocus?)->Unit)?) {
    var person by rememberSaveable {mutableStateOf<String?>(null)}
    var choosing by rememberSaveable {mutableStateOf(false)}
    var current by rememberSaveable {mutableStateOf<String?>(null)}
    var year by rememberSaveable {mutableStateOf<Int?>(null)}
    var yearMenu by rememberSaveable {mutableStateOf(false)}
    var photosOnly by rememberSaveable {mutableStateOf(false)}
    var happy by rememberSaveable {mutableStateOf(false)}
    var unseen by rememberSaveable {mutableStateOf(false)}
    fun clear(){year=null;person=null;photosOnly=false;happy=false;unseen=false}
    val roster by remember(app){app.database.personal().people()}.collectAsState(initial=null)
    val people=roster.orEmpty()
    // A restored person filter is unresolved while Room reconnects. An empty
    // temporary pool must not discard the open day or the undo target.
    val waitingForPeople=person!=null && roster==null
    LaunchedEffect(person,roster) {
        if(roster!=null && person!=null && people.none{it.id==person})person=null
    }
    val matches=remember(records,people){groupPersonRecords(people,records.map {it.source})}
    val today=currentJournalDay().toEpochDay()
    val seen=remember(today,unseen){if(unseen)app.getSharedPreferences(historyStore,0).all else emptyMap<String,Long>()}
    val years=remember(records){records.map{it.source.date.year}.distinct().sortedDescending()}
    val joyful=remember(diaries,moments){buildSet {
        diaries.filter{"happy" in it.moods}.forEach { add("diary/"+it.id) }
        moments.filter{!it.isFood && it.mood=="happy"}.forEach { add("thought/"+it.id) }
    }}
    val candidates=remember(records,person,matches,year,happy,unseen,today,joyful) {
        val keys=person?.let {matches[it]?.linked?.map {r->r.key}?.toSet()}
        records.filter { row ->
            val r=row.source
            (person==null || r.key in keys.orEmpty()) && (year==null || r.date.year==year) &&
                (!happy || r.key in joyful) && (!unseen || longUnseen(r,today,seen[r.key] as? Long))
        }
    }
    val filtered by key(candidates,photosOnly,waitingForPeople) {
        produceState<List<RevisitRecord>?>(if(photosOnly || waitingForPeople)null else candidates) {
        if(photosOnly && !waitingForPeople)value=withContext(Dispatchers.IO) {
            candidates.filter { row -> ensureActive(); row.photos.any { app.photos.readableImage(it) } }
        }
    } }
    val pool=filtered.orEmpty()
    var ticket by rememberSaveable(year,person,photosOnly,happy,unseen) { mutableStateOf<Long?>(null) }
    val seed by rememberSaveable { mutableIntStateOf(kotlin.random.Random.nextInt()) }
    val deck=remember(pool,seed){memoryDeck(pool,seed)}
    val index=remember(deck,current){deck.indexOfFirst{it.source.key==current}.coerceAtLeast(0)}
    var previous by rememberSaveable(year,person,photosOnly,happy,unseen){mutableStateOf<String?>(null)}
    var lastDraw by rememberSaveable(year,person,photosOnly,happy,unseen){mutableStateOf<Long?>(null)}
    var earlierDay by rememberSaveable(year,person,photosOnly,happy,unseen){mutableStateOf<Long?>(null)}
    val dates=remember(pool,seed){memoryDays(pool,seed)}
    val pageScroll=androidx.compose.foundation.rememberScrollState()
    val pageScope=rememberCoroutineScope()
    fun display(key:String) {
        current=key
        pageScope.launch { pageScroll.scrollTo(0) }
    }
    val drawn=ticket?.let(LocalDate::ofEpochDay)
    if(drawn!=null) {
        // Opening the last unread entry can remove a day from the next draw.
        // Current and previous pages still belong to the live calendar.
        val (food,thoughts)=remember(moments) { moments.partition { it.isFood } }
        val byDay=rememberCalendarRecords(diaries,thoughts,food)
        val rows=byDay[drawn].orEmpty()
        if(rows.isNotEmpty()) {
            val prior=earlierDay?.let(LocalDate::ofEpochDay)?.takeIf { it in byDay && it!=drawn }
            val next=if(dates.isEmpty()) null else dates[(dates.indexOf(drawn)+1)%dates.size].takeUnless { it==drawn }
            MemoryDayPage(drawn,rows,app.photos,{lastDraw=ticket;ticket=null;earlierDay=null},
                if(next==null)null else {{
                    earlierDay=ticket
                    ticket=next.toEpochDay()
                }},open,if(prior==null)null else {{ticket=prior.toEpochDay();earlierDay=null}},jumpTo=jumpTo)
            return
        }
    }
    LaunchedEffect(deck,filtered) {
        if(filtered!=null) {
            val shown=deck.getOrNull(index)?.source?.key
            current=shown
            if(previous==shown || previous!=null && deck.none{it.source.key==previous})previous=null
        }
    }
    FeatureTip(Tip.Shuffle)
    SummaryHeading("随便翻翻",back)
    SummaryBody(pageScroll) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            FilledTonalButton({yearMenu=true},colors=ButtonDefaults.filledTonalButtonColors(containerColor=CardPaper,contentColor=Ink)) {
                Text(year?.let{"${it}年"}?:"所有年份")
                Spacer(Modifier.width(5.dp));JournalIcon(JournalIcons.Chevron,null,Modifier.size(15.dp))
            }
            FilledTonalButton({choosing=true},colors=ButtonDefaults.filledTonalButtonColors(containerColor=CardPaper,contentColor=Ink)) {
                Text(people.find{it.id==person}?.name ?: "所有人",Modifier.widthIn(max=112.dp),maxLines=1,overflow=TextOverflow.Ellipsis)
                Spacer(Modifier.width(6.dp));JournalIcon(JournalIcons.Chevron,null,Modifier.size(16.dp))
            }
        }
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            listOf("有照片" to photosOnly, "开心" to happy, "很久没看" to unseen).forEachIndexed { i,(name,enabled) ->
                Surface(selected=enabled,onClick={when(i){0->photosOnly=!photosOnly;1->happy=!happy;else->unseen=!unseen}},
                    shape=androidx.compose.foundation.shape.CircleShape,color=if(enabled)Ink else CardPaper,
                    contentColor=if(enabled)CardPaper else SecondaryInk,modifier=Modifier.weight(1f)) {
                    Box(Modifier.heightIn(min=40.dp),contentAlignment=Alignment.Center){Text(name,style=MaterialTheme.typography.labelLarge)}
                }
            }
        }
        if(unseen) QuietText("至少 30 天前的记录，近 30 天没有打开过。阅读历史从本次更新开始记录。")
        if(filtered==null) LinearProgressIndicator(Modifier.fillMaxWidth())
        else deck.getOrNull(index)?.let {record -> key(record.source.key) {
            val picture by produceState<String?>(null,record.photos) { value=withContext(Dispatchers.IO) {
                record.photos.firstOrNull {app.photos.readableImage(it)}
            } }
            Surface(shape=personalCard,color=CardPaper) {
                Column(Modifier.revisitActions(record) { open(record.source.key.substringAfter('/'),record.source.type=="日记") }) {
                    val label=record.source.date.compactDate()
                    if(picture==null) key(record.source.key) { PaperScene(Stationery.Album,label,record.source.type,large=true) }
                    else {
                        PhotoThumbnail(app.photos,requireNotNull(picture),Modifier.fillMaxWidth().heightIn(max=300.dp),usePhotoAspect=true)
                        Row(Modifier.fillMaxWidth().padding(start=20.dp,end=16.dp,top=8.dp),verticalAlignment=Alignment.CenterVertically) {
                            Text(label+"  ·  "+record.source.type,Modifier.weight(1f),color=SecondaryInk,style=MaterialTheme.typography.labelMedium)
                            key(record.source.key,picture) {
                                val hug=remember { kotlin.random.Random.nextInt(8)==0 }
                                val print by produceState<android.graphics.Bitmap?>(null) {
                                    if(hug) value=app.photos.decode(requireNotNull(picture),150)
                                }
                                MemoryCompanion(if(print!=null)Pose.HugPhoto else Pose.Album,Modifier.width(72.dp),print)
                            }
                        }
                    }
                    Column(Modifier.padding(20.dp),verticalArrangement=Arrangement.spacedBy(20.dp)){
                        val work=record.moment?.takeUnless{it.isFood}?.let{workNote(it.text)}
                        if(work!=null) WorkMark(work,Modifier.fillMaxWidth())
                        val caption=if(work==null)record.source.body else record.moment?.text.orEmpty().substringAfter('\n',"")
                        if(caption.isNotBlank())Text(caption,fontFamily=journalSerif,style=MaterialTheme.typography.bodyLarge,maxLines=8,overflow=TextOverflow.Ellipsis)
                        Row(verticalAlignment=Alignment.CenterVertically) {
                            Text("打开这条记录",Modifier.weight(1f),style=MaterialTheme.typography.labelLarge)
                            JournalIcon(JournalIcons.Forward,null,Modifier.size(17.dp))
                        }
                    }
                }
            }
        } } ?: if(pool.isEmpty()) PersonalEmpty(JournalIcons.Diary,"这个范围还没有记录","看看全部") {clear()} else Spacer(Modifier.height(1.dp))
        if(pool.isNotEmpty()) Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(12.dp)){
            FilledTonalButton({
                val last=lastDraw?.let{dates.indexOf(LocalDate.ofEpochDay(it))} ?: -1
                earlierDay=lastDraw
                ticket=dates[(last+1)%dates.size].toEpochDay()
            },Modifier.weight(1f),colors=ButtonDefaults.filledTonalButtonColors(containerColor=CardPaper,contentColor=Ink)){
                JournalIcon(JournalIcons.Calendar,null,Modifier.size(18.dp))
                Spacer(Modifier.width(7.dp))
                Text("抽一天")
            }
            Button({
                previous=deck[index].source.key
                display(deck[(index+1)%deck.size].source.key)
            },modifier=Modifier.weight(1f),enabled=pool.size>1) {Text("再翻一条")}
        }
        if(pool.isNotEmpty()) Row(Modifier.fillMaxWidth().heightIn(min=44.dp),verticalAlignment=Alignment.CenterVertically) {
            Text("共 ${pool.size} 条",Modifier.weight(1f),style=MaterialTheme.typography.bodySmall,color=SecondaryInk)
            previous?.takeIf{key->deck.any{it.source.key==key}}?.let{before->
                TextButton({display(before);previous=null}) {
                    JournalIcon(JournalIcons.Undo,null,Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp));Text("上一条")
                }
            }
        }
    }
    if(yearMenu) JournalFormSheet("选择年份",{yearMenu=false},actions={}) {
        LazyColumn(Modifier.weight(1f,fill=false),verticalArrangement=Arrangement.spacedBy(8.dp)){
            item {JournalChoiceRow("所有年份",icon=JournalIcons.Calendar,selected=year==null){year=null;yearMenu=false}}
            items(years) { y -> JournalChoiceRow("${y}年",icon=JournalIcons.Calendar,selected=year==y){year=y;yearMenu=false} }
        }
    }
    if(choosing) JournalFormSheet("和谁有关",{choosing=false},actions={}) {
        LazyColumn(Modifier.weight(1f,fill=false),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            item {JournalChoiceRow("所有人",icon=JournalIcons.Person,selected=person==null){person=null;choosing=false}}
            items(people,key={it.id}) {p->JournalChoiceRow(p.name,p.relationship,selected=person==p.id,leading={MochiAvatar(AvatarLook.decode(p.avatar),Modifier.size(40.dp))}){person=p.id;choosing=false}}
        }
    }
}
