package com.localdiary.android

import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import com.localdiary.android.data.Visit
import com.localdiary.android.data.VisitDay
import java.time.LocalDate
import java.util.UUID

internal fun VisitDay.summary()=listOfNotNull(symptoms.takeIf { it.isNotBlank() },
    temperatureTenths?.let { it.temperatureText()+" ℃" },care.takeIf { it.isNotBlank() }).joinToString(" · ")

internal fun Visit.summaryFor(date:LocalDate?)=daily.firstOrNull { it.day==date?.toEpochDay() }?.summary() ?: healthSummary

@Composable internal fun VisitDayTimeline(visit:Visit,open:((Long)->Unit)?,calendarDay:Long?=null) {
    val today=currentJournalDay()
    val last=minOf(today.toEpochDay(),visit.through(today))
    val days=visit.daily
    var picking by rememberSaveable(visit.id) { mutableStateOf(false) }
    if(days.isEmpty() && (open==null || last<visit.day)) return
    Column {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            Text("每日变化",Modifier.weight(1f),style=MaterialTheme.typography.labelLarge,color=SecondaryInk)
            if(open!=null && last>=visit.day) {
                if (calendarDay!=null && calendarDay in visit.day..last) {
                    TextButton({open(calendarDay)}) {
                        Text(if (days.any { it.day==calendarDay }) "编辑当天" else "补记当天")
                    }
                } else if(last==today.toEpochDay() && days.none { it.day==last }) {
                    TextButton({open(last)}) { Text("补记今天") }
                }
                TextButton({picking=true}) {
                    JournalIcon(JournalIcons.Calendar,null,Modifier.size(17.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("按日补记")
                }
            }
        }
        val line=Hairline
        val accent=DateAccent
        for((index,item) in days.withIndex()) key(item.day) {
            Row(Modifier.fillMaxWidth().then(if(open==null) Modifier else Modifier.clickable {open(item.day)})
                .drawBehind {
                    val x=5.dp.toPx()
                    val y=21.dp.toPx()
                    drawLine(line,Offset(x,if(index==0)y else 0f),Offset(x,if(index==days.lastIndex)y else size.height),1.dp.toPx())
                    drawCircle(accent,3.dp.toPx(),Offset(x,y))
                }.padding(start=22.dp,top=10.dp,bottom=12.dp),verticalAlignment=Alignment.CenterVertically) {
                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(5.dp)) {
                    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                        Text(LocalDate.ofEpochDay(item.day).compactDate(),style=MaterialTheme.typography.labelLarge,
                            color=if(item.day==calendarDay) DateAccent else LocalContentColor.current)
                        item.temperatureTenths?.let { Text(it.temperatureText()+" ℃",color=DateAccent,style=MaterialTheme.typography.labelLarge) }
                    }
                    if(item.symptoms.isNotBlank()) Text(item.symptoms,style=MaterialTheme.typography.bodyLarge)
                    if(item.care.isNotBlank()) Text(item.care,color=SecondaryInk,style=MaterialTheme.typography.bodyMedium)
                }
                if(open!=null) JournalIcon(JournalIcons.Forward,null,Modifier.size(16.dp),tint=SecondaryInk)
            }
        }
    }
    if(picking && open!=null && last>=visit.day) {
        ThoughtCalendarSheet(LocalDate.ofEpochDay(calendarDay?.coerceIn(visit.day,last) ?: last),days.mapTo(hashSetOf()){LocalDate.ofEpochDay(it.day)},
            {picking=false},title="按日补记",earliest=LocalDate.ofEpochDay(visit.day),latest=LocalDate.ofEpochDay(last)) {
            picking=false
            open(it.toEpochDay())
        }
    }
}

@Composable internal fun VisitDayEditor(app:DiaryApplication,visit:Visit?,day:Long,back:()->Unit) {
    val db=LocalAnnualDatabase.current ?: app.database
    val activity=LocalActivity.current as ComponentActivity
    val save=remember(activity) { ViewModelProvider(activity)[VisitSave::class.java] }
    val token=rememberSaveable { UUID.randomUUID().toString() }
    val status=save.status?.takeIf { it.token==token }
    if(status?.saved==true) {
        LaunchedEffect(token) { back() }
        return
    }
    val busy=save.locked(token)
    val version=remember(visit) { visit?.revisionForEditor() }
    val initialVersion=rememberSaveable { version.orEmpty() }
    val opened=remember { visit }
    val original=opened?.daily?.find { it.day==day }
    val symptoms=rememberLongText("$token/symptoms",original?.symptoms.orEmpty())
    val initialTemp=original?.temperatureTenths?.temperatureText().orEmpty()
    val temp=rememberLongText("$token/temp",initialTemp)
    val care=rememberLongText("$token/care",original?.care.orEmpty())
    val missing=listOf(symptoms,temp,care).filter { it.unavailable }
    val tenths=bodyTemperatureTenths(temp.value)
    val changed=symptoms.value!=original?.symptoms.orEmpty() || temp.value!=initialTemp ||
        care.value!=original?.care.orEmpty() || missing.isNotEmpty()
    val exit=editExit(changed,busy,back)
    if (opened==null || version!=initialVersion || day<opened.day ||
        (!opened.ongoing && day>(opened.endDay ?: opened.day))) {
        if (busy) VisitProgress("正在更新健康记录")
        else VisitEditConflict("每日变化",visit==null,listOf(
            "当天症状" to symptoms, "体温" to temp, "用药与变化" to care
        ),exit)
        return
    }
    val enabled=!busy
    val canSave=enabled && missing.isEmpty() && (temp.value.isBlank() || tenths!=null) &&
        (symptoms.value.isNotBlank() || care.value.isNotBlank() || tenths!=null)
    var confirm by remember { mutableStateOf(false) }
    fun persist(updated:Visit) {
        if(enabled) save.submit(token,db,app.photos,opened,updated,opened.reports)
    }
    SummaryPage("每日变化",exit,{
        if(original!=null) DeleteAction("删除当天补记",enabled) {confirm=true}
        ConfirmAction("保存当天补记",canSave) {
            persist(opened.withDay(VisitDay(day,symptoms.value.trim(),tenths,care.value.trim())))
        }
    }) {
        if(missing.isNotEmpty()) PersonalPaper {
            QuietText("部分改动未能恢复，请重新填写或使用原值。")
            TextButton({missing.forEach { it.acknowledge() }}) {Text("使用原值")}
        }
        Surface(shape=personalCard,color=CardPaper) {
            Column {
                PaperScene(Stationery.Health,LocalDate.ofEpochDay(day).format(fullDateFormat),
                    "第${day-opened.day+1}天") { MemoryCompanion(Pose.Water,Modifier.width(72.dp)) }
                Column(Modifier.padding(horizontal=16.dp,vertical=6.dp)) {
                    EditorLine("当天症状",symptoms.value,"今天感觉怎么样？",{symptoms.value=it},multiline=true,enabled=enabled)
                    HorizontalDivider(color=Hairline)
                    TemperatureLine(temp.value,enabled) {temp.value=it}
                }
            }
        }
        PersonalPaper {
            EditorLine("用药与变化",care.value,"用药、休息或其他变化",{care.value=it},multiline=true,enabled=enabled)
        }
        status?.error?.let { QuietText(it) }
    }
    if(confirm && enabled) RemovePrompt("删除当天补记？","其他日期和原记录都会保留。",{confirm=false}) {
        confirm=false
        persist(opened.copy(daily=opened.daily.filterNot { it.day==day }))
    }
}
