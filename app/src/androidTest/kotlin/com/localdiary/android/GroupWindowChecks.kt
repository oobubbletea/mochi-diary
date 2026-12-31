package com.localdiary.android

import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.*

// Exercise the same editor above a simulated IME without changing device settings.
internal fun Instrumentation.verifyGroupWindow() {
    val app = targetContext.applicationContext as DiaryApplication
    check(app.packageName.endsWith(".daycheck"))
    val screen = startActivitySync(Intent(app, HealthDataNoticeActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as HealthDataNoticeActivity
    val members = List(12) { ChatMember("person-$it", "骑车的朋友 ${it+1}") } + ChatMember("final", "阿禾")
    val lines = List(100) { ChatLine(false, "海边见！", members.first()) }
    val scope = CoroutineScope(Dispatchers.Main + Job())
    val draft = ChatDraft("海边散步", "微信", lines, "带上相机", true, members)
    var edit by mutableStateOf(ConversationSession(scope, null, draft, ChatHints()))
    var result: List<ChatLine>? = null
    data class Size(val w:Int, val h:Int, val scale:Float)
    var viewport by mutableStateOf(Size(288, 370, 2f))
    var measured: Size? = null
    var density = 0f
    val frame = android.graphics.Rect()
    fun root(v: View): RootForTest? {
        if (v is RootForTest) return v
        if (v is ViewGroup) for (i in 0 until v.childCount) root(v.getChildAt(i))?.let { return it }
        return null
    }
    fun List<SemanticsNode>.findLabel(s:String) = firstOrNull {
        // A message caption can have the same name as the speaker control.
        ((s != "阿禾" && s != "我") || it.config.getOrNull(SemanticsProperties.Selected) != null) &&
            !it.boundsInWindow.isEmpty && (s in it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() ||
            it.config.getOrNull(SemanticsProperties.Text)?.any { text -> text.text == s } == true)
    }
    fun waitFor(label: String, ready: List<SemanticsNode>.() -> Boolean) {
        val deadline = SystemClock.uptimeMillis()+25_000
        while(SystemClock.uptimeMillis() < deadline) {
            var ok=false
            var failure:Throwable?=null
            runOnMainSync {
                failure=runCatching {
                    val tree = root(screen.window.decorView)?.semanticsOwner ?: return@runCatching
                    ok = measured == viewport && tree.getAllSemanticsNodes(true).ready()
                }.exceptionOrNull()
            }
            failure?.let { throw it }
            if(ok) return
            SystemClock.sleep(100)
        }
        val layout=mutableListOf("density=$density measured=$measured")
        runOnMainSync {
            val nodes=root(screen.window.decorView)?.semanticsOwner?.getAllSemanticsNodes(true).orEmpty()
            for (s in listOf("我","阿禾","记下","消息文字","群聊名称","对话场景","聊天记录","选择或新建对话人物","插入日记","编辑这句话")) {
                val n=nodes.findLabel(s) ?: continue
                layout+="$s ${n.boundsInWindow} size=${n.size} selected=${n.config.getOrNull(SemanticsProperties.Selected)} focus=${n.config.getOrNull(SemanticsProperties.Focused)}"
            }
        }
        error("未等到 $label，窗口 $viewport $layout")
    }
    fun tap(label: String) {
        var bounds = Rect.Zero
        waitFor(label) {
            val n = findLabel(label) ?: return@waitFor false
            bounds = n.boundsInWindow
            n.config.getOrNull(SemanticsActions.OnClick) != null &&
                bounds.width >= density*34 && bounds.height >= density*32
        }
        val time = SystemClock.uptimeMillis()
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val e = MotionEvent.obtain(time, SystemClock.uptimeMillis(), action, bounds.center.x, bounds.center.y, 0)
            try { runOnMainSync { screen.window.decorView.dispatchTouchEvent(e) } } finally { e.recycle() }
            SystemClock.sleep(55)
        }
    }
    fun checkControls(selected:String, focused:Boolean, withTitle:Boolean=true) {
        waitFor("可见的发言人和编辑区 $selected") {
            val person = findLabel(selected) ?: return@waitFor false
            if (person.config.getOrNull(SemanticsProperties.Selected) != true ||
                person.boundsInWindow.width + 2 < person.size.width) return@waitFor false
            if(selected!="我") {
                val self=findLabel("我") ?: return@waitFor false
                if(self.boundsInWindow.width + 2 < self.size.width ||
                    person.boundsInWindow.right > self.boundsInWindow.left + 1f) return@waitFor false
            }
            val field = findLabel("消息文字") ?: return@waitFor false
            if (focused && field.config.getOrNull(SemanticsProperties.Focused) != true) return@waitFor false
            val labels = listOf(selected, "记下", "消息文字", "聊天记录") +
                if (withTitle) listOf("群聊名称", "对话场景", "选择或新建对话人物", "插入日记") else emptyList()
            // Both text fields and the leading control share exact edges. Compare
            // painted pixels, not float transforms through nested scroll containers.
            val boxes = labels.map {
                val b = findLabel(it)?.boundsInWindow ?: return@waitFor false
                android.graphics.Rect(b.left.roundToInt(),b.top.roundToInt(),b.right.roundToInt(),b.bottom.roundToInt())
            }
            if (boxes[2].height() < (density * 40).roundToInt() || boxes[2].width() < (density * 80).roundToInt() ||
                boxes[3].height() < (density*66).roundToInt())
                return@waitFor false
            if (withTitle && abs(boxes[4].exactCenterX() - boxes[3].exactCenterX())>2) return@waitFor false
            boxes.indices.all { i -> (0 until i).none { j -> android.graphics.Rect.intersects(boxes[i], boxes[j]) } }
        }
    }
    fun reviewPeople(typing:Boolean) {
        tap("选择或新建对话人物")
        fun finish(node: AccessibilityNodeInfo?): Boolean {
            if (node == null) return false
            if (node.contentDescription?.toString() == "完成选择") {
                var action: AccessibilityNodeInfo? = node
                while (action != null) {
                    if (action.isClickable && action.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
                    action = action.parent
                }
            }
            return (0 until node.childCount).any { finish(node.getChild(it)) }
        }
        val deadline = SystemClock.uptimeMillis()+25_000
        while (true) {
            uiAutomation.clearCache()
            val root = uiAutomation.rootInActiveWindow?.takeIf { it.packageName?.toString()==app.packageName }
            if (finish(root)) break
            check(SystemClock.uptimeMillis() < deadline) { "找不到对话人物确认按钮" }
            SystemClock.sleep(120)
        }
        waitFor("返回原来的输入状态") {
            val field = findLabel("消息文字") ?: return@waitFor false
            screen.hasWindowFocus() && field.config.getOrNull(SemanticsProperties.Focused)==typing
        }
    }
    fun shot(tag:String) {
        SystemClock.sleep(450)
        val deadline=SystemClock.uptimeMillis()+15_000
        while (true) {
            uiAutomation.clearCache()
            if (uiAutomation.rootInActiveWindow?.packageName?.toString()==app.packageName) break
            check(SystemClock.uptimeMillis()<deadline) { "独立应用不在前台" }
            SystemClock.sleep(120)
        }
        val image = checkNotNull(uiAutomation.takeScreenshot())
        try {
            val crop = Bitmap.createBitmap(image, frame.left, frame.top, frame.width(), frame.height())
            try {
                File(app.cacheDir,"group-$tag.png").outputStream().use {
                    check(crop.compress(Bitmap.CompressFormat.PNG,100,it))
                }
            } finally { if(crop!==image) crop.recycle() }
        } finally { image.recycle() }
    }
    try {
        runOnMainSync {
            screen.window.addFlags(WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM)
            screen.setContent {
                BoxWithConstraints(Modifier.fillMaxSize().systemBarsPadding(),contentAlignment=Alignment.Center) {
                    val size=viewport
                    val factor=minOf(constraints.maxWidth.toFloat()/size.w,constraints.maxHeight.toFloat()/size.h)
                    CompositionLocalProvider(LocalDensity provides Density(factor,size.scale)) {
                        WarmTheme {
                            Box(Modifier.size(size.w.dp,size.h.dp).background(CardPaper).onGloballyPositioned {
                                val pos=it.positionOnScreen()
                                val x=pos.x.roundToInt()
                                val y=pos.y.roundToInt()
                                frame.set(x,y,x+it.size.width,y+it.size.height)
                                density=factor
                                measured=size
                            }) {
                                key(edit) {
                                    ConversationPage(edit,app.photos,null,{},{}) { saved,_,_,_ -> result=saved }
                                }
                            }
                        }
                    }
                }
            }
        }
        checkControls("我",false)
        shot("large")
        reviewPeople(false)
        tap("消息文字")
        checkControls("我",true)
        reviewPeople(true)
        runOnMainSync { viewport=Size(480,224,1.5f) }
        checkControls("我",true)
        waitFor("切换发言人后立即确认") {
            val choose=findLabel("阿禾")?.config?.getOrNull(SemanticsActions.OnClick)?.action ?: return@waitFor false
            val send=findLabel("插入日记")?.config?.getOrNull(SemanticsActions.OnClick)?.action ?: return@waitFor false
            check(choose() && send())
            check(result?.last()==ChatLine(false,draft.input,members.last())) { "未采用刚刚选中的发言人" }
            result=null
            true
        }
        checkControls("阿禾",true)
        tap("我")
        checkControls("我",true)
        tap("阿禾")
        checkControls("阿禾",true)
        val full = "带上相机\n还有那卷没拍完的胶卷"
        waitFor("多行输入") {
            findLabel("消息文字")?.config?.getOrNull(SemanticsActions.SetText)?.action?.invoke(AnnotatedString(full))==true
        }
        waitFor("编辑内容更新") { edit.input.value==full }
        shot("wide")
        runOnMainSync { viewport=Size(480,150,1.5f) }
        checkControls("阿禾",true,withTitle=false)
        tap("记下")
        waitFor("正确的发言人") { edit.input.value.isEmpty() && edit.lines.value.last()==ChatLine(false,full,members.last()) }
        runOnMainSync { viewport=Size(288,440,2f) }
        checkControls("阿禾",true)
        tap("插入日记")
        waitFor("对话插入") { result==lines+ChatLine(false,full,members.last()) }
        runOnMainSync {
            val unfinished=lines.toMutableList().apply { this[86]=ChatLine(false,"",members.last()) }
            edit=ConversationSession(scope,null,draft.copy(lines=unfinished,input=""),ChatHints())
        }
        waitFor("第 87 句未写完的消息") {
            val field=findLabel("编辑这句话") ?: return@waitFor false
            field.config.getOrNull(SemanticsProperties.Focused)==true &&
                field.config.getOrNull(SemanticsActions.SetText)?.action?.invoke(AnnotatedString("地铁口见"))==true
        }
        waitFor("原位置、原发言人") { edit.lines.value[86]==ChatLine(false,"地铁口见",members.last()) }
    } finally {
        runOnMainSync { screen.finish() }
        scope.cancel()
    }
}
