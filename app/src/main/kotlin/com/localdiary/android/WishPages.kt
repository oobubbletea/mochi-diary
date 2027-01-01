package com.localdiary.android

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.room.withTransaction
import com.localdiary.android.data.DiaryDatabase
import com.localdiary.android.data.Keepsake
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

// Wishes saved before the date picker only have a device-local timestamp.
internal fun Keepsake.wishDay(zone: ZoneId = ZoneId.systemDefault()): LocalDate? {
    if (kind != "wish" || completedAt == null) return null
    return epochDay?.let(LocalDate::ofEpochDay) ?: Instant.ofEpochMilli(completedAt).atZone(zone).toLocalDate()
}

internal fun Keepsake.withWishDay(day: LocalDate?, now: ZonedDateTime = ZonedDateTime.now()): Keepsake {
    require(kind == "wish")
    if (day == null) return copy(completedAt = null, epochDay = null)
    require(day <= now.toLocalDate())
    val stamp = when {
        day == wishDay(now.zone) -> completedAt
        day == now.toLocalDate() -> now.toInstant().toEpochMilli()
        else -> day.atTime(12, 0).atZone(now.zone).toInstant().toEpochMilli()
    }
    return copy(completedAt = stamp, epochDay = day.toEpochDay())
}

// The detail page can change the date or add links. A draft may have attached another
// diary while the picker was open. Do not upsert a stale snapshot or resurrect a deletion.
internal suspend fun DiaryDatabase.updateWishDetail(before: Keepsake, next: Keepsake) = withTransaction {
    require(before.kind == "wish" && next.kind == "wish" && before.id == next.id)
    val current = keepsakes().find(before.id)
    if (current == null || current.kind != "wish" || current.createdAt != before.createdAt ||
        current.completedAt != before.completedAt || current.epochDay != before.epochDay) throw RecordChanged()
    val added = next.recordKeys - before.recordKeys.toHashSet()
    if (added.isNotEmpty()) keepsakes().checkNewLinks(added - current.recordKeys.toHashSet())
    val updated = current.copy(completedAt = next.completedAt, epochDay = next.epochDay,
        recordKeys = if (added.isEmpty()) current.recordKeys else (current.recordKeys + added).distinct())
    if (updated != current) keepsakes().save(updated)
}

@Composable private fun WishHeader(row:Keepsake?, enabled:Boolean=true, changeDay:(()->Unit)?=null) {
    val finished=row?.wishDay()
    val day=row?.let {localDay(it.createdAt)} ?: LocalDate.now()
    if(finished==null) PaperScene(Stationery.Wish,day.format(fullDateFormat),"",large=true)
    else PaperScene(Stationery.Done,"已完成",finished.compactDate(),
        if (changeDay == null) Modifier else Modifier.clickable(enabled = enabled, onClickLabel = "修改完成日期",
            role = Role.Button, onClick = changeDay),
        large=true, action=changeDay!=null)
}

@Composable internal fun WishEditor(row:Keepsake?,records:List<RevisitRecord>,busy:Boolean,back:()->Unit,removed:Boolean=false,save:(Keepsake)->Unit) {
    CollectionEditor("wish",row,records,busy,back,removed,save) { title,note,_ ->
        Column {
            WishHeader(row)
            Column(Modifier.padding(horizontal=20.dp,vertical=12.dp)) {
                RecordInput(title.value,{title.value=it},"想做什么？",Modifier.fillMaxWidth().padding(vertical=10.dp),
                    style=MaterialTheme.typography.titleLarge,maxLines=3,enabled=!busy)
                HorizontalDivider(color=Hairline.copy(alpha=.7f))
                RecordInput(note.value,{note.value=it},"想再多写几句吗？（选填）",
                    Modifier.fillMaxWidth().padding(vertical=16.dp).heightIn(min=90.dp,max=230.dp),
                    style=MaterialTheme.typography.bodyLarge,contentFont=journalSerif,enabled=!busy)
            }
        }
    }
}

@Composable internal fun wishEditorExit(changed:Boolean,busy:Boolean,back:()->Unit):()->Unit {
    var discard by rememberSaveable{mutableStateOf(false)}
    val focus=LocalFocusManager.current
    guardProfileReturn(changed,busy)
    if(discard) JournalPrompt({discard=false},title={Text("放弃这次修改？")},
        confirmButton={TextButton({discard=false;back()}){Text("放弃")}},
        dismissButton={TextButton({discard=false}){Text("继续写")}})
    return {
        if(!busy) {
            if(changed) {
                focus.clearFocus()
                discard=true
            } else back()
        }
    }
}

internal fun LazyListScope.linkedRecords(records:List<RevisitRecord>,keys:List<String>,busy:Boolean,
                                         pick:()->Unit,unlink:(String)->Unit) {
    item {
        Surface(onClick=pick,enabled=!busy,color=CardPaper,shape=personalCard) {
            Row(Modifier.fillMaxWidth().padding(horizontal=20.dp,vertical=16.dp),
                verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                    Text("关联记录",style=MaterialTheme.typography.titleSmall)
                    if(keys.isNotEmpty()) QuietText("已选 ${keys.size} 条")
                }
                Surface(shape=CircleShape,color=QuietSurface) {
                    JournalIcon(JournalIcons.Plus,null,Modifier.padding(9.dp).size(18.dp),tint=Ink)
                }
            }
        }
    }
    val index=if(keys.isEmpty())emptyMap() else records.associateBy {it.source.key}
    items(keys,key={it}) {key ->
        val record=index[key]
        Surface(shape=personalCard,color=CardPaper) {
            val action:@Composable ()->Unit={IconButton({unlink(key)},enabled=!busy){JournalIcon(JournalIcons.Close,"取消关联",Modifier.size(18.dp))}}
            if(record!=null) TopicRecordPreview(record,trailing=action)
            else Row(Modifier.padding(16.dp),verticalAlignment=Alignment.CenterVertically){Text("原记录暂不可用",Modifier.weight(1f),color=SecondaryInk);action()}
        }
    }
}

@Composable internal fun WishDetail(row:Keepsake,records:List<RevisitRecord>,busy:Boolean,open:(String,Boolean)->Unit,
    back:()->Unit,edit:()->Unit,save:(Keepsake,()->Unit)->Unit,remove:()->Unit) {
    guardProfileReturn(false,busy)
    var deleting by rememberSaveable(row.id){mutableStateOf(false)}
    var invite by rememberSaveable(row.id){mutableStateOf(false)}
    var linkingDay by rememberSaveable(row.id,row.completedAt){mutableStateOf<Long?>(null)}
    var calendar by rememberSaveable(row.id,row.completedAt){mutableStateOf(false)}
    var changingDay by rememberSaveable(row.id,row.completedAt){mutableStateOf(false)}
    val available=remember(records,row.recordKeys){records.filterNot {it.source.key in row.recordKeys}}
    val completed=row.wishDay()
    if(changingDay && completed!=null) ThoughtCalendarSheet(completed,records.map{it.source.date}.toSet(),
        {changingDay=false},title="完成日期",latest=currentJournalDay()) { day ->
        changingDay=false
        val now=ZonedDateTime.now()
        if(!busy && day<=now.toLocalDate()) {
            val next=row.withWishDay(day,now)
            if (next!=row) {
                save(next) { invite=true }
            }
        }
    }
    if(calendar && completed!=null) ThoughtCalendarSheet(completed,available.map{it.source.date}.toSet(),{calendar=false},"关联哪天的记录") {
        calendar=false;linkingDay=it.toEpochDay()
    }
    linkingDay?.let { epoch ->
        val day=LocalDate.ofEpochDay(epoch)
        val candidates=available.filter{it.source.date==day}
        if(candidates.isEmpty()) JournalOptionsSheet(day.compactDate(),{linkingDay=null}) {
            JournalEmptyState("这天没有可添加的记录","已关联的记录不会重复出现。",JournalIcons.Calendar)
            JournalChoiceRow("换一天",icon=JournalIcons.Calendar){linkingDay=null;calendar=true}
        } else RevisitRecordPicker(candidates,emptySet(),true,{if(!busy)linkingDay=null},
            requireChoice=true,owner="wish/${row.id}/day/$epoch",busy=busy){ picked->
            // Keep the live selection and search until the database accepts every link.
            save(row.copy(recordKeys=(row.recordKeys+picked).distinct())) {
                linkingDay=null
                invite=false
            }
        }
        return
    }
    val linked=remember(records,row.recordKeys){collectionRecords(row,records)}
    SummaryHeading("想做的小事",{if(!busy)back()}){
        DeleteAction("删除小事",!busy){deleting=true}
        RaisedIconAction(edit,enabled=!busy){JournalIcon(JournalIcons.Pencil,"编辑")}
    }
    LazyColumn(Modifier.fillMaxSize(),contentPadding=personalInsets,verticalArrangement=Arrangement.spacedBy(12.dp)){
        item {
            Surface(shape=personalCard,color=CardPaper) {
                Column {
                    WishHeader(row,enabled=!busy) { changingDay=true }
                    Column(Modifier.fillMaxWidth().padding(20.dp),verticalArrangement=Arrangement.spacedBy(14.dp)) {
                        Text(row.title,style=MaterialTheme.typography.titleLarge)
                        if(row.note.isNotBlank()) Text(row.note,fontFamily=journalSerif,style=MaterialTheme.typography.bodyLarge)
                        HorizontalDivider(color=Hairline.copy(alpha=.65f))
                        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                            if(row.completedAt!=null) QuietText(localDay(row.createdAt).compactDate()+" 记下")
                            Spacer(Modifier.weight(1f))
                            if(row.completedAt==null) Button({
                                val now=ZonedDateTime.now()
                                save(row.withWishDay(now.toLocalDate(),now)) { invite=true }
                            },enabled=!busy,
                                colors=ButtonDefaults.buttonColors(containerColor=Ink,contentColor=CardPaper)){
                                JournalIcon(JournalIcons.Check,null,Modifier.size(17.dp))
                                Spacer(Modifier.width(6.dp));Text("我做到了")
                            } else TextButton({save(row.withWishDay(null)) { invite=false }},enabled=!busy){Text("重新放回想做")}
                        }
                    }
                }
            }
        }
        if(invite && completed!=null)item {
            Surface(shape=personalCard,color=CardPaper){
                Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    Text("要把这一天也收进来吗？",style=MaterialTheme.typography.titleSmall)
                    val count=available.count{it.source.date==completed}
                    LocalShortcuts.current?.let { actions ->
                        JournalChoiceRow("写一篇日记",icon=JournalIcons.Diary,enabled=!busy) {
                            actions.start(RecordStart(day=completed,wish=row.id))
                        }
                    }
                    if(count>0) JournalChoiceRow(completed.compactDate(),"有 $count 条记录可以关联",JournalIcons.Calendar,enabled=!busy){linkingDay=completed.toEpochDay()}
                    Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                        TextButton({calendar=true},enabled=!busy){Text("关联其他日期")}
                        TextButton({invite=false}){Text("先跳过",color=SecondaryInk)}
                    }
                }
            }
        }
        if(completed!=null && !invite)item {
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                PersonalLabel(if(row.recordKeys.isEmpty()) "关联记录" else "关联记录 · ${row.recordKeys.size}")
                Spacer(Modifier.weight(1f))
                IconButton({invite=true},enabled=!busy) {
                    JournalIcon(JournalIcons.Plus,"写日记或关联记录",Modifier.size(19.dp))
                }
            }
        } else if(row.recordKeys.isNotEmpty())item{PersonalLabel("关联记录 · ${row.recordKeys.size}")}
        items(linked,key={it.source.key}){record->
            Surface(color=CardPaper,shape=personalCard) {
                Box(Modifier.revisitActions(record,!busy) { open(record.source.key.substringAfter('/'),record.source.type=="日记") }) {
                    TopicRecordPreview(record)
                }
            }
        }
        if(row.recordKeys.size>linked.size)item {QuietText("${row.recordKeys.size-linked.size} 条原记录暂不可用")}
    }
    if(deleting) ConfirmWishRemoval({deleting=false}) { deleting=false; if(!busy)remove() }
}

@Composable internal fun ConfirmWishRemoval(cancel:()->Unit,remove:()->Unit) =
    RemovePrompt("删除这件小事？","关联的原记录会保留。",cancel,remove)
