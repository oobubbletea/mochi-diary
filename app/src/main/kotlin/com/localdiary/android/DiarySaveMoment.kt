package com.localdiary.android

import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.Paint
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.min

// One instance per explicit diary save. The write never waits for a frame.
internal class DiarySaveMoment(val night:Boolean,val birthday:Boolean=false) {
    var firstYear by mutableStateOf<Int?>(null)
    var committed by mutableStateOf(false)
        private set
    fun complete() { committed=true }
}

private fun Float.ease(start:Float,end:Float):Float {
    val u=((this-start)/(end-start)).coerceIn(0f,1f)
    return u*u*(3-2*u)
}

@Composable
internal fun DiarySaveOverlay(moment:DiarySaveMoment, dismiss:()->Unit) {
    val saved=moment.committed
    val motion=remember { ValueAnimator.areAnimatorsEnabled() }
    val artist=remember { SaveArtist() }
    var time by remember { mutableFloatStateOf(0f) }
    var finish by remember { mutableFloatStateOf(0f) }
    val close by rememberUpdatedState(dismiss)
    LaunchedEffect(moment) {
        if(!motion) {
            snapshotFlow { moment.committed }.collect { if(it) close() }
            return@LaunchedEffect
        }
        val start=withFrameNanos { it }
        var settledAt:Long?=null
        while(finish < (if(moment.birthday || moment.firstYear!=null)2.3f else if(moment.night) 1.65f else 1.28f)) {
            withFrameNanos { now ->
                time=(now-start)/1e9f
                if(moment.committed && time>=.32f) {
                    val from=settledAt ?: now.also {settledAt=it}
                    finish=(now-from)/1e9f
                }
            }
        }
        close()
    }
    BackHandler { if(saved)close() }
    // Intercept taps during the write. A tap after commit skips the rest without hitting the page below.
    Box(Modifier.fillMaxSize().pointerInput(saved) { detectTapGestures { if(saved)close() } }
        .semantics { liveRegion=LiveRegionMode.Polite; contentDescription=if(saved)"日记已保存" else "正在保存日记" }
        .drawBehind {
            val fade=if(!motion)1f else if(moment.birthday || moment.firstYear!=null)1f-finish.ease(1.95f,2.29f) else 1f-finish.ease(if(moment.night)1.31f else .96f,if(moment.night)1.65f else 1.28f)
            drawRect(Paper.copy(alpha=.93f*fade))
        },contentAlignment=Alignment.Center) {
        Canvas(Modifier.widthIn(max=if(moment.night)310.dp else 254.dp)
            .fillMaxWidth(.78f).aspectRatio(if(moment.night)1.18f else 1f)) {
            drawIntoCanvas { c ->
                artist.paint(c.nativeCanvas,size.width,size.height,time,finish,moment.night,motion,moment.birthday,
                    moment.firstYear.takeIf { saved })
            }
        }
    }
}

// Logo-space paths. The cushion, face, handset and paws pivot independently.
internal class SaveArtist : MochiBrush() {
    fun paint(c:Canvas,w:Float,h:Float,t:Float,f:Float,night:Boolean,motion:Boolean=true,birthday:Boolean=false,year:Int?=null) {
        val fade=if(!motion)1f else t.ease(0f,.16f)*(if(birthday || year!=null)1-f.ease(1.93f,2.28f) else 1-f.ease(if(night)1.28f else .93f,if(night)1.63f else 1.26f))
        if(fade<=0f)return
        val layer=if(fade<1f)c.saveLayerAlpha(0f,0f,w,h,(255*fade).toInt()) else c.save()
        c.translate(w/2,h/2)
        val entrance=if(motion).81f+.22f*t.ease(0f,.24f)-.03f*t.ease(.24f,.37f) else 1f
        val factor=min(w/(if(night)346f else 274f),h/268f)*entrance
        c.scale(factor,factor)
        c.translate(if(night)-181f else -216f,-217f)
        if(birthday) candles(c,t,f,night) else if(year!=null) stamp(c,t,f,night) else draw(c,t,f,night)
        if(year!=null && f>.48f) {
            val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color=0xffb45f52.toInt()
                textAlign=Paint.Align.CENTER
                strokeWidth=3.6f
                style=Paint.Style.STROKE
            }
            c.save()
            c.translate(129f,291f)
            val pop=1.24f-.29f*f.ease(.48f,.61f)+.05f*f.ease(.61f,.78f)
            c.scale(pop,pop)
            c.rotate(-14f)
            c.drawCircle(0f,0f,34f,paint)
            paint.style=Paint.Style.FILL
            paint.textSize=20f
            paint.isFakeBoldText=true
            c.drawText(year.toString(),0f,1f,paint)
            paint.textSize=10f
            c.drawText("第 一 篇",0f,16f,paint)
            c.restore()
        }
        c.restoreToCount(layer)
    }

    private fun stamp(c:Canvas,t:Float,f:Float,night:Boolean)=with(c) {
        val press=f.ease(.21f,.48f)*(1f-f.ease(.55f,.93f))
        val lift=f.ease(.58f,1.04f)
        pillow()
        if(night)lamp(1f)
        head(y=6*press,tilt=-4f,dx=-24f,dy=-3f,smile=lift)
        save()
        translate(152f-23*press+60*lift,243f+46*press+39*lift)
        rotate(-14f+25*lift)
        box(-9f,-31f,18f,30f,8f,0xff93634e)
        dot(0f,-32f,15f,0xffae7657)
        box(-29f,-10f,58f,14f,6f,0xffd29c76)
        box(-27f,2f,54f,6f,2f,0xffac5148)
        paw(13f,-19f,-17f)
        restore()
        paw(279f,285f+wave(t),-21f)
    }

    private fun candles(c:Canvas,t:Float,f:Float,night:Boolean)=with(c) {
        val puff=f.ease(.18f,.68f)*(1f-f.ease(.98f,1.42f))
        val smile=f.ease(.99f,1.46f)
        pillow()
        if(night)lamp(1f)
        head(x=-9f+7*puff,y=-9f+2*wave(t*.6f),tilt=3*puff-4*smile,dx=5f,dy=-7f,
            puff=puff,round=puff,smile=smile)
        save()
        translate(266f,300f)
        box(-52f,-21f,104f,50f,10f,0xffdbada2)
        box(-52f,5f,104f,9f,3f,0xffffebd4)
        box(-57f,-26f,114f,23f,11f,0xfffff2e1)
        for(i in -1..1) {
            val x=19f*i
            val y=if(i==0)-54f else -47f
            box(x-4f,y,8f,-21f-y,4f,if(i==0)0xff9cb6ae else 0xffbb9cae)
            val extinguish=f.ease(.68f+i*.085f,.89f+i*.085f)
            if(extinguish<1f){
                save()
                translate(x,y)
                rotate(6*wave(t*2+i*.3f)+57*puff)
                scale(1-extinguish,1-extinguish)
                fill(0xffedab59) {
                    moveTo(0f,-20f);cubicTo(3f,-12f,12f,0f,0f,0f);cubicTo(-9f,0f,-6f,-10f,0f,-20f)
                }
                dot(0f,-5f,3f,0xffffeead)
                restore()
            } else {
                val up=f.ease(.86f,1.72f)
                if(up<.95f)line(0xffb2b9c2,2.8f*(1-up)+.2f) {
                    moveTo(x+13*up,y-6f-18*up);quadTo(x+23*up,y-10f-20*up,x+15*up,y-17f-22*up)
                }
            }
        }
        paw(-53f,15f,22f)
        paw(53f,15f,-22f)
        box(-65f,27f,130f,7f,4f,0xff899da9)
        if(smile>0f)line(0xff805e58,4f){moveTo(-7f,-15f);lineTo(-2f,-15f+6*smile);lineTo(-2f+11*smile,-15f-6*smile)}
        restore()
    }

    private fun draw(c:Canvas,t:Float,f:Float,night:Boolean)=with(c) {
        val reach=if(night)f.ease(0f,.32f)*(1-f.ease(.59f,.94f)) else 0f
        val off=if(night) f.ease(.45f,.58f) else 0f
        val hug=if(night)f.ease(.56f,1.10f) else f.ease(.02f,.58f)
        val sink=if(night)f.ease(.78f,1.23f) else f.ease(.33f,.82f)
        val breath=sin(t*PI*.89).toFloat()
        // Pillow keeps its tilt as the head settles into it.
        save()
        scale(1f+.035f*sink,1f-.014f*sink,194f,215f)
        pillow()
        restore()
        if(night)lamp(1-off)
        save()
        translate(-8f*sink,5f*sink-1.4f*breath)
        rotate(-7f*sink,218f,250f)
        scale(1f+.024f*sink,1f-.038f*sink,220f,281f)
        cheeks()
        translate(-15f*hug-14f*reach,3f*sink)
        for(i in 0..1) {
            save()
            translate(196f+78f*i,222f+2f*i)
            scale(if(i==0)1f else -1f,1f)
            eye()
            restore()
        }
        fill(0xff6b6864) {
            moveTo(229f,235f);quadTo(234f,235f+5f*hug,240f,235f)
            cubicTo(244f,235f,243f,240f,240f,240f)
            quadTo(234f,240f+5f*hug,229f,240f);cubicTo(226f,240f,226f,235f,229f,235f)
        }
        restore()

        // Close the phone towards the cheek. Paws stay anchored to the long edges.
        val x=283f-69f*hug-4f*reach
        val y=276f-4f*t.ease(.06f,.33f)+24f*hug-1.6f*breath
        save()
        translate(x,y)
        scale(1-.095f*hug,1-.095f*hug)
        rotate(-18f*hug+4f*reach)
        phone()
        if(reach==0f)paw(-31f+5f*hug,7f-5f*hug,17f+12f*hug)
        paw(31f-5f*hug,9f-6f*hug,-22f-10f*hug)
        restore()
        if(reach>0f){
            val hx=x-31f-150f*reach
            val hy=y+7f-25f*reach-14f*sin(PI*reach).toFloat()
            if(hx<142f) {
                fill(0xffcecece) {
                    moveTo(hx,hy-6f)
                    quadTo(135f,hy-14f,161f,250f)
                    lineTo(164f,268f)
                    quadTo(135f,hy+11f,hx,hy+6f)
                }
            }
            paw(hx,hy,17f-30f*reach)
        }
        // A short chalk-white tick appears only after the database commit.
        val done=hug.ease(.60f,1f)
        if(done>0f){
            save()
            translate(x,y)
            rotate(-15f)
            scale(.82f,.82f)
            ink.color=0xfff8f8f8.toInt()
            ink.style=Paint.Style.STROKE
            ink.strokeCap=Paint.Cap.ROUND
            ink.strokeJoin=Paint.Join.ROUND
            ink.strokeWidth=4f
            path.reset();path.moveTo(-10f,-1f)
            val down=(done*3f).coerceAtMost(1f)
            path.lineTo(-10f+7f*down,-1f+7f*down)
            if(done>1f/3f)path.lineTo(-3f+12f*(done*1.5f-.5f),6f-14f*(done*1.5f-.5f))
            drawPath(path,ink)
            ink.style=Paint.Style.FILL
            restore()
        }
    }
}
