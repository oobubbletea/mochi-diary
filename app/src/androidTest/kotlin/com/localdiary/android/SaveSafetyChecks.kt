package com.localdiary.android

import android.app.Instrumentation
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo as Node
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import com.localdiary.android.data.DiaryEntry
import com.localdiary.android.data.RecordComment
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import java.time.LocalDate
import java.util.UUID

internal fun Instrumentation.verifySaveSafety() {
    val app=targetContext.applicationContext as DiaryApplication
    val activity=startActivitySync(Intent(targetContext,MainActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
    fun find(n:Node?,label:String):Node? {
        if(n==null)return null
        if(n.text?.toString()==label || n.contentDescription?.toString()==label)return n
        for(i in 0 until n.childCount)find(n.getChild(i),label)?.let{return it}
        return null
    }
    fun await(label:String):Node {
        repeat(60) {
            uiAutomation.clearCache()
            find(uiAutomation.rootInActiveWindow,label)?.let{return it}
            SystemClock.sleep(100)
        }
        error("Missing $label")
    }
    fun tap(label:String) {
        var n=await(label)
        while(!n.isClickable)n=n.parent?:error("Not clickable $label")
        check(n.performAction(Node.ACTION_CLICK));SystemClock.sleep(250)
    }
    fun editable(n:Node?):Node? {
        if(n==null)return null
        if(n.isEditable)return n
        for(i in 0 until n.childCount)editable(n.getChild(i))?.let{return it}
        return null
    }
    fun type(text:String) {
        var field:Node?=null
        repeat(60) {
            if(field==null) {
                uiAutomation.clearCache()
                field=editable(uiAutomation.rootInActiveWindow)
                if(field==null)SystemClock.sleep(100)
            }
        }
        val n=field?:error("No input")
        check(n.performAction(Node.ACTION_SET_TEXT,Bundle().apply {
            putCharSequence(Node.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,text)
        }))
        SystemClock.sleep(250)
    }
    fun show(content:@Composable ()->Unit) {
        runOnMainSync {activity.setContent {WarmTheme {
            Column(Modifier.fillMaxSize().background(Paper).safeDrawingPadding()) {content()}
        }}}
        SystemClock.sleep(750)
    }
    val id="save-safety-"+UUID.randomUUID()
    try {
        // A deliberately blocked write makes repeated taps and dismissal deterministic.
        var attempts=0
        var closed=false
        var gate=CompletableDeferred<Unit>()
        lateinit var operation:SaveOperation
        lateinit var submit:()->Unit
        show {
            val write=rememberSaveOperation()
            operation=write
            var body by remember {mutableStateOf("输入必须保留")}
            submit={write.run {
                attempts++
                gate.await()
                if(attempts==1) error("Injected disk write failure")
                closed=true
            }}
            JournalFormSheet("保存保护测试",{closed=true},actions={
                ConfirmAction("测试保存",!write.busy,submit)
            },canDismiss=!write.busy) {
                RecordInput(body,{body=it},"输入内容",Modifier.fillMaxWidth(),enabled=!write.busy)
                write.error?.let {Text(it)}
            }
        }
        runOnMainSync {submit();submit()}
        SystemClock.sleep(400)
        check(attempts==1 && operation.busy)
        sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        SystemClock.sleep(500)
        check(!closed)
        await("保存保护测试")
        val title=await("保存保护测试")
        val rect=android.graphics.Rect().also {title.getBoundsInScreen(it)}
        uiAutomation.executeShellCommand("input swipe ${rect.centerX()} ${rect.centerY()} ${rect.centerX()} 2300 400").close()
        SystemClock.sleep(800)
        check(!closed)
        await("保存保护测试")
        runOnMainSync {gate.complete(Unit)}
        await("未能保存，输入已保留，请重试")
        await("输入必须保留")
        check(!operation.busy)
        runOnMainSync {gate=CompletableDeferred();submit();submit()}
        SystemClock.sleep(200)
        check(attempts==2)
        runOnMainSync {gate.complete(Unit)}
        SystemClock.sleep(300)
        check(closed && operation.error==null && !operation.busy)

        // Exercise the actual comment editor against one disposable record.
        val comment=RecordComment("original","2026-12-11T09:00+08:00[Asia/Shanghai]","原来的评论")
        runBlocking {app.database.diaries().save(DiaryEntry(id,LocalDate.of(2026,12,11).toEpochDay(),1,"","保留正文",comments=listOf(comment)))}
        show {
            val entries by app.database.diaries().observeAll().collectAsState(initial=emptyList())
            RecordComments(id,true,entries.find {it.id==id}?.comments.orEmpty())
        }
        tap("编辑评论")
        type("修改后的评论")
        SystemClock.sleep(500)
        uiAutomation.takeScreenshot()!!.let { image ->
            java.io.File(app.cacheDir,"comment-editor.png").outputStream().use {
                image.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)
            }
            image.recycle()
        }
        tap("保存评论")
        await("修改后的评论")
        check(runBlocking {app.database.diaries().find(id)!!.comments.single()}==comment.copy(text="修改后的评论"))
        tap("编辑评论")
        tap("更多操作")
        tap("删除评论")
        tap("取消")
        check(runBlocking {app.database.diaries().find(id)!!.comments.size}==1)
        tap("更多操作")
        tap("删除评论")
        tap("删除")
        SystemClock.sleep(500)
        check(runBlocking {app.database.diaries().find(id)!!.comments.isEmpty()})
        tap("写评论")
        type("重新写一条")
        tap("保存评论")
        await("重新写一条")
        check(runBlocking {app.database.diaries().find(id)!!.markdown}=="保留正文")
    } finally {
        runOnMainSync {activity.finish()}
        runBlocking {app.database.diaries().delete(id)}
    }
}
