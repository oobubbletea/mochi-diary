package com.localdiary.android

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.localdiary.android.data.*
import java.time.*
import kotlinx.coroutines.*

import android.graphics.Bitmap
import android.graphics.Canvas as Native
import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import android.text.TextPaint
import android.text.TextUtils
import java.time.format.DateTimeFormatter

internal data class MonthPage(val month:YearMonth,val days:Set<Int>,val counts:List<Int>,
    val teas:Int,val coffee:Int,val hot:Int,val rain:Int,val latest:String?,
    val top:String?,val meetings:Int,val mentions:Int,val topId:String?)

internal fun monthPage(month:YearMonth,entries:List<DiaryEntry>,notes:List<Thought>,food:List<Thought>,
                       people:List<Person>,cutoff:Int):MonthPage {
    val d=entries.filter { YearMonth.from(LocalDate.ofEpochDay(it.epochDay))==month }
    val n=notes.filter { YearMonth.from(thoughtTime(it))==month }
    val f=food.filter { YearMonth.from(thoughtTime(it))==month }
    val records=personRecords(d,n+f)
    val matches=groupPersonRecords(people,records)
    val visits=people.map { person ->
        val count=matches[person.id]?.linked.orEmpty().filter { it.key in person.meetings }.map { it.date }.distinct().size
        person to count
    }.maxByOrNull {it.second}?.takeIf {it.second>0}
    val top=if(visits==null) annualMentions(people,records,month.year).firstOrNull() else null
    val drinks=f.map {it.foodDetails}.filter {it.recordedKind==FoodKind.Drink}
    val weather=weatherYear(d)
    val last=d.map {Instant.ofEpochMilli(it.createdAt).atZone(ZoneId.systemDefault()).toLocalTime()}
        .maxByOrNull { it.minusHours(cutoff.toLong()) }
    return MonthPage(month,records.mapTo(sortedSetOf()){ it.date.dayOfMonth },listOf(d.size,n.size,f.size),
        drinks.count { it.typeOfDrink==DrinkType.MilkTea },drinks.count { it.typeOfDrink==DrinkType.Coffee },
        weather.counts["melt"] ?: 0, weather.rainDays,
        last?.format(DateTimeFormatter.ofPattern("HH:mm")),visits?.first?.name ?: top?.person?.name,
        visits?.second ?: 0,top?.records?.size ?: 0,visits?.first?.id ?: top?.person?.id)
}

private class PaperPrint(context:android.content.Context, height:Int, hue:Int) {
    val image=Bitmap.createBitmap(1080,height,Bitmap.Config.ARGB_8888)
    val c=Native(image)
    val pen=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    val ink=0xff303538.toInt()
    val quiet=0xff666f75.toInt()
    val white=0xffffffff.toInt()
    private val font=context.resources.getFont(R.font.oppo_sans_4)
    private val serif=context.resources.getFont(R.font.noto_serif_sc)
    init { c.drawColor(hue) }
    fun rect(x:Int,y:Int,w:Int,h:Int,r:Int,color:Int) {
        pen.color=color
        c.drawRoundRect(x.toFloat(),y.toFloat(),(x+w).toFloat(),(y+h).toFloat(),r.toFloat(),r.toFloat(),pen)
    }
    fun type(value:String,x:Int,y:Int,sz:Int,width:Int=920,bold:Boolean=false,tint:Int=ink,book:Boolean=false) {
        val t=TextPaint(Paint.ANTI_ALIAS_FLAG).apply{
            typeface=if(book)serif else font
            textSize=sz.toFloat()
            isFakeBoldText=bold
            color=tint
        }
        val line=value.replace(Regex("\\s+")," ")
        c.drawText(TextUtils.ellipsize(line,t,width.toFloat(),TextUtils.TruncateAt.END).toString(),x.toFloat(),y.toFloat(),t)
    }
    fun stripe(y:Int){ for(i in 0..47) rect(92+i*19,y,11,3,2,0xffd5dbdd.toInt()) }
    fun row(y:Int,label:String,value:String) {
        type(label,107,y,36,350,tint=quiet)
        type(value,488,y,43,480,bold=true)
    }
    fun print(bitmap:Bitmap,x:Int,y:Int,w:Int,h:Int,angle:Float) {
        c.save()
        c.rotate(angle,x+w/2f,y+h/2f)
        rect(x-11,y-11,w+22,h+28,9,0xffeceeea.toInt())
        val s=minOf(w.toFloat()/bitmap.width,h.toFloat()/bitmap.height)
        val dx=(w-bitmap.width*s)/2
        val dy=(h-bitmap.height*s)/2
        c.drawBitmap(bitmap,null,RectF(x+dx,y+dy,x+w-dx,y+h-dy),pen.apply{alpha=255})
        c.restore()
    }
}

private fun cup(c:Native,x:Float,y:Float,tilt:Float,milk:Boolean) {
    val pen=Paint(Paint.ANTI_ALIAS_FLAG)
    c.save();c.translate(x,y);c.rotate(tilt)
    pen.color=0xff745e55.toInt()
    c.drawRoundRect(6f,-79f,13f,-34f,5f,5f,pen)
    pen.color=if(milk)0xffe2b688.toInt() else 0xffbc987f.toInt()
    c.drawPath(android.graphics.Path().apply {
        moveTo(-43f,-35f);lineTo(43f,-35f);lineTo(34f,43f);quadTo(33f,51f,23f,51f)
        lineTo(-23f,51f);quadTo(-34f,51f,-34f,40f);close()
    },pen)
    pen.color=0xfffdf9ea.toInt()
    c.drawRoundRect(-48f,-45f,48f,-29f,8f,8f,pen)
    pen.color=0xff684d42.toInt()
    if(milk) for(i in 0..4)c.drawCircle(-23f+i*11,if(i%2==0)34f else 20f,7f,pen)
    else c.drawOval(-12f,-9f,12f,22f,pen)
    c.restore()
}

internal fun android.content.Context.printMonth(m:MonthPage,names:Boolean):Bitmap {
    val tea=m.teas>=3 && m.teas>=m.coffee
    val coffee=m.coffee>=3 && !tea
    val wet=m.rain>=3 && !coffee && !tea
    val hot=m.hot>=2 && !coffee && !tea && !wet
    val hue=when { tea->0xfff6eee4;coffee->0xffe9eee8;wet->0xffe4eef4;hot->0xfff7ede1;else->0xffecebf5 }.toInt()
    return with(PaperPrint(this,1560,hue)) {
        type("${m.month.year}   /   月末结算单",76,112,36,bold=true)
        type("${m.month.monthValue} 月",72,278,124,bold=true)
        type("记录了 ${m.days.size} 天",79,367,45,440,book=true)
        c.save();c.translate(518f,25f)
        val artist=MochiArtist().apply {outfit=readOutfit().copy(pet=AvatarTrim.NONE)}
        artist.paint(c,472f,420f,when{tea->Pose.Pearls;coffee->Pose.Hot;wet||hot->Pose.Typing;else->Pose.Books},2.8f,
            weather=if(wet)"rain" else if(hot)"sun+melt" else null)
        c.restore()
        if(tea || coffee) {
            cup(c,597f,379f,-12f,tea);cup(c,961f,359f,9f,tea)
            if(m.teas+m.coffee>=8) cup(c,491f,409f,8f,tea)
        }
        rect(48,482,984,1006,56,white)
        for((i,label) in listOf("日记","碎碎念","吃喝").withIndex()){
            type(label,104+306*i,579,35,tint=quiet)
            type(m.counts[i].toString(),104+306*i,674,70,253,bold=true)
        }
        stripe(735)
        row(839,"奶茶与咖啡","${m.teas} 杯  /  ${m.coffee} 杯")
        row(954,"热化了","${m.hot} 天")
        row(1069,"下过雨","${m.rain} 天")
        if(m.latest!=null) row(1184,"最晚写日记",m.latest)
        else row(1184,"有记录的日子","${m.days.size} 天")
        val friend=if(names) m.top else null
        if(m.top==null) row(1299,"这月共记下","${m.counts.sum()} 条")
        else row(1299,if(m.meetings>0)"见面最多" else "提及最多",when {
            m.meetings>0->listOfNotNull(friend,"${m.meetings} 天").joinToString(" · ")
            else->listOfNotNull(friend,"${m.mentions} 条").joinToString(" · ")
        })
        stripe(1360)
        val step=874f/m.month.lengthOfMonth()
        for(i in 1..m.month.lengthOfMonth()){
            val x=(103+(i-1)*step).toInt()
            rect(x,1413,step.toInt()-6,22,8,if(i in m.days)0xff79988f.toInt() else 0xffe9edee.toInt())
        }
        image
    }
}

// An opt-in belongs to the actual material in the preview, including after
// recreation. Save just its digest, never the person's name or conversation.
@Composable internal fun rememberPrintChoice(fields:List<String>?):Pair<Boolean,(Boolean)->Unit> {
    val version=remember(fields){fields?.let { parts->
        versionOf(buildString{for(part in parts)append(part.length).append(':').append(part)})
    }}
    var allowed by rememberSaveable{mutableStateOf<String?>(null)}
    return (version!=null && allowed==version) to {show:Boolean-> allowed=if(show)version else null }
}

@Composable internal fun MonthPrints(year:Int,d:List<DiaryEntry>,n:List<Thought>,f:List<Thought>,close:()->Unit) {
    val app=LocalContext.current.applicationContext as DiaryApplication
    val people by remember(app){app.database.personal().people()}.collectAsState(initial=null)
    val months=remember(year,d,n,f){
        (d.map{LocalDate.ofEpochDay(it.epochDay)}+(n+f).map {thoughtTime(it).toLocalDate()})
            .filter { it.year==year }.map {it.monthValue}.distinct().sortedDescending()
    }
    var choice by rememberSaveable(year){mutableIntStateOf(0)}
    val month=choice.takeIf {it in months} ?: months.firstOrNull()
    val page by key(year,month,d,n,f,people){produceState<MonthPage?>(null){
        val list=people
        if(month!=null && list!=null) value=withContext(Dispatchers.Default){monthPage(YearMonth.of(year,month),d,n,f,list,app.diaryCutoff())}
    }}
    val (names,setNames)=rememberPrintChoice(page?.let{listOf(it.month.toString(),it.topId.orEmpty(),it.top.orEmpty())})
    val print by key(page,names){produceState<Bitmap?>(null){
        page?.let {value=withContext(Dispatchers.Default){app.printMonth(it,names)}}
    }}
    PanelPage("月末结算单",close,actions={PrintActions(print,"${year}年${month}月")}) {
        if(month==null) JournalEmptyState("这一年还没有记录","",JournalIcons.Calendar)
        else {
            LazyRow(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                items(months){i->
                    Text("${i} 月",Modifier.clip(CircleShape).background(if(i==month)DateWash else CardPaper)
                        .clickable { choice=i }.padding(horizontal=18.dp,vertical=12.dp),
                        color=if(i==month)DateAccent else Ink,style=MaterialTheme.typography.labelLarge)
                }
            }
            if(page?.top!=null) TogglePrint("显示朋友名字",names,setNames)
            print?.let { Image(it.asImageBitmap(),"月报预览",Modifier.fillMaxWidth().weight(1f).padding(vertical=10.dp)) }
                ?: LinearProgressIndicator(Modifier.fillMaxWidth())
        }
    }
}
@Composable private fun TogglePrint(label:String,checked:Boolean,change:(Boolean)->Unit) {
    Row(Modifier.fillMaxWidth().clip(journalFieldShape).toggleable(checked,role=Role.Switch,onValueChange=change)
        .heightIn(min=48.dp).padding(horizontal=8.dp),verticalAlignment=Alignment.CenterVertically){
        Text(label,Modifier.weight(1f),style=MaterialTheme.typography.bodyMedium)
        JournalToggle(checked,null)
    }
}

private fun SharedDays.printLocations()=places.map{it.point.name}.filter(String::isNotBlank).distinct()
private fun SharedDays.printLines()=talks.firstOrNull()?.second?.messages.orEmpty().take(2)

internal suspend fun DiaryApplication.friendPrint(p:Person,days:SharedDays,linked:List<PersonRecord>,
         mentioned:List<PersonRecord>,me:AvatarLook,showName:Boolean,showPlaces:Boolean,showChat:Boolean,refs:List<String>,
         photoVersions:List<String>?=null):Bitmap {
    val shots=mutableListOf<Bitmap>()
    try {
        for((index,ref) in refs.withIndex()){
            val photo=photos.decode(ref,630)
            if(photo!=null)shots.add(photo)
            if(photoVersions!=null && (photo==null || photo.cardPixels()!=photoVersions.getOrNull(index)))
                throw CardChanged("照片有变化，请重新选择")
        }
        val meetingDays=linked.filter{it.key in p.meetings}.map{it.date}.distinct()
        val first=mentioned.minByOrNull{it.date}
        val locations=days.printLocations()
        val talk=days.printLines()
        val includeChat=showChat && talk.isNotEmpty()
        val fmt=DateTimeFormatter.ofPattern("yyyy / MM / dd")
        val facts=buildList {
            if(first!=null) add("第一次提起" to first.date.format(fmt))
            else days.first?.let { add("第一条记录" to it.format(fmt)) }
            add("共同记录" to "${linked.size} 条")
            if(meetingDays.isNotEmpty()) add("见过面" to "${meetingDays.size} 天")
            if(locations.isNotEmpty()) add("一起去过" to if(showPlaces) locations.joinToString("、") else "${locations.size} 个地点")
            if(days.talks.isNotEmpty()) add("留下的对话" to "${days.talks.size} 段")
            val recent=linked.maxOfOrNull { it.date }
            if(size<3 && recent!=null && recent!=days.first) add("最近一次记录" to recent.format(fmt))
        }
        val h=1076+facts.size*96+(if(shots.isEmpty())0 else 380)+(if(includeChat) 85+talk.size*105 else 0)
        return with(PaperPrint(this,h,0xffe9eff1.toInt())) {
            type("双人纪念册",68,102,39,bold=true)
            type(if(showName)"我和"+p.name else "我们俩",68,225,84,bold=true)
            val cover=pairPrint(me,AvatarLook.decode(p.avatar),PairScene.Close)
            c.save()
            c.clipPath(android.graphics.Path().apply{addRoundRect(RectF(56f,288f,1024f,931f),48f,48f,android.graphics.Path.Direction.CW)})
            c.drawBitmap(cover,null,RectF(56f,246f,1024f,972f),pen)
            c.restore();cover.recycle()
            rect(56,964,968,h-1026,42,white)
            facts.forEachIndexed { i,(label,value) -> row(1066+i*96,label,value) }
            var y=1016+facts.size*96
            if(shots.isNotEmpty()){
                val w=860/shots.size
                shots.forEachIndexed { i,bitmap-> print(bitmap,126+w*i,y+28,w-34,293,if(i%2==0)-2f else 2f) }
                y+=380
            }
            if(includeChat) {
                stripe(y+8)
                talk.forEachIndexed { i,msg->
                    val top=y+52+105*i
                    val x=if(msg.mine)228 else 110
                    rect(x,top,748,86,32,if(msg.mine)0xffe1ebdc.toInt() else 0xffeff0f2.toInt())
                    type(msg.text,x+29,top+56,35,690,book=true)
                }
            }
            image
        }
    } finally {shots.forEach{it.recycle()}}
}

@Composable internal fun FriendshipAlbum(p:Person,days:SharedDays,linked:List<PersonRecord>,mentioned:List<PersonRecord>,close:()->Unit) {
    val app=LocalContext.current.applicationContext as DiaryApplication
    val me=remember {AvatarLook.decode(app.outfitPrefs().getString("me",null) ?: AvatarLook().encode())}
    val (name,setName)=rememberPrintChoice(listOf(p.id,p.name))
    val (place,setPlace)=rememberPrintChoice(remember(p.id,days.places){listOf(p.id)+days.printLocations()})
    val (chat,setChat)=rememberPrintChoice(remember(p.id,days.talks){
        days.talks.firstOrNull()?.let{(row,conversation)->
            listOf(p.id,row.key,conversation.id)+days.printLines().flatMap{listOf(it.mine.toString(),it.author?.id.orEmpty(),it.text)}
        }
    })
    var scan by remember {mutableIntStateOf(0)}
    val refs by key(p.id,days.pictures,scan){produceState<List<Pair<String,String>>?>(null){
        value=withContext(Dispatchers.IO) {
            buildList {
                for(ref in days.pictures){
                    ensureActive()
                    if(!app.photos.readableImage(ref))continue
                    val photo=app.photos.decode(ref,630) ?: continue
                    try {add(ref to photo.cardPixels())} finally {photo.recycle()}
                    if(size==3)break
                }
            }
        }
    }}
    val (pictures,setPictures)=rememberPrintChoice(refs?.let{listOf(p.id)+it.flatMap{(ref,version)->listOf(ref,version)}})
    val options=listOf(name,place,chat,pictures)
    var problem by remember(p.id){mutableStateOf<String?>(null)}
    val page by key(options,refs,p,days,linked,mentioned){produceState<Bitmap?>(null) {
        if(refs==null)return@produceState
        val selected=if(pictures)refs.orEmpty() else emptyList()
        try {
            value=withContext(Dispatchers.IO) {
                app.friendPrint(p,days,linked,mentioned,me,name,place,chat,selected.map{it.first},selected.map{it.second})
            }
        } catch(changed:CardChanged) {
            setPictures(false)
            problem=changed.message
            scan++
        }
    }}
    PanelPage("双人纪念册",close,actions={PrintActions(page,"双人纪念册")}) {
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)) {
            PanelCard {
                Column(Modifier.padding(horizontal=10.dp,vertical=6.dp)) {
                    TogglePrint("显示名字",name,setName)
                    if(days.places.any{it.point.name.isNotBlank()}) TogglePrint("显示见面地点",place,setPlace)
                    if(!refs.isNullOrEmpty())TogglePrint("放入最近的 ${refs?.size} 张照片",pictures){problem=null;setPictures(it)}
                    if(days.talks.isNotEmpty()) TogglePrint("摘录最近一段对话的开头",chat,setChat)
                }
            }
            problem?.let{QuietText(it)}
            page?.let {Image(it.asImageBitmap(),"双人纪念册预览",Modifier.fillMaxWidth().aspectRatio(it.width.toFloat()/it.height).clip(personalCard))}
                ?: LinearProgressIndicator(Modifier.fillMaxWidth())
        }
    }
}
