package com.localdiary.android

import android.app.Instrumentation
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.PixelCopy
import android.view.View
import android.view.ViewGroup
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.localdiary.android.data.LocalPhotos
import com.localdiary.android.data.Thought
import java.io.File
import java.time.YearMonth
import java.time.ZoneOffset
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

/** Exercise the production editor and picker inside two synthetic window sizes. */
internal fun Instrumentation.verifyCompactBooth() {
    val dir=File(targetContext.cacheDir,"booth-test-"+UUID.randomUUID())
    val photos=LocalPhotos(object:ContextWrapper(targetContext){
        override fun getFilesDir()=dir
        override fun getSharedPreferences(name:String,mode:Int)=super.getSharedPreferences(dir.name,mode)
    })
    val activity=startActivitySync(Intent(targetContext,HealthDataNoticeActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as HealthDataNoticeActivity
    val area=Rect()
    fun settle(){waitForIdleSync();SystemClock.sleep(350);waitForIdleSync()}
    fun shot(name:String){
        // Capture only the fixture inside this Activity's window, never other windows.
        settle()
        val bitmap=Bitmap.createBitmap(area.width(),area.height(),Bitmap.Config.ARGB_8888)
        val ready=CountDownLatch(1)
        var result=-1
        runOnMainSync {
            PixelCopy.request(activity.window,Rect(area),bitmap,{result=it;ready.countDown()},Handler(Looper.getMainLooper()))
        }
        check(ready.await(10,TimeUnit.SECONDS) && result==PixelCopy.SUCCESS){"PixelCopy $result"}
        try {
            File(targetContext.cacheDir,"compact-$name.png").outputStream().use{
                check(bitmap.compress(Bitmap.CompressFormat.PNG,100,it))
            }
        } finally {bitmap.recycle()}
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
    fun SemanticsOwner.find(label:String)=getAllSemanticsNodes(true).firstOrNull { node->
        val props=node.config
        node.boundsInRoot.width>0 && node.boundsInRoot.height>0 &&
            (label in props.getOrNull(SemanticsProperties.ContentDescription).orEmpty() ||
                props.getOrNull(SemanticsProperties.Text)?.any{it.text==label}==true)
    }
    fun SemanticsOwner.visible(label:String)=checkNotNull(find(label)){"Missing $label"}
    fun tap(label:String){
        inspect{check(it.visible(label).config[SemanticsActions.OnClick].action!!.invoke())}
        settle()
    }
    fun awaitPreview(){
        repeat(60){
            var ready=false
            inspect{ready=it.find("拍贴预览")!=null}
            if(ready)return
            SystemClock.sleep(100)
        }
        error("No visible preview")
    }
    try {
        val folder=File(dir,"photos").apply{check(mkdirs())}
        val month=YearMonth.of(2026,12)
        val pictures=List(104){i->
            val ref=UUID.randomUUID().toString()
            val bitmap=Bitmap.createBitmap(240,180,Bitmap.Config.ARGB_8888)
            val canvas=Canvas(bitmap)
            canvas.drawColor(StripFriend.entries[i%StripFriend.entries.size].paper)
            val art=checkNotNull(targetContext.getDrawable(StripPose.entries[i%StripPose.entries.size].res))
            art.setBounds(42,20,198,159)
            art.draw(canvas)
            File(folder,ref).outputStream().use{check(bitmap.compress(Bitmap.CompressFormat.PNG,100,it))}
            bitmap.recycle()
            val stamp=month.atDay(26-i/4).atTime(10+i%4,0).atZone(ZoneOffset.UTC)
            val row=CalendarRecord.Moment(Thought(ref,stamp.toInstant().toEpochMilli(),"UTC",""),stamp)
            DayPhoto(ref,row,stamp,row.time)
        }
        val initial=StripFrames(stripSelection(pictures,4)).replace(1,pictures.last().ref)
        check(initial.refs.first()==pictures[100].ref)
        var frames by mutableStateOf(initial)
        var style by mutableStateOf(BoothStyle())
        var slot by mutableIntStateOf(-1)
        var wide by mutableStateOf(true)
        var zoomed=false
        val ready=CountDownLatch(1)
        runOnMainSync {
            activity.setContent {
                BoxWithConstraints(Modifier.fillMaxSize().systemBarsPadding(),contentAlignment=Alignment.Center){
                    val w=if(wide)640 else 320
                    val h=if(wide)272 else 560
                    val density=minOf(constraints.maxWidth.toFloat()/w,constraints.maxHeight.toFloat()/h)
                    CompositionLocalProvider(LocalDensity provides Density(density,1.6f)){
                        WarmTheme {
                            val image by key(frames,style){produceState<Bitmap?>(null){
                                val selected=frames.refs.map{ref->pictures.first{it.ref==ref}}
                                value=stripPrint(targetContext,photos,selected,month,style.friend,style.fill,
                                    decorated=style.decorated,showDates=style.showDates)
                            }}
                            Column(Modifier.size(w.dp,h.dp).background(Paper).onGloballyPositioned {
                                val pos=it.positionInWindow()
                                val x=pos.x.roundToInt()
                                val y=pos.y.roundToInt()
                                area.set(x,y,x+it.size.width,y+it.size.height)
                                ready.countDown()
                            }){
                                PanelHeading(if(slot<0)"拍贴机" else "更换第 ${slot+1} 张",{slot=-1},actions={
                                    if(slot<0)PrintActions(image,"测试")
                                })
                                Column(Modifier.fillMaxWidth().weight(1f).padding(horizontal=16.dp)){
                                    if(slot<0)BoothEditor(photos,pictures,frames,image,false,style,null,
                                        onStyle={style=it},onFrames={frames=it},onChoose={slot=it},
                                        onGap={error("Unexpected duo")},onZoom={zoomed=true})
                                    else BoothChooser(photos,pictures,frames,slot){frames=it;slot=-1}
                                }
                            }
                        }
                    }
                }
            }
        }
        check(ready.await(10,TimeUnit.SECONDS))
        awaitPreview()
        inspect{owner->
            val preview=owner.visible("拍贴预览").boundsInRoot
            check(preview.height>area.height()*.55f && preview.right<=owner.visible("显示日期").boundsInRoot.left)
            owner.visible("保存图片")
            owner.visible("分享图片")
            owner.visible("第 4 张")
        }
        shot("booth")
        tap("拍贴预览")
        check(zoomed)
        tap("第 1 张")
        inspect{owner->
            check(owner.visible("照片 101").config[SemanticsProperties.Selected])
            check(owner.find("照片 1")==null)
            check(owner.visible("照片 104").config[SemanticsActions.OnClick].label=="与第 2 张互换")
        }
        shot("chooser")
        tap("照片 104")
        check(frames.refs==listOf(initial.refs[1],initial.refs[0])+initial.refs.drop(2))
        runOnMainSync { wide=false }
        settle()
        awaitPreview()
        inspect{owner->
            val preview=owner.visible("拍贴预览").boundsInRoot
            check(preview.height>area.height()*.30f && preview.bottom<=owner.visible("显示日期").boundsInRoot.top)
            owner.visible("第 4 张")
            owner.visible("拍一张")
        }
        tap("显示日期")
        check(!style.showDates)
        tap("第 1 张")
        inspect{check(it.visible("照片 104").config[SemanticsProperties.Selected])}
        tap("照片 102")
        check(frames.refs.first()==pictures[101].ref && frames.refs[1]==pictures[100].ref)
        check(!style.showDates)
        awaitPreview()
    } finally {
        runOnMainSync {activity.finish()}
        waitForIdleSync()
        targetContext.deleteSharedPreferences(dir.name)
        dir.deleteRecursively()
    }
}
