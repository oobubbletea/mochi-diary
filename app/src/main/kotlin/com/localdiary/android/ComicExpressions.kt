package com.localdiary.android

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*

private val whites = Color(0xFFFFFBEE)
private val tongue = Color(0xFFE8978C)
private val sky = Color(0xFF86B9D2)
private val comicPaw = android.graphics.Path().apply {
    mochiPawContour()
    close()
}.asComposePath()

internal fun DrawScope.comicMark(c:Color,weight:Float=0f,draw:Path.()->Unit) {
    val p=Path().apply(draw)
    drawPath(p,c,style=if(weight==0f) Fill else Stroke(weight,cap=StrokeCap.Round,join=StrokeJoin.Round))
}

internal fun DrawScope.comicFleck(x:Float,y:Float,r:Float) {
    comicMark(Color(0xFFF3B64F)){
        moveTo(x,y-r);quadraticTo(x+1f,y-1f,x+r*.8f,y)
        quadraticTo(x+1f,y+1f,x,y+r);quadraticTo(x-1f,y+1f,x-r*.8f,y)
        quadraticTo(x-1f,y-1f,x,y-r);close()
    }
}

internal fun DrawScope.drawComicFace(look:AvatarLook, atRest:Boolean) {
    val ink=avatarInk
    val hasFrames=look.glasses!=AvatarGlasses.NONE
    val sunglasses=look.glasses==AvatarGlasses.SUN
    val mouthY=if(hasFrames) 59f else 55f

    // A sliver of white shows the direction of a glance. Keep the eyes inside custom frames.
    fun eye(cx:Float,cy:Float,rx:Float,ry:Float,angle:Float,dx:Float,dy:Float,r:Float) {
        if(sunglasses) return
        val x=if(!hasFrames) cx else if(cx<50f) 34f else 66f
        val y=if(hasFrames) 49f else cy
        val h=if(look.glasses==AvatarGlasses.SQUARE) minOf(ry,5f) else ry
        rotate(angle,Offset(x,y)) {
            val lid=Path().apply {
                moveTo(x-rx,y)
                cubicTo(x-rx*.95f,y-h*1.26f,x+rx*.72f,y-h*1.45f,x+rx,y)
                cubicTo(x+rx*.96f,y+h*1.2f,x-rx*.78f,y+h*1.46f,x-rx,y)
                close()
            }
            drawPath(lid,whites)
            clipPath(lid) { drawCircle(ink,r,Offset(x+dx,y+dy*h/ry)) }
        }
    }
    fun sleepyEye(x:Float, y:Float=49f, sag:Float=3f) {
        if(sunglasses) return
        val cy=if(hasFrames) 49f else y
        comicMark(ink,2.8f) {
            moveTo(x-5.6f,cy)
            quadraticTo(x,cy+sag,x+5.5f,cy-.4f)
        }
    }
    fun lens(x:Float,y:Float) {
        val glass=Path().apply {
            moveTo(x-12f,y-7f);quadraticTo(x-1f,y-8f,x+12f,y-7f)
            cubicTo(x+12f,y+4f,x+7f,y+9f,x-2f,y+8f)
            quadraticTo(x-12f,y+7f,x-12f,y-7f);close()
        }
        drawPath(glass,Color(0xFF494447))
        clipPath(glass) {
            comicMark(Color(0xFF70696B),3.4f){moveTo(x-11f,y+4f);lineTo(x+1f,y-8f)}
        }
    }
    when(look.face) {
        AvatarFace.HUSH -> {
            eye(33f,44f,7.3f,4.9f,15f,-4f,-.5f,5.6f)
            eye(66f,47f,6.7f,4.6f,5f,4.2f,-.5f,5f)
            comicMark(ink,2.5f){
                moveTo(42f,mouthY);cubicTo(44f,mouthY-3f,46f,mouthY+4f,51f,mouthY)
            }
            comicMark(sky,2.9f){moveTo(68f,58f);quadraticTo(67f,60f,68f,63f)}
            comicMark(ink,2f){moveTo(65f,35f);quadraticTo(70f,34f,73f,38f)}
        }
        AvatarFace.OVERLOAD -> {
            eye(35f,52f,7.8f,3.8f,-12f,-1.7f,-3.2f,6.1f)
            eye(68f,42f,5.1f,7.3f,-18f,2f,-3.1f,6.2f)
            drawOval(ink,Offset(51f,mouthY-2f),Size(7f,5f))
            comicMark(sky,2.7f){moveTo(55f,mouthY+1f);quadraticTo(60f,mouthY+2f,59f,mouthY+9f)}
            drawCircle(sky,1.9f,Offset(59f,mouthY+9f))
        }
        AvatarFace.SWAG -> {
            if(!hasFrames || sunglasses) {
                lens(36f,47f);lens(64f,47f)
                comicMark(Color(0xFF494447),3f){moveTo(24f,40f);lineTo(76f,40f)}
            } else {
                for(x in listOf(34f,66f)) eye(x,49f,6f,3.3f,3f,3f,0f,4f)
            }
            comicMark(ink,2.7f){moveTo(46f,60f);quadraticTo(53f,64f,58f,57f)}
            comicFleck(77f,36f,6f)
        }
        AvatarFace.BUFFER -> {
            eye(34f,46f,5.7f,5.9f,-14f,-1f,2.5f,2.1f)
            eye(66f,48f,5.8f,5.3f,-5f,2f,-2.4f,2.1f)
            comicMark(tongue) {
                moveTo(46f,59f);lineTo(54f,59f)
                cubicTo(56f,71f,45f,70f,46f,59f)
            }
            comicMark(ink,2.5f){moveTo(42f,58f);lineTo(57f,59f)}
            if(look.visibleThought==AvatarThought.NONE) for(i in 0..2) drawCircle(ink,1.5f+i*.22f,Offset(44f+i*6f,32f-i*1.5f))
        }
        AvatarFace.PEEK -> {
            eye(39f,47f,7f,5f,-6f,3.4f,-.5f,5.2f)
            eye(68f,43f,6.2f,5.6f,7f,3.1f,-.5f,5.4f)
            comicMark(ink,2.2f){moveTo(31f,36f);quadraticTo(34f,32f,40f,33f)}
            drawOval(tongue.copy(alpha=.68f),Offset(25f,57f),Size(10f,4f))
            comicMark(ink,2.4f){moveTo(49f,59f);quadraticTo(55f,63f,61f,60f)}
        }
        AvatarFace.PROP -> {
            eye(34f,46f,5.4f,6.7f,3f,1f,-3f,4.8f)
            if(!sunglasses) comicMark(ink,2.8f){moveTo(60f,48f);quadraticTo(67f,52f,72f,48f)}
            comicMark(ink,2.4f){moveTo(46f,60f);lineTo(54f,59f)}
            comicMark(sky,2.6f){moveTo(72f,34f);lineTo(75f,39f)}
        }
        AvatarFace.CACKLE -> {
            rotate(if(hasFrames)0f else -14f,Offset(50f,49f)) {
                if(!sunglasses) comicMark(ink,2.6f) {
                    val y=if(hasFrames)49f else 45f
                    moveTo(29f,y-4f);lineTo(39f,y);lineTo(29f,y+2f)
                }
                eye(67f,44f,6.4f,4.4f,12f,-1f,-2f,4.9f)
                scale(.73f,if(hasFrames).6f else .75f,Offset(50f,69f)) {
                    comicMark(ink){
                        moveTo(34f,54f);quadraticTo(54f,59f,69f,49f)
                        cubicTo(66f,71f,36f,80f,34f,54f)
                    }
                    comicMark(whites){moveTo(38f,56f);lineTo(47f,56f);lineTo(46f,62f);lineTo(39f,61f)}
                    comicMark(tongue){moveTo(43f,67f);quadraticTo(49f,60f,59f,63f);quadraticTo(51f,70f,43f,67f)}
                }
                comicMark(sky,3f){moveTo(26f,if(hasFrames)57f else 52f);lineTo(23f,if(hasFrames)61f else 56f)}
            }
        }
        AvatarFace.PANIC -> {
            eye(33f,44f,6f,6f,0f,1f,1f,2.1f)
            eye(66f,42f,5.5f,6.8f,-8f,-1f,-1f,2.1f)
            val y=if(hasFrames)57f else 51f
            drawOval(ink,Offset(43f,y),Size(14f,70f-y))
            drawOval(tongue,Offset(46f,63f),Size(8f,5f))
        }
        AvatarFace.WHAT -> {
            eye(32f,40f,6.6f,6f,6f,-2f,-2.5f,4.7f)
            eye(65f,51f,7.2f,3.5f,12f,-4f,1f,4.6f)
            comicMark(ink,2.2f){moveTo(29f,31f);quadraticTo(34f,27f,39f,31f)}
            drawOval(ink,Offset(43f,mouthY-2f),Size(5.6f,6.2f))
        }
        AvatarFace.FIXATED -> {
            eye(38f,46f,6.7f,5.2f,8f,4.1f,1f,4.6f)
            eye(62f,46f,6.7f,5.2f,-8f,-4.1f,1f,4.6f)
            if(!hasFrames || look.visibleThought==AvatarThought.NONE) comicFleck(50f,if(hasFrames)37f else 46f,4.9f)
            comicMark(ink,2.3f) {
                moveTo(46f,mouthY);quadraticTo(53f,mouthY-2f,50f,mouthY+2f)
                quadraticTo(54f,mouthY+6f,46f,mouthY+4f)
            }
        }
        AvatarFace.IGNORE -> {
            eye(32f,47f,7.1f,3.8f,-3f,2.8f,-2.6f,5.4f)
            eye(63f,43f,6.6f,4.4f,-8f,2.6f,-3.2f,5.1f)
            comicMark(ink,2.6f){moveTo(49f,mouthY+2f);quadraticTo(55f,mouthY+1f,57f,mouthY-1f)}
            comicMark(ink,1.9f){moveTo(58f,34f);lineTo(65f,32f)}
        }
        AvatarFace.FLOATING -> {
            if(!sunglasses) {
                comicMark(ink,2.9f){moveTo(29f,48f);quadraticTo(34f,50f,40f,48f)}
                comicMark(ink,2.9f){moveTo(60f,50f);quadraticTo(65f,52f,71f,50f)}
            }
            drawOval(ink,Offset(47f,mouthY-1f),Size(7f,5f))
        }
        AvatarFace.FISHBOWL -> {
            eye(34f,47f,6.5f,4.9f,8f,2.6f,-3.4f,4.6f)
            eye(65f,45f,6.1f,5.3f,-10f,-1.4f,-3.8f,4.6f)
            drawOval(ink,Offset(48f,mouthY),Size(5.6f,4.4f))
        }
        AvatarFace.DIZZY -> {
            // Two little stars revolve while the gaze tries to follow them.
            eye(33f,46f,6.5f,4.5f,-7f,-2.9f,-2.5f,4.7f)
            eye(65f,48f,6.3f,4.6f,9f,-2.6f,-2.5f,4.6f)
            comicMark(ink,2.3f) {
                moveTo(44f,mouthY+1f)
                cubicTo(47f,mouthY-2f,49f,mouthY+4f,53f,mouthY+1f)
            }
        }
        AvatarFace.BUBBLE -> {
            if(!sunglasses) comicMark(ink,2.9f) {
                moveTo(28f,49f);quadraticTo(33f,52f,39f,49f)
            }
            eye(65f,46f,6.7f,2.9f,-6f,-1f,-2.4f,5.6f)
            val y=mouthY+1f
            drawOval(ink,Offset(46f,y-2f),Size(6.4f,5.6f))
            comicMark(Color(0xFFACD7E7)) {
                moveTo(50f,y)
                cubicTo(57f,y+2f,62f,y-5f,67f,y+2f)
                cubicTo(75f,y+13f,57f,y+18f,56f,y+8f)
                quadraticTo(55f,y+3f,50f,y)
            }
            comicMark(whites,1.9f) {moveTo(61f,y+2f);quadraticTo(64f,y+1f,65f,y+4f)}
        }
        AvatarFace.LOW_POWER -> {
            sleepyEye(34f,51f,2f)
            sleepyEye(66f,49f,2f)
            comicMark(ink,2.5f){moveTo(46f,mouthY+3f);lineTo(52f,mouthY+2.5f)}
        }
        AvatarFace.BUTTERFLY_NOSE -> {
            val underGlasses=hasFrames && look.visibleThought!=AvatarThought.NONE
            val y=when {
                underGlasses -> 55f
                hasFrames -> 37f
                look.visibleThought!=AvatarThought.NONE -> 50f
                else -> 48f
            }
            val gaze=if(hasFrames && !underGlasses) -2.7f else 1.1f
            eye(33f,46f,6.4f,4.9f,0f,4f,gaze,4.4f)
            eye(67f,45f,6.2f,5.1f,0f,-4f,gaze,4.4f)
            drawOval(ink,Offset(47.8f,mouthY+1f),Size(4.4f,4.7f))
            // Both wings narrow to a single point where the butterfly lands.
            withTransform({translate(50f,y);rotate(-10f,Offset.Zero);if(underGlasses) scale(.62f,.62f,Offset.Zero)}) {
                comicMark(Color(0xFFE58F89)) {
                    moveTo(0f,0f)
                    cubicTo(-2f,-11f,-13f,-10f,-8f,-3f)
                    cubicTo(-13f,1f,-6f,5f,0f,0f)
                }
                comicMark(Color(0xFFF0AA91)) {
                    moveTo(0f,0f)
                    cubicTo(1f,-12f,12f,-12f,8f,-4f)
                    cubicTo(12f,0f,7f,5f,0f,0f)
                }
                comicMark(ink,1.8f){moveTo(0f,-4f);lineTo(0f,.4f)}
            }
        }
        AvatarFace.BREAD_DREAM -> {
            sleepyEye(34f,48f)
            sleepyEye(66f,48f)
            comicMark(ink,2.4f){moveTo(45f,mouthY);quadraticTo(50f,mouthY+4f,55f,mouthY)}
            comicMark(sky,2.8f){moveTo(54f,mouthY+1f);quadraticTo(57f,mouthY+3f,56f,mouthY+7f)}
            drawCircle(sky,2f,Offset(56f,mouthY+8f))
        }
        AvatarFace.DRUMSTICK -> {
            sleepyEye(34f,47f,3.5f)
            sleepyEye(66f,47f,3.5f)
            comicMark(ink) {
                moveTo(42f,mouthY-1f);quadraticTo(49f,mouthY+1f,55f,mouthY-2f)
                cubicTo(54f,mouthY+9f,44f,mouthY+9f,42f,mouthY-1f)
            }
            comicMark(sky,2.9f){moveTo(45f,mouthY+3f);quadraticTo(42f,mouthY+5f,43f,mouthY+10f)}
            drawCircle(sky,2f,Offset(43f,mouthY+10f))
        }
        AvatarFace.BOBA -> {
            eye(34f,46f,6.5f,4.2f,4f,2f,-3f,4.8f)
            eye(66f,47f,6.5f,4.3f,-4f,-1.4f,-3f,4.7f)
            drawCircle(ink,3f,Offset(50f,mouthY))
            if(atRest) {
                comicMark(whites,3.1f){moveTo(51f,mouthY+1f);lineTo(55f,mouthY+11f)}
                comicMark(sky,2f){moveTo(51f,mouthY+4f);lineTo(53.5f,mouthY+3f)}
                comicMark(sky,2f){moveTo(52.7f,mouthY+8f);lineTo(55f,mouthY+7f)}
            }
        }
        AvatarFace.MELON -> {
            sleepyEye(34f,47f,-4f)
            sleepyEye(66f,47f,-4f)
            val y=mouthY+1f
            for(x in listOf(30f,70f)) drawOval(tongue.copy(alpha=.7f),Offset(x-5f,y-2f),Size(10f,5f))
            comicMark(ink,2.4f) {
                moveTo(45f,y);quadraticTo(48f,y+3f,50f,y)
                quadraticTo(53f,y+3f,55f,y)
            }
            drawOval(ink,Offset(58f,y+3f),Size(2.3f,3.4f))
        }
        AvatarFace.SUNNY_EGG -> {
            eye(34f,45f,6.6f,4.8f,2f,3.3f,-2.6f,4.7f)
            sleepyEye(66f,49f,1.8f)
            comicMark(ink,2.4f){moveTo(45f,mouthY);lineTo(51f,mouthY)}
            if(!hasFrames && look.visibleThought==AvatarThought.SUNNY_EGG) comicMark(whites,1.9f){
                moveTo(61f,36f);quadraticTo(65f,38f,64f,41f)
            }
        }
        AvatarFace.KITTEN -> {
            sleepyEye(34f,48f)
            sleepyEye(66f,48f)
            for(x in listOf(27f,73f)) {
                val dx=if(x<50f)-5f else 5f
                comicMark(ink,1.6f) {
                    moveTo(x,mouthY);lineTo(x+dx,mouthY-1f)
                    moveTo(x,mouthY+3f);lineTo(x+dx,mouthY+4f)
                }
            }
            comicMark(ink,2.4f){
                moveTo(43f,mouthY);quadraticTo(46f,mouthY+6f,50f,mouthY)
                quadraticTo(54f,mouthY+6f,57f,mouthY)
            }
        }
        AvatarFace.SAILING -> {
            eye(34f,47f,6.7f,4.5f,-4f,3.1f,-1.6f,4.8f)
            eye(66f,45f,6.3f,4.5f,-6f,3f,-1.7f,4.7f)
            drawOval(ink,Offset(51f,mouthY-2f),Size(5f,4.5f))
            comicMark(whites,1.9f) {
                moveTo(59f,mouthY+2f);cubicTo(67f,mouthY+5f,73f,mouthY,68f,mouthY-1f)
                moveTo(61f,mouthY+6f);lineTo(65f,mouthY+6f)
            }
        }
        AvatarFace.SAUCER -> {
            eye(33f,47f,6f,5.1f,4f,2f,-3.4f,3.9f)
            eye(67f,47f,6f,5.1f,-4f,-2f,-3.4f,3.9f)
            drawOval(ink,Offset(47f,mouthY-2f),Size(6f,7f))
        }
        AvatarFace.NESTED_DREAM -> {
            sleepyEye(34f,50f,1.6f)
            sleepyEye(66f,49f,1.6f)
            drawOval(ink,Offset(47f,mouthY),Size(5f,3.8f))
        }
        AvatarFace.CLOUD_PUFF -> {
            sleepyEye(34f,46f,2.6f)
            sleepyEye(66f,46f,2.6f)
            val y=mouthY+1f
            drawOval(ink,Offset(43f,y-2.7f),Size(6f,5.4f))
            // The breath curls up into a cloud. Keep it clear of the handheld props.
            withTransform({
                translate(49f,y)
                if(!atRest) scale(-.88f,.88f,Offset.Zero)
                else if(hasFrames) scale(.84f,.84f,Offset.Zero)
            }) {
                comicMark(whites,1.9f){moveTo(3f,0f);quadraticTo(6f,0f,9f,3f)}
                comicMark(whites) {
                    moveTo(10f,9f)
                    cubicTo(7f,6f,12f,2f,15f,4f)
                    cubicTo(15f,-4f,26f,-4f,27f,3f)
                    cubicTo(35f,2f,35f,12f,28f,12f)
                    cubicTo(24f,16f,18f,12f,16f,12f)
                    quadraticTo(12f,13f,10f,9f)
                }
            }
        }
        AvatarFace.STAR_CATCH -> {
            val x=if(atRest) 50f else 45f
            val y=if(hasFrames) 65f else 62f
            eye(34f,45f,6.5f,4.9f,4f,2.6f,2.8f,4.8f)
            eye(66f,45f,6.6f,5.1f,-4f,-2.6f,3f,4.8f)
            comicMark(ink,2.2f){moveTo(47f,mouthY-2f);quadraticTo(50f,mouthY,53f,mouthY-2f)}
            comicFleck(x,y,7.2f)
            comicFleck(x+8f,y-4.5f,2.7f)
            drawCircle(whites,1.2f,Offset(x-7f,y-3f))
        }
        AvatarFace.SNEAK -> {
            // Only reveal the squeezed eye when both paws are busy holding a prop.
            if(!atRest && !sunglasses) comicMark(ink,2.6f){
                moveTo(29f,45f);lineTo(39f,49f);lineTo(30f,51f)
            }
            eye(66f,45f,7.1f,5.5f,-5f,4f,-.6f,5.2f)
            comicMark(ink,2.2f){moveTo(61f,35f);quadraticTo(67f,32f,71f,34f)}
            comicMark(ink,2.5f){moveTo(47f,mouthY+1f);quadraticTo(51f,mouthY+4f,54f,mouthY)}
        }
        AvatarFace.STIFLE -> {
            eye(34f,43f,6.6f,3.6f,14f,-3.4f,1.2f,5f)
            eye(65f,45f,6f,3.3f,-12f,-3f,1.4f,4.5f)
            val y=mouthY+1f
            for(x in listOf(27f,72f))
                drawOval(tongue.copy(alpha=.78f),Offset(x-5f,y-2f),Size(10f,5f))
            comicMark(ink,2.5f) {
                moveTo(40f,y-2f)
                cubicTo(40f,y+6f,48f,y-3f,49f,y+1f)
                cubicTo(52f,y-2f,57f,y+4f,58f,y-3f)
            }
            comicMark(sky,2.6f){moveTo(71f,32f);lineTo(74f,36f)}
        }
        AvatarFace.WHO_ME -> {
            eye(34f,44f,6.2f,5.8f,6f,3.4f,3f,4.5f)
            eye(67f,42f,5.8f,6.4f,10f,-2.2f,3.6f,4.8f)
            comicMark(ink,2.2f) {
                moveTo(27f,34f);quadraticTo(31f,29f,36f,31f)
                moveTo(62f,29f);quadraticTo(68f,28f,70f,32f)
            }
            drawOval(ink,Offset(47f,mouthY-3f),Size(6.5f,7.5f))
        }
        AvatarFace.RASPBERRY -> {
            eye(32f,43f,6.4f,5.5f,-12f,-2.5f,-3.5f,5f)
            if(!sunglasses) comicMark(ink,2.8f){
                moveTo(71f,44f);lineTo(61f,49f);lineTo(71f,51f)
            }
            val y=mouthY
            comicMark(ink) {
                moveTo(40f,y-2f);quadraticTo(48f,y+2f,57f,y-1f)
                cubicTo(57f,y+9f,42f,y+9f,40f,y-2f)
            }
            comicMark(tongue) {
                moveTo(44f,y+2f)
                cubicTo(47f,y,54f,y+1f,54f,y+3f)
                cubicTo(53f,y+14f,39f,y+12f,44f,y+2f)
            }
            comicMark(Color(0xFFCF766C),1.5f){moveTo(49f,y+2f);lineTo(48f,y+6f)}
        }
        else -> Unit
    }
}

// The same unlined, slightly uneven oval used to hold the diary phone.
// Prop poses supply their own paws, so these gestures only appear at rest.
internal fun DrawScope.drawComicPaws(look:AvatarLook) {
    val shade=if(look.tint==AvatarTint.MIST) Color(0xFFA09E9B)
        else lerp(look.tint.color,Color(0xFF574F4B),.35f)
    val glasses=look.glasses!=AvatarGlasses.NONE
    fun paw(x:Float,y:Float,angle:Float) {
        withTransform({
            translate(x,y)
            rotate(angle,Offset.Zero)
            scale(.49f,.49f,Offset.Zero)
        }) { drawPath(comicPaw,shade) }
    }
    when(look.face) {
        AvatarFace.HUSH -> paw(39f,if(glasses)63f else 59f,-38f)
        AvatarFace.OVERLOAD -> paw(66f,if(glasses)67f else 64f,-24f)
        AvatarFace.SWAG -> paw(23f,45f,-53f)
        AvatarFace.PEEK -> paw(63f,62f,28f)
        AvatarFace.PROP -> if(glasses) paw(31f,58f,-24f) else paw(31f,38f,-23f)
        AvatarFace.PANIC -> {
            paw(20f,61f,53f)
            paw(80f,59f,-58f)
        }
        AvatarFace.WHAT -> paw(77f,38f,56f)
        AvatarFace.FIXATED -> {
            paw(42f,67f,21f)
            paw(56f,67f,-24f)
        }
        AvatarFace.IGNORE -> {
            paw(14f,51f,-66f)
            paw(85f,46f,71f)
        }
        AvatarFace.DIZZY -> paw(75f,39f,48f)
        AvatarFace.LOW_POWER -> paw(32f,if(glasses)63f else 59f,5f)
        AvatarFace.BREAD_DREAM -> paw(37f,64f,16f)
        AvatarFace.DRUMSTICK -> paw(61f,63f,-24f)
        AvatarFace.BOBA -> {
            paw(43f,66f,-52f)
            paw(62f,66f,53f)
        }
        AvatarFace.SUNNY_EGG -> paw(72f,if(glasses)61f else 54f,-22f)
        AvatarFace.KITTEN -> {
            paw(37f,66f,-62f)
            paw(63f,66f,62f)
        }
        AvatarFace.SAILING -> paw(33f,62f,22f)
        AvatarFace.SAUCER -> {
            paw(18f,39f,-55f)
            paw(82f,39f,55f)
        }
        AvatarFace.NESTED_DREAM -> {
            paw(44f,65f,7f)
            paw(55f,68f,-9f)
        }
        AvatarFace.STAR_CATCH -> {
            val y=if(glasses)71f else 68f
            paw(42f,y,24f)
            paw(58f,y,-24f)
        }
        AvatarFace.BUBBLE -> paw(33f,63f,12f)
        AvatarFace.SNEAK -> {
            paw(32f,49f,-32f)
            paw(64f,if(glasses)59f else 54f,19f)
        }
        AvatarFace.STIFLE -> paw(49f,if(glasses)66f else 62f,-6f)
        AvatarFace.WHO_ME -> {
            paw(34f,66f,-19f)
            paw(66f,66f,18f)
        }
        AvatarFace.RASPBERRY -> paw(28f,if(glasses)59f else 53f,30f)
        else -> Unit
    }
}
