package com.localdiary.android

import android.animation.ValueAnimator
import com.localdiary.android.data.DrinkTemperature
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

internal enum class Pose {
    Open, Typing, Fast, Thinking, Daydream, Stunned, Erase, Stretch, Nap, Late, Falling, Wake,
    Sneeze, Catch, Pat, Single, FightSleep, HugPhoto, DimLamp,
    Rice, Hot, Iced, PlainCoffee, Pearls, Juice,
    Album, OldPhoto, Seal, Read, Check, Books, Lookup, Archive, Blank, Flip, SealBox, Seek,
    Yawn, Water, DrawWish
}

internal data class Beat(val pose:Pose,val time:Float,val typing:Float=1f)

// Track editing rhythm only. No characters, draft text or timing history are written to disk.
internal class WritingRhythm(private val random:Random=Random.Default) {
    private var last=-100000L
    private var edits=0
    private var removed=0
    private var length=0
    private var stunned=-100000L
    private var drift=false
    private var woke=-100000L
    private var stretch=-100000L
    private var surprise=-100000L
    private var nextSurprise=0L
    private var hidden=Pose.Single
    private var started=-1L
    private var speed=Pose.Typing
    private var speedStart=0L
    private var activeSince=0L
    private var dimmed=false
    private var nextBreak=0L
    private var breakStart=-100000L
    private var sip=false

    fun open(now:Long){
        started=now;dimmed=false;stunned=-100000L;drift=false;length=0
        last=-100000L
        edits=0; removed=0; woke=-100000L; surprise=-100000L; stretch=-100000L
        nextSurprise=now+random.nextLong(24000,69000)
        nextBreak=now+8400
        breakStart=-100000L
        sip=false
    }
    fun edit(delta:Int,now:Long=SystemClock.uptimeMillis()) {
        if(started<0)open(now)
        val pause=now-last
        breakStart=-100000L
        if(pause>1500)activeSince=now
        if(now-maxOf(last,started)>8000)woke=now
        if(delta<=-18)stunned=now
        if(pause>1500)drift=delta>0 && random.nextInt(4)==0
        if(delta<0)drift=false
        if(delta<0)removed=if(pause<750)removed+1 else 1
        else if(delta>0)removed=0
        edits=if(delta>0 && pause<320)edits+1 else 1
        length+=delta.coerceIn(0,24)
        if(length>=160 && now-stretch>30000) { stretch=now;length=0 }
        val next=when {
            removed>=3->Pose.Erase
            edits>=5->Pose.Fast
            else->Pose.Typing
        }
        if(next!=speed || pause>1500)speedStart=now
        speed=next
        last=now
    }
    fun sample(now:Long,night:Boolean,lateHour:Boolean=night):Beat {
        if(started<0)open(now)
        val idle=(now-maxOf(last,started)).coerceAtLeast(0L)
        fun beat(p:Pose,age:Long)=Beat(p,age.coerceAtLeast(0)/1000f,
            if(p==Pose.Typing||p==Pose.Late||p==Pose.Fast)1f-idle.toFloat().between(630f,1430f) else 1f)
        if(last==stunned && now-stunned in 0L until 2700L)return beat(Pose.Stunned,now-stunned)
        if(now-woke<1150)return beat(Pose.Wake,now-woke)
        if(now-stretch<3400)return beat(Pose.Stretch,now-stretch)
        if(lateHour && idle>=8400L){
            if(now>=nextBreak){
                breakStart=now
                sip=!sip
                nextBreak=now+48000L
            }
            if(now-breakStart in 0L until 6400L)return beat(if(sip)Pose.Yawn else Pose.Water,now-breakStart)
        }
        if(now>=nextSurprise) {
            hidden=when {
                night && !dimmed && idle<6900 && random.nextInt(4)==0 -> Pose.DimLamp.also { dimmed=true }
                idle>7500->Pose.FightSleep
                idle<1400 && speed==Pose.Typing->if(random.nextInt(5)==0)Pose.Catch else Pose.Single
                else->listOf(Pose.Sneeze,Pose.Catch,Pose.Pat).random(random)
            }
            surprise=now
            nextSurprise=now+random.nextLong(75000,176000)
        }
        if(now-surprise<3900 && (hidden!=Pose.DimLamp || night) && (hidden!=Pose.FightSleep || idle>7500) && (idle>1450 || speed==Pose.Typing))return beat(hidden,now-surprise)
        if(last>=started && idle<if(speed==Pose.Erase)2900L else 1450L) {
            if(speed==Pose.Erase)return beat(Pose.Erase,minOf(now-speedStart,idle+480))
            if(lateHour && (speed==Pose.Typing || speed==Pose.Fast) && now-activeSince>4800)return beat(Pose.Late,now-activeSince-4800)
            return beat(speed,now-speedStart)
        }
        if(now-started<1900 && last<started)return beat(Pose.Open,now-started)
        if(idle<8400)return beat(if(drift)Pose.Daydream else Pose.Thinking,(idle-1500).coerceAtLeast(0))
        val sleepStart=maxOf(last,started)+8400L
        return beat(if(night)Pose.Falling else Pose.Nap,now-maxOf(sleepStart,breakStart+6400L))
    }
}

internal class MochiArtist:MochiBrush() {
    fun paint(c:Canvas,w:Float,h:Float,pose:Pose,t:Float,night:Boolean=false,
              lift:Float=1f,lean:Float=0f,photo:Bitmap?=null,
              temperature:DrinkTemperature?=null,typing:Float=1f,special:Boolean=false,
              weather:String?=null,elapsed:Float=t,letterSeal:Drawable?=null) {
        val save=c.save()
        c.clipRect(0f,0f,w,h)
        val factor=min(w/280f,h/248f)
        c.translate(w/2f,h/2f)
        c.scale(factor,factor)
        c.translate(-220f,-216f)
        if(night) {
            c.translate(220f,335f)
            c.scale(.765f,.765f)
            c.translate(-181f,-336f)
            c.lamp(if(pose==Pose.DimLamp)1f-.68f*t.beat(.89f,1.29f,2.74f,3.87f) else 1f)
        }
        when(pose){
            Pose.DrawWish->c.drawWish(t)
            Pose.Rice,Pose.Hot,Pose.Iced,Pose.PlainCoffee,Pose.Pearls,Pose.Juice->meal(c,pose,t,lift,lean,temperature,special)
            Pose.Album,Pose.OldPhoto,Pose.Read,Pose.Seal,Pose.Check,Pose.Books,Pose.HugPhoto,Pose.Lookup,Pose.Archive,Pose.Blank,Pose.Flip,Pose.SealBox,Pose.Seek->memory(c,pose,t,photo,special,letterSeal)
            else->{
                val sky=weather?.substringBefore('+')
                val wet=sky=="rain" || sky=="storm" || sky=="thunder" || sky=="rainbow" || sky=="typhoon"
                if(wet)c.rainWindow(elapsed,sky=="thunder",sky!="rain" && sky!="rainbow",night)
                if(wet && !night){ c.translate(27f,22f);c.scale(.89f,.89f,220f,216f) }
                val jump=if(sky=="thunder") (elapsed%9f).beat(2.18f,2.36f,2.48f,2.94f) else 0f
                c.translate(0f,-16f*jump)
                writing(c,pose,t,typing,sky=="snow" || weather?.endsWith("cold")==true,elapsed)
                if(weather?.endsWith("melt")==true && sky!="snow") c.deskFan(elapsed)
                if(outfit.pet!=AvatarTrim.NONE) {
                    c.save()
                    c.translate(77f,267f+1.7f*wave(elapsed/3f))
                    c.scale(1.86f,1.86f)
                    trims.draw(c,outfit.pet,outfit.fur)
                    c.restore()
                }
            }
        }
        c.restoreToCount(save)
    }

    private fun Canvas.rainWindow(t:Float,thunder:Boolean,heavy:Boolean,night:Boolean) {
        val flash=thunder && t%9f in 2.15f..2.55f
        save()
        if(night) translate(188f,-47f)
        box(87f,95f,97f,104f,18f,0xff8da6b1)
        box(94f,102f,83f,89f,12f,when {flash->0xffffe9b7;night->0xff657898;else->0xffb9dce7})
        save()
        clipRect(96f,105f,174f,190f)
        for(i in 0 until if(heavy)14 else 8) {
            val v=(t*(if(heavy)1.3f else .62f)+i*.41f)%1f
            val x=107f+(i*29)%79-v*(if(heavy)36 else 15)
            val y=92f+v*109f
            line(0xeaffffff,4.4f){moveTo(x,y);lineTo(x-if(heavy)7 else 2,y+11f)}
        }
        restore()
        box(130f,99f,7f,93f,3f,0xff8da6b1)
        box(90f,140f,88f,7f,3f,0xff8da6b1)
        if(thunder)fill(if(flash)0xffffac53 else 0xffffdf87){
            moveTo(134f,102f);lineTo(103f,142f);lineTo(119f,142f)
            lineTo(110f,166f);lineTo(144f,129f);lineTo(127f,129f)
        }
        restore()
    }

    private fun Canvas.deskFan(t:Float) {
        val swing=wave(t/4.2f)
        val x=132f+6f*swing
        box(125f,251f,14f,54f,6f,0xff719e9b)
        box(104f,298f,57f,12f,6f,0xff96bfba)
        save()
        translate(x,244f)
        scale(.89f+.10f*swing,1f)
        dot(0f,0f,45f,0xff729f9e)
        dot(0f,0f,39f,0xffe7f4ef)
        rotate(t*155f)
        repeat(3){
            fill(0xff93c7bd) {
                moveTo(-4f,-3f);cubicTo(-33f,-24f,-2f,-44f,9f,-29f)
                quadTo(17f,-18f,4f,-3f)
            }
            rotate(120f)
        }
        dot(0f,0f,9f,0xffffcf89)
        restore()
        val gust=wave(t/1.5f)
        line(0xffc0e3e1,5f){moveTo(x+41,209f);quadTo(185f,189f,192f+7f*gust,198f)}
        line(0xffc0e3e1,4f){moveTo(x+40,193f);quadTo(176f,180f,184f+7f*gust,183f)}
    }

    private fun Canvas.quilt(t:Float){
        val rise=2*wave(t/3.7f)
        fill(0xff99a4b1){
            moveTo(119f,244f+rise);cubicTo(147f,220f,188f,273f,306f,246f)
            cubicTo(329f,250f,333f,309f,306f,315f)
            quadTo(222f,330f,129f,314f);quadTo(91f,304f,119f,244f+rise)
        }
        fill(0xffbec7d0){
            moveTo(111f,254f);quadTo(113f,226f+rise,149f,238f+rise)
            quadTo(229f,265f,304f,242f);quadTo(324f,244f,320f,264f)
            quadTo(242f,293f,123f,259f)
        }
        for(i in 0..2) {
            val x=139f+i*39f
            val y=281f+i%2*17f
            line(0xffdce3e8,4f){moveTo(x-4,y);lineTo(x+4,y);moveTo(x,y-4);lineTo(x,y+4)}
        }
    }

    private fun writing(c:Canvas,p:Pose,s:Float,typing:Float,blanket:Boolean,elapsed:Float)=with(c) {
        if(p==Pose.Yawn || p==Pose.Water){
            midnight(p,s,blanket,elapsed)
            return@with
        }
        val t=if(p==Pose.Nap || p==Pose.Falling)s%10.4f else s
        val drift=if(p==Pose.Daydream)t.beat(.1f,1.25f,5.2f,6.7f) else 0f
        val daze=if(p==Pose.Stunned)t.beat(.05f,.37f,1.9f,2.65f) else 0f
        val lift=if(p==Pose.Open)1-t.between(.08f,1.25f) else 0f
        val fast=if(p==Pose.Fast)typing*t.between(0f,.35f) else 0f
        val thinking=if(p==Pose.Thinking)t.beat(.38f,1.58f,4.1f,6.6f) else 0f
        val reach=if(p==Pose.DimLamp)t.beat(.1f,.92f,1.26f,2.14f) else 0f
        val rest=when(p){
            Pose.Typing,Pose.Fast,Pose.Late->1f-typing
            Pose.Nap,Pose.Falling,Pose.Thinking,Pose.Daydream->1f
            Pose.Wake->1f-t.between(0f,.59f)
            else->0f
        }
        val erase=if(p==Pose.Erase)t.beat(0f,.48f,1.98f,2.83f) else 0f
        // Let the phone turn edge-on, then show its screen for a moment before sleep.
        val peek=if(p==Pose.Thinking)t.beat(1.1f,2.18f,4.42f,5.58f) else 0f
        val rub=if(p==Pose.Late)(s%13f).beat(.22f,.88f,2.38f,3.05f) else 0f
        val stretch=if(p==Pose.Stretch)t.beat(.08f,1.08f,2.18f,3.32f) else 0f
        val late=if(p==Pose.Late)typing*t.between(0f,4f) else 0f
        val nap=when(p) {
            Pose.Thinking,Pose.Daydream->.31f*t.between(4.8f,6.9f)
            Pose.Nap,Pose.Falling->.31f+.69f*t.beat(0f,3.4f,7.9f,8.25f)
            Pose.FightSleep->t.beat(.1f,.86f,1.22f,1.53f)+t.beat(1.58f,2.63f,3.54f,3.89f)
            else->0f
        }
        val nod=nap*(.76f+.24f*wave(t/2.9f))
        val wake=if(p==Pose.Wake) t.beat(0f,.21f,.33f,1.15f)
            else if(p==Pose.Nap||p==Pose.Falling)t.beat(8.06f,8.38f,8.61f,9.58f) else 0f
        val drop=if(p==Pose.Falling)t.beat(1f,6.8f,7.94f,8.3f) else 0f
        val slip=if(p==Pose.Catch)t.beat(.62f,1.35f,1.49f,1.89f)-.32f*t.beat(1.72f,2.02f,2.18f,2.83f) else 0f
        val pat=if(p==Pose.Pat)t.beat(.1f,.87f,2.8f,3.78f) else 0f
        val thump=pat*(.5f+.5f*wave((t-.95f)/1.03f))
        val inhale=if(p==Pose.Sneeze)t.beat(.05f,1.3f,1.45f,1.74f) else 0f
        val achoo=if(p==Pose.Sneeze)t.beat(1.42f,1.69f,1.76f,2.59f) else 0f
        val breath=wave(s/3.7f)
        save()
        scale(1f+.041f*thump,1f-.1f*thump,190f,270f)
        pillow()
        restore()
        head(x=5*fast-6*late-4*pat,y=9*lift+10*nod-9*wake-9*stretch+7*late-8*inhale+9*achoo-1.5f*breath,
            tilt=4*fast-5*drift-6*thinking+5*erase+8*nod-7*late-6*inhale+9*achoo-6*pat,
            dx=6*fast-20*drift-7*thinking-8*peek-29*pat+3*slip-21*reach-5*erase,dy=-16*thinking-18*drift-5*daze+10*peek+7*erase-6*stretch+6*slip-7*wake,
            smile=stretch,round=inhale+achoo+daze)
        if(drift>0f){
            save()
            translate(144f+15f*wave(t/4f),136f-9f*wave(t/2.3f))
            scale(drift,drift)
            rotate(14f*wave(t/2f))
            for(side in listOf(-1,1)){
                save()
                scale(side*(.72f+.24f*wave(t*1.7f)),1f)
                fill(0xffd8a18c){moveTo(0f,1f);cubicTo(4f,-24f,33f,-26f,15f,-1f);cubicTo(28f,16f,3f,17f,0f,1f)}
                restore()
            }
            box(-2f,-6f,4f,13f,2f,0xff93766a)
            restore()
        }
        if(daze>0f){
            for(i in 0..2){
                val k=daze*t.between(.15f+i*.19f,.42f+i*.19f)
                dot(177f+22*i,108f,6.2f*k,0xff766965)
            }
        }
        if(blanket)quilt(elapsed)
        val hz=when(p){Pose.Fast->3.15f;Pose.Typing,Pose.Late->1.86f;Pose.Single->1.06f;else->0f}
        fun tap(offset:Float)=if(hz==0f)0f else typing*wave(s*hz+offset).coerceAtLeast(0f)
        val left=tap(0f)*(1-rub)
        val right=if(p==Pose.Single)0f else tap(.5f)*(1-rub)
        val px=283f-18*stretch-26*drop-4*pat-5*slip-16f*peek+5f*erase
        val py=275f+8*daze+12*lift+6*stretch+9*nod-24*drop+17*slip-5*wake+6*achoo+4*rest+7*erase+8*peek+6*rub
        save()
        translate(px,py)
        rotate(7*lift+10*thinking-20*peek-6*erase-85*stretch-52*drop+21*slip-4*wake)
        val k=1f-.12f*stretch-.11f*slip
        scale(k,k)
        val side=kotlin.math.abs(1f-2f*peek)
        val grip=8f+24f*side
        if(stretch==0f && pat==0f && reach==0f && rub==0f)paw(-grip+3*left,6f-12*left+5*rest,16f-12*left)
        if(stretch==0f)paw(grip-3*right,8f-12*right+5*rest,-18f+10*right)
        scale(.12f+.88f*side,1f)
        if(peek<.5f)phone() else {
            box(-30f,-41f,60f,82f,10f,0xff494949)
            box(-26f,-37f,52f,74f,7f,0xfff9f7ee)
            box(-8f,-34f,16f,4f,2f,0xff565456)
            for(i in 0..2)box(-17f,-18f+i*10f,if(i==2)21f else 34f,4f,2f,0xffa4b7c5)
            line(0xff758e83,4f){moveTo(-7f,18f);lineTo(-2f,23f);lineTo(8f,13f)}
        }
        restore()
        if(rub>0f) {
            val x=px-32f+rub*(185f-(px-32f)+5*wave(s*1.52f))
            val y=py+6f+rub*(229f-(py+6f)+4*wave(s*3.04f))
            paw(x,y,16f-42f*rub)
        }
        if(reach>0f) {
            val x=251f-150f*reach
            val y=281f-16f*reach-18f*wave(reach/2)
            if(x<149f)line(0xffcecece,17f){moveTo(x,y);quadTo(x+22f,y-9f,156f,251f)}
            paw(x,y,16f-24f*reach)
        }
        if(stretch>0f || pat>0f){
            val u=maxOf(stretch,pat)
            val x=px-32f-97f*stretch-110f*pat
            val y=py+6f-97f*stretch-93f*pat+23*thump
            val a=sin(Math.PI*u).toFloat()
            paw(x-15*a,y-14*a,20f*u)
            if(stretch>0f)paw(px+32f+7f*stretch,py+8f-105f*stretch,-30f)
        }
        if(achoo>0f) {
            ink.alpha=(255*achoo).toInt()
            for(i in 0..1) {
                val x=300f+16*achoo
                line(0xff94a9ac,4f*achoo){moveTo(x,175f+15*i);lineTo(x+10*achoo,168f+20*i)}
            }
        }
    }

    private fun Canvas.midnight(p:Pose,t:Float,blanket:Boolean,elapsed:Float){
        val down=t.beat(0f,1.05f,5.43f,6.4f)
        val hug=t.beat(.68f,2.1f,4.84f,5.83f)
        val opening=if(p==Pose.Yawn)t.beat(1.18f,2.64f,3.38f,4.26f) else 0f
        val sip=if(p==Pose.Water)t.beat(1.42f,2.36f,4.03f,4.95f) else 0f
        val doze=if(p==Pose.Yawn)t.beat(3.6f,4.55f,4.97f,5.6f) else 0f
        save()
        if(p==Pose.Yawn)scale(1f-hug,1f-hug,211f,240f)
        pillow()
        restore()
        head(y=-11f*opening+9f*doze-1.5f*wave(t/3.7f),tilt=-6f*opening+6f*doze,
            dx=-8f*hug,dy=4f*doze,round=opening,puff=.6f*opening)
        if(blanket)quilt(elapsed)
        save()
        translate(283f+6f*down,279f+32f*down)
        rotate(-79f*down)
        scale(1f-.38f*down,1f-.38f*down)
        phone()
        restore()
        if(p==Pose.Yawn){
            save()
            translate(205f,300f-9f*hug)
            rotate(-5f)
            scale(hug,hug)
            fill(outfit.cushion.pillow){
                moveTo(-77f,-21f);cubicTo(-73f,-46f,44f,-39f,67f,-33f)
                cubicTo(85f,-26f,82f,27f,61f,33f);quadTo(12f,41f,-63f,34f)
                quadTo(-83f,32f,-77f,-21f)
            }
            fill(0xffffe6b4){moveTo(-9f,6f);quadTo(4f,4f,6f,-9f);cubicTo(17f,3f,5f,19f,-9f,6f)}
            restore()
            paw(250f-101f*hug,285f-4f*hug,22f*hug)
            paw(315f-66f*hug,287f-3f*hug,-25f*hug)
        } else {
            val tilt=sip*(18f+3f*wave(t*1.14f))
            save()
            translate(211f+17f*sip,277f-39f*sip)
            rotate(-tilt)
            scale(hug,hug)
            box(-28f,0f,56f,59f,11f,0xffd8e9ee)
            val water=14f+13f*t.between(2.55f,3.85f)
            fill(0xff81b2cb){
                moveTo(-23f,water-7f*sip);quadTo(-6f,water-4f,23f,water+7f*sip)
                lineTo(23f,46f);quadTo(23f,54f,15f,54f);lineTo(-15f,54f);quadTo(-23f,54f,-23f,46f)
            }
            box(-17f,10f,5f,23f,2.5f,0xbfffffff)
            restore()
            paw(250f-64f*hug+29f*sip,286f+16f*hug-28f*sip,24f)
            paw(315f-77f*hug+24f*sip,288f+15f*hug-48f*sip,-15f)
        }
    }

    private fun meal(c:Canvas,p:Pose,s:Float,hold:Float,lean:Float,temperature:DrinkTemperature?,special:Boolean)=with(c){
        val t=s%6.6f
        val rice=p==Pose.Rice
        val hot=p==Pose.Hot
        val tea=p==Pose.Pearls
        val iced=p==Pose.Iced
        val cup=hot||iced||p==Pose.PlainCoffee
        val strawDrink=!rice && !cup
        val lessIce=temperature==DrinkTemperature.LessIce
        val icedStraw=strawDrink && (lessIce || temperature==DrinkTemperature.RegularIce)
        val blow=if(hot)t.beat(.4f,1f,1.85f,2.4f) else 0f
        val sip=if(!rice)t.beat(1.96f,2.84f,3.87f,4.82f) else 0f
        val chew=if(rice)t.beat(1.6f,1.96f,2.63f,3.1f)+t.beat(3.75f,4.1f,5.5f,6.17f)
            else if(tea)t.beat(3.7f,4.15f,5.52f,6.04f) else 0f
        val cold=if(iced || icedStraw)t.beat(4f,4.25f,4.8f,5.21f)*(if(lessIce).65f else 1f) else 0f
        val mouth=if(rice)t.beat(.95f,1.4f,1.62f,2f)+t.beat(3.03f,3.51f,3.77f,4.02f) else 0f
        val munch=chew*(.5f+.5f*wave(t*2.5f))
        val effort=if(tea && special)t.beat(2.69f,3.04f,3.42f,3.79f) else 0f
        val mx=208f+8f*lean-9f*effort+4f*cold*wave(t*5.5f)
        val my=199f+6f*lean+4f*sip+2*munch-6*cold-6*effort
        head(x=mx-235f,y=my-237f,dx=2f*lean,dy=1f*wave(t/3.3f),puff=munch-.8f*effort,
            round=mouth+blow+if(cup)0f else sip,smile=chew)
        save()
        translate(0f,204f*(1-hold))
        if(rice) {
            val scoop=t.beat(.53f,1.37f,1.65f,2.37f)+t.beat(2.72f,3.56f,3.8f,4.6f)
            val spoonX=247f+(mx-245f)*scoop
            val spoonY=233f+(my-232f)*scoop-13f*wave(scoop/2f)
            fill(0xfff7ebcf){
                moveTo(185f,258f);cubicTo(191f,230f,207f,221f,223f,221f)
                cubicTo(238f,204f,276f,211f,283f,222f)
                quadTo(317f,220f,330f,259f);lineTo(328f,268f);lineTo(185f,269f)
            }
            fill(0xff8db2ae){
                moveTo(180f,253f);quadTo(253f,277f,332f,253f)
                cubicTo(331f,331f,182f,333f,180f,253f)
            }
            line(0xffc5dbce,6f){moveTo(184f,253f);quadTo(253f,273f,329f,253f)}
            val wipe=if(special)t.beat(4.58f,5.09f,5.36f,5.94f) else 0f
            val grain=if(special)t.beat(1.61f,1.96f,5.04f,5.31f) else 0f
            if(grain>0f) {
                save()
                translate(mx-42f,my+14f)
                rotate(-32f)
                scale(grain,grain)
                box(-9f,-5f,18f,10f,5f,0xfffff4dd)
                restore()
            }
            paw(184f-18*wipe,267f-54*wipe,30f-50*wipe)
            val bite=t.beat(.41f,.73f,1.42f,1.68f)+t.beat(2.6f,2.9f,3.58f,3.8f)
            if(bite>0f)dot(spoonX,spoonY-3,10*bite,0xfffff4dd)
            line(0xffae8667,7f){moveTo(spoonX-9,spoonY);quadTo(spoonX-2,spoonY+8,spoonX+9,spoonY);lineTo(spoonX+63,spoonY+2+11*scoop)}
            paw(spoonX+55f,spoonY+2+11*scoop,16f)
        } else if(cup) {
            translate(251f-31*sip,252f-18f*sip)
            rotate(-11*sip)
            line(0xff94b1b6,15f){moveTo(43f,-13f);cubicTo(99f,-37f,92f,31f,37f,27f)}
            fill(0xffadc7c8){
                moveTo(-57f,-26f);lineTo(57f,-26f)
                cubicTo(62f,75f,-58f,74f,-57f,-26f)
            }
            ink.color=0xffdce3df.toInt();drawOval(-57f,-40f,57f,-11f,ink)
            ink.color=0xff795440.toInt();drawOval(-48f,-35f,48f,-16f,ink)
            if(iced) {
                box(-25f,-33f,21f,14f,5f,0xffd5e7e4)
                if(!lessIce)box(8f,-30f,20f,13f,4f,0xffb7ced2)
            } else if(hot) {
                line(0xffebd7ab,4f){moveTo(-20f,-25f);quadTo(-5f,-32f,15f,-25f)}
                steam(t,blow,sip)
            }
            paw(-53f,5f,30f);paw(52f,5f,-24f)
        } else {
            val top=234f-4*sip
            val endX=mx+6*(1-sip)
            val endY=my+7*(1-sip)
            val startX=259f
            line(0xff9a7779,11f){moveTo(endX,endY);lineTo(startX,top+6)}
            line(0xffebc5b5,5f){moveTo(endX,endY);lineTo(startX,top+6)}
            if(tea && t in 2.5f..3.82f){
                val u=if(!special)t.between(2.5f,3.81f) else
                    .55f*t.between(2.5f,2.88f)-.2f*t.between(2.95f,3.19f)+.65f*t.between(3.39f,3.8f)
                dot(startX+(endX-startX)*u,top+(endY-top)*u,5.1f,0xff655044)
            }
            if(tea) {
                fill(0xffc7976f){
                    moveTo(203f,top);lineTo(309f,top);lineTo(300f,301f)
                    quadTo(298f,313f,286f,313f);lineTo(228f,313f);quadTo(216f,313f,214f,301f)
                }
                repeat(5){i->
                    if(i!=2 || t !in 2.55f..5.5f)dot(228f+14*i,295f-7*(i%2),5.8f,0xff644c44)
                }
                ink.color=0xfff3e0c4.toInt();drawOval(200f,top-9,312f,top+9,ink)
            } else {
                val rim=0xffe5b653
                val flesh=0xffffedac
                val fruitY=top-9f+2*wave(t/3.3f)
                dot(298f,fruitY,24f,rim)
                dot(298f,fruitY,18f,flesh)
                line(rim,3.6f){moveTo(285f,fruitY-9f);lineTo(298f,fruitY);lineTo(302f,fruitY-16f)}
                box(205f,top,102f,316f-top,18f,0xffc4d9cd)
                box(211f,top+7f,90f,302f-top,14f,0xff87b29a)
                ink.color=0xffb2ce9d.toInt()
                drawOval(211f,top-1f,301f,top+19f,ink)
                repeat(3){i->
                    val up=(t/2.2f+.34f*i)%1f
                    val radius=(5f-i*.55f)*up.beat(0f,.16f,.8f,1f)
                    dot(236f+i*20f,301f-up*49f,radius,0xffdcf0da)
                }
            }
            if(icedStraw){
                box(224f,top+12f,19f,14f,4f,0xffdfebe6)
                if(!lessIce)box(261f,top+16f,21f,15f,4f,0xffc7d9d8)
            } else if(temperature==DrinkTemperature.Hot){
                save()
                translate(278f,top+32f)
                steam(t,0f,sip)
                restore()
            }
            paw(207f,top+27f,28f);paw(305f,top+27f,-28f)
        }
        restore()
    }
    private fun Canvas.steam(t:Float,blow:Float,sip:Float) {
        repeat(2){i->
            val rise=(t/1.8f+.45f*i)%1f
            val x=-3+24f*i+24*blow*rise
            val y=-45-39*rise
            val a=rise.beat(0f,.23f,.55f,1f)*(1-sip)
            line((a*216).toLong().shl(24) or 0xa3afb4,5f){
                moveTo(x,y);cubicTo(x+11,y-7,x-8,y-12,x+3+12*blow,y-19)
            }
        }
    }

    private val photoPaint=android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG or android.graphics.Paint.FILTER_BITMAP_FLAG)
    private val printRect=android.graphics.RectF(-42f,-42f,42f,22f)
    private val crop=android.graphics.Rect()
    private fun Canvas.print(photo:Bitmap?,x:Float,y:Float,angle:Float,k:Float) {
        save()
        translate(x,y);rotate(angle);scale(k,k)
        box(-50f,-49f,100f,101f,6f,0xffbdc7c9)
        box(-48f,-50f,96f,98f,5f,0xfffffdf8)
        if(photo!=null && !photo.isRecycled) {
            val ratio=min(photo.width/84f,photo.height/64f)
            val w=(84*ratio).toInt().coerceAtLeast(1)
            val h=(64*ratio).toInt().coerceAtLeast(1)
            val l=(photo.width-w)/2;val top=(photo.height-h)/2
            crop.set(l,top,l+w,top+h)
            drawBitmap(photo,crop,printRect,photoPaint)
        } else {
            box(-42f,-42f,84f,64f,1f,0xffbbd4df)
            dot(19f,-20f,10f,0xffffdd95)
            fill(0xff80a899) {
                moveTo(-42f,3f);quadTo(-20f,-19f,4f,3f);quadTo(21f,15f,42f,-2f)
                lineTo(42f,22f);lineTo(-42f,22f)
            }
        }
        restore()
    }

    // The paw follows the top of the ticket. Its bottom clears the rim before
    // the ticket turns towards the face, so it never passes through the jar.
    private fun Canvas.drawWish(s:Float) {
        val reach=s.between(.12f,.94f)
        val dip=s.beat(.12f,1.02f,1.36f,2.3f)
        val lift=s.between(1.2f,2.45f)
        val tilt=s.between(2.33f,3.24f)
        val settle=s.between(3.1f,4.32f)
        val shake=wave((s-.64f)*1.7f)*s.beat(.66f,.89f,1.17f,1.46f)
        head(x=-26f,y=-15f+10f*dip+1.8f*wave(s/4f),tilt=-4f+8f*dip+9f*tilt,
            dx=-5f,dy=4f,puff=.32f*dip,smile=1.18f*settle)
        // A dark opening behind the slips, soft ceramic in front.
        box(203f,259f,103f,38f,18f,0xff77948f)
        save()
        rotate(-19f,235f,272f)
        box(216f,242f,34f,54f,5f,0xffeabfa6)
        box(216f,242f,34f,9f,4f,0xfff5d9bd)
        restore()
        val x=274f+3f*shake+30f*lift+4f*tilt
        val y=248f+4f*dip-93f*lift+23f*settle
        val angle=6f+6f*shake-22f*tilt+6f*settle
        save()
        translate(x,y)
        rotate(angle)
        box(-22f,-5f,44f,69f,6f,0xfff2d39b)
        box(-22f,-5f,44f,63f,6f,0xffffebc6)
        fill(0xffcd8275) {
            moveTo(0f,41f)
            cubicTo(-22f,28f,-9f,16f,0f,25f)
            cubicTo(9f,16f,22f,28f,0f,41f)
        }
        restore()
        fill(0xff9dbdb5) {
            moveTo(207f,268f);lineTo(301f,268f)
            cubicTo(318f,282f,311f,321f,288f,322f)
            lineTo(222f,322f);cubicTo(197f,322f,191f,283f,207f,268f)
        }
        box(199f,264f,110f,12f,6f,0xffb8d2ca)
        line(0xfff6f0db,5f){moveTo(241f,295f);quadTo(254f,308f,268f,295f)}
        paw(207f,285f+2f*dip,-18f)
        save()
        translate(x,y)
        rotate(angle)
        paw(-18f+30f*(1f-reach),12f+21f*(1f-reach),22f-46f*reach+15f*tilt)
        restore()
        val glint=s.beat(2.59f,2.99f,3.25f,3.96f)
        if (glint>0f) {
            save()
            translate(271f,143f-8f*glint)
            scale(glint,glint)
            fill(0xffe8b66b) {
                moveTo(0f,-14f);quadTo(2f,-2f,12f,0f);quadTo(2f,2f,0f,14f)
                quadTo(-2f,2f,-12f,0f);quadTo(-2f,-2f,0f,-14f)
            }
            restore()
        }
    }

    private fun memory(c:Canvas,p:Pose,s:Float,photo:Bitmap?,special:Boolean,letterSeal:Drawable?)=with(c) {
        val breath=wave(s/3.8f)
        val t=s%7.6f
        val paper=0xfffff5dfL
        val blue=0xff9ab3c2L
        val rose=0xffcd897bL
        val green=0xff7fa596L
        when(p) {
            Pose.Blank, Pose.Flip -> {
                val turn=if(p==Pose.Flip) s.between(.28f,2.65f) else 0f
                val bend=wave(turn*.5f)
                val rest=if(p==Pose.Blank) s.between(.15f,2.1f) else 0f
                val dy=if(p==Pose.Blank) -14f+18*rest else -32f
                head(y=dy+2*breath,tilt=-5f*rest-4f*bend,dx=-10f-17*turn,dy=3f+5f*bend,puff=.5f*rest)
                box(109f,251f,220f,62f,13f,if(p==Pose.Blank)blue else green)
                for(side in listOf(1f,-1f)) {
                    save()
                    translate(219f,255f)
                    scale(side,1f)
                    fill(0xfffffaf0) { moveTo(0f,0f);quadTo(45f,-17f,102f,-7f);lineTo(102f,46f)
                        quadTo(49f,37f,0f,52f) }
                    if(p==Pose.Flip)repeat(3){line(0xffd7cbbd,4f){
                        moveTo(17f,11f+it*10);quadTo(45f,5f+it*10,84f,8f+it*10)}}
                    restore()
                }
                if(p==Pose.Flip) {
                    val edge=99f*kotlin.math.cos(turn*3.1415927f)
                    fill(0xffffedce) {
                        moveTo(219f,255f);quadTo(219f+edge*.5f,235f-42f*bend,219f+edge,248f-58f*bend)
                        lineTo(219f+edge,301f-54f*bend);quadTo(219f+edge*.54f,292f-22f*bend,219f,307f)
                    }
                    val reach=s.beat(.32f,2.63f,2.77f,4.22f)
                    paw(145f,277f,-5f);paw(301f-135f*reach,268f-47f*bend,18f-40f*reach)
                } else {
                    fill(rose){moveTo(274f,291f);lineTo(286f,290f);lineTo(287f,320f);lineTo(280f,314f);lineTo(275f,320f)}
                    paw(158f,249f+14f*rest,-7f)
                    paw(276f,245f+15f*rest,13f)
                }
            }
            Pose.Seek, Pose.Lookup -> {
                // The lens follows the right eye, then dips to inspect the page.
                val look=s.beat(.27f,1.46f,2.26f,3.85f)
                val scan=if(p==Pose.Seek) s.beat(.1f,1.26f,1.7f,3.1f) else 0f
                val lean=-3f+6f*look-8f*scan
                head(x=-15f,y=-15f+4f*look+breath,tilt=lean,dx=-9f*look-14f*scan,dy=5f*look)
                save()
                rotate(-6f,194f,286f)
                box(112f,260f,164f,52f,10f,0xffa6bdae)
                box(119f,254f,158f,49f,8f,0xfffff3d9)
                box(149f,269f,67f,5f,2.5f,0xffd7b496)
                box(150f,282f,89f,5f,2.5f,0xffd7b496)
                paw(136f,267f,-12f)
                restore()
                save()
                translate(258f-27*look-63f*scan,209f+50*look+breath-19f*scan)
                rotate(-9f*look)
                line(0xff788b96,12f){moveTo(25f,26f);lineTo(62f,69f)}
                dot(0f,0f,35f,0x4888c2d7)
                line(0xff718794,8f){addCircle(0f,0f,37f,android.graphics.Path.Direction.CW)}
                line(0xbfffffff,5f){moveTo(-23f,-10f);quadTo(-20f,-19f,-10f,-23f)}
                paw(48f,54f,-32f)
                restore()
            }
            Pose.SealBox, Pose.Archive -> {
                val lid=if(p==Pose.SealBox)s.between(2.05f,3.33f) else 0f
                val slip=s.between(.32f,2.32f)
                val dip=s.beat(.28f,1.82f,2.21f,3.14f)
                head(y=-39f+6f*dip+breath,tilt=-4f*dip,dx=-11f,dy=7f*dip)
                if(p==Pose.SealBox) {
                    // Back rim, photograph, front wall and finally the lid.
                    box(125f,221f,190f,81f,11f,0xff739095)
                    print(photo,238f,184f+93f*slip,9f-9f*slip,.68f)
                    box(119f,241f,202f,77f,12f,0xffa4c7c3)
                    box(192f,277f,56f,13f,5f,0xfff9f4de)
                    if(lid>0f) {
                        save()
                        translate(220f,241f)
                        rotate(-14f*(1-lid))
                        scale(lid,1f)
                        box(-108f,-20f,216f,34f,9f,0xff779f9e)
                        box(-98f,-17f,196f,5f,2.5f,0xffa4c7c3)
                        restore()
                    }
                    paw(140f,242f-4f*lid,-10f)
                    paw(279f-11f*slip+24f*lid,184f+54f*slip-24f*s.beat(1.6f,2.29f,2.65f,3.5f),15f)
                } else {
                    box(120f,235f,201f,72f,14f,0xff78969b)
                    box(122f,226f,76f,33f,10f,0xff78969b)
                    save()
                    rotate(-7f,175f,256f)
                    box(143f,219f,111f,68f,7f,0xfffff7e7)
                    box(154f,228f,46f,6f,3f,0xffdcb092)
                    restore()
                    save()
                    translate(249f,219f+30f*slip)
                    rotate(11f-6f*slip)
                    box(-44f,-17f,91f,57f,6f,0xfffffcf5)
                    box(-38f,-11f,78f,44f,4f,0xffc4d8e9)
                    dot(16f,2f,8f,0xffffdf96)
                    fill(0xff89b1a6){moveTo(-38f,24f);quadTo(-12f,-8f,12f,14f);lineTo(40f,21f);lineTo(40f,33f);lineTo(-38f,33f)}
                    restore()
                    fill(0xffa4c7c3){
                        moveTo(119f,248f);lineTo(188f,248f);quadTo(199f,248f,203f,255f)
                        quadTo(207f,262f,219f,262f);lineTo(315f,262f)
                        quadTo(325f,262f,322f,274f);lineTo(314f,309f);quadTo(312f,319f,300f,319f)
                        lineTo(140f,319f);quadTo(128f,319f,126f,309f);lineTo(115f,260f);quadTo(112f,248f,119f,248f)
                    }
                    box(192f,281f,56f,13f,5f,0xfff9f4de)
                    paw(140f,252f,-10f)
                    paw(299f-6f*slip,218f+45f*slip,16f-4f*slip)
                }
            }
            Pose.Books -> {
                val drop=s.between(.18f,1.83f)
                head(y=-50f+8f*drop+2f*breath,tilt=-4f*drop,dx=-13f,dy=9f*drop)
                repeat(3){i->
                    val x=117f+if(i==1)14f else 0f
                    val y=278f-25*i
                    save()
                    rotate(if(i==1)2f else -2f,218f,y)
                    box(x,y,196f,27f,12f,when(i){0->blue;1->rose;else->green})
                    box(x+24f,y+6f,173f,15f,4f,paper)
                    if(i==2)fill(0xffeab468){moveTo(268f,y+12f);lineTo(284f,y+12f);lineTo(284f,y+41f);lineTo(276f,y+33f);lineTo(268f,y+41f)}
                    restore()
                }
                paw(161f,232f+4f*breath,8f);paw(264f,227f,-13f)
            }
            Pose.Seal,Pose.Read -> {
                val writing=p==Pose.Seal
                val open=if(writing)1f-s.between(1.86f,2.94f) else s.between(.16f,1.14f)
                val pull=if(writing)1f-s.between(.18f,1.86f) else s.between(1.05f,2.24f)
                val press=if(writing)s.beat(2.8f,3.21f,3.64f,4.26f) else 0f
                val peek=if(writing)0f else s.between(2.05f,3.08f)
                head(y=-35f-7f*peek+breath,tilt=-7*peek,dx=-14f-6*peek*wave(s/3f),dy=-5f*pull)
                save()
                translate(219f,268f)
                scale(1f,1f-.05f*press)
                box(-91f,-37f,182f,88f,12f,0xffb48e80)
                val tip=15f-87*open
                if(open>.5f)fill(0xffd7b9a3){moveTo(-90f,-32f);lineTo(0f,tip);lineTo(90f,-32f)}
                save()
                translate(15f*peek,3f-40f*pull)
                rotate(6f*pull)
                box(-66f,-33f,132f,76f,6f,0xfffffbef)
                box(-52f,-21f,42f,5f,2f,rose)
                box(-52f,-8f,94f,4f,2f,0xffc9bfb6)
                box(-52f,4f,73f,4f,2f,0xffc9bfb6)
                restore()
                box(-91f,-26f,182f,78f,10f,0xffdfc7ae)
                fill(0xfff0deca){moveTo(-89f,-29f);lineTo(4f,24f);lineTo(-87f,47f)}
                fill(0xfff0deca){moveTo(89f,-29f);lineTo(-4f,24f);lineTo(87f,47f)}
                if(open<=.5f)fill(0xfff7e7d6){moveTo(-89f,-34f);lineTo(0f,tip);lineTo(89f,-34f)}
                if(letterSeal==null) {
                    if(open<.08f)dot(0f,12f,11f,rose)
                } else {
                    // Press the seal on with the paw. It stays on the pocket as the letter comes out.
                    val size = if(writing) s.between(3.08f,3.31f)*(1f-.08f*press) else 1f
                    if(size>0f) {
                        save()
                        translate(0f,14f)
                        scale(size,size)
                        rotate(-6f)
                        dot(0f,0f,30f,0xfffffbf1)
                        letterSeal.setBounds(-26,-26,26,26)
                        letterSeal.draw(this)
                        restore()
                    }
                }
                paw(-82f,0f,30f)
                paw(81f-18f*pull-80*press,-3f-37*pull+15*press,-33f+28*press)
                restore()
            }
            Pose.Check -> {
                val tick=s.between(.4f,2.15f)
                val first=(tick*3).coerceAtMost(1f)
                val second=((tick-.333f)*1.5f).coerceIn(0f,1f)
                val x=183f+24*first+51*second
                val y=259f+23*first-43*second
                val cheer=s.beat(2.1f,2.47f,2.75f,3.52f)
                head(x=-27f,y=-20f-9*cheer+breath,tilt=4f*first-7f*second,dx=5f*tick,
                    dy=4f,smile=second)
                box(123f,232f,176f,81f,12f,0xffa9c2b7)
                box(130f,224f,162f,82f,10f,0xfffffcf0)
                paw(137f,258f,16f)
                if(tick>0f)line(green,10f){
                    moveTo(183f,259f);lineTo(183f+24*first,259f+23*first)
                    if(second>0)lineTo(x,y)
                }
                save()
                val away=s.between(2.18f,3f)
                translate(x+29f*away,y+11f*away)
                rotate(32f-11f*first+8f*second-12f*away)
                scale(.92f,.85f)
                box(-11f,-161f,22f,141f,4f,0xffe9b568)
                box(-11f,-169f,22f,21f,6f,rose)
                box(-11f,-151f,22f,8f,2f,0xffb4bdc1)
                fill(0xffe1b995){moveTo(-11f,-22f);lineTo(0f,0f);lineTo(11f,-22f)}
                line(0xff635b54,6f){moveTo(0f,0f);lineTo(0f,-6f)}
                paw(1f,-54f,-30f)
                restore()
            }
            Pose.HugPhoto -> {
                val hold=if(special)s.beat(.3f,1.17f,3.8f,4.58f) else s.beat(.35f,1.67f,3.12f,4.32f)
                pillow()
                head(y=-7f*hold,tilt=-8*hold,dx=-12f*hold,dy=-6*hold,smile=hold)
                val x=273f-51f*hold
                val y=275f+9*hold
                print(photo,x,y,8-19*hold,.83f)
                paw(x-43+13*hold,y+12f,18f)
                paw(x+43-13*hold,y+3f,-28f)
            }
            else -> {
                val old=p==Pose.OldPhoto
                val pull=if(old)s.between(.28f,1.85f) else 0f
                val turn=if(old)0f else t.between(.24f,2.06f)
                val bend=wave(turn/2)
                head(y=-29f-7*pull+breath,tilt=-9*pull-4*bend,dx=-10f+10*pull-12*turn*(1-t.between(2.06f,3.43f)),
                    dy=5f)
                box(112f,246f,214f,65f,13f,blue)
                for(i in 0..1){
                    save()
                    translate(219f,247f);scale(if(i==0)1f else -1f,1f)
                    fill(paper){moveTo(0f,0f);quadTo(-36f,-21f,-99f,-11f);lineTo(-99f,48f)
                        quadTo(-51f,43f,0f,57f)}
                    box(-83f,0f,58f,29f,2f,if(i==0)green else 0xffe6ba92)
                    restore()
                }
                if(old) {
                    val x=272f+9*pull;val y=267f-31*pull
                    print(photo,x,y,4+5*pull,.62f+.22f*pull)
                    paw(157f,256f,-4f);paw(x+34f,y+21f,-30f)
                } else {
                    val dx=95f-190*turn
                    fill(0xfffffdf2){moveTo(219f,247f);quadTo(219+dx*.45f,229-26*bend,219+dx,235-50*bend)
                        lineTo(219+dx,294-37*bend);quadTo(219+dx*.38f,289f,219f,304f)}
                    save()
                    translate(219f,247f)
                    scale(dx/95f,1f)
                    box(25f,-41*bend,57f,29f,2f,if(turn<.5f)0xffe6ba92 else green)
                    restore()
                    paw(124f,276f,33f)
                    val hand=t.beat(.22f,1.66f,1.92f,3.21f)
                    paw(302f-138*hand,260f-38*bend-6*hand,22f-40*hand)
                }
            }
        }
    }
}

// Only the drawing phase reads the frame clock. Editing text never recomposes the whole page per frame.
@Composable
internal fun MotionCanvas(modifier:Modifier, playOnce:Boolean=false, draw:MochiArtist.(Canvas,Float,Float,Long,Float)->Unit) {
    val artist=remember { MochiArtist() }
    val lifecycle=LocalLifecycleOwner.current.lifecycle
    val motion=remember {ValueAnimator.areAnimatorsEnabled()}
    var frame by remember {mutableLongStateOf(SystemClock.uptimeMillis())}
    val start=remember{frame}
    LaunchedEffect(lifecycle,motion,playOnce) {
        if(motion) lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED){
            while(isActive) {
                frame=SystemClock.uptimeMillis()
                // A finished vignette in a list should not keep the page redrawing.
                if(playOnce && frame-start>=4600L) break
                delay(40)
            }
        }
    }
    Canvas(modifier.aspectRatio(160f/142f)){
        val now=frame
        drawIntoCanvas{artist.draw(it.nativeCanvas,size.width,size.height,now,if(motion)(now-start)/1000f else 4.6f)}
    }
}

@Composable
internal fun MemoryCompanion(pose:Pose,modifier:Modifier,photo:Bitmap?=null,
                             @androidx.annotation.DrawableRes seal:Int?=null) = key(pose,seal) {
    val resources = androidx.compose.ui.platform.LocalResources.current
    val theme = LocalContext.current.theme
    val emblem = remember(resources,theme,seal) { seal?.let { androidx.core.content.res.ResourcesCompat.getDrawable(resources,it,theme)?.mutate() } }
    MotionCanvas(modifier,playOnce=true){ c,w,h,_,seconds ->
        paint(c,w,h,pose,seconds.coerceAtMost(4.6f),night=pose==Pose.DimLamp,photo=photo,special=pose==Pose.HugPhoto,
            letterSeal=emblem)
    }
}
