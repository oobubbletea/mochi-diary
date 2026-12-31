package com.localdiary.android

import android.app.Instrumentation
import android.content.Intent
import android.graphics.Rect
import android.os.Bundle
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo as Node
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.compose.setContent
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.CompositionLocalProvider
import androidx.core.app.ActivityOptionsCompat
import com.localdiary.android.data.*
import kotlinx.coroutines.runBlocking
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

internal fun Instrumentation.verifySearchDayNavigation(draftOnly: Boolean = false, locationDraft:Boolean = false) {
    val app = targetContext.applicationContext as DiaryApplication
    val day = LocalDate.of(2025, 6, 12)
    val zone = ZoneId.systemDefault()
    val prefix = UUID.randomUUID().toString().take(8)
    val sample=app.packageName.endsWith(".daycheck")
    val query = if(sample) "海边" else "回看" + prefix
    val captions=listOf("海边的小店还开着。","顺着栈道，又绕回了海边。","海边有一只橘色的风筝。",
        "海边那张长椅终于空了。","下次来海边，记得带相机。","今天的海边格外安静。",
        "海边散步，捡到一颗白石头。","在海边看船慢慢靠岸。","晚霞把海边染成了粉色。",
        "在海边分吃了最后一块曲奇。","海边的路灯亮了。","坐在海边，把歌听完。")
    val notes = (1..32).map { i ->
        val text=if(sample)captions.getOrNull(i-11) else null
        Thought(prefix + i, day.atTime(14,0).atZone(zone).plusMinutes(i*11L).toInstant().toEpochMilli(), zone.id, text ?: "$query 第${i}条")
    }
    val added = notes.take(12).mapIndexed { i, note ->
        note.copy(id = prefix + "added" + i, text = "$query 新增第${i + 1}条",
            createdAt = day.plusDays(1).atStartOfDay(zone).plusMinutes(i.toLong()).toInstant().toEpochMilli())
    }
    val diary = DiaryEntry(prefix, day.toEpochDay(), day.plusDays(1).atTime(1, 23).atZone(zone).toInstant().toEpochMilli(),
        "", "$query 凌晨补记")
    val food = notes.last().copy(id = prefix + "food", text = "$query 午饭", isFood = true)
    fun nodes(): List<Node> {
        if (android.os.Build.VERSION.SDK_INT >= 33) uiAutomation.clearCache()
        val all = mutableListOf<Node>()
        fun walk(n: Node?) {
            if (n == null) return
            if (n.isVisibleToUser) all.add(n)
            for (i in 0 until n.childCount) walk(n.getChild(i))
        }
        walk(uiAutomation.rootInActiveWindow?.takeIf { it.packageName?.toString() == app.packageName })
        return all
    }
    fun label(n: Node, s: String) = n.text?.toString() == s || n.contentDescription?.toString() == s
    fun waitNode(name: String, predicate: (Node) -> Boolean): Node {
        // A cold search can span index creation, the first IME transition and
        // the accessibility tree refresh. Wait for the actual destination.
        val end = SystemClock.uptimeMillis() + 35_000
        do {
            nodes().firstOrNull(predicate)?.let { return it }
            SystemClock.sleep(80)
        } while (SystemClock.uptimeMillis() < end)
        error("Missing $name, visible: " + nodes().mapNotNull { it.text ?: it.contentDescription }.take(30))
    }
    fun act(s: String, action: Int = Node.ACTION_CLICK) {
        var n: Node? = waitNode(s) { label(it, s) }
        while (n != null) {
            if (n.actionList.any { it.id == action } && n.performAction(action)) return
            n = n.parent
        }
        error("Missing action $action on $s")
    }
    fun type() {
        val editor = waitNode("search box") { it.isEditable && it.actionList.any { a -> a.id == Node.ACTION_SET_TEXT } }
        check(editor.performAction(Node.ACTION_SET_TEXT, Bundle().apply { putCharSequence(Node.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, query) }))
        waitNode("search query") { it.isEditable && it.text?.toString() == query }
    }
    fun viewDay(s: String) {
        waitNode(s) { label(it,s) }
        act(day.format(searchDate))
        waitNode("day timeline") { label(it, "当天记录") }
        waitNode(s) { label(it, s) }
    }
    if (locationDraft) {
        // Observe permission requests without granting access or consulting a GPS provider.
        check(sample && !hasLocationPermission(app,android.Manifest.permission.ACCESS_COARSE_LOCATION))
        val calls=java.util.concurrent.atomic.AtomicInteger()
        val permissions=object:ActivityResultRegistryOwner {
            override val activityResultRegistry=object:ActivityResultRegistry(){
                override fun <I,O> onLaunch(requestCode:Int, contract:ActivityResultContract<I,O>,
                    input:I, options:ActivityOptionsCompat?){
                    check(contract is ActivityResultContracts.RequestMultiplePermissions)
                    check(android.Manifest.permission.ACCESS_COARSE_LOCATION in (input as Array<*>).toList())
                    calls.incrementAndGet()
                }
            }
        }
        val today=LocalDate.now().toEpochDay()
        val key="new-diary/"+UUID.randomUUID()
        val image=android.graphics.Bitmap.createBitmap(224,224,android.graphics.Bitmap.Config.ARGB_8888)
        image.eraseColor(0xffe4edf3.toInt())
        CardStamp(CardDesign.DiaryOrdinary).draw(app,android.graphics.Canvas(image),22f,22f,null)
        val data=java.io.ByteArrayOutputStream()
        try {check(image.compress(android.graphics.Bitmap.CompressFormat.PNG,100,data))} finally { image.recycle() }
        val photo=app.photos.restoreDraftPhoto(UUID.randomUUID().toString(),data.size().toLong()){data.toByteArray().inputStream()}
        val prefs=app.getSharedPreferences("writing",0)
        val cutoff=app.diaryCutoff()
        val automatic=app.maps.autoLocate
        val screen=startActivitySync(Intent(targetContext,MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as MainActivity
        try {
            prefs.edit().putInt("cutoff",0).apply()
            app.maps.autoLocate=true
            app.drafts.write(key,today,"",emptyList(),emptyList(),null,tray=listOf(photo))
            runOnMainSync { screen.setContent {
                CompositionLocalProvider(LocalActivityResultRegistryOwner provides permissions) {
                    WarmTheme { DiaryApp(app.database,app.photos,app.maps) }
                }
            } }
            act("新建记录")
            act("日记")
            waitNode("tray-only draft"){label(it,"全部插入")}
            waitNode("no location"){label(it,"添加地点")}
            captureSearchScreen("draft-location")
            check(calls.get()==0) { "Restoring a tray-only draft requested location" }
            act("全部插入")
            waitNode("inserted photo"){label(it,"托盘照片 1，已插入")}
            waitForIdleSync()
            check(calls.get()==0 && app.drafts.read(key)?.has("lat")==false)
            act("另写一篇")
            waitNode("new diary location"){label(it,"添加地点") && calls.get()>0}
            waitForIdleSync()
            check(calls.get()==1)
            act("返回")
            waitNode("returned to calendar"){label(it,"新建记录")}
            act("新建记录")
            act("日记")
            waitNode("restored again"){label(it,"托盘照片 1，已插入")}
            waitForIdleSync()
            check(calls.get()==1 && app.drafts.read(key)?.has("lat")==false)
        } finally {
            runOnMainSync {screen.finish()}
            waitForIdleSync()
            prefs.edit().putInt("cutoff",cutoff).apply()
            app.maps.autoLocate=automatic
            app.drafts.clear(key)
            app.photos.discardDraftPhoto(photo)
        }
        return
    }
    if (draftOnly) {
        val now = java.time.ZonedDateTime.now()
        val targetDay = diaryAttributionDay(now,null,app.diaryCutoff())
        val dayKey = targetDay.toEpochDay()
        val option = if(targetDay==now.toLocalDate()) "日记" else "日记 · "+targetDay.compactDate()
        val key = "new-diary/" + UUID.randomUUID()
        val original = "第一份草稿 " + prefix
        val another = "另一篇草稿 " + prefix
        val store = app.drafts
        store.write(key, dayKey, original, emptyList(), emptyList(), null)
        val activity = startActivitySync(Intent(targetContext, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as MainActivity
        try {
            act("新建记录")
            act(option)
            if (store.newKeysForDay(dayKey).size > 1) act(original)
            waitNode("resumed draft") { it.isEditable && it.text?.toString() == original }
            act("另写一篇")
            val fresh = waitNode("new blank editor") { it.isEditable && it.text?.toString() != original }
            check(fresh.performAction(Node.ACTION_SET_TEXT, Bundle().apply {
                putCharSequence(Node.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, another)
            }))
            act("返回")
            waitNode("calendar after draft") { label(it,"新建记录") }
            check(store.read(key)?.optString("body") == original)
            check(store.newKeysForDay(dayKey).any { store.read(it)?.optString("body") == another })
            act("新建记录")
            act(option)
            val draftTitle = if(targetDay==now.toLocalDate()) "选择当天的草稿" else targetDay.compactDate()+"的草稿"
            waitNode("multiple drafts") { label(it, draftTitle) }
            act("另写一篇")
            waitNode("blank editor after choosing new") { it.isEditable && it.text?.toString() !in listOf(original, another) }
        } finally {
            runOnMainSync { activity.finish() }
            store.newKeysForDay(dayKey).filter { store.read(it)?.optString("body") == another }.forEach(store::clear)
            store.clear(key)
        }
        return
    }
    runBlocking {
        notes.forEach { app.database.thoughts().save(it) }
        app.database.thoughts().save(food)
        app.database.diaries().save(diary)
    }
    val activity = startActivitySync(Intent(targetContext, MainActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as MainActivity
    try {
        act("搜索所有记录")
        type()
        waitNode(diary.markdown) { label(it, diary.markdown) }
        act(day.format(searchDate))
        waitNode("day from date heading") { label(it, "当天记录") }
        sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        waitNode("query after day heading") { it.isEditable && it.text?.toString() == query }
        val middle = notes[15].text
        repeat(24) {
            if (nodes().none { label(it, middle) }) {
                val list = waitNode("search list") { it.isScrollable && it.actionList.any { a -> a.id == Node.ACTION_SCROLL_FORWARD } }
                list.performAction(Node.ACTION_SCROLL_FORWARD)
                SystemClock.sleep(240)
            }
        }
        viewDay(middle)
        sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        waitNode("restored query") { it.isEditable && it.text?.toString() == query }
        waitNode("restored search position") { label(it, middle) }
        // Visiting another tab and opening its day must not lose the position
        // in All. Clearing the query must forget both positions.
        act("吃喝")
        viewDay(food.text)
        sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        waitNode("food after returning to search") { label(it, food.text) }
        act("全部")
        waitNode("position after switching back to All") { label(it, middle) }

        // Add a whole new day above the viewport while the list is disposed.
        // Restoring a numeric index alone would land on a different record.
        fun top(node: Node) = Rect().also { node.getBoundsInScreen(it) }.top
        waitForIdleSync()
        val before = top(waitNode("result before opening") { label(it, middle) })
        act(middle)
        waitNode("opened thought") { it.isEditable && it.text?.toString() == middle }
        runBlocking { added.forEach { app.database.thoughts().save(it) } }
        waitForIdleSync()
        act("返回")
        waitNode("restored query after additions") { it.isEditable && it.text?.toString() == query }
        waitNode("same result and offset after additions") {
            label(it, middle) && kotlin.math.abs(top(it) - before) <= 3
        }
        if (app.packageName.endsWith(".daycheck")) captureSearchScreen("place")
        act("清空搜索")
        waitNode("empty query") { it.isEditable && it.text?.toString() != query }
        type()
        waitNode("fresh search starts at the newest added result") { label(it, added.last().text) }
        act("清空搜索")
        act(targetContext.getString(R.string.close))
        act("全部记录")
        act("吃喝")
        waitNode("food before preview") { label(it, food.text) }
        act(day.compactDate())
        waitNode("day from history") { label(it,"当天记录") }
        waitNode("other entry types on that day") { label(it, notes.first().text) || label(it, notes[1].text) }
        act("返回")
        waitNode("food after preview") { label(it, food.text) }
        act("搜索吃喝")
        type()
        viewDay(food.text)
        act("返回")
        waitNode("scoped result") { label(it, food.text) }
        check(nodes().none { label(it, diary.markdown) })
        act("日记")
        viewDay(diary.markdown)
        waitNode("next day timestamp") { label(it, "次日 01:23") }
    } finally {
        runOnMainSync { activity.finish() }
        runBlocking {
            (notes + added + food).forEach { app.database.thoughts().delete(it.id) }
            app.database.diaries().delete(diary.id)
        }
    }
}
