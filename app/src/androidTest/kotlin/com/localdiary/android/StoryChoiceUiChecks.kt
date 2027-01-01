package com.localdiary.android

import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.os.SystemClock
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo as Node
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import com.localdiary.android.data.DiaryEntry
import com.localdiary.android.data.Thought
import java.io.File
import java.time.LocalDate

// Use the real two dialogs and the same saveable-state boundary as a hidden
// tab. Only synthetic records enter the preview. No chooser is launched.
internal fun Instrumentation.verifyStoryChoicesUi(wordsOnly:Boolean=false,photosOnly:Boolean=false){
    val screen=startActivitySync(Intent(targetContext,MainActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
    fun sample(i:Int)=Thought("walk-"+i,1_700_000_000_000L+i,"UTC","散步序号"+i.toString().padStart(4,'0'))
    val app=targetContext.applicationContext as DiaryApplication
    val refs=mutableListOf<String>()
    val rows=mutableStateOf(revisitRecords(emptyList(),if(wordsOnly)
        listOf(sample(0).copy(text="小舟给我留了两杯热可可。取餐号Ａ０７，杯套上还画了两只小狗。"))
        else if(photosOnly)emptyList()
        else List(1200,::sample)))
    val visible=mutableStateOf(true)
    fun nodes():List<Node>{
        uiAutomation.clearCache()
        val out=mutableListOf<Node>()
        fun visit(n:Node?){
            if(n==null)return
            if(n.isVisibleToUser)out+=n
            for(i in 0 until n.childCount)visit(n.getChild(i))
        }
        visit(uiAutomation.rootInActiveWindow)
        return out
    }
    fun waitFor(name:String,match:(Node)->Boolean):Node{
        val deadline=SystemClock.uptimeMillis()+if(name.startsWith("散步序号"))55_000 else 30_000
        do {
            nodes().firstOrNull(match)?.let{return it}
            SystemClock.sleep(100)
        } while(SystemClock.uptimeMillis()<deadline)
        if (targetContext.packageName.endsWith(".daycheck")) {
            val shot=uiAutomation.takeScreenshot()
            if (shot!=null) try {
                File(targetContext.cacheDir,"story-choices-failure.png").outputStream().use {
                    shot.compress(Bitmap.CompressFormat.PNG,100,it)
                }
            } finally { shot.recycle() }
        }
        error("Missing "+name)
    }
    fun find(name:String)=waitFor(name){
        it.text?.contains(name)==true || it.contentDescription?.contains(name)==true
    }
    fun tap(name:String){
        // The changed-source message also ends in "预览".
        var node=when(name){
            "预览"->waitFor(name){it.isEnabled && it.contentDescription?.toString()==name}
            "选择当前项","取消选择当前项"->waitFor(name){it.isEnabled && it.contentDescription?.toString()==name}
            else->find(name)
        }
        while(!node.isClickable)node=node.parent ?: error("Not clickable "+name)
        check(node.performAction(Node.ACTION_CLICK))
        SystemClock.sleep(400)
    }
    try {
        if(photosOnly){
            val colors=listOf(0xffe9eef6,0xfff8efdf,0xffedf4ea,0xfff6e7ee,0xffdfebef)
            listOf(Pose.Read,Pose.Hot,Pose.Rice,Pose.Iced,Pose.OldPhoto).forEachIndexed{i,pose->
                val bitmap=Bitmap.createBitmap(840,840,Bitmap.Config.ARGB_8888)
                try {
                    bitmap.eraseColor(colors[i].toInt())
                    MochiArtist().paint(Canvas(bitmap),840f,840f,pose,1.2f)
                    val bytes=java.io.ByteArrayOutputStream()
                    check(bitmap.compress(Bitmap.CompressFormat.PNG,100,bytes))
                    refs+=app.photos.importOriginal(bytes.toByteArray().inputStream())
                } finally {bitmap.recycle()}
            }
            val text="走到桥上，林小舟把一杯热可可塞进我手里。杯套上画了一只困得睁不开眼的团子。"
            val cocoa=text.indexOf("热可可")
            val diary=DiaryEntry("winter",LocalDate.of(2026,12,31).toEpochDay(),1_798_704_000_000L,"",
                text,List(refs.size){text.length},photos=refs,lettering=listOf(
                    InkRun(cocoa,cocoa+3,Strong or Marked),
                    InkRun(text.indexOf("困得"),text.length-1,4 shl 4)
                ).encoded())
            rows.value=revisitRecords(listOf(diary),emptyList())
        }
        runOnMainSync{
            screen.setContent{
                WarmTheme{
                    val holder=rememberSaveableStateHolder()
                    val density=LocalDensity.current
                    val font=when {wordsOnly->1.6f;photosOnly->1.1f;else->1.35f}
                    CompositionLocalProvider(LocalDensity provides Density(density.density,font)){
                        if(visible.value)holder.SaveableStateProvider("story"){
                            if(wordsOnly) StoryShare(rows.value){}
                            else StoryShare(rows.value,"冬日散步",topicId="walks"){}
                        } else Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center){Text("暂离分享")}
                    }
                }
            }
        }
        if(photosOnly){
            fun capture(tag:String){
                SystemClock.sleep(650)
                check(uiAutomation.rootInActiveWindow?.packageName?.toString()==targetContext.packageName)
                val shot=checkNotNull(uiAutomation.takeScreenshot())
                try {
                    File(targetContext.cacheDir,"story-photos-$tag.png").outputStream().use {
                        check(shot.compress(Bitmap.CompressFormat.PNG,100,it))
                    }
                } finally {shot.recycle()}
            }
            fun currentImage()=waitFor("当前照片"){it.contentDescription?.toString()=="照片"}
            fun nextPhoto(){
                val bounds=Rect().also{currentImage().getBoundsInScreen(it)}
                val start=SystemClock.uptimeMillis()
                val moves=14
                for(i in 0..moves){
                    val event=MotionEvent.obtain(start,SystemClock.uptimeMillis(),
                        when(i){0->MotionEvent.ACTION_DOWN;moves->MotionEvent.ACTION_UP;else->MotionEvent.ACTION_MOVE},
                        bounds.left+bounds.width()*(.85f-i*.05f),
                        bounds.exactCenterY(),0)
                    event.source=android.view.InputDevice.SOURCE_TOUCHSCREEN
                    try {check(uiAutomation.injectInputEvent(event,true))} finally {event.recycle()}
                    SystemClock.sleep(18)
                }
            }
            find("5 / 5 张")
            tap("放大预览照片 1")
            find("1 / 5");find("已选 5 张")
            tap("取消选择当前项")
            find("已选 4 张")
            nextPhoto()
            find("2 / 5")
            SystemClock.sleep(500)
            capture("viewer")
            tap("只选这张")
            find("已选 1 张")
            tap("撤销单选")
            find("已选 4 张")
            tap("只选这张")
            find("已选 1 张")
            nextPhoto()
            find("3 / 5")
            SystemClock.sleep(500)
            // Swiping is only browsing. It must not throw away the previous
            // selection, even when currently viewing an unselected photo.
            find("撤销单选")
            capture("undo")
            tap("撤销单选")
            find("已选 4 张")
            find("取消选择当前项")
            tap("只选这张");find("已选 1 张")
            tap("取消选择当前项");find("已选 0 张")
            tap("选择当前项");find("已选 1 张")
            check(nodes().none{it.text?.toString()=="撤销单选"})
            // Dispatch in one main-loop turn. Synchronous input injection can
            // spend more than a double-tap timeout waiting on a single frame.
            val bounds=Rect().also{currentImage().getBoundsInScreen(it)}
            runOnMainSync{
                val window=android.view.inspector.WindowInspector.getGlobalWindowViews().last{it.hasWindowFocus()}
                val location=IntArray(2).also{window.getLocationOnScreen(it)}
                val start=SystemClock.uptimeMillis()-160L
                for(offset in listOf(0L,100L))for(action in listOf(MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP)){
                    val event=MotionEvent.obtain(start+offset,start+offset+action*25L,action,
                        bounds.exactCenterX()-location[0],bounds.exactCenterY()-location[1],0)
                    event.source=android.view.InputDevice.SOURCE_TOUCHSCREEN
                    try {check(window.dispatchTouchEvent(event))} finally {event.recycle()}
                }
            }
            waitFor("放大照片"){it.stateDescription?.toString()=="缩放 250%"}
            tap("关闭")
            find("1 / 5 张")
            find("遮住文字")
            val fields=nodes().filter{it.isEditable}
            check(fields.size==2)
            check(fields.last().performAction(Node.ACTION_SET_TEXT,android.os.Bundle().apply{
                putCharSequence(Node.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,"林小舟")
            }))
            find("林小舟")
            find("走到桥上，＊＊把一杯")
            check(nodes().none{!it.isEditable && it.text?.contains("林小舟")==true})
            capture("strip")
            tap("显示日期")
            waitFor("隐藏日期"){it.text?.toString()=="日记"}
            check(nodes().none{it.text?.contains("12月31日")==true})
            tap("显示日期")
            find("12月31日")
            tap("附上照片");tap("附上照片")
            find("1 / 5 张")
            runOnMainSync{visible.value=false}
            find("暂离分享")
            runOnMainSync{visible.value=true}
            find("1 / 5 张")
            tap("预览")
            find("1 张照片")
            find("热可可")
            find("走到桥上，＊＊把一杯")
            check(nodes().none{it.text?.contains("林小舟")==true})
            capture("styled")
            tap("返回")
            find("1 / 5 张")
            check(refs.all{app.photos.original(it).length()>0})
            return
        }
        if(wordsOnly){
            fun capture(which:String){
                SystemClock.sleep(if(which=="preview")1800 else 650)
                check(uiAutomation.rootInActiveWindow?.packageName?.toString()==targetContext.packageName)
                val image=checkNotNull(uiAutomation.takeScreenshot())
                try {
                    File(targetContext.cacheDir,"story-words-$which.png").outputStream().use{
                        check(image.compress(Bitmap.CompressFormat.PNG,100,it))
                    }
                    // A native WebView can paint over Compose even when a
                    // control is still present in the accessibility tree.
                    if(which=="preview")for(label in listOf("返回","保存 HTML 文件","分享 HTML 文件")){
                        val box=android.graphics.Rect().also { find(label).getBoundsInScreen(it) }
                        check(box.intersect(0,0,image.width,image.height))
                        check((box.left until box.right).any{x->(box.top until box.bottom).any{y->
                            android.graphics.Color.green(image.getPixel(x,y)) < 180
                        }}) { "Web preview covers $label" }
                    }
                } finally {image.recycle()}
            }
            find("遮住文字")
            val input=waitFor("遮字输入"){it.isEditable}
            check(input.performAction(Node.ACTION_SET_TEXT,android.os.Bundle().apply{
                putCharSequence(Node.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,"小舟、a07")
            }))
            find("小舟、a07")
            capture("input")
            tap("预览")
            find("网页正文")
            find("＊＊给我留了两杯热可可")
            find("取餐号＊＊")
            check(nodes().none {it.text?.contains("Ａ０７")==true || it.text?.contains("小舟")==true})
            capture("preview")
            tap("返回")
            find("小舟、a07")
            return
        }
        find("用专题名")
        repeat(2){
            val list=waitFor("scrollable topic"){
                it.isScrollable && !it.isEditable && it.actionList.any{action->action.id==Node.ACTION_SCROLL_FORWARD}
            }
            check(list.performAction(Node.ACTION_SCROLL_FORWARD))
            SystemClock.sleep(800)
        }
        find("回到分享设置")
        tap("全不选")
        find("已选 0 / 1200 条")
        val pattern=Regex("散步序号[0-9]{4}")
        val labels=nodes().mapNotNull{pattern.find(it.text?.toString().orEmpty())?.value}.distinct()
        val label=labels[labels.size/2]
        tap(label)
        find("已选 1 / 1200 条")
        val screenshot=checkNotNull(uiAutomation.takeScreenshot())
        try {
            File(targetContext.cacheDir,"story-choices-list.png").outputStream().use{
                check(screenshot.compress(Bitmap.CompressFormat.PNG,100,it))
            }
        } finally {screenshot.recycle()}
        tap("预览")
        find("网页正文")
        find(label)
        tap("返回")
        find("已选 1 / 1200 条")
        find(label)
        runOnMainSync{visible.value=false}
        find("暂离分享")
        runOnMainSync{
            rows.value=rows.value+revisitRecords(emptyList(),listOf(sample(1200)))
            visible.value=true
        }
        find("已选 1 / 1201 条")
        find(label)
        // A live edit with identical IDs must close the old preview. The
        // selected record and scroll position remain available for review.
        tap("预览")
        find("网页正文")
        find(label)
        val edited=label+"已改"
        runOnMainSync{
            rows.value=rows.value.map{row->
                if(row.source.body!=label)row else revisitRecords(emptyList(),
                    listOf(checkNotNull(row.moment).copy(text=edited))).single()
            }
        }
        find("分享内容已变化，请核对后重新预览")
        find("已选 1 / 1201 条")
        find(edited)
        tap("预览")
        find("网页正文")
        find(edited)
        runOnMainSync{rows.value=rows.value.filterNot{it.source.body==edited}}
        find("分享内容已变化，请核对后重新预览")
        find("已选 0 / 1200 条")
        tap("回到分享设置")
        find("用专题名")
    } finally {
        runOnMainSync{screen.finish()}
        refs.forEach{app.photos.remove(it)}
    }
}
