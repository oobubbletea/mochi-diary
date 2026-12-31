package com.localdiary.android

import android.graphics.*
import kotlin.math.*

internal fun Float.between(a:Float,b:Float):Float {
    val p=((this-a)/(b-a)).coerceIn(0f,1f)
    return p*p*(3f-2f*p)
}
internal fun Float.beat(a:Float,b:Float,c:Float,d:Float)=between(a,b)*(1-between(c,d))
internal fun wave(t:Float)=sin(t*2f*PI).toFloat()

// One contour in launcher coordinates. Keep its aspect ratio when placing it in other scenes.
internal fun mochiOutline(cx:Float=222f,cy:Float=224f,width:Float=186f) = Path().apply {
    moveTo(129f,233f)
    cubicTo(129f,195f,165f,146f,222f,146f)
    cubicTo(279f,146f,315f,195f,315f,233f)
    cubicTo(315f,272f,283f,302f,222f,302f)
    cubicTo(161f,302f,129f,272f,129f,233f)
    close()
    val k=width/186f
    transform(Matrix().apply { setScale(k,k);postTranslate(cx-222f*k,cy-224f*k) })
}

internal fun Path.mochiPawContour() {
    moveTo(-14f,0f);cubicTo(-13f,-9f,-4f,-12f,6f,-10f)
    cubicTo(18f,-8f,18f,7f,6f,10f);cubicTo(-5f,13f,-15f,8f,-14f,0f)
}

// Shared silhouettes in the launcher's drawing coordinates. Each prop has its own pivot.
internal open class MochiBrush {
    var outfit=Outfit()
    protected val trims by lazy { TrimPainter() }
    private val outline=mochiOutline()
    protected val ink=Paint(Paint.ANTI_ALIAS_FLAG)
    protected val path=Path()
    private val glow=RadialGradient(107f,189f,116f,0x90ffdc94.toInt(),0x00ffdc94,Shader.TileMode.CLAMP)
    protected fun Canvas.fill(color:Long,block:Path.()->Unit) {
        path.reset()
        path.block()
        path.close()
        ink.color=color.toInt()
        drawPath(path,ink)
    }
    protected fun Canvas.paw(x:Float,y:Float,angle:Float=0f) {
        save()
        translate(x,y)
        rotate(angle)
        fill(0xffa09e9b) { mochiPawContour() }
        restore()
    }
    protected fun Canvas.lamp(light:Float) {
        ink.color=0xff85888a.toInt()
        drawRoundRect(64f,129f,72f,268f,4f,4f,ink)
        drawRoundRect(37f,262f,114f,274f,6f,6f,ink)
        drawRoundRect(65f,103f,94f,136f,13f,13f,ink)
        ink.color=0xffadaba3.toInt()
        drawRoundRect(91f,256f,103f,266f,5f,5f,ink)
        if(light>0f) {
            ink.shader=glow
            ink.alpha=(255*light).toInt()
            drawCircle(107f,189f,116f,ink)
            ink.shader=null
            ink.color=0xffffdb8d.toInt()
            ink.alpha=(255*light).toInt()
            drawCircle(91f,133f,12f,ink)
        }
        fill(0xffa1a5a8) {
            moveTo(56f,126f);cubicTo(66f,82f,107f,82f,118f,139f)
            quadTo(119f,144f,112f,142f);lineTo(59f,132f);quadTo(54f,131f,56f,126f)
        }
    }


    protected fun Canvas.pillow() {
        fill(outfit.cushion.pillow) {
            moveTo(106f,193f);cubicTo(103f,151f,112f,143f,154f,135f)
            cubicTo(179f,128f,230f,119f,252f,118f);cubicTo(286f,115f,292f,128f,299f,172f)
            lineTo(310f,239f);quadTo(315f,275f,272f,281f);lineTo(166f,297f)
            cubicTo(131f,301f,122f,283f,116f,256f);quadTo(108f,223f,106f,193f)
        }
    }
    protected fun Canvas.cheeks(){
        ink.color=0xffcecece.toInt()
        drawPath(outline,ink)
    }
    protected fun Canvas.eye(){
            fill(0xff6b6864) {
                moveTo(-20f,-1f);cubicTo(-18f,-6f,-6f,-1f,13f,-5f)
                cubicTo(22f,-7f,23f,2f,14f,3f);cubicTo(7f,5f,-23f,7f,-20f,-1f)
            }
    }
    protected fun Canvas.phone(){
        fill(outfit.shell.phone) {
            moveTo(-23f,-28f);quadTo(-20f,-40f,-9f,-40f)
            lineTo(28f,-41f);quadTo(42f,-41f,38f,-27f)
            lineTo(25f,31f);quadTo(23f,41f,13f,41f);lineTo(-29f,41f)
            quadTo(-41f,41f,-37f,28f)
        }
        ink.color=0xff2b2b2b.toInt()
        drawCircle(26f,-29f,5f,ink)
    }
    protected fun Canvas.line(color:Long,width:Float,draw:Path.()->Unit) {
        path.reset();path.draw()
        ink.style=Paint.Style.STROKE
        ink.strokeWidth=width
        ink.strokeCap=Paint.Cap.ROUND
        ink.strokeJoin=Paint.Join.ROUND
        ink.color=color.toInt()
        drawPath(path,ink)
        ink.style=Paint.Style.FILL
    }
    protected fun Canvas.dot(x:Float,y:Float,r:Float,color:Long) {
        ink.color=color.toInt();drawCircle(x,y,r,ink)
    }
    protected fun Canvas.box(x:Float,y:Float,w:Float,h:Float,r:Float,color:Long) {
        ink.color=color.toInt();drawRoundRect(x,y,x+w,y+h,r,r,ink)
    }
    protected fun Canvas.head(x:Float=0f,y:Float=0f,tilt:Float=0f,dx:Float=0f,dy:Float=0f,
        puff:Float=0f,smile:Float=0f,round:Float=0f) {
        save()
        translate(x,y)
        rotate(tilt,220f,265f)
        scale(1+.055f*puff,1-.016f*puff,220f,260f)
        cheeks()
        translate(dx,dy)
        // Keep the two ink strokes fixed relative to the face throughout each gesture.
        for(side in 0..1){
            save()
            translate(196f+78f*side,222f+2f*side)
            scale(if(side==0)1f else -1f,1f)
            eye()
            restore()
        }
        if(round>.15f)dot(235f,238f,3f+4f*round,0xff6b6864)
        else line(0xff6b6864,5.4f){moveTo(230f,237f);quadTo(235f,237f+6f*smile,240f,237f)}
        if(outfit.accessory!=AvatarTrim.NONE) {
            translate(-dx,-dy)
            translate(222f,224f)
            scale(186f/91f,186f/91f)
            translate(-50f,-52f)
            trims.draw(this,outfit.accessory)
        }
        restore()
    }
}
