package com.localdiary.android

import android.app.Activity
import android.app.Application
import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.inspector.WindowInspector
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModelProvider
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.LocalDate
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.*

/** No real picker or user photos. The accepted JPEG goes only to the test app's private cache. */
internal fun Instrumentation.verifyCompareCardPrivacy() {
    val app=targetContext.applicationContext as DiaryApplication
    check(app.packageName.endsWith(".daycheck"))
    val day=LocalDate.of(2027,3,19)
    val other=day.plusDays(483)
    fun photo(w:Int,h:Int,color:Long)=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888).apply{eraseColor(color.toInt())}
    val a=photo(192,256,0xffa0c4ba)
    val b=photo(216,162,0xffabbbcf)
    val blank=comparisonPostcard(a,b,null,null,true)
    fun Bitmap.jpeg()=ByteArrayOutputStream().also{writePostcard(it)}.toByteArray()
    val expected=blank.jpeg()
    val tag=UUID.randomUUID().toString()
    val screen=AtomicReference<HealthDataNoticeActivity?>()
    val calls=AtomicInteger()
    val refuse=AtomicInteger(1)
    var compact by mutableStateOf(true)
    var checked by mutableStateOf(true)
    val picker=AtomicReference<Intent?>()
    val listenerScope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    val host=object:Application.ActivityLifecycleCallbacks {
        override fun onActivityPostCreated(activity:Activity,state:Bundle?) {
            if(activity !is HealthDataNoticeActivity || activity.intent.getStringExtra("card-test")!=tag)return
            screen.set(activity)
            activity.setContent {
                WarmTheme {
                    if(compact) {
                        BoxWithConstraints(Modifier.fillMaxSize().systemBarsPadding(),contentAlignment=Alignment.Center){
                            val scale=minOf(constraints.maxWidth/560f,constraints.maxHeight/134f)
                            CompositionLocalProvider(LocalDensity provides Density(scale,2f)){
                                Box(Modifier.size(560.dp,134.dp).background(CardPaper)){
                                    CompareCardBody(blank,true,checked,false){checked=it}
                                }
                            }
                        }
                    } else CompareCard(a,b,day,other,valid={calls.incrementAndGet()!=refuse.get()}){}
                }
            }
        }
        override fun onActivityCreated(a:Activity,s:Bundle?){}
        override fun onActivityStarted(a:Activity){}
        override fun onActivityResumed(a:Activity){}
        override fun onActivityPaused(a:Activity){}
        override fun onActivityStopped(a:Activity){}
        override fun onActivitySaveInstanceState(a:Activity,s:Bundle){}
        override fun onActivityDestroyed(a:Activity){}
    }
    fun await(label:String,ready:()->Boolean){
        repeat(160) {
            var ok=false
            var error:Throwable?=null
            runOnMainSync{error=runCatching{ok=ready()}.exceptionOrNull()}
            error?.let{throw it}
            if(ok)return
            SystemClock.sleep(80)
        }
        error("Timed out: $label")
    }
    fun root(view:View):RootForTest? {
        if(view is RootForTest)return view
        if(view is ViewGroup)for(i in 0 until view.childCount)root(view.getChildAt(i))?.let{return it}
        return null
    }
    fun node(label:String):SemanticsNode? {
        for(view in WindowInspector.getGlobalWindowViews().asReversed()){
            if(!view.isShown || view.context.packageName!=app.packageName)continue
            val owner=root(view)?.semanticsOwner ?: continue
            owner.getAllSemanticsNodes(true).firstOrNull{n->
                !n.boundsInWindow.isEmpty && (label in n.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() ||
                    n.config.getOrNull(SemanticsProperties.Text)?.any{it.text==label}==true)
            }?.let{return it}
        }
        return null
    }
    fun tap(label:String)=await(label){
        val n=node(label) ?: return@await false
        !n.config.contains(SemanticsProperties.Disabled) &&
            n.config.getOrNull(SemanticsActions.OnClick)?.action?.invoke()==true
    }
    fun preview(enabled:Boolean)=await("preview dates=$enabled"){
        val toggle=node("显示日期") ?: return@await false
        val mode=if(enabled)ToggleableState.On else ToggleableState.Off
        toggle.config.getOrNull(SemanticsProperties.ToggleableState)==mode && node("明信片预览")!=null
    }
    fun recreate(){
        val old=checkNotNull(screen.get())
        runOnMainSync{old.recreate()}
        await("recreation"){old.isDestroyed && screen.get()!==old}
        preview(false)
    }
    val folder=File(app.cacheDir,"story-cards").apply{mkdirs()}
    val destination=File.createTempFile("compare-",".jpg",folder)
    app.registerActivityLifecycleCallbacks(host)
    try {
        // Exact pixels catch both heading leaks ("same day" and the gap) and stray captions.
        for((first,last) in listOf(day to other,day to day,null to day,day to null)){
            val hidden=comparisonPostcard(a,b,first,last,false)
            try {check(blank.sameAs(hidden) && hidden.jpeg().contentEquals(expected))} finally {hidden.recycle()}
        }
        val shown=comparisonPostcard(a,b,day,other,true)
        try {check(shown.height>blank.height && !shown.jpeg().contentEquals(expected))} finally {shown.recycle()}
        startActivitySync(Intent(app,HealthDataNoticeActivity::class.java)
            .putExtra("card-test",tag).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        preview(true)
        await("short split"){
            val image=node("明信片预览")?.boundsInWindow ?: return@await false
            val toggle=node("显示日期")?.boundsInWindow ?: return@await false
            image.right<=toggle.left && image.height>toggle.height
        }
        tap("显示日期")
        preview(false)
        runOnMainSync{compact=false}
        preview(true)
        tap("显示日期")
        preview(false)
        recreate()
        lateinit var export:DocumentExport
        runOnMainSync{
            export=ViewModelProvider(checkNotNull(screen.get()))[DocumentExport::class.java]
            listenerScope.launch{export.openWhenReady{picker.set(it)}}
        }
        // Reject a changed source first at tap, then while preparing the private file.
        tap("保存明信片")
        await("preflight refused"){calls.get()==1 && !export.busy}
        check(picker.get()==null)
        refuse.set(3)
        tap("保存明信片")
        await("second validation refused"){calls.get()==3 && !export.busy}
        check(picker.get()==null)
        // A new review with the same privacy choice can be accepted.
        recreate()
        tap("保存明信片")
        await("picker intercepted"){picker.get()!=null}
        val request=checkNotNull(picker.get())
        check(request.action==Intent.ACTION_CREATE_DOCUMENT && request.type=="image/jpeg")
        check(request.getStringExtra(Intent.EXTRA_TITLE)=="今昔明信片.jpg" && calls.get()==5)
        refuse.set(6)
        // The confirmed target must use the already-reviewed bytes, even if the page goes away.
        runOnMainSync{compact=true}
        await("editor disposed"){node("保存明信片")==null}
        val uri=FileProvider.getUriForFile(app,app.packageName+".cards",destination)
        runOnMainSync{export.finish(uri)}
        await("JPEG finished"){!export.busy}
        check(calls.get()==5 && destination.readBytes().contentEquals(expected))
    } finally {
        app.unregisterActivityLifecycleCallbacks(host)
        runOnMainSync{listenerScope.cancel();screen.get()?.finish()}
        waitForIdleSync()
        destination.delete()
        listOf(a,b,blank).forEach{it.recycle()}
    }
}
