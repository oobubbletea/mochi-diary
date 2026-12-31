package com.localdiary.android

import android.app.Instrumentation
import android.graphics.*
import java.io.File

// Draw the same paths and sprite frames as the app, without needing any personal records or photos.
internal fun Instrumentation.renderLittleMoments() {
    val dir=targetContext.cacheDir
    val artist=MochiArtist()
    val saved=SaveArtist()
    val album=AlbumFace()
    val sheets=listOf(R.drawable.companion_packet,R.drawable.companion_cake,R.drawable.companion_moon,
        R.drawable.companion_tree,R.drawable.companion_chat).map{ BitmapFactory.decodeResource(targetContext.resources,it) }
    val labels=listOf("手机差点滑了","把灯调暗一点","凌晨补记后","脸上有粒米","珍珠卡住了","被照片埋住",
        "多抱一会儿","躲进红包","吹蜡烛","偷吃一口月饼","晃晃小挂件","靠在一起")
    val photos=List(9){i->
        Bitmap.createBitmap(90,54,Bitmap.Config.ARGB_8888).also { b->
            val c=Canvas(b)
            c.drawColor(intArrayOf(0xffdce6eb.toInt(),0xfff7e0c7.toInt(),0xffd4dedd.toInt())[i%3])
            val brush=Paint(Paint.ANTI_ALIAS_FLAG)
            brush.color=0xfffdf8e4.toInt()
            c.drawCircle(23f+3*i,21f,9f,brush)
            brush.color=if(i%2==0)0xff9dbab8.toInt() else 0xffa3b6c7.toInt()
            c.drawOval(-18f+i,27f,83f+i*2,76f,brush)
        }
    }
    val stamp=floatArrayOf(1.44f,1.1f,2f,2.16f,3.17f,3.95f,2.3f,5.24f,1.93f,1.57f,.64f,1.45f)
    val pen=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { textAlign=Paint.Align.CENTER;textSize=22f }
    fun draw(c:Canvas,seconds:Float?) {
        c.drawColor(0xffeef0f2.toInt())
        labels.forEachIndexed { i,label->
            val t=seconds?:stamp[i]
            c.save()
            c.translate(18f+232*(i%3),14f+239*(i/3))
            pen.color=Color.WHITE
            c.drawRoundRect(0f,0f,220f,228f,30f,30f,pen)
            pen.color=0xff444749.toInt()
            c.drawText(label,110f,202f,pen)
            c.translate(6f,-1f)
            when(i) {
                0->artist.paint(c,208f,185f,Pose.Catch,t)
                1->artist.paint(c,208f,185f,Pose.DimLamp,t,true)
                2->saved.paint(c,208f,185f,t+.46f,1.1f,false,false)
                3->artist.paint(c,208f,185f,Pose.Rice,t,special=true)
                4->artist.paint(c,208f,185f,Pose.Pearls,t,special=true)
                5->{
                    c.translate(10f,16f)
                    album.paintStack(c,208f,161f,pen,photos,9f,t.beat(2.5f,3.35f,4.6f,5.45f),t.beat(1f,1.43f,2.02f,2.5f))
                }
                6->artist.paint(c,208f,185f,Pose.HugPhoto,t,photo=photos.last(),special=true)
                else->{
                    val sprite=sheets[i-7]
                    val frame=(t*12).toInt()%(sprite.height/142*6)
                    val sx=frame%6*160
                    val sy=frame/6*142
                    c.drawBitmap(sprite,Rect(sx,sy,sx+160,sy+142),RectF(0f,0f,208f,185f),pen)
                }
            }
            c.restore()
        }
    }
    val poster=Bitmap.createBitmap(720,976,Bitmap.Config.ARGB_8888)
    draw(Canvas(poster),null)
    File(dir,"little.png").outputStream().use{check(poster.compress(Bitmap.CompressFormat.PNG,100,it))}
    poster.recycle()
    renderCanvasMovie(File(dir,"little.mp4"),720,976,20,132){c,i->draw(c,i/20f)}
    (photos+sheets).forEach{it.recycle()}
}
