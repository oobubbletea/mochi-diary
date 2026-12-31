package com.localdiary.android

import android.app.Activity
import android.app.Application
import android.app.Instrumentation
import android.content.Intent
import android.os.Bundle
import android.os.Parcel
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.inspector.WindowInspector
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.ui.Modifier
import androidx.compose.runtime.*
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.*
import androidx.core.content.FileProvider
import com.localdiary.android.data.Person
import java.io.File
import java.time.LocalDate
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield

private fun verifyPageRetry() = runBlocking {
    val edit = ConversationSession(this, null, null, ChatHints())
    val reads = mutableListOf<String>()
    suspend fun scan(ref: String): ChatScan {
        reads += ref
        return ChatScan(if (ref == "无字") emptyList() else listOf(ChatLine(true, ref)), emptyList())
    }
    edit.recognize(listOf("第一张", "无字", "第三张"), ::scan)
    yield()
    check(edit.failedIndex == 1 && edit.error.startsWith("第 2 张"))
    edit.arrange(listOf("无字", "第三张", "第一张", "第三张"))
    check(edit.failedIndex == 0 && edit.error.startsWith("第 1 张") && edit.ordering.size == 3)
    edit.arrange(edit.ordering.drop(1) + "补选")
    check(edit.failedIndex == -1 && edit.error.isEmpty())
    edit.recognize(edit.ordering, ::scan)
    yield()
    check(edit.lines.value.map { it.text } == listOf("第三张", "第一张", "补选"))
    check(reads == listOf("第一张", "无字", "第三张", "补选"))

    // Deselecting a URI or closing the sheet releases old scan results.
    val other = ConversationSession(this, null, null, ChatHints())
    repeat(3) { n ->
        other.recognize(listOf("重选", "无字"), ::scan)
        yield()
        check(other.failedIndex == 1 && reads.count { it == "重选" } == n + 1)
        if (n == 0) other.arrange(listOf("无字")) else other.cancelScan()
    }
    check(other.ordering.isEmpty() && other.error.isEmpty())
    other.recognize(listOf("最后一张")) {
        try { kotlinx.coroutines.awaitCancellation() }
        finally { throw java.io.IOException() }
    }
    yield()
    other.cancelScan()
    yield()
    check(other.pending.isEmpty() && other.error.isEmpty() && other.review == null)
}

internal fun Instrumentation.verifyConversationSession() {
    val app = targetContext.applicationContext as DiaryApplication
    check(app.packageName.endsWith(".daycheck"))
    verifyPageRetry()
    val drafts = app.drafts
    val day = LocalDate.now().toEpochDay()
    val one = "new-diary/" + UUID.randomUUID()
    val two = "new-diary/" + UUID.randomUUID()
    val three = "new-diary/" + UUID.randomUUID()
    val member = Person(UUID.randomUUID().toString(), "长夏")
    val who = ChatMember(member.id, member.name)
    val slot = "new-chat"
    val screen = AtomicReference<MainActivity?>()
    val current = AtomicReference<ConversationSession?>()
    val largest = AtomicInteger(0)
    val saved = AtomicReference<List<ChatLine>?>()
    val staged = AtomicReference<ChatHints?>()
    val flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
    val listener = object : Application.ActivityLifecycleCallbacks {
        override fun onActivityPostCreated(activity: Activity, state: Bundle?) {
            if (activity !is MainActivity) return
            val key = activity.intent.getStringExtra("dialog-test") ?: return
            if (key == three) {
                activity.setContent { WarmTheme {
                    Column(Modifier.fillMaxSize().background(CardPaper).systemBarsPadding().imePadding()) {
                        RecordEditor(key, true, "", emptyList(), LocalDate.ofEpochDay(day), app.photos,
                            false, onBack = {}, onSave = { _,_,_,_,_,_,_,_-> }, onDelete = null)
                    }
                } }
                return
            }
            activity.setContent { WarmTheme {
                val owner = rememberEditorSession(drafts, key)
                var open by remember { mutableStateOf(true) }
                if (open) {
                    val input = remember { drafts.conversation(key, slot) }
                    val session = remember(owner) {
                        owner.conversation(slot) { ConversationSession(it, null, input, ChatHints()) }
                    }
                    SideEffect { current.set(session) }
                    fun close() { owner.closeConversation(); open = false }
                    ConversationEditor(null, app.photos, input, { drafts.saveConversation(key, day, slot, it) },
                        ::close, stageHints = staged::set, session = session) { lines, _, _, _ ->
                        saved.set(lines)
                        drafts.saveConversation(key, day, slot, null)
                        close()
                    }
                }
            } }
        }
        override fun onActivityPostSaveInstanceState(a: Activity, state: Bundle) {
            if (a !is MainActivity || !a.intent.hasExtra("dialog-test")) return
            val parcel = Parcel.obtain()
            try {
                parcel.writeBundle(state)
                largest.set(maxOf(largest.get(), parcel.dataSize()))
            } finally { parcel.recycle() }
        }
        override fun onActivityCreated(a: Activity, b: Bundle?) {}
        override fun onActivityStarted(a: Activity) {}
        override fun onActivityResumed(a: Activity) { if (a is MainActivity) screen.set(a) }
        override fun onActivityPaused(a: Activity) {}
        override fun onActivityStopped(a: Activity) {}
        override fun onActivitySaveInstanceState(a: Activity, b: Bundle) {}
        override fun onActivityDestroyed(a: Activity) {}
    }

    fun await(label: String, ready: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + 20000
        do {
            var ok = false
            runOnMainSync { ok = ready() }
            if (ok) return
            SystemClock.sleep(90)
        } while (SystemClock.uptimeMillis() < deadline)
        error(label)
    }
    fun root(v: View): RootForTest? {
        if (v is RootForTest) return v
        if (v is ViewGroup) for (i in 0 until v.childCount) root(v.getChildAt(i))?.let { return it }
        return null
    }
    fun see(name: String, tap: Boolean = false) = await("No visible control " + name) {
        WindowInspector.getGlobalWindowViews().asReversed().any { view ->
            if (!view.isShown) return@any false
            val owner = root(view)?.semanticsOwner ?: return@any false
            val target = owner.getAllSemanticsNodes(true).firstOrNull { n ->
                !n.boundsInWindow.isEmpty && (name in n.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() ||
                    n.config.getOrNull(SemanticsProperties.Text)?.any { it.text == name } == true)
            } ?: return@any false
            !tap || target.config.getOrNull(SemanticsActions.OnClick)?.action?.invoke() == true
        }
    }
    fun shot(label: String) {
        SystemClock.sleep(450)
        val image = checkNotNull(uiAutomation.takeScreenshot())
        try {
            File(app.cacheDir, "chat-" + label + ".png").outputStream().use {
                image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
            }
        } finally { image.recycle() }
    }
    fun launch(key: String): ConversationSession {
        current.set(null)
        startActivitySync(Intent(app, MainActivity::class.java).addFlags(flags).putExtra("dialog-test", key))
        await("no session") { current.get() != null }
        return checkNotNull(current.get())
    }
    fun recreate() {
        val previous = checkNotNull(screen.get())
        val expected = checkNotNull(current.getAndSet(null))
        runOnMainSync { previous.recreate() }
        await("session lost on recreation") {
            current.get() === expected && previous.isDestroyed && screen.get() !== previous
        }
    }
    val dir = File(app.cacheDir, "story-cards").apply { mkdirs() }
    val file = File.createTempFile("chat-rebuild-", ".png", dir)
    val uri = FileProvider.getUriForFile(app, app.packageName + ".cards", file).toString()
    val release = CompletableDeferred<Unit>()
    app.registerActivityLifecycleCallbacks(listener)
    try {
        runBlocking { app.database.personal().save(member) }
        val long = ChatDraft("小组", "周末", List(2600) { i ->
            ChatLine(false, "第 " + i + " 句，" + "从校门口往前走，右转是海边。".repeat(5), who)
        }, "还有一句没发", false, listOf(who), who.id, ChatHints(mapOf(who.id to "夏日来信")))
        drafts.saveConversation(one, day, slot, long)
        val editor = launch(one)
        see("聊天记录")
        recreate()
        see("聊天记录")
        check(largest.get() in 1..150_000) { "Activity state exceeds 150 KB: " + largest.get() }
        check(editor.lines.value == long.lines && editor.input.value == long.input)
        runOnMainSync { editor.hints.value = ChatHints() }
        await("hints-only edit not saved") { drafts.conversation(one, slot)?.hints?.empty == true }
        see("关闭对话", true)
        check(drafts.conversation(one, slot) == long.copy(hints = ChatHints()))

        // Simulate a screenshot recognizer that is still busy during the first
        // rotation. Real local OCR is exercised independently by chatSeries.
        val bitmap = groupSample()
        try { file.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) } }
        finally { bitmap.recycle() }
        val scanning = launch(two)
        runOnMainSync {
            scanning.recognize(listOf(uri, uri + "?second", uri + "?third")) { page ->
                ChatScan(if (page == uri) listOf(ChatLine(true, "一会儿见")) else emptyList(), emptyList())
            }
        }
        see("第 2 张没找到文字气泡")
        recreate()
        see("第 2 张没找到文字气泡")
        see("添加截图")
        see("放大第2张截图")
        check(scanning.failedIndex == 1)
        shot("retry")
        see("取消", true)
        await("cancel screenshot order") { scanning.ordering.isEmpty() && scanning.error.isEmpty() }
        val calls = AtomicInteger(0)
        val scan = ChatScan(listOf(ChatLine(false,"公园见"), ChatLine(false,"我先去买花")),
            listOf(ScanSpeaker("夏日来信", null, listOf(0,1))))
        runOnMainSync {
            scanning.recognize(listOf(uri)) {
                calls.incrementAndGet()
                release.await()
                scan
            }
        }
        await("scan never started") { calls.get() == 1 }
        recreate()
        release.complete(Unit)
        see("确认发言人")
        val review = checkNotNull(scanning.review)
        runOnMainSync { review.choices.value = hashMapOf(0 to who) }
        see("记住这个昵称", true)
        check(0 in review.skipped.value)
        recreate()
        see("确认发言人")
        check(scanning.review === review && 0 in review.skipped.value && review.choices.value[0] == who)
        check(drafts.conversation(two, slot) == null)
        see("确认发言人并继续", true)
        see("查看原图")
        val result = scan.lines.map { it.copy(author = who) }
        await("confirmed draft") { drafts.conversation(two, slot)?.lines == result }
        check(!app.photos.draftPreferences.getString("chats/" + two, "").orEmpty().contains(uri))
        recreate()
        see("查看原图")
        see("公园见", true)
        see("删除这句", true)
        await("delete just one line") { drafts.conversation(two, slot)?.lines == result.drop(1) }
        recreate()
        see("撤销删除")
        shot("undo-line")
        see("撤销删除", true)
        await("restore original order and speaker") { drafts.conversation(two, slot)?.lines == result }
        see("插入日记", true)
        await("lost lines after review") { saved.get() == result }
        check(staged.get()?.empty == true && calls.get() == 1)
        check(drafts.conversation(two, slot) == null)
        runOnMainSync { scanning.persist(long) { error("late pause after insertion") } }
        check(runBlocking { app.database.personal().person(member.id) } == member)

        // The editor can contain a revised thread, a new conversation and an older
        // draft with no remaining block. Each needs its own safe way back in.
        val block = UUID.randomUUID().toString()
        val body = DiaryPhotoLayout(listOf("午后"), emptyList()).writeConversation(0, 2, 2, block,
            listOf(ChatLine(true, "原来的话")), "图书馆").body
        fun sample(name: String, text: String) = ChatDraft(name, "", listOf(ChatLine(true, text)), "", true)
        drafts.write(three, day, body, emptyList(), emptyList(), null)
        drafts.saveConversation(three, day, block, sample("图书馆", "改到下午三点"))
        drafts.saveConversation(three, day, "detached", sample("失落的一页", "在二楼等你"))
        drafts.saveConversation(three, day, slot, sample("桂花巷", "我去买面包"))
        startActivitySync(Intent(app, MainActivity::class.java).addFlags(flags).putExtra("dialog-test", three))
        see("有未完成的对话")
        see("对话", true)
        see("继续对话")
        shot("drafts")
        see("图书馆", true)
        see("改到下午三点")
        see("保存修改", true)
        await("revised thread") { drafts.conversationChoices(three).size == 2 }
        val revised = drafts.read(three)!!.getString("body")
        check("原来的话" !in revised && "改到下午三点" in revised && block in revised)
        see("对话", true)
        see("失落的一页", true)
        see("在二楼等你")
        see("插入日记", true)
        await("detached draft") { drafts.conversationChoices(three).singleOrNull()?.slot == slot }
        see("对话", true)
        see("我去买面包")
        see("插入日记", true)
        await("all chats inserted") { !drafts.hasConversations(three) }
        val complete = drafts.read(three)!!.getString("body")
        check(listOf("我去买面包","在二楼等你","改到下午三点").all { it in complete })
        check(conversationPattern.findAll(complete).map { it.groupValues[1] }.distinct().count() == 3)
    } finally {
        release.complete(Unit)
        app.unregisterActivityLifecycleCallbacks(listener)
        runOnMainSync { screen.get()?.finish(); drafts.clear(one); drafts.clear(two); drafts.clear(three) }
        runBlocking { app.database.personal().remove(member) }
        file.delete()
    }
}
