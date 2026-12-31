package com.localdiary.android

import android.app.Instrumentation
import android.content.Intent
import android.graphics.*
import android.os.SystemClock
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.room.Room
import com.localdiary.android.data.*
import java.io.File
import java.time.LocalDate
import java.time.ZoneId

/** Rebuild the illustrated guide on a portrait test device with sample records. */
internal fun Instrumentation.verifyShowcase(){
    val app=targetContext.applicationContext as DiaryApplication
    val db=Room.inMemoryDatabaseBuilder(app,DiaryDatabase::class.java).build()
    val zone=ZoneId.systemDefault()
    val day=LocalDate.of(2027,3,14)
    fun at(h:Int,m:Int,d:LocalDate=day)=d.atTime(h,m).atZone(zone).toInstant().toEpochMilli()
    val moods=listOf("calm","happy","low","content","hopeful","ordinary","tired","happy","content","calm","hopeful","happy","calm")
    val entries=listOf(1,3,6,7,9,11,12,14,17,19,21,23,25).mapIndexed { i,n->
        val d=day.withDayOfMonth(n)
        val text=when(n) {
            14 -> "坐在海边等日落。太阳落下去以后，大家还坐着，谁也没急着走。"
            21 -> "没有花瓶，就把花插进了玻璃汽水瓶。放在窗台上，高矮正好。"
            else -> ""
        }
        DiaryEntry("day$n",d.toEpochDay(),at(20,36,d),"",text,moods=listOf(moods[i]),weather="sun")
    }
    val notes=listOf(
        Thought("note1",at(8,36),zone.id,"一拉开窗帘就决定了，今天去看海。"),
        Thought("note2",at(10,20),zone.id,"把那本读了一半的书也带上了。"),
        Thought("note3",at(16,12),zone.id,"风把书往后翻了十几页。它比我看得快。"),
        Thought("note4",at(17,42),zone.id,"今天的云很像一只趴着的小狗。",mood="happy"))
    val shops=listOf("奈雪的茶","喜茶","瑞幸咖啡","一点点","茉莉奶白")
    val drinks=listOf("霸气草莓","多肉葡萄","生椰拿铁","四季奶青","茉莉奶白")
    val cups=List(48){i->
        val k=if(i%6<2)0 else i%6-1
        val date=if(i==0) day else day.withDayOfYear(1+(i*83)%365)
        Thought("drink$i",at(14,18,date),zone.id,"",true,FoodDetails(FoodKind.Drink,shops[k],drinks[k]))
    }
    val meals=listOf(2,1,4,3,2,5,3,1,4,6,3,2).flatMapIndexed { m,count ->
        List(count){ i -> Thought("meal$m-$i",at(12,30,LocalDate.of(2027,m+1,1+i*4)),zone.id,
            "午饭",true,FoodDetails(FoodKind.Meal)) }
    }
    val days=calendarRecords(entries,notes,cups.take(1))
    val pool=revisitRecords(entries,notes+cups.first())
    val deck=memoryDays(pool,17)
    check(deck.size==entries.size && deck.toSet()==days.keys && deck==memoryDays(pool.reversed(),17))
    check(memoryDays(emptyList(),0).isEmpty() && days.getValue(day).size==6)
    val activity=startActivitySync(Intent(targetContext,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
    val art=GuideArt(app)
    fun panel(index:Int,headline:String,content:@Composable ColumnScope.()->Unit){
        runOnMainSync {
            activity.setContent {
                WarmTheme { CompositionLocalProvider(LocalAnnualDatabase provides db){
                    Column(Modifier.fillMaxSize().background(Paper).padding(top=if(index==12)0.dp else 24.dp),content=content)
                } }
            }
        }
        waitForIdleSync()
        SystemClock.sleep(1350)
        lateinit var b:Bitmap
        runOnMainSync {
            // The avatar and pair editors use separate full-screen dialog windows.
            val view=if(index==7 || index==9) {
                check(android.os.Build.VERSION.SDK_INT>=29)
                android.view.inspector.WindowInspector.getGlobalWindowViews()
                    .last { it!==activity.window.decorView && it.isShown && it.hasWindowFocus() }
            } else activity.window.decorView
            b=Bitmap.createBitmap(view.width,view.height,Bitmap.Config.ARGB_8888)
            view.draw(Canvas(b))
        }
        check(b.height>b.width)
        try { art.panel(index,headline,b) } finally { b.recycle() }
    }
    try {
        panel(1,"心情日历"){
            ScreenHeading("日历"){
                Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                    listOf(JournalIcons.ListView,JournalIcons.Statistics,JournalIcons.Search).forEach {
                        RaisedIconAction({}){ JournalIcon(it,null,tint=SecondaryInk) }
                    }
                }
            }
            val sunday=day.plusWeeks(1)
            val morning=Thought("market",at(9,32,sunday),zone.id,"在花市挑了两枝洋桔梗。")
            val coffee=Thought("latte",at(10,15,sunday),zone.id,"",true,FoodDetails(FoodKind.Drink,"巷口咖啡","燕麦拿铁"))
            DiaryCalendar(calendarRecords(entries,listOf(morning),listOf(coffee)),app.photos,sunday.toEpochDay(),{},{},false,{})
        }
        panel(2,"随便翻翻"){
            MemoryDayPage(day,days.getValue(day),app.photos,{},{},{_,_->})
        }
        panel(3,"饮品集点卡"){
            SummaryPage("吃喝",{}){
                FoodYearStatsContent(cups+meals)
            }
        }
        val letter=entries.first { it.epochDay==day.toEpochDay() }.copy(
            id="preview-seaside",placeName="深圳湾公园",
            markdown="带了一本书去海边，一页也没看完。\n\n小夏在捡贝壳。我坐在长椅上，替她看着两杯快要融化的冰。风把书往后翻了十几页，它比我看得快。\n\n快日落的时候，旁边的小朋友指着一朵云，说那是一只小狗。过了一会儿，耳朵也长出来了。\n\n太阳落下去以后，大家还坐着，谁也没急着走。")
        val start="睡前，手机亮了一下。"
        val chat=DiaryPhotoLayout(listOf(start+"\n\n后来我们真的去了。"), emptyList()).writeConversation(
            0,start.length,start.length,"0e83cd14-88a7-494e-8b13-23db763df143",
            listOf(ChatLine(false,"明天一起去看海吗？"),ChatLine(true,"好啊，几点？"),
                ChatLine(false,"等你睡醒。"),ChatLine(true,"那可能只赶得上日落了。"),ChatLine(false,"刚好，我想看日落。")),
            "小夏","微信")
        val conversation=letter.copy(id="preview-chat",markdown=chat.body,epochDay=day.minusDays(1).toEpochDay(),
            createdAt=at(23,17,day.minusDays(1)),placeName=null,weather=null,moods=listOf("hopeful"))
        fun diaryPanel(i:Int,title:String,d:DiaryEntry)=panel(i,title){
            RecordEditor(d.id,true,d.markdown,emptyList(),LocalDate.ofEpochDay(d.epochDay),app.photos,false,{},
                existing=d,onDelete=null,onSave={_,_,_,_,_,_,_,_->})
        }
        val quote="\n<!-- diary-moment:efb83757-5ce6-40b4-bdbb-a5e69fc99635 -->\n> 17:42 · 碎碎念\n> 今天的云很像一只趴着的小狗。\n<!-- /diary-moment mood=happy -->\n"
        diaryPanel(4,"写下今天",letter.copy(markdown=letter.markdown.replace(
            "快日落的时候，旁边的小朋友指着一朵云，说那是一只小狗。过了一会儿，耳朵也长出来了。",
            quote+"\n发给妈妈看。她说更像一条鱼。等她的消息传过来，小狗的耳朵已经散了。")))
        diaryPanel(5,"把对话留下",conversation)
        val tea=cups.first().copy(id="preview-drink",text="小夏说这杯像把春天装进了吸管。",placeName="深圳湾公园",
            foodDetails=cups.first().foodDetails.copy(drinkCategory="MilkTea",drinkTemperature=DrinkTemperature.LessIce,
                drinkSugar=DrinkSugar.Three,nextOrder="下次试试少一点糖"))
        panel(6,"记一杯喜欢的茶"){
            RecordEditor(tea.id,false,tea.text,emptyList(),day,app.photos,false,{},thought=tea,
                onDelete=null,onSave={_,_,_,_,_,_,_,_->})
        }
        val look=AvatarLook(AvatarTint.SAGE,AvatarFace.SMILING,AvatarTrim.CAMERA,
            decorations=setOf(AvatarTrim.CAT),petCoat=PetCoat.ORANGE)
        val summer=Person("preview-summer","小夏",listOf("夏夏"),"朋友",avatar=look.encode(),birthday=818)
        val peopleNotes=listOf(tea,notes.last().copy(text="夏夏捡了三枚贝壳，分了我最大的一枚。"),
            notes.first().copy(text="小夏发来了今天的日落时间。"))
        val diaries=listOf(letter,conversation)
        val records=personRecords(diaries,peopleNotes)
        val matches=groupPersonRecords(listOf(summer),records).getValue(summer.id)
        check(matches.linked.size==5)
        panel(7,"捏个团子头像"){ AvatarStudio(summer.avatar,{}){} }
        panel(8,"和她的日常"){ PersonDetail(summer,records,matches,diaries,peopleNotes,{},{},{},{_,_->}) }
        check(app.getSharedPreferences("portrait",0).getString("me",null)==null) {
            "Use a clean test profile for the pair portrait"
        }
        panel(9,"团子合照"){ PairStudio(summer){} }
        val weather=listOf("sun","rain","cloud","rain","sun","sun","storm","sun","cloud","rain","sun","sun")
        val journal=List(168){i->
            val d=LocalDate.ofYearDay(2027,1+(i*61)%365)
            letter.copy(id="preview-year$i",epochDay=d.toEpochDay(),createdAt=at(19,35,d),
                moods=listOf(moods[i%moods.size]),weather=weather[i%weather.size])
        }
        val snippets=java.util.Random(42).let { random ->
            (1..365).flatMap { n ->
                val d=LocalDate.ofYearDay(2027,n)
                List(if(random.nextBoolean())0 else random.nextInt(6)+1){ j->
                    notes[j%notes.size].copy(id="preview-note$n-$j",createdAt=at(10+j,25,d),
                        mood=listOf("happy","relaxed","hopeful","irritated",null)[(n+j)%5])
                }
            }
        }
        panel(10,"这一年的心情"){
            DiaryYearSummary(journal,2027){ SummaryHeading("年度总结",{}); Box(Modifier.padding(horizontal=20.dp)){ SummaryYear("日记回顾",listOf(2027),2027,{},{}) } }
        }
        panel(11,"碎碎念热力图"){
            ThoughtYearSummary(snippets,app.photos,2027,{SummaryHeading("年度总结",{});Box(Modifier.padding(horizontal=20.dp)){SummaryYear("碎碎念回顾",listOf(2027),2027,{},{})}},{})
        }
        panel(12,"年度扉页"){ YearIllustration(2027) }
        renderGuideExtras(app)
    } finally {
        runOnMainSync { activity.finish() }
        waitForIdleSync()
        db.close()
    }
}

private class GuideArt(private val app: DiaryApplication) {
    private val headline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(app.resources.getFont(R.font.oppo_sans_4), Typeface.BOLD)
        textAlign = Paint.Align.CENTER
        color = 0xff1d1d1f.toInt()
        textSize = 109f
        letterSpacing = -.04f
    }

    // Use one portrait artboard for every page. Preserve the original aspect
    // ratio of the app window, letting the lower part of the phone run off the page.
    fun panel(index: Int, title: String, screen: Bitmap) {
        val page = Bitmap.createBitmap(1080, 2340, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(page)
            canvas.drawColor(0xfffafafa.toInt())
            val bounds = Rect()
            headline.getTextBounds(title, 0, title.length, bounds)
            canvas.drawText(title, 540f, 202f - bounds.exactCenterY(), headline)

            val edge = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            val top = 394f
            val inset = 72f
            val h = (page.width - inset * 2) * screen.height / screen.width
            val bottom = maxOf(top + h, page.height + 156f)
            val frame = RectF(inset, top, page.width - inset, bottom)
            val radius = 110f
            edge.setShadowLayer(38f, 0f, 17f, 0x23323b45)
            edge.color = 0xff96979a.toInt()
            canvas.drawRoundRect(frame, radius, radius, edge)
            edge.clearShadowLayer()
            frame.inset(3f, 3f)
            edge.color = 0xff18181a.toInt()
            canvas.drawRoundRect(frame, radius - 3, radius - 3, edge)
            frame.inset(14f, 14f)
            canvas.clipPath(Path().apply {
                addRoundRect(frame, radius - 17, radius - 17, Path.Direction.CW)
            })
            canvas.drawColor(screen.getPixel(screen.width / 2, screen.height - 1))
            val screenHeight = frame.width() * screen.height / screen.width
            canvas.drawBitmap(screen, null, RectF(frame.left, frame.top, frame.right, frame.top + screenHeight), edge)
            File(app.cacheDir, "show-page$index.jpg").outputStream().use {
                check(page.compress(Bitmap.CompressFormat.JPEG, 96, it))
            }
        } finally {
            page.recycle()
        }
    }
}
