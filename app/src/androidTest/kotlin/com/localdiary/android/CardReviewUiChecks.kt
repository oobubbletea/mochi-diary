package com.localdiary.android

import android.app.Instrumentation
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo as Node
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalContext
import com.localdiary.android.data.DiaryEntry
import java.io.File
import java.util.UUID

// A real composer with an in-memory source. Intercept chooser intents locally.
@Suppress("DEPRECATION")
internal fun Instrumentation.verifyCardReviewUi(wordSelection:Boolean=false,pageChoice:Boolean=false){
    val id=UUID.randomUUID().toString()
    val intro="公开片段"
    val original=if(pageChoice) {
        val first=(1..30).joinToString("\n") { "第${it}次散步，绕过桥头的榕树。" }
        first+"\n傍晚，我又走了那条小路。\n\n"+
            "桥边卖花的阿姨要收摊了。\n她把最后两枝洋桔梗塞给我，\n说，带回家，明天就开了。\n\n"+
            "走到楼下时，我才发现，\n有一朵已经在路上开了。"
    } else intro+"\n"+("窗外的小雨停了，沿着河堤慢慢往家走。\n").repeat(120)
    fun record(name:String,message:String,body:String=original):RevisitRecord {
        val layout=DiaryPhotoLayout(listOf(body),emptyList()).writeConversation(0,body.length,body.length,id,
            listOf(ChatLine(false,message)),name)
        val diary=DiaryEntry("example",20000,0,"",layout.body)
        return revisitRecords(listOf(diary),emptyList()).single()
    }
    val river="和小舟去河边看落日。小舟拍下了橘色的云，我拍到了她的背影。"
    val data=mutableStateOf(if(wordSelection) {
        val layout=DiaryPhotoLayout(listOf(river),emptyList()).writeConversation(0,river.length,river.length,id,
            listOf(ChatLine(false,"我到桥上啦，你在哪儿？"),ChatLine(true,"小舟，往后看！"),
                ChatLine(false,"拍到我了？下次换我拍你。")),"小舟")
        revisitRecords(listOf(DiaryEntry("river",20785,0,"",layout.body)),emptyList()).single()
    } else record("小舟","周末一起去书店"))
    val closed=mutableStateOf(false)
    val visible=mutableStateOf(true)
    val screen=startActivitySync(Intent(targetContext,HealthDataNoticeActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as HealthDataNoticeActivity
    val shared=java.util.concurrent.LinkedBlockingQueue<Intent>()
    val intercepted=object:ContextWrapper(screen){
        override fun startActivity(intent:Intent){
            check(intent.action==Intent.ACTION_CHOOSER)
            shared.add(checkNotNull(intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)))
        }
    }
    fun find(n:Node?,match:(Node)->Boolean):Node?{
        if(n==null)return null
        if(n.isVisibleToUser && match(n))return n
        for(i in 0 until n.childCount)find(n.getChild(i),match)?.let{return it}
        return null
    }
    fun waitFor(label:String,match:(Node)->Boolean):Node{
        val until=SystemClock.uptimeMillis()+35_000
        do {
            uiAutomation.clearCache()
            find(uiAutomation.rootInActiveWindow?.takeIf{it.packageName?.toString()==targetContext.packageName},match)?.let{return it}
            SystemClock.sleep(100)
        }while(SystemClock.uptimeMillis()<until)
        error("Missing "+label)
    }
    fun label(text:String)=waitFor(text){it.text?.toString()==text || it.contentDescription?.toString()==text}
    fun tap(text:String){
        var n=label(text)
        while(!n.isClickable)n=n.parent ?: error("Not clickable "+text)
        check(n.performAction(Node.ACTION_CLICK))
        SystemClock.sleep(360)
    }
    // A real tap catches a selection toolbar covering the excerpt action.
    fun tapSelection(text:String){
        val bounds=android.graphics.Rect().also{label(text).getBoundsInScreen(it)}
        val down=SystemClock.uptimeMillis()
        for(action in listOf(MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP)){
            val event=MotionEvent.obtain(down,SystemClock.uptimeMillis(),action,bounds.exactCenterX(),bounds.exactCenterY(),0)
            event.source=InputDevice.SOURCE_TOUCHSCREEN
            try {sendPointerSync(event)} finally {event.recycle()}
            SystemClock.sleep(70)
        }
    }
    fun capture(name:String){
        check(uiAutomation.rootInActiveWindow?.packageName?.toString()==targetContext.packageName)
        val image=checkNotNull(uiAutomation.takeScreenshot())
        try {
            File(targetContext.cacheDir,name).outputStream().use {check(image.compress(Bitmap.CompressFormat.PNG,100,it))}
        } finally {image.recycle()}
    }
    fun drawMask(){
        tap("遮挡")
        val box=android.graphics.Rect().also{label("卡片预览").getBoundsInScreen(it)}
        val start=SystemClock.uptimeMillis()
        for((action,fraction) in listOf(MotionEvent.ACTION_DOWN to .2f, MotionEvent.ACTION_MOVE to .4f,
            MotionEvent.ACTION_MOVE to .6f,MotionEvent.ACTION_UP to .8f)){
            val event=MotionEvent.obtain(start,SystemClock.uptimeMillis(),action,
                box.left+box.width()*fraction,box.top+box.height()*fraction,0)
            event.source=InputDevice.SOURCE_TOUCHSCREEN
            try {sendPointerSync(event)} finally {event.recycle()}
            SystemClock.sleep(90)
        }
    }
    try {
        runOnMainSync{screen.setContent{WarmTheme{
            val holder=androidx.compose.runtime.saveable.rememberSaveableStateHolder()
            if(closed.value) androidx.compose.material3.Text("卡片已关闭")
            else if(!visible.value) androidx.compose.material3.Text("暂离卡片")
            else holder.SaveableStateProvider("share"){
                CompositionLocalProvider(LocalContext provides intercepted){
                    CardComposer(data.value,null,emptyList()){ closed.value=true }
                }
            }
        }}}
        // All 120 paragraphs are editable without pushing the chat off screen.
        label("小舟")
        if(pageChoice){
            fun sent(count:Int){
                val payload=checkNotNull(shared.poll(20,java.util.concurrent.TimeUnit.SECONDS))
                check(payload.action==if(count==1)Intent.ACTION_SEND else Intent.ACTION_SEND_MULTIPLE)
                check(payload.clipData?.itemCount==count)
                check(!payload.hasExtra(Intent.EXTRA_TEXT))
                waitForIdleSync()
            }
            tap("预览卡片")
            label("卡片预览")
            tap("下一页")
            val count=waitFor("第 2 页"){it.text?.startsWith("2 / ")==true}.text.toString().substringAfter(" / ").toInt()
            tap("保存到相册")
            label("只保存第 2 页")
            label("保存全部 $count 页")
            check(uiAutomation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK))
            SystemClock.sleep(380)
            tap("分享")
            label("只分享第 2 页")
            label("分享全部 $count 页")
            SystemClock.sleep(650)
            capture("card-scope.png")
            tap("只分享第 2 页")
            sent(1)
            label("2 / $count")
            tap("上一页")
            label("1 / $count")
            tap("分享")
            label("只分享第 1 页")
            tap("分享全部 $count 页")
            sent(count)
            tap("返回")
            val field=waitFor("原文"){it.isEditable && it.text?.startsWith("第1次散步")==true}
            check(field.performAction(Node.ACTION_SET_TEXT,Bundle().apply{
                putCharSequence(Node.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,"明天就开了。")
            }))
            waitFor("单页摘录"){it.isEditable && it.text?.toString()=="明天就开了。"}
            tap("预览卡片")
            label("卡片预览")
            tap("分享")
            sent(1)
            // A new layout invalidates a previous mask. A new source while
            // confirming must cancel that choice without sending any page.
            drawMask()
            tap("返回")
            tap("恢复原文")
            waitFor("恢复多页"){it.isEditable && it.text?.startsWith("第1次散步")==true}
            tap("预览卡片")
            label("原遮挡已失效，请重新检查要分享的页面")
            tap("下一页")
            label("2 / $count")
            tap("分享")
            tap("分享全部 $count 页")
            label("确认分享全部")
            tap("返回检查")
            tap("分享")
            tap("只分享第 2 页")
            label("确认分享第 2 页")
            runOnMainSync{data.value=record("小舟","周末一起去书店","这段原文有改动。")}
            label("保留摘录")
            waitForIdleSync()
            check(shared.isEmpty())
            return
        }
        if(wordSelection){
            val field=waitFor("散步摘录"){it.isEditable && it.text?.startsWith(river)==true}
            check(field.performAction(Node.ACTION_SET_SELECTION,Bundle().apply{
                putInt(Node.ACTION_ARGUMENT_SELECTION_START_INT,1)
                putInt(Node.ACTION_ARGUMENT_SELECTION_END_INT,3)
            }))
            label("遮住同词")
            SystemClock.sleep(600)
            tapSelection("遮住同词")
            val terms=waitFor("已选称呼"){it.isEditable && it.text?.toString()=="小舟"}
            check(terms.performAction(Node.ACTION_SET_TEXT,Bundle().apply{
                putCharSequence(Node.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,"小舟、桥上")
            }))
            waitFor("手填字词"){it.isEditable && it.text?.toString()=="小舟、桥上"}
            tap("小舟")
            label("对方称呼")
            runOnMainSync{visible.value=false}
            label("暂离卡片")
            runOnMainSync{visible.value=true}
            waitFor("保留遮字"){it.isEditable && it.text?.toString()=="小舟、桥上"}
            label("对方称呼")
            waitForIdleSync()
            SystemClock.sleep(950)
            capture("card-words-input.png")
            tap("预览卡片")
            label("卡片预览")
            SystemClock.sleep(650)
            capture("card-words-preview.png")
            tap("返回")
            waitFor("原文没改"){it.isEditable && it.text?.startsWith(river)==true}
            val returned=waitFor("回到遮字输入"){it.isEditable && it.text?.toString()=="小舟、桥上"}
            check(returned.performAction(Node.ACTION_SET_TEXT,Bundle().apply{
                putCharSequence(Node.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,"")
            }))
            waitFor("已清空"){it.isEditable && it.text.isNullOrEmpty()}
            tap("预览卡片")
            label("卡片预览")
            tap("返回")
            check(data.value.diary?.markdown?.startsWith(river)==true)
            return
        }
        val field=waitFor("摘录"){it.isEditable && it.text?.startsWith(intro)==true}
        capture("card-review-editor.png")
        check(field.performAction(Node.ACTION_SET_SELECTION,Bundle().apply{
            putInt(Node.ACTION_ARGUMENT_SELECTION_START_INT,0)
            putInt(Node.ACTION_ARGUMENT_SELECTION_END_INT,intro.length)
        }))
        tapSelection("只留选中")
        waitFor("short excerpt"){it.isEditable && it.text?.toString()==intro}
        tap("小舟")
        tap("预览卡片")
        label("卡片预览")
        runOnMainSync{data.value=record("阿禾","新消息")}
        label("制作卡片")
        label("阿禾")
        label("对话有变化，请重新选择")
        waitFor("kept excerpt"){it.isEditable && it.text?.toString()==intro}
        tap("预览卡片")
        label("卡片预览")
        runOnMainSync{data.value=record("阿禾","新消息","改过的原文")}
        label("保留摘录")
        check(find(uiAutomation.rootInActiveWindow){it.text?.toString()=="卡片内容已变化，请重新预览"}==null)
        capture("card-review-updated.png")
        tap("保留摘录")
        waitFor("confirmed excerpt"){it.isEditable && it.text?.toString()==intro}
        tap("预览卡片")
        label("卡片预览")
        drawMask()
        fun masked() {
            val bounds=android.graphics.Rect().also{label("卡片预览").getBoundsInScreen(it)}
            waitForIdleSync()
            SystemClock.sleep(350)
            val image=checkNotNull(uiAutomation.takeScreenshot())
            try { check(image.getPixel(bounds.centerX(),bounds.centerY())==0xff41454c.toInt()) }
            finally {image.recycle()}
        }
        masked()
        runOnMainSync{visible.value=false}
        label("暂离卡片")
        runOnMainSync{visible.value=true}
        masked()
        tap("撤销遮挡")
        tap("返回")
        val handwritten="写给路上的朋友。"
        val restored=waitFor("preview back"){it.isEditable && it.text?.toString()==intro}
        check(restored.performAction(Node.ACTION_SET_TEXT,Bundle().apply{
            putCharSequence(Node.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,handwritten)
        }))
        waitFor("handwritten"){it.isEditable && it.text?.toString()==handwritten}
        tap("返回")
        tap("继续编辑")
        waitFor("cancelled exit"){it.isEditable && it.text?.toString()==handwritten}
        tap("恢复原文")
        waitFor("reset"){it.isEditable && it.text?.toString()==data.value.cardExcerpt()}
        tap("返回")
        label("卡片已关闭")
    } finally {runOnMainSync{screen.finish()}}
}
