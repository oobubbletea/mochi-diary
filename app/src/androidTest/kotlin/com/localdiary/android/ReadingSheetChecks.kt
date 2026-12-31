package com.localdiary.android

import android.app.Instrumentation
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Bundle
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo as Node
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.localdiary.android.data.*
import java.io.File
import kotlinx.coroutines.runBlocking
import java.util.concurrent.atomic.AtomicReference

internal fun Instrumentation.verifyReadingSheets(
    scenario:String, show:(@Composable ()->Unit)->Unit, tap:(String)->Unit,
    await:(String)->Node, shot:(String,String?)->Unit
) {
    val app=targetContext.applicationContext as DiaryApplication
    check(app.packageName.endsWith(".daycheck"))
    val opened=AtomicReference<String>()
    val shortcuts=RecordShortcuts({}, {opened.set(it)}, {}, {}, lazy{emptyList()}, lazy{emptyMap()})
    fun scrollFrom(label:String) {
        var node=await(label)
        while(node.actionList.none { it.id==Node.ACTION_SCROLL_FORWARD }) node=node.parent?:error("No scroll on $label")
        check(node.performAction(Node.ACTION_SCROLL_FORWARD))
        SystemClock.sleep(850)
    }
    if(scenario=="shortOptions") {
        val title="2025年12月30日的照片"
        var approved=false
        show {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                CompositionLocalProvider(LocalDensity provides Density(constraints.maxWidth/280f,2f)) {
                    Box(Modifier.width(280.dp).height(370.dp).background(CardPaper)) {
                        JournalSheetBody(title,{}, { ConfirmAction("保存封面"){approved=true} },true,true) {
                            QuietText("照片")
                        }
                    }
                }
            }
        }
        fun box(label:String)=Rect().also(await(label)::getBoundsInScreen)
        val heading=box(title)
        check(!heading.isEmpty && heading.top>=box("保存封面").bottom && heading.top>=box("取消").bottom)
        check(heading.bottom<=box("照片").top)
        tap("保存封面")
        check(approved)
        val area=Rect()
        fun captureOptions(tag:String) {
            waitForIdleSync()
            SystemClock.sleep(350)
            check(uiAutomation.rootInActiveWindow?.packageName?.toString()==app.packageName)
            val full=checkNotNull(uiAutomation.takeScreenshot())
            val viewport=Bitmap.createBitmap(full,area.left,area.top,area.width(),area.height())
            try {
                File(app.cacheDir,"options-$tag.png").outputStream().use { check(viewport.compress(Bitmap.CompressFormat.PNG,100,it)) }
            } finally {
                if(viewport!==full)viewport.recycle()
                full.recycle()
            }
        }
        show {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                CompositionLocalProvider(LocalDensity provides Density(constraints.maxWidth/520f,1.45f)) {
                    Box(Modifier.width(520.dp).height(320.dp).background(CardPaper).onGloballyPositioned {
                        val b=it.boundsInWindow()
                        area.set(b.left.toInt(),b.top.toInt(),b.right.toInt(),b.bottom.toInt())
                    }) {
                        JournalSheetBody("新日记的日期",{}, {},true,true) {
                            JournalOptionList { CutoffChoices(4){opened.set(it.toString())} }
                        }
                    }
                }
            }
        }
        await("新日记的日期")
        captureOptions("first")
        val initial=box("新日记的日期")
        scrollFrom("零点起算当天")
        if(box("凌晨 8 点前算昨天").isEmpty) scrollFrom("凌晨 6 点前算昨天")
        check(!box("凌晨 8 点前算昨天").isEmpty)
        captureOptions("last")
        val after=box("新日记的日期")
        // Text bounds can tighten after the font loads. The origin must not scroll with the rows.
        check(!after.isEmpty && after.top==initial.top && after.centerX()==initial.centerX()) {
            "Sheet heading changed from $initial to $after"
        }
        tap("凌晨 8 点前算昨天")
        check(opened.get()=="8")
        return
    }
    val db=androidx.room.Room.inMemoryDatabaseBuilder(app,DiaryDatabase::class.java).build()
    val names=listOf("阿禾","小夏","栗子","小澈","阿梨","周遥","小满","可可","乐乐","小鱼","团团","一一","南风")
    val faces=listOf(AvatarFace.SMILING,AvatarFace.SHY,AvatarFace.SLEEPY,AvatarFace.CURIOUS,AvatarFace.WINK)
    val trims=listOf(AvatarTrim.CAT,AvatarTrim.FLOWERS,AvatarTrim.CAP,AvatarTrim.PHONE,AvatarTrim.HEADPHONES,
        AvatarTrim.NOVEL,AvatarTrim.LEAF,AvatarTrim.EARBUDS,AvatarTrim.GUITAR,AvatarTrim.DOG,AvatarTrim.BOW)
    val profiles=names.mapIndexed { index,name ->
        val trim=trims[index%trims.size]
        val base=AvatarLook(AvatarTint.entries[index],faces[index%faces.size])
        val look=if(trim.slot==null) base.copy(trim=trim) else base.toggleDecoration(trim)
        Person("reader-$index",if(index==0)"林禾" else name,if(index==0)listOf("小叶") else emptyList(),avatar=look.encode())
    }
    val roster=profiles.mapIndexed { index,profile->ChatMember(profile.id,names[index]) }
    fun display(count:Int) {
        val lines=listOf(ChatLine(false,"周六还去看海吗？",roster.first()),ChatLine(true,"去呀，我带相机。"))
        val chat=DiaryPiece.Conversation(0,0,0,"weekend",lines,"周末散步小队","微信",roster.take(count)+ChatMember("guest:f","临时昵称"))
        show {
            CompositionLocalProvider(LocalAnnualDatabase provides db,LocalReadingKey provides "diary/outing",
                LocalShortcuts provides shortcuts) {
                Column(Modifier.fillMaxSize().padding(18.dp)) {
                    DiaryConversation(chat)
                }
            }
        }
        tap(chat.partnerName)
    }
    try {
        runBlocking {
            for(person in profiles)db.personal().save(person)
            db.personal().save(Person("unrelated","阿禾"))
        }
        if(scenario=="chatReturn") {
            val group="周末散步小队"
            val dialogue=listOf(
                "明天去哪里？","不如去看海。","还是老地方吗？","想换个地方走走。",
                "我看了下天气。","好像会出太阳！","可以去灯塔那边。","那边有长椅吗？",
                "有一排呢。","我想带本书。","那我带张野餐垫。","可以带上飞盘。",
                "从哪个出口出去呀？","地铁的 B 口。","咱们几点见？","下午四点刚刚好。",
                "记得带相机哦。","这次一起拍张合照！","我把三脚架带上。","好呀，明天见。"
            )
            val lines=dialogue.mapIndexed { i,s -> if(i%3==1)ChatLine(true,s) else ChatLine(false,s,roster[i%5]) }
            val start="和大家约好了，明天一起去海边。"
            val body=DiaryPhotoLayout(listOf(start),emptyList()).writeConversation(0,start.length,start.length,
                java.util.UUID.randomUUID().toString(),lines,group,"微信",roster.take(5)).body
            val today=java.time.LocalDate.now()
            val row=DiaryEntry("chat-return",today.toEpochDay(),System.currentTimeMillis(),"",body,placeName="灯塔公园")
            runBlocking { db.diaries().save(row) }
            show { CompositionLocalProvider(LocalAnnualDatabase provides db) { DiaryApp(db,app.photos,app.maps) } }
            tap("灯塔公园")
            await(group)
            fun visible(label:String):Rect? {
                fun find(node:Node?):Rect? {
                    if(node==null)return null
                    if(node.text?.toString()==label && node.isVisibleToUser)
                        return Rect().also { node.getBoundsInScreen(it) }.takeUnless { it.isEmpty }
                    for(i in 0 until node.childCount) find(node.getChild(i))?.let{return it}
                    return null
                }
                uiAutomation.clearCache()
                return find(uiAutomation.rootInActiveWindow)
            }
            // A partially clipped final bubble is already in the accessibility tree.
            // Stop at the inner list's end without scrolling the diary behind it.
            for(i in 1..10) {
                val chat=await("日记中的聊天记录")
                if(chat.actionList.none { it.id==Node.ACTION_SCROLL_FORWARD })break
                if(!chat.performAction(Node.ACTION_SCROLL_FORWARD))break
                SystemClock.sleep(850)
            }
            val before=checkNotNull(visible(dialogue.last()))
            tap(group);tap("阿禾");await("编辑人物")
            sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
            await(group)
            SystemClock.sleep(700)
            check(visible("对话人物")==null)
            val after=visible(dialogue.last())
            check(after!=null && kotlin.math.abs(before.top-after.top)<=4) {
                "Conversation position lost after opening profile: $before -> $after"
            }
            shot("chat-return",dialogue.last())
            return
        }
        display(2)
        await("对话人物");await("林禾")
        shot("chat-pair","小夏")
        tap("小夏")
        check(opened.getAndSet(null)=="reader-1")
        display(1)
        check(opened.getAndSet(null)=="reader-0")
        display(roster.size)
        await("对话人物");await("群昵称、姓名或别名")
        shot("chat-people","林禾")
        scrollFrom("林禾")
        fun type(value:String) {
            fun editable(n:Node?):Node? {
                if(n==null) return null
                if(n.isEditable) return n
                for(i in 0 until n.childCount) editable(n.getChild(i))?.let{return it}
                return null
            }
            uiAutomation.clearCache()
            val field=checkNotNull(editable(uiAutomation.rootInActiveWindow))
            check(field.performAction(Node.ACTION_SET_TEXT,Bundle().apply {
                putCharSequence(Node.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,value)
            }))
            SystemClock.sleep(450)
        }
        type("临时昵称");await("这段对话里没找到这个人")
        type("南风");await("南风")
        type("阿禾");await("林禾")
        type("林禾");await("阿禾")
        type("小叶");await("林禾")
        tap("阿禾")
        check(opened.get()=="reader-0")
    } finally {
        show {}
        db.close()
    }
}
