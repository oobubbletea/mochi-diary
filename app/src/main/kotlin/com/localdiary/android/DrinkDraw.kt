package com.localdiary.android

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.localdiary.android.data.*
import java.time.LocalDate

internal fun drinkPool(entries:List<Thought>,today:LocalDate,filter:DrinkType?,skipWeek:Boolean):List<Thought> {
    val past=entries.filter { it.isFood && !thoughtTime(it).toLocalDate().isAfter(today) }
    // Each drink has one chance per brand, even if it was ordered at two branches.
    val latest=repeatOrders(past,null,byBranch=false)
    return latest.filter { (filter==null || it.foodDetails.typeOfDrink==filter) &&
        (!skipWeek || thoughtTime(it).toLocalDate()<=today.minusDays(7)) }
}

@Composable internal fun DrinkDraw(close:()->Unit,visit:(Thought)->Unit) {
    val app=LocalContext.current.applicationContext as DiaryApplication
    val history by remember(app){app.database.thoughts().observeAll(true)}.collectAsState(initial=null)
    DrinkDrawSheet(history,currentJournalDay(),close,visit)
}

@Composable internal fun DrinkDrawSheet(history:List<Thought>?,today:LocalDate,close:()->Unit,
    visit:(Thought)->Unit,initial:DrinkType?=null,ordering:Boolean=false) {
    var filter by rememberSaveable { mutableStateOf(initial) }
    var skip by rememberSaveable { mutableStateOf(false) }
    val pool=remember(history,today,filter,skip){drinkPool(history.orEmpty(),today,filter,skip)}
    var deck by remember(pool,filter,skip) { mutableStateOf(drinkRound(pool.size)) }
    var index by remember(pool,filter,skip) { mutableIntStateOf(0) }
    val item=deck.getOrNull(index)?.let {pool[it]}
    JournalFormSheet("今天喝什么",close,actions={
        if(item!=null)QuietText("${index+1} / ${pool.size}")
    }) {
        JournalSegments(listOf(null)+DrinkType.entries,filter,{it?.label?:"全部"}){filter=it}
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            Text("跳过最近七天喝过的",Modifier.weight(1f),style=MaterialTheme.typography.bodyMedium)
            JournalToggle(skip,{skip=it})
        }
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
            horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(14.dp)){
            if(history==null)LinearProgressIndicator()
            else if(item==null) {
                MemoryCompanion(Pose.Blank,Modifier.width(128.dp))
                QuietText(if(skip)"没有符合条件的饮品" else "还没记过这类饮品")
            } else {
                key(item.id) { DrinkTicket(item) }
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,
                    horizontalArrangement=Arrangement.spacedBy(10.dp)){
                    if(pool.size>1)TextButton({
                        if(index==deck.lastIndex){
                            deck=drinkRound(pool.size,deck.last());index=0
                        } else index++
                    },Modifier.weight(1f)){Text(if(index==deck.lastIndex)"重新洗牌" else "再抽一杯",color=DateAccent)}
                    Button({close();visit(item)},Modifier.weight(1f),contentPadding=PaddingValues(horizontal=10.dp,vertical=10.dp),
                        colors=ButtonDefaults.buttonColors(containerColor=DateWash,contentColor=DateAccent)){
                        Text(if(ordering)"就这杯" else "回看上次点单")
                    }
                }
            }
        }
    }
}
