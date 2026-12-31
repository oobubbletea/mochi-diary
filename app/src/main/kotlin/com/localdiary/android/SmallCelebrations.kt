package com.localdiary.android

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import java.time.LocalDate

// The prompt is only a page in the companion's book. It never enters a draft.
private val memories=listOf(
    "那天，谁说了一句很好笑的话？", "还记得那天吃了什么吗？",
    "那天有哪一分钟，你想再过一次？", "那天的天空是什么颜色？",
    "有没有一张照片，拍糊了也舍不得删？", "那天回家路上，看见了什么？",
    "那天最想把哪件事讲给朋友听？", "那天，有没有一件小事特别顺利？"
)
private val todayPages=listOf(
    "今天第一口喝的是什么？", "最近有哪首歌一直在脑子里转？",
    "今天有没有谁，让你偷偷笑了一下？", "现在抬起头，最先看到什么？",
    "今天想把哪一秒装进口袋？", "今天有什么事，幸好没错过？",
    "最近一次觉得「好吃」是什么时候？", "有什么事想留给明天的自己？",
    "今天走过的路上，有什么新鲜事？", "如果今天是一张照片，你会拍什么？"
)
private val wishes=listOf("那天想和谁一起吃饭？","想给那天的自己留句什么话？",
    "到了那天，最想听到什么好消息？","留半天给自己，想怎么过？")

internal fun diaryPrompt(day:LocalDate,today:LocalDate,index:Int):String {
    val pages=when { day<today -> memories; day>today -> wishes; else -> todayPages }
    return pages[Math.floorMod(day.toEpochDay()+index,pages.size.toLong()).toInt()]
}

@Composable internal fun EmptyDayCompanion(day:LocalDate,today:LocalDate) {
    var page by remember(day,today){mutableIntStateOf(-1)}
    val label=if(page<0)"这一天还没有记录" else diaryPrompt(day,today,page)
    Column(Modifier.fillMaxWidth().padding(top=4.dp),horizontalAlignment=Alignment.CenterHorizontally){
        Column(Modifier.clickable(
            interactionSource=remember{androidx.compose.foundation.interaction.MutableInteractionSource()},
            indication=null, onClickLabel=if(page<0)"翻一个日记题目" else "再翻一页"
        ){page++}.padding(horizontal=12.dp,vertical=4.dp),horizontalAlignment=Alignment.CenterHorizontally){
            key(page){MemoryCompanion(if(page<0)Pose.Blank else Pose.Flip,Modifier.width(94.dp))}
            Text(label, color=SecondaryInk,style=MaterialTheme.typography.bodyMedium,
                textAlign=androidx.compose.ui.text.style.TextAlign.Center)
            if(page<0) Text("轻点团子找灵感",Modifier.padding(top=4.dp),color=SecondaryInk,
                style=MaterialTheme.typography.bodySmall)
        }
    }
}

internal fun weatherVisitor(day:LocalDate,days:Map<LocalDate,List<CalendarRecord>>):Int? {
    fun sky(date:LocalDate)=days[date].orEmpty().filterIsInstance<CalendarRecord.Diary>()
        .filter { it.entry.weather!=null }.maxByOrNull { it.entry.createdAt }?.entry?.weather?.substringBefore('+')
    val wet=setOf("rain","thunder","storm","typhoon","rainbow")
    if(sky(day.minusDays(1)) !in wet || sky(day.minusDays(2)) !in wet)return null
    return when(sky(day)){
        in wet -> R.drawable.year_rain
        "sun","blaze" -> R.drawable.year_sun
        else -> null
    }
}

@Composable internal fun WeatherVisitor(art:Int,modifier:Modifier) {
    val bob=remember(art){Animatable(0f)}
    LaunchedEffect(bob){bob.animateTo(1f,tween(2500))}
    Image(painterResource(art),if(art==R.drawable.year_rain)"连续下雨，团子撑伞" else "雨过天晴，团子晒太阳",
        modifier.requiredSize(61.dp,37.dp).graphicsLayer {
            rotationZ=wave(bob.value*2)*6f
            translationX=(1-bob.value)*16.dp.toPx()
        })
}

@Composable internal fun FullCardHug(host:androidx.compose.ui.graphics.painter.Painter,mark:androidx.compose.ui.graphics.painter.Painter,id:String){
    val lift=remember(id){Animatable(0f)}
    LaunchedEffect(lift){lift.animateTo(1f,tween(1150))}
    Box(Modifier.size(96.dp,82.dp),contentAlignment=Alignment.Center) {
        Image(host,"集满十杯的团子",Modifier.size(80.dp).offset(y=(-6).dp).graphicsLayer {
            rotationZ=wave(lift.value)*7f
        })
        Box(Modifier.align(Alignment.BottomCenter).padding(bottom=5.dp).graphicsLayer {
            translationY=(1-lift.value)*15.dp.toPx()
            rotationZ=-5f+wave(lift.value)*6f
            alpha=lift.value
        },contentAlignment=Alignment.Center){
            Column(Modifier.shadow(2.dp,RoundedCornerShape(4.dp)).background(Color.White).padding(3.dp)) {
                repeat(2){Row{repeat(5){Image(mark,null,Modifier.size(10.dp))}}}
            }
            Canvas(Modifier.size(68.dp,23.dp)){
                for(x in listOf(0f,size.width-13.dp.toPx()))drawOval(Color(0xffaaa7a4),
                    androidx.compose.ui.geometry.Offset(x,7.dp.toPx()),
                    androidx.compose.ui.geometry.Size(13.dp.toPx(),10.dp.toPx()))
            }
        }
    }
}
