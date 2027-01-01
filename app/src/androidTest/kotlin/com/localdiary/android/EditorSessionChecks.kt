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
import androidx.compose.foundation.layout.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.*
import android.view.View
import android.view.ViewGroup
import android.view.inspector.WindowInspector
import com.localdiary.android.data.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.LocalDate
import java.time.ZonedDateTime
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference

// Drive actual editor controls across Android activity recreation, including a
// draft whose last attachment disappears before the new Activity is attached.
internal fun Instrumentation.verifyEditorSession() {
    val app = targetContext.applicationContext as DiaryApplication
    check(app.packageName.endsWith(".daycheck"))
    val drafts = app.drafts
    val photos = app.photos
    val key = "new-diary/" + UUID.randomUUID()
    val quick = "quick/" + UUID.randomUUID()
    val food = "new-food/" + UUID.randomUUID()
    val foodKey = "moment/" + food
    // Thought.createdAt is stored as epoch milliseconds.
    val now = ZonedDateTime.now().minusDays(1).truncatedTo(java.time.temporal.ChronoUnit.MILLIS)
    val flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
    val screen = AtomicReference<MainActivity?>()
    val refs = mutableListOf<String>()
    fun stage(bytes: ByteArray) = photos.restoreDraftPhoto(UUID.randomUUID().toString(),
        bytes.size.toLong()) { bytes.inputStream() }.also { refs += it }
    fun photo(color: Int): String {
        val data = ByteArrayOutputStream()
        val b = Bitmap.createBitmap(320, 128, Bitmap.Config.ARGB_8888)
        b.eraseColor(color)
        b.compress(Bitmap.CompressFormat.PNG, 100, data)
        b.recycle()
        return stage(data.toByteArray())
    }
    val listen = object : Application.ActivityLifecycleCallbacks {
        override fun onActivityPostCreated(activity: Activity, savedInstanceState: Bundle?) {
            if (activity !is MainActivity) return
            val slot = activity.intent.getStringExtra("fixture") ?: return
            activity.setContent { WarmTheme { Column(Modifier.fillMaxSize().systemBarsPadding()) {
                if (slot == quick) {
                    QuickThoughtComposer(app.maps, emptyList(), photos, false, now, 0, null,
                        {}, { _,_,_,_,_,_,_-> }, {}, quick)
                } else {
                    val thought = if (slot == food) Thought(food, now.toInstant().toEpochMilli(),
                        now.zone.id, "", true, FoodDetails(FoodKind.Drink)) else null
                    RecordEditor(slot, slot == key, "", emptyList(), now.toLocalDate(), photos,
                        false, onBack = {}, thought = thought, onSave = { _,_,_,_,_,_,_,_-> }, onDelete = null)
                }
            } } }
        }
        override fun onActivityCreated(a: Activity, b: Bundle?) {}
        override fun onActivityStarted(a: Activity) {}
        override fun onActivityResumed(a: Activity) { if (a is MainActivity) screen.set(a) }
        override fun onActivityPaused(a: Activity) {}
        override fun onActivityStopped(a: Activity) {}
        override fun onActivitySaveInstanceState(a: Activity, b: Bundle) {}
        override fun onActivityDestroyed(a: Activity) {}
    }
    fun waitFor(label: String, ready: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + 20000
        while (!ready()) {
            check(SystemClock.uptimeMillis() < deadline) { label }
            SystemClock.sleep(50)
        }
    }
    // The animated drink header can prevent startActivitySync from returning
    // on a busy emulator. Wait for the requested editor's own window.
    fun launch(slot: String) {
        val previous = screen.get()
        app.startActivity(Intent(app, MainActivity::class.java).addFlags(flags).putExtra("fixture", slot))
        waitFor("Editor not ready: $slot") {
            val opened = screen.get()
            opened != null && opened !== previous && opened.intent.getStringExtra("fixture") == slot &&
                !opened.isDestroyed // The quick composer dialog can own window focus.
        }
    }
    fun node(n: Node?, label: String): Node? {
        if (n == null) return null
        if (n.isVisibleToUser && (n.text?.toString() == label || n.contentDescription?.toString() == label)) return n
        for (i in 0 until n.childCount) node(n.getChild(i), label)?.let { return it }
        return null
    }
    fun root(view: View): RootForTest? {
        if (view is RootForTest) return view
        if (view is ViewGroup) for (i in 0 until view.childCount) root(view.getChildAt(i))?.let { return it }
        return null
    }
    // A binder walk of every accessibility node can outlast the snackbar on a
    // slow emulator. Resolve its visible Compose action in-process instead.
    fun clickVisible(label: String): Boolean {
        var hit = false
        runOnMainSync {
            for (window in WindowInspector.getGlobalWindowViews().asReversed()) {
                if (!window.isShown) continue
                val owner = root(window)?.semanticsOwner ?: continue
                val target = owner.getAllSemanticsNodes(true).lastOrNull { n ->
                    val click = n.config.getOrNull(SemanticsActions.OnClick)
                    click != null && !n.boundsInWindow.isEmpty &&
                        (click.label == label || n.config.getOrNull(SemanticsProperties.Text)?.any { it.text == label } == true)
                } ?: continue
                hit = target.config[SemanticsActions.OnClick].action?.invoke() == true
                if (hit) break
            }
        }
        return hit
    }
    fun tap(label: String, action: Int = Node.ACTION_CLICK) = waitFor("Missing " + label) {
        if (label == "撤销" || label == "查看图片") return@waitFor clickVisible(label)
        if (android.os.Build.VERSION.SDK_INT >= 33) uiAutomation.clearCache()
        var n = node(uiAutomation.rootInActiveWindow, label)
        while (n != null) {
            if ((action != Node.ACTION_CLICK || n.isClickable) && n.performAction(action)) return@waitFor true
            n = n.parent
        }
        false
    }
    fun rotate() {
        val before = checkNotNull(screen.get())
        runOnMainSync { before.recreate() }
        waitFor("activity not recreated") { screen.get() !== before && before.isDestroyed }
    }
    fun removeBothInOneFrame() = waitFor("Two visible remove controls") {
        var hit = false
        runOnMainSync {
            for (window in WindowInspector.getGlobalWindowViews().asReversed()) {
                if (!window.isShown) continue
                val owner = root(window)?.semanticsOwner ?: continue
                val buttons = owner.getAllSemanticsNodes(true).filter { node ->
                    !node.boundsInWindow.isEmpty &&
                        "移除图片" in node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() &&
                        node.config.getOrNull(SemanticsActions.OnClick)?.action != null
                }.sortedBy { it.boundsInWindow.left }
                if (buttons.size != 2) continue
                val actions = buttons.map { checkNotNull(it.config[SemanticsActions.OnClick].action) }
                hit = actions.all { it() }
                break
            }
        }
        hit
    }
    fun files(vararg ids: String) = ids.all { photos.readableFile(it).isFile }
    fun media() = drafts.read(key)?.attachedPhotos().orEmpty()
    fun inTray() = drafts.read(key)?.trayPhotos().orEmpty()
    app.registerActivityLifecycleCallbacks(listen)
    try {
        val image = photo(0xffadc9c6.toInt())
        val wave = ByteBuffer.allocate(44 + 16000).order(ByteOrder.LITTLE_ENDIAN)
        wave.put("RIFF".toByteArray()).putInt(wave.capacity() - 8).put("WAVEfmt ".toByteArray())
            .putInt(16).putShort(1).putShort(1).putInt(8000).putInt(16000).putShort(2).putShort(16)
            .put("data".toByteArray()).putInt(16000)
        val sound = stage(wave.array())
        val spare = photo(0xff98bbda.toInt())
        val original = DiaryPhotoLayout(listOf("午后", "回家"), listOf(image)).withVoice(image, sound)
        drafts.write(key, LocalDate.now().toEpochDay(), original.body, original.photos, emptyList(), null,
            original.offsets, tray = listOf(spare), crops = mapOf(image to "first-photo"))
        launch(key)
        tap("照片选项")
        tap("移除照片和录音")
        waitFor("remove pair") { media().isEmpty() }
        rotate()
        check(files(image, sound))
        tap("撤销")
        waitFor("undo pair") { media() == original.photos }
        check(files(image, sound))
        check(drafts.read(key)?.getString("body") == original.body)
        check(drafts.read(key)?.photoOffsets() == original.offsets)
        check(drafts.read(key).cropLinks()[image] == "first-photo")

        tap("照片选项")
        tap("裁剪照片")
        tap("1:1")
        tap("应用裁剪")
        waitFor("crop") { media().firstOrNull()?.let { it != image } == true }
        val cropped = media().first()
        check(drafts.read(key).cropLinks()[cropped] == "first-photo")
        rotate()
        tap("撤销")
        waitFor("undo crop") { media() == original.photos && !files(cropped) }
        check(drafts.read(key).cropLinks()[image] == "first-photo")
        tap("托盘照片 1")
        waitFor("place photo") { spare in media() }
        tap("撤销")
        waitFor("undo placement") { media() == original.photos && inTray() == listOf(spare) }
        tap("托盘照片 1", Node.ACTION_LONG_CLICK)
        tap("移出托盘")
        waitFor("remove spare") { inTray().isEmpty() }
        rotate()
        tap("撤销")
        waitFor("recover tray") { inTray() == listOf(spare) && files(spare) }

        for (slot in listOf(quick, food)) {
            val id = if (slot == food) foodKey else quick
            val ref = photo(0xffecc5ac.toInt())
            val state = JSONObject().put("photos", JSONArray(listOf(ref))).put("start", now.toString()).put("body", "")
            if (slot == food) state.put("kind", "Drink").put("shop", "海边")
            drafts.writeMoment(id, state.put("source", ref))
            launch(slot)
            tap("查看图片")
            tap("裁剪照片")
            tap("1:1")
            tap("应用裁剪")
            waitFor("remap cropped photo metadata " + slot) {
                val saved = drafts.read(id)
                val crop = saved?.strings("photos")?.singleOrNull()
                crop != null && crop != ref && saved.optString("source") == crop
            }
            val result = checkNotNull(drafts.read(id)).getString("source")
            rotate()
            tap("撤销")
            waitFor("keep original " + slot) { drafts.read(id)?.optString("source") == ref && files(ref) && !files(result) }
            tap("移除图片")
            waitFor("removed " + slot) { drafts.read(id)?.strings("photos").isNullOrEmpty() }
            rotate()
            check(files(ref))
            tap("撤销")
            waitFor("restore photo " + slot) { drafts.read(id)?.strings("photos") == listOf(ref) }
            waitFor("source after undo " + slot) { drafts.read(id)?.optString("source") == ref }
            check(drafts.read(id)?.optString("start") == now.toString()) { "Record timestamp changed after undo" }
            check(files(ref))
            tap("移除图片")
            waitFor("removed again") { drafts.read(id)?.strings("photos").isNullOrEmpty() }
            runOnMainSync { screen.get()?.finish() }
            waitFor("orphaned photo") { !files(ref) }
        }
        val first = photo(0xff91a0ac.toInt())
        val last = photo(0xffa18480.toInt())
        drafts.writeMoment(quick, JSONObject().put("photos", JSONArray(listOf(first, last)))
            .put("body", "在海边").put("start", now.toString()))
        launch(quick)
        removeBothInOneFrame()
        waitFor("two taps leave no stale photo") {
            drafts.read(quick)?.strings("photos")==emptyList<String>() && !files(first) && files(last)
        }
        tap("撤销")
        waitFor("only restore the last removed photo") {
            drafts.read(quick)?.strings("photos")==listOf(last) && !files(first) && files(last)
        }
    } finally {
        app.unregisterActivityLifecycleCallbacks(listen)
        runOnMainSync {
            screen.get()?.finish()
            listOf(key, quick, foodKey).forEach(drafts::clear)
        }
        refs.forEach(photos::discardDraftPhoto)
    }
}
