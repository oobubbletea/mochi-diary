package com.localdiary.android

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.localdiary.android.data.Keepsake
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID

private fun topicSpan(records: List<RevisitRecord>): String {
    val days=records.map{it.source.date}.sorted()
    return if(days.isEmpty()) "还没有收录记录" else if(days.first()==days.last()) days.first().compactDate()
        else days.first().compactDate()+" — "+days.last().compactDate()
}

internal fun <T> LazyListScope.collectionTimeline(rows:List<T>,id:(T)->String,date:(T)->java.time.LocalDate,
    dayHeading:(@Composable (java.time.LocalDate)->Unit)?=null,
    content:@Composable (T)->Unit) {
    itemsIndexed(rows,key={_,r->id(r)}) { index,r ->
        val day=date(r)
        val first=index==0 || date(rows[index-1])!=day
        val last=index==rows.lastIndex || date(rows[index+1])!=day
        Column(Modifier.fillMaxWidth()) {
            if(first) {
                if(dayHeading!=null) dayHeading(day)
                else Text(day.compactDate(),Modifier.padding(top=18.dp,bottom=8.dp),style=MaterialTheme.typography.titleSmall)
            }
            val dot=Clay
            val line=Hairline
            Box(Modifier.fillMaxWidth().drawBehind {
                val x=5.dp.toPx()
                val y=20.dp.toPx()
                drawLine(line,Offset(x,if(first)y else 0f),Offset(x,if(last)y else size.height),1.25.dp.toPx())
                drawCircle(dot,3.dp.toPx(),Offset(x,y))
            }.padding(start=22.dp,top=8.dp,bottom=16.dp)) { content(r) }
        }
    }
}

@Composable internal fun TopicCollectionRow(row: Keepsake, records: List<RevisitRecord>, words:List<String>,
    busy:Boolean,edit:()->Unit,remove:()->Unit,click: ()->Unit) {
    val linked=remember(row.recordKeys,records){collectionRecords(row,records)}
    var menu by remember(row.id) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().combinedClickable(role=Role.Button,onClick=click,onLongClickLabel="专题选项",
        onLongClick=if(busy)null else {{menu=true}}),verticalArrangement=Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            TopicMark(TopicArt.of(row.topicIcon),Modifier.size(44.dp))
            Text(row.title,Modifier.weight(1f),style=MaterialTheme.typography.titleMedium,maxLines=2,overflow=TextOverflow.Ellipsis)
            QuietText("${row.recordKeys.size} 条")
            JournalIcon(JournalIcons.Forward,null,Modifier.size(16.dp),tint=SecondaryInk)
        }
        if(row.note.isNotBlank()) Text(row.note.searchExcerpt(words),fontFamily=journalSerif,maxLines=2,overflow=TextOverflow.Ellipsis)
        if(linked.isNotEmpty()) QuietText(topicSpan(linked))
        TopicOptions(row,linked,busy,menu,{menu=false},remove,edit)
    }
}

private val topicClock=DateTimeFormatter.ofPattern("HH:mm")

// Keep a moment in the zone it was recorded in, just like its date heading.
private fun RevisitRecord.topicSource(zone:ZoneId):CalendarRecord? =
    diary?.let{CalendarRecord.Diary(it,zone)} ?: moment?.let{CalendarRecord.Moment(it)}

// Only use this on a record that opens for reading. Selection and unlink rows
// in the editor keep their own gestures.
@Composable internal fun Modifier.revisitActions(record:RevisitRecord,enabled:Boolean=true,open:()->Unit):Modifier {
    val shortcuts=LocalShortcuts.current
    var showing by rememberSaveable(record.source.key) { mutableStateOf(false) }
    val canHold=shortcuts!=null && (record.diary!=null || record.moment!=null)
    if(showing && shortcuts!=null) {
        record.topicSource(ZoneId.systemDefault())?.let { TimelineActions(it,shortcuts) { showing=false } }
    }
    return combinedClickable(enabled=enabled,role=Role.Button,onClick=open,onLongClickLabel="记录操作",
        onLongClick=if(canHold) {{showing=true}} else null)
}

internal fun RevisitRecord.topicTime(zone:ZoneId=ZoneId.systemDefault()):String {
    val row=topicSource(zone) ?: return source.date.compactDate()
    return (if(row.nextDay) "次日 " else "")+row.time.format(topicClock)
}

/** Shared preview keeps record types, photographs and selection/removal affordances aligned. */
@Composable internal fun TopicRecordPreview(record: RevisitRecord, timeline:Boolean=false, showDate:Boolean=true,
                                            trailing: @Composable ()->Unit = {}) {
    val app=LocalContext.current.applicationContext as DiaryApplication
    val photo by produceState<String?>(null,record.photos) {
        value=kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){record.photos.firstOrNull{app.photos.readableImage(it)}}
    }
    Row(Modifier.fillMaxWidth().padding(if(timeline)0.dp else 16.dp),horizontalArrangement=Arrangement.spacedBy(12.dp),verticalAlignment=if(timeline)Alignment.Top else Alignment.CenterVertically) {
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                JournalIcon(when(record.source.type){"日记"->JournalIcons.Diary;"吃喝"->JournalIcons.Cup;else->JournalIcons.Thoughts},null,Modifier.size(15.dp),tint=SecondaryInk)
                val label=when {
                    !showDate -> record.source.type
                    timeline -> record.source.type+" · "+record.topicTime()
                    else -> record.source.type+" · "+record.source.date.compactDate()
                }
                Text(label,
                    color=SecondaryInk,style=MaterialTheme.typography.labelMedium)
            }
            Text(record.source.body.ifBlank{"照片记录"},fontFamily=journalSerif,style=MaterialTheme.typography.bodyLarge,maxLines=3,overflow=TextOverflow.Ellipsis)
        }
        photo?.takeIf{it in record.photos}?.let{ref->
            key(ref){PhotoThumbnail(app.photos,ref,Modifier.size(58.dp).clip(journalFieldShape))}
        }
        trailing()
    }
}

@Composable private fun TopicOptions(row:Keepsake,linked:List<RevisitRecord>,busy:Boolean,menu:Boolean,
    close:()->Unit,remove:()->Unit,edit:(()->Unit)?=null) {
    var deleting by rememberSaveable(row.id){mutableStateOf(false)}
    var sharing by rememberSaveable(row.id){mutableStateOf(false)}
    var booth by rememberSaveable(row.id){mutableStateOf(false)}
    JournalActionMenu(menu && !busy,close) {
        if(edit!=null) JournalMenuOption("编辑",icon=JournalIcons.Pencil){close();edit()}
        if(linked.isNotEmpty())JournalMenuOption("分享网页",icon=JournalIcons.Web){close();sharing=true}
        if(linked.any{it.photos.isNotEmpty()})JournalMenuOption("专题拍贴",icon=JournalIcons.PhotoStrip){close();booth=true}
        JournalMenuOption("删除专题",destructive=true,icon=JournalIcons.Trash){close();deleting=true}
    }
    if(sharing)StoryShare(linked,row.title,topicId=row.id){sharing=false}
    if(booth) {
        val photos=(LocalContext.current.applicationContext as DiaryApplication).photos
        val pictures by key(linked){produceState<List<DayPhoto>?>(null){
            val zone=ZoneId.systemDefault()
            val rows=linked.mapNotNull{it.topicSource(zone)}
            value=dayPhotos(rows,photos).sortedWith(compareBy<DayPhoto>{it.source.day}.thenBy{it.order})
        }}
        BoothSession(pictures,photos,topicId=row.id){booth=false}
    }
    if(deleting) JournalPrompt({if(!busy)deleting=false},title={Text("删除这个专题？")},
        text={Column(verticalArrangement=Arrangement.spacedBy(12.dp)) {
            Text(row.title,style=MaterialTheme.typography.titleSmall)
            Text("只移除专题，里面的日记、碎碎念和吃喝记录都会保留。",color=SecondaryInk)
        }},confirmButton={Button({remove();deleting=false},enabled=!busy,colors=ButtonDefaults.buttonColors(containerColor=Ink,contentColor=CardPaper)){Text("删除专题")}},
        dismissButton={TextButton({deleting=false},enabled=!busy){Text("保留")}},canDismiss=!busy)
}

@Composable internal fun TopicDetail(row: Keepsake, records: List<RevisitRecord>, busy:Boolean,
    open:(String,Boolean)->Unit,back:()->Unit,edit:()->Unit,remove:()->Unit,
    position:LazyListState=rememberLazyListState()) {
    val linked=remember(row.recordKeys,records){collectionRecords(row,records)}
    val db=LocalAnnualDatabase.current ?: (LocalContext.current.applicationContext as DiaryApplication).database
    val actions=LocalShortcuts.current
    var picking by rememberSaveable(row.id){mutableStateOf(false)}
    val op=rememberSaveOperation()
    if(picking) {
        val available=remember(records,row.recordKeys){val ids=row.recordKeys.toSet();records.filterNot{it.source.key in ids}}
        RevisitRecordPicker(available,emptySet(),true,{if(!op.busy){op.clearError();picking=false}},
            requireChoice=true,owner="collect/"+row.id,busy=op.busy,error=op.error){keys->
            if(!op.busy)op.run("未能收录，请核对所选记录"){
                db.collectRecords(keys,TopicChanges(added=setOf(row.id)))
                picking=false
            }
        }
        return
    }
    var menu by remember {mutableStateOf(false)}
    SummaryHeading("专题",back) {
        Row(horizontalArrangement=Arrangement.spacedBy(10.dp),verticalAlignment=Alignment.CenterVertically) {
            Box {
                var adding by remember{mutableStateOf(false)}
                RaisedIconAction({adding=true},enabled=!busy) {JournalIcon(JournalIcons.Plus,"收录记录")}
                JournalActionMenu(adding,{adding=false}){
                    JournalMenuOption("选择已有记录",icon=JournalIcons.ListView){adding=false;picking=true}
                    if(actions!=null) JournalMenuOption("写一篇日记",icon=JournalIcons.Diary){
                        adding=false;actions.start(RecordStart(topic=row.id))
                    }
                }
            }
            RaisedIconAction(edit,enabled=!busy){JournalIcon(JournalIcons.Pencil,"编辑")}
            Box {
                IconButton({menu=true},enabled=!busy){JournalIcon(JournalIcons.More,"专题选项")}
                TopicOptions(row,linked,busy,menu,{menu=false},remove)
            }
        }
    }
    LazyColumn(Modifier.fillMaxSize(),state=position,contentPadding=PaddingValues(20.dp,16.dp,20.dp,32.dp)) {
        item {
            Column(Modifier.fillMaxWidth().clip(personalCard).background(CardPaper),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                val art=TopicArt.of(row.topicIcon)
                PaperScene(art.scene,row.title,if(linked.isEmpty()) "" else topicSpan(linked),large=true,wrapCaption=true) {
                    TopicMark(art,Modifier.size(92.dp))
                }
                if(row.note.isNotBlank() || linked.isNotEmpty()) {
                    Column(Modifier.padding(start=20.dp,end=20.dp,bottom=16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                        if(row.note.isNotBlank()) Text(row.note,fontFamily=journalSerif,style=MaterialTheme.typography.bodyLarge,color=SecondaryInk)
                        val counts=listOf("日记","碎碎念","吃喝").mapNotNull { type ->
                            val count=linked.count{it.source.type==type}
                            if(count>0) "$count ${if(type=="日记") "篇" else "条"}$type" else null
                        }
                        if(counts.isNotEmpty()) QuietText(counts.joinToString("    "))
                    }
                }
            }
        }
        if(row.recordKeys.isEmpty())item{JournalChoiceRow("收录第一条记录",icon=JournalIcons.ComposeNew,onClick={picking=true})}
        collectionTimeline(linked,{it.source.key},{it.source.date}) {record ->
            Box(Modifier.fillMaxWidth().revisitActions(record,!busy) { open(record.source.key.substringAfter('/'),record.source.type=="日记") }) {
                TopicRecordPreview(record,timeline=true)
            }
        }
        val missing=row.recordKeys.size-linked.size
        if(missing>0) item{Text("$missing 条原记录已删除或暂不可用",Modifier.padding(8.dp),color=SecondaryInk,style=MaterialTheme.typography.bodySmall)}
    }
}

private data class CollectionDetails(val title:String,val note:String,val icon:String?,val created:Long):java.io.Serializable {
    constructor(row:Keepsake?):this(versionOf(row?.title.orEmpty()),versionOf(row?.note.orEmpty()),row?.topicIcon,row?.createdAt?:0)
}

@Composable internal fun TopicEditor(row:Keepsake?,records:List<RevisitRecord>,busy:Boolean,back:()->Unit,save:(Keepsake)->Unit) =
    TopicEditor(row,records,busy,back,removed=false,save=save)

@Composable internal fun TopicEditor(row:Keepsake?,records:List<RevisitRecord>,busy:Boolean,back:()->Unit,removed:Boolean,save:(Keepsake)->Unit) {
    if(row==null) FeatureTip(Tip.Topic)
    CollectionEditor("topic",row,records,busy,back,removed,save) { title,note,icon ->
        Column(Modifier.fillMaxWidth().padding(20.dp),verticalArrangement=Arrangement.spacedBy(16.dp)) {
            TopicArtPicker(icon.value,!busy){icon.value=it}
            RecordInput(title.value,{title.value=it},"专题名称",Modifier.fillMaxWidth(),style=MaterialTheme.typography.headlineSmall,maxLines=1,enabled=!busy)
            HorizontalDivider(color=Hairline.copy(alpha=.7f))
            RecordInput(note.value,{note.value=it},"备注（选填）",Modifier.fillMaxWidth().heightIn(min=90.dp,max=220.dp),
                style=MaterialTheme.typography.bodyLarge,contentFont=journalSerif,enabled=!busy)
        }
    }
}

// Both editors use one recovery path. Completing a wish elsewhere changes
// only the date, never the title, note or manually selected links.
@Composable internal fun CollectionEditor(kind:String,row:Keepsake?,records:List<RevisitRecord>,busy:Boolean,back:()->Unit,
    removed:Boolean,save:(Keepsake)->Unit,fields:@Composable (LongTextState, LongTextState, MutableState<String?>)->Unit) {
    val wish=kind=="wish"
    val label=if(wish)"小事" else "专题"
    val focus=androidx.compose.ui.platform.LocalFocusManager.current
    val id=rememberSaveable(row?.id){row?.id?:UUID.randomUUID().toString()}
    val titleState=rememberLongText("$kind/$id/title",row?.title.orEmpty())
    val noteState=rememberLongText("$kind/$id/note",row?.note.orEmpty())
    var title by titleState
    var note by noteState
    val candidates=remember(records){records.map{it.source.key}}
    val choice=rememberLinkChoice("$kind/$id",candidates,row?.recordKeys.orEmpty())
    val keys=choice.keys
    val iconState=rememberSaveable(id){mutableStateOf(row?.topicIcon)}
    var icon by iconState
    var linking by rememberSaveable(id){mutableStateOf(false)}
    val current=remember(row?.title,row?.note,row?.topicIcon,row?.createdAt){CollectionDetails(row)}
    var opened by rememberSaveable(id){mutableStateOf(current)}
    var copying by rememberSaveable(id){mutableStateOf(false)}
    val copyId=rememberSaveable(id){UUID.randomUUID().toString()}
    val review=titleState.unavailable || noteState.unavailable || (!removed && opened!=current)
    val changed=removed || icon != row?.topicIcon || title != row?.title.orEmpty() || note != row?.note.orEmpty() ||
        keys != row?.recordKeys.orEmpty()
    val exit=if(wish) wishEditorExit(changed,busy,back) else editExit(changed,busy,back)
    fun submit() {
        val target = when {
            removed && wish && row!=null -> Keepsake(copyId,kind,title.trim(),
                createdAt=row.createdAt.takeIf{it>0} ?: System.currentTimeMillis(),
                completedAt=row.completedAt,epochDay=row.epochDay)
            removed -> Keepsake(copyId,kind,title.trim())
            else -> row ?: Keepsake(id,kind,title.trim())
        }
        save(target.copy(topicIcon=icon,title=title.trim(),note=note.trim(),recordKeys=keys.toList()))
    }
    val heading=if(row!=null) "编辑$label" else if(wish) "想做的小事" else "新建专题"
    SummaryHeading(heading,exit) {
        ConfirmAction("保存",title.isNotBlank()&&!busy&&!choice.review&&!review){
            focus.clearFocus()
            if(removed)copying=true else submit()
        }
    }
    LazyColumn(Modifier.fillMaxSize().imePadding(),
        contentPadding=if(wish)personalInsets else PaddingValues(20.dp,16.dp,20.dp,28.dp),
        verticalArrangement=Arrangement.spacedBy(14.dp)) {
        item { Surface(shape=personalCard,color=CardPaper) { fields(titleState,noteState,iconState) } }
        linkedRecords(records,keys,busy,{focus.clearFocus();linking=true}){choice.change(keys-it)}
    }
    when {
        linking -> RevisitRecordPicker(records,keys.toSet(),true,{linking=false},owner="$kind/$id/pick"){choice.change(it);linking=false}
        choice.review -> choice.reviewPrompt()
        titleState.unavailable || noteState.unavailable -> {
            val accept={titleState.acknowledge();noteState.acknowledge()}
            JournalPrompt(accept,title={Text("${label}文字未能完整恢复，请重新核对")},
                confirmButton={TextButton(accept){Text("核对内容")}})
        }
        review && !busy -> {
            fun resolve(keepEdits:Boolean) {
                if(!keepEdits || versionOf(title)==opened.title) title=row?.title.orEmpty()
                if(!keepEdits || versionOf(note)==opened.note) note=row?.note.orEmpty()
                if(!keepEdits || icon==opened.icon) icon=row?.topicIcon
                opened=current
            }
            JournalPrompt({},title={Text("${label}信息已在别处更新")},
                confirmButton={TextButton({resolve(true)}){Text("保留我的修改")}},
                dismissButton={TextButton({resolve(false)}){Text("使用最新内容")}},canDismiss=false)
        }
        copying && removed -> JournalPrompt({copying=false},title={Text("原${label}已删除")},
            confirmButton={TextButton({copying=false;submit()},enabled=!busy){Text("另存为新$label")}},
            dismissButton={TextButton({copying=false}){Text("继续编辑")}})
    }
}
