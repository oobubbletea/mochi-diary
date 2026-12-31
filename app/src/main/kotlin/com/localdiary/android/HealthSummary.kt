package com.localdiary.android

import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import kotlin.math.roundToInt

internal data class HealthYear(val steps:Map<LocalDate,Long> = emptyMap(),val sleep:Map<LocalDate,Int> = emptyMap(),val failed:Boolean=false)
internal fun sleepByDay(year:Int,periods:List<SleepPeriod>)=periods.groupBy { it.wake.toLocalDate() }
    .mapNotNull { (day,rows) -> if(day.year!=year)null else sleepMinutesForWakeDay(day,rows)?.let{day to it} }.toMap()

@Composable internal fun HealthSummary(year:Int) {
    val context=LocalContext.current
    val lifecycle=LocalLifecycleOwner.current.lifecycle
    var data by remember(year){mutableStateOf<HealthYear?>(null)}
    var retry by remember { mutableIntStateOf(0) }
    val historyPermission="android.permission.health.READ_HEALTH_DATA_HISTORY"
    val requestHistory=androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ){retry++}
    var offerHistory by remember { mutableStateOf(false) }
    LaunchedEffect(year,lifecycle,retry) {
        if(Build.VERSION.SDK_INT>=34)lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            data=null
            val permitted=android.content.pm.PackageManager.PERMISSION_GRANTED
            offerHistory=listOf("STEPS","SLEEP").any{context.checkSelfPermission("android.permission.health.READ_"+it)==permitted} &&
                context.checkSelfPermission(historyPermission)!=permitted &&
                runCatching{context.packageManager.getPermissionInfo(historyPermission,0)}.isSuccess
            data=withContext(Dispatchers.IO){readYearHealth(context,year)}
        }
    }
    SummaryBody {
        if(Build.VERSION.SDK_INT<34) QuietText("健康数据需要 Android 14 或以上版本")
        else {
            val current=data
            if(current==null)LinearProgressIndicator(Modifier.fillMaxWidth())
            else {
                HealthFigures(current)
                if(current.failed) TextButton({retry++}){Text("部分数据未能读取，重试")}
                PanelCard {
                    HealthAccessRow()
                    if(offerHistory)SettingRow("允许读取更早的健康数据",symbol=JournalIcons.Clock){requestHistory.launch(historyPermission)}
                }
            }
        }
    }
}

@Composable internal fun HealthFigures(data:HealthYear) {
    fun duration(value:Int)=sleepDuration(value,"h","m"," ")
    fun number(value:Long)=String.format(java.util.Locale.ROOT,"%,d",value)
    val walk=data.steps
    val rest=data.sleep
    for(steps in listOf(true,false)) {
        val values=if(steps)walk else rest.mapValues{it.value.toLong()}
        val average=values.values.average()
        PanelCard {
            Column(Modifier.padding(18.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    Image(painterResource(if(steps)R.drawable.health_steps else R.drawable.health_sleep),null,Modifier.size(24.dp))
                    Text(if(steps)"步数" else "睡眠",Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
                    QuietText(if(values.isEmpty())"暂无数据" else "有数据的 ${values.size} 天")
                }
                if(values.isNotEmpty()) {
                    Text(if(steps)number(values.values.sum())+" 步" else "日均 "+duration(average.roundToInt()),
                        style=MaterialTheme.typography.headlineSmall)
                    QuietText(if(steps)"日均 "+number(average.roundToInt().toLong())+" 步" else "累计 "+duration(values.values.sum().toInt()))
                    val months=values.entries.groupBy{it.key.monthValue}.mapValues{(_,rows)->rows.map{it.value}.average()}
                    val high=months.values.max().coerceAtLeast(1.0)
                    Row(horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                        for(month in 1..12) {
                            val value=months[month]
                            Column(Modifier.weight(1f),horizontalAlignment=Alignment.CenterHorizontally,
                                verticalArrangement=Arrangement.spacedBy(4.dp)) {
                                Box(Modifier.fillMaxWidth().height(60.dp),contentAlignment=Alignment.BottomCenter) {
                                    val tone=if(steps)0xff85a99dL else 0xff7d9bb1L
                                    Box(Modifier.fillMaxWidth(.74f).height(if(value==null)2.dp else maxOf(4.dp,60.dp*(value/high).toFloat()))
                                        .background(if(value==null)Hairline else androidx.compose.ui.graphics.Color(appearance.pigment(tone)),RoundedCornerShape(6.dp)))
                                }
                                Text(month.toString(),style=MaterialTheme.typography.labelSmall,color=SecondaryInk)
                            }
                        }
                    }
                    val best=months.maxBy {it.value}
                    QuietText("${best.key} 月日均最高 · "+if(steps)number(best.value.roundToInt().toLong())+" 步" else duration(best.value.roundToInt()))
                }
            }
        }
    }
}
