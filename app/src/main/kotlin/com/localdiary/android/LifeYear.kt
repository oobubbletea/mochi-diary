package com.localdiary.android

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.localdiary.android.data.*
import java.time.*
import kotlinx.coroutines.*

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asImageBitmap

internal data class FirstNote(val record: PersonRecord,val group: String,val name: String)
internal data class LifeYear(val year:Int, val days:Int, val counts: List<Int>, val months:List<Int>,
    val drink:NameCount?,val drinks:Int,val byDrink:Map<DrinkType,Int>,val favoriteType:DrinkType?,val friend:PersonMentions?,val friends:Int,
    val nights:Int,val moods:List<Mood>,val firsts:List<FirstNote>,val busiest:LocalDate?,val cutoff:Int=4,val busiestCount:Int=0,val foodDays:Int=0)

internal fun lifeYear(year:Int, entries:List<DiaryEntry>, notes:List<Thought>, food:List<Thought>, people:List<Person>,names:PlaceNames?=null,cutoff:Int=4):LifeYear {
    val records=personRecords(entries,notes+food)
    val annual=records.filter { it.date.year==year }
    val days=annual.groupBy { it.date }
    val drinks=food.filter { thoughtTime(it).year==year && it.foodDetails.recordedKind==FoodKind.Drink }
    val friends=annualMentions(people,records,year)
    val mentions=groupPersonRecords(people,records,false)
    val matches=groupPersonRecords(people,records)
    val firsts=mutableListOf<FirstNote>()
    val seen=hashSetOf<Pair<String,String>>()
    fun first(row:PersonRecord?,type:String,text:String?) {
        val name=text?.trim()?.takeIf { it.isNotBlank() } ?: return
        if(row!=null && seen.add(type to nameKey(name)) && row.date.year==year) firsts+=FirstNote(row,type,name)
    }
    val places=entries.associateBy { it.id }
    val moments=(notes+food).associateBy { it.id }
    for(r in records.asReversed()) {
        val id=r.key.substringAfter('/')
        val moment=if(r.type=="日记") null else moments[id]
        val diary=if(moment==null)places[id] else null
        val place=moment?.placeName ?: diary?.placeName
        val city=names?.recordedCity(moment?.latitude?:diary?.latitude,moment?.longitude?:diary?.longitude)
        first(r,"城市",city)
        if(place!=city)first(r,"地点",place)
        val details=moment?.foodDetails ?: continue
        if(nameKey(place.orEmpty())!=nameKey(details.shopName))first(r,"店铺",details.shopName)
        if(details.recordedKind==FoodKind.Drink)first(r,"饮品",details.drinkName)
    }
    for(p in people) {
        val met=matches[p.id]?.linked?.lastOrNull { it.key in p.meetings }
        val mentioned=mentions[p.id]?.linked?.lastOrNull()
        if(met?.date?.year==year)firsts+=FirstNote(met,"标记见面",p.name)
        if(mentioned?.date?.year==year)firsts+=FirstNote(mentioned,"提到",p.name)
    }
    val diaries=entries.filter { LocalDate.ofEpochDay(it.epochDay).year==year }
    val moods=mutableMapOf<Mood,Double>()
    diaries.groupBy { it.epochDay }.values.forEach { rows ->
        val daily=resolveDiaryMoods(rows.flatMap { it.moods })
        daily.forEach { moods[it]=moods.getOrDefault(it,0.0)+1.0/daily.size }
    }
    val top=counts(drinks.map{it.foodDetails.drinkName}).firstOrNull()
    return LifeYear(year,days.size,RecordKind.entries.map { kind -> annual.count { it.type==kind.label } },
        (1..12).map { month-> days.keys.count { it.monthValue==month } },
        top,drinks.size,drinks.groupingBy{it.foodDetails.typeOfDrink}.eachCount(),drinks.firstOrNull{it.foodDetails.drinkName==top?.name}?.foodDetails?.typeOfDrink,
        friends.firstOrNull(),friends.size,
        diaries.count { Instant.ofEpochMilli(it.createdAt).atZone(ZoneId.systemDefault()).hour<cutoff },
        moods.keys.sortedByDescending { moods[it] }.take(3),firsts.sortedBy { it.record.date },
        days.maxByOrNull { it.value.size }?.key,cutoff, days.values.maxOfOrNull { it.size } ?: 0,
        days.values.count { rows -> rows.any { it.type=="吃喝" } })
}

@Composable internal fun LifeReport(year:Int,entries:List<DiaryEntry>,notes:List<Thought>,food:List<Thought>,
    back:()->Unit,open:(PersonRecord)->Unit) {
    val context=LocalContext.current
    val app=context.applicationContext as DiaryApplication
    val people by remember(app){app.database.personal().people()}.collectAsState(initial=null)
    val story by key(year,entries,notes,food,people){produceState<LifeYear?>(null) {
        val list=people ?: return@produceState
        value=withContext(Dispatchers.Default){lifeYear(year,entries,notes,food,list,app.placeNames,app.diaryCutoff())}
    }}
    var first by rememberSaveable {mutableStateOf(false)}
    val (showName,setShowName)=rememberPrintChoice(story?.friend?.person?.let{listOf(year.toString(),it.id,it.name)})
    val op=rememberSaveOperation()
    SummaryHeading("${year} 年生活手记",{if(!op.busy)back()})
    JournalSegments(listOf(false,true),first,{if(it)"那些第一次" else "分享长图"},
        Modifier.padding(horizontal=16.dp,vertical=6.dp),enabled=!op.busy){first=it}
    val data=story
    if(data==null) { LinearProgressIndicator(Modifier.fillMaxWidth());return }
    if(data.days==0){JournalEmptyState("这一年还没有记录","");return}
    if(first) {
        LazyColumn(contentPadding=personalInsets,verticalArrangement=Arrangement.spacedBy(10.dp)) {
            item { QuietText("按第一次出现在记录里的日期排列。") }
            if(data.firsts.isEmpty())item { JournalEmptyState("今年还没有新条目","第一次写到的朋友、地点和饮品会出现在这里。") }
            items(data.firsts) { note->
                Surface(onClick={open(note.record)},shape=personalCard,color=CardPaper) {
                    Row(Modifier.padding(16.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(14.dp)) {
                        val date=note.record.date
                        Text("%02d.%02d".format(date.monthValue,date.dayOfMonth),style=MaterialTheme.typography.titleMedium)
                        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                            Text(note.name,style=MaterialTheme.typography.titleSmall)
                            QuietText(note.group+" · "+note.record.type)
                        }
                        JournalIcon(JournalIcons.Forward,"查看原记录",Modifier.size(18.dp),tint=SecondaryInk)
                    }
                }
            }
        }
        return
    }
    val image by key(data,showName){ produceState<Bitmap?>(null) {
        value=withContext(Dispatchers.Default){ app.drawLifeYear(data,showName) }
    } }
    val export = LocalDocumentExport.current
    val bitmap=image
    val checkPrint=rememberPrintCheck(bitmap,year.toString())
    Column(Modifier.fillMaxSize()) {
    val scroll=rememberScrollState()
    Box(Modifier.fillMaxWidth().weight(1f).padding(horizontal=16.dp,vertical=6.dp).clip(personalCard),contentAlignment=Alignment.Center) {
        Column(Modifier.fillMaxWidth().verticalScroll(scroll)) {
            if(bitmap!=null)Image(bitmap.asImageBitmap(),"年度手记预览",Modifier.fillMaxWidth().aspectRatio(bitmap.width.toFloat()/bitmap.height))
        }
        if(bitmap==null)CircularProgressIndicator()
    }
    op.error?.let{Text(it,Modifier.padding(horizontal=20.dp))}
    Row(Modifier.fillMaxWidth().padding(horizontal=16.dp,vertical=6.dp),verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        if(data.friend!=null) Row(Modifier.weight(1f).clip(CircleShape).clickable(enabled=!op.busy && !export.busy) { setShowName(!showName) }.padding(6.dp),
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            JournalSelectionMark(showName)
            Text("显示朋友名字",style=MaterialTheme.typography.labelMedium)
        } else Spacer(Modifier.weight(1f))
        FilledTonalButton({bitmap?.let { export.saveImage("${year}年生活手记.png",it,checkPrint) }},enabled=bitmap!=null&&!op.busy&&!export.busy) {Text("保存")}
        Button({if(bitmap!=null)op.run("分享失败，请重试"){
            app.shareImage(bitmap){intent->checkPrint();context.startActivity(intent)}
        }},
            enabled=bitmap!=null&&!op.busy&&!export.busy,colors=ButtonDefaults.buttonColors(containerColor=Ink,contentColor=CardPaper)){Text("分享")}
    }
}
}
