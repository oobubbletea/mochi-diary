package com.localdiary.android

import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import android.os.SystemClock
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.unit.dp
import com.localdiary.android.data.DiaryEntry
import java.io.File
import java.time.LocalDate
import java.time.ZoneId

internal fun Instrumentation.verifyArrivalUi() {
    val app=targetContext.applicationContext as DiaryApplication
    val activity=startActivitySync(Intent(targetContext,MainActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
    val day=LocalDate.of(2026,12,12)
    val entry=DiaryEntry("arrival",day.toEpochDay(),
        day.plusDays(1).atTime(1,23).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(),
        "","今天终于把那卷胶卷洗出来了。翻到最后一张，才想起来那天的晚霞有多好看。")
    val items=calendarRecords(listOf(entry),emptyList(),emptyList())
    val arrival=RecordArrival("Diary/arrival",day.toEpochDay(),true)
    var phase by mutableIntStateOf(0)
    fun shot(name:String):Int {
        waitForIdleSync()
        val b=checkNotNull(uiAutomation.takeScreenshot())
        File(app.cacheDir,"arrival-$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG,100,it) }
        var count=0
        for(y in 0 until b.height step 8)for(x in 0 until b.width step 8)
            if(b.getPixel(x,y)==0xff9966cc.toInt())count++
        b.recycle()
        return count
    }
    try {
        runOnMainSync { activity.setContent {
            WarmTheme {
                val layer=rememberGraphicsLayer()
                val ticket=remember(layer){SlipLayer(layer)}
                Box(Modifier.fillMaxSize().background(Paper)) {
                    when(phase){
                        0-> CompositionLocalProvider(LocalSlip provides ticket) {
                            Box(Modifier.padding(top=90.dp,start=18.dp,end=18.dp)) {
                                FoodSlip(true,{},{}) {
                                    Text("测试小票")
                                    Spacer(Modifier.fillMaxWidth().height(50.dp).background(Color(0xff9966cc)))
                                }
                            }
                        }
                        1->Canvas(Modifier.fillMaxSize()) { drawLayer(layer) }
                        else-> CompositionLocalProvider(LocalArrival provides arrival) {
                            Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                                DiaryCalendar(items,app.photos,day.toEpochDay(),{},{},true,{})
                            }
                        }
                    }
                }
            }
        } }
        SystemClock.sleep(1050)
        val before=shot("slip")
        runOnMainSync{phase=1}
        SystemClock.sleep(360)
        val after=shot("retained")
        runOnMainSync{phase=2}
        SystemClock.sleep(1260)
        shot("night")
        SystemClock.sleep(3260)
        shot("rest")
        check(before>100 && after>before*.8){"Ticket missing after editor disposal: $before -> $after"}
    } finally { runOnMainSync{activity.finish()} }
}
