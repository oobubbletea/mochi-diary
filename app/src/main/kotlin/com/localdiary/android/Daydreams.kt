package com.localdiary.android

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform

private val cream = Color(0xFFFFFBEE)
private val honey = Color(0xFFE9A450)
private val orange = Color(0xFFF3AE58)
private val pool = Color(0xFF78AABD)

private fun DrawScope.shape(color:Color, path:Path.()->Unit) =
    drawPath(Path().apply(path),color)

private fun DrawScope.dash(color:Color, x1:Float,y1:Float,x2:Float,y2:Float,width:Float) =
    drawLine(color,Offset(x1,y1),Offset(x2,y2),width,StrokeCap.Round)

// Draw the same toast at both depths of the dream.
private fun DrawScope.toast() {
    shape(Color(0xFFD99356)) {
        moveTo(-7f,0f)
        cubicTo(-13f,-6f,-4f,-9f,1f,-8f)
        cubicTo(8f,-8f,12f,-3f,7f,0f)
        lineTo(7f,5f);quadraticTo(7f,7f,5f,7f)
        lineTo(-5f,7f);quadraticTo(-7f,7f,-7f,5f)
        close()
    }
    shape(Color(0xFFFFDF9E)) {
        moveTo(-5f,-1f)
        cubicTo(-11f,-6f,8f,-8f,6f,-2f)
        quadraticTo(4f,-1f,5f,4.5f)
        lineTo(-5f,4.5f);close()
    }
}

// Coordinates are local to the thought, with the two bubbles on its lower left.
internal fun DrawScope.drawDaydream(thought:AvatarThought) {
    drawCircle(cream,1.2f,Offset(-15f,6f))
    drawCircle(cream,1.9f,Offset(-11f,3f))
    when(thought) {
        AvatarThought.BREAD -> toast()
        AvatarThought.DRUMSTICK -> {
            dash(cream,-6f,1.5f,-9f,6f,3.6f)
            drawCircle(cream,2.1f,Offset(-10.3f,5.7f))
            drawCircle(cream,2.1f,Offset(-7.6f,7.5f))
            shape(Color(0xFFCA7943)) {
                moveTo(-7.8f,1f)
                cubicTo(-4f,-3f,-4f,-9f,3f,-9f)
                cubicTo(13f,-9f,13f,4f,4f,4.5f)
                cubicTo(-1f,4.5f,-5f,7f,-7.8f,1f)
            }
            shape(honey) {
                moveTo(-6.5f,1f)
                cubicTo(-2f,-3f,-3f,-9f,4f,-8.8f)
                cubicTo(11f,-8.6f,10f,1f,3f,1f)
                quadraticTo(-2f,1f,-6.5f,1f)
            }
            dash(cream,1f,-5f,3.5f,-6f,1.6f)
        }
        AvatarThought.BOBA -> {
            dash(avatarInk,1f,-3f,4f,-10f,2.1f)
            shape(Color(0xFFDCAD76)) {
                moveTo(-7f,-5f);lineTo(7f,-5f);lineTo(5.5f,7f)
                quadraticTo(0f,9f,-5.5f,7f);close()
            }
            dash(cream,-7f,-5f,7f,-5f,3.1f)
            drawCircle(avatarInk,1.6f,Offset(-3f,4f))
            drawCircle(avatarInk,1.55f,Offset(.5f,5.6f))
            drawCircle(avatarInk,1.65f,Offset(3.2f,2.7f))
        }
        AvatarThought.MELON -> {
            shape(Color(0xFF729C78)) {
                moveTo(-10f,-4.8f);lineTo(11f,-4.8f)
                cubicTo(10f,12f,-8f,12f,-10f,-4.8f)
            }
            shape(Color(0xFFFFE1B9)) {
                moveTo(-9.6f,-5f);lineTo(10.5f,-5f)
                cubicTo(9f,8f,-8f,8f,-9.6f,-5f)
            }
            shape(Color(0xFFE98076)) {
                moveTo(-9f,-5.3f);lineTo(10f,-5.3f)
                cubicTo(7f,6f,-6f,6f,-9f,-5.3f)
            }
            for(i in -1..1) drawCircle(avatarInk,.9f,Offset(.5f+4f*i,if(i==0)0f else -2.5f))
        }
        AvatarThought.SUNNY_EGG -> {
            shape(cream) {
                moveTo(-9f,0f)
                cubicTo(-10f,-7f,-2f,-5f,0f,-7f)
                cubicTo(6f,-11f,13f,-3f,9f,2f)
                cubicTo(8f,6f,4f,5f,1f,7f)
                cubicTo(-4f,10f,-10f,6f,-9f,0f)
            }
            drawCircle(Color(0xFFF5B33D),4.8f,Offset(.6f,-.3f))
            drawCircle(cream,1.1f,Offset(-1f,-2f))
        }
        AvatarThought.KITTEN -> {
            shape(orange) {
                moveTo(-9f,-1f)
                quadraticTo(-10f,-13f,-4f,-6f)
                quadraticTo(0f,-7f,4f,-6f)
                quadraticTo(11f,-13f,9f,-1f)
                cubicTo(12f,10f,-12f,10f,-9f,-1f)
            }
            for(x in listOf(-4.6f,4.6f)) drawCircle(avatarInk,1.2f,Offset(x,0f))
            drawOval(cream,Offset(-3.6f,1f),Size(7.2f,4.6f))
            drawCircle(avatarInk,.95f,Offset(0f,2f))
        }
        AvatarThought.SAILING -> {
            shape(cream) {
                moveTo(-1f,-9f);lineTo(-1f,1f);lineTo(-8.8f,1f)
                quadraticTo(-6f,-5f,-1f,-9f)
            }
            shape(Color(0xFFE4896B)) {
                moveTo(1f,-7f);lineTo(8f,1f);lineTo(1f,1f);close()
            }
            shape(Color(0xFF936A50)) {
                moveTo(-9f,2f);lineTo(10f,2f);lineTo(5f,7f);lineTo(-5f,7f);close()
            }
            shape(pool) {
                moveTo(-12f,6.5f);quadraticTo(-9f,8f,-5f,5.5f)
                quadraticTo(0f,8f,4f,5f);quadraticTo(9f,7f,12f,5f)
                cubicTo(11f,10f,-10f,11f,-12f,6.5f)
            }
        }
        AvatarThought.SAUCER -> {
            shape(Color(0xFFFFE6A1)) {
                moveTo(-3f,0f);lineTo(3f,0f);lineTo(7f,9f)
                quadraticTo(1f,11f,-6f,9f);close()
            }
            drawCircle(Color(0xFF80B6C6),6.6f,Offset(0f,-3f))
            drawCircle(cream,1.45f,Offset(-2.2f,-6.6f))
            drawOval(Color(0xFF757B9B),Offset(-10.5f,-4f),Size(21f,7f))
            for(i in -1..1) drawCircle(cream,1.2f,Offset(i*5.6f,-.5f))
        }
        AvatarThought.NESTED_DREAM -> {
            shape(cream) {
                moveTo(-9f,3f)
                cubicTo(-9f,-8f,8f,-8f,8f,3f)
                cubicTo(8f,11f,-9f,11f,-9f,3f)
            }
            for(x in listOf(-4f,3f)) dash(avatarInk,x-1.3f,2f,x+1.3f,2f,1.6f)
            drawCircle(avatarInk,.85f,Offset(-.5f,4f))
            drawCircle(cream,1.15f,Offset(3.6f,-5.4f))
            withTransform({translate(10f,-8f);rotate(23f,Offset.Zero);scale(.52f,.52f,Offset.Zero)}) {
                toast()
            }
        }
        AvatarThought.DUCK -> {
            val gold=Color(0xFFF5C253)
            shape(gold) {
                moveTo(-10f,-1f)
                quadraticTo(-6f,2f,2f,-1f)
                cubicTo(11f,-3f,10f,8f,1f,8f)
                cubicTo(-6f,8f,-10f,5f,-10f,-1f)
            }
            drawCircle(gold,5.7f,Offset(3f,-3f))
            drawOval(Color(0xFFDE8144),Offset(7f,-3f),Size(5f,3f))
            drawCircle(avatarInk,1.15f,Offset(5f,-4f))
            shape(honey){moveTo(-6f,2f);cubicTo(4f,-1f,1f,9f,-6f,2f)}
        }
        AvatarThought.DINO -> {
            val sage=Color(0xFF82AE89)
            for(i in 0..2) drawCircle(Color(0xFF558573),2.25f,Offset(-5f+i*2f,-2f-i*3f))
            shape(sage) {
                moveTo(-11f,1f)
                cubicTo(-1f,5f,-7f,-9f,3f,-9f)
                cubicTo(11f,-9f,14f,-1f,5f,-1f)
                cubicTo(3f,-1f,6f,6f,0f,6f)
                quadraticTo(-8f,7f,-11f,1f)
            }
            for(x in listOf(-4f,2f)) dash(sage,x,4f,x,7f,3.4f)
            drawCircle(avatarInk,1.1f,Offset(4f,-5.6f))
            drawCircle(cream,1.25f,Offset(-2f,1.5f))
        }
        AvatarThought.SNAIL -> {
            val sand=Color(0xFFE7B66E)
            for(x in listOf(5f,10f)) {
                dash(sand,7f,1f,x,-5.5f,1.55f)
                drawCircle(avatarInk,1.35f,Offset(x,-5.5f))
            }
            shape(sand) {
                moveTo(-10f,6f);quadraticTo(2f,4f,5f,-1f)
                cubicTo(10f,-4f,13f,3f,8f,6f)
                quadraticTo(1f,9f,-10f,6f)
            }
            drawCircle(Color(0xFFBC8161),6.4f,Offset(-3f,-1f))
            comicMark(Color(0xFFF6CF9F),1.6f){
                moveTo(-4f,3f);cubicTo(-10f,-1f,-4f,-8f,0f,-3f)
                cubicTo(3f,1f,-4f,4f,-3f,-1f)
            }
        }
        AvatarThought.JELLY -> {
            val lilac=Color(0xFF9A91C2)
            for(i in -1..1) {
                val x=i*5f
                comicMark(lilac,2.1f){
                    moveTo(x,0f);cubicTo(x+3f,4f,x-3f,5f,x,if(i==0)9f else 7f)
                }
            }
            shape(Color(0xFFB6ADE2)) {
                moveTo(-9f,0f);cubicTo(-9f,-12f,9f,-12f,9f,0f)
                quadraticTo(8f,5f,3f,2f);quadraticTo(0f,5f,-3f,2f)
                quadraticTo(-8f,5f,-9f,0f)
            }
            for(x in listOf(-3.6f,3.6f)) drawCircle(avatarInk,1.05f,Offset(x,-1.6f))
            dash(cream,-4f,-5f,-2.5f,-6f,1.5f)
        }
        AvatarThought.PUPPY -> {
            val cocoa=Color(0xFFAC7556)
            drawOval(Color(0xFFF4D29E),Offset(-8f,-7.4f),Size(16f,15f))
            for(s in listOf(-1f,1f)) {
                shape(cocoa) {
                    moveTo(s*3f,-6.5f);cubicTo(s*11f,-11f,s*14f,4f,s*9f,4.5f)
                    cubicTo(s*6f,5f,s*8f,-3f,s*3f,-6.5f)
                }
                drawCircle(avatarInk,1.15f,Offset(3.6f*s,-1.3f))
            }
            drawOval(cream,Offset(-4f,.1f),Size(8f,6f))
            drawOval(avatarInk,Offset(-1.7f,.6f),Size(3.4f,2.4f))
        }
        AvatarThought.BUNNY -> {
            for(x in listOf(-4f,4f)) {
                dash(cream,x*.7f,-1f,x,-8.3f,4.8f)
                dash(Color(0xFFE8A497),x*.8f,-4f,x,-8f,1.9f)
            }
            drawOval(cream,Offset(-8f,-4f),Size(16f,12f))
            for(x in listOf(-3.8f,3.8f)) drawCircle(avatarInk,1.05f,Offset(x,1.3f))
            drawCircle(Color(0xFFCF807E),1.15f,Offset(0f,3f))
        }
        AvatarThought.PENGUIN -> {
            val slate=Color(0xFF5E7387)
            for(s in listOf(-1f,1f)) {
                dash(honey,3f*s,7f,5f*s,7f,2.6f)
                dash(slate,6f*s,0f,9f*s,3f,3.4f)
            }
            drawOval(slate,Offset(-7.7f,-9f),Size(15.4f,17f))
            drawOval(cream,Offset(-5.4f,-1f),Size(10.8f,8f))
            for(x in listOf(-3.4f,3.4f)) drawCircle(cream,1f,Offset(x,-4f))
            drawOval(orange,Offset(-2f,-3f),Size(4f,2.7f))
        }
        AvatarThought.CAPY -> {
            val chestnut=Color(0xFF977059)
            for(x in listOf(-5f,4f)) drawCircle(chestnut,2.4f,Offset(x,-6f))
            shape(Color(0xFFCA9866)) {
                moveTo(-10f,5f);cubicTo(-10f,-9f,3f,-11f,7f,-2f)
                cubicTo(15f,9f,0f,9f,-10f,5f)
            }
            drawOval(chestnut,Offset(1f,-2.5f),Size(10f,9f))
            dash(avatarInk,-6f,-1f,-3f,-.7f,1.7f)
            drawCircle(avatarInk,1.15f,Offset(7.6f,0f))
            dash(avatarInk,5f,3.3f,7f,3.3f,1.2f)
        }
        AvatarThought.SOCK -> {
            shape(pool) {
                moveTo(-2f,-9f);lineTo(7f,-9f);lineTo(7f,3f)
                quadraticTo(7f,6f,-3f,9f)
                cubicTo(-9f,11f,-12f,4f,-7f,2f)
                lineTo(-2f,0f);close()
            }
            dash(cream,-1.2f,-8f,6.4f,-8f,3.3f)
            dash(cream,-1.5f,-4.3f,6.4f,-4.3f,1.5f)
            shape(cream){moveTo(-7f,2f);quadraticTo(-3f,4f,-4f,9.3f);cubicTo(-9f,11f,-12f,4f,-7f,2f)}
        }
        AvatarThought.CONE -> {
            val tangerine=Color(0xFFE98953)
            shape(tangerine) {
                moveTo(-7.5f,6f);lineTo(-1.8f,-8f)
                quadraticTo(0f,-11f,1.8f,-8f);lineTo(7.5f,6f);close()
            }
            shape(cream){moveTo(-3.5f,-4f);lineTo(3.5f,-4f);lineTo(5f,0f);lineTo(-5f,0f);close()}
            dash(Color(0xFFC26741),-8.2f,6f,8.2f,6f,3.2f)
        }
        AvatarThought.WASHER -> {
            drawRoundRect(cream,Offset(-8f,-9f),Size(16f,18f),CornerRadius(2.8f))
            dash(pool,-5f,-6.5f,-2f,-6.5f,1.7f)
            drawCircle(orange,1.1f,Offset(5f,-6.5f))
            drawCircle(Color(0xFF62778F),5.9f,Offset(0f,1.8f))
            drawCircle(Color(0xFFABD4E3),4.2f,Offset(0f,1.8f))
            shape(pool) {
                moveTo(-4.2f,1f);cubicTo(-1f,4f,2f,-1f,4.2f,1f)
                cubicTo(4.5f,7.5f,-4.5f,7.8f,-4.2f,1f)
            }
        }
        AvatarThought.FAN -> {
            dash(avatarInk,0f,0f,0f,8f,2.5f)
            dash(pool,-4f,8f,4f,8f,2.8f)
            drawCircle(cream,8.4f,Offset(0f,-2f))
            repeat(3) { blade ->
                withTransform({rotate(120f*blade,Offset(0f,-2f))}) {
                    shape(pool) {
                        moveTo(0f,-2f);cubicTo(-9f,-7f,5f,-12f,2.5f,-5.5f)
                        quadraticTo(1f,-4f,0f,-2f)
                    }
                }
            }
            drawCircle(honey,1.7f,Offset(0f,-2f))
        }
        AvatarThought.GAMEPAD -> {
            val slate=Color(0xFF626889)
            shape(slate) {
                moveTo(-11f,3f);quadraticTo(-10f,-8f,-4f,-6f)
                quadraticTo(0f,-5f,4f,-6f)
                cubicTo(12f,-9f,14f,13f,7f,6f)
                quadraticTo(0f,-1f,-7f,6f);quadraticTo(-12f,10f,-11f,3f)
            }
            dash(cream,-7f,-1f,-2f,-1f,1.8f);dash(cream,-4.5f,-3.5f,-4.5f,1.5f,1.8f)
            drawCircle(orange,1.5f,Offset(4f,.5f))
            drawCircle(Color(0xFFEF9891),1.5f,Offset(7f,-2f))
        }
        AvatarThought.MUSIC -> {
            comicMark(avatarInk,2.7f){moveTo(-8f,2f);cubicTo(-9f,-12f,9f,-12f,8f,2f)}
            for(s in listOf(-1f,1f)) {
                dash(Color(0xFF786F96),s*7.6f,0f,s*7.4f,5f,5f)
                dash(Color(0xFFB9ADDF),s*5.5f,.2f,s*5.3f,5f,3f)
            }
            dash(cream,1f,-3f,1f,2f,1.6f)
            drawOval(cream,Offset(-2.6f,.8f),Size(4.4f,3.4f))
        }
        AvatarThought.CAMERA -> {
            drawRoundRect(cream,Offset(-7f,0f),Size(14f,9f),CornerRadius(1.1f))
            drawRect(Color(0xFF91BBA6),Offset(-5.5f,2f),Size(11f,4.5f))
            drawRoundRect(Color(0xFFD78374),Offset(-10f,-7.5f),Size(20f,12.3f),CornerRadius(2.5f))
            drawCircle(cream,4.8f,Offset(0f,-1.3f))
            drawCircle(avatarInk,3.3f,Offset(0f,-1.3f))
            drawCircle(cream,1f,Offset(1f,-2.4f))
            dash(cream,5.3f,-5f,7.4f,-5f,1.7f)
        }
        AvatarThought.PAINT -> {
            shape(Color(0xFFF4D39A)) {
                moveTo(-10f,0f);cubicTo(-9f,-10f,11f,-12f,10f,-2f)
                cubicTo(10f,2f,4f,0f,4f,3f)
                cubicTo(4f,11f,-11f,9f,-10f,0f)
            }
            drawCircle(Color(0xFFD97768),2.1f,Offset(-5f,-2f))
            drawCircle(pool,2.1f,Offset(.5f,-5f))
            drawCircle(Color(0xFF7E9D70),2.1f,Offset(6f,-3.8f))
            drawCircle(Color(0xFFA48ABD),2.1f,Offset(-3f,3.4f))
            dash(avatarInk,4f,5f,10f,-1f,1.8f)
            dash(cream,4f,5f,2f,7f,2.8f)
        }
        AvatarThought.CASH -> {
            for(s in listOf(-1f,1f)) shape(cream) {
                moveTo(6f*s,-2f);cubicTo(13f*s,-11f,16f*s,-6f,11f*s,-3f)
                quadraticTo(15f*s,-1f,7f*s,2f)
            }
            drawRoundRect(Color(0xFF679782),Offset(-8f,-3.6f),Size(16f,10.6f),CornerRadius(1.6f))
            drawRoundRect(Color(0xFFAAD2AF),Offset(-6.6f,-2.3f),Size(13.2f,8f),CornerRadius(1.1f))
            drawCircle(Color(0xFF57876F),3.1f,Offset(0f,1.6f))
            dash(cream,0f,.4f,0f,2.8f,1.4f)
        }
        AvatarThought.PILLOW -> {
            shape(Color(0xFF95A9C1)) {
                moveTo(-10f,-5f);cubicTo(-9f,-8f,1f,-5f,7f,-6f)
                cubicTo(11f,-7f,8f,-1f,9f,3f);quadraticTo(12f,9f,6f,8f)
                quadraticTo(-2f,7f,-8f,8f);cubicTo(-12f,7f,-7f,1f,-10f,-5f)
            }
            shape(cream) {
                moveTo(-8f,-4f);quadraticTo(0f,-6f,7f,-4f)
                quadraticTo(6f,0f,8f,5f);quadraticTo(-1f,4f,-8f,6f)
                quadraticTo(-6f,1f,-8f,-4f)
            }
            comicMark(Color(0xFF697FA0),1.8f){moveTo(3f,-9f);lineTo(9f,-9f);lineTo(4f,-3f);lineTo(10f,-3f)}
        }
        AvatarThought.FLASK -> {
            shape(cream) {
                moveTo(-3f,-8f);lineTo(3f,-8f);lineTo(3f,-3f);lineTo(9f,6f)
                quadraticTo(10f,9f,6f,9f);lineTo(-6f,9f)
                quadraticTo(-10f,9f,-9f,6f);lineTo(-3f,-3f);close()
            }
            dash(pool,-3.8f,-8f,3.8f,-8f,2.4f)
            shape(Color(0xFF66B8A1)) {
                moveTo(-4f,1f);quadraticTo(-2f,3f,4f,1f)
                lineTo(7f,7f);lineTo(-7f,7f);close()
            }
            drawCircle(cream,1.2f,Offset(2f,5f))
            drawCircle(pool,1.4f,Offset(-.5f,-1f))
            drawCircle(pool,1.2f,Offset(6f,-5f))
        }
        AvatarThought.ISLAND -> {
            drawCircle(orange,3.5f,Offset(7f,-3f))
            comicMark(Color(0xFFA17253),2.3f){moveTo(1f,6f);quadraticTo(1f,-1f,-3f,-5f)}
            shape(Color(0xFF639078)) {
                moveTo(-3f,-6f);quadraticTo(0f,-11f,5f,-7f);lineTo(0f,-6f)
                quadraticTo(4f,-5f,3f,-1f);lineTo(-3f,-5f)
                quadraticTo(-3f,-1f,-8f,0f);lineTo(-5f,-5f)
                quadraticTo(-9f,-6f,-11f,-3f);quadraticTo(-10f,-9f,-3f,-6f)
            }
            drawOval(Color(0xFFE9BA76),Offset(-8f,3f),Size(17f,6f))
            dash(pool,-9f,8f,10f,8f,2.2f)
        }
        AvatarThought.PLANET -> {
            val orbit=Color(0xFF897EA9)
            comicMark(orbit,2.1f){moveTo(-11f,1f);cubicTo(-13f,-5f,11f,-6f,12f,-1f)}
            drawCircle(Color(0xFFB6AAE0),7.8f,Offset.Zero)
            comicMark(cream,2.1f){moveTo(-11f,1f);cubicTo(-8f,6f,13f,3f,12f,-1f)}
            drawCircle(cream,1.4f,Offset(-2f,-4f))
            comicFleck(10f,-6f,2.5f)
        }
        AvatarThought.ROCKET -> {
            val coral=Color(0xFFE47F6F)
            shape(orange){moveTo(-2.7f,4f);quadraticTo(-2f,10f,0f,11f);quadraticTo(3f,8f,3f,4f)}
            shape(coral){moveTo(-8f,7f);quadraticTo(-6f,-7f,4f,-1f);quadraticTo(8f,0f,8f,7f);quadraticTo(0f,3f,-8f,7f)}
            shape(cream){moveTo(-4f,5f);quadraticTo(-7f,-5f,0f,-11f);quadraticTo(7f,-5f,4f,5f);close()}
            shape(coral){moveTo(-3.6f,-6f);quadraticTo(-2f,-10f,0f,-11f);quadraticTo(2f,-10f,3.6f,-6f);close()}
            drawCircle(pool,2.65f,Offset(0f,-1f))
        }
        AvatarThought.RAIN -> {
            for(i in -1..1) dash(Color(0xFF638FB7),i*5f,4f,i*5f-1.3f,if(i==0)8.5f else 7f,2.1f)
            shape(cream) {
                moveTo(-7f,1.5f);cubicTo(-12f,1.5f,-12f,-6f,-6f,-5f)
                cubicTo(-5f,-11f,5f,-11f,6f,-5f)
                cubicTo(12f,-6f,12f,1.5f,7f,1.5f);close()
            }
        }
        AvatarThought.PAPER_PLANE -> {
            shape(Color(0xFF7E9EBC)){moveTo(-11f,-1f);lineTo(11f,-8f);lineTo(-3f,8f);lineTo(-4f,2f);close()}
            shape(cream){moveTo(-12f,-1f);lineTo(11f,-8f);lineTo(-4f,2f);close()}
            shape(Color(0xFFE7F3FE)){moveTo(-2f,3f);lineTo(11f,-8f);lineTo(4f,8f);close()}
        }
        AvatarThought.AUTO, AvatarThought.NONE, AvatarThought.FISH, AvatarThought.BATTERY,
        AvatarThought.STARS, AvatarThought.KNOT, AvatarThought.SPIRIT -> Unit
    }
}
