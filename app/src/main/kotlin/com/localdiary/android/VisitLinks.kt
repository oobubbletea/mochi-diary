package com.localdiary.android

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.localdiary.android.data.DiaryDatabase
import com.localdiary.android.data.DiaryEntry
import com.localdiary.android.data.Visit
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable internal fun VisitDiaryPicker(db:DiaryDatabase,token:String,day:Long,endDay:Long?,keys:List<String>,
    close:()->Unit,select:(List<String>)->Unit) {
    val loaded by remember(db) { db.diaries().observeAll() }.collectAsState(initial=null)
    val entries=loaded ?: return
    val rows=remember(entries) { revisitRecords(entries,emptyList()) }
    val active=remember(rows) { rows.mapTo(hashSetOf()) { it.source.key } }
    // Keep references to diaries in the recycle bin, but don't offer to open them.
    RevisitRecordPicker(rows,keys.filterTo(linkedSetOf()) { it in active },true,close,
        diaryOnly=true,owner="health-picker/$token",diaryDay=LocalDate.ofEpochDay(day),
        diaryUntil=endDay?.let(LocalDate::ofEpochDay)) { picked ->
        select((keys.filterNot { it in active } + picked).distinct())
    }
}

@Composable internal fun LinkedVisitDiaries(app:DiaryApplication,keys:List<String>) {
    val db=LocalAnnualDatabase.current ?: app.database
    val entries by remember(db) { db.diaries().observeAll() }.collectAsState(initial=emptyList())
    val linked=remember(entries,keys) {
        val ids=keys.toHashSet()
        entries.filter { "diary/"+it.id in ids }
    }
    LinkedDiaryRows(app,linked)
}

@Composable internal fun MomentDiaryLinks(id:String,entries:List<DiaryEntry>) {
    val app=LocalContext.current.applicationContext as DiaryApplication
    val linked by produceState(emptyList<DiaryEntry>(),id,entries) {
        value=withContext(Dispatchers.Default) { entries.filter { it.markdown.citesMoment(id) } }
    }
    if(linked.isNotEmpty()) {
        QuietText("引用这条记录的日记")
        LinkedDiaryRows(app,linked)
    }
}

@Composable private fun LinkedDiaryRows(app:DiaryApplication,rows:List<DiaryEntry>) {
    var opened by rememberSaveable { mutableStateOf<String?>(null) }
    for(entry in rows) key(entry.id) {
        val title=LocalDate.ofEpochDay(entry.epochDay).compactDate()
        val summary=remember(entry.markdown) { entry.markdown.diaryPreview().trim() }
        ReferenceRow(title,summary,open={opened=entry.id})
    }
    rows.firstOrNull { it.id==opened }?.let { entry ->
        val close={opened=null}
        JournalFullScreen(close) {
            DiaryReader(entry,app.photos,rememberLazyListState(),null,false,{},close,null)
        }
    }
}

@Composable private fun ReferenceRow(label:String,summary:String,health:Boolean=false,remove:(()->Unit)?=null,open:()->Unit) {
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
        Row(Modifier.weight(1f).clickable(onClick=open).padding(vertical=12.dp),
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            JournalIcon(if(health) JournalIcons.Heart else JournalIcons.Diary,
                null,Modifier.size(18.dp),tint=SecondaryInk)
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)) {
                QuietText(label)
                if(summary.isNotBlank()) Text(summary,style=MaterialTheme.typography.bodyMedium,
                    maxLines=2,overflow=TextOverflow.Ellipsis)
            }
            if(remove==null) JournalIcon(JournalIcons.Forward,null,Modifier.size(16.dp),tint=SecondaryInk)
        }
        if(remove!=null) IconButton(remove) { JournalIcon(JournalIcons.Close,"取消关联$label",Modifier.size(18.dp)) }
    }
}

@Composable internal fun rememberDiaryVisits():List<Visit> {
    val app=LocalContext.current.applicationContext as DiaryApplication
    val db=LocalAnnualDatabase.current ?: app.database
    val visits by remember(db) { db.personal().visits() }.collectAsState(initial=emptyList())
    return visits
}

@Composable internal fun ReaderVisitLinks(id:String,day:LocalDate?=null) {
    val visits=rememberDiaryVisits()
    VisitReferenceRows(remember(visits,id){ visits.filter { "diary/$id" in it.diaryKeys } },day=day)
}

internal fun Visit.referenceLabel() = (if(selfRecorded) "身体情况" else "就医记录")+" · "+healthDateLabel(day,endDay,ongoing)

@Composable internal fun VisitReferenceRows(rows:List<Visit>,remove:((Visit)->Unit)?=null,day:LocalDate?=null) {
    var opened by rememberSaveable { mutableStateOf<String?>(null) }
    for(v in rows) key(v.id) {
        ReferenceRow(v.referenceLabel(),v.summaryFor(day),true,remove?.let { action -> {action(v)} }) { opened=v.id }
    }
    rows.firstOrNull { it.id==opened }?.let { visit ->
        val app=LocalContext.current.applicationContext as DiaryApplication
        val close={opened=null}
        JournalFullScreen(close) { VisitDetail(app,visit,close,null,null) }
    }
}

@Composable internal fun VisitTrayPicker(rows:List<Visit>,day:LocalDate?,linked:Set<String>,
    close:()->Unit,toggle:(Visit)->Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf(VisitFilter.All) }
    val terms=remember(query){ recordSearchTerms(query) }
    val today=currentJournalDay()
    val hits=rememberVisitHits(rows,filter,terms,today)
    val sorted=remember(hits,day,today) { hits?.sortedBy { !it.visit.covers(day,today) } }
    JournalFullScreen(close,background=Paper) {
        PanelHeading("健康记录",close)
        VisitSearchBar(query,{query=it},false,filter,{filter=it})
        if(sorted!=null && sorted.isEmpty()) JournalEmptyState("没有匹配的健康记录","",JournalIcons.Heart)
        key(query,filter) {
            LazyColumn(Modifier.weight(1f),contentPadding=PaddingValues(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                items(sorted.orEmpty(),key={it.visit.id}) { hit ->
                    val v=hit.visit
                    JournalChoiceRow(v.referenceLabel(),hit.context ?: v.summaryFor(day),JournalIcons.Heart,v.id in linked) {toggle(v)}
                }
            }
        }
    }
}

@Composable internal fun VisitTrayItem(v:Visit,day:LocalDate?,linked:Boolean,toggle:(Visit)->Unit) {
    JournalChoiceRow(v.referenceLabel(),v.summaryFor(day),JournalIcons.Heart,linked) {toggle(v)}
}
