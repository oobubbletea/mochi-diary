package com.localdiary.android

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader

// Render to the same pixel grid in preview and export so a drawn privacy mask stays in place.
internal fun Context.portraitCard(content:CardContent,foot:Int,commands:List<(Canvas)->Unit>):Bitmap {
    val image=Bitmap.createBitmap(1080,1920,Bitmap.Config.ARGB_8888)
    val canvas=Canvas(image)
    val tint=when(content.stamp.design.work.takeIf{content.mascot}) {
        WorkKind.Book -> 0xffe3eee7
        WorkKind.Song -> 0xffe3eaf4
        WorkKind.Film -> 0xfff4e8e2
        else -> 0xffe9edf1
    }.toInt()
    val ink=Paint(Paint.ANTI_ALIAS_FLAG)
    ink.shader=LinearGradient(0f,0f,0f,1920f,intArrayOf(tint,0xfffdfdfc.toInt(),tint),
        floatArrayOf(0f,.46f,1f),Shader.TileMode.CLAMP)
    canvas.drawPaint(ink)
    ink.shader=null
    val spare=content.photos.isEmpty() && content.chat.isEmpty() && content.text.length<=80 && foot<=880
    val hero=spare && content.mascot
    // Dates, photo proportions and chat bubbles use the same draw commands as regular cards.
    val bodyHeight=(foot-84).coerceAtLeast(1)
    val floor=if(!hero && content.mascot) 1610f else if(content.moods.isNotEmpty()) 1690f else 1770f
    val ceiling=if(hero) 680f else 158f
    val k=minOf(1f,(floor-ceiling)/bodyHeight)
    val top=ceiling+(floor-ceiling-bodyHeight*k)*.5f
    if(hero) {
        val mark=canvas.save()
        canvas.translate(324f,top-476f)
        canvas.scale(2.4f,2.4f)
        content.stamp.draw(this,canvas,0f,0f,null)
        canvas.restoreToCount(mark)
    }
    val save=canvas.save()
    canvas.translate(540f*(1f-k),top-84f*k)
    canvas.scale(k,k)
    commands.forEach {it(canvas)}
    canvas.restoreToCount(save)
    val moods=content.moods
    val slots=if(content.mascot && !hero) 690 else 880
    val pitch=minOf(92,slots/moods.size.coerceAtLeast(1))
    val left=if(spare) (1080-pitch*moods.size)/2 else 100
    moods.forEachIndexed { i,m->paintMood(canvas,m,left+i*pitch,1715,pitch-6) }
    if(content.mascot && !hero) content.stamp.draw(this,canvas,801f,1640f,null)
    if(content.total>1){
        ink.textAlign=Paint.Align.CENTER
        ink.color=0xff656c74.toInt()
        ink.textSize=27f
        ink.typeface=resources.getFont(R.font.oppo_sans_4)
        canvas.drawText("${content.page}   /   ${content.total}",540f,1850f,ink)
    }
    return image
}
