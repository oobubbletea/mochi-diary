package com.localdiary.android

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.localdiary.android.data.*
import java.time.format.DateTimeFormatter

@Composable
internal fun FoodReader(entry: Thought, photos: LocalPhotos, back:()->Unit, edit:()->Unit, initialRef:String?=null) {
    BackHandler(onBack=back)
    val people=rememberPeopleList()
    val companions=drinkCompanions(entry,people)
    val names=companions.joinToString("、"){it.name}
    val order=entry.foodDetails
    val drink=order.recordedKind==FoodKind.Drink
    val date=thoughtTime(entry)
    val record=remember(entry){revisitRecords(emptyList(),listOf(entry)).single()}
    var viewing by rememberSaveable(entry.id){mutableStateOf<String?>(null)}
    SummaryHeading(if(drink)"饮品记录" else "用餐记录",back) {
        val actions=LocalShortcuts.current
        if(drink && actions!=null)TextButton({actions.start(RecordStart(RecordKind.Food,drink=order))}){Text("再喝一杯")}
        RaisedIconAction(edit){JournalIcon(JournalIcons.Pencil,"编辑吃喝",Modifier.size(20.dp))}
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal=16.dp,vertical=10.dp),
        verticalArrangement=Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal=10.dp),verticalAlignment=Alignment.CenterVertically) {
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                Text(date.format(DateTimeFormatter.ofPattern("yyyy年M月d日")),style=MaterialTheme.typography.titleLarge)
                Box(Modifier.openPlace(entry.mapRecord())){QuietText(listOfNotNull(date.format(DateTimeFormatter.ofPattern("HH:mm")),entry.placeName?.takeIf{it.isNotBlank()}).joinToString(" · "))}
                if(names.isNotBlank())QuietText("和"+names+"一起")
            }
            FoodCompanion(order.recordedKind,order.shopName,order.drinkName,Modifier.width(100.dp).scale(-1f,1f),
                order.drinkCategory,entry.text,temperature=order.drinkTemperature)
        }
        FoodSlip(false,null,photos={
            if(entry.photos.size==1) {
                val ref=entry.photos.single()
                Box(Modifier.fillMaxWidth().bookmarkArrival(ref==initialRef).padding(bottom=10.dp), contentAlignment=Alignment.Center){
                    PhotoThumbnail(photos,ref,Modifier.widthIn(max=360.dp).heightIn(max=420.dp)
                        .clip(androidx.compose.foundation.shape.RoundedCornerShape(16.dp))
                        .clickable(onClickLabel="查看照片"){viewing=ref},usePhotoAspect=true)
                }
            } else PhotoStrip(photos,entry.photos,260,{viewing=it},initialRef=initialRef)
        }) {
            Column(Modifier.fillMaxWidth().padding(vertical=12.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                val heading=if(drink)order.drinkName.ifBlank{order.typeOfDrink.label} else order.shopName
                if(heading.isNotBlank())Text(heading,style=MaterialTheme.typography.titleLarge)
                if(drink) {
                    val detail=listOf(order.shopName,order.typeOfDrink.label,order.drinkTemperature?.label,order.drinkSugar?.label)
                        .filterNotNull().filter{it.isNotBlank() && it!=heading}.joinToString(" · ")
                    if(detail.isNotEmpty())QuietText(detail)
                }
                if(entry.text.isNotBlank())Text(entry.text,style=MaterialTheme.typography.bodyLarge)
                if(drink && order.nextOrder.isNotBlank()) {
                    HorizontalDivider(color=Paper)
                    QuietText("下次怎么点")
                    Text(order.nextOrder,style=MaterialTheme.typography.bodyMedium)
                }
                if(heading.isBlank() && entry.text.isBlank() && entry.photos.isEmpty()) QuietText("记了一顿饭")
            }
        }
        Row(verticalAlignment=Alignment.CenterVertically) {
            KeepRecordAction(record)
            ShareCardAction(record,entry.placeName,emptyList(),meal=order)
            if(drink) {
                Spacer(Modifier.weight(1f))
                CupSleeveAction(entry,companions)
            }
        }
    }
    viewing?.let { PhotoViewer(photos,it,entry.photos,sourceKey=record.source.key){viewing=null} }
}
