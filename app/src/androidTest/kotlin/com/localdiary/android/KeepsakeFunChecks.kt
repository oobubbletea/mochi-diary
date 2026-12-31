package com.localdiary.android

import android.app.Instrumentation
import android.content.Intent
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo as Node
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import android.content.ContextWrapper
import android.graphics.*
import com.localdiary.android.data.*
import kotlinx.coroutines.runBlocking
import java.io.*
import java.time.*
import java.util.UUID

internal fun Instrumentation.verifyNewFeatures() = runBlocking {
    val app = targetContext.applicationContext as DiaryApplication
    val root = File(app.cacheDir,"new-features-"+UUID.randomUUID()).apply { mkdirs() }
    val ctx = object : ContextWrapper(app) {
        override fun getFilesDir() = root
        override fun getSharedPreferences(name: String, mode: Int) = app.getSharedPreferences(root.name + name, mode)
    }
    val files = LocalPhotos(ctx)
    fun Bitmap.preview(name:String) {
        File(app.cacheDir,"fun-$name.png").outputStream().use { compress(Bitmap.CompressFormat.PNG,100,it) }
        recycle()
    }
    try {
        val day=LocalDate.of(2027,1,8)
        val now=day.atTime(2,8).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val d=DiaryEntry("d",day.toEpochDay(),now,"","在桥边遇到小鱼。",weather="rain+melt")
        val n=Thought("n",now,ZoneId.systemDefault().id,"看见了猫。")
        val milk=FoodDetails(FoodKind.Drink,"喜茶","珍珠奶茶")
        val f=n.copy(id="f",isFood=true,foodDetails=milk)
        val p=Person("p","夏夏",aliases=listOf("小鱼"),meetings=listOf("diary/d2","diary/d3"),
            avatar=AvatarLook(AvatarTint.SAGE,AvatarFace.SMILING,decorations=setOf(AvatarTrim.FLOWER)).encode())
        val diaries=List(10){d.copy(id="d$it")}
        val notes=List(10){n.copy(id="n$it")}
        val meals=List(5){f.copy(id="f$it")}
        val score=medalCounts(diaries,notes,meals,listOf(p),36)
        check(score.keys==Medal.entries.toSet())
        check(score[Medal.Night]==10 && score[Medal.Chatty]==10)
        check(score[Medal.Tea]==1 && score[Medal.Return]==5) {score.toString()}
        check(score[Medal.Mix]==1 && score[Medal.Heat]==1 && score[Medal.Shower]==1)
        check(medalCounts(emptyList(),emptyList(),emptyList(),emptyList(),0).values.all{it==0})
        val month=monthPage(YearMonth.from(day),diaries+d.copy(epochDay=day.minusMonths(1).toEpochDay()),notes,meals,listOf(p.copy(meetings=emptyList())),4)
        check(month.days==setOf(8) && month.top=="夏夏" && month.mentions==10 && month.latest=="02:08") { month.toString() }
        val chapter=DiaryPhotoLayout(listOf(""),emptyList()).writeConversation(0,0,0,UUID.randomUUID().toString(),
            listOf(ChatLine(false,"下楼看猫吗"),ChatLine(true,"等我两分钟")),"小鱼")
        val stories=diaries.mapIndexed { i,entry -> entry.copy(epochDay=day.plusDays(i.toLong()).toEpochDay(),
            markdown=if(i in 7..9)chapter.body else entry.markdown) }
        val linked=groupPersonRecords(listOf(p),personRecords(stories,notes+meals)).getValue(p.id).linked
        val days=sharedDays(p,linked,stories,notes+meals,day.plusMonths(1))
        check(days.talks.size==3)
        val quote=DiaryPhotoLayout(listOf(""),emptyList()).insertMoment(0,0,"02:08","海边\n看见了猫。",emptyList(),UUID.randomUUID(),sourceId=n.id)
        val combined=medalCounts(stories+d.copy(markdown=quote.body),notes,meals,listOf(p),0)
        check(combined[Medal.Quote]==1 && combined[Medal.Dialog]==3 && combined[Medal.Reunion]==2)
        val friends=app.friendPrint(p,days,linked,linked,AvatarLook(),true,false,false,emptyList())
        val poster=app.printMonth(month.copy(days=setOf(1,2,3,4,7,10,11,14,16,20,25,26,27,28,29,30),
            counts=listOf(10,17,12),teas=5,coffee=4,rain=4,hot=2),true)
        val prints=Bitmap.createBitmap(900,650,Bitmap.Config.ARGB_8888)
        Canvas(prints).apply {
            drawBitmap(poster,null,Rect(0,0,450,650),Paint(Paint.FILTER_BITMAP_FLAG))
            drawBitmap(friends,null,Rect(450,0,900,friends.height*450/friends.width),Paint(Paint.FILTER_BITMAP_FLAG))
        }
        prints.preview("prints"); poster.recycle(); friends.recycle()
        val sheet=Bitmap.createBitmap(960,1560,Bitmap.Config.ARGB_8888)
        val c=Canvas(sheet)
        c.drawColor(0xfffafbfc.toInt())
        val pen=Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize=26f;textAlign=Paint.Align.CENTER;color=0xff383e42.toInt();typeface=app.resources.getFont(R.font.oppo_sans_4) }
        for(m in Medal.entries) {
            c.save()
            c.translate(13f+(m.ordinal%4)*240,6f+(m.ordinal/4)*260)
            drawMedal(c,214f,m,MochiArtist(),1.55f)
            c.drawText(m.title,107f,242f,pen)
            c.restore()
        }
        sheet.preview("medals")
        val src=Bitmap.createBitmap(80,80,Bitmap.Config.ARGB_8888)
        src.eraseColor(Color.WHITE)
        val result=coveredCopy(src,listOf(androidx.compose.ui.geometry.Rect(8.1f,10f,35.2f,32f)))
        check(src.getPixel(8,10)==Color.WHITE && result.getPixel(8,10)==0xff41454c.toInt() && result.getPixel(36,10)==Color.WHITE)
        fun bytes(b:Bitmap)=ByteArrayOutputStream().also {b.compress(Bitmap.CompressFormat.PNG,100,it)}.toByteArray()
        val data=bytes(src)
        val ref=files.importOriginal(data.inputStream())
        val other=files.importOriginal(bytes(result).inputStream())
        val draft=files.restoreDraftPhoto(UUID.randomUUID().toString(),data.size.toLong()){data.inputStream()}
        check(duplicatePhotos(files,listOf(ref),listOf(other,draft,other))==setOf(1,2))
        val drafts=DiaryDrafts(files)
        fun save()=drafts.write("new",day.toEpochDay(),"",listOf(draft),emptyList(),null)
        save()
        drafts.holdForUndo("new",listOf(draft))
        drafts.clear("new")
        check(files.readableFile(draft).isFile)
        save()
        drafts.holdForUndo("new",emptyList())
        check(files.readableFile(draft).isFile)
        drafts.clear("new")
        check(!runCatching{files.readableFile(draft).isFile}.getOrDefault(false))
        result.recycle();src.recycle()
        val screen=startActivitySync(Intent(targetContext,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        try {
            fun find(n:Node?,label:String):Node? {
                if(n==null)return null
                if(n.text?.toString()==label || n.contentDescription?.toString()==label)return n
                for(i in 0 until n.childCount)find(n.getChild(i),label)?.let{return it}
                return null
            }
            fun waitFor(label:String,click:Boolean=false){
                repeat(60) {
                    uiAutomation.clearCache()
                    var n=find(uiAutomation.rootInActiveWindow,label)
                    if(!click && n!=null)return
                    while(n!=null && !n.isClickable)n=n.parent
                    if(click && n!=null && n.performAction(Node.ACTION_CLICK))return
                    SystemClock.sleep(120)
                }
                error("Missing "+label)
            }
            fun shot(name:String) {
                SystemClock.sleep(700)
                val full=checkNotNull(uiAutomation.takeScreenshot())
                Bitmap.createScaledBitmap(full,390,390*full.height/full.width,true).preview(name)
                full.recycle()
            }
            runOnMainSync {screen.setContent { WarmTheme {
                CompositionLocalProvider(LocalMedals provides MedalBook(Medal.entries.take(6).toSet())) { MedalShelf {} }
            } } }
            waitFor("第一颗字")
            shot("shelf")
            waitFor("奶茶研究员",true)
            waitFor(Medal.Tea.clue)
            runOnMainSync {screen.setContent { WarmTheme { Wardrobe {} } } }
            waitFor("枕头海盐",true)
            waitFor("手机壳豆沙",true)
            waitFor(AvatarTrim.CHERRIES.label,true)
            waitFor("小猫",true)
            shot("outfit")
            runOnMainSync {screen.setContent { WarmTheme { MonthPrints(2027,diaries,notes,meals) {} } } }
            waitFor("月报预览")
            shot("month")
            runOnMainSync {screen.setContent { WarmTheme { FriendshipAlbum(p,days,linked,linked){} } } }
            waitFor("双人纪念册预览")
            waitFor("显示名字",true)
            waitFor("双人纪念册预览")
            shot("album")
        } finally {runOnMainSync {screen.finish()}}
    } finally {
        for(key in listOf("diary-drafts","draft-attachment-sources","attachment-images"))
            app.deleteSharedPreferences(root.name+key)
        root.deleteRecursively()
    }
}
