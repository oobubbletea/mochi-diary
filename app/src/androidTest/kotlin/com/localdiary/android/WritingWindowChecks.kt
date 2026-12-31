package com.localdiary.android

import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.activity.compose.setContent
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.LocalDate
import java.util.UUID
import kotlin.math.roundToInt

// Vary the room left above the keyboard, including while an inserted image
// and its undo action are visible. No rotation or font settings are changed.
internal fun Instrumentation.verifyWritingWindow() {
    val app = targetContext.applicationContext as DiaryApplication
    check(app.packageName.endsWith(".daycheck"))
    val key = "new-diary/" + UUID.randomUUID()
    val day = LocalDate.of(2026, 7, 16)
    val before = (1..35).joinToString("\n") { "第 ${it} 次路过花店。" }
    val tail = "从这里接着写。"
    val after = (1..28).joinToString("\n") { "相机里的第 ${it} 张照片。" }
    val refs = mutableListOf<String>()
    val screen = startActivitySync(Intent(app, MainActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
    data class Size(val w:Int, val h:Int, val scale:Float)
    var viewport by mutableStateOf(Size(320, 490, 1.6f))
    var measured: Size? = null
    var density = 0f
    var leftInWindow = 0f
    var topInWindow = 0f
    val frame = android.graphics.Rect()
    fun root(view:View): RootForTest? {
        if(view is RootForTest) return view
        if(view is ViewGroup) for(i in 0 until view.childCount) root(view.getChildAt(i))?.let { return it }
        return null
    }
    fun List<SemanticsNode>.control(label:String) = firstOrNull {
        !it.boundsInWindow.isEmpty && label in it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
    }
    fun List<SemanticsNode>.field(text:String) = firstOrNull {
        it.config.getOrNull(SemanticsProperties.EditableText)?.text==text &&
            it.config.getOrNull(SemanticsProperties.Focused)==true
    }
    var detail = ""
    // Check the original Android view's pixel bounds independently of the
    // virtual density and layout used for editor geometry below.
    fun insideWindow():Boolean {
        val decor=screen.window.decorView
        val insets=ViewCompat.getRootWindowInsets(decor) ?: return false
        val edges=insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
        val pos=IntArray(2)
        decor.getLocationOnScreen(pos)
        val safe=android.graphics.Rect(pos[0]+edges.left,pos[1]+edges.top,
            pos[0]+decor.width-edges.right,pos[1]+decor.height-edges.bottom)
        // The IME can move the window without triggering a new composition.
        // Sample the decor offset in the same frame as the physical insets.
        frame.offsetTo(pos[0]+leftInWindow.roundToInt(),pos[1]+topInWindow.roundToInt())
        val fits= !frame.isEmpty && safe.contains(frame)
        if(!fits)detail="frame=$frame viewport=$safe decor=${pos.toList()} insets=$edges"
        return fits
    }
    fun await(label:String, ready:List<SemanticsNode>.()->Boolean) {
        val end=SystemClock.uptimeMillis()+20_000
        while(SystemClock.uptimeMillis()<end) {
            var done=false
            var failure:Throwable?=null
            runOnMainSync {
                failure=runCatching {
                    val nodes=root(screen.window.decorView)?.semanticsOwner?.getAllSemanticsNodes(true) ?: return@runCatching
                    done=measured==viewport && insideWindow() && nodes.ready()
                }.exceptionOrNull()
            }
            failure?.let { throw it }
            if(done)return
            SystemClock.sleep(100)
        }
        error("未等到 $label，窗口 $viewport，$detail")
    }
    fun tap(label:String) {
        var bounds=Rect.Zero
        var stableSince=0L
        await(label) {
            val next=control(label)?.boundsInWindow ?: return@await false
            if(next!=bounds) {
                bounds=next
                stableSince=SystemClock.uptimeMillis()
            }
            detail="等待 $label 位置稳定 $bounds"
            bounds.width>=density*32 && bounds.height>=density*32 && screen.hasWindowFocus() &&
                SystemClock.uptimeMillis()-stableSince>=250
        }
        val down=SystemClock.uptimeMillis()
        for(action in listOf(MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP)) {
            val e=MotionEvent.obtain(down,SystemClock.uptimeMillis(),action,bounds.center.x,bounds.center.y,0)
            try { runOnMainSync { screen.window.decorView.dispatchTouchEvent(e) } } finally { e.recycle() }
            SystemClock.sleep(55)
        }
    }
    fun pullDown() {
        // Start on the left inset, away from the paragraph's selection handles.
        val down=SystemClock.uptimeMillis()
        for (i in 0..10) {
            val action=when (i) {
                0 -> MotionEvent.ACTION_DOWN
                10 -> MotionEvent.ACTION_UP
                else -> MotionEvent.ACTION_MOVE
            }
            val e=MotionEvent.obtain(down,SystemClock.uptimeMillis(),action,
                leftInWindow+density*10,topInWindow+density*(6+i*8),0)
            try { runOnMainSync { screen.window.decorView.dispatchTouchEvent(e) } } finally { e.recycle() }
            SystemClock.sleep(20)
        }
        SystemClock.sleep(200)
    }
    fun visible(text:String,at:Int,format:Boolean=false,heading:Boolean=false) {
        val controls=listOf("文字格式","引用当天记录","照片与视频","音频与录音","对话","关联人物") +
            (if(format) listOf("加粗","收起格式") else listOf("往托盘添加照片")) +
            (if(heading) listOf("保存日记") else emptyList())
        await("光标和工具栏") {
            if(heading) {
                val date=day.format(fullDateFormat)
                val title=firstOrNull { node ->
                    node.config.getOrNull(SemanticsProperties.Text)?.any { it.text==date }==true
                } ?: return@await false
                val lines=mutableListOf<TextLayoutResult>()
                if(title.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(lines)!=true)return@await false
                val layout=lines.single()
                val box=title.boundsInWindow
                detail="日期 $date 排版 ${layout.size} 可见 $box"
                if(layout.lineCount!=1 || layout.getLineEnd(0)!=date.length || layout.isLineEllipsized(0) ||
                    layout.didOverflowWidth || box.height+1<layout.size.height ||
                    layout.getBoundingBox(date.lastIndex).right>box.width+1 ||
                    kotlin.math.abs(box.center.x-leftInWindow-viewport.w*density/2)>2)return@await false
            }
            detail="期望长度="+text.length+" 附件数="+app.drafts.read(key)?.attachedPhotos()?.size+" 焦点="+filter { it.config.getOrNull(SemanticsProperties.Focused)==true }
                .map { it.config.getOrNull(SemanticsProperties.EditableText)?.length to it.boundsInWindow }
            val field=field(text) ?: return@await false
            val offset=field.config[SemanticsProperties.TextSelectionRange].end
            detail+=" offset=$offset expected=$at"
            if(offset!=at)return@await false
            val layouts=mutableListOf<TextLayoutResult>()
            if(field.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(layouts)!=true)return@await false
            val layout=layouts.firstOrNull { it.layoutInput.text.text==text } ?: return@await false
            val caret=layout.getCursorRect(offset)
            val bounds=field.boundsInWindow
            // Semantics belong to the outer BasicTextField. The text layout
            // and cursor rectangle start below the decoration box padding.
            val textOrigin = field.positionInWindow.y + (diaryTextInset.value*density).roundToInt()
            val top=textOrigin+caret.top
            val bottom=textOrigin+caret.bottom
            detail+=" caret=$top..$bottom"
            if(top<bounds.top-1 || bottom>bounds.bottom+1)return@await false
            val boxes=mutableListOf<android.graphics.Rect>()
            for(label in controls) {
                val b=control(label)?.boundsInWindow
                detail+=" $label=$b"
                if(b==null || b.width<density*31 || b.height<density*32)return@await false
                if(label!="保存日记" && b.top+1<bounds.bottom)return@await false
                val box=android.graphics.Rect(b.left.roundToInt(),b.top.roundToInt(),b.right.roundToInt(),b.bottom.roundToInt())
                if(boxes.any { android.graphics.Rect.intersects(it,box) })return@await false
                boxes.add(box)
            }
            true
        }
    }
    fun shot(tag:String) {
        SystemClock.sleep(420)
        val deadline=SystemClock.uptimeMillis()+20_000
        while(true) {
            uiAutomation.clearCache()
            if(uiAutomation.rootInActiveWindow?.packageName?.toString()==app.packageName)break
            check(SystemClock.uptimeMillis()<deadline) { "独立应用不在前台" }
            SystemClock.sleep(120)
        }
        await("截图位于真实键盘和系统栏之外") { screen.hasWindowFocus() }
        val image=checkNotNull(uiAutomation.takeScreenshot())
        try {
            val crop=Bitmap.createBitmap(image,frame.left,frame.top,frame.width(),frame.height())
            try {
                File(app.cacheDir,"writing-$tag.png").outputStream().use {
                    check(crop.compress(Bitmap.CompressFormat.PNG,100,it))
                }
            } finally { if(crop!==image)crop.recycle() }
        } finally { image.recycle() }
    }
    try {
        repeat(5) { i ->
            val bitmap=Bitmap.createBitmap(if(i%2==0)180 else 480,300,Bitmap.Config.ARGB_8888)
            val data=ByteArrayOutputStream()
            try {
                bitmap.eraseColor(android.graphics.Color.rgb(132+18*i,170,195-15*i))
                check(bitmap.compress(Bitmap.CompressFormat.PNG,100,data))
            } finally { bitmap.recycle() }
            refs+=app.photos.restoreDraftPhoto(UUID.randomUUID().toString(),data.size().toLong()) { data.toByteArray().inputStream() }
        }
        app.drafts.write(key,day.toEpochDay(),before+tail,emptyList(),emptyList(),null,
            tray=refs,position=intArrayOf(0,before.length,0))
        runOnMainSync {
            screen.setContent {
                val messages=remember { androidx.compose.material3.SnackbarHostState() }
                JournalScaffold(messages,{}) { insets ->
                BoxWithConstraints(Modifier.fillMaxSize().padding(insets).consumeWindowInsets(insets).imePadding(),contentAlignment=Alignment.Center) {
                    val size=viewport
                    val scale=minOf(constraints.maxWidth.toFloat()/size.w,constraints.maxHeight.toFloat()/size.h)
                    CompositionLocalProvider(LocalDensity provides Density(scale,size.scale)) {
                        WarmTheme {
                            Column(Modifier.size(size.w.dp,size.h.dp).background(CardPaper).onGloballyPositioned {
                                val point=it.positionInWindow()
                                leftInWindow=point.x
                                topInWindow=point.y
                                frame.set(0,0,it.size.width,it.size.height)
                                density=scale
                                measured=size
                            }) {
                                RecordEditor(key,true,"",emptyList(),day,app.photos,false,onBack={},
                                    companions={ PeopleControl(emptyList(),false,true,{false},{_,_->}) },
                                    onSave={_,_,_,_,_,_,_,_->},onDelete=null)
                            }
                        }
                    }
                }
                }
            }
        }
        visible(before+tail,before.length,heading=true)
        tap("托盘照片 1")
        visible(tail,0)
        runOnMainSync { viewport=Size(560,218,1.5f) }
        visible(tail,0)
        shot("wide")
        await("在竖图下继续输入") {
            field(tail)?.config?.getOrNull(SemanticsActions.SetText)?.action?.invoke(AnnotatedString(after))==true
        }
        await("移到末行") {
            val current=field(after)
            detail="输入后="+mapNotNull { n -> n.config.getOrNull(SemanticsProperties.EditableText)?.let {
                Triple(it.length,n.config.getOrNull(SemanticsProperties.Focused),n.config.getOrNull(SemanticsProperties.TextSelectionRange))
            } }
            if(current==null)return@await false
            // SetText normally places the caret at the end already. Compose
            // returns false if SetSelection asks for the unchanged range.
            if(current.config[SemanticsProperties.TextSelectionRange]==androidx.compose.ui.text.TextRange(after.length))
                return@await true
            current.config[SemanticsActions.SetSelection].action?.invoke(after.length,after.length,false)
            false
        }
        visible(after,after.length)
        runOnMainSync { viewport=Size(300,316,2f) }
        visible(after,after.length)
        await("滑到托盘末尾") {
            firstOrNull { it.config.getOrNull(SemanticsProperties.HorizontalScrollAxisRange)!=null &&
                it.config.getOrNull(SemanticsActions.ScrollToIndex)!=null }
                ?.config?.getOrNull(SemanticsActions.ScrollToIndex)?.action?.invoke(4)==true
        }
        await("第五张照片") { (control("托盘照片 5")?.boundsInWindow?.width ?: 0f)>density*46 }
        tap("文字格式")
        visible(after,after.length,format=true)
        shot("format")
        tap("收起格式")
        visible(after,after.length)
        await("保留托盘位置") { (control("托盘照片 5")?.boundsInWindow?.width ?: 0f)>density*46 }
        runOnMainSync { viewport=Size(320,224,2f) }
        visible(after,after.length)
        tap("托盘照片 4")
        visible("",0)
        shot("short")
        repeat(4) { pullDown() }
        await("无需翻回长文开头即可看到保存") {
            (control("保存日记")?.boundsInWindow?.height ?: 0f)>=density*36
        }
        runOnMainSync { viewport=Size(340,570,1.5f) }
        visible("",0,heading=true)
        shot("large")
        val draft=checkNotNull(app.drafts.read(key))
        check(draft.trayPhotos()==refs && draft.attachedPhotos()==listOf(refs[0],refs[3]))
        check(draft.getString("body")==before+after && draft.photoOffsets()==listOf(before.length,before.length+after.length))
    } finally {
        runOnMainSync { screen.finish() }
        // The editor persists on pause. Wait until its observer is gone
        // before deleting only this test's draft and attachments.
        val deadline=SystemClock.uptimeMillis()+15_000
        while (!screen.isDestroyed && SystemClock.uptimeMillis()<deadline) SystemClock.sleep(80)
        app.drafts.clear(key)
        refs.forEach(app.photos::discardDraftPhoto)
        check(screen.isDestroyed)
    }
}
