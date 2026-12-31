package com.localdiary.android

import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo as Node
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import com.localdiary.android.data.*
import java.io.File
import java.time.*

import androidx.compose.ui.unit.dp
import androidx.room.Room
import kotlinx.coroutines.runBlocking
import android.graphics.Canvas
import android.graphics.Paint

/** Exercises the real drawing, media archive and screens with in-memory records. */
internal fun Instrumentation.verifyLittleJoy() {
    val app=targetContext.applicationContext as DiaryApplication
    val screen=startActivitySync(Intent(targetContext,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
    val day=LocalDate.of(2026,12,11)
    var sequence=0
    fun show(content:@Composable ()->Unit) {
        sequence++
        val identity=sequence
        runOnMainSync { screen.setContent { WarmTheme {
            Column(Modifier.fillMaxSize().background(Paper).safeDrawingPadding()) { key(identity) {content()} }
        } } }
        SystemClock.sleep(850)
    }
    fun find(n:Node?,label:String):Node? {
        if(n==null)return null
        if(n.text?.toString()==label || n.contentDescription?.toString()==label)return n
        for(i in 0 until n.childCount)find(n.getChild(i),label)?.let{return it}
        return null
    }
    fun awaitLabel(label:String):Node {
        repeat(50) {
            uiAutomation.clearCache()
            find(uiAutomation.rootInActiveWindow,label)?.let{return it}
            SystemClock.sleep(100)
        }
        error("Missing $label")
    }
    fun tap(label:String) {
        var n=awaitLabel(label)
        while(!n.isClickable) n=n.parent?:error("Not clickable $label")
        check(n.performAction(Node.ACTION_CLICK))
        SystemClock.sleep(600)
    }
    val root=File(app.cacheDir,"joy-fixture-"+java.util.UUID.randomUUID()).apply{check(mkdir())}
    val prefs=mutableSetOf<String>()
    val local=object:android.content.ContextWrapper(app) {
        override fun getFilesDir()=root
        override fun getCacheDir()=root
        override fun getSharedPreferences(name:String,mode:Int):android.content.SharedPreferences {
            val alias=root.name+name
            prefs.add(alias)
            return app.getSharedPreferences(alias,mode)
        }
    }
    val out=File(app.cacheDir,"joy-art-preview")
    val export=File(app.cacheDir,"joy-art-enabled").exists()
    fun emit(name:String,b:Bitmap) {
        if(export){
            out.mkdirs()
            File(out,"$name.png").outputStream().use{check(b.compress(Bitmap.CompressFormat.PNG,100,it))}
        }
        b.recycle()
    }
    fun shot(name:String) {if(export){SystemClock.sleep(550);emit(name,uiAutomation.takeScreenshot()!!)}}
    fun pass(stage:String)=sendStatus(1,android.os.Bundle().apply {putString("joy",stage)})
    val photos=LocalPhotos(local)
    val a=Room.inMemoryDatabaseBuilder(app,DiaryDatabase::class.java).build()
    val b=Room.inMemoryDatabaseBuilder(app,DiaryDatabase::class.java).build()
    try {
        check(TeaHouse.match("1点点")==TeaHouse.Yi && TeaHouse.match("奈雪的茶（海岸城店）")==TeaHouse.Nai)
        check(TeaHouse.match("喜茶色的小店铺")==null && TeaHouse.match("luckin coffee")==TeaHouse.Luck)
        for (house in TeaHouse.entries) {
            check(TeaHouse.match(house.title) == house && TeaHouse.match(house.title+"（万象城店）")==house)
            check(app.getDrawable(house.host)!=null && app.getDrawable(house.mark)!=null)
        }
        check(TeaHouse.match("Come Wonka 卡旺卡")==TeaHouse.Kawangka && TeaHouse.match("太犇牛手作茶铺（万象汇店）")==TeaHouse.Taibenniu)
        check(TeaHouse.match("卡邦卡")==TeaHouse.Kawangka && TeaHouse.match("太犇牛手作奶茶")==TeaHouse.Taibenniu)
        for (name in listOf("三平方（铜陵万达店）","三平方·园上","铜陵三平方","3㎡","３ｍ²","三平方奶茶长江路店")) {
            check(TeaHouse.match(name) == TeaHouse.Sanpingfang && drinkShopKey(name) == "三平方")
        }
        check(TeaHouse.match("三平方咖啡社")==null)
        check(TeaHouse.match("MANNER COFFEE")==TeaHouse.Manner && TeaHouse.match("茶百道")==null)
        check(TeaHouse.match("古民")==TeaHouse.GoodMe && TeaHouse.match("莫酸奶")==TeaHouse.Yogurt)
        verifyJournalUpgrade(app)
        pass("0.3.48 database upgrade with photo, text and drink")
        val base=day.atTime(10,0).atZone(ZoneId.systemDefault())
        val cups=TeaHouse.entries.flatMapIndexed {i,h->
            List(if(i==0)17 else (7-i).coerceAtLeast(1)){j->
                Thought("cup$i-$j",base.plusDays(j.toLong()).toInstant().toEpochMilli(),base.zone.id,"",isFood=true,
                    foodDetails=FoodDetails(FoodKind.Drink,h.title,"拿铁"))
            }
        }
        val shops=collectDrinkShops(cups)
        check(shops.size==TeaHouse.entries.size && shops[0].page(0).size==10 && shops[0].page(1).size==7)
        check(collectDrinkShops(cups.take(10)).single().pages==1)
        show{SummaryBody{DrinkBook(shops){}}}
        tap("上一张");awaitLabel("集满十杯");tap("下一张");tap("全部店铺 · ${shops.size}");tap("瑞幸");awaitLabel("瑞幸")
        var picked=false
        show{RepeatDrink(cups,null){picked=true}}
        tap("抽一杯");tap("再抽一杯");tap("就这杯");check(picked)
        pass("${shops.size} shops, paging, picker and draw")
        val pal=AvatarLook(AvatarTint.SAGE,AvatarFace.SMILING,decorations=setOf(AvatarTrim.CAT),petCoat=PetCoat.ORANGE)
        val friend=Person("guest","小夏",avatar=pal.encode())
        for(scene in PairScene.entries) emit(scene.name,pairPrint(AvatarLook(),pal,scene))
        show{PairStudio(friend){}}
        tap("碰杯");tap("开饭");tap("生日");shot("pair")
        pass("pairs")
        val ids=TeaHouse.entries.take(6).map{house->
            val stamp=Bitmap.createBitmap(520,360,Bitmap.Config.ARGB_8888)
            stamp.eraseColor(0xfff5f2ed.toInt())
            app.getDrawable(house.host)!!.apply{ setBounds(70,8,450,346);draw(Canvas(stamp)) }
            val bytes=java.io.ByteArrayOutputStream()
            stamp.compress(Bitmap.CompressFormat.PNG,100,bytes)
            stamp.recycle()
            photos.importOriginal(bytes.toByteArray().inputStream())
        }
        val moments=cups.take(6).mapIndexed {i,row -> row.copy(photos=listOf(ids[i]),latitude=22.52+i*.02,longitude=113.93+i*.02)}
        val calendar=calendarRecords(emptyList(),emptyList(),moments)
        val pictures=runBlocking {dayPhotos(calendar.values.flatten(),photos)}
        for(art in StripFriend.entries) {
            check(art.scenes.size==5 && art.scenes.distinct().size==5)
            val strip=runBlocking{stripPrint(app,photos,pictures,YearMonth.from(day),art,false)}
            check(strip.width==720 && strip.height==3420)
            strip.recycle()
            if(!export)continue
            emit("strip-"+art.name,runBlocking{stripPrint(app,photos,pictures.take(4),YearMonth.from(day),art,true)})
        }
        check(pictures.size==6 && stripSelection(pictures,4).distinct().size==4)
        for (size in 5..6) {
            val source = pictures.take(size)
            val four = StripFrames(stripSelection(source,4))
            check(four.replace(-1,source.last().ref) === four)
            val full = four.switchSize(source)
            check(full.refs == source.map { it.ref } && four.refs != full.refs.take(4))
            val again = full.replace(0,full.refs.first()).switchSize(source)
            check(again.refs == four.refs)
            check(again.replace(2,again.refs[2]).switchSize(source).refs == full.refs)
            val swapped = full.replace(0,full.refs.last())
            check(swapped.refs.first() == full.refs.last() && swapped.refs.last() == full.refs.first())
            check(swapped.switchSize(source).switchSize(source).refs == swapped.refs)
            val custom = four.replace(1,full.refs.first { it !in four.refs })
            check(custom.switchSize(source).refs.take(4) == custom.refs)
        }
        val month = YearMonth.from(day)
        check(stripFileName(month,false,true) == "拍贴-$month")
        check(stripFileName(month,false,false) == "拍贴" && stripFileName(month,true,false) == "专题拍贴")
        val sample = pictures.take(2)
        val shifted = sample.mapIndexed { i, row ->
            row.copy(source=CalendarRecord.Moment(moments[i],base.plusMonths(14).plusDays(i+2L)))
        }
        // Changing every date must leave all pixels unchanged when dates are hidden.
        runBlocking {
            val pair = DuoStrip(AvatarLook(),pal,DuoScene.CAMERA)
            for ((topic, duo) in listOf(false to null, true to null, false to pair)) {
                suspend fun hidden(rows: List<DayPhoto>) = stripPrint(app,photos,rows,YearMonth.from(rows.first().source.day),
                    StripFriend.Snap,false,decorated=!topic,duo=duo,topic=topic,showDates=false)
                val first = hidden(sample)
                try {
                    val second = hidden(shifted)
                    try { check(first.sameAs(second)) } finally { second.recycle() }
                } finally { first.recycle() }
            }
        }
        show{ DayPhotos(day,calendar,photos,{},{},true) }
        tap("拍贴机");tap("换成 6 格");tap("抱心");tap("隐藏格间团子");tap("显示格间团子");tap("探头");awaitLabel("拍贴预览");shot("booth");tap("拍贴预览");awaitLabel("拍贴预览")
        var inBooth by mutableStateOf(true)
        var available by mutableStateOf<List<DayPhoto>?>(pictures)
        show {
            val holder = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
            if (inBooth) holder.SaveableStateProvider("strip") {
                BoothSession(available,photos,month) {}
            } else Text("暂离拍贴机")
        }
        fun datesChecked(): Boolean {
            var n = awaitLabel("显示日期")
            while (!n.isCheckable) n = checkNotNull(n.parent)
            return n.isChecked
        }
        check(datesChecked())
        tap("显示日期")
        tap("换成 6 格")
        awaitLabel("拍贴预览")
        check(!datesChecked())
        runOnMainSync { available=null }
        awaitLabel("拍贴机")
        runOnMainSync { available=emptyList() }
        awaitLabel("没有可用照片")
        runOnMainSync { available=pictures }
        awaitLabel("换成 4 格")
        check(!datesChecked())
        runOnMainSync { inBooth=false }
        awaitLabel("暂离拍贴机")
        runOnMainSync { inBooth=true }
        awaitLabel("换成 4 格")
        check(!datesChecked())
        tap("换成 4 格")
        tap("显示日期")
        check(datesChecked())
        pass("photo booth")
        val wav=java.nio.ByteBuffer.allocate(48044).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        wav.put("RIFF".toByteArray()).putInt(wav.capacity()-8).put("WAVEfmt ".toByteArray())
            .putInt(16).putShort(1).putShort(1).putInt(8000).putInt(16000).putShort(2).putShort(16)
            .put("data".toByteArray()).putInt(48000)
        val sound=photos.importOriginal(wav.array().inputStream())
        val lay=DiaryPhotoLayout(listOf("今天去海边。回家了。"),emptyList()).insertGallery(0,6,ids.take(3)).withVoice(ids[1],sound)
        val group=lay.pieces().filterIsInstance<DiaryPiece.Gallery>().single()
        check(group.refs==ids.take(3))
        val withTwo=lay.withVoice(ids[2],ids[4])
        check(withTwo.pieces().filterIsInstance<DiaryPiece.Gallery>().single().refs==group.refs)
        check(withTwo.withVoice(ids[2],null)==lay)
        check(withTwo.withVoice(ids[1],ids[5]).voices[ids[1]]==ids[5])
        val unfolded=lay.unfoldGallery(group)
        val piece=unfolded.pieces().filterIsInstance<DiaryPiece.Photo>()[1]
        val moved=unfolded.moveBlock(piece,0,0)
        check(moved.photos.take(2)==listOf(ids[1],sound) && moved.voices[ids[1]]==sound)
        check(moved.withVoice(ids[1],null).voices.isEmpty() && moved.body.diaryPreview()=="今天去海边。回家了。")
        val entry=DiaryEntry("voice",day.toEpochDay(),0,"",lay.body,lay.offsets,photos=lay.photos)
        runBlocking {
            check(!a.diaries().hasWrittenYear(day.toEpochDay(),day.plusDays(1).toEpochDay()))
            a.diaries().save(entry)
            check(a.diaries().hasWrittenYear(day.toEpochDay(),day.plusDays(1).toEpochDay()))
            val back=checkNotNull(a.postcard(photos,ids[1]))
            a.writePostcard(ids[1],back,"回家了")
            check(a.keepsakes().snapshot().single().photos.isEmpty())
            check(a.postcard(photos,ids[0])?.row==null)
            val complete=File(root,"with-postcard.zip")
            complete.outputStream().use {exportJournal(a,photos,it,draftSnapshot=emptyMap<String,String>())}
            readJournal(b,photos,complete,true)
            val restored=b.diaries().find(entry.id)!!.photos[1]
            check(b.postcard(photos,restored)?.row?.note=="回家了")
            val updated=checkNotNull(a.postcard(photos,ids[1]))
            a.writePostcard(ids[1],updated,"")
            check(a.postcard(photos,ids[1])?.row==null)
            val zip=File(root,"photo.zip")
            zip.outputStream().use{ exportJournal(a,photos,it,day.year) }
            readJournal(b,photos,zip,true)
            val copy=checkNotNull(b.diaries().find(entry.id))
            val layout=DiaryPhotoLayout.from(copy.markdown,copy.photos,copy.photoOffsets)
            val album=layout.pieces().filterIsInstance<DiaryPiece.Gallery>().single()
            check(album.refs.size==3)
            val audio=checkNotNull(layout.voices[album.refs[1]])
            check(photos.original(audio).readBytes().contentEquals(wav.array()))
            check(inspectMedia(photos.original(audio))?.kind==MediaKind.Audio)
        }
        show{ PhotoViewer(photos,ids[1]){} }
        tap("翻到背面");awaitLabel("照片背面");tap("翻回正面");awaitLabel("今昔对比")
        show{ DiaryPhotoNote(ids[1],photos,false,onView={},voice=sound) }
        tap("听照片");tap("暂停");tap("播放")
        pass("photo recording, move, expand, archive, restore, playback")
        val r=WritingRhythm(kotlin.random.Random(2))
        r.open(100000L);r.edit(-20,101000L)
        check(r.sample(101500L,false).pose==Pose.Stunned)
        check((1..80).any{val now=101000L+it*6000L;r.edit(2,now);r.sample(now+3300,false).pose==Pose.Daydream})
        val scenes=Bitmap.createBitmap(1120,496,Bitmap.Config.ARGB_8888)
        scenes.eraseColor(0xfff6f7f8.toInt())
        val art=MochiArtist()
        val canvas=Canvas(scenes)
        listOf(Pose.Daydream,Pose.Stunned).forEachIndexed { y,pose->
            listOf(0f,.68f,1.4f,2.22f).forEachIndexed { x,t->
                canvas.save();canvas.translate(x*280f,y*248f)
                art.paint(canvas,280f,248f,pose,t)
                canvas.restore()
            }
        }
        emit("motion",scenes)
        show{ DiaryMapScreen(app.maps,emptyList(),emptyList(),moments,photos,null,{},{},{}) }
        tap("地图时光机");awaitLabel("累计 1 条记录");tap("播放足迹");tap("暂停回放");tap("播放足迹")
        SystemClock.sleep(7200)
        awaitLabel("累计 6 条记录");tap("吃喝");awaitLabel("累计 6 条记录");if(export)SystemClock.sleep(26000);shot("map");tap("退出时光机")
        pass("daydream, erase, map timeline")
        show {Column(Modifier.padding(18.dp),verticalArrangement=Arrangement.spacedBy(14.dp)){
            Text("饮品集点卡",style=MaterialTheme.typography.titleLarge)
            DrinkPage(shops[0]){}
            DrinkPage(shops[3]){}
        }}
        awaitLabel("喜茶");shot("cards")
    } finally {
        runOnMainSync {screen.finish()}
        a.close();b.close()
        prefs.forEach {app.getSharedPreferences(it,0).edit().clear().commit();app.deleteSharedPreferences(it)}
        check(root.canonicalFile.parentFile==app.cacheDir.canonicalFile && root.deleteRecursively())
    }
}
