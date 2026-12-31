package com.localdiary.android

import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.Image
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.ViewModelProvider
import com.localdiary.android.data.*
import kotlinx.coroutines.*
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import androidx.compose.ui.text.style.TextOverflow
import java.util.UUID

private val visitActionPadding = PaddingValues(vertical = 8.dp)

private val temperaturePattern = Regex("[1-9][0-9]([.,，。][0-9])?")

internal fun bodyTemperatureTenths(text: String): Int? {
    val value = text.trim()
    if (!temperaturePattern.matches(value)) return null
    return value.take(2).toInt() * 10 + if (value.length == 4) value.last().digitToInt() else 0
}

internal fun Int.temperatureText() = (this / 10).toString() + "." + (this % 10)
internal val Visit.temperatureLabel get() = temperatureTenths?.let { it.temperatureText() + " ℃" }
internal val Visit.healthSummary get() = note.ifBlank {
    temperatureLabel?.let { "体温 $it" } ?: result.ifBlank { "身体情况" }
}

internal fun healthDateLabel(day:Long,endDay:Long?,ongoing:Boolean=false):String {
    val start=LocalDate.ofEpochDay(day)
    if(ongoing) return start.compactDate()+" 至今"
    if(endDay==null) return start.compactDate()
    val end=LocalDate.ofEpochDay(endDay)
    val tail=when {
        start.year!=end.year -> end.format(fullDateFormat)
        start.month!=end.month -> "${end.monthValue}月${end.dayOfMonth}日"
        else -> "${end.dayOfMonth}日"
    }
    val head=if(start.year!=end.year) start.format(fullDateFormat) else start.compactDate()
    return "$head – $tail"
}

@Composable
private fun HealthDate(self: Boolean, day: Long, action: Boolean = false, endDay:Long?=null, ongoing:Boolean=false) {
    val label=when {
        ongoing && !action -> "持续中 · 第${(currentJournalDay().toEpochDay()-day).coerceAtLeast(0)+1}天"
        (endDay!=null || ongoing) && action -> "开始日期"
        self -> "记录日期"
        else -> "就医日期"
    }
    val value=if(action || (endDay==null && !ongoing)) LocalDate.ofEpochDay(day).format(fullDateFormat)
        else healthDateLabel(day,endDay,ongoing)
    if (self) {
        PaperScene(Stationery.Health, label, value, action = action) {
            MemoryCompanion(Pose.Water, Modifier.width(72.dp))
        }
    } else {
        PaperScene(Stationery.Health, label, value, action = action)
    }
}

@Composable
internal fun TemperatureLine(value: String, enabled: Boolean, change: (String) -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("体温", color = SecondaryInk, style = MaterialTheme.typography.labelMedium)
        BasicTextField(value, change, Modifier.weight(1f).padding(horizontal = 8.dp)
            .onFocusChanged { focused = it.isFocused }.semantics { contentDescription = "体温（摄氏度）" }, enabled = enabled, singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = Ink, textAlign = androidx.compose.ui.text.style.TextAlign.End),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
            cursorBrush = SolidColor(Clay), decorationBox = { field ->
                Box(Modifier.heightIn(min = 40.dp), contentAlignment = Alignment.CenterEnd) {
                    if (value.isEmpty()) Text("选填", color = SecondaryInk, style = MaterialTheme.typography.bodyMedium)
                    field()
                }
            })
        Text("℃", color = SecondaryInk, style = MaterialTheme.typography.bodyMedium)
    }
    val typing = focused && (value.length == 1 && value[0] in '1'..'9' ||
        value.length == 3 && value.last() in ".,，。" && bodyTemperatureTenths(value.take(2)) != null)
    if (!typing && value.isNotBlank() && bodyTemperatureTenths(value) == null) {
        Text("请输入体温，例如 37.8", color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(bottom = 8.dp))
    }
}

@Composable internal fun VisitProgress(label: String) {
    BackHandler { }
    Column(Modifier.fillMaxSize(),verticalArrangement=Arrangement.spacedBy(14.dp,Alignment.CenterVertically),
        horizontalAlignment=Alignment.CenterHorizontally) {
        Text(label)
        LinearProgressIndicator()
    }
}

@Composable internal fun VisitScreen(app: DiaryApplication, initialVisit: String? = null, calendarDay: Long? = null, back: () -> Unit) {
    val dao = (LocalAnnualDatabase.current ?: app.database).personal()
    val visits by key(dao) { remember { dao.visits() }.collectAsState(initial = null) }
    var selected by rememberSaveable(initialVisit) { mutableStateOf(initialVisit) }
    var editing by rememberSaveable { mutableStateOf(false) }
    var matchedDay by rememberSaveable { mutableStateOf<Long?>(null) }
    var previous by rememberSaveable {mutableStateOf<String?>(null)}
    var openReportAlbum by rememberSaveable { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val keyboard = LocalFocusManager.current
    var search by remember(dao) { mutableStateOf<String?>(null) }
    var filter by remember(dao) { mutableStateOf(VisitFilter.All) }
    var focusSearch by remember(dao) { mutableStateOf(false) }
    val query = search
    val terms = remember(query) { recordSearchTerms(query.orEmpty()) }
    val words = remember(terms) { terms.keys.toList() }
    val results = remember(terms,filter,query==null) { LazyListState() }
    val today=currentJournalDay()
    val hits = rememberVisitHits(visits,filter,terms,today)
    val id = selected
    if (id != null) {
        val creating = id=="new" || id=="new-body"
        // Keep the route while Room reloads. A restored editor has not yet
        // registered its own Back handler or its discard confirmation.
        if (visits==null && (!creating || previous!=null)) {
            guardProfileReturn(false,true)
            VisitProgress("正在读取健康记录")
            return
        }
        val existing = visits?.find { it.id == id }
        // The active editor owns its input even if another window removes
        // the record. Keep only its route here, never a cached health record.
        var logDay by rememberSaveable(id) { mutableStateOf<Long?>(null) }
        val picked = logDay
        if (picked!=null) key(id,picked) {
            VisitDayEditor(app,existing,picked) { logDay=null }
        } else if (creating || editing) key(id) {
            val self = rememberSaveable { existing?.selfRecorded ?: (id=="new-body") }
            VisitEditor(app,existing,openReportAlbum, {
                editing=false; openReportAlbum=false; selected=previous;previous=null
            },visits?.find{it.id==previous}, self=self, editingId=id.takeUnless { creating }, previousId=previous)
        } else if (existing != null) VisitDetail(app,existing,{selected=null},{editing=true},{openReportAlbum=true; editing=true},
            calendarDay=if(existing.id==initialVisit) calendarDay else matchedDay,openDay={logDay=it}) {previous=existing.id;selected="new"}
        else LaunchedEffect(id) {
            editing=false; openReportAlbum=false; selected=null; previous=null
        }
        return
    }
    if (initialVisit != null) {
        LaunchedEffect(initialVisit) { back() }
        return
    }
    if (query==null) FeatureTip(Tip.Health)
    SummaryHeading("健康记录",{
        if (query==null) back() else {
            keyboard.clearFocus()
            search=null
            filter=VisitFilter.All
        }
    }) {
        if (query==null && !visits.isNullOrEmpty()) RaisedIconAction({ focusSearch=true; search="" }) {
            JournalIcon(JournalIcons.Search,"搜索健康记录")
        }
    }
    if (query!=null) VisitSearchBar(query,{search=it},focusSearch,filter) { filter=it }
    if (hits==null) return
    val months = remember(hits) { hits.sortedByDescending { it.displayDay }.groupBy { YearMonth.from(LocalDate.ofEpochDay(it.displayDay)) } }
    LazyColumn(state=if(query==null) listState else results,contentPadding=personalInsets,verticalArrangement=Arrangement.spacedBy(9.dp)) {
        if (query==null && android.os.Build.VERSION.SDK_INT >= 34) item {
            Surface(shape=personalCard,color=CardPaper) { HealthAccessRow() }
        }
        if (query==null) item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                listOf("记身体情况" to "new-body", "记一次就医" to "new").forEach { (title, route) ->
                    Surface(onClick = { selected = route }, modifier = Modifier.weight(1f),
                        shape = personalCard, color = CardPaper) {
                        Row(Modifier.heightIn(min = 54.dp).padding(horizontal = 8.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(7.dp, Alignment.CenterHorizontally),
                            verticalAlignment = Alignment.CenterVertically) {
                            JournalIcon(if (route == "new-body") JournalIcons.Heart else JournalIcons.Calendar,
                                null, Modifier.size(20.dp))
                            Text(title, style = MaterialTheme.typography.titleSmall)
                        }
                    }
                }
            }
        }
        if (query!=null && hits.isEmpty()) item { EmptyMessage("没有找到健康记录") }
        if (query==null && hits.isEmpty()) item {
            Column(Modifier.fillMaxWidth().padding(top = 42.dp), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                MemoryCompanion(Pose.Water, Modifier.width(96.dp))
                QuietText("还没有健康记录")
            }
        }
        for ((month, rows) in months) {
            item(key="month/"+month) { PersonalLabel(month.year.toString()+" 年 "+month.monthValue+" 月") }
            items(rows,key={it.visit.id}) { hit ->
                val (v,context)=hit
                val date=LocalDate.ofEpochDay(hit.displayDay)
                Surface(onClick={keyboard.clearFocus();focusSearch=false;editing=false;matchedDay=hit.logDay;selected=v.id},shape=personalCard,color=CardPaper) {
                    Row(Modifier.fillMaxWidth().padding(horizontal=16.dp,vertical=14.dp),
                        horizontalArrangement=Arrangement.spacedBy(16.dp),verticalAlignment=Alignment.CenterVertically) {
                        Column(horizontalAlignment=Alignment.CenterHorizontally,modifier=Modifier.widthIn(min=33.dp)) {
                            Text(date.dayOfMonth.toString(),style=MaterialTheme.typography.headlineSmall)
                            Text(date.format(DateTimeFormatter.ofPattern("EEE",java.util.Locale.CHINA)),style=MaterialTheme.typography.bodySmall,color=SecondaryInk)
                        }
                        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)) {
                            Text(highlightMatches(hit.title.searchExcerpt(words),words), maxLines = 2,
                                overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
                            if (context!=null) Text(highlightMatches(context,words),maxLines=2,
                                overflow=TextOverflow.Ellipsis,style=MaterialTheme.typography.bodyMedium)
                            val meta = if (v.selfRecorded) {
                                listOfNotNull("身体情况", v.temperatureLabel?.takeIf { hit.showInitialTemperature && v.note.isNotBlank() },
                                    v.reports.size.takeIf { it > 0 }?.let { "$it 个附件" })
                            } else {
                                listOf("就医".takeIf { v.hospital.isBlank() && v.department.isBlank() }.orEmpty(),
                                    v.hospital, v.department, if (v.reports.isEmpty()) "" else v.reports.size.toString()+" 份报告")
                            }
                            val duration=if(v.ongoing) "持续中 · 第${(v.through(today)-v.day).coerceAtLeast(0)+1}天"
                                else v.endDay?.let { "至"+LocalDate.ofEpochDay(it).compactDate()+" · 共${it-v.day+1}天" }
                            Text(highlightMatches((listOfNotNull(duration)+meta).filter(String::isNotBlank).joinToString(" · "),words), color = SecondaryInk,
                                maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall.copy(
                                    lineBreak = androidx.compose.ui.text.style.LineBreak.Heading))
                        }
                    }
                }
            }
        }
    }
}

@Composable internal fun VisitDetail(app: DiaryApplication,v: Visit,back: ()->Unit,edit: (()->Unit)?,addPhoto: (()->Unit)?,
    calendarDay:Long?=null,openDay:((Long)->Unit)?=null,again:(()->Unit)?=null) {
    var viewing by rememberSaveable(v.id) { mutableStateOf<String?>(null) }
    val reports = remember(v) { v.reportRows() }
    val title = if (v.selfRecorded) "身体情况" else "就医记录"
    SummaryPage(title, back, {
        if (!v.selfRecorded && again != null) TextButton(again) { Text("记复诊") }
        if(edit!=null) RaisedIconAction(edit) { JournalIcon(JournalIcons.Pencil, "编辑$title", Modifier.size(18.dp)) }
    }) {
        Surface(shape=personalCard,color=CardPaper) {
            Column {
                HealthDate(v.selfRecorded, v.day, endDay=v.endDay, ongoing=v.ongoing)
                val venue = listOf(v.hospital, v.department).filter(String::isNotBlank).joinToString(" · ")
                if (v.note.isNotBlank() || v.temperatureLabel != null || venue.isNotBlank()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (v.note.isNotBlank()) Text(v.note, style = MaterialTheme.typography.bodyLarge)
                        v.temperatureLabel?.let { Text("体温  $it", style = MaterialTheme.typography.titleMedium, color = DateAccent) }
                        if (venue.isNotEmpty()) QuietText(venue)
                    }
                }
            }
        }
        if(v.checks.isNotEmpty() || v.result.isNotBlank()) {
            PersonalLabel(if (v.selfRecorded) "用药与变化" else "检查与结果")
            PersonalPaper {
                if(v.checks.isNotEmpty()) Text(v.checks.joinToString("、"),Modifier.padding(vertical=10.dp))
                if(v.checks.isNotEmpty() && v.result.isNotBlank()) HorizontalDivider(color=Hairline)
                if(v.result.isNotBlank()) Text(v.result,Modifier.padding(vertical=10.dp))
            }
        }
        if(v.ongoing || v.endDay!=null || v.daily.isNotEmpty()) {
            VisitDayTimeline(v,openDay,calendarDay)
        }
        if(edit!=null && v.diaryKeys.isNotEmpty()) LinkedVisitDiaries(app,v.diaryKeys)
        if(addPhoto!=null || reports.isNotEmpty()) Row(verticalAlignment=Alignment.CenterVertically) {
            Text(if (v.selfRecorded) "附件" else "检查报告",Modifier.weight(1f),style=MaterialTheme.typography.labelLarge,color=SecondaryInk)
            if(addPhoto!=null) TextButton(addPhoto) {
                JournalIcon(JournalIcons.Photo,null,Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("添加图片")
            }
        }
        if(reports.isNotEmpty()) {
            PersonalPaper {
                for (row in reports) key(row.ref) {
                    ReportRow(app.photos, row.ref, row.name, { viewing = row.previewId })
                }
            }
        }
        v.followUp?.let { PersonalPaper { if(edit!=null) SettingRow("复诊日期",LocalDate.ofEpochDay(it).format(fullDateFormat),symbol=JournalIcons.Calendar,horizontalPadding=0.dp,click=edit) else QuietText("复诊日期 · "+LocalDate.ofEpochDay(it).format(fullDateFormat)) } }
    }
    ReportPreview(app, reports, viewing, v.selfRecorded) { viewing = null }
}

@Composable private fun ReportPreview(app: DiaryApplication, reports: List<VisitReport>, id: String?, self: Boolean, close: () -> Unit) {
    if (id == null) return
    val selected = reports.previewReport(id)
    if (selected == null) LaunchedEffect(id) { close() }
    else key(selected.ref) { VisitAttachment(app, selected.ref, close, self) }
}

// Only show the user's own unsaved text. Do not expose the old report list,
// any replacement record or the values of fields they never edited.
@Composable internal fun VisitEditConflict(title: String, removed: Boolean,
    fields: List<Pair<String,LongTextState>>, exit: () -> Unit) {
    SummaryPage(title,exit) {
        QuietText(if (removed) "原记录已移除，无法保存这次修改。" else "原记录已变动，无法保存这次修改。")
        val edits=fields.filter { (_,state) -> state.value.isNotBlank() && state.value!=state.baseline }
        if (edits.isNotEmpty()) QuietText("可长按复制这次填写的内容，再返回。")
        for ((label,state) in edits) PersonalPaper {
            PersonalLabel(label)
            SelectionContainer { Text(state.value,Modifier.padding(vertical=10.dp)) }
        }
    }
}

@Composable internal fun VisitEditor(app: DiaryApplication, visit: Visit?, openReportAlbum: Boolean, back: () -> Unit,
    previous: Visit? = null, self: Boolean = visit?.selfRecorded == true,
    editingId: String? = visit?.id, previousId: String? = previous?.id) {
    val db = LocalAnnualDatabase.current ?: app.database
    val owner = remember(editingId, previousId, self) {
        when {
            editingId != null -> "visit/" + versionOf(editingId)
            previousId != null -> "follow/" + versionOf(previousId)
            self -> "new-body"
            else -> "new-visit"
        }
    }
    val token = rememberSaveable(owner) { UUID.randomUUID().toString() }
    val activity = LocalActivity.current as ComponentActivity
    val save = remember(activity) { ViewModelProvider(activity)[VisitSave::class.java] }
    val status = save.status?.takeIf { it.token == token }
    if (status?.saved == true) {
        LaunchedEffect(token) { back() }
        return
    }
    val busy by remember(save, token) { derivedStateOf { save.locked(token) } }
    val opened = remember(owner) { visit }
    val baseline = remember(owner) { visit ?: previous }
    // Room can deliver a different row while the editor is being recreated.
    val currentVersion = remember(visit) { visit?.revisionForEditor() }
    val openedVersion = rememberSaveable(owner) { currentVersion.orEmpty() }
    val stale = openedVersion != currentVersion.orEmpty() ||
        (editingId!=null && (visit?.id!=editingId || opened?.id!=editingId))
    val originalDay = rememberSaveable(owner) { opened?.day ?: LocalDate.now().toEpochDay() }
    var day by rememberSaveable { mutableLongStateOf(originalDay) }
    var endDay by rememberSaveable(owner) { mutableStateOf(opened?.endDay) }
    var ongoing by rememberSaveable(owner) { mutableStateOf(opened?.ongoing==true) }
    val daily=opened?.daily.orEmpty()
    val lastLog=daily.firstOrNull()?.day
    val firstLog=daily.lastOrNull()?.day
    val today=currentJournalDay()
    val diaryIds by remember(db) { db.diaries().activeIds() }.collectAsState(initial=null)
    val initialKeys=opened?.diaryKeys.orEmpty()
    val diaryChoice=rememberLinkChoice("visit/$token",remember(diaryIds){diaryIds.orEmpty().map{"diary/$it"}},initialKeys)
    var choosingDiary by rememberSaveable(token) { mutableStateOf(false) }
    val originalTemperature = opened?.temperatureTenths?.temperatureText().orEmpty()
    val temperature = rememberLongText("$owner/temperature", originalTemperature)
    val tenths = bodyTemperatureTenths(temperature.value)
    val dateLabel = if (self) "记录日期" else "就医日期"
    val title = if (self) "身体情况" else "就医记录"
    val originalChecks = remember(baseline) { baseline?.checks.orEmpty().joinToString("\n") }
    val note = rememberLongText("$owner/note", opened?.note.orEmpty())
    val hospital = rememberLongText("$owner/hospital", baseline?.hospital.orEmpty())
    val department = rememberLongText("$owner/department", baseline?.department.orEmpty())
    val checks = rememberLongText("$owner/checks", originalChecks)
    val result = rememberLongText("$owner/result", opened?.result.orEmpty())
    var follow by rememberSaveable { mutableStateOf(opened?.followUp) }
    val originalReports = remember(opened) { opened?.reportRows().orEmpty().reportJson() }
    val reportState = rememberLongText("$owner/reports", originalReports)
    val reports = remember(reportState) { VisitReports(reportState) }
    val textFields = listOf(
        (if (self) "身体感受" else "就医缘由") to note, "体温" to temperature,
        "医院" to hospital, "科室" to department, "检查项目" to checks,
        (if (self) "用药与变化" else "结果或医嘱") to result
    )
    val missing = (textFields + ((if (self) "附件" else "检查报告") to reportState)).filter { it.second.unavailable }
    var expanded by rememberSaveable { mutableStateOf(previous!=null || visit != null && (visit.hospital.isNotBlank() || visit.department.isNotBlank() || visit.checks.isNotEmpty() || visit.result.isNotBlank() || visit.followUp != null)) }
    var calendar by rememberSaveable { mutableStateOf("") }
    var viewing by rememberSaveable(owner) { mutableStateOf<String?>(null) }
    var confirm by rememberSaveable { mutableStateOf(false) }
    fun close() { if (!busy) {reports.refs.forEach(app.photos::releasePickerAccess); back()} }
    val changed = ongoing!=(opened?.ongoing==true) || endDay!=opened?.endDay || diaryChoice.keys!=initialKeys || missing.isNotEmpty() || temperature.value != originalTemperature || day != originalDay || note.value != opened?.note.orEmpty() ||
        hospital.value != baseline?.hospital.orEmpty() || department.value != baseline?.department.orEmpty() || checks.value != originalChecks ||
        result.value != opened?.result.orEmpty() || follow != opened?.followUp || reportState.value != originalReports
    val exit = editExit(changed, busy, ::close)
    if (stale) {
        if (busy) VisitProgress("正在更新健康记录")
        else VisitEditConflict(title,visit==null,textFields,exit)
        return
    }
    fun addReports(picked: List<Uri>) {
        if (busy) return
        val existing = reports.refs.toHashSet()
        val added = picked.distinct().mapNotNull { uri ->
            val ref = uri.toString()
            if(ref in existing) return@mapNotNull null
            val name = runCatching { app.contentResolver.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME),null,null,null)?.use {
                if(it.moveToFirst()) it.getString(0) else null
            } }.getOrNull() ?: if (self) "附件" else "检查报告"
            app.photos.retainPickerAccess(uri)
            VisitReport(ref, name)
        }
        reports.add(added)
    }
    val choosePhotos = albumPicker(app.photos,reports.refs,captureLocation=false) { selected ->
        addReports(selected.map(Uri::parse))
    }
    var shouldLaunchAlbum by rememberSaveable { mutableStateOf(openReportAlbum) }
    LaunchedEffect(shouldLaunchAlbum, busy) { if (shouldLaunchAlbum && !busy) { shouldLaunchAlbum=false; choosePhotos() } }
    val choosePdf = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments(), ::addReports)
    fun persist(remove: Boolean) {
        if (busy || stale || (!remove && missing.isNotEmpty())) return
        val rows = reports.rows
        val edited = if (remove) null else Visit(opened?.id ?: token, day, note.value.trim(), hospital.value.trim(),
            department.value.trim(), checks.value.lines().map(String::trim).filter(String::isNotEmpty), result.value.trim(),
            follow, reportNames = rows.map { it.name }, selfRecorded = self, temperatureTenths = tenths,
            diaryKeys = diaryChoice.keys, endDay=endDay, ongoing=ongoing, daily=daily)
        save.submit(token, db, app.photos, opened, edited, rows.map { it.ref })
    }
    val canSave = if (self) {
        (note.value.isNotBlank() || tenths != null || result.value.isNotBlank()) && (temperature.value.isBlank() || tenths != null)
    } else note.value.isNotBlank()
    SummaryPage(when {
        previous != null -> "记复诊"
        visit != null -> title
        self -> "记身体情况"
        else -> "记一次就医"
    }, exit, {
        if (visit != null) RemoveMenu("删除这次$title", !busy && !stale) { confirm = true }
        ConfirmAction("保存$title", canSave && !busy && !stale && missing.isEmpty() && !diaryChoice.review) { persist(false) }
    }) {
        if (!busy && missing.isNotEmpty()) PersonalPaper {
            QuietText(missing.joinToString("、") { it.first } + "的修改未能恢复，请重新填写或使用原值。")
            TextButton({ missing.forEach { it.second.acknowledge() } }) { Text("使用原值") }
        }
        Surface(shape=personalCard,color=CardPaper) {
            Column {
                Surface(onClick={calendar=dateLabel},enabled=!busy,color=CardPaper) {
                    HealthDate(self, day, action = true, endDay=endDay, ongoing=ongoing)
                }
                Column(Modifier.padding(horizontal=16.dp,vertical=6.dp)) {
                    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,
                        horizontalArrangement=Arrangement.SpaceBetween) {
                        TextButton({calendar="结束日期"},modifier=Modifier.weight(1f,fill=false),enabled=!busy,contentPadding=visitActionPadding) {
                            JournalIcon(JournalIcons.Calendar,null,Modifier.size(17.dp))
                            Spacer(Modifier.width(7.dp))
                            Text(if(ongoing) "填写结束日期" else endDay?.let { "结束 · "+LocalDate.ofEpochDay(it).compactDate() } ?: "添加结束日期")
                        }
                        if(endDay==null && (ongoing || day<=today.toEpochDay())) {
                            Row(Modifier.heightIn(min=48.dp).clip(personalCard)
                                .toggleable(ongoing,enabled=!busy,role=Role.Switch,onValueChange={ active ->
                                    ongoing=active
                                    if(!active) endDay=lastLog?.takeIf { it>day }
                                }),
                                verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                                Text("持续中",style=MaterialTheme.typography.labelLarge)
                                JournalToggle(ongoing,null,enabled=!busy)
                            }
                        }
                        endDay?.let { end ->
                            Row(verticalAlignment=Alignment.CenterVertically) {
                                QuietText("共${end-day+1}天")
                                if(lastLog==null || lastLog<=day) IconButton({endDay=null},enabled=!busy) {
                                    JournalIcon(JournalIcons.Close,"移除结束日期",Modifier.size(16.dp))
                                } else IconButton({endDay=null;ongoing=true},enabled=!busy) {
                                    JournalIcon(JournalIcons.Close,"改为持续中",Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                    HorizontalDivider(color=Hairline)
                    if (self) {
                        EditorLine("身体感受", note.value, "哪里不舒服？", { note.value = it }, multiline = true, enabled = !busy)
                        HorizontalDivider(color = Hairline)
                        TemperatureLine(temperature.value, !busy) { temperature.value = it }
                    } else EditorLine("就医缘由",note.value,"这次为什么去医院？",{note.value=it},multiline=true,enabled=!busy)
                }
            }
        }
        if (self) PersonalPaper {
            EditorLine("用药与变化", result.value, "吃了什么药，后来感觉怎么样？", { result.value = it }, multiline = true, enabled = !busy)
        } else PersonalPaper {
            SettingRow("就医详情",if(expanded) "收起" else "医院、检查与复诊",symbol=JournalIcons.MedicalNotes,enabled=!busy,horizontalPadding=0.dp) {expanded=!expanded}
            if(expanded) {
                HorizontalDivider(color=Hairline)
                EditorLine("医院",hospital.value,"填写医院",{hospital.value=it},enabled=!busy)
                EditorLine("科室",department.value,"填写科室",{department.value=it},enabled=!busy)
                HorizontalDivider(color=Hairline)
                EditorLine("检查项目",checks.value,"每行一个项目",{checks.value=it},multiline=true,enabled=!busy)
                EditorLine("结果或医嘱",result.value,"可以等拿到报告后再补",{result.value=it},multiline=true,enabled=!busy)
                Row(verticalAlignment=Alignment.CenterVertically) {
                    TextButton({calendar="复诊日期"},enabled=!busy,contentPadding=visitActionPadding) { Text(follow?.let {"复诊 · "+LocalDate.ofEpochDay(it).format(fullDateFormat)} ?: "添加复诊日期") }
                    if(follow!=null) IconButton({follow=null},enabled=!busy) {JournalIcon(JournalIcons.Close,"移除复诊日期",Modifier.size(16.dp))}
                }
            }
        }
        PersonalPaper {
            TextButton({choosingDiary=true},enabled=!busy && diaryIds!=null,contentPadding=visitActionPadding) {
                JournalIcon(JournalIcons.Diary,null,Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("关联日记")
            }
            if(diaryChoice.keys.isNotEmpty()) LinkedVisitDiaries(app,diaryChoice.keys)
        }
        PersonalPaper {
            Text(if (self) "附件" else "检查报告",Modifier.padding(top=8.dp),style=MaterialTheme.typography.labelMedium,color=SecondaryInk)
            for (row in reports.rows) key(row.ref) {
                ReportRow(app.photos, row.ref, row.name, { viewing = row.previewId }, self = self, enabled = !busy) {
                    if (!busy && reports.remove(row.ref)) app.photos.releasePickerAccess(row.ref)
                }
            }
            Row(horizontalArrangement=Arrangement.spacedBy(20.dp)) {
                TextButton(choosePhotos,enabled=!busy,contentPadding=visitActionPadding) {
                    JournalIcon(JournalIcons.Photo,null,Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("添加图片")
                }
                TextButton({choosePdf.launch(arrayOf("application/pdf"))},enabled=!busy,contentPadding=visitActionPadding) {
                    JournalIcon(JournalIcons.Folder,null,Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("添加 PDF")
                }
            }
        }
        status?.error?.takeUnless { stale }?.let { QuietText(it) }
    }
    if(!busy && calendar.isNotEmpty()) {
        val earliestEnd=LocalDate.ofEpochDay(lastLog ?: day)
        val selected=when(calendar) { dateLabel -> day; "结束日期" -> if(ongoing) maxOf(earliestEnd,today).toEpochDay() else endDay ?: day; else -> follow ?: day }
        ThoughtCalendarSheet(LocalDate.ofEpochDay(selected),emptySet(),{calendar=""},
            title=if(calendar==dateLabel && (endDay!=null || ongoing)) "开始日期" else calendar,
            earliest=if(calendar=="结束日期") earliestEnd else null,
            latest=when {
                calendar==dateLabel && firstLog!=null -> LocalDate.ofEpochDay(firstLog)
                ongoing && calendar==dateLabel -> today
                ongoing && calendar=="结束日期" -> maxOf(today,earliestEnd)
                calendar==dateLabel -> endDay?.let(LocalDate::ofEpochDay)
                else -> null
            }) { date ->
            val picked=date.toEpochDay()
            when(calendar) {
                dateLabel -> {
                    day=picked
                    endDay=if(ongoing) null else (endDay ?: lastLog)?.takeIf { it>day }
                }
                "结束日期" -> { endDay=picked.takeIf { it>day }; ongoing=false }
                else -> follow=picked
            }
            calendar=""
        }
    }
    if(diaryIds!=null) diaryChoice.reviewPrompt()
    if(choosingDiary && !busy && diaryIds!=null) {
        VisitDiaryPicker(db,token,day,if(ongoing) today.toEpochDay() else endDay,diaryChoice.keys,{choosingDiary=false}) { keys ->
            diaryChoice.change(keys)
            choosingDiary=false
        }
    }
    ReportPreview(app, reports.rows, viewing, self) { viewing = null }
    if(confirm && !busy && !stale) RemovePrompt("删除这次$title？", if (self) "记录和附件将一起移到最近删除，保留 30 天。" else "就医记录和报告将一起移到最近删除，保留 30 天。",{confirm=false},{confirm=false;persist(true)})
}

@Composable private fun ReportRow(photos: LocalPhotos, ref: String, name: String, view: ()->Unit, self: Boolean = false, enabled: Boolean = true, remove: (() -> Unit)? = null) {
    val image by produceState<Bitmap?>(null,ref) {
        if (!name.endsWith(".pdf",ignoreCase=true)) value=photos.decode(ref,160)
    }
    Row(verticalAlignment=Alignment.CenterVertically) {
        Surface(onClick=view,enabled=enabled,modifier=Modifier.weight(1f),color=CardPaper,shape=journalFieldShape) {
            Row(Modifier.fillMaxWidth().padding(vertical=7.dp),verticalAlignment=Alignment.CenterVertically,
                horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                val bitmap=image
                if(bitmap!=null) Image(bitmap.asImageBitmap(),null,Modifier.size(44.dp).clip(RoundedCornerShape(8.dp)),contentScale=ContentScale.Crop)
                else JournalIcon(JournalIcons.Folder,null,Modifier.size(24.dp),tint=SecondaryInk)
                Text(name,style=MaterialTheme.typography.bodyMedium,maxLines=2,overflow=TextOverflow.Ellipsis)
            }
        }
        if(remove!=null) IconButton(remove, enabled=enabled) { JournalIcon(JournalIcons.Close,if (self) "移除附件" else "移除报告",Modifier.size(16.dp)) }
    }
}

@Composable internal fun VisitAttachment(app: DiaryApplication, ref: String, close: () -> Unit, self: Boolean = false) {
    val pdf by produceState<Boolean?>(null,ref) {
        value = withContext(Dispatchers.IO) {
            runCatching { app.photos.open(ref)?.use { input ->
                val prefix=ByteArray(5)
                java.io.DataInputStream(input).readFully(prefix)
                prefix.contentEquals("%PDF-".toByteArray())
            } == true }.getOrDefault(false)
        }
    }
    if(pdf==false) { PhotoViewer(app.photos,ref,allowCompare=false,onClose=close); return }
    if(pdf!=true) return
    var page by rememberSaveable(ref) {mutableIntStateOf(0)}
    var count by remember {mutableIntStateOf(0)}
    val bitmap by produceState<Bitmap?>(null,ref,page) {
        value = null
        val rendered = withContext(Dispatchers.IO) {
            runCatching {
                val descriptor = if(ref.startsWith("content:")) requireNotNull(app.contentResolver.openFileDescriptor(Uri.parse(ref),"r"))
                    else ParcelFileDescriptor.open(app.photos.original(ref),ParcelFileDescriptor.MODE_READ_ONLY)
                descriptor.use { fd -> PdfRenderer(fd).use { renderer -> renderer.openPage(page).use { p ->
                    val scale = 1600f / maxOf(p.width,p.height)
                    val image = Bitmap.createBitmap((p.width*scale).toInt().coerceAtLeast(1),(p.height*scale).toInt().coerceAtLeast(1),Bitmap.Config.ARGB_8888)
                    image.eraseColor(android.graphics.Color.WHITE)
                    p.render(image,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    renderer.pageCount to image
                } } }
            }.getOrNull()
        }
        count=rendered?.first ?: -1; value=rendered?.second
    }
    Dialog(close,properties=androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth=false,decorFitsSystemWindows=false)) {
        val reportView=androidx.compose.ui.platform.LocalView.current
        DisposableEffect(reportView) {
            val window=(reportView.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window
            if(window!=null) androidx.core.view.WindowCompat.getInsetsController(window,window.decorView).isAppearanceLightStatusBars=true
            onDispose{}
        }
        Surface(Modifier.fillMaxSize(),color=Paper) {
            Column(Modifier.fillMaxSize().safeDrawingPadding(),horizontalAlignment=Alignment.CenterHorizontally) {
                Row(Modifier.fillMaxWidth().padding(horizontal=16.dp,vertical=8.dp),verticalAlignment=Alignment.CenterVertically) {
                    Text(if (self) "附件" else "检查报告",Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
                    RaisedIconAction(close){JournalIcon(JournalIcons.Close,if (self) "关闭附件" else "关闭报告")}
                }
                Box(Modifier.fillMaxWidth().weight(1f).padding(16.dp).clip(personalCard),contentAlignment=Alignment.Center) {
                    bitmap?.let { key(page) {ZoomablePhoto(it){}} }
                    if(count<0) JournalEmptyState("无法预览这份 PDF","可以返回后重新添加文件。",JournalIcons.Folder)
                    else if(bitmap==null) CircularProgressIndicator(Modifier.size(28.dp),strokeWidth=2.dp)
                }
                Surface(Modifier.padding(bottom=16.dp),shape=androidx.compose.foundation.shape.CircleShape,color=CardPaper,shadowElevation=3.dp) {
                    Row(Modifier.padding(horizontal=14.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(16.dp)) {
                        IconButton({page--},enabled=page>0){JournalIcon(JournalIcons.Back,"上一页",Modifier.size(20.dp))}
                        Text(if(count>0) "${page+1} / $count" else "—",style=MaterialTheme.typography.labelLarge,color=SecondaryInk)
                        IconButton({page++},enabled=count>0&&page+1<count){JournalIcon(JournalIcons.Forward,"下一页",Modifier.size(20.dp))}
                    }
                }
            }
        }
    }
}

