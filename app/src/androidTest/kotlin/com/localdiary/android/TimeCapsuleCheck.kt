package com.localdiary.android

import android.app.Instrumentation
import android.content.Intent
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo as Node
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.room.Room
import com.localdiary.android.data.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import java.io.*
import java.time.LocalDate
import java.util.UUID
import java.util.zip.ZipFile
import java.util.concurrent.atomic.AtomicReference

import androidx.compose.runtime.*
import androidx.compose.foundation.lazy.rememberLazyListState
import android.view.MotionEvent
import android.graphics.Rect

internal fun Instrumentation.verifyTimeCapsule(compact: Boolean = false,flashback:Boolean=false) = runBlocking {
    val app = targetContext.applicationContext as DiaryApplication
    val root = File(app.cacheDir,"capsule-"+UUID.randomUUID()).apply {mkdirs()}
    val ctx=object:ContextWrapper(app){
        override fun getFilesDir()=root
        override fun getSharedPreferences(name:String,mode:Int)=app.getSharedPreferences(root.name+name,mode)
    }
    val files=LocalPhotos(ctx)
    val db=Room.inMemoryDatabaseBuilder(ctx,DiaryDatabase::class.java).build()
    fun picture(warm:Boolean):String {
        val image=Bitmap.createBitmap(600,800,Bitmap.Config.ARGB_8888)
        image.eraseColor(if(warm)0xfff9e8d8.toInt() else 0xffdeebef.toInt())
        val canvas=Canvas(image)
        canvas.translate(0f,120f)
        MochiArtist().paint(canvas,600f,540f,if(warm)Pose.Hot else Pose.Iced,1.38f)
        val bytes=ByteArrayOutputStream()
        image.compress(Bitmap.CompressFormat.PNG,100,bytes)
        image.recycle()
        return files.importOriginal(bytes.toByteArray().inputStream())
    }
    val activity=startActivitySync(Intent(targetContext,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
    fun snap(name:String) {
        val b=uiAutomation.takeScreenshot()
        File(app.cacheDir,"capsule-$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG,100,it) }
        b.recycle()
    }
    fun show(content:@Composable ()->Unit) {
        runOnMainSync { activity.setContent { WarmTheme {
            CompositionLocalProvider(LocalAnnualDatabase provides db) {
                Column(Modifier.fillMaxSize().background(Paper).safeDrawingPadding()){ content() }
            }
        } } }
        SystemClock.sleep(1400)
    }
    fun find(n:Node?,label:String):Node? {
        if(n==null)return null
        if(n.text?.toString()==label || n.contentDescription?.toString()==label)return n
        for(i in 0 until n.childCount)find(n.getChild(i),label)?.let{return it}
        return null
    }
    fun node(label:String):Node {
        repeat(if(compact) 140 else 40) {
            if(android.os.Build.VERSION.SDK_INT>=33)uiAutomation.clearCache()
            find(uiAutomation.rootInActiveWindow,label)?.let{return it}
            SystemClock.sleep(110)
        }
        error("未找到 "+label)
    }
    fun tap(label:String) {
        var n=node(label)
        while(!n.isClickable)n=checkNotNull(n.parent)
        check(n.performAction(Node.ACTION_CLICK))
        SystemClock.sleep(650)
    }
    try {
        val day=LocalDate.of(2026,12,19)
        val a=picture(false)
        val b=picture(true)
        if(flashback) {
            val zone=java.time.ZoneId.systemDefault()
            val past=day.minusYears(1)
            fun sample(date:LocalDate,name:String,ref:String,line:String)=DiaryEntry(name,date.toEpochDay(),
                date.atTime(12,30).atZone(zone).toInstant().toEpochMilli(),"",line,photos=listOf(ref))
            val prev=sample(past,"then",a,"还是喜欢点冰的。")
            val now=sample(day,"now",b,"今年换了热可可。")
            db.diaries().save(prev)
            db.diaries().save(now)
            val before=listOf(CalendarRecord.Diary(prev,zone))
            val after=listOf(CalendarRecord.Diary(now,zone))
            val shared=listOf(CalendarRecord.Diary(now.copy(photos=listOf(a)),zone))
            check(memoryComparison(before,shared) {true}==null)
            check(memoryComparison(before,after) {it!=a}==null)
            val different=checkNotNull(memoryComparison(before,shared+after) {true})
            check(different.before==ComparisonPick(a,"diary/then",past) && different.after==ComparisonPick(b,"diary/now",day))
            show { DiaryCalendar(mapOf(past to before,day to after),files,day.toEpochDay(),{},{},true,{}) }
            tap("往年的今天")
            node("今昔对比")
            snap("flashback")
            tap("今昔对比")
            node("相隔 365 天")
            node("更换左图")
            node("更换右图")
            SystemClock.sleep(750)
            snap("memory-compare")
            tap("返回")
            node("今昔对比")
            node("收起")
            return@runBlocking
        }
        if (compact) {
            // 320 dp screen less the surrounding sheet/page padding, with large system text.
            fun narrow(height: Int, content: @Composable ColumnScope.() -> Unit) = show {
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    val density = minOf(constraints.maxWidth / 280f, constraints.maxHeight / 380f)
                    CompositionLocalProvider(LocalDensity provides Density(density, 1.8f)) {
                        Column(Modifier.width(280.dp).height(height.dp).background(CardPaper), content = content)
                    }
                }
            }
            fun scrollToEnd() {
                fun scrollable(n: Node?): Node? {
                    if (n == null) return null
                    if (n.isScrollable && n.rangeInfo == null && n.actionList.any { it.id == Node.ACTION_SCROLL_FORWARD }) return n
                    for (i in 0 until n.childCount) scrollable(n.getChild(i))?.let { return it }
                    return null
                }
                val deadline = SystemClock.uptimeMillis() + 18_000
                var scrolled = false
                while (SystemClock.uptimeMillis() < deadline) {
                    if (android.os.Build.VERSION.SDK_INT >= 33) uiAutomation.clearCache()
                    val list = scrollable(uiAutomation.rootInActiveWindow)
                    if (list == null) {
                        if (scrolled) return
                        SystemClock.sleep(150)
                        continue
                    }
                    check(list.performAction(Node.ACTION_SCROLL_FORWARD))
                    scrolled = true
                    SystemClock.sleep(650)
                }
                snap("scroll-failure")
                error("照片操作区没有滚动到末尾")
            }
            fun visible(label: String): Rect {
                val bounds = Rect()
                val n = node(label)
                n.getBoundsInScreen(bounds)
                check(n.isVisibleToUser && !bounds.isEmpty) { "不可见的照片操作 $label" }
                return bounds
            }
            for (batch in listOf(listOf(a), listOf(b, a))) {
                val repeated = duplicatePhotos(files, listOf(a), batch)
                val added = AtomicReference<List<String>>()
                narrow(164) { key(batch) { DuplicatePhotoChoices(files, batch, repeated) { added.set(it) } } }
                scrollToEnd()
                if(batch.size==1) snap("duplicate-small")
                val label = if (batch.size == 1) "仍然全部添加" else "只添加另外 1 张"
                visible(label)
                tap(label)
                check(added.get() == listOf(batch.first()))
            }
            narrow(340) { ComparisonPair(PrintInfo(a, day.minusDays(120)), PrintInfo(b, day), files) }
            val wipe = "左右拖动对比照片"
            val frame = visible(wipe)
            check(frame.height() > frame.width() / 2)
            val progress = android.os.Bundle().apply { putFloat(Node.ACTION_ARGUMENT_PROGRESS_VALUE, .72f) }
            check(node(wipe).performAction(Node.AccessibilityAction.ACTION_SET_PROGRESS.id, progress))
            SystemClock.sleep(350)
            check(checkNotNull(node(wipe).rangeInfo).current > .7f)
            scrollToEnd()
            snap("compare-small")
            val controls = listOf("交换左右", "铺满画面", "做明信片").map(::visible)
            for (i in controls.indices) for (j in 0 until i) check(!Rect.intersects(controls[i], controls[j]))
            check(controls[0].centerY() == controls[1].centerY() && controls[2].top >= controls[0].bottom)
            visible("两张照片均用记录日期")
            tap("交换左右")
            tap("铺满画面")
            visible("完整显示")
            tap("做明信片")
            visible("显示日期")
            return@runBlocking
        }
        val cold=checkNotNull(files.decode(a,960))
        val hot=checkNotNull(files.decode(b,960))
        val card=comparisonPostcard(cold,hot,day.minusDays(120),day,true)
        val jpeg=File(app.cacheDir,"capsule-sample.jpg")
        jpeg.outputStream().use { card.writePostcard(it) }
        val decoded=android.graphics.BitmapFactory.decodeFile(jpeg.absolutePath)
        check(decoded.width==1440 && decoded.height==card.height)
        decoded.recycle()
        card.recycle()
        val horizontal=Bitmap.createBitmap(640,360,Bitmap.Config.ARGB_8888)
        horizontal.eraseColor(android.graphics.Color.rgb(233,206,198))
        val tall=comparisonPostcard(horizontal,horizontal,day,day,false)
        val mixed=comparisonPostcard(horizontal,cold,null,day,false)
        check(tall.height>tall.width && mixed.width>mixed.height)
        check(dayGap(day,day)=="同一天" && dayGap(day,null)==null)
        listOf(cold,hot,horizontal,tall,mixed).forEach { it.recycle() }
        val old=DiaryEntry("old",day.minusDays(120).toEpochDay(),1L,"","海风很凉。",latitude=22.5,longitude=114.0,placeName="海边咖啡馆",photos=listOf(a))
        val recent=old.copy(id="new",epochDay=day.toEpochDay(),photos=listOf(b))
        val before=old.copy(id="first",epochDay=day.minusDays(300).toEpochDay(),photos=emptyList())
        val meeting=Person("friend","小夏",aliases=listOf("夏夏"),birthday=1219,meetings=listOf("diary/new"))
        val mentioned=Person("another","小秋",mentions=listOf("diary/old"))
        val people=listOf(meeting,mentioned)
        val records=listOf(recent,old,before)
        records.forEach { db.diaries().save(it) }
        db.diaries().save(old.copy(id="deleted",deletedAt=1L))
        people.forEach {db.personal().save(it)}
        val rows=records.mapNotNull { it.mapRecord() }
        check(metAt(rows,people)==listOf(meeting))
        check(placePrints(rows,files).map{it.ref}==listOf(a,b))
        val all=comparisonIndex(db,files)
        check(all.size==2 && all.companionsOf(all.first(),emptyList()).single().first=="同一地点")
        val nearby=all.first().copy(ref="near",site=22.5004 to 114.0)
        val far=nearby.copy(ref="far",site=22.502 to 114.0)
        val options=(all+nearby+far).companionsOf(all.first(),listOf(far.ref))
        check(options[1].second==listOf(nearby) && options[2].second==listOf(far))
        val leap=PrintInfo("leap",LocalDate.of(2024,2,29))
        val earlier=PrintInfo("winter",LocalDate.of(2020,2,29))
        val later=PrintInfo("spring",LocalDate.of(2028,2,29))
        val normal=PrintInfo("other",LocalDate.of(2023,2,28))
        val picks=listOf(leap,earlier,later,normal,PrintInfo("unknown",null))
        val groups=picks.companionsOf(leap,emptyList())
        check(groups.first()==("历年的2月29日" to listOf(earlier,later)))
        check(groups.flatMap { it.second }==picks.drop(1))
        check(picks.companionsOf(null,emptyList()).none {it.first.startsWith("历年")})
        check(picks.companionsOf(leap,listOf(earlier.ref)).first()==("当前相册" to listOf(earlier)))
        val temporary=Thought("test-no-image",1L,"Asia/Shanghai","",photos=listOf(UUID.randomUUID().toString()))
        db.thoughts().save(temporary)
        check(comparisonIndex(db,files)==all)
        val shared=BirthdayGuests(people+Person("same","小林",aliases=listOf("夏夏")),day)
        shared.edited("和","和夏夏")
        check(shared.visitor==null)
        val guest=BirthdayGuests(people,day)
        guest.edited("小夏","小夏回家")
        check(guest.visitor==null)
        guest.edited("和夏","和夏夏")
        check(guest.visitor==meeting)
        guest.leave()
        guest.edited("和","和小夏")
        check(guest.visitor==null)
        check(BirthdayGuests(people,day.plusDays(1)).apply {edited("","小夏")}.visitor==null)
        show {
            GreetingGuest(meeting,Modifier.size(94.dp))
        }
        node("小夏的生日")
        val longText="今天很开心。\n".repeat(58)+"雨停了"
        val base=DiaryPhotoLayout.from(longText,emptyList(),emptyList())
        val layout=base.insertGallery(0,longText.length,listOf(a,b))
        val entry=recent.copy(id=UUID.randomUUID().toString(),markdown=layout.body,photos=layout.photos,photoOffsets=layout.offsets)
        check(entry.bookmarkTarget("文字","雨停了",null)?.offset==longText.indexOf("雨停了"))
        check(entry.bookmarkTarget("照片","","removed")==null)
        val target=checkNotNull(entry.bookmarkTarget("照片","",b))
        check(target.piece==1 && target.ref==b)
        val chat=base.writeConversation(0,12,12,UUID.randomUUID().toString(),listOf(ChatLine(true,"晚安")),"小夏")
        val chatEntry=old.copy(markdown=chat.body,photos=emptyList())
        val snippet=conversationPattern.find(chat.body)!!.value
        check(chatEntry.copy(markdown=chat.body.replace("晚安","明天见")).bookmarkTarget("对话",snippet,null)?.piece==1)
        val quote=base.insertMoment(0,10,"11:20","下午茶",listOf(a,b),UUID.randomUUID())
        check(old.copy(markdown=quote.body,photos=quote.photos,photoOffsets=quote.offsets).bookmarkTarget("照片","",b)?.piece==1)
        val board=Bitmap.createBitmap(1080,640,Bitmap.Config.ARGB_8888)
        board.eraseColor(android.graphics.Color.WHITE)
        val c=Canvas(board)
        val artist=MochiArtist()
        val save=SaveArtist()
        for(i in 0..5) {
            c.save()
            c.translate(i%3*360f,i/3*320f)
            when(i){
                0->artist.paint(c,360f,320f,Pose.Thinking,3.3f)
                1->artist.paint(c,360f,320f,Pose.Erase,1.4f)
                2->artist.paint(c,360f,320f,Pose.Late,1.72f,true)
                else->save.paint(c,360f,320f,1.6f,listOf(.15f,.72f,1.65f)[i-3],false,true,true)
            }
            c.restore()
        }
        File(app.cacheDir,"capsule-art.png").outputStream().use{board.compress(Bitmap.CompressFormat.PNG,100,it)}
        board.recycle()
        show { PlaceAlbum(rows,files,{}){} }
        node("一起到过这里")
        snap("place")
        show { PhotoViewer(files,b,listOf(a,b)){} }
        tap("今昔对比")
        node("同一地点")
        snap("pick")
        tap(day.minusDays(120).compactDate())
        node("相隔 120 天")
        snap("compare")
        val area=Rect()
        node("左右拖动对比照片").getBoundsInScreen(area)
        val start=SystemClock.uptimeMillis()
        for(i in 0..14){
            val action=when(i){0->MotionEvent.ACTION_DOWN;14->MotionEvent.ACTION_UP;else->MotionEvent.ACTION_MOVE}
            val event=MotionEvent.obtain(start,SystemClock.uptimeMillis(),action,area.centerX()+i*.024f*area.width(),area.exactCenterY(),0)
            event.source=android.view.InputDevice.SOURCE_TOUCHSCREEN
            uiAutomation.injectInputEvent(event,true)
            event.recycle()
        }
        SystemClock.sleep(350)
        check(checkNotNull(node("左右拖动对比照片").rangeInfo).current>.7f)
        tap("做明信片")
        node("显示日期")
        SystemClock.sleep(450)
        snap("postcard")
        tap("显示日期")
        SystemClock.sleep(550)
        snap("hidden")
        tap("返回")
        tap("铺满画面")
        node("完整显示")
        tap("交换左右")
        tap("重选")
        node("选第一张照片")
        tap(day.minusDays(120).compactDate())
        node("再选一张照片")
        tap(day.compactDate())
        node("相隔 120 天")
        show {
            var jump by remember {mutableStateOf(true)}
            DiaryReader(entry,files,rememberLazyListState(),target,jump,{jump=false},{},{})
        }
        snap("jump")
        node("2 / 2")
        val extra=(1..32).map { files.original(a).inputStream().use(files::importOriginal) }
        db.thoughts().save(temporary.copy(id="breakfast",createdAt=day.minusDays(40).atStartOfDay(java.time.ZoneId.of("Asia/Shanghai")).toInstant().toEpochMilli(),
            isFood=true,photos=extra.take(16)))
        db.thoughts().save(temporary.copy(id="walk",createdAt=day.minusDays(20).atStartOfDay(java.time.ZoneId.of("Asia/Shanghai")).toInstant().toEpochMilli(),
            photos=extra.drop(16)))
        check(comparisonIndex(db,files).size==34)
        show {PhotoCompare(files){}}
        tap("2026年11月")
        node(day.minusDays(20).compactDate())
        snap("months")
        tap(day.minusDays(20).compactDate())
        node("再选一张照片")
        tap("2026年12月")
        tap(day.compactDate())
        node("相隔 20 天")
        show {PlaceAlbum(listOf(before.mapRecord()!!),files,{}){}}
        node("还没有照片")
        snap("empty")
    } finally {
        runOnMainSync { activity.finish() }
        db.close()
        for(name in listOf("diary-drafts","draft-attachment-sources","attachment-images"))app.deleteSharedPreferences(root.name+name)
        root.deleteRecursively()
    }
}
