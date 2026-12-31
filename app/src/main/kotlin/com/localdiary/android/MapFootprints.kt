package com.localdiary.android

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.*

// Work in projected map space so that the vertical extent also fits in northern cities.
internal fun footprintCamera(points:List<Place>,widthDp:Float,heightDp:Float,followDay:Boolean=false):Camera {
    require(points.isNotEmpty())
    fun y(lat:Double)=asinh(tan(Math.toRadians(lat.coerceIn(-85.05,85.05))))/(2*PI)
    val north=y(points.maxOf { it.lat })
    val south=y(points.minOf { it.lat })
    val west=points.minOf { it.lon }
    val east=points.maxOf { it.lon }
    val middle=Place(Math.toDegrees(atan(sinh((north+south)*PI))), (west+east)/2)
    val w=(widthDp-108).coerceAtLeast(60f)
    val h=(heightDp-176).coerceAtLeast(60f)
    val span=max((east-west)/360/w, (north-south)/h)
    val zoom = floor(-log2(256*span.coerceAtLeast(1e-10))).toInt()
    // At the minimum zoom a flight can put every pin off screen. Start
    // on the newest stop instead. The other stops are in the day strip.
    if (followDay && zoom < 3) return Camera(points.first(), 15)
    return Camera(middle, zoom.coerceIn(3,15))
}

@Composable internal fun MapFootprints(records:List<MapRecord>, current:MapRecord?, close:()->Unit, jump:(List<MapRecord>)->Unit) {
    val app=LocalContext.current.applicationContext as DiaryApplication
    val cities by key(records) {
        produceState<List<CityMark>?>(null) {
            value=withContext(Dispatchers.IO) {
                val known=cityMarks(records,app.placeNames).sortedByDescending { it.visits.first().date }
                val keys=known.flatMapTo(mutableSetOf()){m->m.visits.map{it.key}}
                val other=records.filterNot{it.key in keys}
                if(other.isEmpty())known else known+CityMark("未识别城市",other)
            }
        }
    }
    var query by rememberLongText("map/footprints/search")
    val searchable = cities.orEmpty().size > 6
    val term = if (searchable) query.trim() else ""
    val matches=cities.orEmpty().filter{it.name.contains(term,true)}
    JournalFormSheet("查看足迹",close,actions={}) {
        if(searchable) {
            TextField(query,{query=it},Modifier.fillMaxWidth(),singleLine=true,
                leadingIcon={JournalIcon(JournalIcons.Search,null,Modifier.size(19.dp))},
                placeholder={Text("搜索城市")},shape=journalFieldShape,colors=journalFieldColors())
        }
        LazyColumn(Modifier.weight(1f,fill=false),state=key(term){rememberLazyListState()},
            verticalArrangement=Arrangement.spacedBy(8.dp)) {
            if(term.isBlank()) {
                item {
                    JournalChoiceRow("全部足迹","${records.size} 条记录",JournalIcons.Stack) { jump(records) }
                }
                item {
                    val r=current ?: records.first()
                    JournalChoiceRow(if(current==null)"最近的记录" else "回到选中地点",
                        r.point.name.ifBlank { r.date.format(fullDateFormat) },JournalIcons.Pin) { jump(listOf(r)) }
                }
            }
            item { QuietText(when {cities==null -> "正在整理城市…"; matches.isEmpty()->"没找到这座城市";else->"按城市查看"}) }
            items(matches,key={it.name}) { mark ->
                JournalChoiceRow(mark.name,"${mark.days} 天 · ${mark.visits.size} 条记录",JournalIcons.Postmark) { jump(mark.visits) }
            }
        }
    }
}
