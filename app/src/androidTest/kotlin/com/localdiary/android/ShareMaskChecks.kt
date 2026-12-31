package com.localdiary.android

import android.app.Instrumentation
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Rect as Bounds
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo as Node
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.roundToInt
import kotlinx.coroutines.runBlocking

// Exercise actual pointer input and the recipient's PNG. No chooser is launched.
@Suppress("DEPRECATION")
internal fun Instrumentation.verifyShareMask() {
    val dir=File(targetContext.cacheDir,"story-cards/mask-"+UUID.randomUUID()).apply{check(mkdirs())}
    val context=object:ContextWrapper(targetContext){
        override fun getFilesDir()=dir
        override fun getCacheDir()=dir
    }
    val app=Instrumentation.newApplication(DiaryApplication::class.java,context) as DiaryApplication
    fun chat(line:String):MatchResult {
        val block=DiaryPhotoLayout(listOf(""),emptyList()).writeConversation(0,0,0,
            UUID.randomUUID().toString(),listOf(ChatLine(false,line)))
        return checkNotNull(conversationPattern.matchEntire(block.body))
    }
    val sharedChat=chat("周末见")
    val privateChat=chat("不公开的另一段话")
    val selected=sharedChat.groupValues[1]
    check(listOf(privateChat,sharedChat).selectedCardChat(selected)===sharedChat)
    check(listOf(privateChat).selectedCardChat(selected)==null)
    check(listOf(privateChat,sharedChat).selectedCardChat(null)==null)
    val card=CardContent("清晨的河畔",emptyList(),null,null,emptyList(),true,emptyList(),null)
    val switched=card.copy(stamp=CardStamp(CardDesign.DiaryHappy))
    check(listOf(card).sameMaskLayout(listOf(switched)))
    for(changed in listOf(card.copy(text="换了摘录"),card.copy(portrait=true),card.copy(photos=listOf("new")),
            card.copy(chat=listOf(ChatLine(false,"你好"))))) {
        check(!listOf(card).sameMaskLayout(listOf(changed)))
    }
    val preview=runBlocking{app.cardBitmap(card)}
    val screen=startActivitySync(Intent(targetContext,HealthDataNoticeActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as HealthDataNoticeActivity
    val masks=mutableStateListOf<Rect>()
    val frame=Bounds()
    val request=AtomicInteger(-1)
    fun find(root:Node?,label:String):Node? {
        if(root==null)return null
        if(root.text?.toString()==label || root.contentDescription?.toString()==label)return root
        for(i in 0 until root.childCount)find(root.getChild(i),label)?.let{return it}
        return null
    }
    fun await(label:String):Node {
        repeat(80){
            uiAutomation.clearCache()
            find(uiAutomation.rootInActiveWindow,label)?.let{return it}
            SystemClock.sleep(80)
        }
        error("Missing $label")
    }
    fun tap(label:String) {
        var node=await(label)
        while(!node.isClickable)node=checkNotNull(node.parent)
        check(node.performAction(Node.ACTION_CLICK))
        SystemClock.sleep(300)
        waitForIdleSync()
    }
    try {
        runOnMainSync {
            screen.setContent{
                BoxWithConstraints(Modifier.fillMaxSize().systemBarsPadding(),contentAlignment=Alignment.Center){
                    val density=minOf(constraints.maxWidth/512f,constraints.maxHeight/176f)
                    CompositionLocalProvider(LocalDensity provides Density(density,1.5f)){
                        WarmTheme {
                            Box(Modifier.size(512.dp,176.dp).background(CardPaper).onGloballyPositioned {
                                val position=it.positionOnScreen()
                                val x=position.x.roundToInt()
                                val y=position.y.roundToInt()
                                frame.set(x,y,x+it.size.width,y+it.size.height)
                            }){
                                MaskPreview(preview,masks,0,2,needsReview=true,enabled=true,
                                    onDrawing={},turn={request.set(it)})
                            }
                        }
                    }
                }
            }
        }
        tap("遮挡")
        val box=Bounds().also{await("卡片预览").getBoundsInScreen(it)}
        check(box.height()>frame.height()/2 && box.width()>frame.width()/2)
        val start=SystemClock.uptimeMillis()
        fun touch(action:Int,x:Float,y:Float){
            val event=MotionEvent.obtain(start,SystemClock.uptimeMillis(),action,
                box.left+box.width()*x,box.top+box.height()*y,0)
            event.source=InputDevice.SOURCE_TOUCHSCREEN
            try{check(uiAutomation.injectInputEvent(event,true))}finally{event.recycle()}
            SystemClock.sleep(70)
        }
        // Large gaps before the first move and after the last move expose
        // implementations that drop the initial or final section of a stroke.
        touch(MotionEvent.ACTION_DOWN,.15f,.20f)
        touch(MotionEvent.ACTION_MOVE,.36f,.41f)
        touch(MotionEvent.ACTION_MOVE,.55f,.65f)
        touch(MotionEvent.ACTION_UP,.74f,.83f)
        waitForIdleSync()
        val area=masks.single()
        check(area.left<=preview.width*.16f && area.top<=preview.height*.21f){area}
        check(area.right>=preview.width*.73f && area.bottom>=preview.height*.82f){area}
        val screenshot=checkNotNull(uiAutomation.takeScreenshot())
        val cropped=Bitmap.createBitmap(screenshot,frame.left,frame.top,frame.width(),frame.height())
        try {
            File(targetContext.cacheDir,"share-mask-short.png").outputStream().use {
                check(cropped.compress(Bitmap.CompressFormat.PNG,100,it))
            }
        } finally {
            if(cropped!==screenshot)cropped.recycle()
            screenshot.recycle()
        }
        val chooser=runBlocking{app.sharePages(listOf(switched),listOf(masks.toList()))}
        val send=checkNotNull(chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT))
        val uri=checkNotNull(send.clipData).getItemAt(0).uri
        val png=checkNotNull(app.contentResolver.openInputStream(uri)).use { checkNotNull(BitmapFactory.decodeStream(it)) }
        try {
            check(png.width==preview.width && png.height==preview.height)
            fun covered(x:Float,y:Float)=png.getPixel((png.width*x).toInt(),(png.height*y).toInt())==0xff41454c.toInt()
            check(covered(.16f,.21f) && covered(.73f,.82f) && !covered(.1f,.2f))
        } finally {png.recycle()}
        tap("撤销遮挡")
        check(masks.isEmpty())
        tap("下一页")
        check(request.get()==1)
    } finally {
        runOnMainSync{screen.finish()}
        waitForIdleSync()
        preview.recycle()
        dir.deleteRecursively()
    }
}
