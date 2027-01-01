package com.localdiary.android

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.nativeCanvas

@Composable internal fun DiaryFace(mood:Mood,modifier:Modifier,play:Boolean=false) {
    val face=remember(mood){ DiaryFaceArt(mood.id) }
    // Only a selected face and the opened diary play once. Calendars stay still.
    val progress=if(play) {
        val clock=remember(mood){Animatable(0f)}
        LaunchedEffect(clock) {
            if(android.animation.ValueAnimator.areAnimatorsEnabled())
                clock.animateTo(1f,tween(2400,easing=LinearEasing))
        }
        clock
    } else null
    androidx.compose.foundation.Canvas(modifier) {
        val side=size.minDimension
        face.paint(drawContext.canvas.nativeCanvas,(size.width-side)/2,(size.height-side)/2,side,progress?.value ?: 0f)
    }
}

// The calendar, widgets, year poster and share cards use this same face at different sizes.
internal class DiaryFaceArt(private val id:String) {
    private val outline=mochiOutline(60f,63f,96f)
    private val ink=Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap=Paint.Cap.ROUND
        strokeJoin=Paint.Join.ROUND
    }
    private val path=Path()
    private val brown=0xff58443d
    private val base=when(id) {
        "calm"->0xff9faea0
        "happy"->0xfff1bf70
        "content"->0xffdfa99d
        "hopeful"->0xff93b4d5
        "tired"->0xffbfb4aa
        "irritated"->0xffda967b
        "anxious"->0xffc2acc6
        else->0xff94a2b6
    }
    private inline fun Canvas.mark(tone:Long=brown,width:Float=0f,block:Path.()->Unit) {
        ink.color=tone.toInt()
        ink.style=if(width>0f)Paint.Style.STROKE else Paint.Style.FILL
        ink.strokeWidth=width
        path.rewind()
        path.block()
        drawPath(path,ink)
    }
    private fun Canvas.dot(x:Float,y:Float,w:Float,h:Float)=mark{
        addOval(x-w,y-h,x+w,y+h,Path.Direction.CW)
    }
    private fun Canvas.star(x:Float,y:Float,r:Float) {
        save()
        translate(x,y)
        scale(r,r)
        mark(0xffbf8034){
            moveTo(0f,-1f)
            cubicTo(.28f,-1f,.13f,-.27f,.86f,-.17f)
            quadTo(1.22f,0f,.86f,.15f);quadTo(.24f,.24f,.15f,.86f)
            quadTo(0f,1.16f,-.15f,.86f);quadTo(-.24f,.24f,-.86f,.15f)
            quadTo(-1.19f,0f,-.86f,-.17f);cubicTo(-.18f,-.25f,-.3f,-1f,0f,-1f)
        }
        restore()
    }
    private inline fun Canvas.accent(x:Float,y:Float,size:Float,turn:Float=0f,dy:Float=0f,draw:Canvas.()->Unit){
        save()
        translate(0f,dy)
        rotate(turn,x,y)
        scale(size,size,x,y)
        draw()
        restore()
    }
    fun paint(c:Canvas,x:Float,y:Float,size:Float,t:Float=0f)=with(c){
        save()
        translate(x,y)
        scale(size/120f,size/120f)
        val breath=t.beat(.03f,.4f,.49f,.94f)
        val bounce=t.beat(.04f,.24f,.28f,.49f)+.58f*t.beat(.5f,.66f,.68f,.89f)
        val shiver=wave(5*t)*t.beat(.08f,.2f,.46f,.78f)
        when(id){
            "happy"->translate(0f,-5f*bounce)
            "content"->rotate(-4f*breath,60f,90f)
            "hopeful"->rotate(5f*breath,60f,90f)
            "tired"->translate(0f,3f*breath)
            "irritated"->rotate(2.8f*shiver,60f,90f)
            "anxious"->translate(1.6f*shiver,0f)
        }
        ink.style=Paint.Style.FILL
        ink.color=base.toInt()
        drawPath(outline,ink)
        when(id){
            "calm"->{
                accent(16f,37f,1f,14f*wave(t*2)*breath) { mark(0xff748c79){
                    moveTo(14f,37f);cubicTo(16f,17f,27f,13f,43f,16f)
                    cubicTo(36f,24f,38f,37f,18f,38f);quadTo(10f,44f,14f,37f)
                } }
                mark {moveTo(28f,62f);cubicTo(28f,55f,36f,64f,50f,59f);cubicTo(60f,58f,46f,75f,31f,67f);quadTo(28f,65f,28f,62f)}
                mark {moveTo(70f,60f);cubicTo(73f,56f,80f,64f,90f,60f);cubicTo(101f,59f,87f,74f,74f,67f);quadTo(68f,64f,70f,60f)}
                mark(width=4.7f){moveTo(53f,76f);quadTo(60f,84f,68f,75f)}
            }
            "happy"->{
                star(91f,22f,10f+2.5f*bounce);star(103f,34f,6f+3f*t.beat(.25f,.47f,.5f,.71f))
                mark {moveTo(28f,61f);cubicTo(30f,50f,42f,40f,51f,52f);cubicTo(55f,58f,50f,60f,47f,57f);quadTo(40f,50f,33f,62f);quadTo(28f,66f,28f,61f)}
                mark {moveTo(64f,54f);cubicTo(65f,43f,76f,34f,85f,45f);cubicTo(90f,50f,85f,54f,81f,50f);quadTo(75f,44f,69f,55f);quadTo(64f,59f,64f,54f)}
                mark {moveTo(43f,72f);cubicTo(43f,60f,53f,75f,74f,62f);cubicTo(90f,53f,82f,90f,65f,91f);cubicTo(54f,92f,44f,82f,43f,72f)}
            }
            "content"->{
                accent(99f,27f,1f+.22f*bounce,dy=-4f*breath) { mark(0xffb96f68){
                    moveTo(96f,36f);cubicTo(80f,20f,95f,12f,99f,22f)
                    cubicTo(111f,12f,114f,29f,96f,36f)
                } }
                mark {moveTo(30f,62f);quadTo(31f,60f,47f,57f);cubicTo(57f,56f,47f,69f,33f,68f);quadTo(27f,67f,30f,62f)}
                mark {moveTo(71f,57f);cubicTo(75f,52f,97f,55f,91f,61f);cubicTo(87f,66f,67f,64f,71f,57f)}
                mark(width=5f){moveTo(54f,78f);quadTo(67f,83f,76f,69f)}
            }
            "hopeful"->{
                accent(90f,29f,1f+.3f*bounce) {
                    mark(0xff597fa9,5f){moveTo(88f,25f);lineTo(93f,15f);moveTo(95f,31f);lineTo(105f,24f)}
                }
                mark(width=4.6f){moveTo(29f,54f);quadTo(34f,45f,43f,43f);moveTo(64f,37f);quadTo(71f,34f,78f,37f)}
                mark {moveTo(33f,70f);cubicTo(36f,56f,52f,48f,56f,61f);cubicTo(60f,75f,42f,76f,42f,65f);quadTo(32f,79f,33f,70f)}
                mark {moveTo(68f,59f);cubicTo(70f,45f,85f,39f,89f,52f);cubicTo(93f,64f,79f,69f,75f,57f);quadTo(68f,68f,68f,59f)}
                mark {moveTo(58f,80f);quadTo(57f,76f,64f,75f);quadTo(71f,73f,75f,71f);cubicTo(85f,71f,72f,105f,58f,80f)}
            }
            "tired"->{
                mark {moveTo(29f,65f);cubicTo(29f,60f,37f,65f,48f,59f);cubicTo(55f,56f,54f,65f,44f,68f);cubicTo(37f,70f,29f,69f,29f,65f)}
                mark {moveTo(68f,60f);cubicTo(70f,56f,78f,63f,89f,62f);cubicTo(97f,62f,90f,71f,78f,68f);quadTo(66f,65f,68f,60f)}
                dot(61f,80f,7.5f+breath,8f+3f*breath)
                accent(86f,90f,1f+.18f*breath,dy=-5f*breath) { mark(0xff907e70){
                    moveTo(87f,85f);cubicTo(88f,78f,98f,76f,100f,84f)
                    cubicTo(108f,85f,106f,96f,100f,96f);cubicTo(98f,102f,88f,102f,86f,95f)
                    quadTo(78f,92f,79f,90f);quadTo(80f,89f,85f,90f);quadTo(72f,82f,87f,85f)
                } }
            }
            "irritated"->{
                accent(25f,38f,1f+.19f*bounce) { mark(0xffae5941,4.6f){
                    moveTo(14f,37f);quadTo(23f,37f,20f,28f);moveTo(27f,26f);quadTo(27f,35f,35f,33f)
                    moveTo(16f,44f);quadTo(24f,41f,25f,50f);moveTo(32f,47f);quadTo(29f,39f,38f,39f)
                } }
                mark {moveTo(29f,60f);cubicTo(31f,55f,40f,63f,51f,63f);cubicTo(58f,64f,53f,73f,40f,69f);quadTo(27f,65f,29f,60f)}
                mark {moveTo(69f,61f);cubicTo(70f,58f,79f,59f,89f,52f);cubicTo(96f,49f,95f,58f,83f,64f);cubicTo(76f,67f,67f,66f,69f,61f)}
                mark(width=4.5f){moveTo(63f,85f);quadTo(68f,78f,76f,80f);moveTo(78f,76f);quadTo(74f,81f,78f,85f)}
            }
            "anxious"->{
                mark(0xff93749b,4.5f){
                    moveTo(94f,26f);cubicTo(105f,25f,96f,34f,105f,33f);quadTo(108f,33f,110f,39f)
                    moveTo(104f,43f);quadTo(112f,45f,108f,49f);lineTo(112f,53f)
                }
                mark(width=4.8f){moveTo(33f,52f);quadTo(45f,48f,48f,39f);moveTo(66f,37f);quadTo(70f,42f,81f,43f)}
                mark {moveTo(30f,68f);cubicTo(35f,56f,55f,54f,55f,67f);cubicTo(55f,78f,40f,76f,43f,64f);cubicTo(36f,65f,32f,76f,30f,68f)}
                mark {moveTo(66f,63f);cubicTo(69f,52f,89f,49f,90f,62f);cubicTo(91f,73f,76f,73f,78f,60f);cubicTo(71f,61f,68f,71f,66f,63f)}
                mark(width=4.6f){moveTo(47f,90f);quadTo(52f,80f,56f,86f);quadTo(59f,89f,62f,84f);quadTo(64f,81f,67f,85f);quadTo(69f,87f,72f,83f);quadTo(74f,80f,77f,85f)}
            }
            "low"->{
                mark {moveTo(25f,72f);cubicTo(25f,68f,34f,69f,44f,61f);cubicTo(51f,57f,51f,66f,42f,72f);cubicTo(35f,76f,25f,77f,25f,72f)}
                mark {moveTo(63f,62f);cubicTo(66f,57f,72f,67f,84f,68f);cubicTo(92f,69f,86f,78f,74f,73f);quadTo(61f,67f,63f,62f)}
                mark(width=4.5f){moveTo(54f,87f);quadTo(60f,80f,66f,87f)}
                val fall=t.between(.12f,.64f)
                val drop=1f-t.between(.45f,.64f)+t.between(.7f,.96f)
                if (drop>0f) accent(86f,77f,drop,dy=if(t<.65f) 19f*fall*fall else 0f) {
                    mark(0xff60728b){moveTo(86f,77f);cubicTo(106f,97f,68f,97f,86f,77f)}
                }
            }
        }
        restore()
    }
}
