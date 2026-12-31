package com.localdiary.android

import android.content.Context
import android.graphics.Canvas
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.cos

internal enum class DayScene(val occasion: CalendarOccasion) {
    Women(CalendarOccasion("妇女节", R.drawable.occasion_womens_day)),
    Qingming(CalendarOccasion("清明节", R.drawable.occasion_qingming)),
    Youth(CalendarOccasion("青年节", R.drawable.occasion_youth)),
    Mother(CalendarOccasion("母亲节", R.drawable.occasion_mother)),
    Children(CalendarOccasion("儿童节", R.drawable.occasion_children)),
    Father(CalendarOccasion("父亲节", R.drawable.occasion_father)),
    Army(CalendarOccasion("建军节", R.drawable.occasion_army));

    companion object {
        fun forIcon(icon: Int?) = entries.firstOrNull { it.occasion.icon == icon }
    }
}

internal class DayArtist(context:Context, private val day:DayScene): MochiBrush() {
    private val art = requireNotNull(androidx.core.content.ContextCompat.getDrawable(context,day.occasion.icon)).mutate()
    private val small = mochiOutline(0f,0f,110f)

    private fun Canvas.emblem(x:Float,y:Float,size:Int,tilt:Float=0f) {
        save()
        translate(x,y)
        rotate(tilt)
        art.setBounds(-size/2,-size/2,size/2,size/2)
        art.draw(this)
        restore()
    }

    private fun Canvas.little(x:Float,y:Float,a:Float) {
        save()
        translate(x,y)
        rotate(a)
        ink.color = 0xffb3bdc5.toInt()
        drawPath(small,ink)
        for (i in listOf(-1f,1f)) {
            save();translate(22f*i,0f);scale(-i*.57f,.64f);eye();restore()
        }
        line(0xff6b6864,4f){moveTo(-4f,9f);quadTo(0f,14f,4f,9f)}
        restore()
    }

    fun paint(canvas:Canvas,phase:Float) = with(canvas) {
        val t = phase * 2 * PI
        val sway = sin(t).toFloat()
        val lift = (.5-.5*cos(t)).toFloat()
        val bob = sin(t*2).toFloat()
        when (day) {
            DayScene.Women -> {
                head(-86f,-34f,tilt=3f*sway,dx=-10f,dy=-6f*lift,smile=lift)
                val y=137f-44f*lift
                emblem(232f+5f*sway,y,138,9f+5f*sway)
                paw(222f,y+45f,-27f);paw(85f,212f,-18f)
            }
            DayScene.Qingming -> {
                // New willow leaves above the pastry.
                save();rotate(5f*sway,54f,30f)
                line(0xff809679,5f){moveTo(37f,28f);quadTo(128f,41f,133f,108f)}
                for(i in 0..2) {
                    val x=51f+i*27f
                    val y=32f+i*11f
                    fill(0xff95b58b){moveTo(x,y);quadTo(x+12,y+35,x-13,y+55);quadTo(x-16,y+31,x,y)}
                }
                restore()
                head(-48f,-58f,tilt=3f*lift,dx=-17f,dy=3f*lift)
                emblem(142f,229f-12f*lift,118,-6f+4f*sway)
                paw(100f,230f-12f*lift,20f);paw(184f,232f-12f*lift,-30f)
            }
            DayScene.Youth -> {
                val x=242f+14f*sway
                val y=74f+22f*lift
                head(-111f,-40f,tilt=-5f+3f*sway,dx=0f,dy=-6f,smile=1f)
                line(0xffab907b,3.5f){moveTo(179f,201f);quadTo(218f+15f*sway,178f,x-6f,y+17f)}
                emblem(x,y,118,10f*sway)
                paw(179f,200f,-38f);paw(80f,226f,24f)
            }
            DayScene.Mother -> {
                head(-117f,-70f,tilt=5f*lift,dx=-7f,dy=2f,smile=lift)
                little(244f-10f*lift,207f+3f*bob,-9f)
                emblem(163f,223f-lift*15,106,-17f+6f*sway)
                paw(185f,244f-lift*15,-27f);paw(141f,228f-10f*lift,16f)
            }
            DayScene.Father -> {
                head(-64f,-40f,tilt=2f*sway,dx=-11f,dy=-7f,smile=lift)
                little(157f+9f*sway,70f-8f*lift,6f*sway)
                paw(108f+6f*sway,110f-5f*lift,-55f)
                paw(208f+6f*sway,110f-5f*lift,55f)
                emblem(158f,237f,80,6f*sway)
            }
            DayScene.Children -> {
                head(-103f,-46f,tilt=2f*sway,dy=-2f,round=lift)
                line(0xffa58265,7f){moveTo(224f,130f);lineTo(239f,238f)}
                val turn=360f*(phase-.12f*sway)
                save();translate(224f,130f);rotate(turn)
                for (color in listOf(0xffe29689,0xff86a5b7,0xffe8b568,0xff95b29b)) {
                    fill(color){moveTo(0f,0f);quadTo(-54f,-23f,0f,-63f);quadTo(31f,-34f,0f,0f)}
                    rotate(90f)
                }
                dot(0f,0f,12f,0xfffff0c9);restore()
                paw(235f,210f,-32f)
            }
            DayScene.Army -> {
                head(-62f,-44f,dx=-11f)
                emblem(161f,83f,164,2f)
                paw(83f+22f*lift,210f-86f*lift,-20f-16f*lift)
                paw(220f,228f,-12f)
            }
        }
    }
}
