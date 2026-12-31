package com.localdiary.android

import android.app.Instrumentation
import android.graphics.*
import com.localdiary.android.data.DrinkTemperature
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

// Offline illustration gallery. Only procedural props, no diary content or device media.
internal fun Instrumentation.renderPocketGallery() {
    buildMochiResources()
    val actor=MochiArtist()
    val album=AlbumFace()
    val done=SaveArtist()
    val annual=AnniversaryArtist()
    val pen=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    val prints=List(10) { j ->
        Bitmap.createBitmap(160,94,Bitmap.Config.ARGB_8888).also { b->
            val c=Canvas(b)
            c.drawColor(listOf(0xffa5c5d5,0xffefc2a8,0xffc6c4d9,0xfff0d9aa)[j%4].toInt())
            pen.color=0xfffff3c5.toInt();c.drawCircle(108f-j*6,36f,14f,pen)
            pen.color=0xff6d9b84.toInt();c.drawCircle(48f+j*10,127f,81f,pen)
            pen.color=0xff7896a5.toInt();c.drawCircle(9f,128f,69f,pen)
        }
    }
    ZipOutputStream(File(targetContext.cacheDir,"pocket-art.zip").outputStream().buffered()).use { zip ->
        for(id in listOf("idle","typing","sleep","photo_look","lamp_switch","rice","coffee","tea","juice")){
            val file=File(targetContext.cacheDir,"companion_$id.webp")
            zip.putNextEntry(ZipEntry(file.name));file.inputStream().use { it.copyTo(zip) };zip.closeEntry()
        }
        fun render(id:String,draw:(Canvas,Float)->Unit) {
            val b=Bitmap.createBitmap(1152,1020,Bitmap.Config.ARGB_8888)
            val c=Canvas(b)
            repeat(36) { i ->
                c.save(); c.translate(192f*(i%6),170f*(i/6));c.clipRect(0f,0f,192f,170f)
                draw(c,i/36f)
                c.restore()
            }
            zip.putNextEntry(ZipEntry("$id.webp"))
            check(b.compress(Bitmap.CompressFormat.WEBP_LOSSLESS,100,zip));zip.closeEntry();b.recycle()
        }
        for(p in Pose.entries)render(p.name) { c,u ->
            val length=when(p) {
                Pose.Falling,Pose.Nap->10.4f
                Pose.Open,Pose.Wake,Pose.Erase->2.4f
                Pose.Stretch,Pose.Sneeze,Pose.Catch,Pose.Fast,Pose.Typing,Pose.Single->3.6f
                Pose.FightSleep,Pose.DimLamp,Pose.Pat,Pose.HugPhoto->4.6f
                Pose.Rice,Pose.Hot,Pose.Iced,Pose.Pearls,Pose.Juice,Pose.PlainCoffee,Pose.Thinking->6.6f
                else->7.6f
            }
            actor.paint(c,192f,170f,p,u*length,p in listOf(Pose.Late,Pose.Falling,Pose.DimLamp),
                special=p==Pose.HugPhoto,photo=prints[0])
        }
        for (id in listOf("RiceSpecial","TeaSpecial","HotTea","IceTea","Familiar","Switch")) render(id){c,u ->
            val t=u*6.6f
            val p=when(id) {
                "RiceSpecial"->Pose.Rice
                "Familiar"->Pose.Hot
                "Switch"->if(t<2.08f)Pose.Hot else Pose.Juice
                else->Pose.Pearls
            }
            actor.paint(c,192f,170f,p,if(id=="Switch"&&t>=2.08f)t-2.08f else t,
                lift=if(id=="Switch")1f-t.beat(1.58f,2.06f,2.10f,2.64f) else 1f,
                lean=if(id=="Familiar")t.beat(.2f,.85f,1.81f,2.52f) else 0f,
                special=id.endsWith("Special"),
                temperature=when(id){"HotTea"->DrinkTemperature.Hot;"IceTea"->DrinkTemperature.RegularIce;else->null})
        }
        for(night in listOf(false,true))render(if(night)"Goodnight" else "Saved") {c,u->
            val t=.16f+u*2.15f
            done.paint(c,192f,170f,t,(t-.68f).coerceIn(0f,if(night)1.26f else .91f),night)
        }
        for(bury in listOf(false,true))render(if(bury)"Hide" else "Stack"){c,u->
            val layers=1f+9f*u.beat(.01f,.38f,.85f,1f)
            c.translate(0f,10f)
            album.paintStack(c,192f,148f,pen,prints.take(kotlin.math.ceil(layers).toInt()),layers,
                u.beat(if(bury).60f else .45f,.71f,.8f,.94f),if(bury)u.beat(.39f,.49f,.54f,.61f) else 0f)
        }
        for(style in AnniversaryStyle.entries)if(style!=AnniversaryStyle.Letter)render("an_"+style.key){c,u->
            c.scale(.6f,.59859f);annual.paint(c,style,u)
        }
    }
}

