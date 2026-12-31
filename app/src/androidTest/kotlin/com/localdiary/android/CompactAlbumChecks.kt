package com.localdiary.android

import android.app.Instrumentation
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Rect
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo as Node
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.localdiary.android.data.DiaryEntry
import com.localdiary.android.data.LocalPhotos
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneOffset
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

// Isolated files and dummy records. The grid and month picker are the app's own.
internal fun Instrumentation.verifyCompactAlbum() {
    val screen=startActivitySync(Intent(targetContext,HealthDataNoticeActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as HealthDataNoticeActivity
    val dir=File(targetContext.cacheDir,"album-"+UUID.randomUUID())
    val photos=LocalPhotos(object:ContextWrapper(targetContext) {
        override fun getFilesDir()=dir
        override fun getSharedPreferences(name:String,mode:Int)=super.getSharedPreferences(dir.name,mode)
    })
    val frame=Rect()
    fun root(view:View):RootForTest? {
        if(view is RootForTest)return view
        if(view is ViewGroup)for(i in 0 until view.childCount)root(view.getChildAt(i))?.let{return it}
        return null
    }
    fun settle(){
        // The empty month's companion animation can keep the main queue busy.
        // Synchronize with layout frames instead of requiring an idle queue.
        val drawn=CountDownLatch(1)
        runOnMainSync {
            screen.window.decorView.postOnAnimation {
                screen.window.decorView.postOnAnimation { drawn.countDown() }
            }
        }
        check(drawn.await(10,TimeUnit.SECONDS))
        SystemClock.sleep(550)
    }
    fun inspect(block:(SemanticsOwner)->Unit){
        var failure:Throwable?=null
        runOnMainSync { failure=runCatching { block(checkNotNull(root(screen.window.decorView)).semanticsOwner) }.exceptionOrNull() }
        failure?.let{throw it}
    }
    fun SemanticsNode.has(label:String)=label in config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() ||
        config.getOrNull(SemanticsProperties.Text)?.any{it.text==label}==true
    fun SemanticsOwner.visible(label:String)=checkNotNull(getAllSemanticsNodes(true).firstOrNull {
        it.has(label) && it.boundsInRoot.width>0 && it.boundsInRoot.height>0
    }){"Missing album control $label"}
    fun tap(label:String){
        inspect { check(it.visible(label).config[SemanticsActions.OnClick].action!!.invoke()) }
        settle()
    }
    fun sheetTap(label:String){
        fun find(node:Node?):Node? {
            if(node==null)return null
            if(node.isVisibleToUser && (node.text?.toString()==label || node.contentDescription?.toString()==label))return node
            for(i in 0 until node.childCount)find(node.getChild(i))?.let{return it}
            return null
        }
        repeat(60){
            uiAutomation.clearCache()
            var node=find(uiAutomation.rootInActiveWindow)
            while(node!=null && !node.isClickable)node=node.parent
            if(node?.performAction(Node.ACTION_CLICK)==true){settle();return}
            SystemClock.sleep(100)
        }
        error("Missing month selector $label")
    }
    fun scroll(index:Int) {
        inspect { owner->
            val grid=owner.getAllSemanticsNodes(false).first{it.config.getOrNull(SemanticsActions.ScrollToIndex)!=null}
            check(grid.boundsInRoot.height>0)
            check(grid.config[SemanticsActions.ScrollToIndex].action!!.invoke(index))
        }
        settle()
    }
    try {
        val day=LocalDate.of(2026,12,31)
        val december=YearMonth.from(day)
        val january=december.withMonth(1)
        val folder=File(dir,"photos").apply { check(mkdirs()) }
        val sample=context.assets.open("sample-coffee.png").use {
            BitmapFactory.decodeStream(it,null,BitmapFactory.Options().apply{inSampleSize=2})!!
        }
        val images=try {
            List(24){i->
                val id=UUID.randomUUID().toString()
                File(folder,id).outputStream().use{check(sample.compress(Bitmap.CompressFormat.JPEG,78,it))}
                val entry=DiaryEntry(id,day.minusDays(i.toLong()).toEpochDay(),0,"","",listOf(0),photos=listOf(id))
                DayPhoto(id,CalendarRecord.Diary(entry,ZoneOffset.UTC),null,LocalTime.NOON)
            }
        } finally {sample.recycle()}
        var month by mutableStateOf(december)
        var monthly by mutableStateOf(true)
        var partial by mutableStateOf(false)
        var visited:DayPhoto?=null
        var back=false
        fun show(width:Int,height:Int,scale:Float) {
            val ready=CountDownLatch(1)
            runOnMainSync {
                screen.setContent {
                    key(width,height,scale) {
                        BoxWithConstraints(Modifier.fillMaxSize().systemBarsPadding(),contentAlignment=Alignment.Center){
                            val density=minOf(constraints.maxWidth.toFloat()/width,constraints.maxHeight.toFloat()/height)
                            CompositionLocalProvider(LocalDensity provides Density(density,scale)) {
                                WarmTheme {
                                    Column(Modifier.size(width.dp,height.dp).background(CardPaper).onGloballyPositioned {
                                        val position=it.positionOnScreen()
                                        val x=position.x.roundToInt()
                                        val y=position.y.roundToInt()
                                        frame.set(x,y,x+it.size.width,y+it.size.height)
                                        ready.countDown()
                                    }){
                                        CenteredBar(Modifier.padding(horizontal=12.dp,vertical=6.dp).heightIn(min=52.dp),
                                            leading={IconButton({back=true}) { JournalIcon(JournalIcons.Back,"返回",Modifier.size(22.dp)) }},
                                            trailing={TextButton({}){Text("今昔对比")}},shortTitle=true){BarTitle("照片回顾")}
                                        Box(Modifier.fillMaxWidth().weight(1f).padding(start=20.dp,end=20.dp,top=8.dp,bottom=12.dp)){
                                            val batch=when { !monthly->images.take(1);partial->images.take(2);month==december->images;else->emptyList() }
                                            DayAlbumGrid(day,monthly,month,listOf(january,december),batch,photos,emptyMap(),
                                                {monthly=it},{month=it},{},{_,_->},{visited=it},partial)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            check(ready.await(10,TimeUnit.SECONDS))
            settle()
            if(targetContext.packageName.endsWith(".daycheck") && screen.hasWindowFocus()){
                val raw=checkNotNull(uiAutomation.takeScreenshot())
                try {
                    val crop=Bitmap.createBitmap(raw,frame.left,frame.top,frame.width(),frame.height())
                    try {
                        val name=if(width>height)"compact-album" else "narrow-album"
                        File(targetContext.cacheDir,"$name.png").outputStream().use {
                            check(crop.compress(Bitmap.CompressFormat.PNG,100,it))
                        }
                    } finally {if(crop!==raw)crop.recycle()}
                } finally {raw.recycle()}
            }
            inspect {owner->
                val nodes=owner.getAllSemanticsNodes(false)
                for(label in listOf("2026年12月","24 张照片","拍贴机")){
                    val text=nodes.first{it.has(label)}
                    val layout=mutableListOf<TextLayoutResult>()
                    check(text.config[SemanticsActions.GetTextLayoutResult].action!!.invoke(layout))
                    val line=layout.single()
                    // An unmerged button's text can be measured with the entire
                    // row's width. Check the actual glyphs and clipped bounds.
                    val box=text.boundsInWindow
                    check(line.lineCount==1 && !line.didOverflowHeight && !line.isLineEllipsized(0) &&
                        line.getLineEnd(0)==label.length && box.height+1>=line.size.height){
                        "$label at $width dp, ${line.size}, ${line.lineCount} lines, bounds=$box"
                    }
                    val glyphs=label.indices.map { line.getBoundingBox(it) }
                    val span=glyphs.maxOf{it.right}-glyphs.minOf{it.left}
                    check(glyphs.all{it.width>0} && span<=line.size.width+1 && span<=box.width+1){
                        "$label at $width dp, text width=$span, layout=${line.size}, bounds=$box"
                    }
                }
                val end=owner.visible("向后翻月").boundsInRoot
                check(end.left>=owner.visible("向前翻月").boundsInRoot.right && end.width>0)
            }
        }
        show(548,276,1.5f)
        scroll(images.size)
        tap("12月8日 · 日记")
        check(visited==images.last())
        scroll(0)
        tap("选择月份");sheetTap("1月");sheetTap("完成")
        check(month==january)
        tap("向后翻月")
        check(month==december)
        tap("当天");check(!monthly)
        tap("按月看");check(monthly)
        show(320,580,1.65f)
        runOnMainSync { partial=true }
        settle()
        inspect { owner->
            val nodes=owner.getAllSemanticsNodes(false)
            check(nodes.none { it.has("拍贴机") || it.has("2 张照片") || it.has("这个月还没有照片") })
            check(nodes.any { it.config.getOrNull(SemanticsActions.OnClick)?.label=="查看照片" })
        }
        runOnMainSync { partial=false }
        settle()
        inspect { it.visible("拍贴机") }
        tap("向前翻月");check(month==january)
        tap("向后翻月");check(month==december)
        tap("返回");check(back)
    } finally {
        runOnMainSync {screen.finish()}
        waitForIdleSync()
        targetContext.deleteSharedPreferences(dir.name)
        dir.deleteRecursively()
    }
}
