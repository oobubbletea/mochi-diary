package com.localdiary.android

import android.app.Instrumentation
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.ContentValues
import android.provider.MediaStore
import android.app.Activity
import android.graphics.Bitmap
import android.os.SystemClock
import android.graphics.Rect
import android.view.InputDevice
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inputmethod.InputMethodManager
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.ui.Modifier
import androidx.room.Room
import com.localdiary.android.data.DiaryDatabase
import com.localdiary.android.data.DiaryEntry
import com.localdiary.android.data.LocalPhotos
import com.localdiary.android.data.Thought
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking

internal fun Instrumentation.verifyMomentEditor(photos: LocalPhotos, refs: List<String>, key: String, captureComposer: Boolean) {
    val activity = startActivitySync(Intent(targetContext,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
    val app = activity.application as DiaryApplication
    val records = Room.inMemoryDatabaseBuilder(app,DiaryDatabase::class.java).build()
    val saved = CompletableFuture<DiaryPhotoLayout>()
    val savedChat = CompletableFuture<DiaryPhotoLayout>()
    val date = LocalDate.of(2026,11,12)
    val zone = ZoneId.of("Asia/Shanghai")
    val stamp = date.atTime(14,32).atZone(zone).toInstant().toEpochMilli()
    val first = Thought("first",stamp,zone.id,"四张照片的碎碎念",photos=refs,mood="relaxed")
    val other = first.copy(id="other",text="当天另一条",photos=emptyList())
    fun currentRoot(): AccessibilityNodeInfo? {
        if (android.os.Build.VERSION.SDK_INT >= 33) uiAutomation.clearCache()
        return uiAutomation.rootInActiveWindow
    }
    fun find(node: AccessibilityNodeInfo?, label: String): AccessibilityNodeInfo? {
        if (node == null) return null
        if (node.isVisibleToUser && (node.text?.toString() == label || node.contentDescription?.toString() == label)) return node
        for (i in 0 until node.childCount) find(node.getChild(i),label)?.let { return it }
        return null
    }
    fun awaitNode(label: String): AccessibilityNodeInfo {
        val timeout = SystemClock.uptimeMillis()+6500
        do {
            find(currentRoot(),label)?.let { return it }
            SystemClock.sleep(150)
        } while (SystemClock.uptimeMillis()<timeout)
        error("Missing UI element: "+label)
    }
    fun action(label: String, event: Int, args: android.os.Bundle? = null) {
        val timeout = SystemClock.uptimeMillis()+6500
        do {
            var node = find(currentRoot(),label)
            while (node != null) {
                if (node.actionList.any { it.id == event } && node.performAction(event,args)) return
                node = node.parent
            }
            SystemClock.sleep(120)
        } while (SystemClock.uptimeMillis()<timeout)
        error("Unavailable UI action: "+label)
    }
    try {
        runOnMainSync { activity.setContent {
            WarmTheme { Column(Modifier.systemBarsPadding()) {
                RecordEditor(key,true,"正文",emptyList(),date,photos,false,onBack={},moments=listOf(first,other),
                    onSave={ text,photos,_,_,_,_,_,offsets -> saved.complete(DiaryPhotoLayout.from(text,photos,offsets)) },onDelete=null)
            } }
        } }
        awaitNode("对话")
        action("碎碎念",AccessibilityNodeInfo.ACTION_CLICK)
        awaitNode(other.text)
        action("插入 14:32 的碎碎念",AccessibilityNodeInfo.ACTION_CLICK)
        awaitNode("14:32 · 碎碎念")
        awaitNode("放松")
        runOnMainSync {
            val keyboard = activity.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            keyboard.hideSoftInputFromWindow(activity.window.decorView.windowToken,0)
        }
        waitForIdleSync()
        SystemClock.sleep(350)
        action("碎碎念引用选项", AccessibilityNodeInfo.ACTION_CLICK)
        awaitNode("移除这条引用")
        sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
        val secondPhoto = Rect().also { awaitNode("引用照片 2，共 4 张").getBoundsInScreen(it) }
        val firstPhoto = Rect().also { awaitNode("引用照片 1，共 4 张").getBoundsInScreen(it) }
        val down = SystemClock.uptimeMillis()
        fun touch(which: Int,x: Float) {
            val event = MotionEvent.obtain(down,SystemClock.uptimeMillis(),which,x,secondPhoto.exactCenterY(),0)
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            try { check(uiAutomation.injectInputEvent(event,true)) } finally { event.recycle() }
        }
        val startX = secondPhoto.right - 4f
        val endX = firstPhoto.left + 4f
        touch(MotionEvent.ACTION_DOWN,startX)
        for (step in 1..10) {
            SystemClock.sleep(20)
            touch(MotionEvent.ACTION_MOVE,startX+(endX-startX)*step/10)
        }
        touch(MotionEvent.ACTION_UP,endX)
        awaitNode("引用照片 4，共 4 张")
        action("引用照片 4，共 4 张", AccessibilityNodeInfo.ACTION_CLICK)
        awaitNode("4 / 4")
        val imageBounds = Rect().also { awaitNode("照片").getBoundsInScreen(it) }
        fun doubleTap() {
            repeat(2) {
                val start = SystemClock.uptimeMillis()
                for (eventType in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                    val event = MotionEvent.obtain(start, SystemClock.uptimeMillis(), eventType,
                        imageBounds.exactCenterX(), imageBounds.exactCenterY(), 0)
                    event.source = InputDevice.SOURCE_TOUCHSCREEN
                    try { check(uiAutomation.injectInputEvent(event, true)) } finally { event.recycle() }
                    SystemClock.sleep(25)
                }
                SystemClock.sleep(40)
            }
        }
        doubleTap()
        SystemClock.sleep(350)
        check(awaitNode("照片").stateDescription == "缩放 250%")
        doubleTap()
        SystemClock.sleep(350)
        check(awaitNode("照片").stateDescription == "缩放 100%")
        val swipe = uiAutomation.executeShellCommand("input swipe " + imageBounds.width()/5 + " " + imageBounds.centerY() +
            " " + imageBounds.width()*4/5 + " " + imageBounds.centerY() + " 300")
        android.os.ParcelFileDescriptor.AutoCloseInputStream(swipe).use { it.readBytes() }
        awaitNode("3 / 4")
        action("关闭", AccessibilityNodeInfo.ACTION_CLICK)
        val draft = checkNotNull(app.drafts.read(key))
        val layout = DiaryPhotoLayout.from(draft.getString("body"),draft.strings("photos"),draft.photoOffsets())
        val group = layout.pieces().filterIsInstance<DiaryPiece.Moment>().single()
        check(group.text == first.text && other.text !in layout.body && group.refs.size == 4 && group.mood == "relaxed")
        check(group.refs.none { it in refs } && refs.all { photos.original(it).exists() })
        action("保存日记",AccessibilityNodeInfo.ACTION_CLICK)
        val content = saved.get(5,TimeUnit.SECONDS)
        val persisted = runBlocking {
            photos.save(content.photos, emptyList()) { copied ->
                records.diaries().save(DiaryEntry(key,date.toEpochDay(),stamp,"",content.body,photos=copied,photoOffsets=content.offsets))
            }
            checkNotNull(records.diaries().find(key))
        }
        runOnMainSync {
            app.drafts.clear(key)
            activity.setContent { WarmTheme { Column(Modifier.systemBarsPadding()) {
                RecordEditor(key+"-reopen",true,persisted.markdown,persisted.photos,date,photos,false,onBack={},
                    existing=persisted,onSave={ text,refs,_,_,_,_,_,offsets ->
                        savedChat.complete(DiaryPhotoLayout.from(text,refs,offsets))
                    },onDelete=null)
            } } }
        }
        waitForIdleSync()
        awaitNode("放松")
        awaitNode("14:32 · 碎碎念")
        action("对话",AccessibilityNodeInfo.ACTION_CLICK)
        action("手动输入", AccessibilityNodeInfo.ACTION_CLICK)
        awaitNode("消息文字")
        check(find(currentRoot(), "截图") == null)
        action("关闭对话", AccessibilityNodeInfo.ACTION_CLICK)
        action("对话", AccessibilityNodeInfo.ACTION_CLICK)
        val imageRequest = IntentFilter(Intent.ACTION_GET_CONTENT).apply {
            addDataType("image/*"); addCategory(Intent.CATEGORY_OPENABLE)
        }
        val cancelled = addMonitor(imageRequest, Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null), true)
        try {
            action("识别聊天截图", AccessibilityNodeInfo.ACTION_CLICK)
            waitForIdleSync()
            check(cancelled.hits == 1)
            awaitNode("手动输入")
        } finally { removeMonitor(cancelled) }
        val resolver = activity.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME,key+".png")
            put(MediaStore.Images.Media.MIME_TYPE,"image/png")
        }
        val uri = checkNotNull(resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,values))
        try {
            val bitmap = syntheticChatScreenshot()
            try { resolver.openOutputStream(uri)!!.use { check(bitmap.compress(Bitmap.CompressFormat.PNG,100,it)) } }
            finally { bitmap.recycle() }
            val monitor=addMonitor(imageRequest,Instrumentation.ActivityResult(Activity.RESULT_OK,Intent().setData(uri)),true)
            try { action("识别聊天截图",AccessibilityNodeInfo.ACTION_CLICK)
                awaitNode("对方：公园见面")
            } finally { removeMonitor(monitor) }
            val nameArgs = android.os.Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "小夏")
            }
            action("对方的称呼", AccessibilityNodeInfo.ACTION_SET_TEXT, nameArgs)
            val sceneArgs = android.os.Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "微信 · 午休")
            }
            action("对话场景", AccessibilityNodeInfo.ACTION_SET_TEXT, sceneArgs)
            action("我：天气很好",AccessibilityNodeInfo.ACTION_CLICK)
            action("改为对方",AccessibilityNodeInfo.ACTION_CLICK)
            action("收起",AccessibilityNodeInfo.ACTION_CLICK)
            action("对方：天气很好",AccessibilityNodeInfo.ACTION_CLICK)
            action("删除这句",AccessibilityNodeInfo.ACTION_CLICK)
            action("我",AccessibilityNodeInfo.ACTION_CLICK)
            val args = android.os.Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,"我到啦")
            }
            action("消息文字",AccessibilityNodeInfo.ACTION_CLICK)
            action("消息文字",AccessibilityNodeInfo.ACTION_SET_TEXT,args)
            if (captureComposer) {
                awaitNode("我到啦")
                runOnMainSync {
                    val ime = activity.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
                    ime.hideSoftInputFromWindow(activity.window.decorView.windowToken,0)
                }
                waitForIdleSync()
                SystemClock.sleep(400)
                val shot = checkNotNull(uiAutomation.takeScreenshot())
                try {
                    java.io.File(targetContext.cacheDir,"composer-preview.png").outputStream().use {
                        check(shot.compress(Bitmap.CompressFormat.PNG,100,it))
                    }
                } finally { shot.recycle() }
            }
            action("关闭对话", AccessibilityNodeInfo.ACTION_CLICK)
            val savedDraft = checkNotNull(app.drafts.conversation(key+"-reopen", "new-chat"))
            check(savedDraft.input == "我到啦" && savedDraft.mine && savedDraft.name == "小夏" && savedDraft.scene == "微信 · 午休")
            action("对话", AccessibilityNodeInfo.ACTION_CLICK)
            awaitNode("我到啦")
            awaitNode("对方：公园见面")
            action("记下",AccessibilityNodeInfo.ACTION_CLICK)
            awaitNode("我：我到啦")
            action("插入日记",AccessibilityNodeInfo.ACTION_CLICK)
            action("保存日记",AccessibilityNodeInfo.ACTION_CLICK)
            val content=savedChat.get(5,TimeUnit.SECONDS)
            val entry=runBlocking {
                records.diaries().save(persisted.copy(markdown=content.body,photos=content.photos,photoOffsets=content.offsets))
                checkNotNull(records.diaries().find(key))
            }
            val chat=DiaryPhotoLayout.from(entry.markdown,entry.photos,entry.photoOffsets)
                .pieces().filterIsInstance<DiaryPiece.Conversation>().single()
            check(chat.partnerName == "小夏" && chat.scene == "微信 · 午休")
            check(chat.messages==listOf(ChatLine(false,"公园见面"),ChatLine(true,"我刚到车站马上过来"),ChatLine(true,"我到啦")))
            runOnMainSync {
                activity.setContent { WarmTheme { Column(Modifier.systemBarsPadding()) {
                    RecordEditor(key+"-chat",true,entry.markdown,entry.photos,date,photos,false,onBack={},
                        existing=entry,onSave={ _,_,_,_,_,_,_,_ -> },onDelete=null)
                } } }
            }
            waitForIdleSync()
            action("我：我到啦",AccessibilityNodeInfo.ACTION_CLICK)
            awaitNode("消息文字")
            awaitNode("小夏")
            awaitNode("微信 · 午休")
            action("关闭对话", AccessibilityNodeInfo.ACTION_CLICK)

            val messages = chat.messages + (1..18).map { ChatLine(it % 2 == 0, "散步随记 $it") }
            val longChat = DiaryPhotoLayout.from("出门前\n回来后", emptyList(), emptyList())
                .writeConversation(0, 4, 4, chat.id, messages, chat.partnerName)
            runOnMainSync {
                activity.setContent { WarmTheme { Column(Modifier.systemBarsPadding()) {
                    RecordEditor(key+"-scroll", true, longChat.body, emptyList(), date, photos, false,
                        onBack = {}, onSave = { _,_,_,_,_,_,_,_ -> }, onDelete = null)
                } } }
            }
            fun scrollUntil(list: String, target: String, forward: Boolean) {
                repeat(messages.size) {
                    if (find(currentRoot(), target) != null) return
                    val bounds = Rect().also { awaitNode(list).getBoundsInScreen(it) }
                    val delta = bounds.height() * (if (forward) .34f else -.34f)
                    val x = bounds.centerX()
                    val start = (bounds.exactCenterY() + delta).toInt()
                    val end = (bounds.exactCenterY() - delta).toInt()
                    val swipe = uiAutomation.executeShellCommand("input touchscreen swipe $x $start $x $end 280")
                    android.os.ParcelFileDescriptor.AutoCloseInputStream(swipe).use { it.readBytes() }
                    SystemClock.sleep(350)
                }
                val node = awaitNode(list)
                val bounds = Rect().also(node::getBoundsInScreen)
                val visible = (0 until node.childCount).map { node.getChild(it)?.contentDescription }
                error("未能滚动到 $target，区域 $bounds，当前消息 $visible")
            }
            awaitNode("对方：散步随记 1")
            scrollUntil("日记中的聊天记录", "我：散步随记 18", forward = true)
            action("我：散步随记 18", AccessibilityNodeInfo.ACTION_CLICK)
            val header = Rect().also { awaitNode("对方的称呼").getBoundsInScreen(it) }
            val composer = Rect().also { awaitNode("消息文字").getBoundsInScreen(it) }
            scrollUntil("聊天记录", "我：散步随记 18", forward = true)
            scrollUntil("聊天记录", "对方：公园见面", forward = false)
            check(header == Rect().also { awaitNode("对方的称呼").getBoundsInScreen(it) })
            check(composer == Rect().also { awaitNode("消息文字").getBoundsInScreen(it) })
            if (captureComposer) {
                val shot = checkNotNull(uiAutomation.takeScreenshot())
                try {
                    java.io.File(targetContext.cacheDir, "floating-chat-preview.png").outputStream().use {
                        check(shot.compress(Bitmap.CompressFormat.PNG, 100, it))
                    }
                } finally { shot.recycle() }
            }
            action("关闭对话", AccessibilityNodeInfo.ACTION_CLICK)
            awaitNode("我：散步随记 18")
            val picked = CompletableFuture<Pair<String, Boolean>>()
            val cafe = "燕麦拿铁"
            runOnMainSync {
                activity.setContent { WarmTheme { Column(Modifier.systemBarsPadding()) {
                    RecordSearch(listOf(persisted.copy(markdown = "日记里的燕麦拿铁")),
                        listOf(first.copy(text = "路上的燕麦拿铁")),
                        listOf(other.copy(isFood = true, text = "", foodDetails =
                            com.localdiary.android.data.FoodDetails(shopName = "咖啡店", drinkName = cafe))),
                        RecordKind.Diary, {}) { id, diary, _ -> picked.complete(id to diary) }
                } } }
            }
            action("全部", AccessibilityNodeInfo.ACTION_CLICK)
            awaitNode("日记里的燕麦拿铁")
            awaitNode("路上的燕麦拿铁")
            action("咖啡店 · 燕麦拿铁", AccessibilityNodeInfo.ACTION_CLICK)
            check(picked.get(5, TimeUnit.SECONDS) == (other.id to false))
        } finally { resolver.delete(uri,null,null) }
    } finally {
        runOnMainSync { activity.finish() }
        waitForIdleSync()
        app.drafts.clear(key)
        app.drafts.clear(key+"-reopen")
        app.drafts.clear(key+"-chat")
        app.drafts.clear(key+"-scroll")
        records.close()
    }
}

