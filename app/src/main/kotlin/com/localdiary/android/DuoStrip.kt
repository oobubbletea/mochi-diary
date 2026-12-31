package com.localdiary.android

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection

internal enum class DuoScene(val label:String,val paper:Long) {
    CAMERA("拍你",0xffedf3f6), PEEK("探头",0xffeff5ed), FRAME("挤一挤",0xfff8eeec),
    BLANKET("盖被子",0xffefeff8), PRINT("一起捧",0xfff6f1ea), MUSIC("分耳机",0xffedf3f5),
    STAR("摘星星",0xfffaf3e4), HIGH_FIVE("击掌",0xfff0f5ee), RAIN("同一把伞",0xffeaf1f6), CAKE("许个愿",0xfffaefef),
    FLOWER("送你花",0xfff0f5eb), SCARF("围一起",0xffedf1f8), TOAST("碰杯",0xfff8f2ea), BOOK("偷看一眼",0xfff1eff6)
}

internal data class DuoStrip(val me:AvatarLook,val friend:AvatarLook,val scene:DuoScene,
    val overrides:Map<Int,DuoScene> = emptyMap()) {
    // Each gap has a different vignette. The chosen pose is always printed at the bottom.
    fun gap(index:Int):DuoStrip {
        overrides[index]?.let{return copy(scene=it)}
        val order=listOf(1,5,3,7,9,2,6,4,8,10,11,12,13)
        val available=order.map {DuoScene.entries[(scene.ordinal+it)%DuoScene.entries.size]}
            .filterNot {it in overrides.values}
        return copy(scene=available[index-overrides.keys.count{it<index}])
    }
    fun draw(c:Canvas,x:Float,y:Float,width:Float) {
        c.save()
        c.translate(x,y);c.scale(width/240f,width/240f)
        val brush=Paint(Paint.ANTI_ALIAS_FLAG).apply{strokeCap=Paint.Cap.ROUND;strokeJoin=Paint.Join.ROUND}
        val ink=0xff53616bL;val snow=0xfffffdf8L;val peach=0xffdf9183L;val mint=0xff86b4a6L
        val blue=0xff879fc1L;val gold=0xffefb959L
        fun fill(color:Long)=brush.apply{style=Paint.Style.FILL;this.color=color.toInt()}
        fun dot(a:Float,b:Float,r:Float,color:Long)=c.drawCircle(a,b,r,fill(color))
        fun box(a:Float,b:Float,w:Float,h:Float,r:Float,color:Long)=c.drawRoundRect(a,b,a+w,b+h,r,r,fill(color))
        fun shape(color:Long,stroke:Float=0f,path:Path.()->Unit) {
            fill(color)
            if(stroke>0f){brush.strokeWidth=stroke;brush.style=Paint.Style.STROKE}
            c.drawPath(Path().apply(path),brush)
        }
        fun star(a:Float,b:Float,r:Float) {
            c.save();c.translate(a,b);c.scale(r,r)
            shape(gold){moveTo(0f,-1f);quadTo(.22f,-.2f,1f,0f);quadTo(.23f,.16f,0f,1f);quadTo(-.18f,.12f,-1f,0f);quadTo(-.25f,-.12f,0f,-1f)}
            c.restore()
        }
        fun head(who:AvatarLook,a:Float,b:Float,turn:Float,k:Float=1f) {
            c.save();c.translate(a,b);c.rotate(turn);c.scale(k,k);c.translate(-50f,-52f)
            CanvasDrawScope().draw(Density(1f),LayoutDirection.Ltr,androidx.compose.ui.graphics.Canvas(c),Size(100f,100f)){
                portraitHead(who,withPaws=false)
            }
            c.restore()
        }
        fun paw(who:AvatarLook,a:Float,b:Float,turn:Float) {
            c.save();c.translate(a,b);c.rotate(turn)
            shape(lerp(who.tint.color,Color(0xff6a5b54),.29f).toArgb().toLong()){
                moveTo(-9f,0f);cubicTo(-9f,-8f,6f,-9f,9f,-1f);cubicTo(12f,7f,-9f,9f,-9f,0f)
            }
            c.restore()
        }
        fun photo(a:Float,b:Float,k:Float) {
            c.save();c.translate(a,b);c.scale(k,k)
            box(-36f,-24f,72f,54f,5f,snow);box(-31f,-19f,62f,39f,2f,0xffcbdee6)
            dot(15f,-8f,6f,gold)
            shape(mint){moveTo(-31f,20f);lineTo(-31f,9f);quadTo(-19f,-13f,2f,6f);quadTo(16f,-1f,31f,15f);lineTo(31f,20f)}
            c.restore()
        }
        when(scene){
            DuoScene.CAMERA->{
                head(friend,173f,70f,-9f,.91f);paw(friend,205f,55f,-58f)
                shape(peach,3f){moveTo(208f,38f);lineTo(212f,30f);moveTo(216f,44f);lineTo(223f,40f)}
                head(me,61f,73f,6f)
                c.save();c.rotate(-9f,100f,87f)
                box(78f,68f,44f,30f,7f,ink);box(84f,63f,15f,8f,3f,ink)
                box(83f,74f,25f,17f,3f,0xffc9dddd);box(119f,73f,10f,20f,3f,ink)
                dot(114f,76f,2f,peach);c.restore()
                paw(me,77f,91f,20f);paw(me,117f,96f,-25f);star(128f,48f,10f)
            }
            DuoScene.PEEK->{
                head(me,68f,74f,9f);head(friend,174f,61f,-10f)
                box(9f,94f,222f,30f,10f,snow);box(10f,93f,220f,5f,3f,mint)
                paw(me,46f,96f,8f);paw(me,91f,95f,-6f);paw(friend,149f,95f,-18f);paw(friend,195f,94f,18f)
                star(114f,46f,7f)
            }
            DuoScene.FRAME->{
                c.save();c.rotate(-5f,120f,73f)
                box(24f,28f,192f,94f,9f,snow);box(31f,35f,178f,72f,5f,0xffe3edef)
                head(me,85f,68f,11f,.96f);head(friend,155f,70f,-13f,.97f)
                box(31f,107f,178f,10f,2f,snow);paw(me,56f,98f,20f);paw(friend,184f,98f,-15f)
                c.restore();star(205f,25f,12f)
            }
            DuoScene.BLANKET->{
                box(12f,46f,115f,71f,25f,0xffb4c1d0)
                head(me.copy(face=AvatarFace.SLEEPY),69f,73f,-10f)
                head(friend,167f,63f,-12f,.94f)
                shape(blue){moveTo(12f,124f);quadTo(26f,78f,89f,89f);quadTo(121f,89f,136f,76f);lineTo(163f,124f)}
                shape(0xffd8e5ed,6f){moveTo(23f,106f);cubicTo(56f,76f,100f,105f,136f,79f)}
                paw(friend,136f,78f,28f);paw(friend,157f,101f,42f)
                star(48f,110f,6f);star(99f,103f,4f)
            }
            DuoScene.PRINT->{
                head(friend,171f,65f,-8f);head(me,69f,64f,8f)
                photo(120f,97f,.94f);paw(me,87f,95f,38f);paw(friend,154f,94f,-36f)
            }
            DuoScene.MUSIC->{
                head(me,74f,72f,-7f);head(friend,168f,71f,8f)
                shape(ink,3f){moveTo(34f,71f);cubicTo(27f,135f,96f,122f,118f,106f);cubicTo(161f,126f,214f,133f,207f,70f)}
                for(a in listOf(34f,207f)){dot(a,68f,7f,snow);box(a-3f,66f,6f,17f,3f,snow)}
                box(104f,89f,32f,26f,5f,ink);dot(120f,102f,8f,peach);dot(120f,102f,3f,snow)
                paw(me,104f,105f,18f);paw(friend,136f,104f,-24f)
                shape(ink,3.5f){moveTo(113f,41f);lineTo(113f,23f);lineTo(132f,19f);lineTo(132f,35f)}
                dot(109f,41f,5f,ink);dot(128f,35f,5f,ink)
            }
            DuoScene.STAR->{
                head(friend,177f,78f,9f,.91f);head(me,60f,75f,-8f,.95f)
                star(120f,59f,33f);paw(me,99f,63f,-42f);paw(friend,141f,63f,42f)
                star(88f,24f,6f);star(153f,32f,8f)
            }
            DuoScene.HIGH_FIVE->{
                head(me,73f,68f,9f);head(friend,166f,74f,-9f)
                paw(me,114f,53f,-65f);paw(friend,126f,53f,65f)
                for(i in -1..1)shape(peach,4f){moveTo(120f+10*i,29f);lineTo(120f+17*i,16f+6*kotlin.math.abs(i))}
                paw(me,33f,84f,17f);paw(friend,206f,90f,-20f)
            }
            DuoScene.RAIN->{
                head(me,81f,84f,8f,.87f);head(friend,158f,84f,-6f,.87f)
                shape(ink,4f){moveTo(120f,37f);lineTo(120f,103f);quadTo(119f,120f,108f,109f)}
                shape(mint){moveTo(27f,47f);cubicTo(48f,-3f,192f,-3f,213f,47f);repeat(3){quadTo(182f-it*62,30f,151f-it*62,47f)}}
                shape(0xffacd3c7){moveTo(89f,47f);quadTo(119f,-33f,151f,47f);quadTo(120f,30f,89f,47f)}
                paw(me,114f,88f,7f);paw(friend,127f,100f,-15f)
                for(a in listOf(25f,208f,222f))shape(blue,3f){moveTo(a,60f+a%17);rLineTo(-4f,9f)}
            }
            DuoScene.CAKE->{
                head(friend,175f,72f,-8f);head(me,65f,74f,9f)
                box(87f,87f,66f,29f,6f,0xffdfb091);box(85f,82f,70f,14f,6f,snow)
                for(a in listOf(98f,142f))dot(a,81f,6f,peach)
                box(117f,64f,6f,20f,1f,peach)
                shape(gold){moveTo(122f,42f);cubicTo(100f,65f,137f,71f,122f,42f)}
                paw(me,88f,108f,20f);paw(friend,153f,108f,-20f);star(100f,34f,7f)
            }
            DuoScene.FLOWER->{
                head(friend,178f,67f,-12f,.94f);head(me,57f,77f,5f)
                shape(mint,4f){moveTo(96f,106f);quadTo(122f,87f,127f,50f)}
                shape(mint){moveTo(115f,87f);quadTo(90f,85f,100f,62f);quadTo(116f,64f,115f,87f)
                    moveTo(117f,83f);quadTo(121f,68f,141f,73f);quadTo(137f,88f,117f,83f)}
                c.save();c.translate(128f,44f)
                repeat(5){dot(0f,-11f,9f,peach);c.rotate(72f)}
                dot(0f,0f,7f,0xffffdc80);c.restore()
                paw(me,97f,102f,-22f);paw(friend,140f,93f,-45f);star(150f,21f,6f)
            }
            DuoScene.SCARF->{
                head(me,82f,63f,11f);head(friend,159f,65f,-8f)
                shape(peach,16f){moveTo(185f,94f);quadTo(204f,118f,226f,96f)}
                shape(peach,19f){moveTo(50f,89f);cubicTo(68f,103f,98f,101f,119f,94f);quadTo(155f,108f,189f,93f)}
                shape(0xfff7d2b7,4f){for(a in listOf(68f,80f,155f,167f)){moveTo(a,92f);rLineTo(-3f,14f)}}
                paw(me,53f,95f,35f);paw(friend,185f,96f,-31f)
                for((a,b) in listOf(25f to 53f,47f to 23f,196f to 29f,221f to 68f))dot(a,b,4f,0xffbacfe4)
            }
            DuoScene.TOAST->{
                head(me,61f,65f,5f);head(friend,180f,67f,-6f)
                for(side in listOf(-1,1)){
                    c.save();c.translate(120f+side*20f,91f);c.rotate(16f*side)
                    box(-15f,-18f,30f,39f,6f,if(side<0)0xffdbad78 else mint)
                    box(-17f,-21f,34f,8f,4f,snow)
                    shape(ink,3f){moveTo(0f,-20f);rLineTo(0f,-10f);rLineTo(side*6f,-2f)}
                    repeat(3){dot(-8f+8*it,11f+it%2*3,3f,0xff725954)}
                    paw(if(side<0)me else friend,16f*side,0f,-side*36f);c.restore()
                }
                star(120f,42f,11f);star(133f,26f,5f)
            }
            DuoScene.BOOK->{
                head(friend,168f,45f,-20f,.94f);head(me,84f,66f,10f)
                c.save();c.rotate(-6f,114f,100f)
                box(60f,83f,106f,40f,6f,blue)
                shape(snow){moveTo(64f,77f);quadTo(92f,72f,113f,84f);quadTo(134f,71f,162f,77f)
                    lineTo(162f,115f);quadTo(137f,112f,113f,121f);quadTo(87f,112f,64f,115f);close()}
                shape(0xffc5d2d7,2.8f){moveTo(113f,85f);lineTo(113f,118f)
                    repeat(3){moveTo(78f,87f+it*7);rLineTo(22f-it*3,2f)}}
                star(137f,95f,11f);paw(me,66f,100f,43f);paw(friend,159f,90f,-37f);c.restore()
                shape(gold,3.6f){moveTo(214f,37f);rLineTo(8f,-4f);moveTo(207f,25f);rLineTo(6f,-8f)}
            }
        }
        c.restore()
    }
}
