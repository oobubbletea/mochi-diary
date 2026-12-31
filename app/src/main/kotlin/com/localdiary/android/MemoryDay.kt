package com.localdiary.android

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.localdiary.android.data.LocalPhotos
import java.time.LocalDate

@Composable internal fun MemoryDayPage(
    date:LocalDate, rows:List<CalendarRecord>, photos:LocalPhotos,
    back:()->Unit, next:(()->Unit)?, open:(String,Boolean)->Unit, previous:(()->Unit)?=null,
    jumpTo:((String,Boolean,SearchFocus?)->Unit)?=null
) {
    SummaryHeading("那一天",back){
        if(previous!=null) IconButton(previous) {
            JournalIcon(JournalIcons.Undo,"上个抽到的日子",Modifier.size(18.dp),tint=SecondaryInk)
        }
        if(next!=null) TextButton(next){Text("再抽一天")}
    }
    key(date) {
        val scene=when {
            rows.any { it.nextDay } -> Stationery.Dusk
            rows.any { it.kind==RecordKind.Food } -> Stationery.Done
            else -> Stationery.Album
        }
        val pose=when {
            scene==Stationery.Dusk -> Pose.DimLamp
            scene==Stationery.Done -> rows.filterIsInstance<CalendarRecord.Moment>()
                .firstOrNull { it.entry.isFood }?.entry?.let { record ->
                    with(record.foodDetails) {
                        mealPose(foodKind,shopName,drinkName,drinkCategory,record.text,drinkTemperature)
                    }
                } ?: Pose.Rice
            else -> Pose.Flip
        }
        LazyColumn(Modifier.fillMaxSize(),contentPadding=PaddingValues(horizontal=16.dp,vertical=12.dp)){
            item {
                PaperScene(scene,date.format(fullDateFormat),"当天全部 · ${rows.size} 条",large=true) {
                    MemoryCompanion(pose,Modifier.width(106.dp))
                }
                Spacer(Modifier.height(22.dp))
            }
            items(rows,key={it.key}) { row ->
                TimelineEntry(row,photos) { item ->
                    if(item is CalendarRecord.Later && jumpTo!=null)
                        jumpTo(item.parent.id,item.parent is CalendarRecord.Diary,item.focus())
                    else open(item.id,item.kind==RecordKind.Diary)
                }
            }
        }
    }
}
