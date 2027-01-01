package com.localdiary.android

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.localdiary.android.data.*
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.map

import androidx.room.withTransaction

internal fun Keepsake.canOpen(today: LocalDate) = kind == "letter" && epochDay != null && epochDay <= today.toEpochDay()

@Composable internal fun LetterBox(app: DiaryApplication,visit:((DiaryEntry)->Unit)?=null, back: () -> Unit) {
    val database=LocalAnnualDatabase.current ?: app.database
    val rows by key(database) { remember { database.keepsakes().observe() }.collectAsState(initial=emptyList()) }
    val today=currentJournalDay()
    val letters=remember(rows) { rows.filter { it.kind=="letter" && it.epochDay!=null } }
    var writing by rememberSaveable { mutableStateOf(false) }
    var active by rememberSaveable { mutableStateOf<String?>(null) }
    val selected=letters.find { it.id==active }
    // Only the regular inbox and its two scroll positions survive leaving this screen.
    val inbox=rememberSaveableStateHolder()
    var query by remember(database) { mutableStateOf<String?>(null) }
    var focus by remember(database) { mutableStateOf<LetterFocus?>(null) }
    val keyboard=LocalFocusManager.current
    val search=query
    fun closeSearch() {
        keyboard.clearFocus()
        query=null
        focus=null
    }
    if (!writing && active==null && search==null) FeatureTip(Tip.Letter)
    SummaryHeading(if(search==null) "给未来的信" else "已送达的信",{if(search==null) back() else closeSearch()}) {
        if(search==null && letters.any { it.canOpen(today) }) RaisedIconAction({ query="" }) {
            JournalIcon(JournalIcons.Search,"搜索已送达的信")
        }
        if(search==null) AddPersonal("写信") { writing=true }
    }
    if(search==null) inbox.SaveableStateProvider("inbox") {
        LetterInbox(letters,rows,today){focus=null;active=it}
    } else LetterSearch(rows,today,search,{query=it}) { id,match ->
        keyboard.clearFocus()
        focus=match
        active=id
    }
    if(writing) ComposeLetter(database,today) { writing=false }
    if(selected!=null) ReadLetter(app,selected,rows,visit,today,focus) { active=null;focus=null }
}

@Composable internal fun LetterInbox(letters:List<Keepsake>,rows:List<Keepsake>,today:LocalDate,open:(String)->Unit) {
    val arrived=remember(letters,today){letters.filter{it.canOpen(today)}.sortedByDescending{it.epochDay}}
    val travelling=remember(letters,today){letters.filterNot{it.canOpen(today)}.sortedBy{it.epochDay}}
    val replies=remember(rows,arrived) {
        val ids=arrived.mapTo(hashSetOf()) { it.id }
        rows.asSequence().filter { it.kind=="reply" && it.title in ids }.groupingBy{it.title}.eachCount()
    }
    var showPending by rememberSaveable {mutableStateOf(false)}
    val waiting=travelling.isNotEmpty() && (showPending || arrived.isEmpty())
    val visible=if(waiting) travelling else arrived
    val next=travelling.firstOrNull()?.let{LocalDate.ofEpochDay(requireNotNull(it.epochDay))}
    val positions=androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    positions.SaveableStateProvider(waiting) {
        LazyColumn(Modifier.fillMaxSize(),contentPadding=PaddingValues(22.dp,8.dp,22.dp,96.dp)) {
            item(key="letter-heading") {
                Row(Modifier.fillMaxWidth().padding(vertical=10.dp),verticalAlignment=Alignment.CenterVertically) {
                    MemoryCompanion(if(waiting || letters.isEmpty())Pose.Seal else Pose.Read,Modifier.width(92.dp))
                    Column(Modifier.weight(1f).padding(start=14.dp),verticalArrangement=Arrangement.spacedBy(5.dp)) {
                        Text(when {
                            waiting -> "${travelling.size} 封在路上"
                            arrived.isNotEmpty() -> "${arrived.size} 封已送达"
                            else -> "寄给未来的自己"
                        },style=MaterialTheme.typography.titleMedium)
                        if(next!=null) Text("下一封  ·  "+next.compactDate()+" 拆封",
                            color=SecondaryInk,style=MaterialTheme.typography.bodySmall)
                    }
                }
                if(arrived.isNotEmpty() && travelling.isNotEmpty())
                    JournalSegments(listOf(false,true),waiting,{if(it)"在路上" else "已送达"},
                        Modifier.padding(vertical=6.dp)){showPending=it}
            }
            collectionTimeline(visible,{it.id},{LocalDate.ofEpochDay(requireNotNull(it.epochDay))}) { item ->
                val replyCount=replies[item.id] ?: 0
                val daysLeft=requireNotNull(item.epochDay)-today.toEpochDay()
                Row(Modifier.fillMaxWidth().clickable{open(item.id)}.heightIn(min=50.dp),
                    verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                    if(waiting) Image(painterResource(R.drawable.occasion_letter),null,Modifier.size(34.dp))
                    Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(5.dp)) {
                        Text(if(waiting)"还有 $daysLeft 天" else item.title,
                            fontFamily=journalSerif,style=MaterialTheme.typography.bodyLarge,maxLines=2,overflow=TextOverflow.Ellipsis)
                        val sent=localDay(item.createdAt).format(fullDateFormat)+" 寄出"
                        Text(if(waiting || replyCount==0)sent else "$sent  ·  $replyCount 封回信",
                            style=MaterialTheme.typography.bodySmall,color=SecondaryInk)
                    }
                    JournalIcon(JournalIcons.Forward,null,Modifier.size(16.dp),tint=SecondaryInk)
                }
            }
        }
    }
}

@Composable internal fun LetterLine(letter: Keepsake,today:LocalDate) {
    val day=LocalDate.ofEpochDay(requireNotNull(letter.epochDay))
    Row(Modifier.fillMaxWidth().padding(16.dp),verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.spacedBy(14.dp)) {
        Image(painterResource(R.drawable.occasion_letter),null,Modifier.size(32.dp))
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)) {
            Text(if(letter.canOpen(today)) letter.title else day.format(fullDateFormat)+" 拆封",style=MaterialTheme.typography.titleSmall,maxLines=1,overflow=TextOverflow.Ellipsis)
            Text(if(letter.canOpen(today)) "写于 "+localDay(letter.createdAt).compactDate() else "还有 ${day.toEpochDay()-today.toEpochDay()} 天",
                color=SecondaryInk,style=MaterialTheme.typography.bodySmall)
        }
        JournalIcon(JournalIcons.Forward,null,Modifier.size(16.dp),tint=SecondaryInk)
    }
}

internal data class LetterDate(val label: String, val date: LocalDate, val icon: Int)

internal fun letterDates(today: LocalDate, birthday: AnnualDate?, anniversaries: List<AnnualDate> = emptyList()): List<LetterDate> {
    val newYear = today.plusYears(1).withDayOfYear(1)
    val personal = buildList {
        birthday?.asAnnualDay()?.nextAfter(today)?.let { next ->
            add(LetterDate("下个生日", next, R.drawable.occasion_cake))
        }
        for (day in anniversaries) {
            if (day.id == birthdayId || day.name.isBlank()) continue
            val next = day.asAnnualDay().nextAfter(today) ?: continue
            add(LetterDate(day.name, next, day.annualIcon()))
        }
    }
    val standard = listOf(
        LetterDate("明年元旦", newYear, R.drawable.occasion_dawn),
        LetterDate("一年后", today.plusYears(1), R.drawable.occasion_letter),
        LetterDate("一个月后", today.plusMonths(1), R.drawable.occasion_sprout),
        LetterDate("一周后", today.plusWeeks(1), R.drawable.occasion_stars)
    )
    // Offer each civil day once. When a preset coincides with a personal
    // occasion, keep its hand-picked illustration and name.
    return (personal + standard).distinctBy { it.date }
        .take(maxOf(3, personal.map { it.date }.distinct().size + 2)).sortedBy { it.date }
}

// Match the first illustration on the calendar, including lunar dates. No extra data in the letter.
@Composable private fun letterSeal(day: LocalDate, dates: List<AnnualDate>?): Int? = remember(day,dates) {
    dates?.let { calendarOccasions(day,1,it)[day]?.firstOrNull()?.icon }
}

@Composable internal fun LetterCalendar(date: LocalDate, today: LocalDate, dates: List<AnnualDate>,
    close: () -> Unit, choose: (LocalDate) -> Unit) {
    val options = remember(today, dates) { letterDates(today, dates.find { it.id == birthdayId }, dates) }
    ThoughtCalendarSheet(date, emptySet(), close, "拆信日期", earliest=today.plusDays(1), shortcuts={
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
            val minimum = 98.dp * fontScale
            val width = if (options.size == 3 && (maxWidth - 20.dp) / 3 >= minimum)
                (maxWidth - 20.dp) / 3 else maxOf(minimum, (maxWidth - 20.dp) / 2.7f)
            LazyRow(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
              items(options,key={it.date.toEpochDay()}) { option ->
                Surface(onClick={choose(option.date)},modifier=Modifier.width(width),shape=personalCard,
                    color=if (date == option.date) DateWash else CardPaper) {
                    Column(Modifier.padding(horizontal=6.dp,vertical=12.dp),horizontalAlignment=Alignment.CenterHorizontally,
                        verticalArrangement=Arrangement.spacedBy(4.dp)) {
                        Image(painterResource(option.icon),null,Modifier.size(32.dp))
                        Text(option.label,style=MaterialTheme.typography.titleSmall,maxLines=1,overflow=TextOverflow.Ellipsis)
                        val d = option.date
                        Text("${d.year}.${d.monthValue}.${d.dayOfMonth}",style=MaterialTheme.typography.bodySmall,color=SecondaryInk,maxLines=1)
                    }
                }
              }
            }
        }
    },select=choose)
}

// Keep the check and the write together. A restored screen might refer to a deleted or resealed letter.
private suspend fun DiaryDatabase.requireDelivered(letter: Keepsake, today: LocalDate) {
    check(letter.canOpen(today) && keepsakes().find(letter.id) == letter)
}

internal fun Keepsake.letterVersion() = versionOf(archiveRow().toString())

// The transaction can finish while the old activity is being recreated.
// Retrying the same submission must never replace or duplicate a saved letter.
private suspend fun DiaryDatabase.saveLetterOnce(row: Keepsake) {
    val saved = keepsakes().find(row.id)
    if (saved == null) keepsakes().save(row)
    else check(saved == row.copy(createdAt = saved.createdAt))
}

internal suspend fun DiaryDatabase.sealLetter(id: String, title: String, body: String, day: Long,
    prior: Keepsake?, includeDiary: Boolean, today: LocalDate = LocalDate.now()) = withTransaction {
    require(day > today.toEpochDay() && body.isNotBlank() && id.isNotBlank())
    if (prior != null) requireDelivered(prior, today)
    val refs = if (includeDiary) {
        val key = checkNotNull(prior?.recordKeys?.singleOrNull()?.takeIf { it.startsWith("diary/") })
        checkNotNull(diaries().find(key.removePrefix("diary/"))?.takeIf { it.deletedAt == null })
        listOf(key)
    } else emptyList()
    saveLetterOnce(Keepsake(id, "letter", title.trim().ifBlank { "给未来的自己" },
        body.trim(), recordKeys = refs, epochDay = day))
}

internal suspend fun DiaryDatabase.saveLetterReply(letter: Keepsake, body: String,
    today: LocalDate = LocalDate.now(), id: String = UUID.randomUUID().toString()): String = withTransaction {
    require(body.isNotBlank() && id.isNotBlank())
    requireDelivered(letter, today)
    saveLetterOnce(Keepsake(id, "reply", letter.id, body.trim()))
    id
}

// The previous activity can commit a letter after its editor state was saved.
// Wait behind that transaction before showing any restored text.
internal suspend fun letterWasSent(database: DiaryDatabase, id: String) =
    database.withTransaction { database.keepsakes().find(id) != null }

@Composable private fun mayResumeLetter(
    database: DiaryDatabase, id: String, changed: Boolean,
    checkSent: suspend (DiaryDatabase, String) -> Boolean,
    discard: () -> Unit, sent: () -> Unit = discard
): Boolean {
    var failed by remember(database,id) { mutableStateOf(false) }
    var available by remember(database,id) { mutableStateOf(false) }
    val onSent by rememberUpdatedState(sent)
    LaunchedEffect(database,id,failed) {
        if (failed) return@LaunchedEffect
        val alreadySent = try {
            checkSent(database,id)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            failed=true
            return@LaunchedEffect
        }
        if (alreadySent) onSent() else available=true
    }
    if (available) return true
    // Keep the inbox and the parent letter out of reach until the check
    // finishes. An error is not evidence that the saved text was sent.
    val leave = editExit(changed, !failed, discard)
    LetterCheckScreen(failed,leave) { failed=false }
    return false
}

@Composable private fun LetterCheckScreen(failed: Boolean = false, leave: () -> Unit = {}, retry: () -> Unit = {}) {
    JournalFullScreen(leave, canDismiss=failed) {
        Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(22.dp),
                horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(14.dp)) {
                Text(if (failed) "暂时无法核对寄信状态" else "正在核对寄信状态",
                    modifier=Modifier.semantics { liveRegion=LiveRegionMode.Polite },style=MaterialTheme.typography.titleMedium)
                if (failed) {
                    FlowRow(horizontalArrangement=Arrangement.spacedBy(12.dp),itemVerticalAlignment=Alignment.CenterVertically) {
                        TextButton(leave) { Text("返回") }
                        Button(retry,colors=ButtonDefaults.buttonColors(containerColor=Ink,contentColor=CardPaper)) {
                            Text("重试")
                        }
                    }
                } else LinearProgressIndicator()
            }
        }
    }
}

@Composable internal fun ComposeLetter(database:DiaryDatabase,today:LocalDate,prior:Keepsake?=null,
    diaryAvailable:Boolean=false, onChanged: ((Boolean)->Unit)? = null,
    newId: String = remember(prior?.id) { UUID.randomUUID().toString() },
    checkSent: suspend (DiaryDatabase,String)->Boolean = ::letterWasSent, close:()->Unit) {
    if (prior != null && !prior.canOpen(today)) return
    val context=LocalContext.current
    val op=rememberSaveOperation()
    val initialTitle=prior?.title.orEmpty()
    var attach by rememberSaveable { mutableStateOf(diaryAvailable) }
    var day by rememberSaveable { mutableLongStateOf(today.plusYears(1).toEpochDay()) }
    val id=rememberSaveable(prior?.id) { newId }
    val version = remember(prior) { prior?.letterVersion().orEmpty() }
    val expected = rememberSaveable(id) { version }
    val bodyState = rememberLongText("letter/$id/body")
    val titleState = rememberLongText("letter/$id/title", initialTitle)
    var body by bodyState
    var title by titleState
    var picking by rememberSaveable { mutableStateOf(false) }
    val date=LocalDate.ofEpochDay(day)
    val dates by remember(database) { database.personal().dates() }.collectAsState(initial=null)
    var discard by rememberSaveable {mutableStateOf(false)}
    val changed=body.isNotBlank() || title!=initialTitle
    // Register the saveable fields above even during verification, so a second
    // recreation cannot discard a real, unsent draft.
    if (onChanged != null) SideEffect { onChanged(changed) }
    if (id != newId && !mayResumeLetter(database,id,changed,checkSent,close)) return
    val missing=attach && !diaryAvailable
    guardProfileReturn(changed, op.busy)
    JournalPage(if(prior==null)"给未来的信" else "再寄一封",{ if(!changed)close() else discard=true },actions={
        ConfirmAction("封好这封信",!op.busy && body.isNotBlank() && date>today && !missing &&
            version == expected && !bodyState.unavailable && !titleState.unavailable) {
            op.run {
                database.sealLetter(id,title,body,day,prior,attach)
                android.widget.Toast.makeText(context,"已寄到 "+date.format(fullDateFormat),android.widget.Toast.LENGTH_SHORT).show()
                close()
            }
        }
    },canDismiss=!op.busy) {
        // Let the whole form scroll when the keyboard would leave only a sliver for the letter.
        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
            val compact=maxHeight<440.dp
            val scroll=rememberScrollState()
            Column(Modifier.fillMaxSize().then(if(compact) Modifier.verticalScroll(scroll) else Modifier),
                verticalArrangement=Arrangement.spacedBy(if(compact) 8.dp else 12.dp)) {
                if(!compact) Letterhead(Stationery.Post,"给未来的自己",today.compactDate()+"  ·  写下",letterSeal(date,dates))
                JournalChoiceRow("拆信日期",date.format(fullDateFormat),JournalIcons.Calendar,enabled=!op.busy) {picking=true}
                if(date<=today) Text("请选一个未来的日子",color=MaterialTheme.colorScheme.error)
                if(diaryAvailable || missing) Row(Modifier.fillMaxWidth().clip(personalCard)
                    .toggleable(attach,enabled=!op.busy,role=Role.Switch){attach=it}
                    .padding(horizontal=12.dp).heightIn(min=48.dp),
                    verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                    JournalIcon(JournalIcons.Diary,null,Modifier.size(19.dp),tint=SecondaryInk)
                    Text(if(missing)"原日记已移除，取消附上" else "附上原日记",
                        Modifier.weight(1f),style=MaterialTheme.typography.bodyMedium)
                    JournalToggle(attach,null,enabled=!op.busy)
                }
                RecordInput(title,{title=it},"信封上的一句话（选填）",Modifier.fillMaxWidth().padding(vertical=6.dp),
                    style=MaterialTheme.typography.titleMedium,maxLines=1,enabled=!op.busy)
                HorizontalDivider(color=Hairline)
                RecordInput(body,{body=it},"见字如面，",
                    Modifier.fillMaxWidth().then(if(compact) Modifier.heightIn(min=196.dp) else Modifier.weight(1f)).padding(vertical=8.dp),
                    style=MaterialTheme.typography.bodyLarge,contentFont=journalSerif,enabled=!op.busy)
            }
        }
        when {
            version != expected -> QuietText("原信已更新，请重新打开后再写。")
            titleState.unavailable -> Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { QuietText("未恢复信封上的文字，请重新填写。") }
                TextButton({ titleState.acknowledge() }) { Text(if (initialTitle.isEmpty()) "留空" else "用原标题") }
            }
            bodyState.unavailable -> QuietText("未恢复上次输入的长信，请重新填写正文。")
        }
        op.error?.let { Text(it,color=MaterialTheme.colorScheme.error) }
        if (picking) {
            dates?.let { loaded -> LetterCalendar(date, today, loaded, { picking=false }) {
                day=it.toEpochDay()
                picking=false
            } }
        }
        if(discard) JournalPrompt({discard=false},{Text("放弃这封信？")},{TextButton(close){Text("放弃")}},
            dismissButton={TextButton({discard=false}){Text("继续写")}})
    }
}

internal suspend fun DiaryDatabase.postDiary(id:String,day:Long,today:LocalDate):Boolean=withTransaction {
    require(day>today.toEpochDay())
    val entry=checkNotNull(diaries().find(id)?.takeIf{it.deletedAt==null})
    val source=listOf("diary/"+entry.id)
    if(keepsakes().lettersOn(day).any{it.recordKeys==source})return@withTransaction false
    keepsakes().save(Keepsake(UUID.randomUUID().toString(),"letter",
        LocalDate.ofEpochDay(entry.epochDay).format(fullDateFormat)+" 的日记",recordKeys=source,epochDay=day))
    true
}

@Composable internal fun SendDiaryLetter(entry:DiaryEntry,close:()->Unit) {
    val app=LocalContext.current.applicationContext as DiaryApplication
    val database=LocalAnnualDatabase.current ?: app.database
    val today=currentJournalDay()
    val dates by remember(database){database.personal().dates()}.collectAsState(initial=null)
    var chosen by rememberSaveable(entry.id){mutableStateOf<Long?>(null)}
    var picking by rememberSaveable(entry.id){mutableStateOf(false)}
    val op=rememberSaveOperation()
    val day=chosen
    if(day==null || picking) {
        val selected=day?.let(LocalDate::ofEpochDay) ?: today.plusYears(1)
        val loaded=dates ?: return
        LetterCalendar(selected,today,loaded,{ if(day==null)close() else picking=false }) {
            chosen=it.toEpochDay()
            picking=false
            op.clearError()
        }
    } else JournalFormSheet("寄给未来的自己",close,canDismiss=!op.busy,actions={
        ConfirmAction("寄出日记",!op.busy && day>today.toEpochDay()){
            op.run {
                val posted=database.postDiary(entry.id,day,LocalDate.now())
                android.widget.Toast.makeText(app,if(posted)"已放进未来信箱" else "这篇日记已经寄到这一天了",android.widget.Toast.LENGTH_SHORT).show()
                close()
            }
        }
    }) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),horizontalAlignment=Alignment.CenterHorizontally) {
            MemoryCompanion(Pose.Seal,Modifier.width(112.dp),seal=letterSeal(LocalDate.ofEpochDay(day),dates))
            JournalChoiceRow("拆信日期",LocalDate.ofEpochDay(day).format(fullDateFormat),JournalIcons.Calendar,enabled=!op.busy){picking=true}
            if(day<=today.toEpochDay()) Text("请选一个未来的日子",color=MaterialTheme.colorScheme.error)
            op.error?.let{Text(it,color=MaterialTheme.colorScheme.error)}
        }
    }
}

@Composable internal fun ReadLetter(app:DiaryApplication,letter:Keepsake,rows:List<Keepsake>,visit:((DiaryEntry)->Unit)?=null,
    today:LocalDate=currentJournalDay(),focus:LetterFocus?=null,
    newReplyId:()->String={UUID.randomUUID().toString()},
    checkSent: suspend (DiaryDatabase,String)->Boolean = ::letterWasSent, close:()->Unit) {
    val open=letter.canOpen(today)
    val database=LocalAnnualDatabase.current ?: app.database
    val target=letter.recordKeys.singleOrNull()?.takeIf {open && it.startsWith("diary/")}
    val linked=if(target!=null) key(database,target) {
        remember { database.diaries().watchActive(target.removePrefix("diary/")).map { listOfNotNull(it) } }
            .collectAsState(initial=null).value
    } else null
    val entry=linked?.singleOrNull()
    val op=rememberSaveOperation()
    var remove by rememberSaveable(letter.id) { mutableStateOf<String?>(null) }
    var replying by rememberSaveable(letter.id) { mutableStateOf<String?>(null) }
    var startedHere by remember(letter.id,open) { mutableStateOf<String?>(null) }
    var continuing by rememberSaveable(letter.id) { mutableStateOf(false) }
    // A time zone change can move the clock back before delivery. Keep an
    // in-progress reply sealed with the letter until its day returns.
    val composing = continuing || replying != null
    val holder = if (composing) rememberSaveableStateHolder() else null
    var unsent by rememberSaveable(letter.id) { mutableStateOf(false) }
    val leave = editExit(!open && composing && unsent, op.busy, close)
    var justSaved by remember(letter.id) { mutableStateOf<String?>(null) }
    val answers=remember(open,rows,letter.id) {
        if(open) rows.filter {it.kind=="reply" && it.title==letter.id}.sortedBy {it.createdAt} else emptyList()
    }
    JournalFormSheet(if(open) "来自过去的信" else "信还在路上",leave,actions={
        if(!composing) DeleteAction("删除信件",!op.busy){remove=letter.letterVersion()}
    },fullPage=open,canDismiss=!op.busy) {
        Column(Modifier.fillMaxWidth().then(if(open) Modifier.weight(1f) else Modifier)
            .verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(14.dp)) {
            if(open) {
                val dates by remember(database) { database.personal().dates() }.collectAsState(initial=null)
                MemoryCompanion(Pose.Read,Modifier.width(112.dp).align(Alignment.CenterHorizontally),
                    seal=letterSeal(LocalDate.ofEpochDay(letter.epochDay!!),dates))
            } else CompanionScene(R.drawable.companion_letter,Modifier.size(98.dp).align(Alignment.CenterHorizontally))
            if(open) {
                if (focus!=null && focus.id==letter.id) Text(letterHighlight(letter.title,focus.words),style=MaterialTheme.typography.titleLarge)
                else Text(letter.title,style=MaterialTheme.typography.titleLarge)
                QuietText(localDay(letter.createdAt).compactDate()+" 写下  ·  "+LocalDate.ofEpochDay(letter.epochDay!!).compactDate()+" 送达")
                if(letter.note.isNotBlank()) LetterPassage(letter,focus)
                if(target!=null && visit!=null) {
                    if(entry!=null) JournalChoiceRow("重读这篇日记",icon=JournalIcons.Diary) {close();visit(entry)}
                    else if(linked!=null) QuietText("找不到原日记，可以去最近删除里看看。")
                }
                for(answer in answers) key(answer.id) {
                    val anchor=remember { BringIntoViewRequester() }
                    if(justSaved==answer.id) LaunchedEffect(answer.id) {
                        withFrameNanos {}
                        anchor.bringIntoView()
                        justSaved=null
                    }
                    HorizontalDivider(color=Hairline)
                    Column(Modifier.bringIntoViewRequester(anchor),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                        Text(localDay(answer.createdAt).compactDate()+" · 回信",style=MaterialTheme.typography.bodyMedium,
                            color=if(focus?.id==answer.id) DateAccent else SecondaryInk)
                        LetterPassage(answer,focus)
                    }
                }
            } else {
                val date=LocalDate.ofEpochDay(requireNotNull(letter.epochDay))
                Column(Modifier.fillMaxWidth().background(Paper,personalCard).padding(16.dp),horizontalAlignment=Alignment.CenterHorizontally,
                    verticalArrangement=Arrangement.spacedBy(6.dp)) {
                    Text(date.format(fullDateFormat)+" 拆封",style=MaterialTheme.typography.titleMedium)
                    QuietText("还有 ${date.toEpochDay()-today.toEpochDay()} 天")
                }
            }
            op.error?.let {Text(it,color=MaterialTheme.colorScheme.error)}
        }
        if(open) FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp,Alignment.End),
            verticalArrangement=Arrangement.spacedBy(4.dp)) {
            TextButton({continuing=true},enabled=!op.busy && (target==null || linked!=null)) {
                JournalIcon(JournalIcons.Envelope,null,Modifier.size(17.dp))
                Spacer(Modifier.width(6.dp))
                Text("再寄一封")
            }
            Button({op.clearError();startedHere=newReplyId();replying=startedHere},enabled=!op.busy,colors=ButtonDefaults.buttonColors(containerColor=Ink,contentColor=CardPaper)) {
                JournalIcon(JournalIcons.Pencil,null,Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("写回信")
            }
        }
    }
    if(continuing && open) {
        // A restored forward also waits for its diary before it can reopen.
        if (target!=null && linked==null) LetterCheckScreen()
        else holder?.SaveableStateProvider("forward/"+letter.id) {
            ComposeLetter(database,today,prior=letter,diaryAvailable=entry!=null,onChanged={unsent=it},checkSent=checkSent) {
                continuing=false
                unsent=false
            }
        }
    }
    val replyId = replying
    if(replyId != null && open) holder?.SaveableStateProvider("reply/"+letter.id+"/"+replyId) {
        val replyState = rememberLongText("reply/${letter.id}/$replyId")
        var reply by replyState
        val changed = reply.isNotBlank()
        SideEffect { unsent = changed }
        val version = remember(letter) { letter.letterVersion() }
        val expected = rememberSaveable(replyId) { version }
        // A reply may have been written to disk after this window saved state.
        // Keep its editor state registered during the check, just as for new letters.
        val closeReply = { replying=null;unsent=false }
        if (replyId != startedHere && !mayResumeLetter(database,replyId,changed,checkSent,closeReply) {
            justSaved=replyId
            closeReply()
        }) return@SaveableStateProvider
        val exitReply = editExit(changed, op.busy, closeReply)
        JournalPage("写回信",exitReply,actions={
            ConfirmAction("保存回信",reply.isNotBlank() && !op.busy && !replyState.unavailable && expected == version) {
                op.run { justSaved=database.saveLetterReply(letter,reply,id=replyId);replying=null;unsent=false }
            }
        },canDismiss=!op.busy) {
            Letterhead(Stationery.Dusk,"回给那时的自己",localDay(letter.createdAt).format(fullDateFormat))
            Text(letter.title,style=MaterialTheme.typography.titleMedium,maxLines=1,overflow=TextOverflow.Ellipsis)
            HorizontalDivider(color=Hairline)
            RecordInput(reply,{reply=it},"那时候的我，你好。",Modifier.fillMaxWidth().weight(1f),style=MaterialTheme.typography.bodyLarge,enabled=!op.busy,contentFont=journalSerif)
            if (version != expected) QuietText("原信已更新，请重新打开后再写。")
            else if (replyState.unavailable) QuietText("未恢复上次输入的长回信，请重新填写。")
            op.error?.let {Text(it,color=MaterialTheme.colorScheme.error)}
        }
    }
    remove?.let { expected ->
        RemovePrompt("删除这封信？","信件和回信将一起移到最近删除，保留 30 天。",{remove=null}) {
            remove=null
            op.run("信件已变化或删除失败，请重新确认") {
                database.withTransaction {
                    val fresh = checkNotNull(database.keepsakes().find(letter.id))
                    check(fresh.letterVersion() == expected)
                    database.recycle(fresh)
                }
                close()
            }
        }
    }
}

internal suspend fun DiaryDatabase.removeLetter(id:String) = withTransaction {
    val dao=keepsakes()
    require(dao.find(id)?.kind=="letter")
    dao.snapshot().filter {it.kind=="reply" && it.title==id}.forEach {dao.delete(it.id)}
    dao.delete(id)
}
