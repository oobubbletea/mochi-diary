package com.localdiary.android

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.localdiary.android.data.DiaryEntry
import java.time.LocalDate
import java.util.Locale

@Composable
internal fun SummaryHeading(title: String, onBack: () -> Unit, action: @Composable () -> Unit = {}) {
    BackHandler(onBack = onBack)
    PanelHeading(title,onBack) { action() }
}

@Composable
internal fun SummaryPage(title: String, onBack: () -> Unit, action: @Composable () -> Unit = {}, content: @Composable ColumnScope.() -> Unit) {
    SummaryHeading(title, onBack, action)
    SummaryBody(content = content)
}

@Composable
internal fun SummaryBody(scroll: androidx.compose.foundation.ScrollState = rememberScrollState(), content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().verticalScroll(scroll).padding(horizontal = 22.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp), content = content)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SummaryYear(label: String, years: List<Int>, year: Int, openCover:()->Unit, onSelect: (Int) -> Unit) {
    var menu by rememberSaveable { mutableStateOf(false) }
    var gallery by rememberSaveable { mutableStateOf(false) }
    if(gallery) ZodiacGallery(year){gallery=false}
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
        Text(label,Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
        Image(painterResource(yearFriend(year).image),"重看年度扉页",
            Modifier.padding(end=8.dp).size(70.dp,48.dp).clickable(onClick=openCover))
        FilledTonalButton({menu=true},contentPadding=PaddingValues(horizontal=12.dp,vertical=6.dp)) {
            Text("${year} 年")
            JournalIcon(JournalIcons.Chevron,"切换统计年份",Modifier.size(16.dp))
        }
    }
    if (menu) PanelSheet("选择年份",{menu=false}) {
        PanelCard {
            PanelOption("十二生肖画册","",JournalIcons.Photo){
                menu=false
                gallery=true
            }
        }
        PanelCard {
            years.forEachIndexed { index,item ->
                if(index>0)PanelRule(65)
                PanelOption("$item 年","",JournalIcons.Calendar,
                    trailing={if(item==year)JournalIcon(JournalIcons.Check,"已选",Modifier.size(20.dp),tint=Ink)}) {
                    onSelect(item)
                    menu=false
                }
            }
        }
    }
}

@Composable
internal fun DiaryYearSummary(entries: List<DiaryEntry>, year: Int, onMood:((Mood)->Unit)?=null, onWeather:((String)->Unit)?=null, openEntry:((DiaryEntry)->Unit)?=null, browseMood:((String)->Unit)?=null, header: @Composable () -> Unit) {
    val annual = remember(entries, year) { entries.filter { LocalDate.ofEpochDay(it.epochDay).year == year } }
    header()
    SummaryBody {
        RecordCounts(listOf("篇日记" to annual.size,"个写作日" to annual.distinctBy { it.epochDay }.size))
        Text("这一年的心情", style = MaterialTheme.typography.titleMedium)
        val daily = remember(annual) {
            annual.groupBy { it.epochDay }.values.map { day -> resolveDiaryMoods(day.flatMap { it.moods }) }.filter { it.isNotEmpty() }
        }
        if (daily.isEmpty()) Text("这一年还没有标记心情", style = MaterialTheme.typography.bodyMedium, color = SecondaryInk)
        else {
            Text("共 ${daily.size} 天标记了心情，每天由当天的心情平分权重。", style = MaterialTheme.typography.bodySmall, color = SecondaryInk)
            val shares = remember(daily) {
                daily.flatten().distinct().map { mood ->
                    val days = daily.filter { mood in it }
                    Triple(mood, days.size, days.sumOf { 1.0 / it.size } / daily.size)
                }.sortedByDescending { it.third }
            }
            for ((mood, days, share) in shares) {
                Row(Modifier.fillMaxWidth().clickable(enabled=onMood!=null){onMood?.invoke(mood)}.heightIn(min=40.dp), horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically) {
                    DiaryFace(mood, Modifier.size(26.dp))
                    Text(mood.label, style = MaterialTheme.typography.bodyMedium)
                    Box(Modifier.weight(1f).height(4.dp).background(ClayWash)) {
                        Spacer(Modifier.fillMaxWidth(share.toFloat().coerceIn(0f, 1f)).fillMaxHeight().background(Clay))
                    }
                    val percent = "%.1f".format(Locale.ROOT, share * 100).removeSuffix(".0")
                    Text("${days} 天 · ${percent}%", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        if(onWeather!=null && openEntry!=null) WeatherReview(annual,onWeather,openEntry,browseMood?:onWeather)
    }
}
