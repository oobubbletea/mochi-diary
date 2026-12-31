package com.localdiary.android

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp

// Same 100-unit canvas and face anchors as MochiAvatar.
internal fun DrawScope.drawEverydayAction(look: AvatarLook) {
    val pawColor = lerp(look.tint.color, avatarInk, .23f)
    val cream = Color(0xfffff3d9)
    val sage = Color(0xff779888)
    val blue = Color(0xff859eaf)
    val dark = Color(0xff525b64)
    val clay = Color(0xffcf8172)
    val gold = Color(0xffe8b266)
    fun stroke(x:Float,y:Float,u:Float,v:Float,w:Float,c:Color) =
        drawLine(c,Offset(x,y),Offset(u,v),w,StrokeCap.Round)
    fun dot(x:Float,y:Float,r:Float,c:Color) = drawCircle(c,r,Offset(x,y))
    fun rect(x:Float,y:Float,w:Float,h:Float,r:Float,c:Color) =
        drawRoundRect(c,Offset(x,y),Size(w,h),CornerRadius(r))
    fun paw(x:Float,y:Float,a:Float) = rotate(a,Offset(x,y)) {
        inkPath(pawColor) {
            moveTo(x-7f,y+1f)
            cubicTo(x-8f,y-5f,x+2f,y-6.5f,x+6f,y-3f)
            cubicTo(x+12f,y+4f,x-6f,y+7f,x-7f,y+1f)
        }
    }
    when(look.trim) {
        AvatarTrim.PHONE -> {
            inkPath(dark) {
                moveTo(58f,87f);lineTo(65f,57f);quadraticTo(66f,53f,71f,53f)
                lineTo(88f,52f);quadraticTo(94f,52f,92f,59f);lineTo(85f,87f)
                quadraticTo(84f,92f,79f,92f);lineTo(62f,92f);quadraticTo(57f,92f,58f,87f)
            }
            dot(86f,58f,2.5f,Color(0xff30373e))
            paw(60f,78f,-29f);paw(89f,73f,54f)
        }
        AvatarTrim.NOVEL -> {
            inkPath(cream) {
                moveTo(24f,63f);quadraticTo(39f,59f,52f,68f);quadraticTo(64f,59f,80f,62f)
                lineTo(78f,81f);lineTo(53f,90f);lineTo(26f,81f)
            }
            inkPath(Color(0xff68897f)) {
                moveTo(20f,64f);lineTo(52f,70f);lineTo(84f,63f);lineTo(80f,86f)
                lineTo(52f,93f);lineTo(24f,87f)
            }
            inkPath(sage) { moveTo(52f,70f);lineTo(84f,63f);lineTo(80f,86f);lineTo(52f,93f) }
            stroke(44f,65f,43f,74f,3.5f,gold)
            stroke(60f,74f,73f,71f,2.4f,cream)
            paw(24f,79f,29f);paw(79f,79f,-29f)
        }
        AvatarTrim.SIP -> {
            stroke(54f,57f,65f,62f,3.3f,sage);stroke(65f,62f,71f,72f,3.3f,sage)
            inkPath(Color(0xffc69b72)) {
                moveTo(55f,68f);lineTo(88f,68f);lineTo(84f,90f)
                quadraticTo(83f,94f,79f,94f);lineTo(64f,94f);quadraticTo(60f,94f,60f,90f)
            }
            rect(54f,66f,35f,5f,2f,cream)
            for(i in 0..2) dot(66f+6f*i,87f+i%2*2,2.5f,Color(0xff715046))
            paw(58f,79f,-32f);paw(86f,78f,48f)
        }
        AvatarTrim.NOODLES -> {
            stroke(55f,66f,84f,48f,2.8f,avatarInk);stroke(56f,68f,87f,57f,2.8f,avatarInk)
            paw(79f,58f,57f)
            drawOval(gold,Offset(26f,69f),Size(47f,10f))
            for(i in 0..2)inkPath(cream,2.5f) {
                moveTo(46f+i*3,59f);cubicTo(48f+i*4,66f,41f+i*5,68f,48f+i*4,74f)
            }
            dot(36f,71f,4f,sage)
            inkPath(blue){moveTo(22f,73f);lineTo(76f,73f);quadraticTo(72f,94f,49f,94f);quadraticTo(28f,94f,22f,73f)}
            stroke(27f,78f,71f,78f,2f,cream)
            paw(27f,80f,38f)
        }
        AvatarTrim.SNAP -> rotate(-7f,Offset(66f,68f)){
            rect(42f,55f,44f,28f,6f,dark)
            rect(58f,51f,16f,7f,2f,dark)
            rect(43f,57f,42f,7f,2f,blue)
            dot(66f,70f,13f,cream);dot(66f,70f,10f,dark);dot(69f,67f,3f,blue)
            dot(50f,60f,2f,gold)
            paw(44f,67f,-64f);paw(84f,74f,-36f)
        }
        AvatarTrim.EASEL -> {
            // The painting faces the artist. Only the wooden stretcher faces out.
            stroke(72f,70f,64f,93f,4f,Color(0xff967355));stroke(78f,71f,84f,91f,4f,Color(0xff967355))
            inkPath(Color(0xffd5ac82)) { moveTo(68f,52f);lineTo(95f,46f);lineTo(90f,78f);lineTo(61f,85f) }
            inkPath(cream) { moveTo(71f,55f);lineTo(91f,51f);lineTo(87f,75f);lineTo(66f,80f) }
            stroke(64f,72f,91f,64f,4f,Color(0xffd5ac82))
            stroke(38f,83f,59f,60f,3.5f,Color(0xff967355))
            inkPath(clay){moveTo(54f,63f);quadraticTo(51f,55f,63f,52f);quadraticTo(65f,65f,54f,63f)}
            paw(45f,75f,-13f)
        }
        AvatarTrim.GUITAR -> rotate(-24f,Offset(53f,76f)){
            stroke(49f,77f,89f,77f,7f,Color(0xff906649));rect(84f,71f,13f,12f,3f,gold)
            inkPath(Color(0xffd89960)){
                moveTo(37f,64f);cubicTo(4f,43f,2f,105f,35f,91f)
                cubicTo(43f,86f,53f,94f,56f,79f);cubicTo(57f,60f,46f,68f,37f,64f)
            }
            dot(41f,77f,7.5f,avatarInk);stroke(27f,77f,86f,77f,1.6f,cream)
            paw(25f,72f,61f);paw(72f,80f,72f)
        }
        AvatarTrim.FLOWERS -> {
            inkPath(Color(0xff9cac85)) {moveTo(47f,87f);quadraticTo(25f,84f,19f,60f);quadraticTo(43f,67f,47f,87f)}
            inkPath(sage){moveTo(50f,89f);quadraticTo(76f,83f,80f,55f);quadraticTo(55f,60f,50f,89f)}
            inkPath(cream){moveTo(27f,70f);lineTo(74f,70f);lineTo(55f,94f);lineTo(44f,94f)}
            fun bloom(x:Float,y:Float,c:Color){
                for(a in 0..4) rotate(a*72f,Offset(x,y)){dot(x,y-5f,5f,c)}
                dot(x,y,3.6f,gold)
            }
            bloom(34f,66f,Color(0xfff0baaa));bloom(62f,64f,clay);bloom(49f,72f,cream)
            paw(39f,84f,40f);paw(60f,84f,-40f)
        }
        AvatarTrim.HEART -> {
            inkPath(Color(0xffdc928d)){
                moveTo(50f,68f);cubicTo(33f,49f,11f,73f,50f,94f);cubicTo(89f,73f,67f,49f,50f,68f)
            }
            inkPath(Color(0xffffdbce),2.7f){moveTo(35f,71f);quadraticTo(36f,67f,41f,67f)}
            paw(32f,80f,43f);paw(68f,80f,-43f)
        }
        AvatarTrim.PILLOW -> {
            inkPath(Color(0xff9bafbe)){
                moveTo(13f,72f);cubicTo(18f,62f,34f,74f,53f,72f)
                cubicTo(78f,72f,93f,59f,89f,87f);cubicTo(87f,98f,79f,92f,60f,94f)
                cubicTo(36f,92f,8f,102f,13f,72f)
            }
            paw(30f,72f,-20f);paw(68f,74f,19f)
        }
        else -> Unit
    }
}
