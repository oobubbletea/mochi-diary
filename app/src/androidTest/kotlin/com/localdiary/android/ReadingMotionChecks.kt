package com.localdiary.android

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

internal fun checkDiaryFaces(app:DiaryApplication) {
    val faces=diaryMoods.map { DiaryFaceArt(it.id) }
    val frame=Bitmap.createBitmap(760,456,Bitmap.Config.ARGB_8888)
    val canvas=Canvas(frame)
    val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign=Paint.Align.CENTER
        color=0xff535b62.toInt()
        textSize=21f
    }
    val sequences=faces.map { mutableSetOf<Int>() }
    val pixels=IntArray(190*180)
    try {
        ZipOutputStream(File(app.cacheDir,"diary-faces.zip").outputStream()).use { zip ->
            for(n in 0..30) {
                canvas.drawColor(0xfff6f7f9.toInt())
                for ((i,face) in faces.withIndex()) {
                    val x=i%4*190
                    val y=i/4*228
                    face.paint(canvas,x+10f,y+6f,170f,n/30f)
                    face.paint(canvas,x+43f,y+177f,33f,n/30f)
                    canvas.drawText(diaryMoods[i].label,x+105f,y+201f,paint)
                    frame.getPixels(pixels,0,190,x,y,190,180)
                    val hash=pixels.contentHashCode()
                    if(n==30)check(sequences[i].first()==hash){diaryMoods[i].label}
                    sequences[i].add(hash)
                }
                zip.putNextEntry(ZipEntry("$n.png"))
                check(frame.compress(Bitmap.CompressFormat.PNG,100,zip))
                zip.closeEntry()
            }
        }
        check(sequences.all{it.size>=10})
    } finally { frame.recycle() }
}

// Render the production paths at a fixed clock, independent of system animation scales.
internal fun checkReadingMotion(app:DiaryApplication) {
    val cache=app.cacheDir
    val sketches=thoughtMoods.map { mood ->
        val sketch=MomentStampMotion(app,mood.id)
        val stamp=cardStamp("thought/test",null,false,false,mood.id)
        val reference=Bitmap.createBitmap(180,160,Bitmap.Config.ARGB_8888)
        val first=Bitmap.createBitmap(180,160,Bitmap.Config.ARGB_8888)
        try {
            stamp.draw(app,Canvas(reference),0f,0f,null)
            sketch.draw(Canvas(first),180f,160f,0f)
            check(first.sameAs(reference)) { "Wrong stamp: ${mood.id}" }
        } finally { reference.recycle();first.recycle() }
        sketch
    }
    val frame=Bitmap.createBitmap(624,456,Bitmap.Config.ARGB_8888)
    val canvas=Canvas(frame)
    val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign=Paint.Align.CENTER
        color=0xff535b62.toInt()
        textSize=19f
    }
    val sequences=thoughtMoods.map { mutableSetOf<Int>() }
    try {
        ZipOutputStream(File(cache,"reading-frames.zip").outputStream()).use { zip ->
            for (n in 0 until 50) {
                canvas.drawColor(0xfff6f7f9.toInt())
                for ((index,mood) in thoughtMoods.withIndex()) {
                    val x=index%3*208
                    val y=index/3*228
                    canvas.save()
                    canvas.translate(x.toFloat(),y.toFloat())
                    sketches[index].draw(canvas,208f,182f,n*.08f)
                    canvas.drawText(mood.label,104f,197f,paint)
                    canvas.restore()
                    val pixels=IntArray(208*182)
                    frame.getPixels(pixels,0,208,x,y,208,182)
                    sequences[index].add(pixels.contentHashCode())
                }
                zip.putNextEntry(ZipEntry("$n.png"))
                check(frame.compress(Bitmap.CompressFormat.PNG,100,zip))
                zip.closeEntry()
            }
        }
        check(sequences.all{it.size>=20})
    } finally { frame.recycle() }
}
