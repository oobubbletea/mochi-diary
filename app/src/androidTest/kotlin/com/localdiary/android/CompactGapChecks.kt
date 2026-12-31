package com.localdiary.android

import android.app.Instrumentation
import android.content.Intent
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Fixed-size sheet interiors, excluding the handle, heading and safe insets. */
internal fun Instrumentation.verifyCompactGaps() {
    val activity=startActivitySync(Intent(targetContext,HealthDataNoticeActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as HealthDataNoticeActivity
    var width by mutableIntStateOf(276)
    var height by mutableIntStateOf(306)
    var count by mutableIntStateOf(5)
    var visible by mutableStateOf(true)
    var duo by mutableStateOf(DuoStrip(AvatarLook(),AvatarLook(),DuoScene.CAMERA,mapOf(4 to DuoScene.BOOK)))
    var pixelsPerDp=0f
    val ready=CountDownLatch(1)
    fun settle(){waitForIdleSync();SystemClock.sleep(350);waitForIdleSync()}
    fun root(view:View):RootForTest? {
        if(view is RootForTest)return view
        if(view is ViewGroup)for(i in 0 until view.childCount)root(view.getChildAt(i))?.let{return it}
        return null
    }
    fun inspect(block:(SemanticsOwner)->Unit){
        var error:Throwable?=null
        runOnMainSync{error=runCatching{block(checkNotNull(root(activity.window.decorView)).semanticsOwner)}.exceptionOrNull()}
        error?.let{throw it}
    }
    fun SemanticsOwner.find(label:String)=getAllSemanticsNodes(true).firstOrNull{node->
        val props=node.config
        node.boundsInRoot.width>0 && node.boundsInRoot.height>0 &&
            (label in props.getOrNull(SemanticsProperties.ContentDescription).orEmpty() ||
                props.getOrNull(SemanticsProperties.Text)?.any{it.text==label}==true)
    }
    fun SemanticsOwner.requireLabel(label:String)=checkNotNull(find(label)){"Missing $label at ${width}x$height"}
    fun tap(label:String) {
        inspect{check(it.requireLabel(label).config[SemanticsActions.OnClick].action!!.invoke())}
        settle()
    }
    fun checkGap(index:Int,split:Boolean=false) {
        val pose=duo.gap(index).scene
        inspect{owner->
            val tab=owner.requireLabel("${index+1}–${index+2}")
            if(width>=276)check(tab.config[SemanticsProperties.Selected])
            val tile=owner.requireLabel(pose.label)
            check(tile.config[SemanticsProperties.Selected])
            check(tile.boundsInRoot.height>=80*pixelsPerDp){"Clipped ${pose.label}"}
            if(split)check(tab.boundsInRoot.right<=tile.boundsInRoot.left)
            else check(tab.boundsInRoot.bottom<=tile.boundsInRoot.top)
            val labels=DuoScene.entries.map{it.label}+(1..5).map{"$it–${it+1}"}
            for(node in owner.getAllSemanticsNodes(false)){
                val label=node.config.getOrNull(SemanticsProperties.Text)?.firstOrNull{it.text in labels}?.text ?: continue
                val result=mutableListOf<TextLayoutResult>()
                check(node.config[SemanticsActions.GetTextLayoutResult].action!!.invoke(result))
                val line=result.single()
                check(line.lineCount==1 && !line.isLineEllipsized(0) && line.getLineEnd(0)==label.length){"Truncated $label"}
                val glyphs=label.indices.map{line.getBoundingBox(it)}
                val span=glyphs.maxOf{it.right}-glyphs.minOf{it.left}
                check(glyphs.all{it.width>0} && span<=line.size.width+1){"Text too wide $label $span vs ${line.size.width}"}
            }
        }
    }
    try{
        runOnMainSync{
            activity.setContent{
                BoxWithConstraints(Modifier.fillMaxSize().systemBarsPadding(),contentAlignment=Alignment.Center){
                    val scale=minOf(constraints.maxWidth.toFloat()/width,constraints.maxHeight.toFloat()/height)
                    CompositionLocalProvider(LocalDensity provides Density(scale,2f)){
                        WarmTheme {
                            Box(Modifier.size(width.dp,height.dp).background(CardPaper).onGloballyPositioned{
                                pixelsPerDp=scale
                                ready.countDown()
                            }){
                                GapOptions(duo,count,visible,{visible=it}){index,pose->
                                    check(index in 0 until count)
                                    duo=duo.copy(overrides=if(pose==null)duo.overrides-index else duo.overrides+(index to pose))
                                }
                            }
                        }
                    }
                }
            }
        }
        check(ready.await(10,TimeUnit.SECONDS))
        settle()
        checkGap(0)
        // Navigate to the very end, then change gaps without manually scrolling back.
        inspect{owner->
            val grid=owner.getAllSemanticsNodes(false).first{it.config.getOrNull(SemanticsActions.ScrollToIndex)!=null}
            check(grid.config[SemanticsActions.ScrollToIndex].action!!.invoke(DuoScene.BOOK.ordinal))
        }
        settle()
        inspect{it.requireLabel("偷看一眼")}
        tap("2–3")
        checkGap(1)
        tap("5–6")
        checkGap(4)
        tap("碰杯")
        check(duo.overrides==mapOf(4 to DuoScene.TOAST))
        runOnMainSync{width=596;height=136}
        settle()
        checkGap(4,split=true)
        tap("1–2")
        checkGap(0,split=true)
        tap("5–6")
        checkGap(4,split=true)
        runOnMainSync{count=2}
        settle()
        checkGap(1,split=true)
        tap(duo.gap(1).scene.label)
        check(duo.overrides.keys==setOf(1,4))
        tap("恢复自动搭配")
        check(visible && duo.overrides==mapOf(4 to DuoScene.TOAST))
        runOnMainSync{count=5}
        settle()
        checkGap(4,split=true)
        tap("显示格间团子")
        check(!visible)
        inspect{check(it.find("碰杯")==null)}
        tap("显示格间团子")
        checkGap(4,split=true)
        runOnMainSync{width=220;height=350}
        settle()
        checkGap(4)
        tap("上一组")
        checkGap(3)
        tap("下一组")
        checkGap(4)
        tap("恢复自动搭配")
        check(visible && duo.overrides.isEmpty())
        checkGap(4)
    } finally {
        runOnMainSync{activity.finish()}
        waitForIdleSync()
    }
}
