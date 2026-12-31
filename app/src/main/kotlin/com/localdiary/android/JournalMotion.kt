package com.localdiary.android

import android.animation.ValueAnimator
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

internal class RecordArrival(val key:String,val day:Long,val night:Boolean=false) {
    // Leaving the visible list and scrolling back must not replay the entrance.
    var shown=false
}
internal val LocalArrival=compositionLocalOf<RecordArrival?> { null }

// A new entry gets one entrance. There is no persistent animation state in the journal.
@Composable
internal fun NewRecordMotion(arrival:RecordArrival?,content:@Composable (Boolean)->Unit) {
    val motion=ValueAnimator.areAnimatorsEnabled()
    val show=remember(arrival){arrival!=null && motion && !arrival.shown}
    val progress=remember(arrival){ Animatable(if(show)0f else 1f) }
    var sleepy by remember(arrival){mutableStateOf(show && arrival?.night==true)}
    LaunchedEffect(arrival) {
        if(show) {
            arrival?.shown=true
            progress.animateTo(1f,tween(380,easing=LinearOutSlowInEasing))
            if(sleepy) {delay(2400);sleepy=false}
        }
    }
    Box(if(!show) Modifier else Modifier.graphicsLayer {
        alpha=progress.value
        translationY=14.dp.toPx()*(1-progress.value)
    }) { content(sleepy) }
}

@Composable
internal fun SleepyGoodnight(visible:Boolean) {
    androidx.compose.animation.AnimatedVisibility(visible,
        enter=androidx.compose.animation.fadeIn(tween(300)),
        exit=androidx.compose.animation.fadeOut(tween(470))+
            androidx.compose.animation.shrinkHorizontally(tween(350,delayMillis=260))) {
        val artist=remember{SaveArtist()}
        MotionCanvas(Modifier.width(63.dp),playOnce=true){ c,w,h,_,t ->
            artist.paint(c,w,h,t+.46f,1.1f,false,motion=false)
        }
    }
}

@Composable
internal fun Modifier.moodPop(active:Boolean):Modifier {
    val scale=remember{Animatable(1f)}
    var wasActive by remember{mutableStateOf(active)}
    LaunchedEffect(active) {
        val pop=active && !wasActive
        wasActive=active
        if(pop && ValueAnimator.areAnimatorsEnabled()) {
            scale.snapTo(.87f)
            scale.animateTo(1f,spring(dampingRatio=.43f,stiffness=360f))
        } else scale.snapTo(1f)
    }
    return graphicsLayer {scaleX=scale.value;scaleY=scale.value}
}

// Animate only after the actual photo has decoded. Never animate existing photos on reopen.
@Composable
internal fun Modifier.printArrival(fresh:Boolean,ready:Boolean):Modifier {
    val enabled=fresh && ValueAnimator.areAnimatorsEnabled()
    val amount=remember{Animatable(if(enabled)0f else 1f)}
    LaunchedEffect(ready,enabled) {
        if(!enabled) amount.snapTo(1f)
        else if(ready)amount.animateTo(1f,tween(400,easing=LinearOutSlowInEasing))
    }
    if(!enabled)return this
    return graphicsLayer {
        val remaining=1-amount.value
        alpha=1f-.8f*remaining
        translationY=20.dp.toPx()*remaining
        rotationZ=-1.6f*remaining
        scaleX=1f-.055f*remaining;scaleY=scaleX
    }
}

// Keep the display list only across the return transition; no screenshot or extra file.
internal class SlipLayer(val layer:GraphicsLayer) {
    var origin=Offset.Zero
}
internal val LocalSlip=staticCompositionLocalOf<SlipLayer?>{null}

@Composable
internal fun Modifier.trackSlip():Modifier {
    val ticket=LocalSlip.current ?: return this
    return onGloballyPositioned {ticket.origin=it.positionInRoot()}.drawWithContent {
        ticket.layer.record { this@drawWithContent.drawContent() }
        drawLayer(ticket.layer)
    }
}

@Composable
internal fun SlipExit(ticket:SlipLayer,done:()->Unit){
    val amount=remember(ticket){Animatable(0f)}
    LaunchedEffect(ticket){amount.animateTo(1f,tween(330,easing=FastOutSlowInEasing));done()}
    Canvas(Modifier.fillMaxSize()){
        val p=amount.value
        val y=ticket.origin.y.coerceAtLeast(0f)
        val height=(ticket.layer.size.height+ticket.origin.y-y).coerceAtMost(size.height-y)
        if(height>0f)clipRect(0f,y,size.width,y+height*(1-p)){
            translate(ticket.origin.x,ticket.origin.y-height*.52f*p){
                ticket.layer.alpha=1-p
                drawLayer(ticket.layer)
            }
        }
    }
}
