package com.localdiary.android

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.localdiary.android.data.*
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.*

import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.os.SystemClock
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo as Node
import androidx.activity.compose.setContent
import androidx.room.Room
import java.io.File
import java.time.ZoneId

internal fun Instrumentation.verifyMemories(extras:Boolean=false)=runBlocking {
    val app=targetContext.applicationContext as DiaryApplication
    val db=Room.inMemoryDatabaseBuilder(targetContext,DiaryDatabase::class.java).build()
    val restored=Room.inMemoryDatabaseBuilder(targetContext,DiaryDatabase::class.java).build()
    val out=File.createTempFile("memory-test-",".zip",app.cacheDir)
    val today=LocalDate.now()
    val screen=startActivitySync(Intent(targetContext,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
    val contact=Bitmap.createBitmap(1080,1600,Bitmap.Config.ARGB_8888)
    val canvas=Canvas(contact)
    var revision=0
    fun show(content:@Composable ()->Unit) {
        val seq=++revision
        runOnMainSync {screen.setContent { WarmTheme {Column(Modifier.fillMaxSize().background(Paper).safeDrawingPadding()) {key(seq){content()}}}}}
        SystemClock.sleep(900)
    }
    fun find(n:Node?,s:String):Node? {
        if(n==null)return null
        if(n.text?.toString()==s || n.contentDescription?.toString()==s)return n
        for(i in 0 until n.childCount)find(n.getChild(i),s)?.let{return it}
        return null
    }
    fun currentWindow():Node? {
        uiAutomation.clearCache()
        return uiAutomation.rootInActiveWindow?.takeIf { it.packageName?.toString() == targetContext.packageName }
    }
    fun awaitLabel(s:String) {
        repeat(160) {
            if(find(currentWindow(),s)!=null)return
            SystemClock.sleep(120)
        }
        error("Missing $s on "+uiAutomation.rootInActiveWindow?.packageName)
    }
    fun tap(s:String) {
        repeat(160) {
            var n=find(currentWindow(),s)
            while(n!=null) {
                if(n.isClickable && n.performAction(Node.ACTION_CLICK)){SystemClock.sleep(700);return}
                n=n.parent
            }
            SystemClock.sleep(120)
        }
        error("Missing $s")
    }
    fun shot(i:Int) {
        // The empty state mascot animates continuously. A drawn frame is enough.
        val frames=java.util.concurrent.CountDownLatch(1)
        val decor=screen.window.decorView
        runOnMainSync { decor.postOnAnimation { decor.postOnAnimation { frames.countDown() } } }
        check(frames.await(20, java.util.concurrent.TimeUnit.SECONDS)) { "没有收到界面刷新信号" }
        SystemClock.sleep(750)
        val end=SystemClock.uptimeMillis()+15_000
        while(currentWindow()==null && SystemClock.uptimeMillis()<end) SystemClock.sleep(120)
        check(currentWindow()!=null) { "测试界面不在前台" }
        val img=uiAutomation.takeScreenshot()!!
        val x=i%3*360; val y=i/3*800
        canvas.drawBitmap(img,null,Rect(x,y,x+360,y+800),android.graphics.Paint(2))
        img.recycle()
    }
    fun save(name:String,bmp:Bitmap) {
        File(app.cacheDir,name+".png").outputStream().use {bmp.compress(Bitmap.CompressFormat.PNG,100,it)}
    }
    try {
        val stamp=today.atTime(16,35).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val letter=Keepsake("letter1","letter","给毕业那天的我","你还记得第一次走进实验室的那个下午吗？",epochDay=today.toEpochDay(),
            createdAt=today.minusYears(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli())
        val reply=Keepsake("response","reply",letter.id,"记得，那天下雨了。")
        check(!letter.canOpen(today.minusDays(1)) && letter.canOpen(today))
        val thought=Thought("brief",stamp,ZoneId.systemDefault().id,"小夏说这片云像一只睡着的猫。")
        val food=thought.copy(id="drink",createdAt=stamp+3600000,text="三分糖",isFood=true,foodDetails=FoodDetails(FoodKind.Drink,"山茶小铺","桂花乌龙"))
        val conversation=DiaryPhotoLayout(listOf("和小夏一起走到了海边。"),emptyList())
            .writeConversation(0,0,0,UUID.randomUUID().toString(),listOf(ChatLine(false,"海边见？"),ChatLine(true,"好，带上相机。")),"夏夏","微信")
        val layout=conversation.insertMoment(0,0,"17:35","桂花乌龙",emptyList(),UUID.randomUUID(),null,food.id,true)
        check(layout.pieces().filterIsInstance<DiaryPiece.Moment>().single().label=="吃喝")
        val diary=DiaryEntry("walk",today.toEpochDay(),stamp,"",layout.body,latitude=22.5232,longitude=113.99,placeName="深圳湾公园",moods=listOf("happy"))
        val past=diary.copy(id="first",epochDay=today.minusYears(1).toEpochDay(),markdown="上一次来这里，天还没黑。")
        val entries=listOf(diary,past)
        entries.forEach {db.diaries().save(it)}
        db.savePrevious(diary.id,listOf("diary/first","diary/first","diary/walk"))
        check(db.keepsakes().snapshot().size==1)
        listOf(letter,reply).forEach {db.keepsakes().save(it)}
        out.outputStream().use {exportJournal(db,app.photos,it,draftSnapshot=emptyMap<String,String>())}
        readJournal(restored,app.photos,out,true)
        val rows=restored.keepsakes().snapshot()
        check(previousKeys(rows,"walk")==listOf("diary/first") && rows.containsAll(listOf(letter,reply)))
        restored.removeLetter(letter.id)
        check(restored.keepsakes().snapshot().single().kind=="link")
        restored.savePrevious(diary.id,emptyList())
        check(restored.keepsakes().snapshot().isEmpty())
        val person=Person("person","小夏",listOf("夏夏"),relationship="朋友",meetings=listOf("diary/walk"))
        val linked=personRecords(entries,listOf(thought))
        val data=sharedDays(person,linked,entries,listOf(thought),today)
        check(data.places.single().id=="walk" && data.talks.single().second.partnerName=="夏夏" && data.last==today)
        if(extras) {
            val draftId="fixture-"+UUID.randomUUID()
            val drink=food.copy(id=draftId,foodDetails=FoodDetails(FoodKind.Drink),text="")
            val coffee=food.copy(id="coffee",foodDetails=FoodDetails(FoodKind.Drink,"巷口咖啡","燕麦拿铁","少冰"))
            val tea=food.copy(foodDetails=FoodDetails(FoodKind.Drink,"山茶小铺","桂花乌龙奶茶"))
            val history=listOf(coffee,tea)
            check(coffee.foodDetails.typeOfDrink==DrinkType.Coffee && tea.foodDetails.typeOfDrink==DrinkType.MilkTea)
            check(drinkType("水果茶")==DrinkType.Other)
            check(foodListText(drink.copy(foodDetails=FoodDetails(FoodKind.Drink,drinkCategory="Coffee"))).first=="咖啡")
            check(drinkType("红茶拿铁")==DrinkType.MilkTea)
            check(drinkType("燕麦拿铁","MilkTea")==DrinkType.MilkTea)
            val split=lifeYear(today.year,emptyList(),emptyList(),history,emptyList())
            check(split.byDrink==mapOf(DrinkType.Coffee to 1,DrinkType.MilkTea to 1))
            val search=RecordSearchIndex(listOf(diary.copy(comments=listOf(RecordComment("later",java.time.ZonedDateTime.now().toString(),"后来去了书店")))),listOf(thought),history,emptyList())
            check(search.search("书店",SearchFilters(required=setOf(AttachmentFilter.Chat,AttachmentFilter.Comment))).single().focus?.piece == -2)
            check(search.search("奶茶").single().record.key=="food/drink")
            check(search.search("",SearchFilters(from=today.plusDays(2).toEpochDay())).isEmpty())
            val midnight=today.atTime(4,30).atZone(ZoneId.systemDefault())
            check(diaryAttributionDay(midnight,null,6)==today.minusDays(1) && diaryAttributionDay(midnight,today,6)==today)
            check(app.placeNames.recordedCity(22.5967,113.9873)?.contains("深圳")==true)
            db.putInTopic("diary/walk",null,"喜欢的一天")
            val topic=db.keepsakes().snapshot().single{it.kind=="topic"}
            db.putInTopic("diary/walk",topic.id,"")
            check(db.keepsakes().find(topic.id)?.recordKeys==listOf("diary/walk"))
            val custom=coffee.copy(foodDetails=coffee.foodDetails.copy(drinkCategory=DrinkType.MilkTea.name))
            db.thoughts().save(custom)
            out.outputStream().use{exportJournal(db,app.photos,it,draftSnapshot=emptyMap<String,String>())}
            readJournal(restored,app.photos,out,true)
            check(restored.thoughts().find(custom.id)?.foodDetails==custom.foodDetails)
            try {
                show {RecordEditor(draftId,false,"",emptyList(),today,app.photos,false,{},thought=drink,
                    foodHistory=history,onDelete=null,onSave={_,_,_,_,_,_,_,_->})}
                awaitLabel("再来一杯");shot(0)
                tap("咖啡");tap("燕麦拿铁");shot(1)
                tap("奶茶")
                val draft=checkNotNull(app.drafts.read("moment/"+draftId))
                check(draft.getString("drinkCategory")=="MilkTea" && draft.getString("shop")=="巷口咖啡")
                show {SummaryPage("喝过的饮品",{}) { FoodYearStatsContent(history) }}
                tap("奶茶");awaitLabel("杯奶茶");shot(2)
                show { LifeReport(today.year,entries,listOf(thought),history,{}, {}) }
                awaitLabel("年度手记预览");shot(3)
                tap("那些第一次");shot(4)
                show { FilterSheet(SearchFilters(),{},{}) }
                tap("对话");tap("评论");shot(5)
                save("daily-extras",contact)
                val longEntry=diary.copy(id=draftId,markdown="这是一段用来测试阅读位置的文字。\n".repeat(120))
                val bookmark=app.getSharedPreferences("bookmarks",0)
                val before=LazyListState()
                val after=LazyListState()
                try {
                    show {
                        DiaryReader(longEntry,app.photos,before,null,false,{},{},{})
                        LaunchedEffect(Unit){kotlinx.coroutines.delay(250);before.scrollToItem(1,480)}
                    }
                    withTimeout(15_000) {
                        while (!before.canScrollBackward || !before.canScrollForward ||
                            before.firstVisibleItemIndex!=1 || before.firstVisibleItemScrollOffset!=480) delay(80)
                    }
                    val position=before.firstVisibleItemIndex to before.firstVisibleItemScrollOffset
                    show { Text("返回") }
                    awaitLabel("返回")
                    check(bookmark.contains(draftId)) {"未记下阅读位置"}
                    show { DiaryReader(longEntry,app.photos,after,null,false,{},{},{}) }
                    withTimeout(15_000) {
                        while(position!=(after.firstVisibleItemIndex to after.firstVisibleItemScrollOffset)) delay(80)
                    }
                } finally {
                    show { Text("完成") }
                    bookmark.edit().remove(draftId).apply()
                }
            } finally {app.drafts.clear("moment/"+draftId)}
            return@runBlocking
        }
        show {PersonalScreen(entries,listOf(thought),listOf(food),app.maps,{}, {_,_->})}
        awaitLabel("设置");shot(0)
        tap("设置");shot(1)
        tap("返回");tap("收藏与专题");shot(2)
        tap("专题收藏");awaitLabel("专题收藏")
        tap("返回");tap("健康记录")
        awaitLabel("记一次就医")
        show { PersonDetail(person,linked,PersonMatches(linked,emptyList()),entries,listOf(thought),{},{},{},{_,_->}) }
        shot(3)
        tap("照片");tap("记录")
        show {RecordEditor("test-view",true,diary.markdown,emptyList(),today,app.photos,false,{},entries=entries,
            existing=diary,onSave={_,_,_,_,_,_,_,_->},onDelete={})}
        shot(4)
        tap("照片与视频");awaitLabel("最近项目")
        sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
        tap("音频与录音");awaitLabel("选择音频文件");awaitLabel("录音")
        sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
        tap("引用当天记录");awaitLabel("当天记录")
        show {LetterBox(app){}}
        shot(5)
        save("simplified",contact)
        show { PersonDetail(person,linked,PersonMatches(linked,emptyList()),entries,listOf(thought),{},{},{},{_,_->}) }
        tap("对话");shot(0)
        tap("地点")
        for(k in 1..130) {
            uiAutomation.clearCache()
            if(find(uiAutomation.rootInActiveWindow,"正在加载地图")==null)break
            SystemClock.sleep(250)
        }
        SystemClock.sleep(1000)
        shot(1)
        show { ReadLetter(app,letter,rows){} };shot(2)
        show { MomentPicker(listOf(thought,food),app.photos,{},emptyMap(),{},day=today,insert={_,_,_->}) };shot(3)
        show { CardComposer(revisitRecords(listOf(diary),emptyList()).single(),diary.placeName,resolveDiaryMoods(diary.moods)){} }
        tap("夏夏");tap("预览卡片")
        awaitLabel("卡片预览")
        shot(4)
        show { DiaryCalendar(calendarRecords(entries,listOf(thought),listOf(food)),app.photos,today.toEpochDay(),{}, {},true,{}) }
        tap("往年的今天");shot(5)
        save("moments-ui",contact)
        show {LetterBox(app){}}
        shot(0)
        tap("写信");shot(1)
        show {PreviousPicker(entries,"walk",today,listOf("diary/first"),{},{})}
        shot(2)
        show {RecordEditor("test-view",true,diary.markdown,emptyList(),today,app.photos,false,{},entries=entries,
            existing=diary,onSave={_,_,_,_,_,_,_,_->},onDelete={})}
        shot(3)
        show {ReadLetter(app,letter.copy(epochDay=today.plusDays(7).toEpochDay()),rows){}}
        shot(4)
        show {CardComposer(revisitRecords(listOf(diary),emptyList()).single(),diary.placeName,resolveDiaryMoods(diary.moods)){}}
        shot(5)
        save("moments-edit",contact)
        show {MomentPicker(listOf(thought,food),app.photos,{},emptyMap(),{},insert={_,_,_->})}
        fun titleY(label:String):Int {
            uiAutomation.clearCache()
            val bounds=Rect()
            checkNotNull(find(uiAutomation.rootInActiveWindow,label)) { "Missing title $label" }.getBoundsInScreen(bounds)
            return bounds.centerY()
        }
        shot(0)
        val half=screen.resources.displayMetrics.heightPixels/2
        check(titleY("当天记录")>half)
        val notes=listOf("小夏说这片云像一只睡着的猫。","沿着海边慢慢走。","刚好碰到一只白色的小狗。","风把帽子吹跑了。","看到了粉色的晚霞。","路灯一盏一盏亮了。","回家路上还闻到了桂花香。")
        show {MomentPicker(notes.mapIndexed {i,s->thought.copy(id="text-$i",createdAt=stamp+i*1200000L,text=s)}+food,app.photos,{},emptyMap(),{},insert={_,_,_->})}
        shot(1)
        check(titleY("当天记录")<half/2)
        show {ReadLetter(app,letter,rows){}}
        tap("写回信")
        shot(2)
        check(titleY("写回信")<half/2)
        val pages=Bitmap.createBitmap(contact,0,0,1080,800)
        save("moments-pages",pages)
        pages.recycle()
        val render=app.cardBitmap(CardContent("晚风把云吹成了猫的样子。",emptyList(),"12月12日",null,resolveDiaryMoods(diary.moods),true,emptyList(),null))
        check(render.width==1080)
        check(app.shareImage(render).action==Intent.ACTION_CHOOSER)
        render.recycle()
        val widgets=Bitmap.createBitmap(900,1060,Bitmap.Config.ARGB_8888)
        widgets.eraseColor(0xffeff0f2.toInt())
        val target=Canvas(widgets)
        val providers=android.appwidget.AppWidgetManager.getInstance(app).installedProviders
            .filter {it.provider.packageName==app.packageName}.map {it.provider.className}
        check(listOf(QuickJournalWidget::class.java,TodayJournalWidget::class.java,MonthJournalWidget::class.java)
            .all {it.name in providers}) {"Missing widget provider"}
        for(i in 0..2) {
            val views=app.journalWidgetViews(i)
            runOnMainSync {
                val v=views.apply(screen,android.widget.FrameLayout(screen))
                val density=screen.resources.displayMetrics.density
                val w=(listOf(68,308,320)[i]*density).toInt()
                val h=(listOf(68,148,310)[i]*density).toInt()
                v.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY))
                v.layout(0,0,w,h)
                target.save();target.translate(listOf(46f,218f,130f)[i],listOf(116f,36f,376f)[i])
                target.scale(2f/density,2f/density)
                v.draw(target);target.restore()
                val clickable=if(i==1) listOf(R.id.widget_today,R.id.widget_action_0,R.id.widget_action_1,R.id.widget_action_2)
                    else listOf(R.id.journal_picture)
                check(clickable.all {v.findViewById<View>(it).hasOnClickListeners()})
            }
        }
        save("moments-widgets",widgets)
        widgets.recycle()
    } finally {
        runOnMainSync {screen.finish()}
        contact.recycle()
        out.delete();db.close();restored.close()
    }
}
