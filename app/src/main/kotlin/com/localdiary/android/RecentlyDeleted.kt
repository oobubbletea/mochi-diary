package com.localdiary.android

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.localdiary.android.data.DeletedRecord
import com.localdiary.android.data.DiaryDatabase
import com.localdiary.android.data.LocalPhotos
import com.localdiary.android.data.restore
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import com.localdiary.android.data.retentionMillis
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

// A new editing session must not silently treat a different record as its
// baseline. The user can keep the local work without rolling back the original.
@Composable
internal fun ChangedDraft(
    database: DiaryDatabase, photos: LocalPhotos, id: String, diary: Boolean,
    revision: String, resume: (DraftSummary) -> Unit, back: () -> Unit
): Boolean {
    val store = (LocalContext.current.applicationContext as DiaryApplication).drafts
    val key = if (diary) id else "moment/$id"
    val draft = remember(key, revision) { store.readPair(key)?.body } ?: return false
    val baseline = draft.optString("baseVersion")
    if (baseline.isBlank() || baseline == revision) return false
    val save = rememberSaveOperation()
    androidx.activity.compose.BackHandler { if (!save.busy) back() }
    SummaryHeading("未保存的修改", { if (!save.busy) back() })
    val snippet = remember(draft) {
        draft.optString("body").diaryPreview().ifBlank { draft.optString("drink") }
            .trim().lineSequence().firstOrNull().orEmpty().let { if (it.codePointCount(0, it.length) > 48) it.take(it.offsetByCodePoints(0, 48)) + "…" else it }
    }
    RecoveryOffer("原记录已更新", save.error ?: snippet, JournalIcons.Pencil,
        "作为新草稿继续写", !save.busy && !store.isEditing(key)) {
        save.run("草稿暂时无法转存，请稍后重试") {
            resume(database.detachDraft(photos, id, diary, changedFrom = baseline))
        }
    }
    return true
}

// An editor, draft or reader may have been left open when another activity
// moved its source to the trash. Offer recovery right where it was opened.
@Composable
internal fun UnavailableRecord(database: DiaryDatabase, photos: LocalPhotos, id: String, diary: Boolean,
                               resume: (DraftSummary) -> Unit, back: () -> Unit) {
    val dao = database.trash()
    val save = key(id, diary) { rememberSaveOperation() }
    SummaryHeading("原记录", { if (!save.busy) back() })
    val stamp by key(dao, id, diary) {
        remember { dao.deletionStamp(id, diary) }.collectAsState(initial = Long.MIN_VALUE)
    }
    val deleted = stamp
    if (deleted == Long.MIN_VALUE) return
    val draftKey = if (diary) id else "moment/$id"
    val detached = deleted == null && photos.hasUnfinishedEntry(draftKey)
    var expired by remember(id, diary, deleted) { mutableStateOf(false) }
    val available = deleted != null && !expired && deleted > System.currentTimeMillis() - retentionMillis
    val title = when {
        available -> "原记录已移到最近删除"
        detached -> "原记录不在了，草稿还在"
        else -> "找不到这条记录"
    }
    val action = when {
        detached -> "作为新草稿继续写"
        available -> "恢复原记录"
        else -> null
    }
    RecoveryOffer(title, save.error.orEmpty(), JournalIcons.Folder, action, !save.busy) {
        save.run("暂时无法恢复，请重试") {
            if (deleted == null) resume(database.detachDraft(photos, id, diary))
            else expired = !dao.restore(id, diary, deleted)
        }
    }
}

@Composable
private fun RecoveryOffer(
    title: String, detail: String, icon: androidx.compose.ui.graphics.vector.ImageVector,
    action: String?, enabled: Boolean, onClick: () -> Unit
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = maxHeight * .16f),
            verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally
        ) {
            item { JournalEmptyState(title, detail, icon) }
            if (action != null) item {
                FilledTonalButton(
                    onClick = onClick, enabled = enabled, modifier = Modifier.heightIn(min = 46.dp),
                    colors = ButtonDefaults.filledTonalButtonColors(containerColor = Ink, contentColor = CardPaper)
                ) { Text(action) }
            }
        }
    }
}

@Composable
internal fun RecentlyDeleted(onBack: () -> Unit) {
    val app = LocalContext.current.applicationContext as DiaryApplication
    val dao = app.database.trash()
    val today=currentJournalDay()
    val rows by key(dao,today) {
        remember { dao.observe().map { records ->
            withContext(Dispatchers.IO) { records.map { dao.protectLetter(it,today) } }
        } }.collectAsState(initial = null)
    }
    val scope = rememberCoroutineScope()
    var pending by remember { mutableStateOf<String?>(null) }
    TrashList(rows, pending, onBack) { row ->
        if (pending != null) return@TrashList
        pending = row.kind + row.id
        scope.launch {
            val message = try {
                when {
                    row.kind !in listOf("日记","碎碎念","吃喝") -> app.database.restorePersonal(row)
                    dao.restore(row.id, row.kind=="日记", row.deletedAt) -> "已恢复到原来的日期"
                    else -> "记录已过期或已恢复"
                }
            } catch(e:kotlinx.coroutines.CancellationException) { throw e }
              catch(_:Exception) { "暂时无法恢复，请重试" }
              finally { pending=null }
            android.widget.Toast.makeText(app,message,android.widget.Toast.LENGTH_SHORT).show()
        }
    }
}

internal fun DeletedRecord.originalDate(): LocalDate? = when {
    epochDay != null -> LocalDate.ofEpochDay(epochDay)
    createdAt != null && zoneId != null -> Instant.ofEpochMilli(createdAt).atZone(ZoneId.of(zoneId)).toLocalDate()
    else -> null
}

internal data class TrashPreview(val row: DeletedRecord) {
    val day = row.originalDate()
    val label = listOfNotNull(row.kind,day?.compactDate()).joinToString(" · ")
    val body = (if(row.kind=="日记") row.preview.diaryPreview() else row.preview).ifBlank {
        if(row.photos.isEmpty()) "" else row.photos.size.toString()+" 个附件"
    }

    fun matches(terms: Map<String, DateTerm?>) = terms.all { (word, date) ->
        date?.matches(day) == true || row.kind.contains(word, true) || body.contains(word, true)
    }
}

@Composable
internal fun TrashList(rows: List<DeletedRecord>?, pending: String?, back: () -> Unit, restore: (DeletedRecord) -> Unit) {
    val photos = (LocalContext.current.applicationContext as DiaryApplication).photos
    val query = ArchiveHeading("最近删除", back, "搜索内容、类型或日期", !rows.isNullOrEmpty())
    val now by produceState(System.currentTimeMillis()) {
        while(true) { kotlinx.coroutines.delay(60_000); value=System.currentTimeMillis() }
    }
    val ready by key(rows) { produceState<List<TrashPreview>?>(null) {
        if(rows!=null) value=withContext(Dispatchers.Default) {
            rows.map(::TrashPreview)
        }
    } }
    val all = ready ?: return
    val active = all.filter { it.row.deletedAt > now - retentionMillis }
    val terms = remember(query) { recordSearchTerms(query) }
    val words = remember(terms) { terms.keys.toList() }
    val matches = remember(active,terms) { active.filter { it.matches(terms) } }
    val format = remember { DateTimeFormatter.ofPattern("M月d日 HH:mm").withZone(ZoneId.systemDefault()) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement=Arrangement.spacedBy(10.dp)) {
        if (active.isEmpty()) item {
            JournalEmptyState("最近删除是空的","删除的记录会保留 30 天，草稿除外。",JournalIcons.Folder)
        } else if (query.isEmpty()) item {
            Surface(shape=personalCard,color=CardPaper) {
                PaperScene(Stationery.Album,"暂存 30 天","手动删除的草稿无法恢复",
                    portrait={MemoryCompanion(Pose.Archive,Modifier.width(78.dp))})
            }
        } else if(matches.isEmpty()) item {
            JournalEmptyState("没找到这条记录","可以搜原来的日期，例如 11月28日。",JournalIcons.Search)
        }
        items(matches, key = { it.row.kind + it.row.id }) { item ->
            val row = item.row
            val expires = row.deletedAt + retentionMillis
            val urgent = expires - now <= 24*60*60*1000L
            Surface(shape=personalCard,color=CardPaper) {
                Row(Modifier.fillMaxWidth().padding(start=16.dp,end=10.dp,top=14.dp,bottom=14.dp),
                    verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                    if(row.kind!="就医" && row.kind!="身体情况")row.photos.firstOrNull()?.let {
                        PhotoThumbnail(photos,it,Modifier.size(48.dp).clip(journalFieldShape))
                    }
                    Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                    val labels = terms.filter { (word, date) ->
                        date?.matches(item.day) == true || row.kind.contains(word, true)
                    }.keys.toList()
                    Text(highlightMatches(item.label,labels),style=MaterialTheme.typography.labelMedium)
                        if (item.body.isNotBlank()) {
                        val at = words.map { item.body.indexOf(it,ignoreCase=true) }.filter { it >= 0 }.minOrNull() ?: 0
                        val start = (at-10).coerceAtLeast(0)
                            val snippet = if(start>0) "…"+item.body.substring(start) else item.body
                        Text(highlightMatches(snippet.take(120),words),fontFamily=if(row.kind=="吃喝") null else journalSerif,
                                style=MaterialTheme.typography.bodyMedium,maxLines=2,overflow=TextOverflow.Ellipsis)
                        }
                        Text(format.format(Instant.ofEpochMilli(expires))+" 到期",
                            style=MaterialTheme.typography.bodySmall,color=if(urgent)MaterialTheme.colorScheme.error else SecondaryInk)
                    }
                    FilledTonalButton({restore(row)}, enabled=pending==null,
                        colors=ButtonDefaults.filledTonalButtonColors(containerColor=Paper,contentColor=Ink),
                        contentPadding=PaddingValues(horizontal=15.dp,vertical=6.dp)) {
                        if(pending==row.kind+row.id) CircularProgressIndicator(Modifier.size(16.dp),strokeWidth=2.dp)
                        else Text("恢复")
                    }
                }
            }
        }
    }
}
