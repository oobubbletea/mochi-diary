package com.localdiary.android

import android.accessibilityservice.AccessibilityService
import android.app.Instrumentation
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo as Node
import androidx.activity.compose.setContent
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.room.Room
import com.localdiary.android.data.DiaryDatabase
import com.localdiary.android.data.Visit
import java.time.LocalDate
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.runBlocking

// Only synthetic input, an in-memory database and the calendar's full-screen host.
internal fun Instrumentation.verifyVisitEditing() {
    val app = targetContext.applicationContext as DiaryApplication
    val day = LocalDate.now().minusDays(1).toEpochDay()
    val original = Visit("editing",day-1,"最初的记录",selfRecorded=true,ongoing=true)
    val mounted = mutableStateOf(true)
    val active = mutableStateOf(true)
    val gate = AtomicReference<CountDownLatch?>()
    val executor = Executors.newFixedThreadPool(2)
    val db = Room.inMemoryDatabaseBuilder(targetContext,DiaryDatabase::class.java)
        .setQueryExecutor { task ->
            executor.execute {
                gate.get()?.await(30,TimeUnit.SECONDS)
                task.run()
            }
        }.build()
    val dao = db.personal()
    val screen = startActivitySync(Intent(targetContext,MainActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
    fun find(node: Node?, label: String?): Node? {
        if (node==null) return null
        if (if (label==null) node.isEditable else node.text?.toString()==label ||
                node.contentDescription?.toString()==label) return node
        for (i in 0 until node.childCount) find(node.getChild(i),label)?.let { return it }
        return null
    }
    fun await(label: String?): Node {
        repeat(140) {
            uiAutomation.clearCache()
            val root=uiAutomation.rootInActiveWindow?.takeIf { it.packageName?.toString()==targetContext.packageName }
            find(root,label)?.let { return it }
            SystemClock.sleep(100)
        }
        error("Missing visit control $label")
    }
    fun hidden(vararg labels: String) {
        uiAutomation.clearCache()
        val root = checkNotNull(uiAutomation.rootInActiveWindow)
        for (label in labels) check(find(root,label)==null) { "Unexpected visit field $label" }
    }
    fun tap(label: String) {
        var node=await(label)
        while (!node.isClickable) node=node.parent ?: error("Not clickable $label")
        check(node.performAction(Node.ACTION_CLICK))
        SystemClock.sleep(350)
    }
    fun fill(text: String) {
        check(await(null).performAction(Node.ACTION_SET_TEXT,Bundle().apply {
            putCharSequence(Node.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,text)
        }))
        await(text)
    }
    fun systemBack() {
        check(uiAutomation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK))
        SystemClock.sleep(450)
    }
    fun reopen() {
        runBlocking { db.restorePersonal(db.trash().expired(Long.MAX_VALUE).single()) }
        runOnMainSync { active.value=true }
        await("编辑身体情况")
    }
    try {
        runBlocking { dao.save(original) }
        runOnMainSync {
            screen.setContent {
                WarmTheme {
                    CompositionLocalProvider(LocalAnnualDatabase provides db) {
                        if (!active.value) Text("已返回日历")
                        else JournalFullScreen({ error("Bypassed visit navigation") },canDismiss=false,background=Paper) {
                            val holder=rememberSaveableStateHolder()
                            if (!mounted.value) Text("页面已暂停")
                            else holder.SaveableStateProvider("visit") {
                                VisitScreen(app,original.id,day) { active.value=false }
                            }
                        }
                    }
                }
            }
        }
        tap("补记当天")
        val entered="等待后继续填写"
        fill(entered)
        runOnMainSync { mounted.value=false }
        await("页面已暂停")
        val delayFirstRead=CountDownLatch(1)
        gate.set(delayFirstRead)
        try {
            runOnMainSync { mounted.value=true }
            await("正在读取健康记录")
            systemBack()
            await("正在读取健康记录")
            hidden("返回",original.note,entered)
        } finally { gate.getAndSet(null)?.countDown() }
        await(entered)
        tap("返回")
        tap("继续编辑")
        tap("保存当天补记")
        await("编辑当天")
        val saved=runBlocking { checkNotNull(dao.visit(original.id)) }
        check(saved.daily.single().let { it.day==day && it.symptoms==entered })

        // A different window removes the parent while a daily edit is open.
        tap("编辑当天")
        val dailyEdit="另一个窗口移除前写下的内容"
        fill(dailyEdit)
        runBlocking { db.recycle(saved) }
        val removed="原记录已移除，无法保存这次修改。"
        await(removed)
        await(dailyEdit)
        hidden(entered,original.note,"保存当天补记","更多操作")
        systemBack()
        await("还没保存")
        tap("继续编辑")
        await(dailyEdit)
        tap("返回")
        tap("放弃修改")
        await("已返回日历")
        check(runBlocking { dao.visit(original.id) }==null)
        reopen()
        check(runBlocking { dao.visit(original.id) }==saved)

        // An edit must never become a new record or overwrite the new revision.
        tap("编辑身体情况")
        val mainEdit="这次未保存的输入"
        fill(mainEdit)
        val replacement=saved.copy(note="其他窗口写入的内容")
        runBlocking { dao.save(replacement) }
        await("原记录已变动，无法保存这次修改。")
        await(mainEdit)
        hidden(replacement.note,entered,"保存身体情况","更多操作")
        runBlocking { db.recycle(replacement) }
        await(removed)
        runOnMainSync { mounted.value=false }
        await("页面已暂停")
        runOnMainSync { mounted.value=true }
        await(removed)
        await(mainEdit)
        systemBack()
        tap("放弃修改")
        await("已返回日历")
        reopen()
        check(runBlocking { dao.allVisits() }==listOf(replacement))

        // A local delete still returns normally without a second discard prompt.
        tap("编辑身体情况")
        tap("更多操作")
        tap("删除这次身体情况")
        tap("删除")
        await("已返回日历")
        check(runBlocking { dao.allVisits().isEmpty() })
    } finally {
        gate.getAndSet(null)?.countDown()
        runOnMainSync { screen.finish() }
        waitForIdleSync()
        db.close()
        executor.shutdownNow()
    }
}
