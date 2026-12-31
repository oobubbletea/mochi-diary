package com.localdiary.android

import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.os.SystemClock
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.room.Room
import com.localdiary.android.data.*
import java.time.*
import kotlinx.coroutines.runBlocking

internal fun Instrumentation.verifyFriendsAndWeather() = runBlocking {
    val app=targetContext.applicationContext as DiaryApplication
    val db=Room.inMemoryDatabaseBuilder(targetContext,DiaryDatabase::class.java).build()
    val day=LocalDate.of(2026,12,19)
    val friend=Person("friend","小夏",birthday=1219,metDay=day.minusDays(700).toEpochDay())
    val diary=DiaryEntry("temp",day.toEpochDay(),0L,"","今天提前下了班。\n海边的风比昨天大，走了一会儿就去喝咖啡了。",weather="sun+melt",moods=listOf("calm"))
    val rows=(0..5).map { diary.copy(id="test$it",epochDay=day.minusDays(it.toLong()).toEpochDay(),
        moods=when(it){0->listOf("happy","calm");1->listOf("calm");else->listOf("happy")}) }
    check(weatherMoods(rows+rows).single{it.tag=="sun"}.percent==75)
    check(weatherMoods(rows.take(4)+rows.take(4)).isEmpty())
    check(inWritingWindow(day,day,0,4) && inWritingWindow(day,day.plusDays(1),3,4))
    check(!inWritingWindow(day,day.plusDays(1),4,4) && !inWritingWindow(day,day.plusDays(1),0,0))
    check(sortedCaptures(listOf("c" to null,"b" to 100L,"a" to 1L,"b2" to 100L))==listOf("a","b","b2","c"))
    val afterMidnight=DiaryPhotoLayout.from("",emptyList(),emptyList()).insertMoment(0,0,"次日 01:35","回家啦",emptyList(),java.util.UUID.randomUUID())
    check(afterMidnight.pieces().filterIsInstance<DiaryPiece.Moment>().single().clock=="次日 01:35")
    val people=listOf(friend,friend.copy(id="friend2",name="林禾",avatar=""),friend.copy(id="f3",name="阿岚",birthday=1210))
    people.forEach {db.personal().save(it)}
    db.personal().save(AnnualDate("birthday","我的生日",12,10))
    val activity=startActivitySync(Intent(targetContext,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
    fun save(image:Bitmap,name:String){
        java.io.File(app.cacheDir,name+".png").outputStream().use{image.compress(Bitmap.CompressFormat.PNG,100,it)}
        image.recycle()
    }
    fun render(name:String,body:@Composable ()->Unit){
        runOnMainSync{ activity.setContent { WarmTheme { CompositionLocalProvider(LocalAnnualDatabase provides db){
            Column(Modifier.fillMaxSize().background(Paper).safeDrawingPadding()){body()}
        } } } }
        SystemClock.sleep(1600)
        runOnMainSync{
            val v=activity.window.decorView
            val image=Bitmap.createBitmap(v.width,v.height,Bitmap.Config.ARGB_8888)
            v.draw(AndroidCanvas(image))
            save(image,name)
        }
    }
    try {
        render("friends-calendar"){
            SummaryHeading("日历",{})
            DiaryCalendar(emptyMap(),app.photos,day.toEpochDay(),{},{},false,{})
        }
        render("friends-week") {
            SummaryHeading("日历",{})
            DiaryCalendar(emptyMap(),app.photos,day.toEpochDay(),{},{},true,{})
        }
        render("friends-profile"){
            PersonDetail(friend,emptyList(),PersonMatches(emptyList(),emptyList()),emptyList(),emptyList(),{},{},{},{_,_->})
        }
        render("friends-editor"){PersonEditor(friend,{}, {_,_,_,_,_,_,_->},{})}
        render("friends-weather"){
            SummaryHeading("年度总结",{})
            SummaryBody {WeatherReview(rows,{},{})}
        }
        val image=Bitmap.createBitmap(1080,1080,Bitmap.Config.ARGB_8888)
        val c=AndroidCanvas(image)
        c.drawColor(android.graphics.Color.WHITE)
        val artist=MochiArtist()
        listOf("sun+melt","snow","storm","thunder").forEachIndexed { index,w->
            c.save()
            c.translate((index%2)*540f,(index/2)*540f)
            artist.paint(c,540f,540f,Pose.Typing,1.23f,weather=w,elapsed=2.38f)
            c.restore()
        }
        save(image,"friends-typing")
    }finally{
        runOnMainSync{activity.finish()}
        db.close()
    }
}
