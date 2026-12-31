package com.localdiary.android

import android.app.Activity
import android.app.Application
import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo as Node
import androidx.activity.compose.setContent
import androidx.lifecycle.ViewModelProvider
import androidx.room.Room
import androidx.room.withTransaction
import com.localdiary.android.data.DiaryDatabase
import java.io.ByteArrayOutputStream
import java.time.ZonedDateTime
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject

// Hold an independent Room transaction while the real save is in flight.
// Recreate the host, then allow the copy and insert to return to the new UI.
internal fun Instrumentation.verifyWriteRotation(kind: RecordKind, conflicting: Boolean = false) = runBlocking {
    val app = targetContext.applicationContext as DiaryApplication
    check(app.packageName.endsWith(".daycheck"))
    val db = Room.inMemoryDatabaseBuilder(app, DiaryDatabase::class.java).build()
    val drafts = app.drafts
    val file = ByteArrayOutputStream()
    val picture = Bitmap.createBitmap(60, 44, Bitmap.Config.ARGB_8888)
    picture.eraseColor(0xffd3deef.toInt())
    check(picture.compress(Bitmap.CompressFormat.PNG, 100, file))
    picture.recycle()
    val bytes = file.toByteArray()
    val ref = app.photos.restoreDraftPhoto(UUID.randomUUID().toString(), bytes.size.toLong()) { bytes.inputStream() }
    val key = when {
        conflicting -> UUID.randomUUID().toString()
        kind == RecordKind.Diary -> "new-diary/" + UUID.randomUUID()
        else -> freshMomentKey(kind)
    }
    val stamp = ZonedDateTime.now().minusDays(3)
    val day = stamp.toLocalDate().toEpochDay()
    val body = "今天窗边坐了一只小麻雀。"
    val opened = com.localdiary.android.data.DiaryEntry(key, day, 1000L, "", "原来的正文")
    val changed = opened.copy(markdown = "另一个窗口的新正文")
    if (conflicting) db.diaries().save(opened)
    val chat = ChatDraft("小林", "阳台", emptyList(), "快看", true)
    val share = if (kind == RecordKind.Diary) {
        drafts.write(key, day, body, listOf(ref), emptyList(), null, listOf(body.length))
        drafts.saveConversation(key, day, NEW_CONVERSATION, chat)
        SharedEntry(kind, key, day)
    } else {
        val data = JSONObject().put("body", body).put("start", stamp.toString()).put("photos", JSONArray(listOf(ref)))
        if (kind == RecordKind.Food) data.put("kind", "Drink").put("drink", "拿铁").put("shop", "巷口咖啡")
        drafts.writeMoment(key, data)
        SharedEntry(kind, null, day, key)
    }
    val screen = AtomicReference<MainActivity?>()
    val completed = AtomicInteger(0)
    val hooks = object : Application.ActivityLifecycleCallbacks {
        override fun onActivityPostCreated(a: Activity, state: Bundle?) {
            if (a !is MainActivity || !a.intent.hasExtra("rotate-write")) return
            a.setContent { WarmTheme {
                DiaryApp(db, app.photos, app.maps, share) { completed.incrementAndGet() }
            } }
        }
        override fun onActivityCreated(a: Activity, b: Bundle?) {}
        override fun onActivityStarted(a: Activity) {}
        override fun onActivityResumed(a: Activity) { if (a is MainActivity) screen.set(a) }
        override fun onActivityPaused(a: Activity) {}
        override fun onActivityStopped(a: Activity) {}
        override fun onActivitySaveInstanceState(a: Activity, b: Bundle) {}
        override fun onActivityDestroyed(a: Activity) {}
    }
    fun waitFor(description: String, ready: () -> Boolean) {
        val limit = SystemClock.uptimeMillis() + 45000
        do {
            var done = false
            runOnMainSync { done = ready() }
            if (done) return
            SystemClock.sleep(100)
        } while (SystemClock.uptimeMillis() < limit)
        error(description)
    }
    val label = when (kind) {
        RecordKind.Diary -> "保存日记"
        RecordKind.Thought -> app.getString(R.string.record_thought)
        RecordKind.Food -> "保存吃喝记录"
    }
    fun find(n: Node?, target: String): Node? {
        if (n == null) return null
        if (n.text?.toString() == target || n.contentDescription?.toString() == target) return n
        for (i in 0 until n.childCount) find(n.getChild(i), target)?.let { return it }
        return null
    }
    fun control(target: String = label): Node? {
        uiAutomation.clearCache()
        var node = find(uiAutomation.rootInActiveWindow, target)
        while (node != null && !node.isClickable) node = node.parent
        return node?.takeIf { it.isEnabled }
    }
    fun writes() = ViewModelProvider(checkNotNull(screen.get()))[JournalWrites::class.java]
    val holding = CompletableDeferred<Unit>()
    val ready = CompletableDeferred<Unit>()
    var blocker: Job? = null
    var savedId: String? = null
    app.registerActivityLifecycleCallbacks(hooks)
    try {
        // An animated editor may produce frames without an idle gap.
        // The actual enabled save control is our startup condition.
        app.startActivity(Intent(app, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK).putExtra("rotate-write", true))
        val deadline = SystemClock.uptimeMillis() + 65000
        while (control() == null) {
            check(SystemClock.uptimeMillis() < deadline) { "Missing $label" }
            SystemClock.sleep(150)
        }
        blocker = launch(Dispatchers.IO) {
            db.withTransaction {
                ready.complete(Unit)
                holding.await()
                if (conflicting) db.diaries().save(changed)
            }
        }
        withTimeout(15000) { ready.await() }
        check(control()?.performAction(Node.ACTION_CLICK) == true)
        waitFor("Save did not start") { writes().running?.draftKey == key && drafts.writing(key) }
        val first = checkNotNull(screen.get())
        val snapshot = drafts.rawDraft(key)
        val staged = app.photos.readableFile(ref)
        check(staged.exists())
        runOnMainSync { first.recreate() }
        waitFor("Missing replacement Activity") {
            screen.get() !== first && first.isDestroyed && writes().running?.draftKey == key
        }
        waitFor("Replacement window not ready") { screen.get()?.hasWindowFocus() == true }
        check(control() == null) { "Replacement offered a second save" }
        check(drafts.rawDraft(key) == snapshot && staged.exists() && completed.get() == 0)
        holding.complete(Unit)
        blocker.join()
        if (conflicting) {
            // A retry after rotation must not adopt the concurrent edit as
            // its own original. The user still sees their draft, not that edit.
            repeat(2) { pass ->
                waitFor("Conflict left a write in progress") { writes().running == null && writes().overlay == null }
                val retryLimit = SystemClock.uptimeMillis() + 30000
                while (control() == null) {
                    check(completed.get() == 0 && SystemClock.uptimeMillis() < retryLimit) { "Lost conflicting editor" }
                    SystemClock.sleep(120)
                }
                check(db.diaries().snapshot().single() == changed)
                check(completed.get() == 0 && drafts.read(key)?.optString("body") == body)
                check(staged.exists() && drafts.conversation(key, NEW_CONVERSATION)?.input == chat.input)
                if (pass == 0) {
                    check(control()?.performAction(Node.ACTION_CLICK) == true)
                    waitForIdleSync()
                }
            }
            check(drafts.read(key)?.getString("baseVersion") == opened.editorRevision())
            // Closing the conflicted session and returning via the draft box
            // must not allow a retry to overwrite the other editor's record.
            runOnMainSync {
                screen.get()!!.setContent { WarmTheme {
                    androidx.compose.runtime.key("resume-conflict") {
                        DiaryApp(db, app.photos, app.maps, share) { completed.incrementAndGet() }
                    }
                } }
            }
            val copyAction = "作为新草稿继续写"
            val until = SystemClock.uptimeMillis() + 45000
            while (control(copyAction) == null) {
                check(SystemClock.uptimeMillis() < until) { "Missing stale draft recovery" }
                SystemClock.sleep(150)
            }
            check(control() == null)
            val capture = checkNotNull(uiAutomation.takeScreenshot())
            try {
                java.io.File(targetContext.cacheDir, "reopen-conflict.png").outputStream().use {
                    check(capture.compress(Bitmap.CompressFormat.PNG, 100, it))
                }
            } finally { capture.recycle() }
            check(control(copyAction)?.performAction(Node.ACTION_CLICK) == true)
            waitFor("Draft was not moved to an independent session") {
                savedId = drafts.newKeysForDay(day).singleOrNull()
                savedId?.let { drafts.isEditing(it) } == true
            }
            val copy = checkNotNull(savedId)
            check(drafts.rawDraft(key) == (null to null))
            check(drafts.read(copy)?.getString("body") == body && drafts.read(copy)?.has("baseVersion") == false)
            check(staged.exists() && drafts.conversation(copy, NEW_CONVERSATION)?.input == chat.input)
            check(db.diaries().snapshot().single() == changed)
            runOnMainSync { screen.get()?.finish() }
            waitFor("Conflicting editor did not close") { screen.get()?.isDestroyed == true }
            return@runBlocking
        }
        waitFor("Save did not finish") { completed.get() > 0 || writes().last?.error != null }
        check(completed.get() == 1)
        check(drafts.rawDraft(key) == (null to null) && !drafts.writing(key))
        check(db.handoffs().pending().isEmpty())
        check(!staged.exists())
        val saved = if (kind == RecordKind.Diary) {
            val row = db.diaries().snapshot().single()
            savedId = row.id
            check(row.markdown == body && row.epochDay == day)
            check(drafts.conversation(row.id, NEW_CONVERSATION)?.input == chat.input)
            row.photos.single()
        } else {
            val row = db.thoughts().snapshot().single()
            check(row.text == body && row.isFood == (kind == RecordKind.Food))
            if (row.isFood) check(row.foodDetails.drinkName == "拿铁")
            row.photos.single()
        }
        check(app.photos.original(saved).readBytes().contentEquals(bytes))
        runOnMainSync { screen.get()?.finish() }
        waitFor("Activity did not close") { screen.get()?.isDestroyed == true }
        check(drafts.rawDraft(key) == (null to null))
        verifySeparateWriter(drafts, key)
    } finally {
        holding.complete(Unit)
        blocker?.join()
        app.unregisterActivityLifecycleCallbacks(hooks)
        runOnMainSync { screen.get()?.finish() }
        drafts.clear(key)
        savedId?.let(drafts::clear)
        app.photos.discardDraftPhoto(ref)
        (db.diaries().snapshot().flatMap { it.photos } + db.thoughts().snapshot().flatMap { it.photos })
            .forEach(app.photos::remove)
        db.close()
    }
}

private suspend fun verifySeparateWriter(drafts: DiaryDrafts, key: String) = withContext(Dispatchers.Main) {
    val first = JournalWrites()
    val second = JournalWrites()
    val ready = CompletableDeferred<Unit>()
    val ticket = WriteTicket(key, Any(), null)
    fun patch(text: String) = drafts.writeMoment(key, JSONObject().put("body", text).put("photos", JSONArray()))
    patch("先写这句")
    check(first.start(ticket, drafts, "未能保存", { ready.await(); SavedRoute() }, { drafts.clear(key) }))
    check(!second.start(ticket, drafts, "忙碌中", { error("Duplicate write") }))
    patch("另一个窗口的文字")
    ready.complete(Unit)
    withTimeout(5000) { while (first.running != null) delay(20) }
    check(drafts.read(key)?.optString("body") == "另一个窗口的文字")
    check(first.last?.saved?.notice != null && first.last?.error == null)
    check(first.start(ticket, drafts, "失败", { SavedRoute() }, { error("Cleanup failed") }))
    withTimeout(5000) { while (first.running != null) delay(20) }
    check(first.last?.saved?.notice != null && first.last?.error == null)
    check(first.start(ticket, drafts, "保留输入", { error("Insert failed") }, { drafts.clear(key) }))
    withTimeout(5000) { while (first.running != null) delay(20) }
    check(first.last?.error == "保留输入" && drafts.read(key)?.optString("body") == "另一个窗口的文字")
}
