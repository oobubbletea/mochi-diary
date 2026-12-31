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
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.keyframes
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.localdiary.android.data.*
import java.time.*
import kotlinx.coroutines.*

import androidx.room.withTransaction
import java.util.UUID

@Composable internal fun DrinkTicket(row:Thought) {
    val cup=row.foodDetails
    val art=cupArt(TeaHouse.match(cup.shopName),cup.typeOfDrink)
    val drawing=shopDrawings()[artKey(cup.shopName)]
    val day=thoughtTime(row)
    val lift=remember(row.id){ Animatable(0f) }
    val press=remember(row.id){ Animatable(0f) }
    LaunchedEffect(row.id) {
        launch {lift.animateTo(1f,tween(350))}
        press.animateTo(1f,keyframes {
            durationMillis=640
            0f at 240
            1.12f at 470
            .95f at 550
        })
    }
    PanelCard {
        BoxWithConstraints(Modifier.fillMaxWidth().background(art.paper).padding(horizontal=16.dp,vertical=14.dp)) {
            val compact = maxWidth < 280.dp || LocalDensity.current.fontScale > 1.3f
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,
                horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                Image(drawing.hostPainter(art.host),null,Modifier.size(if(compact) 64.dp else 96.dp,90.dp).graphicsLayer {
                    translationY=(1-lift.value)*12.dp.toPx()
                    rotationZ=(lift.value-1)*7f
                })
                DrinkOrderInfo(cup,Modifier.weight(1f),large=!compact)
            }
        }
        ReceiptFold()
        Row(Modifier.fillMaxWidth().padding(start=20.dp,end=16.dp,top=4.dp,bottom=14.dp),
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                val stamp = "${day.year}年${day.monthValue}月${day.dayOfMonth}日"
                val style = MaterialTheme.typography.bodySmall
                val measure = rememberTextMeasurer()
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val full = "上次喝 · $stamp"
                    val date = if (measure.measure(full, style, maxLines = 1).size.width <= constraints.maxWidth)
                        full else "上次喝\n${day.year}/${day.monthValue}/${day.dayOfMonth}"
                    Text(date, color = SecondaryInk, style = style)
                }
                if(cup.nextOrder.isNotBlank())Text(cup.nextOrder,style=MaterialTheme.typography.bodyMedium)
            }
            Image(drawing.sealPainter(art.seal),null,Modifier.size(48.dp).graphicsLayer {
                scaleX=press.value
                scaleY=press.value
                rotationZ=9f
            })
        }
    }
}

@Composable internal fun RepeatDrink(history:List<Thought>,category:String?,day:LocalDate=LocalDate.now(),pick:(FoodDetails)->Unit) {
    val orders=remember(history,category) {repeatOrders(history,category)}
    val drinks=remember(orders){orders.map { it.foodDetails }}
    if(drinks.isEmpty())return
    var all by rememberSaveable {mutableStateOf(false)}
    FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,
        itemVerticalAlignment=Alignment.CenterVertically) {
        Text("再来一杯",Modifier.padding(vertical=6.dp),style=MaterialTheme.typography.labelLarge,color=SecondaryInk)
        Row(verticalAlignment=Alignment.CenterVertically) {
            if(drinks.size>1) {
                var showing by rememberSaveable { mutableStateOf(false) }
                TextButton({showing=true},contentPadding=PaddingValues(horizontal=5.dp)){Text("抽一杯")}
                if(showing)DrinkDrawSheet(history,day,{showing=false},{pick(it.foodDetails)},
                    initial=DrinkType.entries.find{it.name==category},ordering=true)
            }
            if(drinks.size>3) TextButton({all=true},contentPadding=PaddingValues(horizontal=5.dp)) {Text("全部饮品")}
        }
    }
    // Keep the branch suffix visible even when the order also has ice and sugar options.
    val style = MaterialTheme.typography.bodySmall
    val measure = rememberTextMeasurer()
    BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical=6.dp)) {
        val width = with(LocalDensity.current) { maxOf(168.dp, style.fontSize.toDp() * 11 + 32.dp) }.coerceAtMost(maxWidth)
        val available = with(LocalDensity.current) { (width - 32.dp).roundToPx() }
        Row(Modifier.horizontalScroll(key(category) { rememberScrollState() }).height(IntrinsicSize.Min),
            horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            drinks.take(5).forEach { drink ->
                Surface(onClick={pick(drink)},modifier=Modifier.fillMaxHeight(),shape=RoundedCornerShape(17.dp),color=QuietSurface) {
                    Column(Modifier.widthIn(max=width).padding(horizontal=16.dp,vertical=10.dp),
                        verticalArrangement=Arrangement.spacedBy(3.dp,Alignment.CenterVertically)) {
                        Text(drink.drinkName,style=MaterialTheme.typography.titleSmall,maxLines=1,
                            softWrap=false,overflow=TextOverflow.MiddleEllipsis)
                        val shop=drink.shopName.trim()
                        val subtitle=drink.drinkSubtitle(drink.drinkName)
                        val options=drink.drinkSubtitle(shop)
                        val split=shop.isNotEmpty() && shop!=drink.drinkName && options.isNotEmpty() &&
                            measure.measure(subtitle,style=style,maxLines=1).size.width>available
                        if(subtitle.isNotBlank())Text(if(split)shop else subtitle,color=SecondaryInk,style=style,
                            maxLines=1,softWrap=false,overflow=TextOverflow.MiddleEllipsis)
                        if(split)Text(options,color=SecondaryInk,style=style,maxLines=1)
                    }
                }
            }
        }
    }
    if(all) JournalFormSheet("再来一杯",{all=false},{},fullPage=drinks.size>5) {
        RepeatDrinkList(orders) { all=false;pick(it) }
    }
}

@Composable
internal fun RemoveMenu(label:String, enabled:Boolean, remove:()->Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton({open=true},enabled=enabled) {
            JournalIcon(JournalIcons.More,"更多操作",Modifier.size(20.dp),tint=SecondaryInk)
        }
        JournalActionMenu(open,{open=false}) {
            JournalMenuOption(label,destructive=true,icon=JournalIcons.Trash) {
                open=false
                if(enabled)remove()
            }
        }
    }
}

@Composable internal fun SharedMemories(people:List<Person>,records:List<PersonRecord>,matches:Map<String,PersonMatches>,
    back:()->Unit,open:(String,Boolean)->Unit) {
    var selected by rememberSaveable {mutableStateOf<List<String>>(emptyList())}
    var picking by rememberSaveable {mutableStateOf(true)}
    val group=people.filter { it.id in selected }
    val common=remember(group,matches,records) {
        val sets=group.map {person->matches[person.id]?.linked.orEmpty().mapTo(hashSetOf()){it.key}}
        if(sets.size<2)emptyList() else records.filter { row->sets.all{ row.key in it } }
    }
    if(picking) {
        SummaryHeading("共同回忆",back) {ConfirmAction("查看共同回忆",group.size>=2){picking=false}}
        var q by rememberSaveable {mutableStateOf("")}
        JournalSearch(q,{q=it},"姓名或别名",autoFocus=false)
        Text(if(group.isEmpty()) "选两位或更多朋友" else "已选 "+group.joinToString("、"){it.name},Modifier.padding(horizontal=22.dp,vertical=12.dp),color=SecondaryInk,style=MaterialTheme.typography.bodyMedium,maxLines=2,overflow=TextOverflow.Ellipsis)
        LazyColumn(contentPadding=personalInsets,verticalArrangement=Arrangement.spacedBy(8.dp)) {
            val list=people.filter { p -> (p.aliases+p.name).any { it.contains(q.trim(),true) } }
            if(list.isEmpty())item {JournalEmptyState("没有找到相符的人物","也可以试试朋友的别名。",JournalIcons.Person)}
            items(list,key={it.id}){p->
                val checked=p.id in selected
                Surface(onClick={selected=ArrayList(if(checked)selected-p.id else selected+p.id)},shape=personalCard,color=CardPaper) {
                    Row(Modifier.padding(14.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(14.dp)) {
                        EditablePersonAvatar(p)
                        Column(Modifier.weight(1f)){Text(p.name);if(p.relationship.isNotBlank())QuietText(p.relationship)}
                        JournalSelectionMark(checked)
                    }
                }
            }
        }
    } else {
        SummaryHeading("共同回忆",{picking=true}) {TextButton({picking=true}){Text("重选")}}
        LazyColumn(contentPadding=personalInsets,verticalArrangement=Arrangement.spacedBy(10.dp)) {
            item {PersonalPaper {Column(Modifier.padding(vertical=14.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                LazyRow {items(group){EditablePersonAvatar(it)}}
                Text(group.joinToString("、"){it.name},style=MaterialTheme.typography.titleMedium)
                QuietText("一起出现在 ${common.size} 条记录里")
            }}}
            if(common.isEmpty())item {JournalEmptyState("还没有共同记录","",JournalIcons.Person)}
            items(common,key={it.key}){r->PersonEntry(r,group.flatMap{it.aliases+it.name},"",{open(r.key.substringAfter('/'),r.type=="日记")})}
        }
    }
}

internal suspend fun DiaryDatabase.putInTopic(key:String,id:String?,title:String,icon:String?=null) = withTransaction {
    val topic=if(id==null) Keepsake(UUID.randomUUID().toString(),"topic",title.trim().also {require(it.isNotEmpty())},topicIcon=icon)
        else requireNotNull(keepsakes().find(id)).also {require(it.kind=="topic")}
    if(key !in topic.recordKeys)keepsakes().save(topic.copy(recordKeys=topic.recordKeys+key))
}

// A restored draft may predate the first save of one of its topics. Keep the
// current title, artwork and links, and never reuse another keepsake's ID.
internal class TopicChoices(saved: List<Keepsake>, created: List<PendingTopic>) {
    val pending: List<PendingTopic> = if (created.isEmpty()) emptyList() else {
        val used = saved.mapTo(hashSetOf()) { it.id }
        created.filter { used.add(it.id) }
    }
    val topics = pending.map { Keepsake(it.id, "topic", it.title, topicIcon = it.icon) } +
        saved.filter { it.kind == "topic" }

    // Sort by the opening selection, not the live checkboxes. A tap should
    // never move a row out from under the user's finger.
    fun results(record: String, initial: TopicChanges, term: String): Pair<List<Keepsake>, List<Keepsake>> {
        val matches = topics.filter { it.title.contains(term, ignoreCase = true) }
        val pendingIds = pending.mapTo(hashSetOf()) { it.id }
        val (newTopics, saved) = matches.partition { it.id in pendingIds }
        val (linked, rest) = saved.partition { initial.contains(it, record) }
        return (newTopics.asReversed() + linked + rest).partition {
            term.isNotEmpty() && it.title.trim().equals(term, ignoreCase = true)
        }
    }
}

@Composable internal fun TopicShortcut(key:String,close:()->Unit,done:()->Unit,
    initial:TopicChanges=TopicChanges(),batchKeys:List<String>?=null,stage:((TopicChanges)->Unit)?=null) {
    val db=LocalAnnualDatabase.current ?: (LocalContext.current.applicationContext as DiaryApplication).database
    val rows by remember(db){db.keepsakes().observe()}.collectAsState(initial=null)
    var changes by rememberSaveable(key){mutableStateOf(initial)}
    // A sheet opened before Room emits can settle at the height of the
    // "new topic" row, with the actual choices under the navigation bar.
    val saved = rows ?: run {
        androidx.activity.compose.BackHandler(onBack = close)
        return
    }
    val choices=remember(saved,changes.created) { TopicChoices(saved,changes.created) }
    val topics=choices.topics
    var create by rememberSaveable {mutableStateOf(false)}
    var title by rememberSaveable {mutableStateOf("")}
    var query by rememberSaveable {mutableStateOf("")}
    val term=query.trim()
    val list=androidx.compose.runtime.key(term) { rememberLazyListState() }
    val (exact,others)=remember(choices,key,initial,term){choices.results(key,initial,term)}
    val op=rememberSaveOperation()
    var icon by rememberSaveable {mutableStateOf<String?>(null)}
    fun confirm() {
        if(create) {
            val t=PendingTopic(UUID.randomUUID().toString(),title.trim(),icon)
            changes=changes.copy(created=changes.created+t,added=changes.added+t.id)
            list.requestScrollToItem(0)
            query="";title="";icon=null;create=false
            return
        }
        val result=changes.copy(created=choices.pending.filter{it.id in changes.added})
        if(batchKeys!=null)op.run("未能更新专题，请重试"){db.collectRecords(batchKeys,result);done()}
        else if(stage!=null) { stage(result);done() }
        else if(result==initial)close()
        else op.run("未能更新专题，请重试"){db.applyTopics(key,result);done()}
    }
    val shortScreen=journalWindowSize().height < 500.dp
    JournalFormSheet(if(create)"新建专题" else "加入专题",{if(create)create=false else close()},{
        ConfirmAction(if(create)"选用新专题" else "确认专题",!op.busy && if(create)title.isNotBlank() else (batchKeys==null || changes.added.isNotEmpty()),::confirm)
    },fullPage=shortScreen || (topics.size>4 && !create),canDismiss=!op.busy) {
        if(create) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                TopicArtPicker(icon,!op.busy){icon=it}
                RecordInput(title,{title=it},"专题名称",Modifier.fillMaxWidth().padding(vertical=20.dp),style=MaterialTheme.typography.titleMedium,maxLines=1,enabled=!op.busy)
            }
        } else {
            val focus=androidx.compose.ui.platform.LocalFocusManager.current
            val search: @Composable () -> Unit = {
                JournalSearch(query,{query=it},"搜索专题",horizontalPadding=0.dp,autoFocus=false,onSearch={focus.clearFocus()})
            }
            if(topics.isNotEmpty() && !shortScreen) search()
            op.error?.let{QuietText(it)}
            LazyColumn(Modifier.weight(1f,fill=false),state=list,verticalArrangement=Arrangement.spacedBy(8.dp)) {
                if (topics.isNotEmpty() && shortScreen) item { search() }
                fun LazyListScope.topicRows(rows:List<Keepsake>) = items(rows,key={it.id}) { topic->
                    val selected=changes.contains(topic,key)
                    val count=if(batchKeys==null)topic.recordKeys.count{it!=key} + if(selected)1 else 0
                        else if(selected) (topic.recordKeys+batchKeys).toSet().size else topic.recordKeys.size
                    JournalChoiceRow(topic.title,"$count 条记录",selected=selected,enabled=!op.busy,
                        leading={TopicMark(TopicArt.of(topic.topicIcon),Modifier.size(40.dp))}){changes=changes.toggle(topic,key)}
                }
                topicRows(exact)
                item { JournalChoiceRow(if(term.isEmpty())"新建专题" else "新建「$term」",icon=JournalIcons.ComposeNew,enabled=!op.busy){
                    focus.clearFocus()
                    title=term;icon=null;create=true
                } }
                topicRows(others)
            }
        }
    }
}
