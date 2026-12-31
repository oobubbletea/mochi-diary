package com.localdiary.android

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.localdiary.android.data.*
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.*

internal fun previousKeys(rows:List<Keepsake>,id:String) = rows.filter {it.kind=="link" && it.recordKeys.firstOrNull()=="diary/$id"}
    .mapNotNull { it.recordKeys.getOrNull(1) }.distinct()

internal suspend fun DiaryDatabase.savePrevious(id:String,keys:List<String>) {
    val from="diary/$id"
    val dao=keepsakes()
    val old=dao.snapshot().filter {it.kind=="link" && it.recordKeys.firstOrNull()==from}
    for(key in keys.distinct()) {
        if(key==from || !key.startsWith("diary/") || old.any {it.recordKeys.last()==key}) continue
        val target=diaries().find(key.substringAfter('/')) ?: continue
        if(target.deletedAt==null) dao.save(Keepsake(UUID.randomUUID().toString(),"link","前情提要",recordKeys=listOf(from,key)))
    }
    old.filter {it.recordKeys.last() !in keys}.forEach {dao.delete(it.id)}
}

@Composable internal fun PreviousPicker(entries:List<DiaryEntry>,id:String,date:LocalDate,initial:List<String>,close:()->Unit,
    apply:(List<String>)->Unit) {
    val options=remember(entries,id,date) {revisitRecords(entries.filter {it.id!=id && it.epochDay<=date.toEpochDay()},emptyList())}
    RevisitRecordPicker(options,initial.toSet(),true,close,diaryOnly=true,select=apply)
}

@Composable internal fun StoryLinks(entry:DiaryEntry,entries:List<DiaryEntry>,open:(String)->Unit) {
    val app=LocalContext.current.applicationContext as DiaryApplication
    val rows by remember(app){app.database.keepsakes().observe()}.collectAsState(initial=emptyList())
    val key="diary/"+entry.id
    val previous=previousKeys(rows,entry.id)
    val next=rows.filter {it.kind=="link" && it.recordKeys.lastOrNull()==key}.map {it.recordKeys.first()}
    val visible=entries.filter {"diary/"+it.id in previous || "diary/"+it.id in next}
    if(visible.isNotEmpty()) Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
        visible.forEach { target ->
            val label=if("diary/"+target.id in previous) "前情提要" else "后续"
            Surface(onClick={open(target.id)},shape=personalCard,color=Paper) {
                Row(Modifier.fillMaxWidth().padding(16.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(14.dp)) {
                    Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                        Text(label+"  ·  "+LocalDate.ofEpochDay(target.epochDay).compactDate(),style=MaterialTheme.typography.labelMedium,color=SecondaryInk)
                        Text(target.markdown.diaryPreview().ifBlank {"查看这篇日记"},fontFamily=journalSerif,maxLines=2,overflow=TextOverflow.Ellipsis,style=MaterialTheme.typography.bodyMedium)
                    }
                    JournalIcon(JournalIcons.Forward,"打开"+label,Modifier.size(18.dp))
                }
            }
        }
    }
}
