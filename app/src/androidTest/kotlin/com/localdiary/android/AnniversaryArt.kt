package com.localdiary.android

import android.app.Instrumentation
import android.graphics.*
import java.io.File

@Suppress("DEPRECATION")
internal fun Instrumentation.renderAnniversaries(){
    val dir=targetContext.cacheDir
    val artist=AnniversaryArtist()
    val names=AnniversaryStyle.entries.map{it.label}
    val key=listOf(15,15,17,15,13,17,17,17,13,15,29,18)
    val strip=Bitmap.createBitmap(8*224,12*198,Bitmap.Config.ARGB_8888)
    val sheet=Canvas(strip)
    sheet.drawColor(Color.WHITE)
    val cover=Bitmap.createBitmap(1140,815,Bitmap.Config.ARGB_8888)
    val page=Canvas(cover)
    page.drawColor(0xffeff0f2.toInt())
    val pen=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    pen.typeface=targetContext.resources.getFont(R.font.oppo_sans_4)
    pen.textAlign=Paint.Align.CENTER
    pen.textSize=27f
    fun save(b:Bitmap,n:String,web:Boolean=false){
        File(dir,n).outputStream().use{check(b.compress(if(web)Bitmap.CompressFormat.WEBP_LOSSLESS else Bitmap.CompressFormat.PNG,100,it))}
    }
    for(i in names.indices){
        val b=if(i==2)BitmapFactory.decodeResource(targetContext.resources,R.drawable.companion_letter)
            else Bitmap.createBitmap(960,852,Bitmap.Config.ARGB_8888)
        if(i!=2){
            val c=Canvas(b)
            for(j in 0..35){
                c.save()
                c.translate((j%6)*160f,(j/6)*142f)
                c.scale(.5f,.5f)
                artist.paint(c,AnniversaryStyle.entries[i],j/36f)
                c.restore()
            }
            save(b,"annual-$i.webp",true)
        }
        val left=18f+280*(i%4)
        val top=18f+265*(i/4)
        pen.color=Color.WHITE
        page.drawRoundRect(left,top,left+264f,top+249f,30f,30f,pen)
        fun src(j:Int)=Rect(j%6*160,j/6*142,j%6*160+160,j/6*142+142)
        page.drawBitmap(b,src(key[i]),RectF(left+26,top+8,left+238,top+196),pen)
        pen.color=0xff393c41.toInt()
        page.drawText(names[i],left+132,top+225,pen)
        listOf(0,6,10,14,17,21,26,30).forEachIndexed { p,j->
            sheet.drawBitmap(b,src(j),Rect(p*224,i*198,p*224+223,i*198+198),pen)
        }
        val pix=IntArray(b.width*b.height)
        b.getPixels(pix,0,b.width,0,0,b.width,b.height)
        val edge=pix.indices.count { p->(p%160==0||p%160==159||p/b.width%142==0||p/b.width%142==141)&&pix[p] ushr 24>20 }
        if(i!=2)check(edge==0){"$i has $edge pixels at frame boundary"}
        b.recycle()
    }
    save(cover,"annual-cover.png")
    save(strip,"annual-audit.png")
    cover.recycle();strip.recycle()
}

