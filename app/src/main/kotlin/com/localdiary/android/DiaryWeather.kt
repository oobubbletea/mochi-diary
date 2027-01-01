package com.localdiary.android

import android.annotation.SuppressLint
import android.content.Context
import androidx.compose.ui.draw.rotate
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import org.json.JSONObject
import com.localdiary.android.data.DiaryEntry
import java.time.LocalDate

internal data class DiaryDetails(val moods: List<String>, val weather: String?, val cropOrigins:Map<String,String> = emptyMap(),val lettering:String="",val links:DiaryLinks=DiaryLinks(),val dialogue:String="")

@Composable
internal fun WeatherFilters(filter: SearchFilters, update: (SearchFilters) -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(filter.sky!=null || filter.feel!=null) }
    Column(Modifier.fillMaxWidth().padding(horizontal=12.dp)) {
        Row(Modifier.fillMaxWidth().clickable { expanded=!expanded }.padding(horizontal=6.dp,vertical=15.dp),
            verticalAlignment=Alignment.CenterVertically, horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            Text("天气与体感",Modifier.weight(1f),style=MaterialTheme.typography.titleSmall)
            val selected=listOfNotNull(filter.sky,filter.feel).joinToString("+")
            Text(DiaryWeather.label(selected).ifEmpty { "仅日记" },color=SecondaryInk,style=MaterialTheme.typography.bodySmall)
            JournalIcon(JournalIcons.Chevron,if(expanded)"收起" else "展开",Modifier.size(16.dp).rotate(if(expanded)180f else 0f))
        }
        if(expanded) {
            val items=options(listOfNotNull(filter.sky,filter.feel).joinToString("+"))
            WeatherGroup("天气", skies,items) { item ->
                update(filter.copy(sky=item.id.takeUnless { it==filter.sky }))
            }
            Spacer(Modifier.height(8.dp))
            WeatherGroup("体感", feelings,items) { item ->
                update(filter.copy(feel=item.id.takeUnless { it==filter.feel }))
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

// Count a tag once per diary day, even when more than one entry used it that day.
internal data class WeatherMoment(val entry: DiaryEntry, val caption: String)
internal data class WeatherYear(
    val days: Int, val counts: Map<String, Int>, val rainDays: Int, val moment: WeatherMoment?
)

// Pair tags within one entry only. Two separate notes on one date can describe different hours.
private fun weatherMoment(entry: DiaryEntry, tags: Set<String>): WeatherMoment? {
    val caption = when {
        "storm" in tags && "melt" in tags -> "下这么大的雨还这么热。"
        "rain" in tags && "humid" in tags -> "下着小雨，还是闷。"
        "sun" in tags && "cold" in tags -> "大晴天，冻得直哆嗦。"
        "wind" in tags && "melt" in tags -> "有风也热得要命。"
        "blaze" in tags && "cool" in tags -> "太阳挺晒，倒是很凉快。"
        else -> return null
    }
    return WeatherMoment(entry, caption)
}

internal fun weatherYear(entries: List<DiaryEntry>): WeatherYear {
    val days = mutableMapOf<Long, MutableSet<String>>()
    var moment: WeatherMoment? = null
    for (entry in entries) {
        val tags = options(entry.weather).map { it.id }.toSet()
        if (tags.isEmpty()) continue
        days.getOrPut(entry.epochDay) { mutableSetOf() }.addAll(tags)
        if (entry.epochDay > (moment?.entry?.epochDay ?: Long.MIN_VALUE))
            weatherMoment(entry, tags)?.let { moment = it }
    }
    val rain = setOf("rain", "storm", "thunder", "rainbow")
    return WeatherYear(days.size, days.values.flatten().groupingBy { it }.eachCount(),
        days.values.count { it.any(rain::contains) }, moment)
}

@Composable
internal fun WeatherReview(annual:List<DiaryEntry>, browse:(String)->Unit, open:(DiaryEntry)->Unit, browseMood:(String)->Unit=browse) {
    val stats=remember(annual){weatherYear(annual)}
    Row(Modifier.fillMaxWidth(), verticalAlignment=Alignment.CenterVertically) {
        Text("这一年的天气", Modifier.weight(1f), style=MaterialTheme.typography.titleMedium)
        if (stats.days>0) Text("共 ${stats.days} 天" + if (stats.rainDays>0) "  ·  雨天 ${stats.rainDays} 天" else "",
            style=MaterialTheme.typography.bodySmall,color=SecondaryInk)
    }
    if(stats.days==0) {
        Text("还没选过天气或体感",style=MaterialTheme.typography.bodySmall,color=SecondaryInk)
        return
    }
    Column(Modifier.fillMaxWidth().clip(personalCard).background(CardPaper).padding(16.dp),
        verticalArrangement=Arrangement.spacedBy(10.dp)) {
        stats.moment?.let { moment ->
            val day=LocalDate.ofEpochDay(moment.entry.epochDay)
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                .clickable(onClickLabel="看当天的日记"){open(moment.entry)}.heightIn(min=44.dp),
                verticalAlignment=Alignment.CenterVertically, horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                Text("${day.monthValue}月${day.dayOfMonth}日",style=MaterialTheme.typography.bodySmall,color=SecondaryInk)
                Text(moment.caption, Modifier.weight(1f),style=MaterialTheme.typography.bodyMedium,fontFamily=journalSerif)
                JournalIcon(JournalIcons.Forward,null,Modifier.size(15.dp),tint=SecondaryInk)
            }
        }
        for (group in listOf(skies,feelings)) {
            val present=group.filter { it.id in stats.counts }.sortedByDescending { stats.counts[it.id] }
            if(present.isEmpty())continue
            if(stats.moment!=null || (group===feelings && skies.any{it.id in stats.counts})) HorizontalDivider(color=Paper)
            Text(if(group===skies)"天气" else "体感",style=MaterialTheme.typography.labelLarge)
            for(pair in present.chunked(2)) {
                Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                    for(item in pair) Row(Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).clickable {browse(item.id)}
                        .heightIn(min=46.dp),verticalAlignment=Alignment.CenterVertically) {
                        Image(painterResource(item.art),null,Modifier.size(38.dp))
                        Text(item.label,Modifier.weight(1f),style=MaterialTheme.typography.bodySmall)
                        Text("${stats.counts[item.id]} 天",style=MaterialTheme.typography.labelMedium,color=SecondaryInk)
                        JournalIcon(JournalIcons.Chevron,null,Modifier.size(13.dp).rotate(-90f),tint=SecondaryInk)
                    }
                    if(pair.size==1) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
    WeatherMoodList(annual,browseMood)
}

internal data class WeatherMood(val tag:String,val days:Int,val top:List<Mood>,val percent:Int)

internal fun weatherMoods(entries:List<DiaryEntry>):List<WeatherMood> {
    val groups=mutableMapOf<String,MutableMap<Long,MutableSet<Mood>>>()
    for(entry in entries){
        val moods=resolveDiaryMoods(entry.moods)
        if(moods.isEmpty())continue
        for(item in options(entry.weather)) groups.getOrPut(item.id){mutableMapOf()}
            .getOrPut(entry.epochDay){linkedSetOf()}.addAll(moods)
    }
    return groups.mapNotNull { (tag,byDay) ->
        if(byDay.size<5)return@mapNotNull null
        val scores=mutableMapOf<Mood,Double>()
        for(day in byDay.values)for(mood in day)scores[mood]=(scores[mood]?:0.0)+1.0/day.size
        val top=scores.values.max()
        val winners=diaryMoods.filter { kotlin.math.abs((scores[it]?:0.0)-top)<.000001 }
        WeatherMood(tag,byDay.size,winners,Math.round(100.0*top/byDay.size).toInt())
    }.sortedByDescending {it.days}
}

@Composable private fun WeatherMoodList(annual:List<DiaryEntry>,browse:(String)->Unit) {
    val associations=remember(annual){weatherMoods(annual)}
    if(associations.isEmpty())return
    Text("天气和心情",style=MaterialTheme.typography.titleMedium)
    Column(Modifier.fillMaxWidth().clip(personalCard).background(CardPaper).padding(16.dp),
        verticalArrangement=Arrangement.spacedBy(8.dp)){
        Text("各类天气下最常选的心情 · 至少 5 天，同日多种心情平分",style=MaterialTheme.typography.bodySmall,color=SecondaryInk)
        for(row in associations){
            val option=options(row.tag).first()
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable{browse(row.tag)}.heightIn(min=46.dp),
                verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)){
                Image(painterResource(option.art),null,Modifier.size(32.dp))
                Column(Modifier.weight(1f)){
                    Text(option.label,style=MaterialTheme.typography.bodyMedium)
                    Text("${row.days} 天",style=MaterialTheme.typography.bodySmall,color=SecondaryInk)
                }
                Column(Modifier.weight(1.15f)){
                    for(mood in row.top)Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)){
                        DiaryFace(mood,Modifier.size(26.dp))
                        Text(mood.label,style=MaterialTheme.typography.bodyMedium)
                    }
                }
                Text((if(row.top.size>1)"各 " else "")+"${row.percent}%",style=MaterialTheme.typography.labelLarge)
                JournalIcon(JournalIcons.Chevron,null,Modifier.size(13.dp).rotate(-90f),tint=SecondaryInk)
            }
        }
    }
}

private data class Option(val id: String, val label: String, val art: Int)

// Persist stable IDs. Positions are only used when dispatching to the canvas renderer.
internal object DiaryWeather {
    internal fun label(code: String?) = options(code).joinToString(" · ") { it.label }
}
private val skies = listOf(
    Option("sun","晴天",R.drawable.weather_sun), Option("blaze","暴晒",R.drawable.weather_blaze),
    Option("cloud","多云",R.drawable.weather_cloud), Option("overcast","阴天",R.drawable.weather_overcast),
    Option("rain","小雨",R.drawable.weather_rain), Option("storm","大雨",R.drawable.weather_storm),
    Option("thunder","雷雨",R.drawable.weather_thunder), Option("rainbow","太阳雨",R.drawable.weather_rainbow),
    Option("wind","起风",R.drawable.weather_wind), Option("typhoon","台风",R.drawable.weather_typhoon),
    Option("fog","雾天",R.drawable.weather_fog), Option("snow","下雪",R.drawable.weather_snow)
)
private val feelings = listOf(
    Option("melt","热化了",R.drawable.weather_melt), Option("humid","闷热",R.drawable.weather_humid),
    Option("cool","凉快",R.drawable.weather_cool), Option("cold","冻哆嗦",R.drawable.weather_cold)
)
private fun options(code: String?): List<Option> {
    val ids = code?.split('+', limit = 3) ?: return emptyList()
    return listOfNotNull(skies.find { it.id in ids }, feelings.find { it.id in ids })
}
internal fun JSONObject.weatherCode() = options(optString("weather")).joinToString("+") { it.id }.ifEmpty { null }

@Composable
internal fun DiaryWeatherIcons(code: String?) {
    options(code).forEach { Image(painterResource(it.art), it.label, Modifier.size(22.dp)) }
}

@Composable
internal fun DiaryWeatherButton(code: String?, enabled: Boolean, change: ((String?) -> Unit)? = null) {
    var open by rememberSaveable { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val chosen = options(code)
    TextButton(onClick = { focus.clearFocus(); open = true }, enabled = enabled,
        contentPadding = PaddingValues(horizontal = 3.dp, vertical = 2.dp),
        modifier = Modifier.defaultMinSize(minWidth = 44.dp)) {
        if (chosen.isEmpty()) {
            Image(painterResource(R.drawable.weather_cloud), null, Modifier.size(24.dp))
            Text("天气", style = MaterialTheme.typography.bodyMedium)
        } else {
            chosen.forEach { option ->
                Image(painterResource(option.art), if (change == null) null else option.label, Modifier.size(30.dp))
            }
            if (change == null) Text(DiaryWeather.label(code), color = SecondaryInk, style = MaterialTheme.typography.bodySmall)
        }
    }
    if (!open) return
    var selection by rememberSaveable(code) { mutableStateOf(code) }
    val items = options(selection)
    val title = DiaryWeather.label(selection)
    if (change == null) {
        JournalFormSheet(title, { open = false }, {}) {
            WeatherScene(items, Modifier.width(228.dp).align(Alignment.CenterHorizontally))
        }
        return
    }
    JournalPage("天气与体感", { open = false }, {
        ConfirmAction("确认天气") { change(selection); open = false }
    }) {
        FeatureTip(Tip.Weather)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Paper).padding(vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                if (items.isEmpty()) {
                    Image(painterResource(R.drawable.weather_cloud), null, Modifier.size(160.dp,142.dp))
                } else {
                    WeatherScene(items, Modifier.width(160.dp))
                }
                Text(title.ifEmpty { "今天感觉怎么样？" }, style = MaterialTheme.typography.titleMedium)
            }
            fun toggle(item: Option, group: List<Option>) {
                val next = if (item in items) items - item else (items - group) + item
                selection = next.sortedBy { it in feelings }.joinToString("+") { it.id }.ifBlank { null }
            }
            WeatherGroup("天气", skies, items) { toggle(it, skies) }
            WeatherGroup("体感", feelings, items) { toggle(it, feelings) }
        }
    }
}

@Composable
private fun WeatherGroup(name: String, group: List<Option>, items: List<Option>, toggle: (Option) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        }
        CenteredOptions(group.size,4) { index ->
            val item=group[index]
            val selected = item in items
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
                .background(if (selected) ClayWash else CardPaper)
                .toggleable(selected, role = Role.Checkbox) { toggle(item) }
                .padding(bottom = 7.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Image(painterResource(item.art), null, Modifier.size(if (group === feelings) 58.dp else 46.dp))
                Text(item.label, style = MaterialTheme.typography.bodySmall, color = Ink)
            }
        }
    }
}

// The WebView only paints local artwork. No JS bridge, remote resources or diary text.
@SuppressLint("SetJavaScriptEnabled")
private class WeatherCanvas(context: Context) : WebView(context) {
    private var ready = false
    private var scene = ""
    init {
        settings.apply {
            allowFileAccess = false
            allowContentAccess = false
            blockNetworkLoads = true
            javaScriptEnabled = true
        }
        setBackgroundColor(android.graphics.Color.TRANSPARENT)
        isVerticalScrollBarEnabled = false
        isHorizontalScrollBarEnabled = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, url: String?) {
                ready = true
                if (scene.isNotEmpty()) evaluateJavascript(scene, null)
            }
        }
        val html = context.assets.open("diary-weather.html").bufferedReader().use { it.readText() }
        loadDataWithBaseURL(null, html, "text/html", "utf-8", null)
    }

    fun show(sky: Int, feel: Int) {
        val next = "selectWeather($sky,$feel,${android.animation.ValueAnimator.areAnimatorsEnabled()})"
        if (scene == next) return
        scene = next
        if (ready) evaluateJavascript(scene, null)
    }
}

@Composable
private fun WeatherScene(items: List<Option>, modifier: Modifier) {
    AndroidView(factory = ::WeatherCanvas, modifier = modifier.aspectRatio(320f/284f),
        onRelease = { it.destroy() },
        update = { it.show(skies.indexOfFirst { it in items }, feelings.indexOfFirst { it in items }) })
}
