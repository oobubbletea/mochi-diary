package com.localdiary.android

import android.app.Instrumentation
import android.content.Intent
import android.graphics.*
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo as Node
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.*
import com.localdiary.android.data.*
import java.io.*
import java.time.LocalDate
import java.util.UUID

internal fun Instrumentation.verifyTray(artOnly:Boolean=false,drawOnly:Boolean=false,delights:Boolean=false,middle:Boolean=false) {
    val app=targetContext.applicationContext as DiaryApplication
    val screen=startActivitySync(Intent(targetContext,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
    val key="new-diary/"+UUID.randomUUID()
    val refs=mutableListOf<String>()
    val today=LocalDate.now()
    fun documentPicker(sample:File):androidx.activity.result.ActivityResultRegistryOwner {
        val uri=androidx.core.content.FileProvider.getUriForFile(app,app.packageName+".cards",sample)
        val owner=object:androidx.activity.result.ActivityResultRegistryOwner {
            override val activityResultRegistry=object:androidx.activity.result.ActivityResultRegistry(){
                override fun <I,O> onLaunch(requestCode:Int, contract:androidx.activity.result.contract.ActivityResultContract<I,O>,
                    input:I,options:androidx.core.app.ActivityOptionsCompat?){
                    check(contract is androidx.activity.result.contract.ActivityResultContracts.OpenDocument)
                    dispatchResult(requestCode,android.app.Activity.RESULT_OK,Intent().setData(uri))
                }
            }
        }
        return owner
    }
    fun find(n:Node?,label:String):Node? {
        if(n==null)return null
        if(n.text?.toString()==label || n.contentDescription?.toString()==label)return n
        for(i in 0 until n.childCount)find(n.getChild(i),label)?.let{return it}
        return null
    }
    fun root(view:android.view.View):RootForTest? {
        if (view is RootForTest) return view
        if (view is android.view.ViewGroup) for (i in 0 until view.childCount) {
            root(view.getChildAt(i))?.let { return it }
        }
        return null
    }
    // Resolve short-lived actions in the app process. Traversing the entire
    // accessibility tree via ADB can outlast the undo snackbar on a slow AVD.
    fun editorControl(label:String,click:Boolean=false) {
        val deadline=SystemClock.uptimeMillis()+20000L
        while (SystemClock.uptimeMillis()<deadline) {
            var found=false
            runOnMainSync {
                val owner=root(screen.window.decorView)?.semanticsOwner ?: return@runOnMainSync
                val node=owner.getAllSemanticsNodes(true).lastOrNull { n ->
                    (label in n.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() ||
                        n.config.getOrNull(SemanticsProperties.Text)?.any { it.text==label }==true) &&
                        (!click || !n.boundsInWindow.isEmpty && SemanticsActions.OnClick in n.config)
                } ?: return@runOnMainSync
                found=!click || node.config[SemanticsActions.OnClick].action?.invoke()==true
            }
            if (found) return
            SystemClock.sleep(60)
        }
        var visible=emptyList<String>()
        runOnMainSync {
            val nodes=root(screen.window.decorView)?.semanticsOwner?.getAllSemanticsNodes(true).orEmpty()
            visible=nodes.mapNotNull { node ->
                val labels=node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() +
                    node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
                labels.firstOrNull { it.startsWith("托盘照片 ") || it=="撤销" || it.startsWith("已插入 ") }
                    ?.let { "$it ${node.boundsInWindow}" }
            }
        }
        val active=app.drafts.read(key)?.attachedPhotos()?.map(refs::indexOf)
        error("Missing control $label; attached=$active controls=$visible")
    }
    fun waitFor(label:String,click:Boolean=false){
        val deadline=SystemClock.uptimeMillis()+25000L
        while (SystemClock.uptimeMillis()<deadline) {
            uiAutomation.clearCache()
            var n=find(uiAutomation.rootInActiveWindow,label)
            if(!click && n!=null)return
            while(n!=null && !n.isClickable)n=n.parent
            if(click && n!=null && n.performAction(Node.ACTION_CLICK)){ SystemClock.sleep(380);return }
            SystemClock.sleep(120)
        }
        error("Missing "+label)
    }
    fun Bitmap.output(name:String){
        File(app.cacheDir,"tray-$name.png").outputStream().use { compress(Bitmap.CompressFormat.PNG,100,it) }
        recycle()
    }
    fun shot(name:String) {
        SystemClock.sleep(900)
        val full=checkNotNull(uiAutomation.takeScreenshot())
        Bitmap.createScaledBitmap(full,390,390*full.height/full.width,true).output(name)
        full.recycle()
    }
    var saved:List<String>?=null
    fun edit(id:Int) = runOnMainSync {screen.setContent { WarmTheme {
        androidx.compose.runtime.key(id) {
            Column(Modifier.fillMaxSize().background(CardPaper).systemBarsPadding().imePadding()){
                RecordEditor(key,true,"",emptyList(),today,app.photos,false,onBack={},
                    onSave={ _,items,_,_,_,_,_,_->saved=items },onDelete=null)
            }
        }
    } } }
    try {
        if(delights){
            val swatch = Bitmap.createBitmap(48,48,Bitmap.Config.ARGB_8888)
            try {
                check(photoInk(swatch)==null)
                swatch.eraseColor(Color.GRAY)
                check(photoInk(swatch)==Color.GRAY)
                swatch.eraseColor(Color.rgb(23,22,23))
                val caramel = Color.rgb(210,140,88)
                Canvas(swatch).drawRect(17f,12f,31f,36f,Paint().apply { color=caramel })
                check(photoInk(swatch)==caramel)
            } finally { swatch.recycle() }
            var revision=0
            fun show(body:@androidx.compose.runtime.Composable ()->Unit){
                val id=++revision
                runOnMainSync {screen.setContent { WarmTheme {
                    androidx.compose.runtime.key(id){
                        Column(Modifier.fillMaxSize().background(Paper).systemBarsPadding()){body()}
                    }
                } } }
                SystemClock.sleep(450)
            }
            val rhythm=WritingRhythm(kotlin.random.Random(17))
            rhythm.open(1000)
            check(rhythm.sample(10100,false,false).pose!=Pose.Yawn)
            check(rhythm.sample(10100,false,true).pose==Pose.Yawn)
            check(rhythm.sample(58200,true,true).pose==Pose.Water)
            rhythm.edit(1,58300)
            check(rhythm.sample(58400,true,true).pose!=Pose.Water)
            val film=Bitmap.createBitmap(840,496,Bitmap.Config.ARGB_8888)
            val c=Canvas(film)
            c.drawColor(Color.WHITE)
            val artist=MochiArtist()
            for((r,pose) in listOf(Pose.Yawn,Pose.Water).withIndex()){
                for((col,t) in listOf(.15f,2.92f,4.55f).withIndex()){
                    c.save()
                    c.translate(280f*col,248f*r)
                    artist.paint(c,280f,248f,pose,t,true)
                    c.restore()
                }
            }
            film.output("night")
            val tea=Thought("drink",today.atStartOfDay(java.time.ZoneId.of("Asia/Shanghai")).toInstant().toEpochMilli(),
                "Asia/Shanghai","小秋推荐的",true,FoodDetails(FoodKind.Drink,"三号椰","椰子水"))
            val withMe=Person("a","小禾",meetings=listOf("food/drink"),
                avatar=AvatarLook(AvatarTint.PEACH,AvatarFace.SMILING,decorations=setOf(AvatarTrim.FLOWER)).encode())
            val mentioned=Person("b","小秋",mentions=listOf("food/drink"))
            val pair=drinkCompanions(tea,listOf(mentioned,withMe))
            check(pair==listOf(withMe))
            val pairDb=androidx.room.Room.inMemoryDatabaseBuilder(app,
                com.localdiary.android.data.DiaryDatabase::class.java).build()
            try {
                fun sleeve(people:List<Person>)=show {
                    androidx.compose.runtime.CompositionLocalProvider(LocalAnnualDatabase provides pairDb) {
                        CupSleeveAction(tea,people)
                    }
                }
                sleeve(emptyList())
                waitFor("双人杯套",true)
                waitFor("和谁碰杯")
                waitFor("新建人物")
                val other=Person("c","小夏")
                kotlinx.coroutines.runBlocking {
                    pairDb.thoughts().save(tea)
                    listOf(withMe,mentioned,other).forEach { pairDb.personal().save(it) }
                }
                sleeve(pair)
                waitFor("双人杯套",true)
                waitFor("和小禾一起")
                waitFor("已记为同行")
                shot("sleeve")
                waitFor("换个朋友",true)
                waitFor("小夏",true)
                waitFor("和小夏一起")
                waitFor("记为同行",true)
                waitFor("已记为同行")
                kotlinx.coroutines.runBlocking {
                    check("food/drink" in checkNotNull(pairDb.personal().person(other.id)).meetings)
                    check(checkNotNull(pairDb.personal().person(mentioned.id)).meetings.isEmpty())
                }
                sleeve(pair+other)
                waitFor("双人杯套",true)
                waitFor("小夏",true)
                waitFor("和小夏一起")
                waitFor("换个朋友",true)
                waitFor("小禾",true)
                waitFor("和小禾一起")
            } finally {
                show {}
                pairDb.close()
            }
            val records=listOf(Place(22.54,114.05),Place(30.94,117.81),Place(22.60,113.99),Place(31.23,121.47),
                Place(23.13,113.26),Place(23.10,113.28),Place(23.17,113.25))
                .mapIndexed{i,point->MapRecord("r"+i,MapKind.Thought,point,today.minusDays(i.toLong()),i.toLong(),
                    "随手记"+i,"",emptyList(),null)}
            val marks=kotlinx.coroutines.runBlocking{cityMarks(records,app.placeNames)}
            check(marks.singleOrNull{it.name=="深圳"}?.visits?.size==2 && marks.any{it.name=="铜陵"}){marks.map{it.name}.toString()}
            check(marks.single{it.name=="广州"}.visits.size==3)
            var opened:String?=null
            val prefs=app.cityArtPrefs()
            check(prefs===targetContext.getSharedPreferences("checks-city-art-v1",0))
            val sample=File.createTempFile("city-example",".png",File(app.cacheDir,"story-cards").apply{mkdirs()})
            try {
                prefs.edit().remove("深圳").commit()
                val owner=documentPicker(sample)
                fun cityFile(id:Int){
                    val image=BitmapFactory.decodeResource(app.resources,id)
                    sample.outputStream().use{image.compress(Bitmap.CompressFormat.PNG,100,it)}
                    image.recycle()
                }
                fun passport()=show{
                    androidx.compose.runtime.CompositionLocalProvider(
                        androidx.activity.compose.LocalActivityResultRegistryOwner provides owner
                    ){CityPassport(records,{}){opened=it.id}}
                }
                passport()
                waitFor("深圳")
                waitFor("深圳",true)
                waitFor("自定义邮戳",true)
                cityFile(R.drawable.drink_sanpingfang_seal)
                waitFor("选择我的画",true)
                waitFor("换一张画")
                sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
                waitFor("自定义邮戳")
                check(!prefs.contains("深圳"))
                waitFor("自定义邮戳",true)
                waitFor("选择我的画",true)
                waitFor("换一张画")
                cityFile(TeaHouse.Yee3.host)
                waitFor("换一张画",true)
                shot("postmark")
                waitFor("保存邮戳",true)
                waitFor("更换邮戳图案")
                val custom=app.writingSnapshot(emptyList()).checkedCityArt()
                check(!custom["深圳"].isNullOrBlank() && "铜陵" !in custom)
                app.mergeCityArt(mapOf("深圳" to "invalid-overwrite"))
                check(prefs.getString("深圳",null)==custom["深圳"])
                passport()
                waitFor("深圳")
                shot("cities")
                waitFor("深圳",true)
                waitFor("更换邮戳图案",true)
                waitFor("恢复默认图案",true)
                waitFor("保存邮戳",true)
                waitFor("自定义邮戳")
                check(!prefs.contains("深圳"))
                app.mergeCityArt(custom)
                check(app.writingSnapshot(emptyList()).checkedCityArt()==custom)
                check(org.json.JSONObject().checkedCityArt().isEmpty())
                waitFor("随手记2",true)
                check(opened=="r2")
            }finally{
                sample.delete()
                prefs.edit().remove("深圳").commit()
            }
            val month=today.withDayOfMonth(1)
            val days=(0 until 10).associate { i ->
                val img=BitmapFactory.decodeResource(app.resources,TeaHouse.entries[i].host)
                val buf=ByteArrayOutputStream()
                img.compress(Bitmap.CompressFormat.PNG,100,buf)
                refs+=app.photos.importOriginal(ByteArrayInputStream(buf.toByteArray()))
                img.recycle()
                val date=month.plusDays(i*2L)
                val row=tea.copy(id="p$i",createdAt=date.atStartOfDay(java.time.ZoneId.of("Asia/Shanghai")).toInstant().toEpochMilli(),
                    photos=listOf(refs.last()))
                date to listOf(CalendarRecord.Moment(row))
            }
            show { DiaryCalendar(days,app.photos,month.toEpochDay(),{},{},false,{}) }
            waitFor("照片日历",true)
            waitFor("本月拾色")
            shot("colors")
            waitFor("本月拾色",true)
            waitFor("查看1日原图")
            shot("swatches")
            waitFor("选中5日",true)
            waitFor("查看5日原图")
            shot("color-five")
            waitFor("查看5日原图",true)
            waitFor("3 / 10")
            shot("original")
            return
        }
        if(drawOnly) {
            val at=today.minusDays(3).atTime(14,0).atZone(java.time.ZoneId.of("Asia/Shanghai")).toInstant().toEpochMilli()
            val tea=Thought("tea",at,"Asia/Shanghai","有点甜",true,FoodDetails(FoodKind.Drink,"三号椰","抹茶椰子水","下次试试少冰"))
            val cups=listOf(tea,
                tea.copy(id="tea2",createdAt=at-1000,foodDetails=FoodDetails(FoodKind.Drink,"去茶山","糯米奶茶","记得加一份米麻薯")),
                tea.copy(id="tea3",createdAt=at-2000,foodDetails=FoodDetails(FoodKind.Drink,"裕莲茶楼","茶钻琥珀奶","茶钻多一点")),
                tea.copy(id="alias",createdAt=at-3000,foodDetails=tea.foodDetails.copy(shopName="Yee3丨三号椰")),
                tea.copy(id="deleted",createdAt=at,deletedAt=at+1000,text="已删",foodDetails=tea.foodDetails.copy(drinkName="抹茶拿铁")),
                tea.copy(id="future",createdAt=at+86400000,text="明天",foodDetails=tea.foodDetails.copy(nextOrder="未来")),
                tea.copy(id="current",createdAt=at,text="正在编辑",foodDetails=tea.foodDetails.copy(drinkName="桂花乌龙")))
            val history=orderHistory(cups,"current",at)
            check(history.size==4)
            check(repeatOrders(history,null).map{it.id}==listOf("tea","tea2","tea3"))
            check(repeatOrders(history,"MilkTea").map{it.id}==listOf("tea2"))
            check(previousOrder(cups,"Yee3","抹茶椰子水","current",at)=="下次试试少冰")
            check(previousDrinkNotes(cups,"Yee3","current",at)==mapOf("抹茶椰子水" to "有点甜"))
            val rng=kotlin.random.Random(9)
            for(size in 2..20){
                var last:Int?=null
                repeat(20) {
                    val deck=drinkRound(size,last,rng)
                    check(deck.toSet()==(0 until size).toSet() && deck.first()!=last)
                    last=deck.last()
                }
            }
            var selected:FoodDetails?=null
            runOnMainSync {screen.setContent { WarmTheme {
                Column(Modifier.fillMaxSize().background(CardPaper).systemBarsPadding()){
                    RepeatDrink(history,null){ selected=it }
                }
            } } }
            waitFor("抽一杯",true)
            waitFor("1 / 3")
            waitFor("再抽一杯",true)
            waitFor("2 / 3")
            waitFor("再抽一杯",true)
            waitFor("3 / 3")
            waitFor("重新洗牌",true)
            waitFor("1 / 3")
            waitFor("就这杯",true)
            check(selected in cups.take(3).map{it.foodDetails})
            val blank=tea.copy(id=key,createdAt=at+3600000,text="",foodDetails=FoodDetails(FoodKind.Drink))
            runOnMainSync { screen.setContent { WarmTheme {
                Column(Modifier.fillMaxSize().background(Paper).systemBarsPadding().imePadding()) {
                    RecordEditor(key,false,"",emptyList(),today,app.photos,false,{},thought=blank,
                        foodHistory=cups.dropLast(1),onDelete=null,onSave={_,_,_,_,_,_,_,_->error("Unexpected save")})
                }
            } } }
            waitFor("抽一杯",true)
            waitFor("1 / 3")
            shot("draw")
            waitFor("就这杯",true)
            SystemClock.sleep(650)
            val draft=checkNotNull(app.drafts.read("moment/"+key))
            check(cups.take(3).any {
                it.foodDetails.shopName==draft.getString("shop") && it.foodDetails.drinkName==draft.getString("drink")
            })
            return
        }
        check(TeaHouse.match("CoCo 都可（深圳店）")==TeaHouse.Coco)
        check(TeaHouse.match("林里 · 手打柠檬茶")==null && drinkShopKey("林里")==drinkShopKey("LINLEE"))
        check(TeaHouse.match("7分甜咖啡")==null)
        val sheet=Bitmap.createBitmap(1080,((TeaHouse.entries.size+4)/5)*235,Bitmap.Config.ARGB_8888)
        val c=Canvas(sheet)
        val pen=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            textSize=29f;textAlign=Paint.Align.CENTER;typeface=app.resources.getFont(R.font.oppo_sans_4)
        }
        c.drawColor(0xfff2f3f5.toInt())
        for((i,shop) in TeaHouse.entries.withIndex()){
            val x=216f*(i%5); val y=235f*(i/5)
            pen.color=Color.WHITE
            c.drawRoundRect(x+6,y+6,x+210,y+229,26f,26f,pen)
            val img=BitmapFactory.decodeResource(app.resources,shop.host)
            c.drawBitmap(img,null,RectF(x+13,y+9,x+203,y+178),pen)
            pen.color=0xff383b3c.toInt()
            c.drawText(shop.title,x+108,y+210,pen)
            if(i in 15..19){
                val buf=ByteArrayOutputStream()
                img.compress(Bitmap.CompressFormat.PNG,100,buf)
                refs+=app.photos.restoreDraftPhoto(UUID.randomUUID().toString(),buf.size().toLong()){ buf.toByteArray().inputStream() }
            }
            img.recycle()
        }
        sheet.output("all")
        if(artOnly){
            val newShops=listOf("去茶山","茶月山","郑世隆","蔻蔻椰","三号椰","踢倒公园","裕莲茶楼","三平方")
            val examples=listOf("去茶山（深圳店）","COTX 茶月山","郑世隆古法泰茶","蔻蔻椰·鲜萃椰子水",
                "Yee3丨三号椰","Tidoo Park 踢倒公园","裕蓮茶樓","３㎡")
            check(examples.map { TeaHouse.match(it)?.title }==newShops)
            check(listOf("书亦","沪上阿姨","益禾堂","甜啦啦","7分甜","柠季","林里","挞柠","柠檬向右","乐乐茶").all{TeaHouse.match(it)==null})
            val prefs=app.drinkArtPrefs()
            check(prefs===targetContext.getSharedPreferences("checks-drink-art-v1",0))
            val shop="街角奶茶铺"
            val drawings=File(app.cacheDir,"story-cards").apply{mkdirs()}
            val sample=File.createTempFile("tea-example",".png",drawings)
            try {
                val owner=documentPicker(sample)
                fun example(id:Int){
                    val img=BitmapFactory.decodeResource(app.resources,id)
                    sample.outputStream().use {img.compress(Bitmap.CompressFormat.PNG,100,it)}
                    img.recycle()
                }
                val rows=collectDrinkShops((List(10){shop}+newShops).mapIndexed {i,title->
                    Thought("illustration$i",System.currentTimeMillis()-i,"Asia/Shanghai","",isFood=true,
                        foodDetails=FoodDetails(FoodKind.Drink,title,"珍珠奶茶"))
                })
                runOnMainSync {screen.setContent { WarmTheme {
                    androidx.compose.runtime.CompositionLocalProvider(androidx.activity.compose.LocalActivityResultRegistryOwner provides owner){
                        Column(Modifier.fillMaxSize().background(Paper).systemBarsPadding().padding(horizontal=androidx.compose.ui.unit.Dp(14f))){
                            DrinkBook(rows){}
                        }
                    }
                } } }
                waitFor("自定义店铺",true)
                waitFor("画一家新店")
                shot("library")
                waitFor(shop,true)
                example(R.drawable.drink_sanpingfang)
                waitFor("选择团子图片",true)
                waitFor("轻触更换")
                waitFor("保存店铺图案",true)
                waitFor("我的画")
                val single=app.writingSnapshot(emptyList()).checkedDrawings().single()
                check(single.host.isNotBlank() && single.seal.isEmpty())
                waitFor(shop,true)
                example(R.drawable.drink_sanpingfang_seal)
                waitFor("选择杯章图片",true)
                shot("drawing")
                waitFor("保存店铺图案",true)
                waitFor("我的画")
                val both=app.writingSnapshot(emptyList()).checkedDrawings().single()
                check(both.host==single.host && both.seal.isNotBlank() && both.host!=both.seal)
                waitFor("返回",true)
                waitFor("集满十杯")
                shot("card")
                waitFor("全部店铺 · ${rows.size}",true)
                waitFor("三平方")
                shot("shops")
                waitFor(shop,true)
                waitFor("自定义店铺",true)
                waitFor(shop,true)
                waitFor("恢复默认图案",true)
                waitFor("移除",true)
                waitFor("通用图案")
                check(!prefs.contains(artKey(shop)))
                app.mergeDrawings(listOf(both))
                app.mergeDrawings(listOf(single))
                check(app.writingSnapshot(emptyList()).checkedDrawings().single()==both)
            } finally {
                prefs.edit().remove(artKey(shop)).commit()
                sample.delete()
            }
            return
        }
        if (middle) {
            // The remaining pictures belong between the two paragraphs, even
            // after clearing focus for the sheet and undoing the first layout.
            val opening = "本来只想躲雨，坐下来才发现，窗边刚好能看见花店。"
            val closing = "雨都停了，我们还在猜路过的人会带走哪一束花。"
            val coffee = context.assets.open("sample-coffee.png").use { it.readBytes() }
            val cup = app.photos.restoreDraftPhoto(UUID.randomUUID().toString(),coffee.size.toLong()) {
                coffee.inputStream()
            }
            refs.add(0,cup)
            val sequence = refs.take(4)
            app.drafts.write(key,today.toEpochDay(),opening+closing,emptyList(),emptyList(),null,
                tray=sequence,position=intArrayOf(0,opening.length,0))
            edit(3)
            editorControl("托盘照片 1",true)
            editorControl("托盘照片 1，已插入")
            fun verifyInsertion(expected:List<String>) {
                val snapshot=checkNotNull(app.drafts.read(key))
                val numbers=snapshot.attachedPhotos().map(refs::indexOf)
                check(snapshot.attachedPhotos()==expected) { "Order $numbers cursor ${snapshot.optJSONArray("position")} offsets ${snapshot.photoOffsets()}" }
                check(snapshot.photoOffsets()==List(expected.size){opening.length}) { "Offsets ${snapshot.photoOffsets()}, expected ${opening.length}" }
                check(snapshot.getString("body")==opening+closing)
            }
            verifyInsertion(listOf(cup))
            editorControl("保存日记",true)
            waitFor("上下铺开",true)
            editorControl("已插入 3 张照片")
            verifyInsertion(sequence)
            editorControl("撤销",true)
            editorControl("托盘照片 2")
            verifyInsertion(listOf(cup))
            val returned=checkNotNull(app.drafts.read(key)).getJSONArray("position")
            check(returned.getInt(0)==1 && returned.getInt(1)==0)
            editorControl("保存日记",true)
            waitFor("继续编辑",true)
            editorControl("托盘照片 3")
            shot("between")
            editorControl("保存日记",true)
            waitFor("左右滑动",true)
            editorControl("托盘照片 3，已插入")
            val final=checkNotNull(app.drafts.read(key))
            val page=DiaryPhotoLayout.from(final.getString("body"),final.attachedPhotos(),final.photoOffsets())
            val gallery=page.pieces().filterIsInstance<DiaryPiece.Gallery>().single()
            check(page.photos==sequence && gallery.firstRun==1 && gallery.refs==sequence.drop(1))
            check(page.unfoldGallery(gallery).runs==listOf(opening,"","","",closing))
            return
        }
        app.drafts.write(key,today.toEpochDay(),"今天和小夏去探店，拍了好多照片。",emptyList(),emptyList(),null,tray=refs)
        edit(1)
        waitFor("托盘照片 3",true)
        waitFor("托盘照片 3，已插入")
        shot("editor")
        val state=checkNotNull(app.drafts.read(key))
        check(state.trayPhotos()==refs && state.attachedPhotos()==listOf(refs[2]))
        check(state.strings("photos").size==refs.size)
        val restoredKey="new-diary/"+UUID.randomUUID()
        val file=File.createTempFile("tray-", ".zip",app.cacheDir)
        val copies=mutableListOf<String>()
        try {
            java.util.zip.ZipOutputStream(file.outputStream()).use {
                writeDraftArchive(it,app.photos,mapOf(restoredKey to state.toString()))
            }
            java.util.zip.ZipFile(file).use { zip->
                val plan=RestorePlan(zip,app.photos,true,emptyMap(),mutableListOf(),mutableSetOf())
                val count=kotlinx.coroutines.runBlocking {
                    restoreDraftArchive(zip,app.photos,true,copies,mutableMapOf(),plan,mutableMapOf())
                }
                check(count.images==5)
            }
            val restored=checkNotNull(app.drafts.read(restoredKey))
            check(restored.attachedPhotos()==listOf(restored.trayPhotos()[2]))
            restored.trayPhotos().forEachIndexed { i,ref->
                check(app.photos.readableFile(ref).readBytes().contentEquals(app.photos.readableFile(refs[i]).readBytes()))
            }
        } finally {
            app.drafts.clear(restoredKey)
            copies.forEach(app.photos::discardDraftPhoto)
            file.delete()
        }
        edit(2)
        waitFor("托盘照片 3，已插入")
        waitFor("托盘照片 1",true)
        waitFor("托盘照片 1，已插入")
        waitFor("保存日记",true)
        if (app.packageName.endsWith(".daycheck")) {
            val decision = checkNotNull(app.drafts.read(key))
            check(decision.attachedPhotos() == listOf(refs[2],refs[0]) && decision.trayPhotos() == refs) {
                "Active: " + decision.attachedPhotos().map(refs::indexOf) + " tray: " + decision.trayPhotos().map(refs::indexOf)
            }
        }
        waitFor("还有 3 张照片没插入")
        check(saved==null)
        shot("remaining")
        waitFor("上下铺开",true)
        editorControl("已插入 3 张照片")
        editorControl("撤销",true)
        editorControl("托盘照片 4")
        check(app.drafts.read(key)?.attachedPhotos()==listOf(refs[2],refs[0]))
        waitFor("保存日记",true)
        waitFor("左右滑动",true)
        editorControl("托盘照片 4，已插入")
        val grouped=checkNotNull(app.drafts.read(key))
        val layout=DiaryPhotoLayout.from(grouped.getString("body"),grouped.attachedPhotos(),grouped.photoOffsets())
        check(layout.pieces().filterIsInstance<DiaryPiece.Gallery>().single().refs==listOf(refs[1],refs[3],refs[4]))
        editorControl("托盘照片 4，已插入",true)
        editorControl("2 / 3")
        check(app.drafts.read(key)?.attachedPhotos()==grouped.attachedPhotos())
        shot("located")
        val expected = listOf(refs[2],refs[0],refs[1],refs[3],refs[4])
        check(grouped.attachedPhotos()==expected) {
            "Tray draft order " + grouped.attachedPhotos().map(refs::indexOf) +
                " at " + grouped.optJSONArray("position") + " offsets " + grouped.photoOffsets()
        }
        editorControl("保存日记",true)
        val until = SystemClock.uptimeMillis() + 5000L
        var committed: List<String>? = null
        do {
            runOnMainSync { committed = saved }
            if (committed == null) SystemClock.sleep(60)
        } while (committed == null && SystemClock.uptimeMillis() < until)
        check(committed==expected) { "Tray saved order " + committed?.map(refs::indexOf) }
        val shops=collectDrinkShops((TeaHouse.entries.drop(15).map{it.title}+"街角奶茶铺").mapIndexed {i,title->
            Thought("tea$i",today.atStartOfDay(java.time.ZoneId.of("Asia/Shanghai")).plusHours(12).toInstant().toEpochMilli()-i,
                "Asia/Shanghai","",isFood=true,foodDetails=FoodDetails(FoodKind.Drink,title,"珍珠奶茶"))
        })
        runOnMainSync {screen.setContent { WarmTheme {
            Column(Modifier.fillMaxSize().background(Paper).systemBarsPadding()){DrinkBook(shops){}}
        } } }
        waitFor("全部店铺 · ${shops.size}",true)
        waitFor("茶颜悦色")
        shot("book")
        waitFor("去茶山",true)
        waitFor("去茶山")
    } finally {
        runOnMainSync {screen.finish()}
        app.drafts.clear(key)
        if(drawOnly)app.drafts.clear("moment/"+key)
        if(delights)refs.forEach(app.photos::remove) else refs.forEach(app.photos::discardDraftPhoto)
    }
}
