package com.localdiary.android

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

internal data class RecentSearch(val query:String,val category:RecordKind?,val filters:SearchFilters,val pinned:Boolean=false) {
    fun json()=JSONObject().put("q",query).put("kind",category?.name).put("pinned",pinned)
        .put("period",filters.period?.name)
        .put("photoBacks",filters.photoBacks)
        .put("from",filters.from).put("to",filters.to).put("sky",filters.sky).put("feel",filters.feel)
        .put("media",JSONArray(filters.required.map { it.name }))
        .put("moods",JSONArray(filters.moods.map { it.source.name+"/"+it.id }))
    companion object {
        fun read(o:JSONObject):RecentSearch {
            fun value(key:String)=o.optString(key).ifEmpty { null }
            val category=value("kind")?.let(RecordKind::valueOf)
            val filter=SearchFilters(value("from")?.toLong(),value("to")?.toLong(),
                o.strings("media").map(AttachmentFilter::valueOf).toSet(),
                o.strings("moods").map { MoodFilter(RecordKind.valueOf(it.substringBefore('/')),it.substringAfter('/')) }.toSet(),
                value("sky"),value("feel"),SearchPeriod.entries.find { it.name == value("period") },o.optBoolean("photoBacks"))
            return RecentSearch(o.getString("q"),category,filter.forCategory(category),o.optBoolean("pinned"))
        }
    }
    // Deduplicate by the shortcut, not its resolved dates, so a pinned search stays pinned next month.
    fun identity() = copy(pinned=false, filters=if(filters.period==null) filters else filters.copy(from=null,to=null))

    fun labels()=buildList {
        category?.let { add(it.label) }
        val start=filters.from?.let(LocalDate::ofEpochDay)
        val end=filters.to?.let(LocalDate::ofEpochDay)
        if(filters.period!=null)add(filters.period.label)
        else if(start!=null || end!=null)add(when {
            start==null -> "至"+end!!.compactDate()
            end==null -> "从"+start.compactDate()
            start==end -> start.compactDate()
            else -> start.compactDate()+" – "+end.compactDate()
        })
        listOfNotNull(filters.sky,filters.feel).forEach { add(DiaryWeather.label(it)) }
        filters.required.forEach { add(it.label) }
        if(filters.photoBacks)add("照片背面")
        for((source,list) in filterMoodGroups(category)) for(m in list)
            if(MoodFilter(source,m.id) in filters.moods)add(if(category==null)source.label+"·"+m.label else m.label)
    }.joinToString(" · ")
}

internal class SearchMemory(context:Context) {
    private val prefs=context.applicationContext.getSharedPreferences("recent-record-search",Context.MODE_PRIVATE)
    fun read():List<RecentSearch> {
        val array=runCatching { JSONArray(prefs.getString("items","[]")) }.getOrNull() ?: return emptyList()
        return (0 until array.length()).mapNotNull { runCatching { RecentSearch.read(array.getJSONObject(it)) }.getOrNull() }
    }
    fun save(current:List<RecentSearch>, item:RecentSearch):List<RecentSearch> {
        if(item.query.length>256 || current.any { it.pinned && it.identity()==item.identity() })return current
        return replace(listOf(item)+current)
    }
    fun replace(items:List<RecentSearch>):List<RecentSearch> {
        val sorted=items.sortedByDescending { it.pinned }.distinctBy { it.identity() }
        val next=sorted.take(sorted.count{it.pinned}+6)
        if(next.isEmpty()) prefs.edit().remove("items").apply()
        else prefs.edit().putString("items",JSONArray(next.map { it.json() }).toString()).apply()
        return next
    }
}

@Composable
internal fun RecentSearchSheet(recent:List<RecentSearch>,close:()->Unit,replace:(List<RecentSearch>)->Unit,pick:(RecentSearch)->Unit) {
    val saved=recent.filter{it.pinned}
    JournalFormSheet("最近搜索",close,actions={
        if(saved.size<recent.size)TextButton({replace(saved);if(saved.isEmpty())close()}) {
            Text(if(saved.isEmpty())"清空" else "清空最近")
        }
    }) {
        LazyColumn {
            items(recent) { item ->
                if(item.pinned && item==saved.first()) QuietText("已固定")
                if(saved.isNotEmpty() && item==recent.getOrNull(saved.size)) {
                    PanelRule(0)
                    Text("最近",Modifier.padding(top=12.dp),style=MaterialTheme.typography.labelMedium,color=SecondaryInk)
                }
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).clip(journalFieldShape).clickable { pick(item) }.padding(vertical=12.dp,horizontal=6.dp)) {
                        val details=item.labels()
                        Text(item.query.ifBlank { details },style=MaterialTheme.typography.bodyLarge,maxLines=2,overflow=TextOverflow.Ellipsis)
                        if(details.isNotEmpty() && item.query.isNotEmpty())Text(details,style=MaterialTheme.typography.bodySmall,color=SecondaryInk)
                    }
                    IconButton({replace(listOf(item.copy(pinned=!item.pinned))+(recent-item))}){
                        JournalIcon(if(item.pinned)JournalIcons.Bookmark else JournalIcons.BookmarkOutline,
                            if(item.pinned)"取消固定" else "固定搜索",Modifier.size(19.dp),tint=if(item.pinned)DateAccent else SecondaryInk)
                    }
                    if(!item.pinned)IconButton({replace(recent-item);if(recent.size==1)close()}) {
                        JournalIcon(JournalIcons.Close,"删除这条搜索",Modifier.size(15.dp),tint=SecondaryInk)
                    }
                }
            }
        }
    }
}
