package com.localdiary.android

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.localdiary.android.data.*
import java.time.*

internal enum class AttachmentFilter(val label:String) {Photo("照片"),Video("视频"),Audio("音频"),Chat("对话"),Comment("评论")}
internal data class MoodFilter(val source:RecordKind,val id:String):java.io.Serializable
internal data class SearchFilters(val from:Long?=null,val to:Long?=null,val required:Set<AttachmentFilter> = emptySet(),
    val moods:Set<MoodFilter> = emptySet(),val sky:String?=null,val feel:String?=null,
    val period:SearchPeriod?=null,val photoBacks:Boolean=false):java.io.Serializable {
    val active get()=from!=null || to!=null || required.isNotEmpty() || moods.isNotEmpty() || sky!=null || feel!=null || photoBacks
    fun matchesWeather(code:String?)=(sky==null || code?.substringBefore('+')==sky) && (feel==null || code?.substringAfter('+')==feel)
    fun accepts(day:LocalDate)=day.toEpochDay() in (from?:Long.MIN_VALUE)..(to?:Long.MAX_VALUE)
}

internal fun filterMoodGroups(category:RecordKind?)=listOf(
    RecordKind.Diary to diaryMoods, RecordKind.Thought to thoughtMoods
).filter { category==null || it.first==category }

internal fun attachmentChoices(category: RecordKind?) = when (category) {
    RecordKind.Food -> listOf(AttachmentFilter.Photo)
    RecordKind.Thought -> listOf(AttachmentFilter.Photo, AttachmentFilter.Comment)
    else -> AttachmentFilter.entries.toList()
}

internal fun SearchFilters.forCategory(kind: RecordKind?) = copy(
    sky=sky.takeIf {kind==null || kind==RecordKind.Diary}, feel=feel.takeIf {kind==null || kind==RecordKind.Diary},
    required = required.intersect(attachmentChoices(kind).toSet()),
    moods = moods.filterTo(linkedSetOf()) { kind == null || it.source == kind }
)

internal enum class SearchPeriod(val label: String) {
    Week("近 7 天"), Month("本月"), LastMonth("上月"), Year("今年"), LastYear("去年");

    fun start(today: LocalDate): LocalDate = when (this) {
        Week -> today.minusDays(6)
        Month -> today.withDayOfMonth(1)
        LastMonth -> today.withDayOfMonth(1).minusMonths(1)
        Year -> today.withDayOfYear(1)
        LastYear -> today.withDayOfYear(1).minusYears(1)
    }

    fun end(today: LocalDate): LocalDate = when (this) {
        LastMonth -> today.withDayOfMonth(1).minusDays(1)
        LastYear -> today.withDayOfYear(1).minusDays(1)
        else -> today
    }
}

internal fun SearchFilters.during(period: SearchPeriod?, today: LocalDate) = copy(
    from = period?.start(today)?.toEpochDay(), to = period?.end(today)?.toEpochDay(), period = period
)

// Only explicit shortcuts roll forward. Identical dates picked on the calendar stay fixed.
internal fun SearchFilters.asOf(today: LocalDate) = if (period == null) this else during(period, today)

@Composable
private fun PeriodShortcuts(filter: SearchFilters, today: LocalDate, change: (SearchFilters) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth().padding(start=16.dp, end=16.dp, bottom=12.dp)) {
        val columns = if (maxWidth >= 48.dp * LocalDensity.current.fontScale * 6 + 30.dp) 6 else 3
        Column(Modifier.selectableGroup(),verticalArrangement=Arrangement.spacedBy(6.dp)) {
            for (row in (listOf(null) + SearchPeriod.entries).chunked(columns)) {
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                    for (period in row) {
                        val next = filter.during(period, today)
                        val selected = next == filter
                        Box(Modifier.weight(1f).clip(CircleShape).background(if(selected) DateWash else Paper)
                            .selectable(selected,role=Role.RadioButton) { change(next) }
                            .heightIn(min=36.dp).padding(vertical=5.dp),contentAlignment=Alignment.Center) {
                            Text(period?.label ?: "不限",style=MaterialTheme.typography.labelMedium,
                                color=if(selected) DateAccent else Ink)
                        }
                    }
                }
            }
        }
    }
}

@Composable internal fun FilterSheet(current:SearchFilters,close:()->Unit,apply:(SearchFilters)->Unit,category:RecordKind?=null) {
    val today=currentJournalDay()
    var draft by rememberSaveable {mutableStateOf(current.forCategory(category))}
    val filter=draft.asOf(today)
    var picking by rememberSaveable {mutableIntStateOf(0)}
    val start=filter.from?.let(LocalDate::ofEpochDay)
    val end=filter.to?.let(LocalDate::ofEpochDay)
    val valid=start==null || end==null || start<=end
    val conflict = filter.moods.isNotEmpty() && filter.moods.all { it.source == RecordKind.Thought } &&
        (filter.required.any { it !in attachmentChoices(RecordKind.Thought) } || filter.sky!=null || filter.feel!=null)
    PanelPage("筛选记录",close,actions={
        RaisedIconAction({draft=SearchFilters()},enabled=filter.active){
            JournalIcon(JournalIcons.Reset,"重置",Modifier.size(20.dp))
        }
        ConfirmAction("应用筛选",valid && !conflict){apply(filter)}
    }){
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(top=8.dp,bottom=22.dp),
            verticalArrangement=Arrangement.spacedBy(14.dp)){
            PanelCard {
                Row(Modifier.padding(start=18.dp,end=10.dp,top=8.dp,bottom=8.dp),
                    verticalAlignment=Alignment.CenterVertically){
                    Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(5.dp)){
                        Text("日期范围",style=MaterialTheme.typography.titleSmall)
                        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)){
                            DateEndpoint(start,"开始日期",Modifier.weight(1f)){picking=1}
                            Text("至",color=SecondaryInk,style=MaterialTheme.typography.bodySmall)
                            DateEndpoint(end,"结束日期",Modifier.weight(1f)){picking=2}
                        }
                    }
                    MemoryCompanion(Pose.Lookup,Modifier.width(86.dp))
                }
                PeriodShortcuts(filter, today) { draft=it }
                if(!valid)Text("结束日期早于开始日期",Modifier.padding(start=18.dp,bottom=14.dp),
                    color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.bodySmall)
            }
            filterMoodGroups(category).forEach { (kind,choices)->
                PanelCard {
                    PanelSection(kind.label+"心情",if(kind==RecordKind.Diary || category!=null)"符合任意一种" else "")
                    Column(Modifier.padding(start=10.dp,end=10.dp,top=2.dp,bottom=12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                        choices.chunked(choices.size/2).forEach { row->
                            Row {
                                row.forEach { mood->
                                    val key=MoodFilter(kind,mood.id)
                                    val selected=key in filter.moods
                                    FilterTile(mood.label,selected,onClick={
                                        draft=filter.copy(moods=if(selected)filter.moods-key else filter.moods+key)
                                    }) {
                                        if(kind==RecordKind.Diary)DiaryFace(mood,Modifier.size(44.dp))
                                        else ThoughtSticker(mood,Modifier.size(43.dp),null)
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if(category==null || category==RecordKind.Diary) PanelCard {
                WeatherFilters(filter){draft=it}
            }
            PanelCard {
                val available = attachmentChoices(category)
                PanelSection("包含内容",if(available.size>1)"多选时需全部符合" else "")
                if (conflict) Text("天气仅用于日记，碎碎念可筛选照片和评论。请调整选择。", Modifier.padding(horizontal=18.dp),
                    style=MaterialTheme.typography.bodySmall, color=MaterialTheme.colorScheme.error)
                Row(Modifier.padding(start=10.dp,end=10.dp,bottom=14.dp)){
                    available.forEach { type->
                        val selected=type in filter.required
                        val icon=when(type) {
                            AttachmentFilter.Photo->JournalIcons.Photo
                            AttachmentFilter.Video->JournalIcons.Video
                            AttachmentFilter.Audio->JournalIcons.Audio
                            AttachmentFilter.Chat->JournalIcons.Conversation
                            AttachmentFilter.Comment->JournalIcons.Thoughts
                        }
                        FilterTile(type.label,selected,onClick={
                            draft=filter.copy(required=if(selected)filter.required-type else filter.required+type)
                        }) {
                            JournalIcon(icon,null,Modifier.size(32.dp))
                        }
                    }
                }
                PanelRule()
                PanelOption("只看照片背面","",JournalIcons.Envelope,trailing={
                    JournalToggle(filter.photoBacks,null)
                }) { draft=filter.copy(photoBacks=!filter.photoBacks) }
            }
        }
    }
    if(picking!=0) {
        val first=picking==1
        ThoughtCalendarSheet((if(first)start?:end else end?:start)?:today,emptySet(),{picking=0},
            title=if(first)"开始日期" else "结束日期",
            clear=if((if(first)start else end)==null)null else ({
                draft=if(first)filter.copy(from=null, period=null) else filter.copy(to=null, period=null)
                picking=0
            })) {
            draft=if(first)filter.copy(from=it.toEpochDay(), period=null) else filter.copy(to=it.toEpochDay(), period=null)
            picking=0
        }
    }
}

@Composable private fun RowScope.FilterTile(label:String,selected:Boolean,onClick:()->Unit,icon:@Composable ()->Unit){
    Column(Modifier.weight(1f).clip(journalFieldShape)
        .toggleable(selected,role=Role.Checkbox,onValueChange={onClick()}).padding(vertical=4.dp),
        horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(3.dp)){
        Box(Modifier.size(48.dp),contentAlignment=Alignment.Center){
            icon()
            if(selected) Box(Modifier.align(Alignment.BottomEnd).size(17.dp).background(CardPaper,CircleShape)
                .padding(1.5.dp).background(Ink,CircleShape),contentAlignment=Alignment.Center){
                JournalIcon(JournalIcons.Check,null,Modifier.size(11.dp),tint=CardPaper)
            }
        }
        Text(label,style=MaterialTheme.typography.labelLarge,color=if(selected)Ink else SecondaryInk)
    }
}

@Composable private fun DateEndpoint(date:LocalDate?,hint:String,modifier:Modifier,onClick:()->Unit) {
    Box(modifier.clip(journalFieldShape).background(Paper).clickable(role=Role.Button,onClick=onClick)
        .heightIn(min=44.dp).padding(horizontal=3.dp,vertical=4.dp),contentAlignment=Alignment.Center){
        val text=date?.format(java.time.format.DateTimeFormatter.ofPattern("yyyy/M/d"))?:hint
        Text(text,color=if(date==null)SecondaryInk else Ink,style=MaterialTheme.typography.labelMedium,
            textAlign=androidx.compose.ui.text.style.TextAlign.Center)
    }
}

