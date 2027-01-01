package com.localdiary.android

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.*
import com.localdiary.android.data.DiaryEntry
import com.localdiary.android.data.Thought
import com.localdiary.android.data.Person
import com.localdiary.android.data.Visit
import com.localdiary.android.data.AnnualDate
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.flowOn
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

private val backupStamp = DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmmss", Locale.ROOT)
internal fun backupFileName(now: LocalDateTime = LocalDateTime.now()) =
    "日记备份-${now.format(backupStamp)}.zip"

internal suspend fun writeCompleteBackup(database: com.localdiary.android.data.DiaryDatabase,
    photos: com.localdiary.android.data.LocalPhotos, stream: java.io.OutputStream,
    history: android.content.SharedPreferences, estimated:Long=0L,
    update:(BackupProgress)->Unit={}, draftSnapshot:Map<String,*> = photos.draftPreferences.all,
    missingDraftMedia:Int=0, unreadableDrafts:Int=0, readBack:(()->java.io.InputStream)?=null): Long {
    val digest=java.security.MessageDigest.getInstance("SHA-256")
    var past=emptyMap<String,Long>()
    var baseline = emptyMap<String, String>()
    var keepsakeBaseline = emptyMap<String,String>()
    var artBaseline = emptyMap<String,String>()
    val job=currentCoroutineContext()[Job]
    val writer=BackupWriter(stream,estimated,job,update)
    java.security.DigestOutputStream(writer,digest).use { output ->
        exportJournal(database, photos, output, draftSnapshot = draftSnapshot, missingDraftMedia=missingDraftMedia,
            unreadableDrafts=unreadableDrafts, onHistorySnapshot={rows->
            past=rows.groupBy{it.parent}.mapValues{(_,items)->items.maxOf{it.savedAt}}
        }, onKeepsakeSnapshot = { keepsakeBaseline = keepsakeSignatures(it) },
            onWritingSnapshot = { artBaseline = it.artworkSignatures() }
        ) { entries, thoughts, people, visits, dates -> baseline = backupSignatures(entries, thoughts, people, visits, dates) }
    }
    val signature=android.util.Base64.encodeToString(digest.digest(),android.util.Base64.NO_WRAP)
    if(readBack!=null){
        job?.ensureActive()
        update(BackupProgress(0L, writer.count, true))
        job?.ensureActive()
        var next=0L
        val hash=readBack().contentHash { count ->
            job?.ensureActive()
            if(count>=next || count==writer.count){
                update(BackupProgress(count,writer.count,true))
                next=count+262144L
            }
        }
        check(hash==signature){"备份回读校验失败，请重新导出"}
    }
    job?.ensureActive()
    if(missingDraftMedia>0 || unreadableDrafts>0)return history.getLong("lastCompleteExport",0L)
    baseline=baseline.withVersions(past)
    return System.currentTimeMillis().also { stamp ->
        history.edit().putLong("lastCompleteExport", stamp).putString("baseline", JSONObject(baseline).toString())
            .putString("draftBaseline", JSONObject(draftSignatures(draftSnapshot)).toString())
            .putString("artBaseline",JSONObject(artBaseline).toString())
            .putString("keepsakeBaseline",JSONObject(keepsakeBaseline).toString()).apply()
    }
}

internal fun draftSignatures(snapshot: Map<String, *>): Map<String, String> {
    val digest = java.security.MessageDigest.getInstance("SHA-256")
    return snapshot.keys.map { it.removePrefix("chats/") }.distinct().associateWith { key ->
        val fields = JSONArray().put(snapshot[key] ?: JSONObject.NULL).put(snapshot["chats/$key"] ?: JSONObject.NULL)
        android.util.Base64.encodeToString(digest.digest(fields.toString().toByteArray(Charsets.UTF_8)), android.util.Base64.NO_WRAP)
    }
}

internal fun backupSignatures(entries: List<DiaryEntry>, thoughts: List<Thought>, people: List<Person> = emptyList(),
    visits: List<Visit> = emptyList(), dates: List<AnnualDate> = emptyList(), legacyThoughtCopyIds: Boolean = false): Map<String, String> {
    val digest = java.security.MessageDigest.getInstance("SHA-256")
    fun signature(vararg fields: Any?): String {
        val bytes = JSONArray(fields.toList()).toString().toByteArray(Charsets.UTF_8)
        return android.util.Base64.encodeToString(digest.digest(bytes), android.util.Base64.NO_WRAP)
    }
    return buildMap {
        for (d in dates) put("date/" + d.id, signature(d.archiveRow()))
        for (p in people) put("person/" + p.id, signature(p.archiveRow()))
        for (v in visits) put("visit/" + v.id, signature(v.archiveRow(v.reports)))
        for (e in entries) put("diary/" + e.id, signature(e.epochDay, e.createdAt, e.title, e.markdown,
            e.photoOffsets, e.photos, e.moods, e.latitude, e.longitude, e.placeName, e.placeGroup, *listOfNotNull(
                e.weather?.let { "weather=$it" },
                e.lettering.takeIf{it.isNotEmpty()}?.let{"lettering=$it"},
                e.comments.takeIf { it.isNotEmpty() }?.let { com.localdiary.android.data.PhotoReferences().encodeComments(it) }).toTypedArray()))
        for (t in thoughts) {
            val details = t.foodDetails
            val comments = t.comments.takeIf { it.isNotEmpty() }?.let { com.localdiary.android.data.PhotoReferences().encodeComments(it) }
            val next = details.nextOrder.takeIf(String::isNotEmpty)
            val category = details.drinkCategory
            val sugar = details.drinkSugar?.let { "sugar=${it.name}" }
            val temperature = details.drinkTemperature?.let { "temperature=${it.name}" }
            // A free-form order note can be exactly "MilkTea", "sugar=Three" or even
            // the encoded comments. Keep holes in the array whenever the old positions
            // are ambiguous. Plain notes and orders with both distinct text slots keep
            // their previous baseline.
            val hasOrder = next != null || category != null || sugar != null || temperature != null
            val distinctPair = next != null && category != null && !next.startsWith("[") && '=' !in category
            val needsSlots = hasOrder || (t.isFood && comments != null && details.recordedKind == com.localdiary.android.data.FoodKind.Drink)
            val fields = listOf(comments, next, category, sugar, temperature)
            val extras = if (needsSlots && !distinctPair && !legacyThoughtCopyIds) fields else fields.filterNotNull()
            put("moment/" + t.id, signature(t.createdAt, t.zoneId, t.text, t.isFood,
                details.foodKind?.name, details.shopName, details.drinkName, t.photos,
                t.mood, t.latitude, t.longitude, t.placeName, t.placeGroup, *extras.toTypedArray(),
                *listOfNotNull(t.dialogue.takeIf(String::isNotEmpty)?.let { JSONObject().put("dialogue", it) }).toTypedArray()))
        }
    }
}

internal fun changedRecords(current:Map<String,String>,baseline:JSONObject?):Int =
    current.count { (id, value) -> baseline?.optString(id) != value } +
        (baseline?.keys()?.asSequence()?.count { it !in current } ?: 0)

private fun Map<String,String>.withVersions(stamps:Map<String,Long>)=mapValues{(k,v)->
    if(k.startsWith("diary/"))stamps[k.removePrefix("diary/")]?.let{"$v#$it"}?:v else v
}

internal data class PendingBackup(val records: Int, val drafts: Pair<Int,Int>?, val artwork: Int) {
    val ready get() = records >= 0 && drafts != null && artwork >= 0
    val total get() = if (ready && drafts != null) records + drafts.first + drafts.second + artwork else 0
}

@Composable
internal fun pendingBackup(app:DiaryApplication,history:android.content.SharedPreferences,lastExport:Long):PendingBackup {
    // Defer large JSON baselines until the background collectors actually need them.
    fun baselineFor(key: String) = lazy { history.getString(key, null)?.let(::JSONObject) }
    val artChanges by remember(app, history, lastExport) {
        val artBaseline by baselineFor("artBaseline")
        combine(app.drinkArtPrefs().draftSnapshots(), app.cityArtPrefs().draftSnapshots()) { shops, cities ->
            changedRecords(artworkSignatures(shops, cities), artBaseline)
        }.flowOn(Dispatchers.Default)
    }.collectAsState(initial = -1)
    val draftChanges by remember(app, history, lastExport) {
        val draftBaseline by baselineFor("draftBaseline")
        app.photos.draftPreferences.draftSnapshots().map { snapshot ->
            val current = draftSignatures(snapshot)
            val changed = current.count { (key, value) -> draftBaseline?.optString(key) != value }
            val removed = draftBaseline?.keys()?.asSequence()?.count { it !in current } ?: 0
            changed to removed
        }.flowOn(Dispatchers.Default)
    }.collectAsState(initial = null)
    val changes by remember(app, history, lastExport) {
        val baseline by baselineFor("baseline")
        val keepsakeBaseline by baselineFor("keepsakeBaseline")
        val db = app.database
        combine(db.diaries().observeAll(), db.thoughts().observeAll(), db.thoughts().observeAll(true), db.personal().people(), db.personal().visits()) { diaries, moments, food, people, visits ->
            val all = moments + food
            backupSignatures(diaries, all, people, visits) to postcardOwners(diaries, all)
        }.combine(db.personal().dates()) { (records, owners), dates ->
            (records + backupSignatures(emptyList(), emptyList(), dates = dates)) to owners
        }.combine(db.versions().stamps()) { (records, owners), versions ->
            changedRecords(records.withVersions(versions.associate{it.parent to it.latest}),baseline) to owners
        }.combine(db.keepsakes().observe()) { (count, owners), rows ->
            count + changedRecords(keepsakeSignatures(rows.forBackup(owners)),keepsakeBaseline)
        }.flowOn(Dispatchers.Default)
    }.collectAsState(initial = -1)
    return PendingBackup(changes, draftChanges, artChanges)
}

@Composable
internal fun BackupControls(reviewDrafts:(()->Unit)?=null, openOriginal:((OriginalGap)->Unit)?=null) {
    val app = LocalContext.current.applicationContext as DiaryApplication
    val history = remember(app) { app.getSharedPreferences("backup-history", android.content.Context.MODE_PRIVATE) }
    val session = backupSession()
    val lastExport = session.lastExport
    val activity = androidx.activity.compose.LocalActivity.current
    DisposableEffect(session, activity) {
        onDispose { if (activity?.isChangingConfigurations != true) session.notice() }
    }
    val pending = pendingBackup(app,history,lastExport)
    val (changes,draftChanges,artChanges) = pending
    val hasBaseline=history.contains("baseline")
    val hasDraftBaseline=history.contains("draftBaseline")
    val busy = session.busy
    val message = session.message
    var incoming by rememberSaveable { mutableStateOf<android.net.Uri?>(null) }
    val progress = session.progress
    val completed = session.completed
    var askMissing by rememberSaveable { mutableStateOf(false) }
    var acceptedMissing by rememberSaveable { mutableStateOf<String?>(null) }
    val estimateRevision = session.estimateRevision
    val estimate by produceState<BackupEstimate?>(null,pending,lastExport,estimateRevision){
        value=null
        if(pending.ready) {
            value=try{estimateBackup(app.database,app.photos)}
                catch(e:CancellationException){throw e}
                catch(_:Exception){BackupEstimate(-1,0,null)}
        }
    }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        val approved = acceptedMissing
        acceptedMissing = null
        if (uri != null) session.export(uri, estimate?.bytes ?: 0L, approved)
    }
    val checkFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) session.inspect(uri)
    }
    val load = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && !session.busy) incoming = uri
    }
    fun pick(action: () -> Unit) {
        if (session.busy || incoming != null) return
        try {
            action()
        } catch (_: android.content.ActivityNotFoundException) {
            acceptedMissing = null
            session.notice("操作失败：找不到系统文件选择器")
        } catch (_: SecurityException) {
            acceptedMissing = null
            session.notice("操作失败：无法打开系统文件选择器")
        }
    }
    val missingCount=estimate?.missing?:0
    val unreadable=estimate?.unreadable?:0
    val partial=missingCount>0 || unreadable>0
    val lastDate=if(lastExport==0L)"尚未导出完整备份" else {
        val stamp=java.time.Instant.ofEpochMilli(lastExport).atZone(java.time.ZoneId.systemDefault())
        "上次备份  "+stamp.format(DateTimeFormatter.ofPattern("yyyy/M/d  HH:mm"))
    }
    val records=when{
        changes<0 -> "正在整理记录…"
        lastExport==0L -> "$changes 条记录"
        !hasBaseline -> "下次完整备份后开始统计"
        changes==0 -> "记录没有变化"
        else -> "$changes 条记录有变动"
    }
    val draftNote=draftChanges?.let{(added,removed)->
        listOfNotNull(
            if(added<=0)null else if(hasDraftBaseline)"$added 份草稿更新" else "$added 份草稿",
            if(removed>0)"$removed 份草稿已移除" else null
        ).joinToString(" · ").ifBlank{null}
    }
    val artNote = when {
        artChanges <= 0 -> null
        history.contains("artBaseline") -> "$artChanges 组图案有变动"
        else -> "$artChanges 组自定义图案"
    }
    BackupPanel(estimate,lastDate,listOfNotNull(records,draftNote,artNote).joinToString(" · "),progress,busy,completed,reviewDrafts,
        openOriginal=openOriginal, recheck=session::recheck) {
        session.notice()
        if(partial)askMissing=true else pick { acceptedMissing = null; save.launch(backupFileName()) }
    }
    if(askMissing && partial && estimate?.originals==null)MissingDraftSheet(missingCount,{askMissing=false},unreadable){
        acceptedMissing=estimate?.fingerprint
        askMissing=false
        pick { save.launch("部分-"+backupFileName()) }
    }
    if(progress==null && (busy || message.isNotBlank())) {
        PanelCard {
            PanelOption(if(busy)"正在检查文件…" else message.substringBefore('\n'),if(busy)"" else message.substringAfter('\n',""),
                if(!busy && !message.startsWith("操作失败"))JournalIcons.Check else JournalIcons.Folder)
            if(busy)LinearProgressIndicator(Modifier.fillMaxWidth(),color=Ink,trackColor=QuietSurface)
        }
    }
    val types=arrayOf("application/zip","application/x-zip-compressed","application/octet-stream")
    PanelCard {
        PanelOption("检查备份文件","",JournalIcons.Check,!busy){pick { checkFile.launch(types) }}
        PanelRule(65)
        PanelOption("从备份恢复","",JournalIcons.Folder,!busy){pick { load.launch(types) }}
    }
    var scopeInfo by rememberSaveable{mutableStateOf(false)}
    PanelCard {
        BackupReminder(history)
        PanelRule(65)
        PanelOption("完整备份包含什么","",JournalIcons.Stack){scopeInfo=true}
    }
    if(scopeInfo)BackupScopeSheet{scopeInfo=false}
    incoming?.let { uri->
        RestoreBackup(uri){result->
            incoming=null
            if(result!=null)session.notice(result)
        }
    }
}

@Composable internal fun ColumnScope.RestorePreviewContent(snapshot:ArchiveCount,choices:Map<String,RestoreChoice>,busy:Boolean,message:String,
    modifier:Modifier=Modifier,missing:Int=0,reading:Boolean=false,onReading:(Boolean)->Unit={},unreadable:Int=0,
    choose:(String,RestoreChoice)->Unit) {
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val conflicts = snapshot.visibleConflicts(choices)
    val remaining = conflicts.count { it.id !in choices }
    val separate = remember(snapshot) { snapshot.conflicts.filter { it.separateWhenCopied!=null }.groupBy { it.separateWhenCopied } }
    LaunchedEffect(message, snapshot) {
        if (message.isNotBlank()) list.scrollToItem(0)
    }
    LazyColumn(modifier, state = list, verticalArrangement=Arrangement.spacedBy(14.dp),contentPadding=PaddingValues(top=8.dp,bottom=24.dp)) {
        if (message.isNotBlank()) item {
            Text(message, Modifier.padding(horizontal = 12.dp), style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error)
        }
        item {
            PanelCard {
                Row(Modifier.padding(start=18.dp,end=12.dp,top=10.dp,bottom=8.dp),verticalAlignment=Alignment.CenterVertically) {
                    Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)){
                        Text("备份里的生活",style=MaterialTheme.typography.titleMedium)
                        QuietText(listOfNotNull(
                            "新增或补全 ${snapshot.total} 项".takeIf { snapshot.total > 0 },
                            "跳过 ${snapshot.skipped} 项".takeIf { snapshot.skipped > 0 },
                            "${conflicts.size} 项版本不同".takeIf { conflicts.isNotEmpty() }
                        ).joinToString(" · ").ifEmpty { "没有需要新增的内容" })
                    }
                    MemoryCompanion(Pose.Books,Modifier.width(90.dp))
                }
                val counts=listOf("日记" to snapshot.diaries,"碎碎念" to snapshot.thoughts,"吃喝" to snapshot.food,
                    "人物" to snapshot.people,"健康记录" to snapshot.visits,"生日与纪念日" to snapshot.dates,
                    "草稿" to snapshot.drafts,"草稿照片" to snapshot.draftImages,"收藏、专题、小事与信件等" to snapshot.keepsakes)
                    .filter{it.second>0}
                if(counts.isNotEmpty() || missing>0 || unreadable>0) {
                  PanelRule()
                  Column(Modifier.padding(horizontal=18.dp,vertical=12.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
                    counts.chunked(2).forEach { pair ->
                        Row(horizontalArrangement=Arrangement.spacedBy(24.dp)){
                            pair.forEach { (label,count)->
                                Row(Modifier.weight(1f),horizontalArrangement=Arrangement.spacedBy(8.dp),
                                    verticalAlignment=Alignment.CenterVertically){
                                    Text(label,Modifier.weight(1f,fill=false),style=MaterialTheme.typography.bodyMedium,color=SecondaryInk)
                                    Text(count.toString(),style=MaterialTheme.typography.titleSmall)
                                }
                            }
                        }
                    }
                    if(missing>0 || unreadable>0)MissingNote("这份备份未包含 ${draftGaps(missing,unreadable)}。",unreadable>0)
                  }
                }
            }
        }
        if(snapshot.hasReading)item {
            PanelCard {
                PanelOption("恢复偏好与自定义图案","写作日期、阅读位置、店铺图案和城市邮戳。已有图案保留本机版本。",JournalIcons.Bookmark,
                    trailing={JournalToggle(reading,onReading,enabled=!busy)})
            }
        }
        if(conflicts.isNotEmpty())item {
            PanelSection("版本不同", if (remaining == 0) "已选完" else "")
        }
        items(conflicts,key={it.id}) {conflict ->
            PanelCard {
                Column(Modifier.padding(17.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
                    Text(conflict.caption ?: conflict.day.format(searchDate),style=MaterialTheme.typography.titleMedium)
                    when {
                        conflict.separateWhenCopied == null -> QuietText(conflict.differences)
                        conflict.linkedReply -> QuietText("同一封信的回信")
                        else -> QuietText(conflict.differences.substringAfter(" · ") + "里的同一张照片")
                    }
                    for((label,preview) in listOf("本机版本" to conflict.localPreview,"备份版本" to conflict.backupPreview)) {
                        Row(horizontalArrangement=Arrangement.spacedBy(11.dp)){
                            Box(Modifier.padding(top=5.dp).size(8.dp).background(
                                if(label=="本机版本")Color(0xff89a8ba) else Color(0xff8eb0a3),CircleShape))
                            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)){
                                Text(label,style=MaterialTheme.typography.labelMedium,color=SecondaryInk)
                                Text(preview,style=MaterialTheme.typography.bodyMedium,fontFamily=journalSerif)
                            }
                        }
                    }
                    JournalSegments(RestoreChoice.entries.filter{conflict.allowCopy||it!=RestoreChoice.Both},
                        choices[conflict.id],{it.label},enabled=!busy){choose(conflict.id,it)}
                    if (choices[conflict.id] == RestoreChoice.Both) separate[conflict.id]?.let { attached ->
                        QuietText(when {
                            attached.none { it.linkedReply } -> "两份记录各自保留照片背面的留言"
                            attached.any { !it.linkedReply } -> "两份记录各自保留照片背面的留言和回信"
                            else -> "两封信各自保留回信"
                        })
                    }
                }
            }
        }
    }
    if (!busy && conflicts.size > 1 && remaining > 0) {
        Row(Modifier.fillMaxWidth().padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("还有 $remaining 项待选", Modifier.weight(1f),
                style = MaterialTheme.typography.labelMedium, color = SecondaryInk)
            TextButton(onClick = {
                // Conflict rows are always the final items. Skip choices already made and
                // wrap once so an overlooked record above is reachable from the bottom.
                val start = (list.layoutInfo.totalItemsCount - conflicts.size).coerceAtLeast(0)
                val here = if (list.canScrollForward) list.firstVisibleItemIndex - start else -1
                val next = conflicts.indices.firstOrNull { it > here && conflicts[it].id !in choices }
                    ?: conflicts.indexOfFirst { it.id !in choices }
                if (next >= 0) scope.launch { list.animateScrollToItem(start + next) }
            }) {
                Text("下一项", color = Ink)
                Spacer(Modifier.width(6.dp))
                JournalIcon(JournalIcons.Forward, null, Modifier.size(17.dp))
            }
        }
    }
}

internal fun keepsakeSignatures(rows: List<com.localdiary.android.data.Keepsake>): Map<String,String> {
    val digest=java.security.MessageDigest.getInstance("SHA-256")
    return rows.associate { it.id to android.util.Base64.encodeToString(digest.digest(it.archiveRow().toString().toByteArray()),android.util.Base64.NO_WRAP) }
}
