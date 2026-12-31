package com.localdiary.android

import android.app.Instrumentation
import android.content.Intent
import android.os.Bundle
import android.os.Parcel
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo as Node
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.lifecycle.ViewModelProvider
import androidx.room.Room
import com.localdiary.android.data.*
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*

private val firstComment = RecordComment("first", "2026-12-11T09:00+08:00[Asia/Shanghai]", "原来的留言")

internal fun Instrumentation.verifyCommentSafety() = runBlocking {
    checkCommentState()
    val db = Room.inMemoryDatabaseBuilder(targetContext, DiaryDatabase::class.java).build()
    try {
        val diary = DiaryEntry("shared", 20_000L, 1000L, "", "保留正文", comments = listOf(firstComment))
        val thought = Thought("shared", 1000L, "UTC", "散步", comments = listOf(firstComment))
        db.diaries().save(diary)
        db.thoughts().save(thought)
        for (isDiary in listOf(true, false)) checkCommentWrites(db, diary.id, isDiary)
        check(db.diaries().find(diary.id)?.markdown == diary.markdown)
        check(db.thoughts().find(thought.id)?.text == thought.text)
        val row = diary.copy(id = "editor")
        db.diaries().save(row)
        checkCommentEditor(db, row.id)
    } finally { db.close() }
}

private fun checkCommentState() {
    val owner = "diary/example"
    val memory = CommentDraftStore()
    fun parcel(draft: CommentDraft, limit: Int): Bundle {
        val parcel = Parcel.obtain()
        return try {
            parcel.writeBundle(memory.save(owner, draft))
            check(parcel.dataSize() < limit)
            parcel.setDataPosition(0)
            checkNotNull(parcel.readBundle())
        } finally { parcel.recycle() }
    }
    val changed = CommentDraft(firstComment, "我的修改", problem = CommentProblem.Changed)
    val small = parcel(changed, 2048)
    check(CommentDraftStore().restore(owner, small) == changed)
    check(memory.restore("thought/example", small) == null)
    val longText = "很长的留言🍊".repeat(100_000)
    val original = firstComment.copy(text = longText)
    for (draft in listOf(CommentDraft(body = longText), CommentDraft(original), CommentDraft(original, "短消息"))) {
        val saved = parcel(draft, 2048)
        check(!saved.containsKey("original"))
        if (draft.body == longText) check(!saved.containsKey("body"))
        check(memory.restore("diary/other", saved) == null)
        check(memory.restore(owner, saved, listOf(firstComment)) == draft)
        val cold = CommentDraftStore()
        val lost = checkNotNull(cold.restore(owner, saved, listOf(firstComment)))
        val completeReplacement = draft.body == "短消息"
        if (completeReplacement) {
            check(lost.copyOnly && lost.body == draft.body && lost.original == null && !lost.unavailable)
        } else check(lost.unavailable && lost.body.isEmpty() && lost.original == null)
        check(cold.restore(owner, parcel(lost, 2048), listOf(original)) == lost)
        if (draft.original != null) {
            check(cold.restore(owner, saved, listOf(original)) == draft)
            val stale = cold.restore(owner, saved, listOf(original.copy(timestamp = "2026-12-10T09:00Z")))
            check(if (completeReplacement) stale?.copyOnly == true && stale.original == null else stale?.unavailable == true)
        }
        val pending = parcel(draft, 2048)
        memory.forget(draft.token)
        val recovered = memory.restore(owner, pending)
        check(if (completeReplacement) recovered?.copyOnly == true && recovered.original == null else recovered?.unavailable == true)
    }
}

// Exercise the real Saver on tab changes, including a second departure after
// losing the in-memory edit. The warning must outlive another restoration.
private fun Instrumentation.checkCommentTabs(screen: MainActivity) {
    val step = mutableIntStateOf(0)
    val ready = List(7) { CountDownLatch(1) }
    val edited = CountDownLatch(1)
    val edit = CommentDraft(firstComment, "很长的修改".repeat(5000), problem = CommentProblem.Changed)
    lateinit var active: MutableState<CommentDraft?>
    runOnMainSync {
        screen.setContent {
            val holder = rememberSaveableStateHolder()
            val page = step.intValue
            if (page % 2 == 0) holder.SaveableStateProvider("reader") {
                val current = rememberCommentDraft("example", true, listOf(firstComment))
                val draft = current.value
                SideEffect {
                    active = current
                    if (page == 0 && draft == edit) edited.countDown()
                }
            }
            SideEffect { ready[page].countDown() }
        }
    }
    check(ready.first().await(20, TimeUnit.SECONDS))
    runOnMainSync { active.value = edit }
    check(edited.await(20, TimeUnit.SECONDS))
    for (page in 1..6) {
        runOnMainSync {
            if (page == 4) ViewModelProvider(screen)[CommentDraftStore::class.java].forget(edit.token)
            step.intValue = page
        }
        check(ready[page].await(20, TimeUnit.SECONDS))
        if (page == 2) check(active.value == edit)
        if (page == 4 || page == 6) check(active.value?.unavailable == true)
    }
}

private suspend fun checkCommentWrites(db: DiaryDatabase, id: String, diary: Boolean) = coroutineScope {
    suspend fun comments() = if (diary) checkNotNull(db.diaries().find(id)).comments
        else checkNotNull(db.thoughts().find(id)).comments
    suspend fun reject(expected: CommentProblem, action: suspend () -> Unit) {
        val before = comments()
        try {
            action()
            error("Unexpected stale comment write")
        } catch (conflict: CommentConflict) {
            check(conflict.problem == expected)
        }
        check(comments() == before)
    }
    val other = firstComment.copy(id = "other", text = "另一条留言")
    db.appendComment(id, diary, other)
    db.appendComment(id, diary, other)
    reject(CommentProblem.Reused) { db.appendComment(id, diary, other.copy(text = "另一份输入")) }
    val attempts = listOf("第一份修改", "第二份修改").map { value ->
        async(Dispatchers.Default) {
            try {
                db.changeComment(id, diary, firstComment.id, value, expected = firstComment)
                value
            } catch (conflict: CommentConflict) {
                check(conflict.problem == CommentProblem.Changed)
                null
            }
        }
    }.awaitAll()
    val current = firstComment.copy(text = attempts.filterNotNull().single())
    check(comments() == listOf(current, other))
    db.changeComment(id, diary, current.id, current.text, expected = firstComment)
    reject(CommentProblem.Changed) { db.changeComment(id, diary, current.id, null, expected = firstComment) }
    reject(CommentProblem.Changed) {
        db.changeComment(id, diary, current.id, "旧版本", expected = current.copy(timestamp = "2026-12-10T09:00Z"))
    }
    val now = System.currentTimeMillis()
    check((if (diary) db.trash().trashDiary(id, now) else db.trash().trashThought(id, now)) == 1)
    reject(CommentProblem.Trashed) { db.changeComment(id, diary, current.id, null, expected = current) }
    reject(CommentProblem.Trashed) { db.changeComment(id, diary, current.id, "新内容", expected = current) }
    reject(CommentProblem.Trashed) { db.appendComment(id, diary, current.copy(id = "extra")) }
    check(db.trash().restore(id, diary, now))
    db.changeComment(id, diary, current.id, null, expected = current)
    reject(CommentProblem.Removed) { db.changeComment(id, diary, current.id, "不能复活", expected = current) }
    reject(CommentProblem.Removed) { db.changeComment(id, diary, current.id, null, expected = current) }
    check(comments() == listOf(other))
}

private suspend fun Instrumentation.checkCommentEditor(db: DiaryDatabase, id: String) {
    val screen = startActivitySync(Intent(targetContext, MainActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
    fun find(node: Node?, label: String?): Node? {
        if (node == null) return null
        if (label == null && node.isEditable) return node
        if (label != null && (node.text?.toString() == label || node.contentDescription?.toString() == label)) return node
        for (i in 0 until node.childCount) find(node.getChild(i), label)?.let { return it }
        return null
    }
    fun await(label: String?): Node {
        repeat(200) {
            uiAutomation.clearCache()
            find(uiAutomation.rootInActiveWindow?.takeIf { it.packageName?.toString() == targetContext.packageName }, label)?.let { return it }
            SystemClock.sleep(100)
        }
        error("Missing comment control: $label")
    }
    fun tap(label: String) {
        var node = await(label)
        while (!node.isClickable) node = checkNotNull(node.parent)
        check(node.isEnabled && node.performAction(Node.ACTION_CLICK))
        // Animated editors need not go idle between taps. Each following
        // action waits for its own accessibility node or committed state.
    }
    suspend fun saved() = checkNotNull(db.diaries().find(id)).comments
    try {
        checkCommentTabs(screen)
        runOnMainSync { screen.setContent { WarmTheme {
            CompositionLocalProvider(LocalAnnualDatabase provides db) {
                val rows by db.diaries().observeAll().collectAsState(initial = emptyList())
                Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                    RecordComments(id, true, rows.find { it.id == id }?.comments.orEmpty())
                }
            }
        } } }
        tap("编辑评论")
        val mine = "我的输入还在"
        check(await(null).performAction(Node.ACTION_SET_TEXT, Bundle().apply {
            putCharSequence(Node.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, mine)
        }))
        await(mine)
        db.changeComment(id, true, firstComment.id, "同时更新的留言")
        tap("保存评论")
        await(CommentProblem.Changed.label)
        await(mine)
        check(saved().single().text == "同时更新的留言")
        tap("另存新评论")
        await("写评论")
        check(saved().map { it.text } == listOf("同时更新的留言", mine))

        tap("编辑评论")
        tap("更多操作")
        tap("删除评论")
        db.changeComment(id, true, firstComment.id, "确认前的新内容")
        tap("删除")
        await(CommentProblem.Changed.label)
        check(saved().map { it.text } == listOf("确认前的新内容", mine))
        tap("返回")
        await("写评论")
    } finally { runOnMainSync { screen.finish() } }
}
