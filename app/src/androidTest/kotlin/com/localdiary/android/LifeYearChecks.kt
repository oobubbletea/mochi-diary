package com.localdiary.android
import android.app.Instrumentation
import com.localdiary.android.data.*
import java.time.*
import java.io.File

internal fun Instrumentation.verifyLifeYear() {
    val app=targetContext.applicationContext as DiaryApplication
    val person=Person("a","小夏",listOf("夏夏"))
    val day=LocalDate.of(2026,3,7)
    val stamp=day.atTime(1,23).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    val entry=DiaryEntry("a",day.toEpochDay(),stamp,"","夏夏去公园",moods=listOf("calm","content"))
    val cup=Thought("b",stamp,"Asia/Shanghai","",true,FoodDetails(FoodKind.Drink,"巷口咖啡","燕麦拿铁"))
    val demo=lifeYear(2026,listOf(entry,entry.copy(id="before",epochDay=day.minusYears(1).toEpochDay())),emptyList(),listOf(cup),listOf(person))
    check(demo.days==1 && demo.nights==1 && demo.firsts.size==2 && demo.friend?.records?.size==1)
    val months=listOf(15,22,16,19,23,28,16,21,27,17,18,24)
    val year=demo.copy(days=months.sum(),counts=listOf(186,427,118),months=months,drinks=63,byDrink=mapOf(DrinkType.Coffee to 32, DrinkType.MilkTea to 24,DrinkType.Other to 7),drink=NameCount("燕麦拿铁",21),friends=17,
        friend=PersonMentions(person,List(36){demo.friend!!.records.first()}),nights=38,moods=resolveDiaryMoods(listOf("calm","happy","content")))
    for((name,data) in listOf("my-year" to year,"year-simple" to lifeYear(2026,listOf(entry), emptyList(),emptyList(),emptyList()))) {
        val bitmap=app.drawLifeYear(data,false)
        File(app.cacheDir,name+".png").outputStream().use{check(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it))}
        bitmap.recycle()
    }
}
