package com.localdiary.android

import android.content.Context
import android.graphics.*
import android.text.TextPaint
import android.text.TextUtils

/** Draw at export resolution. The editor previews the very same bitmap. */
internal fun Context.drawLifeYear(d:LifeYear,names:Boolean):Bitmap {
    val out=Bitmap.createBitmap(1080,2460,Bitmap.Config.ARGB_8888)
    val c=Canvas(out)
    val ink=0xff273d49.toInt()
    val slate=0xff50687b.toInt()
    val mint=0xff508675.toInt()
    val white=Color.WHITE
    val gold=0xffffd17a.toInt()
    val sky=0xffdceef8.toInt()
    val night=0xff2d4160.toInt()
    val paper=0xfffbfaf6.toInt()
    val font=resources.getFont(R.font.oppo_sans_4)
    val serif=resources.getFont(R.font.noto_serif_sc)
    val paint=Paint(Paint.ANTI_ALIAS_FLAG)
    fun text(s:Any,x:Int,y:Int,size:Int,color:Int=ink,bold:Boolean=false,center:Boolean=false,book:Boolean=false,width:Int=1000) {
        val t=TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface=if(book)serif else font
            isFakeBoldText=bold
            textSize=size.toFloat()
            this.color=color
            textAlign=if(center)Paint.Align.CENTER else Paint.Align.LEFT
        }
        val line=s.toString().replace(Regex("\\s+")," ")
        if(t.measureText(line)>width)t.textSize=maxOf(size*.72f,size*width/t.measureText(line))
        c.drawText(TextUtils.ellipsize(line,t,width.toFloat(),TextUtils.TruncateAt.END).toString(),x.toFloat(),y.toFloat(),t)
    }
    fun dot(x:Int,y:Int,r:Int,color:Int) {paint.color=color;c.drawCircle(x.toFloat(),y.toFloat(),r.toFloat(),paint)}
    fun rect(x:Int,y:Int,w:Int,h:Int,r:Int,color:Int){
        paint.color=color;c.drawRoundRect(x.toFloat(),y.toFloat(),(x+w).toFloat(),(y+h).toFloat(),r.toFloat(),r.toFloat(),paint)
    }
    fun shape(color:Int, draw:Path.()->Unit){paint.color=color;c.drawPath(Path().apply(draw),paint)}
    fun glint(x:Int,y:Int,r:Int,color:Int=gold){
        c.save();c.translate(x.toFloat(),y.toFloat());c.scale(r.toFloat(),r*1.16f)
        shape(color){moveTo(0f,-1f);quadTo(.12f,-.12f,1f,0f);quadTo(.12f,.12f,0f,1f);quadTo(-.12f,.12f,-1f,0f);quadTo(-.12f,-.12f,0f,-1f)}
        c.restore()
    }
    fun sprite(id:Int,x:Int,y:Int,w:Int,frame:Int=0)=paintSprite(c,id,RectF(x.toFloat(),y.toFloat(),x+w.toFloat(),y+w*.8875f),frame)
    c.drawColor(paper)
    rect(0,0,1080,513,0,sky)
    for(i in 0..10)dot(i*112-15,510,79+(i%3)*13,paper)
    rect(70,72,338,61,32,white)
    text("MY YEAR   /   01 – 12",239,113,25,slate,true,true,width=292)
    text(d.year,64,307,178,ink,true)
    shape(gold){moveTo(72f,395f);quadTo(260f,387f,550f,392f);lineTo(542f,410f);quadTo(247f,402f,72f,414f)}
    text("我的生活手记",70,401,78,ink,true,book=true)
    dot(812,248,172,0xfff5fbff.toInt())
    requireNotNull(androidx.core.content.res.ResourcesCompat.getDrawable(resources,yearFriend(d.year).image,null)).apply {
        setBounds(565,96,1059,400)
        draw(c)
    }
    glint(636,144,28);glint(582,192,15,white);glint(1010,354,19);dot(559,278,9,white)
    text(if(d.days==1)"${d.busiest?.monthValue} 月 ${d.busiest?.dayOfMonth} 日" else "这一年记了 ${d.days} 天",540,563,50,ink,true,true,book=true)
    val types=listOf("篇日记","条碎碎念","次吃喝")
    val visible=types.indices.filter { d.counts[it]>0 }
    visible.forEachIndexed { slot,i->
        val label=types[i]
        val x=540+(2*slot+1-visible.size)*486/visible.size
        text(d.counts[i],x,691,91,ink,true,true,width=290)
        text(label,x,749,36,slate,center=true)
        if(slot<visible.lastIndex)rect(x+486/visible.size,626,2,104,1,0xffd6dedf.toInt())
    }
    val green=0xffe3f0e9.toInt()
    rect(56,815,968,437,54,green)
    text("每月记录天数",110,901,46,ink,true)
    text(if(d.days==1) "这天是星期"+"一二三四五六日"[(d.busiest?.dayOfWeek?.value ?: 1)-1] else "共 ${d.months.count { it>0 }} 个月有记录",110,957,33,mint)
    d.moods.forEachIndexed{i,m->paintMood(c,m,684+91*i,858,88)}
    val peak=d.months.max()
    d.months.forEachIndexed {i,n->
        val x=142+72*i
        val h=if(n==0)7 else 22+n*110/peak.coerceAtLeast(1)
        val high=n==peak && n>0
        rect(x-20,1157-h,40,h,20,if(high)mint else if(n==0)0xffb8d3cb.toInt() else 0xff95bfaf.toInt())
        if(high)text(n,x,1140-h,29,mint,true,true)
        text(i+1,x,1210,28,slate,center=true)
    }
    val cream=0xffffebce.toInt()
    c.save();c.rotate(-1.6f,540f,1468f)
    rect(65,1310,950,322,38,cream)
    for(i in 0..25)dot(100+i*35,1632,10,paper)
    for(i in 0..12)rect(666,1330+i*22,3,11,1,0xffd6b38b.toInt())
    dot(666,1310,17,paper);dot(666,1632,17,paper)
    val favorite=d.drink
    if(d.counts[2]>0) {
        text(if(favorite!=null)"点得最多   ·   ${favorite.count} 次" else if (d.drinks>0) "饮品" else "吃饭",119,1393,36,0xff946441.toInt(),true)
        text(favorite?.name ?: if (d.drinks>0) "共 ${d.drinks} 杯" else "共 ${d.counts[2]} 次",116,1493,65,ink,true,book=true,width=508)
        text(if(d.drinks>0)DrinkType.entries.joinToString("  ·  "){it.label+" "+(d.byDrink[it]?:0)+" 杯"} else "有 ${d.foodDays} 天记了吃喝",118,1570,33,slate,width=514)
        val diningArt=when(d.favoriteType) {
            DrinkType.Coffee -> R.drawable.companion_coffee
            DrinkType.MilkTea -> R.drawable.companion_tea
            else -> if(d.drinks>0) R.drawable.companion_juice else R.drawable.companion_rice
        }
        sprite(diningArt,686,1324,317,6)
    } else if(d.days==1 && d.moods.isNotEmpty()) {
        text("那天的心情",119,1393,36,0xff946441.toInt(),true)
        text(d.moods.joinToString("、"){ it.label },116,1493,65,ink,true,book=true,width=508)
        sprite(R.drawable.companion_idle,686,1324,317)
    } else {
        text(if(d.days==1)"记录日期" else "记录最多的一天",119,1393,36,0xff946441.toInt(),true)
        text(d.busiest?.let{"${it.monthValue} 月 ${it.dayOfMonth} 日"}.orEmpty(),116,1493,65,ink,true,book=true)
        text("当天共 ${d.busiestCount} 条记录",118,1570,33,slate,width=514)
        sprite(R.drawable.companion_idle,686,1324,317)
    }
    glint(736,1389,18,white);glint(964,1363,12,white);c.restore()
    sprite(R.drawable.companion_letter,60,1640,323)
    val p=d.friend
    val who=if(names && p!=null)p.person.name else null
    text(if(who!=null)"最常写到的人" else if(p!=null)"这一年写到过" else if(d.firsts.isEmpty())"一共写了" else "那些第一次",409,1748,38,slate)
    text(who ?: if(p!=null)"${d.friends} 个人" else if(d.firsts.isEmpty())"${d.counts.sum()} 条" else "${d.firsts.size} 项",407,1839,67,ink,true,book=true,width=578)
    text(when { who!=null -> "${p!!.records.size} 条记录里都提到了你"
        p!=null -> "有个人，我提了 ${p.records.size} 次"
        else -> "" },409,1909,34,slate,width=600)
    shape(night){moveTo(0f,2010f);cubicTo(350f,1900f,740f,2070f,1080f,1960f);lineTo(1080f,2460f);lineTo(0f,2460f);close()}
    dot(927,2071,45,0xffffdf99.toInt());dot(949,2052,42,night)
    listOf(91 to 2072,561 to 2046,694 to 2145,838 to 2076,990 to 2238,584 to 2326,385 to 2384,77 to 2356).forEachIndexed{i,(x,y)->glint(x,y,if(i%3==0)18 else 10,if(i%2==0)gold else white)}
    text(if(d.nights>0)"过了零点" else "先写到这儿",110,2185,55,white,true,book=true,width=514)
    text(if(d.nights>0)"还写了 ${d.nights} 篇日记" else "",110,2265,43,white,book=true,width=542)
    text("晚安，${d.year}。",110,2392,33,0xffc6d9ea.toInt())
    paintSticker(c,R.drawable.companion_desk_lamp,624,2053,364)
    sprite(R.drawable.companion_sleep,720,2145,261,9)
    return out
}
