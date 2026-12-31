package com.localdiary.android

import android.app.Activity
import android.app.Application
import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.RectF
import android.os.Bundle
import android.os.Parcel
import android.os.Process
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.inspector.WindowInspector
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import com.localdiary.android.data.LocalPhotos
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.LocalDate
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject

private const val COLD_DRAFT = "new-diary/test-cold-draft"
private const val COLD_RECEIPT = "synthetic-completed-import"
private val fixtureDay = LocalDate.of(2027, 2, 5)
private const val firstEnding = "这里还没写完"
private const val finalEnding = "写完了，明天见🌙"
private val styled = listOf(InkRun(0, 2, Strong or Underlined), InkRun(4, 9, Marked)).encoded()

private fun LocalPhotos.seedColdDraft(drafts: DiaryDrafts) {
    fun stage(bytes: ByteArray) = restoreDraftPhoto(UUID.randomUUID().toString(), bytes.size.toLong()) {
        bytes.inputStream()
    }
    fun picture(index: Int): String {
        val image = Bitmap.createBitmap(180, 130, Bitmap.Config.ARGB_8888)
        val output = ByteArrayOutputStream()
        try {
            image.eraseColor(0xff95abbe.toInt() + index * 257)
            check(image.compress(Bitmap.CompressFormat.PNG, 100, output))
        } finally { image.recycle() }
        return stage(output.toByteArray())
    }
    val input = picture(0)
    val cropped = try {
        runBlocking { stageCrop(input, RectF(.2f, .1f, .8f, .9f), false) }
    } finally { discardDraftPhoto(input) }
    val wave = ByteBuffer.allocate(16044).order(ByteOrder.LITTLE_ENDIAN)
    wave.put("RIFF".toByteArray()).putInt(16036).put("WAVEfmt ".toByteArray()).putInt(16)
        .putShort(1).putShort(1).putInt(8000).putInt(16000).putShort(2).putShort(16)
        .put("data".toByteArray()).putInt(16000)
    val voice = stage(wave.array())
    val source = DiaryPhotoLayout(listOf("沿岸的灯亮起来，海风把窗帘吹开了。".repeat(2300),
        "在天黑前赶到了码头。", firstEnding), listOf(cropped, picture(1))).withVoice(cropped, voice)
    val gallery = source.insertGallery(2, 3, (2..9).map(::picture))
    val layout = gallery.writeConversation(gallery.runs.lastIndex, 0, 0, UUID.randomUUID().toString(),
        listOf(ChatLine(true, "走吗"), ChatLine(false, "来了")), "林禾", "海边")
    val last = layout.pieces().filterIsInstance<DiaryPiece.Prose>().last()
    drafts.write(COLD_DRAFT, fixtureDay.toEpochDay(), layout.body, layout.photos, emptyList(), null,
        layout.offsets, tray = listOf(picture(10), cropped), added = listOf("p1"), removed = listOf("p2"),
        position = intArrayOf(last.run, last.start + 3, 0), crops = mapOf(cropped to "source-original"), lettering = styled, photoReceipt = COLD_RECEIPT)

    fun point(run: Int, caret: Int) = layout.restoreCursor(JSONArray(listOf(run, caret, 0)))
    val afterChat = point(last.run, 4)
    check(afterChat.run.intValue == last.run && afterChat.caret.intValue == last.start)
    val afterAudio = point(1, 3)
    check(afterAudio.run.intValue == 2 && afterAudio.caret.intValue == 0)
    val group = layout.pieces().filterIsInstance<DiaryPiece.Gallery>().single()
    val afterGallery = point(group.firstRun + 1, 0)
    check(afterGallery.run.intValue == group.lastRun && afterGallery.caret.intValue == group.until)
    val symbols = DiaryPhotoLayout(listOf("🌙天亮了"), emptyList())
    check(symbols.restoreCursor(JSONArray(listOf(0, 1))).caret.intValue == 2)
}

private fun LocalPhotos.verifyColdContents(row: JSONObject, end: String): DiaryPhotoLayout {
    check(row.getLong("day") == fixtureDay.toEpochDay())
    check(row.getString("lettering") == styled)
    check(row.strings("added") == listOf("p1") && row.strings("removed") == listOf("p2"))
    val layout = DiaryPhotoLayout.from(row.getString("body"), row.attachedPhotos(), row.photoOffsets())
    check(layout.body.endsWith(end) && layout.body.length > 38000)
    check(layout.photos.size == 11 && layout.voices[layout.photos[0]] == layout.photos[1])
    check(layout.pieces().filterIsInstance<DiaryPiece.Gallery>().single().refs.size == 8)
    check(layout.pieces().filterIsInstance<DiaryPiece.Conversation>().single().partnerName == "林禾")
    check(row.cropLinks() == mapOf(layout.photos.first() to "source-original"))
    check(row.trayPhotos().size == 2 && row.trayPhotos().last() == layout.photos.first())
    check(row.strings("photos").size == 12 && row.strings("photos").all { readableFile(it).length() > 0 })
    return layout
}

// Run coldWrite and coldRead as separate instrumentation invocations. Only the
// disposable test APK may carry this one synthetic draft across processes.
internal fun Instrumentation.verifyColdDraft(reopen: Boolean) {
    val app = targetContext.applicationContext as DiaryApplication
    check(app.packageName.endsWith(".daycheck"))
    val photos = app.photos
    val drafts = app.drafts
    val marker = app.getSharedPreferences("cold-check", 0)
    if (!reopen) {
        photos.seedColdDraft(drafts)
    } else {
        check(marker.contains("pid") && marker.getInt("pid", -1) != Process.myPid())
    }
    val row = checkNotNull(drafts.read(COLD_DRAFT))
    val expected = if (reopen) finalEnding else firstEnding
    val layout = photos.verifyColdContents(row, expected)
    val last = layout.pieces().filterIsInstance<DiaryPiece.Prose>().last()
    val position = row.getJSONArray("position")
    check(position.getInt(0) == last.run && position.getInt(1) == last.start + 3) { "Wrong saved cursor " + position }
    val staged = row.strings("photos").map(photos::readableFile)
    if (reopen) check(row.getLong("updatedAt") == marker.getLong("stamp", -1))
    val screen = AtomicReference<MainActivity?>()
    val maxSize = AtomicInteger(0)
    val batch = AtomicInteger(0)
    val hooks = object : Application.ActivityLifecycleCallbacks {
        override fun onActivityPostCreated(a: Activity, state: Bundle?) {
            if (a !is MainActivity || !a.intent.hasExtra("cold")) return
            a.setContent { WarmTheme {
                Column(Modifier.fillMaxSize().background(CardPaper).systemBarsPadding().imePadding()) {
                    // Simulate restoring an old pending request after its copy was
                    // committed. Its original content URI is no longer available.
                    if (reopen) StageEditorPhotos(EditorPhotoBatch(listOf("content://example.invalid/expired"),
                        PhotoDestination.Inline, false, before = "older-revision", id = COLD_RECEIPT), photos,
                        target = { PhotoBatchTarget(COLD_DRAFT, layout.photos, receipt = row.optString("photoReceipt")) },
                        finished = { batch.set(if (it == PhotoBatchResult.AlreadyAttached) 1 else -1) }) { _, _ -> error("Batch attached twice") }
                    RecordEditor(COLD_DRAFT, true, "", emptyList(), fixtureDay, photos, false, onBack = {},
                        addedPeople = row.strings("added"), removedPeople = row.strings("removed"),
                        onSave = { _,_,_,_,_,_,_,_ -> error("Unexpected save") }, onDelete = null)
                }
            } }
        }
        override fun onActivityPostSaveInstanceState(a: Activity, state: Bundle) {
            if (a !is MainActivity || !a.intent.hasExtra("cold")) return
            val parcel = Parcel.obtain()
            try {
                parcel.writeBundle(state)
                maxSize.set(maxOf(maxSize.get(), parcel.dataSize()))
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
    fun await(label: String, condition: () -> Boolean) {
        val until = SystemClock.uptimeMillis() + 24000
        do {
            var done = false
            runOnMainSync { done = condition() }
            if (done) return
            SystemClock.sleep(100)
        } while (SystemClock.uptimeMillis() < until)
        error(label)
    }
    fun root(v: View): RootForTest? {
        if (v is RootForTest) return v
        if (v is ViewGroup) for (i in 0 until v.childCount) root(v.getChildAt(i))?.let { return it }
        return null
    }
    fun ending(text: String): SemanticsNode? = WindowInspector.getGlobalWindowViews().asSequence()
        .filter { it.isShown }.mapNotNull { root(it)?.semanticsOwner }
        .flatMap { it.getAllSemanticsNodes(true).asSequence() }
        .firstOrNull { it.config.getOrNull(SemanticsProperties.EditableText)?.text == text }
    fun openAtCaret(text: String) = await("Editor did not resume at the saved paragraph") {
        val entry = ending(text) ?: return@await false
        entry.config.getOrNull(SemanticsProperties.TextSelectionRange) == TextRange(3) &&
            !entry.boundsInWindow.isEmpty
    }
    var done = false
    app.registerActivityLifecycleCallbacks(hooks)
    try {
        // The keyboard companion keeps drawing while the caret is active.
        // Wait for the actual editor state below instead of a global idle.
        app.startActivity(Intent(app, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK).putExtra("cold", true))
        await("Editor did not start") { screen.get()?.hasWindowFocus() == true }
        openAtCaret(expected)
        if (!reopen) {
            runOnMainSync {
                check(ending(expected)?.config?.getOrNull(SemanticsActions.SetText)?.action?.invoke(
                    AnnotatedString(finalEnding)) == true)
            }
            await("typing lost") { ending(finalEnding) != null && drafts.read(COLD_DRAFT)?.getString("body")?.endsWith(finalEnding) == true }
            runOnMainSync {
                check(ending(finalEnding)?.config?.getOrNull(SemanticsActions.SetSelection)?.action?.invoke(3, 3, false) == true)
            }
            openAtCaret(finalEnding)
            val old = checkNotNull(screen.get())
            runOnMainSync { old.recreate() }
            await("rotation") { old.isDestroyed && screen.get() !== old }
            openAtCaret(finalEnding)
            check(maxSize.get() in 1..70000) { "Activity state exceeded 70 KB: " + maxSize.get() }
        } else {
            check(batch.get() == 1)
        }
        runOnMainSync { screen.get()?.finish() }
        await("close") { screen.get()?.isDestroyed == true }
        val saved = checkNotNull(drafts.read(COLD_DRAFT))
        photos.verifyColdContents(saved, finalEnding)
        val caret = saved.getJSONArray("position")
        check(caret.getInt(1) == last.start + 3) { "Cursor lost on pause " + caret }
        if (!reopen) {
            check(photos.draftPreferences.edit().commit())
            check(marker.edit().putInt("pid", Process.myPid()).putLong("stamp", saved.getLong("updatedAt")).commit())
        } else {
            check(saved.getLong("updatedAt") == marker.getLong("stamp", -1))
        }
        done = true
    } finally {
        app.unregisterActivityLifecycleCallbacks(hooks)
        if (!done || reopen) {
            runOnMainSync { screen.get()?.finish(); drafts.clear(COLD_DRAFT) }
            marker.edit().clear().commit()
            if (done) check(staged.none { it.exists() })
        }
    }
}
