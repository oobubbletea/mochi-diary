package com.localdiary.android

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.nativeCanvas

@Composable internal fun DiaryFace(mood:Mood,modifier:Modifier) {
    val face=remember(mood){ DiaryFaceArt(mood.id) }
    androidx.compose.foundation.Canvas(modifier) {
        val side=size.minDimension
        face.paint(drawContext.canvas.nativeCanvas,(size.width-side)/2,(size.height-side)/2,side)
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
    fun paint(c:Canvas,x:Float,y:Float,size:Float)=with(c){
        save()
        translate(x,y)
        scale(size/120f,size/120f)
        ink.style=Paint.Style.FILL
        ink.color=base.toInt()
        drawPath(outline,ink)
        when(id){
            "calm"->{
                mark(0xff748c79){
                    moveTo(14f,37f);cubicTo(16f,17f,27f,13f,43f,16f)
                    cubicTo(36f,24f,38f,37f,18f,38f);quadTo(10f,44f,14f,37f)
                }
                mark {moveTo(28f,62f);cubicTo(28f,55f,36f,64f,50f,59f);cubicTo(60f,58f,46f,75f,31f,67f);quadTo(28f,65f,28f,62f)}
                mark {moveTo(70f,60f);cubicTo(73f,56f,80f,64f,90f,60f);cubicTo(101f,59f,87f,74f,74f,67f);quadTo(68f,64f,70f,60f)}
                mark(width=4.7f){moveTo(53f,76f);quadTo(60f,84f,68f,75f)}
            }
            "happy"->{
                star(91f,22f,10f);star(103f,34f,6f)
                mark {moveTo(28f,61f);cubicTo(30f,50f,42f,40f,51f,52f);cubicTo(55f,58f,50f,60f,47f,57f);quadTo(40f,50f,33f,62f);quadTo(28f,66f,28f,61f)}
                mark {moveTo(64f,54f);cubicTo(65f,43f,76f,34f,85f,45f);cubicTo(90f,50f,85f,54f,81f,50f);quadTo(75f,44f,69f,55f);quadTo(64f,59f,64f,54f)}
                mark {moveTo(43f,72f);cubicTo(43f,60f,53f,75f,74f,62f);cubicTo(90f,53f,82f,90f,65f,91f);cubicTo(54f,92f,44f,82f,43f,72f)}
            }
            "content"->{
                mark(0xffb96f68){
                    moveTo(96f,36f);cubicTo(80f,20f,95f,12f,99f,22f)
                    cubicTo(111f,12f,114f,29f,96f,36f)
                }
                mark {moveTo(30f,62f);quadTo(31f,60f,47f,57f);cubicTo(57f,56f,47f,69f,33f,68f);quadTo(27f,67f,30f,62f)}
                mark {moveTo(71f,57f);cubicTo(75f,52f,97f,55f,91f,61f);cubicTo(87f,66f,67f,64f,71f,57f)}
                mark(width=5f){moveTo(54f,78f);quadTo(67f,83f,76f,69f)}
            }
            "hopeful"->{
                mark(0xff597fa9,5f){moveTo(88f,25f);lineTo(93f,15f);moveTo(95f,31f);lineTo(105f,24f)}
                mark(width=4.6f){moveTo(29f,54f);quadTo(34f,45f,43f,43f);moveTo(64f,37f);quadTo(71f,34f,78f,37f)}
                mark {moveTo(33f,70f);cubicTo(36f,56f,52f,48f,56f,61f);cubicTo(60f,75f,42f,76f,42f,65f);quadTo(32f,79f,33f,70f)}
                mark {moveTo(68f,59f);cubicTo(70f,45f,85f,39f,89f,52f);cubicTo(93f,64f,79f,69f,75f,57f);quadTo(68f,68f,68f,59f)}
                mark {moveTo(58f,80f);quadTo(57f,76f,64f,75f);quadTo(71f,73f,75f,71f);cubicTo(85f,71f,72f,105f,58f,80f)}
            }
            "tired"->{
                mark(width=5.3f){moveTo(30f,66f);quadTo(40f,66f,51f,60f);moveTo(69f,59f);quadTo(80f,66f,90f,64f)}
                dot(43f,65f,6f,6f);dot(78f,64f,6f,6f);dot(61f,80f,7.5f,8f)
                mark(0xff907e70){
                    moveTo(87f,85f);cubicTo(88f,78f,98f,76f,100f,84f)
                    cubicTo(108f,85f,106f,96f,100f,96f);cubicTo(98f,102f,88f,102f,86f,95f)
                    quadTo(78f,92f,79f,90f);quadTo(80f,89f,85f,90f);quadTo(72f,82f,87f,85f)
                }
            }
            "irritated"->{
                mark(0xffae5941,4.6f){
                    moveTo(14f,37f);quadTo(23f,37f,20f,28f);moveTo(27f,26f);quadTo(27f,35f,35f,33f)
                    moveTo(16f,44f);quadTo(24f,41f,25f,50f);moveTo(32f,47f);quadTo(29f,39f,38f,39f)
                }
                mark {moveTo(39f,43f);quadTo(41f,40f,45f,43f);lineTo(56f,52f);quadTo(59f,58f,42f,50f);quadTo(36f,48f,39f,43f)}
                mark(width=5f){moveTo(30f,67f);lineTo(51f,66f);moveTo(70f,60f);quadTo(82f,60f,92f,56f)}
                dot(46f,69f,6f,5.7f);dot(86f,61f,5.7f,6f)
                mark(width=4.5f){moveTo(63f,85f);quadTo(68f,78f,76f,80f);moveTo(78f,76f);quadTo(74f,81f,78f,85f)}
            }
            "anxious"->{
                mark(0xff93749b,4.5f){
                    moveTo(94f,26f);cubicTo(105f,25f,96f,34f,105f,33f);quadTo(108f,33f,110f,39f)
                    moveTo(104f,43f);quadTo(112f,45f,108f,49f);lineTo(112f,53f)
                }
                mark(width=4.8f){moveTo(33f,52f);quadTo(45f,48f,48f,39f);moveTo(66f,37f);quadTo(70f,42f,81f,43f)}
                mark(width=4.6f){moveTo(32f,68f);cubicTo(35f,60f,52f,57f,52f,68f);moveTo(68f,63f);cubicTo(71f,54f,87f,54f,87f,64f)}
                dot(49f,67f,5.7f,7f);dot(84f,63f,5.5f,7f)
                mark(width=4.6f){moveTo(47f,90f);quadTo(52f,80f,56f,86f);quadTo(59f,89f,62f,84f);quadTo(64f,81f,67f,85f);quadTo(69f,87f,72f,83f);quadTo(74f,80f,77f,85f)}
            }
            "low"->{
                mark(width=4.5f){moveTo(26f,72f);quadTo(37f,71f,47f,64f);moveTo(65f,64f);quadTo(75f,71f,85f,71f)}
                dot(37f,72f,5.7f,5.5f);dot(74f,72f,5.8f,5.5f)
                mark(width=4.5f){moveTo(54f,87f);quadTo(60f,80f,66f,87f)}
                mark(0xff60728b){moveTo(86f,77f);cubicTo(106f,97f,68f,97f,86f,77f)}
            }
        }
        restore()
    }
}
