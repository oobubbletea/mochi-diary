package com.localdiary.android

import android.app.Instrumentation
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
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
import kotlinx.coroutines.*
import java.io.File
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

// Use a static activity as a host. No journal, contacts, system picker or OCR engine.
internal fun Instrumentation.verifyCompactChat() {
    val activity=startActivitySync(Intent(targetContext,HealthDataNoticeActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as HealthDataNoticeActivity
    val dir=File(targetContext.cacheDir,"sample-"+UUID.randomUUID())
    val files=LocalPhotos(object:ContextWrapper(targetContext) {
        override fun getFilesDir()=dir
        override fun getSharedPreferences(name:String,mode:Int)=super.getSharedPreferences(dir.name,mode)
    })
    val scope=CoroutineScope(Dispatchers.Unconfined+Job())
    val frame=android.graphics.Rect()
    fun root(view:View):RootForTest? {
        if(view is RootForTest)return view
        if(view is ViewGroup)for(i in 0 until view.childCount)root(view.getChildAt(i))?.let{return it}
        return null
    }
    fun settle(){waitForIdleSync();SystemClock.sleep(300);waitForIdleSync()}
    fun show(width:Int,height:Int,scale:Float,title:String,actions:@Composable ()->Unit,
             body:@Composable ColumnScope.()->Unit) {
        val ready=CountDownLatch(1)
        runOnMainSync {
            activity.setContent {
                key(width,height,scale){
                    BoxWithConstraints(Modifier.fillMaxSize().systemBarsPadding(),contentAlignment=Alignment.Center){
                        val density=minOf(constraints.maxWidth.toFloat()/width,constraints.maxHeight.toFloat()/height)
                        CompositionLocalProvider(LocalDensity provides Density(density,scale)){
                            WarmTheme {
                                Column(Modifier.size(width.dp,height.dp).background(CardPaper).onGloballyPositioned {
                                    val pos=it.positionOnScreen()
                                    val x=pos.x.roundToInt()
                                    val y=pos.y.roundToInt()
                                    frame.set(x,y,x+it.size.width,y+it.size.height)
                                    ready.countDown()
                                }){
                                    CenteredBar(Modifier.padding(horizontal=12.dp,vertical=6.dp).heightIn(min=52.dp),
                                        leading={IconButton({}){JournalIcon(JournalIcons.Back,"返回",Modifier.size(22.dp))}},
                                        trailing={actions()}){BarTitle(title)}
                                    Column(Modifier.fillMaxWidth().weight(1f).padding(start=20.dp,end=20.dp,top=8.dp,bottom=12.dp),
                                        verticalArrangement=Arrangement.spacedBy(12.dp),content=body)
                                }
                            }
                        }
                    }
                }
            }
        }
        check(ready.await(10,TimeUnit.SECONDS))
        settle()
    }
    fun shot(name:String) {
        val screen=checkNotNull(uiAutomation.takeScreenshot())
        try {
            val area=Bitmap.createBitmap(screen,frame.left,frame.top,frame.width(),frame.height())
            try {
                File(targetContext.cacheDir,"chat-$name.png").outputStream().use{
                    check(area.compress(Bitmap.CompressFormat.PNG,100,it))
                }
            } finally {if(area!==screen)area.recycle()}
        } finally {screen.recycle()}
    }
    fun inspect(checks:(SemanticsOwner)->Unit){
        var failure:Throwable?=null
        runOnMainSync {failure=runCatching{checks(checkNotNull(root(activity.window.decorView)).semanticsOwner)}.exceptionOrNull()}
        failure?.let{throw it}
    }
    fun SemanticsNode.has(label:String)=label in config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() ||
        config.getOrNull(SemanticsProperties.Text)?.any{it.text==label}==true
    fun tap(label:String){
        inspect{owner->
            val nodes=owner.getAllSemanticsNodes(true).filter{it.has(label) && it.boundsInRoot.height>0}
            val node=checkNotNull(nodes.minByOrNull{it.boundsInRoot.top}){"Missing $label"}
            check(node.config[SemanticsActions.OnClick].action!!.invoke())
        }
        settle()
    }
    try {
        val names=listOf("周末骑行的阿禾","海边看云的小夏")
        val lines=List(80){ChatLine(false,when(it){
            0->"周六早上在东门碰头吧"
            1->"在桥边等你们"
            2->"我带上相机"
            else->"第 ${it+1} 句"
        })}
        val speakers=List(21){i->ScanSpeaker(names.getOrNull(i) ?: "朋友 $i",null,
            if(i==0)(0 until 60).toList() else listOf(59+i))}
        val selection=SpeakerReview(ChatScan(lines,speakers))
        val assigned=selection.guests.toMutableList().apply{this[0]=ChatMember("a","林禾（摄影社）")}
        val list=LazyListState()
        val avatar=checkNotNull(ChatAvatarKey.fromGrid(IntArray(100){if(it%2==0)Color.BLUE else Color.WHITE}))
        fun showReview(scale:Float){
            show(320,564,scale,"确认发言人",{ConfirmAction("确认发言人并继续") {}}){
                SpeakerReviewList(selection,list,assigned,List(21){if(it==0)"a" to names[0] else null},
                    List(21){if(it==0)"a" to avatar else null})
            }
        }
        showReview(1f)
        shot("review-narrow")
        showReview(1.5f)
        shot("review-large")
        inspect{owner->
            val nodes=owner.getAllSemanticsNodes(false)
            for(label in listOf(names[0],assigned[0].name,"关联人物")){
                val node=nodes.first{it.has(label)}
                val layouts=mutableListOf<TextLayoutResult>()
                check(node.config[SemanticsActions.GetTextLayoutResult].action!!.invoke(layouts))
                check(!layouts.single().isLineEllipsized(0)){label}
            }
        }
        tap("记住这个头像")
        check(selection.skippedAvatars.value==listOf(0) && selection.skipped.value.isEmpty())
        tap("查看 60 句")
        shot("review-expanded")
        inspect{owner->check(owner.getAllSemanticsNodes(false).none{it.has("第 60 句")})}
        tap(lines[1].text)
        check(selection.single.intValue==1 && selection.choosing.intValue==0)
        runOnMainSync { list.requestScrollToItem(80) }
        settle()
        tap("关联发言人 21")
        check(selection.choosing.intValue==20)

        val folder=File(dir,"photos").apply{check(mkdirs())}
        val refs=List(8){i->
            val id=UUID.randomUUID().toString()
            val sample=groupSample(dark=i%2==1)
            try {
                File(folder,id).outputStream().use{sample.compress(Bitmap.CompressFormat.PNG,100,it)}
            } finally {sample.recycle()}
            id
        }
        val edit=ConversationSession(scope,null,null,ChatHints())
        edit.recognize(refs){if(it==refs[3])throw java.io.IOException() else ChatScan(listOf(ChatLine(true,"好")),emptyList())}
        check(edit.failedIndex==3)
        var preview=""
        var added=false
        var started=false
        show(548,236,1.5f,"按聊天顺序排列",{ScreenshotOrderActions(true,{added=true},{started=true})}){
            ScreenshotOrderList(files,edit,true,{added=true}){preview=it}
        }
        shot("order-short")
        tap("放大第4张截图")
        check(preview==refs[3])
        tap("下移")
        check(edit.failedIndex==4 && edit.ordering[4]==refs[3])
        tap("添加截图")
        tap("开始识别")
        check(added && started)
    } finally {
        runOnMainSync{activity.finish()}
        scope.cancel()
        targetContext.deleteSharedPreferences(dir.name)
        dir.deleteRecursively()
    }
}
