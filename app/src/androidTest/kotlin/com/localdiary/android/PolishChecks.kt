package com.localdiary.android

import android.content.Intent
import android.graphics.*
import android.app.Instrumentation
import android.os.SystemClock
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.compose.runtime.Composable
import com.localdiary.android.data.*
import java.io.File
import java.time.*
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.json.JSONObject

internal fun Instrumentation.verifyPolish(app:DiaryApplication,db:DiaryDatabase,day:LocalDate,files:MutableList<File>,
    show:(@Composable ()->Unit)->Unit,tap:(String)->Unit,shot:(String)->Unit,await:(String)->AccessibilityNodeInfo) {
    fun Bitmap.save(tag:String) {
        File(app.cacheDir,"ease-$tag.png").outputStream().use{check(compress(Bitmap.CompressFormat.PNG,100,it))}
        recycle()
    }
    val look=AvatarLook(AvatarTint.PEACH,AvatarFace.SMILING)
    val person=Person("summer","小夏",avatar=look.encode())
    val duet=DuoStrip(AvatarLook(),look,DuoScene.MUSIC)
    val sheet=Bitmap.createBitmap(1440,396*((DuoScene.entries.size+1)/2),Bitmap.Config.ARGB_8888)
    val canvas=Canvas(sheet)
    canvas.drawColor(Color.WHITE)
    val pen=Paint(Paint.ANTI_ALIAS_FLAG).apply{textSize=37f;textAlign=Paint.Align.CENTER;typeface=app.resources.getFont(R.font.oppo_sans_4)}
    DuoScene.entries.forEachIndexed {i,scene->
        val x=i%2*720f;val y=i/2*396f
        pen.color=scene.paper.toInt()
        canvas.drawRoundRect(x+14,y+14,x+706,y+382,48f,48f,pen)
        val duo=duet.copy(scene=scene)
        check(((0..4).map{duo.gap(it).scene}+scene).distinct().size==6)
        duo.draw(canvas,x+100,y+18,520f)
        pen.color=0xff465056.toInt()
        canvas.drawText(scene.label,x+360,y+344,pen)
    }
    sheet.save("actions")
    val photos=app.photos
    val refs=List(6){n->
        val ref=UUID.randomUUID().toString()
        val file=photos.original(ref)
        file.parentFile?.mkdirs();files+=file
        val bmp=Bitmap.createBitmap(640,414,Bitmap.Config.ARGB_8888)
        bmp.eraseColor(listOf(0xfff9f6ef,0xffedf2ec,0xfff7eeec,0xfff6f3e9)[n%4].toInt())
        val c=Canvas(bmp)
        c.translate(80f,0f)
        MochiArtist().paint(c,480f,414f,listOf(Pose.Rice,Pose.Read,Pose.Pearls,Pose.OldPhoto,Pose.Nap,Pose.Water)[n],1.2f)
        file.outputStream().use {bmp.compress(Bitmap.CompressFormat.PNG,100,it)};bmp.recycle()
        ref
    }
    val days=refs.mapIndexed{i,ref->
        val e=DiaryEntry("demo$i",day.plusDays(i.toLong()).toEpochDay(),0,"","星空",photos=listOf(ref))
        DayPhoto(ref,CalendarRecord.Diary(e,ZoneId.systemDefault()),null,LocalTime.NOON)
    }
    val month=YearMonth.from(day)
    runBlocking {stripPrint(app,photos,days.take(4),month,StripFriend.Snap,true,true,duet)}.save("strip")
    show{BoothSession(days,photos,month,person){}}
    await("拍贴预览");shot("duo")
    tap("挤一挤");tap("换成 6 格");await("换成 4 格")
    tap("格间动作");tap("2–3");tap("分耳机");shot("gaps");await("恢复自动搭配");tap("完成")
    tap("换成 4 格");tap("完整显示");await("铺满画面")
    val entry=DiaryEntry("demo",day.toEpochDay(),0,"","海边散步。小猫在屋顶。",photos=listOf(refs[1]))
    runBlocking {
        val old=photos.original(refs[0]).photoKey()
        val new=photos.original(refs[1]).photoKey()
        val draft=JSONObject().put("photos",org.json.JSONArray(listOf("cropped"))).putCropLinks(mapOf("cropped" to old))
        val swaps=photos.cropKeys(listOf(refs[0]),listOf("cropped"),listOf(refs[1]),draft.cropLinks())
        check(swaps==mapOf(old to new))
        val back=Keepsake("back","postcard","照片背面","风筝飞起来了",listOf("diary/demo"),sourcePhotoKey=old)
        db.keepsakes().save(back)
        db.keepsakes().save(back.copy(id="other",recordKeys=listOf("thought/demo")))
        db.keepsakes().save(back.copy(id="fav",kind="favorite"))
        db.moveCropLinks("diary/demo",swaps)
        check(db.keepsakes().postcards(old).single().id=="other")
        check(db.keepsakes().bookmarksFor(new).single().id=="fav")
        val index=RecordSearchIndex(listOf(entry),emptyList(),emptyList(),emptyList())
        val result=index.searchIncludingBacks("海边 风筝",SearchFilters(),photos,null,db.keepsakes().snapshot())
        check(result.single().backId=="back" && result.single().previewRef==refs[1])
        check(index.searchIncludingBacks("风筝",SearchFilters(),photos,RecordKind.Thought,listOf(back)).isEmpty())
        val first=entry.copy(photos=listOf(refs[0]))
        val last=entry.copy(photos=listOf(refs[2]))
        val second=mapOf(new to photos.original(refs[2]).photoKey())
        db.diaries().save(first)
        db.rememberPrior(first,entry,swaps)
        db.diaries().save(entry)
        db.rememberPrior(entry,last,second)
        db.moveCropLinks("diary/demo",second)
        db.diaries().save(last)
        db.replaceFromHistory(photos,last,db.versions().list(entry.id).last().savedAt)
        check(db.keepsakes().find("back")?.sourcePhotoKey==old)
        check(db.keepsakes().find("fav")?.sourcePhotoKey==old)
        db.replaceFromHistory(photos,first,db.versions().list(entry.id).first().savedAt)
        check(db.keepsakes().find("fav")?.sourcePhotoKey==second[new])
        check(db.keepsakes().find("other")?.sourcePhotoKey==old)
        val jan1=day.plusYears(1).withDayOfYear(1)
        check(db.postDiary(entry.id,jan1.toEpochDay(),day))
        check(!db.postDiary(entry.id,jan1.toEpochDay(),day))
        val letter=db.keepsakes().lettersOn(jan1.toEpochDay()).single()
        check(!letter.canOpen(jan1.minusDays(1)) && letter.canOpen(jan1))
        val pool=listOf(DeskQuote("a",entry.id,"海边"),DeskQuote("b",entry.id,"小猫"))
        check(pool[1].position(entry)?.offset==5)
        check(pool.quoteOn(jan1,db.diaries())!=pool.quoteOn(jan1.plusDays(1),db.diaries()))
        db.diaries().save(last.copy(markdown="海边"))
        check(pool.quoteOn(jan1,db.diaries())?.line=="海边")
        db.diaries().save(last.copy(deletedAt=1))
        check(pool.quoteOn(jan1,db.diaries())==null)
        check(runCatching{db.postDiary(entry.id,jan1.toEpochDay(),day)}.isFailure)
    }
    fun cup(n:Int,name:String,shop:String)=Thought("cup$n",day.minusDays(n.toLong()).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli(),
        ZoneId.systemDefault().id,"",true,FoodDetails(FoodKind.Drink,shop,name))
    val cups=listOf(cup(0,"燕麦拿铁","瑞幸"),cup(8,"燕麦拿铁","瑞幸"),cup(7,"珍珠奶茶","一点点"),
        cup(6,"柠檬水","喜茶"),cup(1,"冰美式","瑞幸").copy(deletedAt=1L),cup(-1,"热拿铁","瑞幸"))
    check(drinkPool(cups,day,null,false).size==3)
    check(drinkPool(cups,day,null,true).single().id=="cup7")
    check(drinkPool(cups,day,DrinkType.Coffee,true).isEmpty())
    show{DrinkDrawSheet(cups,day,{},{})}
    tap("奶茶");await("珍珠奶茶");android.os.SystemClock.sleep(800);shot("cup")
    check(sentenceAt(entry.markdown,5)=="小猫在屋顶。")
    show{QuotePicker(entry,"小猫在屋顶。"){}}
    await("收藏");android.os.SystemClock.sleep(800);shot("quote")
    show{ SendDiaryLetter(entry){} }
    tap("明年元旦");await("寄出日记");android.os.SystemClock.sleep(800);shot("letter")
    val options=listOf(DraftSummary("demo-draft",day,RecordKind.Diary,"在海边散步",1),
        DraftSummary("moment/demo",day,RecordKind.Food,"巷口咖啡",2))
    var chosen:DraftSummary?=null
    show { DiaryCalendar(emptyMap(),photos,day.toEpochDay(),{},{},true,{},draftDays=setOf(day),
        dayDrafts=options,resumeDraft={chosen=it}) }
    tap("2 份草稿");tap("巷口咖啡");check(chosen==options.last())
    show { DiaryCalendar(emptyMap(),photos,day.toEpochDay(),{},{},true,{},draftDays=setOf(day),
        dayDrafts=options.take(1),resumeDraft={chosen=it}) }
    tap("在海边散步");check(chosen==options.first())
    val prose=("雨停了，我们一路走到了海边。海鸥在空中盘旋，远处有一只很小的帆船。\n").repeat(45)
    runBlocking {
        val card=CardContent(prose,refs.take(3),"8月12日",null,emptyList(),true,listOf(ChatLine(false,prose),ChatLine(true,"好啊")),"小夏")
        val pages=app.cardPages(card)
        check(pages.size>2 && pages.joinToString(""){it.text}==prose)
        check(pages.flatMap{it.photos}==refs.take(3))
        check(pages.flatMap{it.chat}.joinToString(""){it.text}==prose+"好啊")
        check(pages.drop(1).all{it.date==null})
        val share=app.sharePages(pages,List(pages.size){i->listOf(androidx.compose.ui.geometry.Rect(100f+i*20,120f,116f+i*20,160f))})
        val target=share.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!
        check(target.action==Intent.ACTION_SEND_MULTIPLE)
        val clip=target.clipData!!
        check(clip.itemCount==pages.size)
        val parts=pages.indices.map {i->File(app.cacheDir,"story-cards/"+clip.getItemAt(i).uri.lastPathSegment)}
        files.addAll(parts)
        parts.forEachIndexed {i,f->
            check(f.name.endsWith((i+1).toString().padStart(3,'0')+".png"))
            val bmp=BitmapFactory.decodeFile(f.path)
            check(bmp.getPixel(108+20*i,138)==0xff41454c.toInt());bmp.recycle()
        }
    }
    val record=RevisitRecord(PersonRecord("diary/demo","日记",day,0L,prose),emptyList(),emptyList())
    show {CardComposer(record,"深圳",emptyList()){}}
    fun swipe() {
        val box=Rect().also{await("卡片预览").getBoundsInScreen(it)}
        val start=SystemClock.uptimeMillis()
        for(i in 0..12) {
            val action=when(i){0->MotionEvent.ACTION_DOWN;12->MotionEvent.ACTION_UP;else->MotionEvent.ACTION_MOVE}
            val event=MotionEvent.obtain(start,SystemClock.uptimeMillis(),action,box.left+box.width()*(.8f-i*.05f),box.exactCenterY(),0)
            event.source=android.view.InputDevice.SOURCE_TOUCHSCREEN
            sendPointerSync(event);event.recycle();SystemClock.sleep(25)
        }
        SystemClock.sleep(500)
    }
    val n=runBlocking {app.cardPages(CardContent(prose,emptyList(),day.format(fullDateFormat),null,emptyList(),true,emptyList(),null)).size}
    tap("预览卡片");await("下一页");shot("pages")
    swipe();await("2 / $n");tap("上一页");await("1 / $n")
    tap("遮挡");swipe();await("1 / $n")
    tap("下一页");await("2 / $n");tap("上一页");await("1 / $n")
    tap("撤销遮挡")
    tap("返回");await("预览卡片")
}
