package com.localdiary.android

import androidx.activity.compose.BackHandler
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.localdiary.android.data.*
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.*

import java.time.temporal.ChronoUnit

internal data class SharedDays(val first:LocalDate?, val last:LocalDate?,val places:List<MapRecord>,
    val sources:Map<String,CalendarRecord>,val talks:List<Pair<PersonRecord,DiaryPiece.Conversation>>,
    val quotes:Map<String,String>) {
    // A quoted photo can also occur outside this friendship. Keep the latest linked source.
    val photoSources = buildMap<String,CalendarRecord> {
        for (record in sources.values) for (ref in record.pictureRefs()) {
            if (ref !in this) put(ref,record)
        }
    }
    val pictures = photoSources.keys.toList()
}

internal fun sharedDays(p:Person,linked:List<PersonRecord>,diaries:List<DiaryEntry>,moments:List<Thought>,today:LocalDate): SharedDays {
    val meet=p.meetings.toSet()
    val names=(p.aliases+p.name).map { it.trim().lowercase() }.filter(String::isNotBlank).toSet()
    val diary=diaries.associateBy { "diary/"+it.id }
    val brief=moments.associateBy { (if(it.isFood)"food/" else "thought/")+it.id }
    val places=mutableListOf<MapRecord>()
    val sources=linkedMapOf<String,CalendarRecord>()
    val zone=ZoneId.systemDefault()
    val chats=mutableListOf<Pair<PersonRecord,DiaryPiece.Conversation>>()
    val quotes=mutableMapOf<String,String>()
    for(record in linked) {
        val d=diary[record.key]
        val m=brief[record.key]
        if(record.key in meet) (d?.mapRecord() ?: m?.mapRecord())?.let {places.add(it)}
        if(d!=null) sources[record.key]=CalendarRecord.Diary(d,zone)
        else if(m!=null) sources[record.key]=CalendarRecord.Moment(m)
        val conversations=when {
            d!=null && "<!-- diary-chat:" in d.markdown ->
                DiaryPhotoLayout.from(d.markdown,d.photos,d.photoOffsets).pieces().filterIsInstance<DiaryPiece.Conversation>()
            m!=null && !m.isFood -> m.dialogue.thoughtChats()
            else -> emptyList()
        }
        for (chat in conversations) {
            // Linked identities take precedence over matching names. A silent
            // group member or a mention in someone else's line isn't a speaker.
            val legacy=chat.members.isEmpty() && chat.partnerName.trim().lowercase() in names
            val spoken=chat.messages.firstOrNull { !it.mine && (legacy || it.author?.id==p.id) }
            if (!legacy && spoken==null) continue
            chats.add(record to chat)
            if (spoken!=null && record.key !in quotes) quotes[record.key]=p.name+"："+spoken.text
        }
    }
    return SharedDays(linked.minOfOrNull{it.date},linked.filter {it.key in meet && it.date<=today}.maxOfOrNull{it.date},places,sources,chats,quotes)
}

@Composable internal fun Together(p:Person,matches:PersonMatches,days:SharedDays,today:LocalDate,
    open:(PersonRecord)->Unit,onDay:(LocalDate)->Unit,records:LazyListScope.()->Unit) {
    val app=LocalContext.current.applicationContext as DiaryApplication
    var showBirthdays by rememberSaveable(p.id){mutableStateOf(false)}
    val linked=matches.linked
    if(showBirthdays && p.birthday!=null) PersonBirthdays(p,linked,{showBirthdays=false},open)
    val mentioned=remember(matches){linked.filterNot { it.key in matches.meetingOnly }}
    var album by rememberSaveable(p.id) {mutableStateOf(false)}
    if(album) FriendshipAlbum(p,days,linked,mentioned){album=false}
    var tab by rememberSaveable(p.id) { mutableStateOf("记录") }
    val images by key(days.sources,tab){produceState<List<RecordPhoto>?>(null) {
        if(tab!="照片") return@produceState
        value=withContext(Dispatchers.IO) {
            val seen=hashSetOf<String>()
            days.sources.values.flatMap { row->
                row.albumPictures { ref->seen.add(ref) && app.photos.readableImage(ref) }
            }
        }
    }}
    var duo by rememberSaveable(p.id){mutableStateOf(false)}
    val meetings=remember(days.sources,p.meetings,tab) {
        val seen=p.meetings.toSet()
        if(tab=="照片") days.sources.values.filter {it.sourceKey in seen} else emptyList()
    }
    val canPrint=remember(meetings,images) {
        val available=images.orEmpty().mapTo(hashSetOf()){it.ref}
        available.isNotEmpty() && meetings.any { row->row.pictureRefs().any { it in available } }
    }
    if(duo && tab=="照片") {
        // Read capture times only when making a strip. Looking through a
        // friend's photos should not decode every attachment twice.
        val shared by key(meetings){produceState<List<DayPhoto>?>(null) {
            value=dayPhotos(meetings,app.photos)
        }}
        BoothSession(shared,app.photos,person=p){duo=false}
    }
    var viewing by rememberSaveable(p.id) {mutableStateOf<RecordPhoto?>(null)}
    // The timeline draws its own vertical spacing so the line remains continuous.
    val gap=if(tab=="照片" || tab=="对话")14.dp else 0.dp
    LazyColumn(state=key(p.id,tab) { rememberLazyListState() },contentPadding=PaddingValues(16.dp,8.dp,16.dp,28.dp),verticalArrangement=Arrangement.spacedBy(gap)) {
        item {
            PersonalPaper {
                Row(Modifier.padding(vertical=14.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(16.dp)) {
                    Box {
                        EditablePersonAvatar(p,76.dp)
                        if(today.isBirthday(p.birthday)) PartyHat(Modifier.align(Alignment.TopEnd).size(26.dp))
                    }
                    Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(5.dp)) {
                        val info=listOf(p.relationship, p.aliases.joinToString("、")).filter {it.isNotBlank()}.joinToString(" · ")
                        if(info.isNotEmpty()) Text(info,style=MaterialTheme.typography.titleSmall,maxLines=2,overflow=TextOverflow.Ellipsis)
                    p.birthday?.let { birth ->
                        Row(Modifier.fillMaxWidth().clickable {showBirthdays=true}.padding(vertical=6.dp),
                            verticalAlignment=Alignment.CenterVertically) {
                            Text("生日 · "+birthdayText(birth),Modifier.weight(1f),style=MaterialTheme.typography.bodyMedium)
                            JournalIcon(JournalIcons.Forward,"历年生日",Modifier.size(14.dp),tint=SecondaryInk)
                        }
                    }
                    p.metDay?.let {
                        val daysKnown=today.toEpochDay()-it
                        QuietText(when {
                            daysKnown>0 -> "认识了 $daysKnown 天"
                            daysKnown==0L -> "今天认识的"
                            else -> "认识日期 · "+LocalDate.ofEpochDay(it).format(fullDateFormat)
                        })
                    }
                    val first=mentioned.minWithOrNull(personRecordOrder)
                    val latest=mentioned.maxWithOrNull(personRecordOrder)
                    if(first!=null && latest!=null) {
                        val milestones=if(first.key==latest.key) listOf("首次提及" to first)
                            else listOf("最早提及" to first,"最近提及" to latest)
                        for((label,r) in milestones) {
                            Row(Modifier.fillMaxWidth().clickable {open(r)}.padding(vertical=4.dp),
                                verticalAlignment=Alignment.CenterVertically) {
                                Text(label+" · "+r.date.format(fullDateFormat),Modifier.weight(1f),
                                    style=MaterialTheme.typography.bodySmall,color=SecondaryInk)
                                JournalIcon(JournalIcons.Forward,"打开"+label,Modifier.size(14.dp),tint=SecondaryInk)
                            }
                        }
                    }
                    days.last?.let { day ->
                        val since=ChronoUnit.DAYS.between(day,today)
                        Row(Modifier.fillMaxWidth().clickable(onClickLabel="那天的我们"){onDay(day)}
                            .heightIn(min=40.dp), verticalAlignment=Alignment.CenterVertically) {
                            Text(if(since==0L) "今天见过面" else "上次见面 · ${since} 天前",
                                Modifier.weight(1f),style=MaterialTheme.typography.bodyMedium)
                            JournalIcon(JournalIcons.Forward,null,Modifier.size(14.dp),tint=SecondaryInk)
                        }
                    }
                    if(first==null && days.last==null && info.isEmpty() && p.metDay==null && p.birthday==null)
                        Text(p.name,style=MaterialTheme.typography.titleMedium,maxLines=2,overflow=TextOverflow.Ellipsis)
                    }
                }
                if(linked.isNotEmpty()) {
                    Row(Modifier.fillMaxWidth().padding(bottom=14.dp), horizontalArrangement=Arrangement.SpaceEvenly) {
                        for(kind in RecordKind.entries) {
                            Text(kind.label+" "+linked.count { it.type==kind.label },
                                style=MaterialTheme.typography.labelMedium,color=SecondaryInk)
                        }
                    }
                }
                if(linked.isNotEmpty()) Row(Modifier.fillMaxWidth().clip(personalCard).background(Paper).clickable { album=true }.padding(horizontal=14.dp,vertical=10.dp), verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                    JournalIcon(JournalIcons.Diary,null,Modifier.size(21.dp))
                    Text("双人纪念册",Modifier.weight(1f),style=MaterialTheme.typography.titleSmall)
                    JournalIcon(JournalIcons.Forward,null,Modifier.size(15.dp))
                }
                Spacer(Modifier.height(10.dp))
                JournalSegments(listOf("记录","照片","地点","吃喝","对话"),tab,{it},Modifier.padding(bottom=10.dp)) { tab=it }
            }
        }
        when(tab) {
            "记录" -> records()
            "照片" -> {
                val refs=images.orEmpty()
                if(images==null) item {LinearProgressIndicator(Modifier.fillMaxWidth())}
                else if(refs.isEmpty()) item {JournalEmptyState("还没有照片","关联记录里的照片会出现在这里。",JournalIcons.Photo)}
                else {
                    item {
                        if(canPrint) PersonalPaper {
                            SettingRow("双人拍贴",horizontalPadding=0.dp,symbol=JournalIcons.PhotoStrip){duo=true}
                        }
                        PersonalLabel("共同记录里的照片  ·  ${refs.size}")
                    }
                    items(refs.chunked(3)) { group ->
                        Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                            group.forEach { photo ->
                                Box(Modifier.weight(1f).aspectRatio(1f).clip(RoundedCornerShape(16.dp))
                                    .clickable(onClickLabel="查看照片") { viewing=photo }) {
                                    AlbumThumbnail(app.photos,photo)
                                }
                            }
                            repeat(3-group.size) {Spacer(Modifier.weight(1f))}
                        }
                    }
                }
            }
            "吃喝" -> {
                val food=linked.filter {it.type=="吃喝"}
                val shared=food.filter {it.key in p.meetings}
                val mentions=food.filterNot {it.key in p.meetings}
                if(food.isEmpty()) item {JournalEmptyState("还没有一起吃喝的记录","记录吃喝时，在「和谁一起」里选中对方。",JournalIcons.Cup)}
                for((title,rows) in listOf("一起吃喝" to shared,"只提到过" to mentions)) {
                    if(rows.isEmpty())continue
                    item {
                        Spacer(Modifier.height(10.dp))
                        PersonalLabel(title+" · "+rows.size)
                    }
                    collectionTimeline(rows,{it.key},{it.date},dayHeading={SharedDateHeading(it,onDay)}) { source ->
                        val entry=days.sources[source.key] as? CalendarRecord.Moment ?: return@collectionTimeline
                        val foodRow=entry.entry
                        val (name,note)=foodListText(foodRow)
                        Row(Modifier.fillMaxWidth().clip(journalFieldShape).clickable(onClickLabel="查看吃喝"){open(source)},
                            horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                                SharedRecordClock(source.type,entry)
                                Text(name,style=MaterialTheme.typography.titleSmall,maxLines=2,overflow=TextOverflow.Ellipsis)
                                if(note.isNotBlank() && note!=name)
                                    Text(note,style=MaterialTheme.typography.bodyMedium,color=SecondaryInk,maxLines=2,overflow=TextOverflow.Ellipsis)
                                if(foodRow.text.isNotBlank() && foodRow.text!=note && foodRow.text!=name)
                                    Text(foodRow.text,style=MaterialTheme.typography.bodyMedium,maxLines=2,overflow=TextOverflow.Ellipsis)
                            }
                            foodRow.photos.firstOrNull()?.let { PhotoThumbnail(app.photos,it,Modifier.size(60.dp).clip(RoundedCornerShape(15.dp))) }
                        }
                    }
                }
            }
            "对话" -> {
                if(days.talks.isEmpty()) item {JournalEmptyState("还没有对话","插入对话时，点顶部人像关联这位朋友。",JournalIcons.Conversation)}
                items(days.talks) { (record,chat) ->
                    PersonalPaper {
                        Row(Modifier.fillMaxWidth().clickable {open(record)}.padding(vertical=10.dp),verticalAlignment=Alignment.CenterVertically) {
                            Text(record.date.format(fullDateFormat)+" · "+record.type,Modifier.weight(1f),style=MaterialTheme.typography.labelMedium,color=SecondaryInk)
                            JournalIcon(JournalIcons.Forward,"打开"+record.type,Modifier.size(16.dp))
                        }
                        DiaryConversation(chat)
                    }
                }
            }
            else -> {
                if(days.places.isEmpty()) item {JournalEmptyState("还没有共同地点","给带地点的记录标记「见面」，这里就会留下足迹。",JournalIcons.Pin)}
                else {
                    item {
                        Spacer(Modifier.height(14.dp))
                        SharedMap(app,days.places)
                        Spacer(Modifier.height(8.dp))
                    }
                    collectionTimeline(days.places,{it.key},{it.date},dayHeading={SharedDateHeading(it,onDay)}) { place ->
                        val key=place.kind.name.lowercase()+"/"+place.id
                        Column(Modifier.fillMaxWidth().clip(journalFieldShape).clickable(onClickLabel="查看原记录"){
                            linked.firstOrNull { it.key==key }?.let(open)
                        },verticalArrangement=Arrangement.spacedBy(8.dp)) {
                            SharedRecordClock(place.kind.label,days.sources[key])
                            Text(place.point.name.ifBlank {place.title},style=MaterialTheme.typography.titleSmall,maxLines=2,overflow=TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
    val jump=LocalOpenPhotoSource.current
    viewing?.let { opened ->
        val pages=rememberViewerPages(opened,images) ?: return@let
        AlbumViewer(app.photos,opened,pages,onSource={photo->
            viewing=null
            days.photoSources[photo.ref]?.takeIf { it.sourceKey==photo.source }?.let { source ->
                if(jump!=null) jump(source.id,source.kind==RecordKind.Diary,photo.ref)
                else linked.firstOrNull {it.key==source.sourceKey}?.let(open)
            }
        }) {viewing=null}
    }
}

@Composable private fun SharedMap(app:DiaryApplication,places:List<MapRecord>) {
    val files by app.maps.installed.collectAsState()
    val grouped=remember(places){MapSites(places).groups(places)}
    var selected by rememberSaveable {mutableIntStateOf(-1)}
    val pins=remember(grouped) { grouped.map { (pair,values)->DiaryPin(Place(pair.first,pair.second),values.size) } }
    val camera=remember(pins,selected) {
        val points=pins.map {it.point}
        val north=points.maxOf{it.lat};val south=points.minOf{it.lat}
        val east=points.maxOf{it.lon};val west=points.minOf{it.lon}
        val span=maxOf((north-south)*1.6,east-west,0.005)
        val zoom=kotlin.math.floor(kotlin.math.log2(240.0/span)).toInt().coerceIn(2,15)
        Camera(points.getOrNull(selected) ?: Place((north+south)/2,(east+west)/2),if(selected<0)zoom else 15,selected+1)
    }
    Box(Modifier.fillMaxWidth().height(240.dp).clip(personalCard)) {
        DiaryBasemap(files,camera,pins,null,onPin={point->selected=pins.indexOfFirst{it.point==point}},onCamera={_,_->})
        if(selected in pins.indices) {
            val ref=pins[selected].point
            Surface(onClick={selected=-1},modifier=Modifier.align(Alignment.BottomCenter).padding(12.dp),shape=CircleShape,color=CardPaper) {
                Text(grouped[ref.lat to ref.lon]?.first()?.point?.name.orEmpty().ifBlank {"回到全图"}+"  ×",Modifier.padding(horizontal=14.dp,vertical=8.dp),maxLines=1,overflow=TextOverflow.Ellipsis)
            }
        }
    }
}
