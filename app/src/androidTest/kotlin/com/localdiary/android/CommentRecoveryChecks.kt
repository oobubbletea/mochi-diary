package com.localdiary.android

import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.os.Parcel
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo as Node
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.room.Room
import com.localdiary.android.data.DiaryDatabase
import com.localdiary.android.data.DiaryEntry
import com.localdiary.android.data.RecordComment
import com.localdiary.android.data.Thought
import com.localdiary.android.data.restore
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.runBlocking

private val seedNote = RecordComment("note-1", "2026-10-03T17:10:00+08:00", "路过河边。")

internal fun Instrumentation.verifyCommentRecovery() = runBlocking {
    checkLongCommentRecovery()
    val db = Room.inMemoryDatabaseBuilder(targetContext, DiaryDatabase::class.java).build()
    try {
        val original = DiaryEntry("parent", LocalDate.of(2026, 10, 3).toEpochDay(), 3000, "", "门口的木棉开了。")
        val thought = Thought(original.id, 3000, "Asia/Shanghai", "坐在门口看花。")
        db.diaries().save(original)
        db.thoughts().save(thought)
        db.appendComment(original.id, true, seedNote, original.editorRevision())
        db.appendComment(original.id, false, seedNote, thought.editorRevision())

        // Adding a comment or finishing a background address lookup must not invalidate the draft.
        val diaryWithComments = original.copy(comments = listOf(seedNote), placeName = "小河边", placeGroup = "park")
        check(diaryWithComments.editorRevision() == original.editorRevision())
        db.diaries().save(diaryWithComments)
        val another = seedNote.copy(id = "note-2", text = "又去了一次。")
        db.appendComment(original.id, true, another, original.editorRevision())
        db.appendComment(thought.id, false, another, thought.editorRevision())
        for (isDiary in listOf(true, false)) {
            suspend fun current() = if (isDiary) checkNotNull(db.diaries().find(original.id)).comments
                else checkNotNull(db.thoughts().find(original.id)).comments
            val stale = if (isDiary) original.editorRevision() else thought.editorRevision()
            if (isDiary) db.diaries().save(checkNotNull(db.diaries().find(original.id)).copy(epochDay = original.epochDay + 1))
            else db.thoughts().save(checkNotNull(db.thoughts().find(original.id)).copy(text = "替换原文。"))
            val before = current()
            val candidate = another.copy(id = "note-3")
            val conflict = runCatching { db.appendComment(original.id, isDiary, candidate, stale) }.exceptionOrNull()
            check(conflict is CommentSourceChanged && conflict.revision != stale)
            for (replacement in listOf(null, "修改")) {
                val error = runCatching {
                    db.changeComment(original.id, isDiary, seedNote.id, replacement, seedNote, stale)
                }.exceptionOrNull()
                check(error is CommentSourceChanged && error.revision == conflict.revision)
            }
            check(current() == before)
            db.appendComment(original.id, isDiary, candidate, conflict.revision)
            check(current() == before + candidate)
        }
        checkCommentReview(db, original.copy(id = "editor"))
    } finally { db.close() }
}

private fun checkLongCommentRecovery() {
    val owner = "diary/example"
    val store = CommentDraftStore()
    fun saved(edit: CommentDraft): Bundle {
        val parcel = Parcel.obtain()
        return try {
            parcel.writeBundle(store.save(owner, edit))
            check(parcel.dataSize() < 2048)
            parcel.setDataPosition(0)
            checkNotNull(parcel.readBundle())
        } finally { parcel.recycle() }
    }
    val before = seedNote.copy(text = "暖风吹过树梢🍊".repeat(6000))
    val original = CommentDraft(before, source = "revision-A")
    val changes = listOf(
        "最前面" + before.text,
        before.text + "文字加到结尾",
        before.text.replaceFirst("🍊", "🍉"),
        before.text.removeRange(800, 10_000),
        before.text.replaceFirst("树梢", "树叶。")
    )
    for (changed in changes) {
        val edit = original.copy(body = changed)
        val state = saved(edit)
        check(!state.containsKey("body") && !state.containsKey("original"))
        check(CommentDraftStore().restore(owner, state, listOf(before)) == edit)
        check(CommentDraftStore().restore("thought/example", state, listOf(before)) == null)
        check(CommentDraftStore().restore(owner, state, listOf(before.copy(text = before.text + "！")))?.unavailable == true)
        check(CommentDraftStore().restore(owner, state)?.unavailable == true)
        check(CommentDraftStore().restore(owner, Bundle(state).apply { putInt("suffix", Int.MAX_VALUE) }, listOf(before))?.unavailable == true)
        check(CommentDraftStore().restore(owner, Bundle(state).apply { putString("insert", "误写") }, listOf(before))?.unavailable == true)
    }
    val first = saved(original.copy(body = changes[0]))
    val second = saved(original.copy(body = changes[1]))
    check(store.restore(owner, first, listOf(before))?.body == changes[0])
    check(store.restore(owner, second)?.body == changes[1])
    val short = saved(original.copy(body = "只剩这一句。"))
    val detached = checkNotNull(CommentDraftStore().restore(owner, short))
    check(detached.body == "只剩这一句。" && detached.copyOnly && detached.original == null)
    val changed = original.copy(body = "我的修改").afterConflict(CommentProblem.Changed)
    val failed = changed.afterConflict(CommentProblem.Trashed)
    check(failed.copyOnly && failed.problem == CommentProblem.Trashed)
    check(CommentDraftStore().restore(owner, saved(failed), listOf(before)) == failed)
}

private suspend fun Instrumentation.checkCommentReview(db: DiaryDatabase, original: DiaryEntry) {
    db.diaries().save(original)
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
        val end = SystemClock.uptimeMillis() + 30_000
        while (SystemClock.uptimeMillis() < end) {
            uiAutomation.clearCache()
            val root = uiAutomation.rootInActiveWindow?.takeIf { it.packageName?.toString() == targetContext.packageName }
            find(root, label)?.let { return it }
            SystemClock.sleep(100)
        }
        error("Missing comment control: $label")
    }
    fun tap(label: String) {
        var node = await(label)
        while (!node.isClickable) node = checkNotNull(node.parent)
        check(node.isEnabled && node.performAction(Node.ACTION_CLICK))
    }
    val mine = "后来带了相机，还碰上了小猫。"
    val second = original.copy(markdown = "过了几天，树下都是落花。")
    val third = original.copy(markdown = "走到桥上，天刚好放晴。")
    try {
        runOnMainSync {
            screen.setContent {
                WarmTheme {
                    CompositionLocalProvider(LocalAnnualDatabase provides db) {
                        val rows by remember(db) { db.diaries().observeAll() }.collectAsState(initial = emptyList())
                        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                            val item=rows.find { it.id == original.id }
                            RecordInputScope("diary/"+original.id, item!=null) {
                                if(item!=null) RecordComments(item.id, true, item.comments, revision = item::editorRevision)
                                else androidx.compose.material3.Text("等待恢复")
                            }
                        }
                    }
                }
            }
        }
        tap("写评论")
        check(await(null).performAction(Node.ACTION_SET_TEXT, Bundle().apply {
            putCharSequence(Node.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, mine)
        }))
        await(mine)
        // The parent read page goes away before the comment dialog can
        // react to a deletion. Undoing that deletion must restore the draft.
        val stamp = System.currentTimeMillis()
        db.diaries().save(original.copy(deletedAt=stamp))
        await("等待恢复")
        check(db.trash().restore(original.id,true,stamp))
        await(mine)
        db.diaries().save(second)
        tap("保存评论")
        await(second.markdown)
        tap("取消")
        await(mine)
        check(db.diaries().find(original.id) == second)
        tap("保存评论")
        await(second.markdown)
        db.diaries().save(third)
        tap("仍然保存")
        await(third.markdown)
        check(db.diaries().find(original.id) == third)
        SystemClock.sleep(550)
        await(third.markdown)
        val shot = checkNotNull(uiAutomation.takeScreenshot())
        try {
            File(targetContext.cacheDir, "comment-recovery.png").outputStream().use {
                check(shot.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
        } finally { shot.recycle() }
        tap("仍然保存")
        await(mine)
        val saved = checkNotNull(db.diaries().find(original.id))
        check(saved.comments.single().text == mine && saved.copy(comments = emptyList()) == third)
    } finally { runOnMainSync { screen.finish() } }
}
