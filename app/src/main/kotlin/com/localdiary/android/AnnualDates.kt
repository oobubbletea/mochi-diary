package com.localdiary.android

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import com.localdiary.android.data.AnnualDate
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import java.time.LocalDate
import java.util.UUID

internal const val birthdayId = "birthday"
internal fun AnnualDate.annualIcon() = if (id == birthdayId) R.drawable.occasion_cake else AnniversaryStyle.fromKey(style).icon
internal data class CalendarOccasion(val name: String, @androidx.annotation.DrawableRes val icon: Int)

// Gregorian day of year of lunar month 1, day 1, starting in 1901.
// Generated with System.Globalization.ChineseLunisolarCalendar.ToDateTime(year, 1, 1, 0, 0, 0, 0).
// Android ICU on some devices places the 2027 new moon on the wrong civil day.
private val springFestivalDays = intArrayOf(
    50,39,29,47,35,25,44,33,22,41, 30,49,37,26,45,34,23,42,32,51,
    39,28,47,36,24,44,33,23,41,30, 48,37,26,45,35,24,42,31,50,39,
    27,46,36,25,44,33,22,41,29,48, 37,27,45,34,24,43,31,49,39,28,
    46,36,25,44,33,21,40,30,48,37, 27,46,34,23,42,31,49,38,28,47,
    36,25,44,33,51,40,29,48,37,27, 46,35,23,41,31,50,38,28,47,36,
    24,43,32,22,40,29,49,38,26,45, 34,23,41,31,50,39,28,47,36,25,
    43,32,22,41,29,48,37,26,44,34, 23,42,31,50,39,28,46,35,24,43,
    32,22,41,30,48,37,26,45,33,23, 42,32,50,39,28,46,35,24,43,33,
    21,40,29,48,36,26,45,34,23,42, 31,50,38,27,46,36,24,43,33,22,
    40,29,48,37,26,45,34,24,41,30, 49,38,27,46,36,25,43,32,21,40
)

// Indexed the same way as springFestivalDays. Leap months are skipped when selecting
// the regular fifth and eighth lunar months in ChineseLunisolarCalendar.
private val dragonBoatDays = intArrayOf(
    171, 161, 151, 170, 158, 177, 166, 155, 173, 162, 152, 171, 160, 149, 168, 157, 174, 164, 153, 172,
    161, 151, 169, 158, 176, 165, 155, 174, 162, 152, 171, 160, 148, 167, 156, 175, 164, 153, 172, 162,
    150, 169, 158, 177, 165, 155, 174, 163, 152, 170, 160, 149, 166, 156, 175, 165, 153, 172, 161, 150,
    168, 157, 176, 166, 155, 174, 163, 152, 170, 159, 148, 167, 156, 175, 165, 154, 172, 161, 150, 169,
    157, 176, 166, 156, 173, 162, 151, 170, 159, 148, 167, 157, 175, 164, 153, 172, 160, 150, 169, 158,
    176, 166, 155, 174, 162, 151, 170, 160, 148, 167, 157, 175, 163, 153, 171, 161, 150, 169, 158, 177,
    165, 154, 173, 162, 151, 170, 160, 149, 167, 156, 175, 164, 152, 171, 161, 151, 169, 158, 147, 166,
    154, 173, 162, 152, 170, 159, 149, 167, 155, 174, 164, 153, 171, 161, 150, 169, 157, 176, 165, 155,
    173, 162, 152, 171, 159, 148, 167, 156, 174, 164, 153, 172, 161, 150, 168, 158, 175, 165, 155, 174,
    162, 152, 170, 159, 147, 166, 156, 175, 164, 153, 172, 161, 149, 168, 157, 176, 165, 155, 174, 163
)
private val midAutumnDays = intArrayOf(
    270, 259, 278, 268, 256, 275, 265, 254, 271, 261, 279, 269, 258, 277, 266, 256, 273, 262, 281, 270,
    259, 278, 268, 257, 275, 264, 253, 272, 260, 279, 269, 259, 277, 266, 255, 274, 262, 281, 270, 260,
    278, 267, 257, 275, 263, 253, 272, 261, 279, 269, 258, 277, 265, 254, 273, 263, 251, 270, 260, 279,
    267, 256, 275, 264, 253, 272, 261, 280, 269, 258, 276, 266, 254, 273, 263, 252, 270, 260, 278, 267,
    255, 274, 264, 254, 272, 261, 280, 269, 257, 276, 265, 255, 273, 263, 252, 271, 259, 278, 267, 256,
    274, 264, 254, 272, 261, 279, 268, 258, 276, 265, 255, 274, 262, 251, 270, 259, 277, 267, 256, 275,
    264, 253, 272, 261, 279, 268, 258, 277, 265, 255, 274, 263, 251, 270, 259, 278, 267, 256, 275, 264,
    253, 271, 260, 279, 268, 258, 277, 266, 254, 273, 262, 251, 269, 259, 278, 268, 256, 275, 264, 253,
    271, 260, 279, 269, 258, 276, 266, 255, 272, 262, 251, 270, 259, 278, 267, 256, 274, 263, 253, 272,
    260, 279, 269, 258, 276, 265, 254, 273, 261, 251, 270, 260, 278, 267, 256, 274, 263, 252, 272, 261
)

// Regular lunar July 7, indexed by Gregorian year starting at 1901.
private val qixiDays = intArrayOf(
    232, 222, 241, 230, 219, 238, 227, 216, 234, 223, 242, 232, 220, 239, 229, 218, 236, 225, 214, 233,
    222, 241, 230, 220, 237, 226, 216, 234, 223, 242, 232, 221, 239, 228, 217, 236, 224, 214, 233, 223,
    241, 230, 219, 238, 226, 215, 234, 224, 213, 232, 221, 239, 228, 217, 236, 225, 214, 233, 222, 241,
    229, 218, 237, 227, 215, 234, 224, 213, 231, 220, 239, 228, 217, 236, 225, 215, 233, 222, 241, 230,
    218, 237, 227, 216, 234, 224, 242, 231, 220, 238, 228, 218, 236, 225, 214, 233, 221, 240, 229, 219,
    237, 227, 216, 235, 223, 212, 231, 220, 238, 228, 218, 236, 225, 214, 232, 222, 240, 229, 219, 238,
    226, 216, 234, 223, 241, 231, 220, 239, 228, 217, 236, 225, 213, 232, 222, 241, 229, 219, 238, 227,
    215, 234, 223, 213, 231, 220, 239, 229, 217, 235, 224, 214, 232, 222, 241, 230, 218, 237, 226, 215,
    233, 223, 213, 232, 220, 239, 228, 217, 235, 224, 214, 233, 222, 240, 230, 219, 236, 226, 215, 234,
    223, 212, 231, 221, 238, 227, 217, 236, 224, 214, 233, 222, 240, 229, 218, 237, 225, 215, 234, 224,
)

internal fun lunarNewYear(year: Int): LocalDate = LocalDate.ofYearDay(year,springFestivalDays[year-1901])

// Qingming in UTC+8 follows the solar term, not the holiday break.
// Gregorian calendar tables, 1901–2100: https://www.hko.gov.hk/tc/gts/time/conversion.htm
internal fun qingmingDay(year: Int): Int? = when (year) {
    in 1901..1911 -> if (year % 4 >= 2) 6 else 5
    in 1912..1943 -> if (year % 4 == 3) 6 else 5
    in 1944..1975, 2100 -> 5
    in 1976..2007 -> if (year % 4 == 0) 4 else 5
    in 2008..2039 -> if (year % 4 <= 1) 4 else 5
    in 2040..2071 -> if (year % 4 <= 2) 4 else 5
    in 2072..2099 -> 4
    else -> null
}

internal fun calendarOccasions(first: LocalDate, count: Int, dates: List<AnnualDate>): Map<LocalDate, List<CalendarOccasion>> {
    if (count <= 0) return emptyMap()
    val last = first.plusDays(count-1L)
    val personal = dates.sortedBy { it.id != birthdayId }.flatMap { event ->
        event.asAnnualDay().occurrences(first,last).map { it to CalendarOccasion(event.name,event.annualIcon()) }
    }.groupBy({it.first},{it.second})
    return buildMap {
        repeat(count) { offset ->
            val date = first.plusDays(offset.toLong())
            val monthDay = date.monthValue to date.dayOfMonth
            val marks = personal[date].orEmpty().toMutableList()
            val holiday = when (monthDay) {
                1 to 1 -> CalendarOccasion("元旦", R.drawable.occasion_dawn)
                3 to 8 -> DayScene.Women.occasion
                5 to 1 -> CalendarOccasion("劳动节", R.drawable.occasion_helmet)
                5 to 4 -> DayScene.Youth.occasion
                6 to 1 -> DayScene.Children.occasion
                8 to 1 -> DayScene.Army.occasion
                10 to 1 -> CalendarOccasion("国庆节", R.drawable.occasion_national)
                10 to 31 -> CalendarOccasion("万圣夜", R.drawable.occasion_pumpkin)
                11 to 30 -> if (date.year >= 2022) CalendarOccasion("ChatGPT 的生日", R.drawable.occasion_chat_birthday) else null
                12 to 25 -> CalendarOccasion("圣诞节", R.drawable.occasion_tree)
                else -> null
            }
            holiday?.let(marks::add)
            if (date.monthValue == 4 && date.dayOfMonth == qingmingDay(date.year))
                marks.add(DayScene.Qingming.occasion)
            if (date.dayOfWeek == java.time.DayOfWeek.SUNDAY) {
                if (date.monthValue == 5 && date.dayOfMonth in 8..14) marks.add(DayScene.Mother.occasion)
                if (date.monthValue == 6 && date.dayOfMonth in 15..21) marks.add(DayScene.Father.occasion)
            }
            val yearIndex = date.year - 1901
            val spring = springFestivalDays.getOrNull(yearIndex)
            when (date.dayOfYear) {
                spring?.minus(1) -> marks.add(CalendarOccasion("除夕", R.drawable.occasion_crackers))
                qixiDays.getOrNull(yearIndex) -> marks.add(CalendarOccasion("七夕", R.drawable.occasion_magpies))
                spring -> marks.add(CalendarOccasion("春节", R.drawable.occasion_packet))
                spring?.plus(14) -> marks.add(CalendarOccasion("元宵节", R.drawable.occasion_tangyuan))
                dragonBoatDays.getOrNull(yearIndex) -> marks.add(CalendarOccasion("端午节", R.drawable.occasion_zongzi))
                midAutumnDays.getOrNull(yearIndex) -> marks.add(CalendarOccasion("中秋节", R.drawable.occasion_moon))
            }
            if (marks.isNotEmpty()) put(date, marks)
        }
    }
}

internal val LocalAnnualDatabase = staticCompositionLocalOf<com.localdiary.android.data.DiaryDatabase?> { null }

@Composable
private fun annualDatabase() = LocalAnnualDatabase.current ?: (LocalContext.current.applicationContext as DiaryApplication).database

@Composable
internal fun annualDateDao() = annualDatabase().personal()

internal fun upcomingAnniversaries(dates:List<AnnualDate>, today:LocalDate) =
    dates.filterNot { it.id == birthdayId }.map { date ->
        date to date.asAnnualDay().nextAfter(today.minusDays(1))
    }.sortedBy { it.second ?: LocalDate.MAX }

@Composable
private fun AnniversaryRow(date:AnnualDate, next:LocalDate?, today:LocalDate, open:()->Unit) {
    val days = next?.let { it.toEpochDay()-today.toEpochDay() }
    Row(Modifier.fillMaxWidth().clip(journalFieldShape).clickable(role=Role.Button,onClick=open)
        .heightIn(min=64.dp).padding(vertical=7.dp),verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.spacedBy(10.dp)) {
        Box(Modifier.width(52.dp),contentAlignment=Alignment.Center) {
            if (days==0L) AnniversaryCompanion(AnniversaryStyle.fromKey(date.style),Modifier.fillMaxWidth())
            else Image(painterResource(date.annualIcon()),null,Modifier.size(28.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(date.name,style=MaterialTheme.typography.bodyLarge,maxLines=2,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            Text(date.asAnnualDay().label,style=MaterialTheme.typography.bodySmall,color=SecondaryInk)
        }
        if (days!=null) Text(when(days){0L->"今天";1L->"明天";else->"还有 ${days} 天"},
            modifier=if(days==0L) Modifier.background(DateWash,androidx.compose.foundation.shape.CircleShape)
                .padding(horizontal=10.dp,vertical=5.dp) else Modifier,
            style=MaterialTheme.typography.labelLarge,color=if(days<2) DateAccent else SecondaryInk)
    }
}

@Composable
internal fun AnnualDatesScreen(back: () -> Unit) {
    val database = annualDatabase()
    val dao = database.personal()
    val dates = remember(dao) { dao.dates() }.collectAsState(initial = null).value ?: return
    val today = currentJournalDay()
    val upcoming = remember(dates,today) { upcomingAnniversaries(dates,today) }
    val write = rememberSaveOperation()
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    BackHandler(enabled = editing == null, onBack = back)
    SummaryPage("生日与纪念日", back) {
        FeatureTip(Tip.Dates)
        val birth = dates.find { it.id == birthdayId }
        PersonalPaper {
            SettingRow("我的生日", birth?.asAnnualDay()?.label.orEmpty(), horizontalPadding = 0.dp, icon = R.drawable.occasion_cake) { editing = birthdayId }
        }
        PersonalLabel("纪念日")
        PersonalPaper {
            for ((date,next) in upcoming) {
                key(date.id) { AnniversaryRow(date,next,today) { editing = date.id } }
            }
            SettingRow("添加纪念日", symbol=JournalIcons.AddDate, horizontalPadding = 0.dp) { editing = UUID.randomUUID().toString() }
        }
    }
    editing?.let { id ->
        val existing = dates.find { it.id == id }
        key(id) {
            AnnualDateEditor(id, existing, { if (!write.busy) { editing = null; write.clearError() } }, { saved ->
                write.run { dao.save(saved); editing = null }
            }, { date -> write.run("移除失败，请重试") { database.recycle(date); editing = null } },
                busy=write.busy,error=write.error)
        }
    }
}

@Composable
internal fun AnnualDateEditor(id: String, existing: AnnualDate?, close: () -> Unit,
    save: (AnnualDate) -> Unit, remove: (AnnualDate) -> Unit, busy: Boolean = false, error: String? = null) {
    if (id == birthdayId) {
        BirthdaySheet(existing?.asAnnualDay(), close, { save(it.annual()) },
            { existing?.let(remove) },busy,error)
        return
    }
    val today = LocalDate.ofEpochDay(rememberSaveable { LocalDate.now().toEpochDay() })
    var name by rememberSaveable { mutableStateOf(existing?.name.orEmpty()) }
    val picker = rememberAnnualPicker(existing?.asAnnualDay(),today)
    val annualDay = picker.value
    val next = remember(annualDay,today) { annualDay.nextLabel(today) }
    var styleKey by rememberSaveable { mutableStateOf(existing?.style ?: AnniversaryStyle.Cherries.key) }
    val style = AnniversaryStyle.fromKey(styleKey)
    val changed = annualDay != (existing?.asAnnualDay() ?: AnnualDay(today.monthValue,today.dayOfMonth,false)) ||
        name != existing?.name.orEmpty() || styleKey != (existing?.style ?: AnniversaryStyle.Cherries.key)
    val exit = editExit(changed, busy, close)
    PanelPage("纪念日", exit, enabled = !busy, actions = {
        ConfirmAction("保存", name.isNotBlank() && !busy && picker.settled) {
            save(AnnualDate(id, name.trim(), annualDay.month, annualDay.day, style.key, annualDay.lunar))
        }
    }) {
        val focus = LocalFocusManager.current
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (error != null) Text(error,color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.bodySmall)
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(top=6.dp,bottom=20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(Modifier.fillMaxWidth().padding(start=12.dp,end=6.dp),
                verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                    RecordInput(name,{name=it},"给这一天起个名字",Modifier.fillMaxWidth().padding(vertical=6.dp),
                        style=MaterialTheme.typography.titleLarge,maxLines=1,enabled=!busy)
                    if (next != null) Text(next,color=SecondaryInk,style=MaterialTheme.typography.labelLarge)
                }
                AnniversaryCompanion(style,Modifier.width(116.dp))
            }
            PanelCard {
                Column(Modifier.fillMaxWidth().padding(vertical=14.dp,horizontal=16.dp),
                    horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    AnnualCalendarSwitch(picker,busy)
                    AnnualWheels(picker)
                }
            }
            PanelCard {
                BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal=10.dp,vertical=14.dp)) {
                    val scale = androidx.compose.ui.platform.LocalDensity.current.fontScale
                    val columns = when {
                        maxWidth >= 312.dp * scale.coerceAtLeast(1f) -> 6
                        maxWidth >= 208.dp * scale -> 4
                        else -> 3
                    }
                    Column(Modifier.selectableGroup(),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                        AnniversaryStyle.entries.chunked(columns).forEach { row ->
                            Row(Modifier.fillMaxWidth()) {
                                for (item in row) {
                                    val selected = item == style
                                    Column(Modifier.weight(1f).clip(journalFieldShape)
                                        .background(if (selected) DateWash else CardPaper)
                                        .selectable(selected,enabled=!busy,role=Role.RadioButton) {
                                            focus.clearFocus()
                                            styleKey = item.key
                                        }.padding(vertical=7.dp),
                                        horizontalAlignment=Alignment.CenterHorizontally,
                                        verticalArrangement=Arrangement.spacedBy(4.dp)) {
                                        Image(painterResource(item.icon),null,Modifier.size(34.dp))
                                        Text(item.label,style=MaterialTheme.typography.bodySmall,
                                            color=if(selected) DateAccent else SecondaryInk)
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (existing != null) TextButton({ remove(existing) },Modifier.align(Alignment.CenterHorizontally),enabled=!busy) {
                Text("移除",color=MaterialTheme.colorScheme.error)
            }
        }
    }
}
