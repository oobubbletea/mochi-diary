package com.localdiary.android

import android.graphics.*
import java.io.File

/** Only built-in illustrations and synthetic frames are used for the guide. */
internal fun renderGuideExtras(app: DiaryApplication) {
    val pen=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
        typeface=app.resources.getFont(R.font.oppo_sans_4)
        textSize=28f
        textAlign=Paint.Align.CENTER
        color=0xff37383b.toInt()
    }
    fun render(name:String,w:Int,h:Int,draw:Canvas.()->Unit){
        val bitmap=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888)
        try {
            bitmap.eraseColor(0xfffafafa.toInt())
            Canvas(bitmap).draw()
            val png=name.endsWith(".png")
            File(app.cacheDir,"show-$name").outputStream().use {
                check(bitmap.compress(if(png)Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG,94,it))
            }
        } finally { bitmap.recycle() }
    }
    val holidays=listOf(
        "元旦" to R.drawable.companion_dawn, "除夕" to R.drawable.companion_crackers,
        "春节" to R.drawable.companion_packet, "元宵节" to R.drawable.companion_tangyuan,
        "劳动节" to R.drawable.companion_helmet, "端午节" to R.drawable.companion_zongzi,
        "七夕" to R.drawable.companion_magpies, "中秋节" to R.drawable.companion_moon,
        "国庆节" to R.drawable.companion_national, "万圣夜" to R.drawable.companion_pumpkin,
        "ChatGPT 的生日" to R.drawable.companion_chat, "圣诞节" to R.drawable.companion_tree)
    render("holidays.jpg",1440,1032){
        holidays.forEachIndexed { i,(label,id) ->
            val sheet=BitmapFactory.decodeResource(app.resources,id)
            val frame=if(i==2) 63 else 16
            val x=frame%6*160
            val y=(frame/6%(sheet.height/142))*142
            save()
            translate(360f*(i%4),28f+322f*(i/4))
            drawBitmap(sheet,Rect(x,y,x+160,y+142),RectF(44f,0f,316f,241.4f),pen)
            drawText(label,180f,280f,pen)
            restore()
            sheet.recycle()
        }
    }
    render("years.jpg",1440,1220){
        for(i in 0..11) {
            val year=2027+i
            val friend=yearFriend(year)
            val cover=BitmapFactory.decodeResource(app.resources,friend.cover)
            save()
            translate(30f+232f*(i%6),34f+594f*(i/6))
            val page=RectF(0f,0f,210f,450f)
            save()
            clipPath(Path().apply { addRoundRect(page,18f,18f,Path.Direction.CW) })
            val margin=(cover.width-cover.height*420/900)/2
            drawBitmap(cover,Rect(margin,0,cover.width-margin,cover.height),page,pen)
            restore()
            drawText("$year · ${friend.animal}年",105f,509f,pen)
            restore()
            cover.recycle()
        }
    }
    val artist=MochiArtist()
    val album=AlbumFace()
    val cards=List(9){i->
        Bitmap.createBitmap(96,60,Bitmap.Config.ARGB_8888).also { b->
            val c=Canvas(b)
            c.drawColor(intArrayOf(0xffdce6eb.toInt(),0xfff7e0c7.toInt(),0xffe3dce8.toInt())[i%3])
            val p=Paint(Paint.ANTI_ALIAS_FLAG)
            p.color=0xfffff8e4.toInt()
            c.drawCircle(23f+3*i,21f,9f,p)
            p.color=if(i%2==0)0xff9dbab8.toInt() else 0xffa3b6c7.toInt()
            c.drawOval(-18f+i,27f,83f+i*2,76f,p)
        }
    }
    // A vertical strip of 60 frames, encoded at 12 fps by tools/guide-motion.cjs.
    listOf("typing","lamp","photos","rice","tea","rain").forEach { name ->
        render("$name.png",288,256*60){
            repeat(60){i->
                save()
                translate(0f,i*256f)
                clipRect(0f,0f,288f,256f)
                val t=i/12f
                when(name) {
                    "typing" -> artist.paint(this,288f,256f,Pose.Typing,t)
                    "lamp" -> artist.paint(this,288f,256f,Pose.DimLamp,t,true)
                    "rain" -> artist.paint(this,288f,256f,Pose.Typing,t,weather="storm")
                    "rice" -> artist.paint(this,288f,256f,Pose.Rice,t,special=true)
                    "tea" -> artist.paint(this,288f,256f,Pose.Pearls,t,special=true)
                    else -> {
                        translate(0f,20f)
                        album.paintStack(this,288f,223f,pen,cards,(1+t*4).coerceAtMost(9f),
                            t.beat(2.3f,3.1f,4.1f,4.95f),0f)
                    }
                }
                restore()
            }
        }
    }
    cards.forEach { it.recycle() }
}
