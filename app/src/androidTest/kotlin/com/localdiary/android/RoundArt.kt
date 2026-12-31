package com.localdiary.android

import android.app.Instrumentation
import android.graphics.*
import java.io.File

private class FaceProof : MochiBrush() {
    private fun Canvas.original() {
        fill(0xffcecece) {
            moveTo(129f,233f);cubicTo(129f,199f,162f,146f,218f,146f)
            cubicTo(266f,146f,325f,196f,326f,240f)
            cubicTo(327f,290f,280f,301f,215f,302f)
            cubicTo(160f,303f,129f,272f,129f,233f)
        }
        save();translate(196f,222f);eye();restore()
        save();translate(274f,224f);scale(-1f,1f);eye();restore()
        line(0xff6b6864,5.4f){moveTo(230f,237f);lineTo(240f,237f)}
    }

    fun draw(c:Canvas,col:Int,row:Int) = with(c) {
        save()
        translate(230f+col*440,if(row==0)250f else 609f)
        scale(1.49f,1.49f)
        translate(-222f,-224f)
        if(row==1)pillow()
        if(col==0)original() else head()
        if(row==1){translate(283f,275f);phone()}
        restore()
    }

    fun outline(c:Canvas) = with(c){ cheeks() }
}

internal fun Instrumentation.renderRoundArt(){
    val proof=FaceProof()
    val mask=Bitmap.createBitmap(444,352,Bitmap.Config.ARGB_8888)
    proof.outline(Canvas(mask))
    for(y in 146..301)for(x in 129..221){
        val left=Color.alpha(mask.getPixel(x,y))
        val right=Color.alpha(mask.getPixel(443-x,y))
        if(left==255)check(right>180){"Asymmetry at $x,$y"}
        if(right==255)check(left>180){"Asymmetry at $x,$y"}
    }
    mask.recycle()
    val art=Bitmap.createBitmap(900,805,Bitmap.Config.ARGB_8888)
    val c=Canvas(art)
    c.drawColor(0xffeeeff1.toInt())
    val label=Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize=30f;textAlign=Paint.Align.CENTER;color=0xff4a4d50.toInt()
    }
    for(col in 0..1){
        val x=230f+440f*col
        c.drawText(if(col==0)"原版" else "收右脸后",x,64f,label)
        label.color=Color.WHITE
        c.drawRoundRect(x-207f,90f,x+207f,775f,40f,40f,label)
        label.color=0xff4a4d50.toInt()
        proof.draw(c,col,0)
        proof.draw(c,col,1)
    }
    File(targetContext.cacheDir,"face-proof.png").outputStream().use {check(art.compress(Bitmap.CompressFormat.PNG,100,it))}
    art.recycle()
}
