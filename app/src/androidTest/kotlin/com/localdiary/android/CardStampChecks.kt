package com.localdiary.android

import com.localdiary.android.data.DrinkTemperature
import com.localdiary.android.data.FoodDetails
import com.localdiary.android.data.FoodKind
import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo as Node
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.ui.Modifier
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.runBlocking

internal fun Instrumentation.verifyCardStamps() = runBlocking {
    val app=targetContext.applicationContext as DiaryApplication
    fun save(name:String,bmp:Bitmap) {
        File(app.cacheDir,"share-$name.png").outputStream().use { check(bmp.compress(Bitmap.CompressFormat.PNG,100,it)) }
        bmp.recycle()
    }
    val day=LocalDate.of(2026,11,22)
    val key="thought/demo"
    val memo="本来都走过了。听见身后有一声很小的喵，又倒着走了七八步。"
    val moods=listOfNotNull(thoughtMood("happy"))
    val note=CardContent(memo,emptyList(),day.format(fullDateFormat),null,moods,true,emptyList(),null,
        cardStamp(key,day,false,false,"happy"))
    check(note.stamp.design==CardDesign.MomentHappy)
    save("new-memo",app.cardBitmap(note))
    val song=WorkNote(WorkKind.Song,"日落大道","梁博")
    val listening=note.copy(text=withWork(song,"听到第二遍的时候，太阳刚好落下去。"),
        moods=emptyList(),place=null,portrait=true,stamp=cardStamp(key,day,false,false,null,work=song.kind))
    val portrait=app.cardBitmap(listening)
    check(portrait.width==1080 && portrait.height==1920)
    val hidden=coveredCopy(portrait,listOf(androidx.compose.ui.geometry.Rect(8f,9f,1070f,650f)))
    check(hidden.getPixel(500,400)==0xff41454c.toInt() && portrait.getPixel(500,400)!=hidden.getPixel(500,400))
    hidden.recycle()
    save("portrait-song",portrait)
    val longNote=(1..90).joinToString("\n"){"第${it}天，${memo}"}
    val parts=app.cardPages(note.copy(text=longNote,portrait=true))
    check(parts.size>=3 && parts.joinToString(""){it.text}==longNote)
    check(parts.all{it.portrait && it.total==parts.size} && parts.drop(1).none{it.date!=null || it.place!=null})
    val last=app.cardBitmap(parts.last())
    check(last.height==1920)
    last.recycle()
    val chatDay=day.minusDays(1)
    val messages=listOf(ChatLine(false,"明天早点出门吧"),ChatLine(true,"好，几点？"),
        ChatLine(false,"十一点半？"),ChatLine(true,"我也正想说这个"))
    val chat=note.copy(text="我俩对「早起」的理解一直很一致。",date=chatDay.format(fullDateFormat),
        moods=resolveDiaryMoods(listOf("happy")),chat=messages,stamp=cardStamp("diary/demo",chatDay,false,true,"happy"))
    check(chat.stamp.design==CardDesign.ChatHappy)
    save("new-chat",app.cardBitmap(chat))
    save("portrait-chat",app.cardBitmap(chat.copy(portrait=true)))
    // A mask on the main photograph must not leave a second copy in the corner stamp.
    val marker=Bitmap.createBitmap(360,240,Bitmap.Config.ARGB_8888)
    marker.eraseColor(android.graphics.Color.RED)
    val bytes=java.io.ByteArrayOutputStream().use{stream->
        marker.compress(Bitmap.CompressFormat.PNG,100,stream)
        stream.toByteArray()
    }
    marker.recycle()
    val redRef=bytes.inputStream().use{app.photos.importOriginal(it)}
    try {
        for(tall in listOf(false,true)) {
            val image=app.cardBitmap(note.copy(text="",date=null,moods=emptyList(),photos=listOf(redRef),
                stamp=CardStamp(CardDesign.Photo),portrait=tall))
            check(android.graphics.Color.red(image.getPixel(500,if(tall)810 else 310))>230)
            val masked=coveredCopy(image,listOf(androidx.compose.ui.geometry.Rect(0f,0f,1080f,image.height-230f)))
            val area=IntArray(1080*230)
            masked.getPixels(area,0,1080,0,masked.height-230,1080,230)
            check(area.none{android.graphics.Color.red(it)>230 && android.graphics.Color.blue(it)<20 && android.graphics.Color.green(it)<20})
            masked.recycle()
            image.recycle()
        }
    } finally {app.photos.remove(redRef)}
    val lake=File(app.cacheDir,"share-example-river.jpg")
    if(lake.exists()) {
        val ref=lake.inputStream().use {app.photos.importOriginal(it)}
        try {
            val story=note.copy(text="坐在湖边吃了一个橘子。剥完皮再抬头，对岸那排树就亮起来了。\n拍了好多张，还是最喜欢第一张。",
                photos=listOf(ref),date=day.minusDays(7).format(fullDateFormat),place="湖边",
                moods=resolveDiaryMoods(listOf("calm","content")),stamp=cardStamp("diary/demo",day.minusDays(7),true,false,"calm"))
            check(story.stamp.design==CardDesign.Photo)
            save("new-story",app.cardBitmap(story))
        } finally {app.photos.remove(ref)}
    }
    val holiday=cardStamp(key,LocalDate.of(2026,12,25),false,false,null)
    check(holiday.sheet==R.drawable.companion_tree)
    check(cardStamp(key,null,false,false,null).sheet==null)
    check(cardStamp(key,null,false,false,"tired").design==CardDesign.MomentTired)
    check(cardStamp(key,null,false,false,null,"rain").weather=="rain")
    fun mealStamp(order:FoodDetails)=cardStamp("food/demo",day,false,false,null,meal=order)
    val meal=FoodDetails(foodKind=FoodKind.Meal)
    val coffee=FoodDetails(foodKind=FoodKind.Drink,drinkName="燕麦拿铁")
    val tea=coffee.copy(drinkName="珍珠奶茶")
    val home=tea.copy(drinkName="桂花乌龙",drinkCategory=DrinkType.Other.name)
    check(mealStamp(meal).design==CardDesign.FoodMeal)
    for (temp in DrinkTemperature.entries + listOf(null)) {
        check(mealStamp(coffee.copy(drinkTemperature=temp)).design==CardDesign.FoodCoffee)
        check(mealStamp(tea.copy(drinkTemperature=temp)).design==CardDesign.FoodMilkTea)
        check(mealStamp(home.copy(drinkTemperature=temp)).design==CardDesign.FoodOther)
    }
    check(mealStamp(coffee.copy(drinkCategory="Other")).design==CardDesign.FoodOther)
    check(cardStamp("food/demo",day,true,false,null,meal=home)==mealStamp(home))
    check(cardStamp("diary/demo",day,true,true,null).design==CardDesign.ChatOrdinary)
    check(cardStamp("diary/demo",day,true,false,null).design==CardDesign.Photo)
    check(cardStamp(key,day,false,false,null).design==CardDesign.MomentOrdinary)
    check(cardStamp("diary/demo",day,false,false,null).design==CardDesign.DiaryOrdinary)
    val gallery=Bitmap.createBitmap(1200,1080,Bitmap.Config.ARGB_8888)
    gallery.eraseColor(-1)
    val canvas=Canvas(gallery)
    val stamps=buildList {
        for (chatType in listOf(false,true)) {
            for (m in diaryMoods.map {it.id} + listOf(null)) {
                val item=cardStamp("diary/demo",day,false,chatType,m)
                check(item.design.group==(if(chatType)StampGroup.Chat else StampGroup.Diary))
                check(item.design.tag==(m ?: "ordinary"))
                add(item)
            }
        }
        for (m in thoughtMoods.map {it.id} + listOf(null)) {
            val item=cardStamp(key,day,false,false,m)
            check(item.design.group==StampGroup.Moment && item.design.tag==(m ?: "ordinary"))
            add(item)
        }
        listOf(meal,coffee,tea,home).forEach {add(mealStamp(it))}
    }
    check(stamps.map {requireNotNull(it.design.image)}.distinct().size==29)
    for ((i,stamp) in stamps.withIndex()) {
        val image=app.cardBitmap(note.copy(stamp=stamp))
        val icon=Bitmap.createBitmap(image,795,image.height-222,180,160)
        check(icon.getPixel(90,80)!=-1)
        canvas.drawBitmap(icon,(i%5)*240f+30f,(i/5)*180f+10f,null)
        icon.recycle()
        image.recycle()
    }
    save("new-art",gallery)
    save("new-home",app.cardBitmap(note.copy(text="自己做的桂花乌龙，桂花好像放多了。",moods=emptyList(),stamp=mealStamp(home))))

    val screen=startActivitySync(Intent(targetContext,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
    fun find(n:Node?,s:String):Node? {
        if(n==null)return null
        if(n.text?.toString()==s || n.contentDescription?.toString()==s)return n
        for(i in 0 until n.childCount)find(n.getChild(i),s)?.let{return it}
        return null
    }
    fun awaitLabel(s:String) {
        repeat(50) {
            uiAutomation.clearCache()
            if(find(uiAutomation.rootInActiveWindow,s)!=null)return
            SystemClock.sleep(120)
        }
        error("Missing $s on "+uiAutomation.rootInActiveWindow?.packageName)
    }
    fun tap(s:String) {
        repeat(50) {
            uiAutomation.clearCache()
            var n=find(uiAutomation.rootInActiveWindow,s)
            while(n!=null) {
                if(n.isClickable && n.performAction(Node.ACTION_CLICK)){SystemClock.sleep(700);return}
                n=n.parent
            }
            SystemClock.sleep(120)
        }
        error("Cannot click $s")
    }

    try {
        val record=RevisitRecord(PersonRecord(key,"碎碎念",day,0L,memo),emptyList(),emptyList())
        runOnMainSync { screen.setContent { WarmTheme {
            Column(Modifier.fillMaxSize().background(Paper).safeDrawingPadding()) {
                CardComposer(record,null,moods){}
            }
        } } }
        awaitLabel("自动")
        SystemClock.sleep(1200)
        save("new-picker",uiAutomation.takeScreenshot()!!)
        tap("吃喝")
        awaitLabel("其他饮品")
        tap("其他饮品")
        save("food-picker",uiAutomation.takeScreenshot()!!)
        tap("预览卡片")
        awaitLabel("卡片预览")
        SystemClock.sleep(600)
        save("new-picked",uiAutomation.takeScreenshot()!!)
        tap("返回")
        tap("经典")
        tap("拆信")
        tap("碎碎念")
        tap("自动")
        tap("团子")
        uiAutomation.clearCache()
        check(find(uiAutomation.rootInActiveWindow,"自动")==null)
        tap("团子")
        waitForIdleSync()
        SystemClock.sleep(800)
        save("reopened",uiAutomation.takeScreenshot()!!)
        awaitLabel("自动")
        tap("委屈")
        tap("自动")
        tap("预览卡片")
        awaitLabel("卡片预览")
        save("final-preview",uiAutomation.takeScreenshot()!!)
        tap("遮挡")
        uiAutomation.clearCache()
        val bounds=android.graphics.Rect()
        checkNotNull(find(uiAutomation.rootInActiveWindow,"卡片预览")).getBoundsInScreen(bounds)
        val down=SystemClock.uptimeMillis()
        fun drag(action:Int,f:Float){
            val event=android.view.MotionEvent.obtain(down,SystemClock.uptimeMillis(),action,
                bounds.left+f*bounds.width(),bounds.top+f*bounds.height(),0)
            event.source=android.view.InputDevice.SOURCE_TOUCHSCREEN
            try {check(uiAutomation.injectInputEvent(event,true))} finally{event.recycle()}
            SystemClock.sleep(45)
        }
        drag(android.view.MotionEvent.ACTION_DOWN,.2f)
        for(i in 3..7)drag(android.view.MotionEvent.ACTION_MOVE,i/10f)
        drag(android.view.MotionEvent.ACTION_UP,.7f)
        uiAutomation.clearCache()
        check(find(uiAutomation.rootInActiveWindow,"撤销遮挡")?.let{it.isEnabled && it.parent?.isEnabled!=false}==true)
        tap("返回");tap("竖版 9:16");tap("预览卡片")
        awaitLabel("原遮挡已失效，请重新检查")
        tap("分享");awaitLabel("已重新检查遮挡了吗？");tap("返回检查")
        awaitLabel("卡片预览")
    } finally { runOnMainSync {screen.finish()} }
}
