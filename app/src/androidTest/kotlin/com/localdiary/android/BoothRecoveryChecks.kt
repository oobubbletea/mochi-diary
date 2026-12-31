package com.localdiary.android

import android.app.Instrumentation
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo as Node
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.room.Room
import com.localdiary.android.data.DiaryDatabase
import com.localdiary.android.data.DiaryEntry
import com.localdiary.android.data.Keepsake
import com.localdiary.android.data.LocalPhotos
import com.localdiary.android.data.Person
import com.localdiary.android.data.Thought
import java.io.File
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.UUID
import kotlinx.coroutines.runBlocking

// Use the full dialog hierarchy, but never dispatch a document or share intent.
internal fun Instrumentation.verifyBoothRecovery(links:Boolean=false) {
    check(targetContext.packageName.endsWith(".daycheck"))
    val dir=File(targetContext.cacheDir,"recover-"+UUID.randomUUID())
    val photos=LocalPhotos(object:ContextWrapper(targetContext) {
        override fun getFilesDir()=dir
        override fun getSharedPreferences(name:String,mode:Int)=super.getSharedPreferences(dir.name,mode)
    })
    val screen=startActivitySync(Intent(targetContext,HealthDataNoticeActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as HealthDataNoticeActivity
    fun find(node:Node?,label:String):Node? {
        if(node==null)return null
        if(node.isVisibleToUser && (node.text?.toString()==label || node.contentDescription?.toString()==label))return node
        for(i in 0 until node.childCount)find(node.getChild(i),label)?.let{return it}
        return null
    }
    fun await(label:String):Node {
        val deadline=SystemClock.uptimeMillis()+25_000
        while(SystemClock.uptimeMillis()<deadline) {
            uiAutomation.clearCache()
            val root=uiAutomation.rootInActiveWindow?.takeIf { it.packageName?.toString()==targetContext.packageName }
            find(root,label)?.let{return it}
            SystemClock.sleep(120)
        }
        error("Missing $label")
    }
    fun button(label:String):Node {
        var n=await(label)
        while(!n.isClickable && n.isEnabled)n=n.parent ?: error("No button $label")
        return n
    }
    fun tap(label:String) {
        check(button(label).performAction(Node.ACTION_CLICK)){"Failed to tap $label"}
        SystemClock.sleep(480)
    }
    fun datesHidden() {
        var n=await("显示日期")
        while(!n.isCheckable)n=checkNotNull(n.parent)
        check(!n.isChecked)
    }
    fun noOutput(){
        check(!button("保存图片").isEnabled && !button("分享图片").isEnabled)
        check(find(uiAutomation.rootInActiveWindow,"拍贴预览")==null)
    }
    val copies=mutableListOf<File>()
    var fixtureDb:DiaryDatabase?=null
    try {
        val folder=File(dir,"photos").apply{check(mkdirs())}
        val pictures=List(6){i->
            val ref=UUID.randomUUID().toString()
            val image=Bitmap.createBitmap(260,170,Bitmap.Config.ARGB_8888)
            try {
                image.eraseColor(StripFriend.entries[i].paper)
                val art=checkNotNull(targetContext.getDrawable(StripPose.entries[i].res))
                art.setBounds(44,8,216,162)
                art.draw(Canvas(image))
                File(folder,ref).outputStream().use {check(image.compress(Bitmap.CompressFormat.PNG,100,it))}
            } finally {image.recycle()}
            val time=LocalDate.of(2027,1,i+1).atTime(10,0).atZone(ZoneOffset.UTC)
            val row=CalendarRecord.Moment(Thought("fixture-$i",time.toInstant().toEpochMilli(),"UTC","",photos=listOf(ref)))
            DayPhoto(ref,row,time,row.time)
        }
        val long=StripFrames.initial(pictures).switchSize(pictures)
        val remaining=pictures.filterIndexed{i,_->i!=1 && i!=5}
        val slots=long.slots(remaining)
        check(slots.map{it?.ref}==pictures.mapIndexed{i,p->p.ref.takeUnless{i==1 || i==5}})
        val actions=listOf("RAIN","MUSIC","FLOWER","SCARF","BOOK")
        check(retainedGapChoices(actions,slots)==listOf("","FLOWER","SCARF"))
        val kept=long.keep(slots.filterNotNull())
        check(kept.refs==remaining.map{it.ref})
        check(kept.switchSize(pictures).refs.take(4)==kept.refs)
        val first=pictures.first()
        val other=first.copy(source=CalendarRecord.Moment(Thought("different",0L,"UTC","",photos=listOf(first.ref))))
        val changed=listOf(other)+pictures.drop(1)
        check(long.slots(changed).first()==null)
        check(long.replace(0,other.ref,other.source.sourceKey).slots(changed).first()==other)
        // A restore can replace a file with the same size and contents.
        val before=runBlocking { photos.stripFiles(pictures) }
        val file=photos.original(first.ref)
        val copy=file.copyTo(File(dir,"copy"))
        check(copy.renameTo(file))
        check(before!=runBlocking { photos.stripFiles(pictures) })
        var available by mutableStateOf<List<DayPhoto>?>(pictures.take(4))
        var pair by mutableStateOf(false)
        val friend=Person("friend","小夏")
        if(links) {
            val db=Room.inMemoryDatabaseBuilder(targetContext,DiaryDatabase::class.java).build()
            fixtureDb=db
            val app=targetContext.applicationContext as DiaryApplication
            val day=LocalDate.of(2027,1,12)
            val entries=pictures.take(4).mapIndexed { i,photo->
                val target=app.photos.original(photo.ref)
                target.parentFile!!.mkdirs()
                copies+=photos.original(photo.ref).copyTo(target)
                var layout=DiaryPhotoLayout(listOf("今天和小夏散步。",""),listOf(photo.ref))
                if(i==3)layout=layout.withVoice(photo.ref,UUID.randomUUID().toString())
                DiaryEntry("day$i",photo.source.day.toEpochDay(),checkNotNull(photo.stamp).toInstant().toEpochMilli(),
                    "",layout.body,layout.offsets,photos=layout.photos)
            }
            val linked=personRecords(entries,emptyList())
            val matches=PersonMatches(linked,emptyList())
            val rows=revisitRecords(entries,emptyList())
            val keys=entries.map{"diary/"+it.id}
            var partner by mutableStateOf(friend.copy(meetings=keys))
            var topic by mutableStateOf(Keepsake("walks","topic","一路散步",recordKeys=keys))
            var inTopic by mutableStateOf(false)
            runBlocking {
                for(row in entries)db.diaries().save(row)
                db.personal().save(partner)
                db.keepsakes().save(topic)
            }
            runOnMainSync {
                screen.setContent { WarmTheme {
                    CompositionLocalProvider(LocalAnnualDatabase provides db) {
                        Column(Modifier.fillMaxSize().safeDrawingPadding()){
                            if(inTopic)TopicDetail(topic,rows,false,{_,_->},{},{},{})
                            else {
                                val days=remember(partner){sharedDays(partner,linked,entries,emptyList(),day)}
                                Together(partner,matches,days,day,{},{}){}
                            }
                        }
                    }
                } }
            }
            tap("照片")
            await("照片有录音")
            tap("双人拍贴")
            await("拍贴预览")
            tap("显示日期")
            await("拍贴预览")
            // The same image stays in the friend's album as a mention but
            // must leave a strip as soon as it is no longer a meeting.
            val fewer=partner.copy(meetings=keys-keys[1])
            runBlocking { db.personal().save(fewer) }
            runOnMainSync { partner=fewer }
            await("第 2 格空位")
            datesHidden()
            noOutput()
            if(uiAutomation.rootInActiveWindow?.packageName?.toString()==targetContext.packageName){
                val picture=checkNotNull(uiAutomation.takeScreenshot())
                try{
                    File(targetContext.cacheDir,"strip-empty.png").outputStream().use {
                        check(picture.compress(Bitmap.CompressFormat.PNG,100,it))
                    }
                } finally {picture.recycle()}
            }
            tap("移除空位")
            await("拍贴预览")
            datesHidden()
            tap("返回")
            await("照片有录音")
            runOnMainSync { inTopic=true }
            tap("专题选项")
            tap("专题拍贴")
            await("拍贴预览")
            tap("显示日期")
            await("拍贴预览")
            val changedTopic=topic.copy(recordKeys=keys-keys[2])
            runBlocking { db.keepsakes().save(changedTopic) }
            runOnMainSync { topic=changedTopic }
            await("第 3 格空位")
            datesHidden()
            noOutput()
            runBlocking { db.keepsakes().save(topic.copy(recordKeys=keys)) }
            runOnMainSync { topic=topic.copy(recordKeys=keys) }
            await("拍贴预览")
            datesHidden()
            check(button("保存图片").isEnabled)
            return
        }
        runOnMainSync {
            screen.setContent { WarmTheme {
                if(pair)BoothSession(available,photos,person=friend){}
                else BoothSession(available,photos,topicId="walks"){}
            } }
        }
        await("拍贴预览")
        tap("显示日期")
        await("拍贴预览")
        datesHidden()
        runOnMainSync { available=pictures.take(4)-pictures[1] }
        await("第 2 格空位")
        noOutput()
        check(find(uiAutomation.rootInActiveWindow,"第 2 张")==null)
        check(find(uiAutomation.rootInActiveWindow,"补第 2 格")==null)
        tap("移除空位")
        await("拍贴预览")
        datesHidden()
        check(find(uiAutomation.rootInActiveWindow,"第 4 张")==null)
        runOnMainSync { available=pictures }
        tap("换成 4 格")
        await("第 4 张")
        await("拍贴预览")
        runOnMainSync { available=changed }
        await("第 1 格空位")
        noOutput()
        tap("补第 1 格")
        check(!button("照片 3").isEnabled)
        tap("照片 1")
        await("拍贴预览")
        datesHidden()
        runOnMainSync { available=pictures;pair=true }
        await("双人拍贴")
        tap("换成 6 格")
        await("拍贴预览")
        runOnMainSync { available=remaining }
        await("第 2 格空位")
        noOutput()
        check(!button("格间动作").isEnabled)
        tap("移除空位")
        await("拍贴预览")
        check(button("格间动作").isEnabled)
        check(button("保存图片").isEnabled)
    } finally {
        runOnMainSync {screen.finish()}
        fixtureDb?.close()
        copies.forEach {it.delete()}
        targetContext.deleteSharedPreferences(dir.name)
        dir.deleteRecursively()
    }
}
