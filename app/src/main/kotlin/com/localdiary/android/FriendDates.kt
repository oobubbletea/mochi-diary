package com.localdiary.android

import androidx.compose.foundation.clickable
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.unit.dp
import com.localdiary.android.data.*
import java.time.LocalDate

internal val LocalDate.birthdayKey get() = monthValue*100+dayOfMonth

@Composable internal fun PartyHat(modifier:Modifier) {
    Canvas(modifier) {
        scale(size.minDimension/32f,pivot=Offset.Zero) {
            drawPath(Path().apply{
                moveTo(20f,5f);quadraticTo(23f,5f,23f,9f)
                lineTo(26f,27f);quadraticTo(25f,32f,13f,27f)
                quadraticTo(1f,23f,5f,20f);close()
            },Color(0xffdf8278))
            drawPath(Path().apply{
                moveTo(10f,15f);quadraticTo(15f,20f,25f,19f)
                lineTo(25f,23f);quadraticTo(15f,24f,7f,18f);close()
            },Color(0xffffdfad))
            drawCircle(Color(0xffefb356),5.1f,Offset(21f,6f))
        }
    }
}

@Composable internal fun PartyAvatar(person:Person,modifier:Modifier) {
    Box(modifier) {
        MochiAvatar(AvatarLook.decode(person.avatar),Modifier.fillMaxSize())
        PartyHat(Modifier.align(Alignment.TopEnd).fillMaxSize(.4f))
    }
}

@Composable internal fun FriendDatesEditor(birthday:Int?,metDay:Long?,updateBirthday:(Int?)->Unit,updateMet:(Long?)->Unit,enabled:Boolean=true) {
    var panel by rememberSaveable { mutableStateOf("") }
    PersonalPaper {
        SettingRow("生日",birthday?.let(::birthdayText)?:"",enabled=enabled,horizontalPadding=0.dp,icon=R.drawable.occasion_cake){panel="birth"}
        HorizontalDivider(color=Hairline)
        SettingRow("认识日期",metDay?.let{ LocalDate.ofEpochDay(it).format(fullDateFormat) }?:"",
            enabled=enabled,horizontalPadding=0.dp,symbol=JournalIcons.Calendar){panel="met"}
    }
    when(panel) {
        "birth" -> BirthdaySheet(birthday?.let { AnnualDay.fromKey(it) },
            {panel=""},{updateBirthday(it.key);panel=""},{updateBirthday(null);panel=""},title="生日")
        "met" -> ThoughtCalendarSheet(metDay?.let(LocalDate::ofEpochDay)?:LocalDate.now(),emptySet(),{panel=""},
            "认识日期",if(metDay==null)null else ({updateMet(null);panel=""})) {updateMet(it.toEpochDay());panel=""}
    }
}

@Composable internal fun BirthdayList(people:List<Person>,open:((String)->Unit)?=null) {
    for(person in people) Row(Modifier.fillMaxWidth().then(if(open==null)Modifier else Modifier.clickable {open(person.id)}).padding(start=6.dp,bottom=10.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        PartyAvatar(person,Modifier.size(42.dp))
        Text(person.name+"的生日",style=MaterialTheme.typography.titleSmall)
    }
}

@Composable internal fun PersonBirthdays(p:Person,linked:List<PersonRecord>,close:()->Unit,open:(PersonRecord)->Unit) {
    val rows=remember(p,linked){linked.filter { it.date.isBirthday(p.birthday) }.sortedByDescending { it.date }}
    JournalPage("历年生日",close,{}) {
        BirthdayList(listOf(p))
        if(rows.isEmpty()) JournalEmptyState("还没有生日当天的共同记录","",JournalIcons.Calendar)
        else LazyColumn(verticalArrangement=Arrangement.spacedBy(12.dp)) {
            items(rows,key={it.key}) { r ->
                Surface(onClick={open(r)},shape=personalCard,color=Paper) {
                    Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                        QuietText(r.date.format(fullDateFormat)+" · "+r.type)
                        val excerpt = r.excerpt(listOf(p.name)+p.aliases)
                        if(excerpt.isNotBlank())Text(excerpt,style=MaterialTheme.typography.bodyMedium,maxLines=4)
                    }
                }
            }
        }
    }
}
