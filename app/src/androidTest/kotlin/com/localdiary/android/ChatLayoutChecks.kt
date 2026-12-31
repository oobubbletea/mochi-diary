package com.localdiary.android

import android.content.res.AssetManager
import android.graphics.*
import com.localdiary.android.data.Person
import java.io.ByteArrayOutputStream

private fun desktopChat(round:Boolean, sidebar:Boolean, dark:Boolean, names:Boolean):Bitmap {
    val pane=if(sidebar) 420 else 0
    val bitmap=Bitmap.createBitmap(pane+940,760,Bitmap.Config.ARGB_8888)
    val c=Canvas(bitmap)
    val p=Paint(Paint.ANTI_ALIAS_FLAG)
    c.drawColor(if(dark)0xff111111.toInt() else 0xfff5f5f5.toInt())
    if(sidebar) {
        p.color=Color.rgb(227,227,227)
        c.drawRect(0f,0f,pane.toFloat(),760f,p)
        p.color=Color.DKGRAY
        c.drawRect(0f,0f,66f,760f,p)
        for(y in 90..700 step 80) {
            p.color=Color.rgb(125,175,206)
            c.drawRoundRect(78f,y.toFloat(),120f,y+42f,6f,6f,p)
            p.color=Color.BLACK
            p.textSize=17f
            c.drawText("无关会话",137f,y+19f,p)
        }
    }
    p.color=Color.GRAY
    p.textSize=17f
    c.drawText("聊天窗口",pane+24f,39f,p)
    c.drawText("15:40",pane+455f,82f,p)
    c.drawLine(pane.toFloat(),648f,bitmap.width.toFloat(),648f,p)
    val avatarSheet=groupSample(names=false,radius=0f)
    fun bubble(message:String,top:Int,nick:String,kind:Int){
        val mine=kind==2
        val x=if(mine) bitmap.width-66 else pane+26
        val t=if(names && !mine)top-21 else top
        val from=when(kind){0->Rect(28,200,124,296);1->Rect(28,400,124,496);else->Rect(836,590,932,686)}
        c.save()
        if(round)c.clipPath(Path().apply{addCircle(x+20f,t+20f,20f,Path.Direction.CW)})
        c.drawBitmap(avatarSheet,from,Rect(x,t,x+40,t+40),Paint(Paint.FILTER_BITMAP_FLAG))
        c.restore()
        val lines=message.split('\n')
        val width=lines.maxOf{it.length}*17f+26f
        val left=if(mine)x-12f-width else x+52f
        if(t!=top){
            p.color=Color.GRAY;p.textSize=14f
            c.drawText(nick,left,top-7f,p)
        }
        p.color=if(mine)0xff95ec69.toInt() else if(dark)0xff2b2b2b.toInt() else Color.WHITE
        c.drawRoundRect(left,top.toFloat(),left+width,top+42f+(lines.size-1)*25,6f,6f,p)
        val edge=if(mine)left+width else left
        c.drawPath(Path().apply{
            moveTo(edge,top+13f);lineTo(edge+if(mine)5 else -5,top+18f);lineTo(edge,top+23f);close()
        },p)
        p.color=if(!mine && dark)Color.WHITE else Color.BLACK
        p.textSize=17f
        lines.forEachIndexed{i,s->c.drawText(s,left+13,top+27f+25*i,p)}
    }
    bubble("明天一起去海边吗",140,"小夏",0)
    bubble("我带相机",240,"阿禾",1)
    bubble("好呀",330,"",2)
    bubble("我想拍日落\n一起去吧",440,"小夏",0)
    bubble("那我们早点去",565,"阿禾",1)
    avatarSheet.recycle()
    return bitmap
}

internal suspend fun checkChatLayouts(assets:AssetManager){
    // Version-one fixture: a 10x10 checkerboard with grey levels 60 and 180.
    val old=checkNotNull(ChatAvatarKey.read("1:2026-12-24:eHh4PDw8paWlpaWWlpaWVlpaWlpqaWlpaaWlpaWllpaWllZaWlpaamlpaWmlpaWlpZmZ"))
    val grid=IntArray(100){if((it%10+it/10)%2==0)0xff3c3c3c.toInt() else 0xffb4b4b4.toInt()}
    val center=checkNotNull(ChatAvatarKey.fromGrid(grid))
    check(old.similar(center) && center.similar(old))
    grid.indices.filterNot { it in ChatAvatarKey.interior }.forEach { grid[it]=Color.WHITE }
    check(center.encode()==ChatAvatarKey.fromGrid(grid)?.encode())
    val faint=desktopChat(false,true,false,false)
    try {
        val canvas=Canvas(faint)
        val p=Paint().apply { color=0xfffafafa.toInt() }
        canvas.drawRect(446f,240f,486f,280f,p)
        canvas.drawRect(faint.width-66f,330f,faint.width-26f,370f,p)
        val rows=readChatScreen(faint,assets)
        check(rows.size==5 && rows[1].line.text=="我带相机" && rows[2].line.mine && rows[2].line.text=="好呀"){"faint: $rows"}
        val unknown=groupSpeakers(faint,rows).speakers.single{1 in it.indices}
        check(unknown.key==null && unknown.indices==listOf(1))
    } finally { faint.recycle() }
    val profiles=mutableListOf<List<Person>>()
    suspend fun checkImage(tag:String,image:Bitmap,desktop:Boolean,names:Boolean){
        try {
            val bubbles=screenshotBubbles(image)
            check(bubbles.size==if(desktop)5 else 6){"$tag $bubbles"}
            val rows=readChatScreen(image,assets)
            val debug={ "$tag: "+rows.joinToString { "${it.line.text} ${it.nick} ${it.box} ${it.avatar}" } }
            check(rows.size==if(desktop)5 else 6){debug()}
            check(rows.map{it.line.mine}==rows.indices.map{it==2}){debug()}
            check(rows.map{it.nick}==List(rows.size){if(!names||it==2)null else if(it==1||it==4)"阿禾" else "小夏"}){debug()}
            if(desktop)check(rows[3].line.text=="我想拍日落一起去吧"){debug()}
            val scan=groupSpeakers(image,rows)
            check(scan.speakers.size==2 && scan.speakers[0].indices==if(desktop)listOf(0,3) else listOf(0,3,5)){debug()}
            val keys=scan.speakers.map{checkNotNull(it.key){debug()}}
            val persons=keys.mapIndexed{i,k->Person("$i","人物$i",chatAvatars=listOf(k.encode()))}
            for((index,people) in (profiles+listOf(persons)).withIndex()){
                check(scan.suggestions(people).map{it?.id}==listOf("0","1")){"match from $index "+debug()}
                val reverse=ChatScan(emptyList(),people.map{ScanSpeaker(null,null,emptyList(),ChatAvatarKey.read(it.chatAvatars.single()))})
                check(reverse.suggestions(persons).map{it?.id}==listOf("0","1")){"reverse $index "+debug()}
            }
            profiles+=persons
            scan.speakers.forEach{it.avatar?.recycle()}
        } finally { image.recycle() }
    }
    val original=desktopChat(true,false,false,true)
    val bytes=ByteArrayOutputStream().also{original.compress(Bitmap.CompressFormat.JPEG,92,it)}.toByteArray()
    original.recycle()
    checkImage("desktop-jpeg",BitmapFactory.decodeByteArray(bytes,0,bytes.size),true,true)
    checkImage("phone-square",groupSample(radius=0f),false,true)
    checkImage("phone-round",groupSample(true,false,48f),false,false)
    checkImage("desktop-round",desktopChat(true,true,false,false),true,false)
    checkImage("desktop-square",desktopChat(false,false,true,true),true,true)
}
