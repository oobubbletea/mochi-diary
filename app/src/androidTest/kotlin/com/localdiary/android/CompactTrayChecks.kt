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
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.IconButton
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
import com.localdiary.android.data.LocalPhotos
import java.io.File
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

internal fun Instrumentation.verifyCompactTray() {
    val dir=File(targetContext.cacheDir,"tray-test-"+UUID.randomUUID())
    val photos=LocalPhotos(object:ContextWrapper(targetContext){
        override fun getFilesDir()=dir
        override fun getSharedPreferences(name:String,mode:Int)=super.getSharedPreferences(dir.name,mode)
    })
    val activity=startActivitySync(Intent(targetContext,HealthDataNoticeActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as HealthDataNoticeActivity
    val area=Rect()
    val ready=CountDownLatch(1)
    fun settle(){waitForIdleSync();SystemClock.sleep(350);waitForIdleSync()}
    fun shot(name:String){
        // The emulator can still be displaying the host's previous surface
        // after semantics have changed. Wait for this specific frame.
        val commit=CountDownLatch(1)
        runOnMainSync {
            val window=activity.window.decorView
            if (android.os.Build.VERSION.SDK_INT>=29 && window.isHardwareAccelerated) {
                window.viewTreeObserver.registerFrameCommitCallback { commit.countDown() }
                window.invalidate()
            } else window.postOnAnimation { commit.countDown() }
        }
        check(commit.await(12,TimeUnit.SECONDS))
        SystemClock.sleep(220)
        val full=checkNotNull(uiAutomation.takeScreenshot())
        val part=Bitmap.createBitmap(full,area.left,area.top,area.width(),area.height())
        try {
            File(targetContext.cacheDir,"tray-compact-$name.png").outputStream().use{
                check(part.compress(Bitmap.CompressFormat.PNG,100,it))
            }
        } finally {
            if(part!==full)part.recycle()
            full.recycle()
        }
    }
    fun root(view:View):RootForTest? {
        if(view is RootForTest)return view
        if(view is ViewGroup)for(i in 0 until view.childCount)root(view.getChildAt(i))?.let{return it}
        return null
    }
    fun inspect(block:(SemanticsOwner)->Unit){
        var error:Throwable?=null
        runOnMainSync {error=runCatching{block(checkNotNull(root(activity.window.decorView)).semanticsOwner)}.exceptionOrNull()}
        error?.let{throw it}
    }
    fun SemanticsNode.has(label:String)=label in config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() ||
        config.getOrNull(SemanticsProperties.Text)?.any{it.text==label}==true
    fun SemanticsOwner.visible(label:String)=getAllSemanticsNodes(true).firstOrNull {
        it.has(label) && it.boundsInRoot.width>0 && it.boundsInRoot.height>0
    } ?: error("Missing $label")
    fun tap(label:String){
        inspect{check(it.visible(label).config[SemanticsActions.OnClick].action!!.invoke())}
        settle()
    }
    fun singleLines(){
        inspect {owner->
            for(node in owner.getAllSemanticsNodes(false)){
                val get=node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action ?: continue
                val result=mutableListOf<TextLayoutResult>()
                if(!get(result))continue
                for(layout in result)check(layout.lineCount==1 && !layout.isLineEllipsized(0)){
                    "Wrapped or clipped: "+layout.layoutInput.text.text
                }
            }
        }
    }
    try {
        val folder=File(dir,"photos").apply{check(mkdirs())}
        val sample=context.assets.open("sample-coffee.png").use{it.readBytes()}
        fun art(id:Int):ByteArray {
            val image=checkNotNull(BitmapFactory.decodeResource(targetContext.resources,id))
            return try {
                java.io.ByteArrayOutputStream().apply{image.compress(Bitmap.CompressFormat.PNG,100,this)}.toByteArray()
            } finally {image.recycle()}
        }
        val samples=listOf(sample,art(R.drawable.drink_sanpingfang),art(R.drawable.drink_sanpingfang_seal))
        val tray=List(15){i-> UUID.randomUUID().toString().also{File(folder,it).writeBytes(samples[i%3])} }
        var open by mutableStateOf(false)
        var placed by mutableStateOf(tray.take(3))
        var short by mutableStateOf(false)
        var adds=0
        var located:String?=null
        var optionTaps=0
        var layout:Pair<Boolean,Boolean>?=null
        runOnMainSync {
            activity.setContent {
                BoxWithConstraints(Modifier.fillMaxSize().systemBarsPadding(),contentAlignment=Alignment.Center){
                    val density=minOf(constraints.maxWidth/300f,constraints.maxHeight/600f)
                    CompositionLocalProvider(LocalDensity provides Density(density,1.5f)){
                        WarmTheme {
                            Column(Modifier.width(300.dp).background(Paper).onGloballyPositioned {
                                val pos=it.positionOnScreen()
                                val x=pos.x.roundToInt()
                                val y=pos.y.roundToInt()
                                area.set(x,y,x+it.size.width,y+it.size.height)
                                ready.countDown()
                            }){
                                Box(Modifier.background(CardPaper).padding(vertical=10.dp)){
                                    PhotoTray(photos,tray,placed,open,true,{open=!open},{adds++},
                                        {placed=placed+it},{error("Unexpected removal")},{located=it},
                                        insertAll={placed=placed+(tray-placed.toSet())},layoutOptions={optionTaps++})
                                }
                                Spacer(Modifier.height(16.dp))
                                Column(Modifier.fillMaxWidth().background(CardPaper,RoundedCornerShape(topStart=24.dp,topEnd=24.dp))
                                    .padding(start=22.dp,end=22.dp,bottom=20.dp),horizontalAlignment=Alignment.CenterHorizontally){
                                    JournalSheetHandle(enabled=false) {}
                                    CenteredBar(Modifier.padding(bottom=16.dp),leading={
                                        IconButton({},Modifier.size(40.dp)){JournalIcon(JournalIcons.Close,"取消",Modifier.size(18.dp))}
                                    },trailing={}){BarTitle(batchLayoutTitle(128,300.dp))}
                                    Box(Modifier.heightIn(max=if(short)164.dp else 390.dp)){
                                        BatchLayoutChoices(true){horizontal,byTime->layout=horizontal to byTime}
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
        shot("closed")
        singleLines()
        inspect {owner->
            check(owner.visible("照片托盘").has("待插入 12 张"))
            check(owner.getAllSemanticsNodes(false).none{it.has("12")})
        }
        tap("照片托盘")
        tap("按拍摄时间")
        shot("open")
        singleLines()
        inspect {owner->
            val button=owner.visible("全部插入").boundsInRoot
            val tile=owner.visible("托盘照片 4").boundsInRoot
            check(tile.width>=area.width()*50/300f && tile.right<=button.left)
            check(owner.visible("收起").config[SemanticsProperties.StateDescription]=="待插入 12 张")
        }
        tap("托盘照片 4")
        tap("托盘照片 4，已插入")
        check(located==tray[3] && placed.size==4)
        check(placed==tray.take(4))
        tap("收起")
        tap("待插入 11 张")
        inspect {owner->check(owner.visible("托盘照片 5").boundsInRoot.left<area.width()*.26f+area.left)}
        tap("插入排版与顺序")
        check(optionTaps==1)
        tap("全部插入")
        check(placed==tray)
        tap("往托盘添加照片")
        check(adds==1)
        tap("上下铺开")
        check(layout==(false to true))
        runOnMainSync{short=true;placed=tray;open=false}
        settle()
        inspect {owner->
            owner.visible("已全部插入")
            val scroller=owner.getAllSemanticsNodes(false).first{it.config.getOrNull(SemanticsActions.ScrollBy)!=null}
            check(scroller.config[SemanticsActions.ScrollBy].action!!.invoke(0f,5000f))
        }
        settle()
        tap("左右滑动")
        check(layout==(true to true))
        runOnMainSync{short=false}
        settle()
        tap("按选择顺序")
        tap("左右滑动")
        check(layout==(true to false))
    } finally {
        runOnMainSync{activity.finish()}
        waitForIdleSync()
        targetContext.deleteSharedPreferences(dir.name)
        dir.deleteRecursively()
    }
}
