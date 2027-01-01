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

import android.content.Context
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.Lifecycle

internal fun Context.diaryCutoff()=getSharedPreferences("writing",0).getInt("cutoff",4).coerceIn(0,8)

@Composable internal fun DiaryCutoffSetting() {
    val context=LocalContext.current
    var hour by remember {mutableIntStateOf(context.diaryCutoff())}
    var show by rememberSaveable {mutableStateOf(false)}
    SettingRow("新日记的日期",if(hour==0)"零点起算当天" else "凌晨 ${hour} 点前默认记在昨天",symbol=JournalIcons.Clock){show=true}
    if(show) JournalOptionsSheet("新日记的日期",{show=false}) {
        CutoffChoices(hour) { h ->
            context.getSharedPreferences("writing",0).edit().putInt("cutoff",h).apply()
            hour=h;show=false
        }
    }
}

@Composable internal fun CutoffChoices(hour:Int, choose:(Int)->Unit) {
    QuietText("手动选过日历日期时，以选中的那天为准。")
    for(h in listOf(0,2,4,6,8)) JournalChoiceRow(if(h==0)"零点起算当天" else "凌晨 ${h} 点前算昨天",
        icon=JournalIcons.Clock,selected=h==hour) { choose(h) }
}

@Composable internal fun ReadingBookmark(entry:DiaryEntry,list:LazyListState,fromSearch:Boolean, headerShift:Int=0) {
    val context=LocalContext.current
    val store=remember {context.getSharedPreferences("bookmarks",0)}
    val revision=remember(entry) {entry.readingRevision()}
    var ready by rememberSaveable(entry.id) { mutableStateOf(false) }
    LaunchedEffect(entry.id) {
        if(!ready && !fromSearch) {
            val parts=store.getString(entry.id,null)?.split(",")
            if(parts?.size==4 && parts[0].toIntOrNull()==revision && parts.joinToString(",").validReadingMark(entry)) {
                list.scrollToItem(parts[1].toInt()+headerShift,parts[2].toIntOrNull()?:0)
            }
        }
        ready=true
    }
    val save by rememberUpdatedState<()->Unit>({
        if(ready && !fromSearch && list.layoutInfo.totalItemsCount>0) {
            val edit=store.edit()
            if(list.firstVisibleItemIndex<headerShift || !list.canScrollBackward || !list.canScrollForward) edit.remove(entry.id)
            else {
                edit.putString(entry.id,"$revision,${list.firstVisibleItemIndex-headerShift},${list.firstVisibleItemScrollOffset},${System.currentTimeMillis()}")
                val old=store.all
                if(old.size>=80 && entry.id !in old)old.minByOrNull { it.value.toString().substringAfterLast(',') }?.let{edit.remove(it.key)}
            }
            edit.apply()
        }
    })
    LifecycleEventEffect(Lifecycle.Event.ON_STOP){save()}
    DisposableEffect(entry.id) { onDispose { save() } }
}

@Composable internal fun Modifier.turnDiary(entry:DiaryEntry,entries:List<DiaryEntry>,turn:((String)->Unit)?):Modifier {
    if(turn==null || entries.size<2)return this
    val sorted=remember(entries){entries.sortedWith(compareBy<DiaryEntry> { it.epochDay }.thenBy{it.createdAt}.thenBy{it.id})}
    val index=remember(entry.id,sorted){sorted.indexOfFirst{it.id==entry.id}}
    val threshold=with(LocalDensity.current){70.dp.toPx()}
    val onTurn by rememberUpdatedState(turn)
    return pointerInput(entry.id,sorted,threshold) {
        var delta=0f
        detectHorizontalDragGestures(onDragStart={delta=0f},onDragEnd={
            if(index>=0 && kotlin.math.abs(delta)>threshold)
                sorted.getOrNull(index+if(delta<0)1 else -1)?.let { onTurn(it.id) }
        }) { _,amount->delta+=amount }
    }
}
