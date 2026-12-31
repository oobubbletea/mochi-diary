package com.localdiary.android

import android.app.Instrumentation
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.Bitmap
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo as Node
import androidx.activity.compose.setContent
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.platform.LocalContext
import com.localdiary.android.data.Person
import java.io.File
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.*

// Never call startActivity on a chooser. Exercise the last check after real PNG encoding.
internal fun Instrumentation.verifyPrintReview() {
    val dir=File(targetContext.cacheDir,"story-cards/print-"+UUID.randomUUID()).apply {check(mkdirs())}
    val isolated=object:ContextWrapper(targetContext) {
        override fun getFilesDir()=dir
        override fun getCacheDir()=dir
    }
    val app=Instrumentation.newApplication(DiaryApplication::class.java,isolated) as DiaryApplication
    val screen=startActivitySync(Intent(targetContext,HealthDataNoticeActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as HealthDataNoticeActivity
    val context=object:ContextWrapper(screen){override fun getApplicationContext()=app}
    val day=LocalDate.of(2027,2,8)
    val row=PersonRecord("diary/demo","日记",day,1,"路上")
    val partner=Person("id","小夏",emptyList())
    val message=DiaryPiece.Conversation(0,0,1,"chat",listOf(ChatLine(false,"见面吗")),"夏夏","")
    val place=MapRecord("demo",MapKind.Diary,Place(22.0,114.0,"河边"),day,1,"","",emptyList(),null)
    val days=SharedDays(day,day,listOf(place),emptyMap(),listOf(row to message),emptyMap())
    var visible by mutableStateOf(true)
    var person by mutableStateOf(partner)
    var source by mutableStateOf(days)
    val bitmap=Bitmap.createBitmap(96,64,Bitmap.Config.ARGB_8888)
    var fileName by mutableStateOf("二月")
    val guard=java.util.concurrent.atomic.AtomicReference<PrintCheck>()
    fun find(node:Node?,label:String):Node? {
        if(node==null)return null
        if(node.text?.toString()==label || node.contentDescription?.toString()==label)return node
        for(i in 0 until node.childCount)find(node.getChild(i),label)?.let{return it}
        return null
    }
    fun await(label:String,checked:Boolean?=null):Node{
        repeat(160){
            uiAutomation.clearCache()
            var n=find(uiAutomation.rootInActiveWindow,label)
            if(checked!=null)while(n!=null && !n.isCheckable)n=n.parent
            if(n!=null && (checked==null || n.isChecked==checked))return n
            SystemClock.sleep(90)
        }
        error("Missing $label ($checked)")
    }
    val name="显示名字"
    val location="显示见面地点"
    val chat="摘录最近一段对话的开头"
    try {
        runOnMainSync {
            screen.setContent { WarmTheme {
                val checkImage=rememberPrintCheck(bitmap,fileName)
                SideEffect{guard.set(checkImage)}
                val holder=rememberSaveableStateHolder()
                if(visible)holder.SaveableStateProvider("memory") {
                    CompositionLocalProvider(LocalContext provides context) {
                        FriendshipAlbum(person,source,listOf(row),listOf(row)){}
                    }
                } else Text("暂离")
            }}
        }
        await("双人纪念册预览")
        val before=checkNotNull(guard.get())
        before()
        for(label in listOf(name,location,chat)){
            check(await(label,false).performAction(Node.ACTION_CLICK))
            await(label,true)
        }
        // No activity is listening yet. Change the preview while the picker
        // waits for onResume, then consume the pending request without launching.
        val state=androidx.lifecycle.SavedStateHandle()
        val export=runBlocking {withContext(Dispatchers.Main){
            DocumentExport(app,state).also {
                it.saveImage("二月.png",bitmap,before)
                check(it.busy && it.preparingPrint===before)
            }
        }}
        runOnMainSync {visible=false;fileName="三月"}
        await("暂离")
        runBlocking {withContext(Dispatchers.Main){
            val requests=mutableListOf<Intent>()
            val listener=launch{export.openWhenReady {requests+=it}}
            suspend fun idle(){
                withTimeout(15_000){while(export.busy)delay(10)}
                check(export.preparingPrint==null && state.get<String>("pickerFile")==null)
                check(File(dir,"pending-prints").listFiles()?.isEmpty()==true)
            }
            try{
                idle()
                check(requests.isEmpty())
                val original=PrintCheck(bitmap)
                bitmap.eraseColor(0xff67988a.toInt())
                export.saveImage("旧色.png",bitmap,original)
                idle()
                check(requests.isEmpty())
                val active=PrintCheck(bitmap)
                export.saveImage("三月.png",bitmap,active)
                export.saveImage("重复点击.png",bitmap,active)
                withTimeout(15_000){while(requests.isEmpty())delay(10)}
                check(requests.single().getStringExtra(Intent.EXTRA_TITLE)=="三月.png")
                // Once a destination has opened, changes elsewhere must not
                // silently substitute a different frame in the exported file.
                active.invalidate()
                val destination=File(dir,"story-cards/output.png").also{
                    it.parentFile?.mkdirs()
                    check(it.createNewFile())
                }
                val uri=androidx.core.content.FileProvider.getUriForFile(app,app.packageName+".cards",destination)
                bitmap.eraseColor(0xffe1e3da.toInt())
                export.finish(uri)
                idle()
                val saved=checkNotNull(android.graphics.BitmapFactory.decodeFile(destination.path))
                try {check(saved.getPixel(1,1)==0xff67988a.toInt())} finally {saved.recycle();destination.delete()}
            } finally {listener.cancelAndJoin()}
        }}
        runOnMainSync{fileName="四月"}
        for(i in 1..160) {
            if(guard.get().current)break
            SystemClock.sleep(80)
        }
        check(guard.get().current)
        val folder=File(dir,"story-cards")
        val stale=runCatching {runBlocking {app.shareImage(bitmap){ before() }}}
        check(stale.exceptionOrNull() is CardChanged && folder.isDirectory && folder.listFiles()?.isEmpty()==true)
        var accepted=false
        runBlocking {app.shareImage(bitmap){intent->
            guard.get().invoke()
            accepted=intent.action==Intent.ACTION_CHOOSER
        }}
        check(accepted && folder.listFiles()?.size==1)
        runOnMainSync {visible=true}
        await(name,true);await(location,true);await(chat,true)
        runOnMainSync {source=days.copy(talks=listOf(row to message.copy(messages=listOf(ChatLine(false,"改过的对话")))))}
        await(chat,false);await(name,true);await(location,true)
        runOnMainSync {source=source.copy(places=listOf(place.copy(point=place.point.copy(name="公园"))))}
        await(location,false);await(name,true)
        runOnMainSync {person=partner.copy(id="different")}
        await(name,false)
        check(await(name,false).performAction(Node.ACTION_CLICK))
        await(name,true)
        runOnMainSync {person=person.copy(name="小满")}
        await(name,false)
        await("双人纪念册预览")
    } finally {
        runOnMainSync {screen.finish()}
        waitForIdleSync()
        bitmap.recycle()
        dir.deleteRecursively()
    }
}
