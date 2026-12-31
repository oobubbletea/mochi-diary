package com.localdiary.android

import android.app.Instrumentation
import android.graphics.*
import java.io.File

// Offline artwork export. Only runs from ArchiveChecks on the development emulator.
private class SpriteRig : MochiBrush() {
    private val actor=MochiArtist()

    fun layer(c:Canvas,name:String) = with(c) {
        when(name) {
            "ic_diary_mochi" -> {pillow();head();translate(283f,275f);phone()}
            "face" -> head()
            "mobile" -> {translate(283f,275f);phone()}
        }
    }

    fun frame(c:Canvas,id:String,i:Int,lampOn:Bitmap) = with(c) {
        val t=i/36f
        val meal=when(id){
            "rice"->Pose.Rice
            "coffee"->Pose.Hot
            "tea"->Pose.Pearls
            "juice"->Pose.Juice
            else->null
        }
        if(meal!=null){
            actor.paint(this,160f,142f,meal,6.6f*t)
            return@with
        }
        val lampScene=id=="lamp_switch"
        val reach=if(lampScene)t.beat(.14f,.41f,.61f,.88f) else 0f
        if(lampScene) {
            if(t>=.5f)drawBitmap(lampOn,0f,0f,null) else {
                save();translate(-17f,-23f);scale(.49f,.49f);lamp(0f);restore()
            }
            translate(42f,37f)
            scale(113f/160f,101f/142f)
        }
        val nap=if(id=="sleep")t.beat(.09f,.36f,.67f,.97f) else 0f
        val peek=if(id=="photo_look")t.beat(.01f,.13f,.88f,.995f) else 0f
        val tap=if(id=="typing")wave(t*5) else 0f
        val k=when(id){"sleep"->.59f; "photo_look"->.56f; else->.65f}
        translate(if(id=="photo_look")67f else 77f,102f*k+4f)
        scale(k,k);translate(-216f,-218f)
        pillow()
        head(y=3f*nap-wave(t)*1.1f,dx=10f*peek-10f*reach,dy=-18f*peek+4f*nap)
        val px=283f+6f*peek
        val py=275f+20f*peek+19f*nap
        save()
        translate(px,py);rotate(13f*nap+19f*peek)
        if(reach==0f)paw(-32f,6f-10*tap.coerceAtLeast(0f),16f)
        paw(32f,8f+10*tap.coerceAtMost(0f),-18f)
        phone()
        restore()
        if(reach>0f) {
            val x=px-32f-149*reach
            val y=py+6f-12*reach-18*wave(reach/2)
            if(x<154f)line(0xffcecece,16f){moveTo(x,y);quadTo(x+24f,y-6f,160f,251f)}
            paw(x,y,16f-30*reach)
        }
    }
}

internal fun Instrumentation.buildMochiResources() {
    val rig=SpriteRig()
    fun Bitmap.write(name:String){
        val format=if(name.endsWith(".png")) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.WEBP_LOSSLESS
        File(targetContext.cacheDir,name).outputStream().use {check(compress(format,85,it))}
        recycle()
    }
    for(part in listOf("ic_diary_mochi","face","mobile")){
        val b=Bitmap.createBitmap(432,432,Bitmap.Config.ARGB_8888)
        rig.layer(Canvas(b),part)
        if(part=="ic_diary_mochi"){
            val mask=Bitmap.createBitmap(432,432,Bitmap.Config.ARGB_8888)
            Canvas(mask).apply{drawBitmap(b,0f,0f,null);drawColor(Color.WHITE,PorterDuff.Mode.SRC_IN)}
            mask.write("ic_diary_mochi_monochrome.png")
        }
        b.write("$part.png")
    }
    val lamp=BitmapFactory.decodeResource(targetContext.resources,R.drawable.companion_desk_lamp)
    val tile=Bitmap.createBitmap(640,568,Bitmap.Config.ARGB_8888)
    val brush=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    for(id in listOf("idle","typing","sleep","photo_look","lamp_switch","rice","coffee","tea","juice")){
        val sheet=Bitmap.createBitmap(960,852,Bitmap.Config.ARGB_8888)
        val c=Canvas(sheet)
        for(i in 0..35){
            tile.eraseColor(Color.TRANSPARENT)
            val frame=Canvas(tile)
            frame.scale(4f,4f)
            rig.frame(frame,id,i,lamp)
            val x=i%6*160
            val y=i/6*142
            c.drawBitmap(tile,null,Rect(x,y,x+160,y+142),brush)
        }
        sheet.write("companion_$id.webp")
    }
    tile.recycle()
    lamp.recycle()
}

// Check every frame, then show representative frames from the installed resources.
internal fun Instrumentation.verifyMochiSheets() {
    val scenes=listOf(
        "icon 桌面图标 0","idle 靠着枕头 0","typing 陪你打字 9","sleep 偷偷犯困 18",
        "photo_look 抬头看照片 9","lamp_switch 凌晨开灯 19","rice 吃饭 7","coffee 咖啡 6",
        "tea 奶茶 13","juice 其他饮品 8","dawn 元旦 21","crackers 除夕 9",
        "packet 春节 11","tangyuan 元宵 14","helmet 劳动节 20","zongzi 端午 7",
        "magpies 七夕 28","moon 中秋 14","national 国庆节 20","pumpkin 万圣节 13",
        "tree 圣诞节 6","cake 生日 7","letter 纪念日 15","chat ChatGPT生日 12")
    val res=targetContext.resources
    val board=Bitmap.createBitmap(1008,1500,Bitmap.Config.ARGB_8888)
    val c=Canvas(board)
    c.drawColor(0xffeef0f2.toInt())
    val paint=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply{
        textSize=23f;textAlign=Paint.Align.CENTER
    }
    val clipped=mutableListOf<String>()
    for((i,entry) in scenes.withIndex()){
        val (id,name,frame)=entry.split(" ")
        val x=9f+(i%4)*250;val y=12f+(i/4)*247
        paint.color=Color.WHITE
        c.drawRoundRect(x,y,x+240,y+237,28f,28f,paint)
        paint.color=0xff424648.toInt()
        c.drawText(name,x+120f,y+210f,paint)
        if(id=="icon"){
            val b=BitmapFactory.decodeResource(res,R.drawable.ic_diary_mochi)
            c.drawBitmap(b,Rect(91,87,341,341),RectF(x+31,y+3,x+209,y+184),paint)
            b.recycle()
            continue
        }
        val resource=res.getIdentifier("companion_$id","drawable",targetContext.packageName)
        val b=BitmapFactory.decodeResource(res,resource)
        val count=if(id=="magpies" || id=="packet" || id=="chat")72 else 36
        check(b.width==960 && b.height==count/6*142){id}
        val data=IntArray(160*142)
        var edge=0
        for(f in 0 until count){
            b.getPixels(data,0,160,f%6*160,f/6*142,160,142)
            check(data.count{Color.alpha(it)>128}>1000){"Empty frame $id $f"}
            if((0..159).any{Color.alpha(data[it])>96||Color.alpha(data[141*160+it])>96} ||
               (0..141).any{Color.alpha(data[it*160])>96||Color.alpha(data[it*160+159])>96})edge++
        }
        if(edge>0)clipped+="$id $edge"
        val sx=frame.toInt()%6*160;val sy=frame.toInt()/6*142
        c.drawBitmap(b,Rect(sx,sy,sx+160,sy+142),RectF(x+24,y+8,x+216,y+178.4f),paint)
        b.recycle()
    }
    File(targetContext.cacheDir,"round-all.png").outputStream().use {check(board.compress(Bitmap.CompressFormat.PNG,100,it))}
    board.recycle()
    check(clipped.isEmpty()){"Frame edges: $clipped"}
}
