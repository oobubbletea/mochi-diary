package com.localdiary.android

import android.app.Instrumentation
import android.content.Intent
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo as Node
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.localdiary.android.data.DiaryEntry
import com.localdiary.android.data.Keepsake
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicReference

// Use the public accessibility actions rather than a fixed press coordinate.
internal fun Instrumentation.verifyCollectionGestures() {
    val screen = startActivitySync(Intent(targetContext, MainActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
    val photos = (screen.application as DiaryApplication).photos
    val diary = DiaryEntry("gesture", LocalDate.now().minusDays(5).toEpochDay(), 1, "", "雨后散步")
    val records = revisitRecords(listOf(diary), emptyList())
    val bookmark = Keepsake("b","favorite","文字","雨后",listOf("diary/gesture"))
    val topic = Keepsake("t","topic","窗外的四季",recordKeys=bookmark.recordKeys)
    val wish = Keepsake("w","wish","看看海边的日出")
    val events = AtomicReference<String>()
    val shortcuts = RecordShortcuts({}, {}, {}, { events.set(it.sourceKey) }, lazy { emptyList() }, lazy { emptyMap() })
    fun show(content: @Composable () -> Unit) {
        runOnMainSync {
            screen.setContent {
                WarmTheme {
                    CompositionLocalProvider(LocalShortcuts provides shortcuts) {
                        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(12.dp)) { content() }
                    }
                }
            }
        }
        waitForIdleSync()
    }
    fun press(label:String, hold:String?=null) {
        val action = if(hold==null) Node.ACTION_CLICK else Node.ACTION_LONG_CLICK
        fun locate(node:Node?):Node? {
            if(node==null) return null
            if(node.text?.toString()==label || node.contentDescription?.toString()==label) return node
            for(i in 0 until node.childCount) locate(node.getChild(i))?.let { return it }
            return null
        }
        repeat(65) {
            uiAutomation.clearCache()
            var node = locate(uiAutomation.rootInActiveWindow?.takeIf { it.packageName?.toString()==targetContext.packageName })
            while(node!=null && node.actionList.none { it.id==action }) node=node.parent
            if(node!=null && node.isEnabled) {
                if(hold!=null) check(node.actionList.any { it.id==action && it.label?.toString()==hold }) { label }
                if(node.performAction(action)) {
                    SystemClock.sleep(400)
                    return
                }
            }
            SystemClock.sleep(100)
        }
        error("未找到可操作的卡片或菜单 $label")
    }
    fun expect(event:String?) = check(events.getAndSet(null)==event) { "操作不符 $event" }
    val remove:()->Unit = { events.set("removed") }
    try {
        show {
            TextBookmarkRow(bookmark,photos,viewSource={events.set("source")},remove=remove) { events.set("bookmark") }
        }
        press(bookmark.note,"收藏操作")
        press("取消收藏")
        press("保留")
        expect(null)
        press(bookmark.note)
        expect("bookmark")
        press(bookmark.note,"收藏操作")
        press("查看原记录")
        expect("source")

        show {
            MediaBookmarkRow(bookmark.copy(title="照片"),records.single(),photos,false,
                { id,_ -> events.set(id) },{events.set("saved")},remove)
        }
        press("查看原记录","收藏操作")
        press("取消收藏")
        press("保留")
        expect(null)
        press("更多操作")
        press("查看原记录")
        expect(diary.id)

        show {
            MediaBookmarkRow(bookmark.copy(title="照片",photos=emptyList()),null,photos,false,
                { id,_ -> events.set(id) },{events.set("saved")},remove)
        }
        press("原记录已删除或暂不可用","收藏操作")
        press("取消收藏")
        press("保留")
        expect(null)

        show {
            TopicCollectionRow(topic,records,emptyList(),false,{events.set("edit")},remove) { events.set("topic") }
        }
        press(topic.title,"专题选项")
        press("删除专题")
        press("保留")
        expect(null)
        press(topic.title,"专题选项")
        press("编辑")
        expect("edit")
        press(topic.title)
        expect("topic")

        show {
            LazyColumn {
                wishTimeline(listOf(wish),photos,true,emptyList(),false,{events.set("edit")},{remove()},{events.set(it.id)})
            }
        }
        press(wish.title,"小事操作")
        press("删除小事")
        press("取消")
        expect(null)
        press(wish.title)
        expect(wish.id)

        show {
            RevisitScreen("随便翻翻",listOf(diary),emptyList(),{id,_ -> events.set(id)},{})
        }
        press(diary.markdown,"记录操作")
        press("编辑")
        expect("diary/gesture")
        press(diary.markdown)
        expect(diary.id)
    } finally {
        runOnMainSync { screen.finish() }
    }
}
