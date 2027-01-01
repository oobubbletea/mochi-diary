package com.localdiary.android

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.localdiary.android.data.LocalPhotos
import com.localdiary.android.data.Thought
import com.localdiary.android.data.Visit
import java.time.format.DateTimeFormatter
import java.util.Locale

private val quoteClock = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)

private fun momentCaption(item: Thought) = if (item.isFood) {
    listOf(item.foodDetails.drinkName, item.foodDetails.shopName, item.text)
        .filter { it.isNotBlank() }.joinToString(" · ").ifBlank { if (item.photos.isEmpty()) "吃喝" else "" }
} else item.text.ifBlank {
    if (item.dialogue.isNotEmpty()) "对话 · " + item.dialogue.thoughtChats().sumOf { it.messages.size } + " 条"
    else if (item.photos.isEmpty()) thoughtMood(item.mood)?.label.orEmpty() else ""
}

internal fun Thought.quoteTime(day:java.time.LocalDate?=null):String {
    val time=thoughtTime(this)
    return (if(day!=null && time.toLocalDate()==day.plusDays(1)) "次日 " else "")+time.format(quoteClock)
}

internal fun citedMoments(pieces: List<DiaryPiece>, candidates: List<Thought>): Map<String, DiaryPiece.Moment> = buildMap {
    for (quote in pieces.filterIsInstance<DiaryPiece.Moment>()) {
        // Older quotes stored a snapshot without the source ID. Only infer a unique text match.
        val source = quote.sourceId ?: candidates.singleOrNull { item ->
            quote.text.isNotBlank() && quote.text == momentCaption(item) && quote.clock == item.quoteTime() && quote.mood == item.mood
        }?.id
        if (source != null && source !in this) put(source, quote)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MomentPicker(moments: List<Thought>, photos: LocalPhotos, dismiss: () -> Unit,
                          citations: Map<String, DiaryPiece.Moment>,
                          locate: (DiaryPiece.Moment) -> Unit, day: java.time.LocalDate? = null,
                          visits:List<Visit> = emptyList(), linked:Set<String> = emptySet(),
                          toggleVisit:(Visit)->Unit = {},
                          insert: (Thought, String, List<String>) -> Unit) {
    var health by rememberSaveable { mutableStateOf(false) }
    if(health) {
        VisitTrayPicker(visits,day,linked,{health=false},toggleVisit)
        return
    }
    val today=currentJournalDay()
    val sameDay=remember(visits,day,today) { visits.filter { it.covers(day,today) } }
    var id by rememberSaveable { mutableStateOf<String?>(null) }
    val moment = moments.find { it.id == id }
    val rows = remember(moments) { moments.sortedBy { it.createdAt } }
    val category = if (moment?.isFood == true) "吃喝" else "碎碎念"
    val fontScale=androidx.compose.ui.platform.LocalDensity.current.fontScale
    val rowLimit=((journalWindowSize().height.value * .56f) / (92 * fontScale)).toInt().coerceIn(2,5)
    val fullPage=rows.size+sameDay.size>rowLimit || (moment!=null && (moment.text.length>160 || moment.text.lines().size>6))
    val back:()->Unit={if(fullPage && moment!=null) id=null else dismiss()}
    JournalFormSheet(if(moment==null) "当天记录" else "插入这条$category",back,
        showCloseButton=false,fullPage=fullPage,actions={}) {
            if (moment == null) {
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                    if(day!=null) QuietText(day.format(fullDateFormat))
                    Spacer(Modifier.weight(1f))
                    if(visits.isNotEmpty()) TextButton(onClick={health=true}) {
                        JournalIcon(JournalIcons.Heart,null,Modifier.size(17.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("健康记录")
                    }
                }
                if (rows.isEmpty() && sameDay.isEmpty()) JournalEmptyState("这一天还没有可引用的记录","",JournalIcons.Thoughts)
                LazyColumn(Modifier.weight(1f,fill=false)) {
                    items(sameDay,key={"visit/"+it.id}) { v ->
                        Box(Modifier.padding(vertical=5.dp)) { VisitTrayItem(v,day,v.id in linked,toggleVisit) }
                    }
                    items(rows, key = { it.id }) { item ->
                        val label = if(item.isFood) "吃喝" else "碎碎念"
                        val clock = item.quoteTime(day)
                        val citation = citations[item.id]
                        val dot=if(citation==null) Clay else SecondaryInk
                        val line=SecondaryInk.copy(alpha=.22f)
                        Row(Modifier.fillMaxWidth().drawBehind {
                            val x=5.dp.toPx()
                            val middle=size.height/2
                            drawLine(line,Offset(x,if(item===rows.first())middle else 0f),
                                Offset(x,if(item===rows.last())middle else size.height),1.dp.toPx())
                            drawCircle(dot,3.dp.toPx(),Offset(x,middle))
                        }.padding(start=17.dp,top=5.dp,bottom=5.dp)
                            .clip(personalCard).background(Paper).clickable { if (citation == null) id = item.id else locate(citation) }.padding(start=12.dp,end=4.dp,top=14.dp,bottom=14.dp),
                            horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(clock, color = Clay, style = MaterialTheme.typography.labelMedium)
                            Column(Modifier.weight(1f)) {
                                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                                    JournalIcon(if(item.isFood)JournalIcons.Cup else JournalIcons.Thoughts,null,Modifier.size(15.dp),tint=SecondaryInk)
                                    Text(label,style=MaterialTheme.typography.bodySmall,color=SecondaryInk)
                                    thoughtMood(item.mood)?.let {ThoughtSticker(it,Modifier.size(18.dp))}
                                }
                                Spacer(Modifier.height(4.dp))
                                val caption = momentCaption(item)
                                if (caption.isNotBlank()) Text(caption, maxLines = 2, overflow = TextOverflow.Ellipsis, fontFamily = journalSerif)
                                item.placeName?.takeIf { it.isNotBlank() }?.let { place ->
                                    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                                        JournalIcon(JournalIcons.Pin,null,Modifier.size(14.dp))
                                        Text(place,style=MaterialTheme.typography.labelSmall,color=SecondaryInk,maxLines=1,overflow=TextOverflow.Ellipsis)
                                    }
                                }
                            }
                            if (item.photos.isNotEmpty()) Box {
                                PhotoThumbnail(photos,item.photos.first(),Modifier.size(54.dp).clip(RoundedCornerShape(10.dp)))
                                if (item.photos.size>1) Text(item.photos.size.toString(), Modifier.align(Alignment.BottomEnd)
                                    .background(Ink.copy(alpha=.72f),RoundedCornerShape(6.dp)).padding(horizontal=5.dp),
                                    style=MaterialTheme.typography.labelSmall,color=CardPaper)
                            }
                            IconButton({
                                if (citation != null) locate(citation) else insert(item, momentCaption(item), item.photos)
                            }) {
                                JournalIcon(if (citation == null) JournalIcons.Plus else JournalIcons.Check,
                                    (if (citation == null) "插入 " else "定位到已插入的 ") + clock + " 的" + label, Modifier.size(18.dp))
                            }
                        }
                    }
                }
            } else key(moment.id) {
                val clock = moment.quoteTime(day)
                val caption = momentCaption(moment)
                var useText by rememberSaveable { mutableStateOf(caption.isNotBlank()) }
                var chosen by rememberSaveable { mutableStateOf<List<String>>(moment.photos.toList()) }
                Text(clock + " · " + category, color = Clay, style = MaterialTheme.typography.labelMedium)
                val place = moment.placeName.orEmpty().trim()
                var usePlace by rememberSaveable { mutableStateOf(false) }
                Column(Modifier.weight(1f,fill=fullPage).verticalScroll(rememberScrollState())) {
                if (place.isNotEmpty()) Row(Modifier.fillMaxWidth().toggleable(usePlace,role=Role.Checkbox) { usePlace=it }
                    .padding(vertical=10.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    JournalIcon(JournalIcons.Pin,null,Modifier.size(16.dp))
                    Text(place,Modifier.weight(1f),color=SecondaryInk,style=MaterialTheme.typography.bodyMedium)
                    JournalSelectionMark(usePlace)
                }
                if (caption.isNotBlank()) Row(Modifier.fillMaxWidth().toggleable(useText,role = Role.Checkbox) { useText = it }
                    .padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(caption, Modifier.weight(1f), fontFamily = journalSerif)
                    JournalSelectionMark(useText)
                }
                fun setPhoto(ref:String, include:Boolean) {
                    chosen = ArrayList(if (include) chosen + ref else chosen - ref)
                }
                val preview = rememberPhotoPreview(photos, { ref ->
                    PreviewCheck(ref in chosen) { setPhoto(ref,ref !in chosen) }
                }) { moment.photos }
                if (moment.photos.isNotEmpty()) LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(moment.photos.size) { i ->
                        val ref = moment.photos[i]
                        val selected = ref in chosen
                        Box(Modifier.size(96.dp).clip(RoundedCornerShape(14.dp)).toggleable(selected,role = Role.Checkbox) {
                            setPhoto(ref,it)
                        }.semantics { contentDescription = "第 ${i+1} 张照片" }) {
                            PhotoThumbnail(photos,ref,Modifier.fillMaxSize())
                            PhotoPreviewButton("第 ${i+1} 张照片") { preview(ref) }
                            Box(Modifier.align(Alignment.TopEnd).padding(6.dp)){JournalSelectionMark(selected)}
                        }
                    }
                }
                }
                Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton({ id = null }) { Text("重选") }
                    ConfirmAction("插入这条", enabled = useText || chosen.isNotEmpty() || (usePlace && place.isNotEmpty())) {
                        val quote = listOfNotNull(place.takeIf { usePlace && it.isNotEmpty() }, caption.takeIf { useText })
                            .joinToString("\n")
                        insert(moment, quote, moment.photos.filter { it in chosen })
                    }
                }
            }
    }
}

@Composable
internal fun DiaryMomentQuote(moment: DiaryPiece.Moment, photos: LocalPhotos, enabled: Boolean,
                             view: (String) -> Unit, modifier: Modifier = Modifier, searchWord: String? = null, initialRef:String?=null,
                             measured: (androidx.compose.ui.text.TextLayoutResult) -> Unit = {}, move: (() -> Unit)? = null, remove: (() -> Unit)? = null) {
    val mood = thoughtMood(moment.mood)
    var menu by remember(moment,enabled) { mutableStateOf(false) }
    val gesture=if(enabled && remove!=null) Modifier.journalHold(moment.label+"引用选项",moment) { menu=true } else Modifier
    Column(modifier.fillMaxWidth().then(gesture)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (mood != null) {
                    ThoughtSticker(mood, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                }
                Text(moment.clock + " · " + moment.label, Modifier.weight(1f), fontSize = 12.sp, color = Clay)
                if (remove != null) Box {
                    IconButton({ menu = true }, enabled = enabled) {
                        JournalIcon(JournalIcons.More, moment.label + "引用选项", Modifier.size(19.dp), tint = SecondaryInk)
                    }
                    JournalActionMenu(menu, { menu = false }) {
                        if (move != null) JournalMenuOption("移到光标处",icon=JournalIcons.MoveToCursor) { menu = false; move() }
                        JournalMenuOption("移除这条引用", destructive = true,icon=JournalIcons.Trash, onClick = { menu = false; remove() })
                    }
                }
            }
            Column(Modifier.padding(start = if (mood != null) 24.dp else 0.dp)) {
                if (moment.text.isNotEmpty()) Text(highlightMatches(moment.text, listOfNotNull(searchWord)),onTextLayout = measured,fontFamily = journalSerif,fontSize = 14.sp,lineHeight = 22.sp,color = SecondaryInk)
                PhotoStrip(photos, moment.refs, size = 132, onView = view, numberPhotos = true, initialRef=initialRef)
            }
    }
}
