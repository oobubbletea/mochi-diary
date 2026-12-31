package com.localdiary.android

import android.app.Instrumentation
import android.content.Intent
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo as Node
import androidx.activity.compose.setContent
import androidx.compose.material3.Text
import androidx.compose.runtime.key
import java.time.ZonedDateTime
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

internal fun Instrumentation.verifyDraftWindows() {
    val app = targetContext.applicationContext as DiaryApplication
    check(app.packageName.endsWith(".daycheck"))
    val store = app.drafts
    val activity = startActivitySync(Intent(app, MainActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
    fun find(node: Node?, label: String): Node? {
        if (node == null) return null
        if (node.text?.toString() == label || node.contentDescription?.toString() == label) return node
        for (i in 0 until node.childCount) find(node.getChild(i), label)?.let { return it }
        return null
    }
    fun await(visible: String, absent: String? = null) {
        val end = SystemClock.uptimeMillis() + 15000
        while (SystemClock.uptimeMillis() < end) {
            uiAutomation.clearCache()
            val root = uiAutomation.rootInActiveWindow
            if (find(root, visible) != null && (absent == null || find(root, absent) == null)) return
            SystemClock.sleep(110)
        }
        error("Draft choice visibility mismatch: $visible / $absent")
    }
    try {
        for (kind in RecordKind.entries) {
            val diary = kind == RecordKind.Diary
            val id = if (diary) "new-diary/" + UUID.randomUUID() else freshMomentKey(kind)
            val now = ZonedDateTime.now()
            val day = if (diary) diaryAttributionDay(now, null, app.diaryCutoff()) else now.toLocalDate()
            val another = if (diary) "另写一篇" else "另记一条"
            val initial = "窗外有只麻雀"
            val revised = "窗外来了两只麻雀"
            fun put(text: String) {
                if (diary) store.write(id, day.toEpochDay(), text, emptyList(), emptyList(), null)
                else store.writeMoment(id, JSONObject().put("body", text).put("start", now.toString())
                    .put("photos", JSONArray()).apply { if (kind == RecordKind.Food) put("kind", "Meal") })
            }
            try {
                put(initial)
                val old = store.diaryChoices(listOf(id)).single()
                val removal = DraftRemoval(id, store.rawDraft(id))
                runOnMainSync { activity.setContent { WarmTheme { key(kind) {
                    WidgetEntry(app, kind, {}) { Text("已进入编辑") }
                } } } }
                await(initial)
                runOnMainSync {
                    check(store.canResume(old))
                    store.enterEditor(id)
                    check(!store.canResume(old) && !removal.claim(store))
                }
                await(another, initial)
                runOnMainSync {
                    put(revised)
                    store.leaveEditor(id)
                    check(!store.canResume(old) && !removal.claim(store))
                }
                await(revised, initial)
                runOnMainSync {
                    val current = DraftRemoval(id, store.rawDraft(id))
                    check(current.claim(store) && !current.claim(store))
                }
                await(another, revised)
                runOnMainSync { store.endWrite(id) }
                await(revised)
                store.clear(id)
                await(another, revised)
                check(store.rawDraft(id) == (null to null))
            } finally {
                runOnMainSync { store.leaveEditor(id); store.endWrite(id) }
                store.clear(id)
            }
        }
    } finally { runOnMainSync { activity.finish() } }
}
