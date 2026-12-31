package com.localdiary.android

import android.app.Instrumentation
import android.graphics.*
import com.localdiary.android.data.FoodKind
import java.io.File
import kotlin.random.Random

private val boards=listOf(
    listOf(Pose.Open to "刚拿起手机",Pose.Typing to "陪你打字",Pose.Fast to "飞快地打字",
        Pose.Thinking to "停下来想想",Pose.Erase to "怎么删掉啦",Pose.Stretch to "伸个懒腰",
        Pose.Late to "凌晨补记",Pose.Falling to "差点砸到脸",Pose.Wake to "我没睡呀"),
    listOf(Pose.Rice to "认真扒饭",Pose.Hot to "吹一吹咖啡",Pose.Iced to "有点冰",
        Pose.Pearls to "吸到一颗珍珠",Pose.Hot to "又是这家店",Pose.Juice to "换一杯",
        Pose.Album to "随便翻翻",Pose.OldPhoto to "往年的今天",Pose.Books to "年度总结"),
    listOf(Pose.Seal to "给未来的信",Pose.Read to "来自过去的信",Pose.Check to "我做到了",
        Pose.Sneeze to "打个喷嚏",Pose.Catch to "接住了",Pose.Pat to "拍拍枕头",
        Pose.Single to "单爪慢慢敲",Pose.FightSleep to "和困意较劲",Pose.HugPhoto to "悄悄抱住照片")
)

private class MotionBoard {
    val art=MochiArtist()
    val nib=Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign=Paint.Align.CENTER }
    val titles=listOf("写日记的时候","吃喝与回忆","小事和小秘密")
    fun paint(c:Canvas,index:Int,seconds:Float,still:Boolean=false){
        c.drawColor(0xfff0f1f3.toInt())
        nib.color=0xff252629.toInt();nib.textSize=31f
        nib.typeface=Typeface.DEFAULT_BOLD
        c.drawText(titles[index],360f,60f,nib)
        nib.typeface=Typeface.DEFAULT;nib.textSize=23f
        boards[index].forEachIndexed { i,(pose,label) ->
            val x=24f+228f*(i%3);val y=94f+254f*(i/3)
            nib.color=Color.WHITE
            c.drawRoundRect(x,y,x+216,y+242,27f,27f,nib)
            nib.color=0xff343638.toInt()
            c.drawText(label,x+108f,y+211f,nib)
            val stamp=if(!still)seconds else when(pose) {
                Pose.Erase->1.12f
                Pose.Open->.34f
                Pose.Album->.93f
                Pose.Sneeze->1.69f
                Pose.Catch->1.44f
                Pose.Stretch,Pose.Pat->1.78f
                Pose.Pearls->3.13f
                Pose.Iced->4.35f
                Pose.Falling->6.57f
                Pose.Wake->.25f
                Pose.Seal->4.9f
                Pose.Read,Pose.HugPhoto->2.71f
                Pose.Hot,Pose.Rice->1.32f
                else->3.6f
            }
            val night=index==0 && i>=6
            c.save()
            c.translate(x+6,y+2)
            val switching=index==1 && i==5
            val hold=if(switching) 1f-stamp.beat(1.58f,2.06f,2.10f,2.64f) else 1f
            val shown=if(switching && stamp<2.08f)Pose.Hot else pose
            val sec=when {
                switching && stamp>=2.08f->stamp-2.08f
                pose==Pose.Falling->stamp+1.1f
                pose==Pose.Wake && !still && stamp>1.15f->stamp%3.5f
                else->stamp
            }
            val lean=if(index==1 && i==4)stamp.beat(.2f,.85f,1.81f,2.52f) else 0f
            art.paint(c,204f,185f,shown,sec,night,lift=hold,lean=lean)
            c.restore()
        }
    }
}
internal fun renderMotionMovie(dir:File){
    val board=MotionBoard()
    renderCanvasMovie(File(dir,"motion-grid.mp4"),720,880,20,480){c,i->
        board.paint(c,i/160,(i%160)/20f)
    }
}
internal fun Instrumentation.verifyMochiMotion(){
    val rhythm=WritingRhythm(Random(12))
    rhythm.open(0)
    check(rhythm.sample(100,false).pose==Pose.Open)
    for(i in 1..6)rhythm.edit(1,350L+i*120)
    check(rhythm.sample(1100,false).pose==Pose.Fast)
    check(rhythm.sample(1100,false).typing==1f)
    check(rhythm.sample(2070,false).typing in .15f.. .75f)
    check(rhythm.sample(2500,false).typing==0f)
    repeat(3){rhythm.edit(-1,1200L+it*180)}
    check(rhythm.sample(1600,false).pose==Pose.Erase)
    check(rhythm.sample(5300,false).pose==Pose.Thinking)
    check(rhythm.sample(12100,false).pose==Pose.Nap)
    check(rhythm.sample(12200,true).pose==Pose.Yawn)
    val sleepy=WritingRhythm(Random(12)).apply{open(0)}
    check(sleepy.sample(8400,true).pose==Pose.Yawn)
    check(sleepy.sample(14800,true)==Beat(Pose.Falling,0f))
    check(sleepy.sample(56400,true).pose==Pose.Water)
    rhythm.edit(1,12600)
    check(rhythm.sample(12650,true).pose==Pose.Wake)
    repeat(8){rhythm.edit(21,14000L+it*130)}
    check(rhythm.sample(15200,false).pose==Pose.Stretch)
    check(mealPose(FoodKind.Drink,"","冰美式",null,"")==Pose.Iced)
    check(mealPose(FoodKind.Drink,"","拿铁",null,"")==Pose.Hot)
    check(mealPose(FoodKind.Drink,"","拿铁",null,"去冰")==Pose.PlainCoffee)
    check(mealPose(FoodKind.Drink,"","冷萃","Coffee","")==Pose.Iced)
    check(mealPose(FoodKind.Drink,"","珍珠奶茶",null,"")==Pose.Pearls)
    check(mealPose(FoodKind.Meal,"","",null,"")==Pose.Rice)
    val found=mutableSetOf<Pose>()
    repeat(100) { seed ->
        val writer=WritingRhythm(Random(seed))
        val daylight=WritingRhythm(Random(seed)).apply {open(0)}
        writer.open(0)
        for(i in 0L..80000L step 200L) {
            val active=when (seed%3) { 0->false; 1->true; else -> i%6200L==0L }
            if(active && i%400L==0L) writer.edit(0,i)
            if(active && i%400L==0L) daylight.edit(0,i)
            check(daylight.sample(i,false).pose!=Pose.DimLamp)
            found.add(writer.sample(i,true).pose)
        }
    }
    for(p in listOf(Pose.Typing,Pose.Late,Pose.Single,Pose.Sneeze,Pose.Catch,Pose.Pat,Pose.FightSleep,Pose.DimLamp))
        check(p in found) { "Unreachable motion: $p" }
    check(mealPose(FoodKind.Drink,"","拿铁",null,"少冰")==Pose.Iced)
    check(mealPose(FoodKind.Drink,"","拿铁","MilkTea","少冰")==Pose.Pearls)
    check(mealPose(FoodKind.Drink,"","冰柠茶","Other","")==Pose.Juice)
    check(mealPose(FoodKind.Drink,"","","Other","")==Pose.Juice)
    for (name in listOf("白开水","乌龙茶","橙汁","晚风三号","拿铁","茉莉奶茶")) {
        check(mealPose(FoodKind.Drink,"咖啡馆",name,"Other","")==Pose.Juice)
    }
    check(mealPose(FoodKind.Drink,"","茉莉奶茶",null,"")==Pose.Pearls)
    val bitmap=Bitmap.createBitmap(720,880,Bitmap.Config.ARGB_8888)
    val canvas=Canvas(bitmap)
    val board=MotionBoard()
    for(i in 0..2){
        board.paint(canvas,i,0f,true)
        File(targetContext.cacheDir,"motion-$i.png").outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)}
    }
    bitmap.recycle()
}
