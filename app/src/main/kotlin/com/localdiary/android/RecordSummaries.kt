package com.localdiary.android

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.localdiary.android.data.DiaryEntry
import com.localdiary.android.data.LocalPhotos
import com.localdiary.android.data.Person
import com.localdiary.android.data.Thought
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private enum class SummarySection(val label: String) {
    Diary("日记"), Thoughts("碎碎念"), Food("吃喝"), People("人物"), Health("健康")
}

private data class SummaryLookup(val mode: String, val target: String, val category: DrinkType?) : java.io.Serializable

internal fun startingSummaryYear(requested: Int?, today: Int, recorded: Set<Int>): Int =
    requested?.takeIf { it in recorded }
        ?: today.takeIf { it in recorded }
        ?: recorded.filter { it < today }.maxOrNull()
        ?: today

@Composable
internal fun RecordSummaries(diaries: List<DiaryEntry>, thoughts: List<Thought>, food: List<Thought>,
    photos: LocalPhotos, back: () -> Unit, editDiary: (DiaryEntry) -> Unit, editThought: (Thought) -> Unit,
    initialYear: Int? = null, viewDay: ((LocalDate) -> Unit)? = null) {
    val today = currentJournalDay().year
    // The calendar behind this screen can roll over while a report is open.
    val openingYear = rememberSaveable { initialYear ?: today }
    val defaults = remember(diaries, thoughts, food) {
        buildMap<Int, SummarySection> {
            diaries.forEach { put(LocalDate.ofEpochDay(it.epochDay).year, SummarySection.Diary) }
            thoughts.forEach { putIfAbsent(thoughtTime(it).year, SummarySection.Thoughts) }
            food.forEach { putIfAbsent(thoughtTime(it).year, SummarySection.Food) }
        }
    }
    val recorded = defaults.keys
    var chosen by rememberSaveable { mutableStateOf<Int?>(null) }
    // Editing the last record in a year must not redirect a month to a different year.
    val years = remember(recorded, today, chosen) { (recorded + today + listOfNotNull(chosen)).sortedDescending() }
    val year = chosen ?: startingSummaryYear(openingYear, today, recorded)
    // Room delivers the three lists separately. Only a deliberate tab choice
    // should override the best available section as data or the year changes.
    var chosenSection by rememberSaveable { mutableStateOf<SummarySection?>(null) }
    val section = chosenSection ?: defaults[year] ?: SummarySection.Diary
    val holder = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    var lookup by rememberSaveable(year) { mutableStateOf<SummaryLookup?>(null) }
    fun browse(mode: String, target: String, category: DrinkType? = null) {
        chosen = year
        lookup = SummaryLookup(mode, target, category)
    }
    var cover by rememberSaveable(year){mutableStateOf(true)}
    if(cover) YearFront(year){cover=false}
    var report by rememberSaveable { mutableStateOf(false) }
    var monthly by rememberSaveable(year){ mutableStateOf(false) }
    if(monthly) MonthPrints(year,diaries,thoughts,food){monthly=false}
    if(report) {
        LifeReport(year,diaries,thoughts,food,{report=false}) { r ->
            val id=r.key.substringAfter('/')
            if(r.type=="日记")diaries.find{it.id==id}?.let(editDiary)
            else (if(r.type=="吃喝")food else thoughts).find{it.id==id}?.let(editThought)
        }
        return
    }
    val header: @Composable () -> Unit = {
        SummaryHeading("年度总结", back) {
            TextButton({monthly=true},contentPadding=PaddingValues(7.dp)){Text("月报")}
            TextButton({report=true}) {Text("生活手记")}
            if(section==SummarySection.Diary) AnnualDiaryExport(year, defaults[year] == SummarySection.Diary)
        }
        JournalSegments(SummarySection.entries, section, { it.label }, Modifier.padding(horizontal=16.dp, vertical=6.dp)) { chosenSection=it }
        Box(Modifier.padding(horizontal=20.dp, vertical=4.dp)) {
            SummaryYear(when (section) {
                SummarySection.Diary -> "日记回顾"
                SummarySection.Thoughts -> "碎碎念回顾"
                SummarySection.Food -> "吃喝回顾"
                SummarySection.People -> "年度提及排行"
                SummarySection.Health -> "步数与睡眠"
            }, years, year, { cover=true }) { chosen=it }
        }
    }
    if (!cover && !monthly && lookup == null) FeatureTip(Tip.Summary)
    lookup?.let { (mode, target, category) ->
        val grouped=remember(mode,target,category,year,diaries,thoughts,food) {
            when(mode) {
                "weather","weatherMood" -> diaries.filter { LocalDate.ofEpochDay(it.epochDay).year==year &&
                        target in it.weather.orEmpty().split('+') && (mode=="weather" || resolveDiaryMoods(it.moods).isNotEmpty()) }
                        .map{CalendarRecord.Diary(it,java.time.ZoneId.systemDefault())}
                "mood" -> diaries.filter { LocalDate.ofEpochDay(it.epochDay).year==year && target in it.moods }
                    .map{CalendarRecord.Diary(it,java.time.ZoneId.systemDefault())}
                "day" -> thoughts.filter{thoughtTime(it).toLocalDate().toString()==target}.map{CalendarRecord.Moment(it)}
                "foodMonth" -> foodMonthRecords(food, year, target.toInt(), category).map { CalendarRecord.Moment(it) }
                else -> rankedDrinkOrders(food,year,category,mode=="shop",target).map{CalendarRecord.Moment(it)}
            }.sortedWith(compareByDescending<CalendarRecord>{it.day}.thenByDescending{it.time}).groupBy { it.day }
        }
        val dayTarget = if (mode == "day") LocalDate.parse(target) else null
        val title = when {
            mode == "foodMonth" -> {
                val name = if (category == DrinkType.Other) "其他饮品" else category?.label ?: "吃喝"
                "${year}年${target}月 · $name"
            }
            dayTarget != null -> "${year}年${dayTarget.monthValue}月${dayTarget.dayOfMonth}日 · 碎碎念"
            else -> "$year 年 · " + when (mode) {
                "weather" -> DiaryWeather.label(target)
                "weatherMood" -> DiaryWeather.label(target)+" · 心情"
                "mood" -> resolveDiaryMoods(listOf(target)).firstOrNull()?.label.orEmpty()
                else -> listOfNotNull(category?.label,target).joinToString(" · ")
            }
        }
        SummaryHeading(title,{lookup=null}) {
            if (dayTarget != null && viewDay != null) RaisedIconAction({ viewDay(dayTarget) }) {
                JournalIcon(JournalIcons.Calendar, "查看当天")
            }
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding=personalInsets) {
            if(grouped.isEmpty())item{JournalEmptyState("没有匹配的记录","",JournalIcons.Calendar)}
            grouped.forEach { (day,itemsForDay) ->
                if(mode!="day") item(key=day.toString()) {
                    TimelineDayHeading(day, viewDay, "${day.monthValue}月${day.dayOfMonth}日")
                }
                items(itemsForDay,key={it.key}) { row->
                    TimelineEntry(row,photos) {
                        if(it is CalendarRecord.Diary)editDiary(it.entry)
                        if(it is CalendarRecord.Moment)editThought(it.entry)
                    }
                }
            }
        }
        return
    }
    holder.SaveableStateProvider("$year/${section.name}") {
    when (section) {
        SummarySection.Health -> { header(); key(year){ HealthSummary(year) } }
        SummarySection.Diary -> DiaryYearSummary(diaries, year, {browse("mood",it.id)},{browse("weather",it)},editDiary,{browse("weatherMood",it)},header)
        SummarySection.Thoughts -> ThoughtYearSummary(thoughts, photos, year, header, editThought, {browse("day",it.toString())})
        SummarySection.Food -> {
            header()
            val annual = remember(food, year) { food.filter { thoughtTime(it).year == year } }
            SummaryBody { FoodYearStatsContent(annual,editThought,::browse) }
        }
        SummarySection.People -> AnnualMentions(diaries, thoughts, food, year, header) { record ->
            val id = record.key.substringAfter('/')
            when (record.type) {
                "日记" -> diaries.find { it.id == id }?.let(editDiary)
                "吃喝" -> food.find { it.id == id }?.let(editThought)
                else -> thoughts.find { it.id == id }?.let(editThought)
            }
        }
    }
    }
}

internal data class PersonMentions(val person: Person, val records: List<PersonRecord>)

internal fun annualMentions(people: List<Person>, records: List<PersonRecord>, year: Int): List<PersonMentions> {
    val matches = groupPersonRecords(people, records.filter { it.date.year == year }, includeMeetingOnly=false)
    return people.mapNotNull { person ->
        matches[person.id]?.linked?.takeIf { it.isNotEmpty() }?.let { PersonMentions(person, it) }
    }.sortedWith(compareByDescending<PersonMentions> { it.records.size }.thenBy { it.person.name }.thenBy { it.person.id })
}

@Composable
private fun AnnualMentions(diaries: List<DiaryEntry>, thoughts: List<Thought>, food: List<Thought>,
    year: Int, header: @Composable () -> Unit, open: (PersonRecord) -> Unit) {
    val app = LocalContext.current.applicationContext as DiaryApplication
    val people by remember(app) { app.database.personal().people() }.collectAsState(initial=null)
    val records = remember(diaries, thoughts, food) { personRecords(diaries, thoughts + food) }
    var personId by rememberSaveable(year) { mutableStateOf<String?>(null) }
    val ranking by key(people, records, year) {
        produceState<List<PersonMentions>?>(null) {
            val loaded = people ?: return@produceState
            value = withContext(Dispatchers.Default) { annualMentions(loaded, records, year) }
        }
    }
    val result = ranking?.find { it.person.id == personId }
    if (result != null) {
        SummaryHeading("${year} 年 · ${result.person.name}", { personId=null })
        LazyColumn(contentPadding=personalInsets, verticalArrangement=Arrangement.spacedBy(8.dp)) {
            items(result.records, key={ it.key }) { record ->
                PersonEntry(record, listOf(result.person.name) + result.person.aliases, "", { open(record) })
            }
        }
        return
    }
    header()
    LazyColumn(contentPadding=personalInsets, verticalArrangement=Arrangement.spacedBy(8.dp)) {
        item { QuietText("日记（含对话对象和消息）、碎碎念、吃喝里出现姓名或别名，每条记录算一次。") }
        val rows = ranking
        if (rows == null) item { QuietText("正在整理…") }
        else if (rows.isEmpty()) item {
            QuietText(if (people.isNullOrEmpty()) "在「我的 · 人物」添加姓名或别名后，就能看到提及统计。"
                else "这一年的记录里还没有提及已收录的人物。")
        } else {
            val ranks = rows.mapIndexed { index, row -> row.records.size to index+1 }
                .distinctBy { it.first }.toMap()
            items(rows, key={ it.person.id }) { row ->
                Surface(onClick={ personId=row.person.id }, shape=personalCard, color=CardPaper) {
                    Row(Modifier.fillMaxWidth().padding(horizontal=16.dp, vertical=12.dp),
                        verticalAlignment=Alignment.CenterVertically, horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                        Text(ranks.getValue(row.records.size).toString(), color=SecondaryInk, style=MaterialTheme.typography.labelMedium)
                        EditablePersonAvatar(row.person)
                        Column(Modifier.weight(1f)) {
                            Text(row.person.name, style=MaterialTheme.typography.titleSmall)
                            if (row.person.relationship.isNotBlank()) QuietText(row.person.relationship)
                        }
                        Text("${row.records.size} 条", color=Ink, style=MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
    }
}

