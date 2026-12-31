package com.localdiary.android

import android.app.Instrumentation
import android.content.ClipData
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo as Node
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import com.localdiary.android.data.PhotoCapture
import java.io.File
import java.time.LocalDate
import java.time.ZonedDateTime
import java.util.UUID
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject

private class ShareSamples(val app: DiaryApplication) : AutoCloseable {
    private val folder = File(app.cacheDir, "story-cards").apply { mkdirs() }
    private val files = mutableListOf<File>()
    val day = LocalDate.of(2025, 12, 28).toEpochDay()
    val diary = newShareKey(RecordKind.Diary)
    val first = picture(0xff90acaa.toInt())
    val second = picture(0xffa8bad8.toInt())
    val bad = picture(null)
    val intent get() = Intent(app, ReceivePhotosActivity::class.java).apply {
        action = Intent.ACTION_SEND_MULTIPLE
        type = "image/png"
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        putParcelableArrayListExtra(Intent.EXTRA_STREAM, arrayListOf(first, second))
        putExtra(Intent.EXTRA_TEXT, " 海边散步\r\n第二天 ")
        clipData = ClipData.newRawUri("photo", first).apply { addItem(ClipData.Item(second)) }
    }

    private fun picture(color: Int?): Uri {
        val file = File(folder, "share-check-" + UUID.randomUUID() + ".png").also(files::add)
        if (color == null) file.writeText("not an image") else {
            val image = Bitmap.createBitmap(97, 119, Bitmap.Config.ARGB_8888)
            image.eraseColor(color)
            file.outputStream().use { check(image.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            image.recycle()
        }
        return FileProvider.getUriForFile(app, app.packageName + ".cards", file)
    }

    override fun close() {
        files.forEach { it.delete() }
    }
}

private class ShareHost : ViewModelStoreOwner {
    override val viewModelStore = ViewModelStore()
    val model = ViewModelProvider(this, ViewModelProvider.NewInstanceFactory())[PhotoShareModel::class.java]
}

internal fun Instrumentation.verifyIncomingShare() = runBlocking {
    val app = targetContext.applicationContext as DiaryApplication
    check(app.packageName.endsWith(".daycheck"))
    val drafts = app.drafts
    val photos = app.photos
    val hosts = mutableListOf<ShareHost>()
    val keys = mutableSetOf<String>()
    val scratch = mutableSetOf<String>()
    fun staged() = File(app.filesDir, "draft-photos").listFiles().orEmpty().map { it.name }.toSet()
    val baseline = staged()
    suspend fun choose(key: String, kind: RecordKind, paths: List<String>, caption: String? = null,
                       cancel: Boolean = false): PhotoShareModel {
        val model = ShareHost().also(hosts::add).model
        withContext(Dispatchers.Main) {
            model.choose(kind, paths, key, app, caption)
            if (cancel) model.cancel()
        }
        withTimeout(25_000) { while (model.loading) delay(50) }
        model.entry?.key()?.let(keys::add)
        return model
    }
    ShareSamples(app).use { s ->
        val key = s.diary.also(keys::add)
        val paths = listOf(s.first.toString(), s.second.toString())
        val caption = checkNotNull(s.intent.photoCaption())
        check(s.intent.photoStreams() == paths && caption == "海边散步\n第二天")
        check(s.intent.putExtra(Intent.EXTRA_TEXT, "<!-- diary-voice -->").photoCaption() != DiaryPhotoLayout.voiceMarker)
        check(s.intent.putExtra(Intent.EXTRA_TEXT, s.first.toString()).photoCaption() == null)
        val notes = arrayListOf<CharSequence>("海边", "黄昏", "海边", s.first.toString())
        check(s.intent.putCharSequenceArrayListExtra(Intent.EXTRA_TEXT, notes).photoCaption() == "海边\n黄昏")
        check(s.intent.putParcelableArrayListExtra(Intent.EXTRA_STREAM, arrayListOf(s.first, Uri.parse("file:///nonexistent"))).photoStreams().isEmpty())
        val one = Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, s.first)
        one.clipData = ClipData.newPlainText("caption", "合照")
        check(one.photoCaption() == "合照" && one.journalText() == null && one.photoStreams() == paths.take(1))
        try {
            val old = photos.stageDraftPhotos(paths).also(scratch::addAll)
            drafts.write(key, s.day, "在这里", old.take(1), listOf("calm"), Place(22.5, 114.0, "花园"),
                listOf(1), previous = listOf("diary/previous"), tray = old, position = intArrayOf(1, 1, 3),
                crops = mapOf(old.first() to "parent"), lettering = "[]")
            drafts.saveConversation(key, s.day, "test", ChatDraft("小雪", "", emptyList(), "在路上", false))
            val snapshot = drafts.rawDraft(key)
            val initial = staged()
            val failure = choose(key, RecordKind.Diary, paths + s.bad.toString())
            check(failure.entry == null && failure.error != null && staged() == initial && drafts.rawDraft(key) == snapshot)
            check(choose(key, RecordKind.Diary, paths, cancel = true).entry == null)
            check(staged() == initial && drafts.rawDraft(key) == snapshot)

            val rejected = photos.stageDraftPhotos(paths).also(scratch::addAll)
            withContext(Dispatchers.Main) {
                val failed = runCatching {
                    drafts.publishPhotoDraft(RecordKind.Diary, key, snapshot, rejected, caption, PhotoCapture(), "failure") { name, data ->
                        photos.draftPreferences.edit().putString(name, data).apply()
                        false
                    }
                }
                check(failed.exceptionOrNull() is java.io.IOException && drafts.rawDraft(key) == snapshot && !drafts.isEditing(key))
            }
            val active = choose(key, RecordKind.Diary, paths, caption)
            val shared = checkNotNull(active.entry) { active.error.orEmpty() }
            check(shared.day == s.day && shared.diaryKey == key)
            val body = checkNotNull(drafts.read(key))
            val tray = body.trayPhotos()
            check(tray.size == 4 && tray.take(2) == old && body.attachedPhotos() == old.take(1))
            check(body.getString("body") == "在这里\n$caption" && body.photoOffsets() == listOf(1))
            check(body.getString("place") == "花园" && body.strings("previous") == listOf("diary/previous"))
            check(body.getJSONArray("position").getInt(2) == 3 && body.cropLinks()[old.first()] == "parent")
            check(drafts.rawDraft(key).second == snapshot.second)
            check(app.pendingPhotoShare(body.getString("photoReceipt")) == shared)
            val second = ShareHost().also(hosts::add)
            withContext(Dispatchers.Main) {
                check(!second.model.resume(drafts, shared))
                check(drafts.unfinished(RecordKind.Diary).none { it.key == key })
                hosts.single { it.model === active }.viewModelStore.clear()
                check(second.model.resume(drafts, shared))
            }
            val other = checkNotNull(choose(key, RecordKind.Diary, paths, "新的照片").entry)
            check(other.diaryKey != key && drafts.read(key)?.trayPhotos() == tray)
            check(drafts.read(other.key())?.attachedPhotos()?.size == 2)

            for (kind in listOf(RecordKind.Thought, RecordKind.Food)) {
                val next = newShareKey(kind).also(keys::add)
                val time = ZonedDateTime.now().minusDays(3)
                val data = JSONObject().put("photos", JSONArray()).put("body", "原文")
                    .put("manualPlace", true).put("manualTime", time.toString())
                if (kind == RecordKind.Food) data.put("kind", "Drink").put("shop", "海边")
                drafts.writeMoment(next, data)
                val entry = choose(next, kind, paths, caption).entry
                check(entry?.momentKey == next)
                val appended = checkNotNull(drafts.read(next))
                check(appended.getString("body") == "原文\n$caption")
                check(appended.getBoolean("manualPlace") && appended.strings("photos").size == 2)
                check(appended.getString("manualTime") == time.toString())
                if (kind == RecordKind.Food) check(appended.getString("shop") == "海边")
            }

            val race = newShareKey(RecordKind.Diary).also(keys::add)
            drafts.write(race, s.day, "还没写好", emptyList(), emptyList(), null)
            val previous = drafts.rawDraft(race)
            drafts.write(race, s.day, "刚刚写好", emptyList(), emptyList(), null)
            val receipt = UUID.randomUUID().toString()
            val raceEntry = withContext(Dispatchers.Main) {
                drafts.publishPhotoDraft(RecordKind.Diary, race, previous, rejected, caption, PhotoCapture(), receipt)
            }
            keys += raceEntry.key()
            check(raceEntry.key() != race && drafts.read(race)?.optString("body") == "刚刚写好")
            check(app.pendingPhotoShare(receipt) == raceEntry)
        } finally {
            withContext(Dispatchers.Main) {
                hosts.forEach { it.viewModelStore.clear() }
                keys.forEach { drafts.clear(it) }
            }
            scratch.forEach(photos::discardDraftPhoto)
        }
    }
    check(staged() == baseline)
    Unit
}

internal fun Instrumentation.verifyIncomingShareUi(missing: Boolean = false) = runBlocking {
    val app = targetContext.applicationContext as DiaryApplication
    check(app.packageName.endsWith(".daycheck"))
    val drafts = app.drafts
    fun find(label: String): Node {
        fun walk(node: Node?): Node? {
            if (node == null) return null
            if (node.isVisibleToUser && (node.contentDescription?.contains(label) == true || node.text?.contains(label) == true)) return node
            for (index in 0 until node.childCount) walk(node.getChild(index))?.let { return it }
            return null
        }
        val until = SystemClock.uptimeMillis() + 50_000
        do {
            uiAutomation.clearCache()
            walk(uiAutomation.rootInActiveWindow)?.let { return it }
            SystemClock.sleep(120)
        } while (SystemClock.uptimeMillis() < until)
        error("Missing $label")
    }
    fun tap(label: String) {
        fun control(): Node {
            var node = find(label)
            while (!node.isClickable) node = node.parent ?: error("Not clickable $label")
            return node
        }
        var node = control()
        val until = SystemClock.uptimeMillis() + 25_000
        while (!node.isEnabled) {
            check(SystemClock.uptimeMillis() < until) { "Disabled $label" }
            SystemClock.sleep(150)
            node = control()
        }
        check(node.performAction(Node.ACTION_CLICK))
        SystemClock.sleep(450)
    }
    fun shot(name: String) {
        SystemClock.sleep(450)
        check(uiAutomation.rootInActiveWindow?.packageName?.toString() == app.packageName)
        val bitmap = uiAutomation.takeScreenshot()
        try { File(app.cacheDir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        finally { bitmap.recycle() }
    }
    ShareSamples(app).use { s ->
        val key = if (missing) newShareKey(RecordKind.Thought) else s.diary
        if (missing) {
            drafts.writeMoment(key, JSONObject().put("body", "去公园晒晒太阳")
                .put("manualPlace", true).put("start", ZonedDateTime.now().minusDays(1).toString())
                .put("photos", JSONArray(listOf("draft:" + UUID.randomUUID()))))
        } else drafts.write(key, s.day, "等海边的风停下来。", emptyList(), emptyList(), Place(22.5,114.0,"花园"))
        val screen = startActivitySync(s.intent) as ReceivePhotosActivity
        val model = withContext(Dispatchers.Main) { ViewModelProvider(screen)[PhotoShareModel::class.java] }
        try {
            find("带上配文")
            if (missing) {
                tap("发碎碎念")
                tap("去公园晒晒太阳")
                val label = "照片 2，共 3 张"
                find(label)
                SystemClock.sleep(450)
                val rect = android.graphics.Rect()
                find(label).getBoundsInScreen(rect)
                check(!rect.isEmpty && uiAutomation.rootInActiveWindow?.packageName?.toString() == app.packageName)
                val down = SystemClock.uptimeMillis()
                for (action in listOf(android.view.MotionEvent.ACTION_DOWN, android.view.MotionEvent.ACTION_UP)) {
                    val event = android.view.MotionEvent.obtain(down, SystemClock.uptimeMillis(), action,
                        rect.exactCenterX(), rect.exactCenterY(), 0)
                    event.source = android.view.InputDevice.SOURCE_TOUCHSCREEN
                    try { sendPointerSync(event) } finally { event.recycle() }
                    SystemClock.sleep(60)
                }
                find("2 / 3")
                tap(app.getString(R.string.close))
                find(label)
                tap(app.getString(R.string.record_thought))
                find("第 1 个附件无法读取")
                shot("incoming-feedback")
                val retained = checkNotNull(drafts.read(key))
                check(retained.getString("body") == "去公园晒晒太阳")
                check(retained.strings("photos").size == 3 && retained.strings("photos").drop(1).all(app.photos::isImage))
                return@runBlocking
            }
            tap("带上配文")
            shot("incoming-picker")
            tap("写日记")
            find("等海边的风停下来。")
            shot("incoming-choices")
            tap("等海边的风停下来。")
            withTimeout(30_000) { while (model.entry == null && model.error == null) delay(100) }
            check(model.entry?.diaryKey == key) { model.error.orEmpty() }
            find("托盘照片 1")
            shot("incoming-tray")
            val stored = checkNotNull(drafts.read(key))
            check(stored.trayPhotos().size == 2 && stored.attachedPhotos().isEmpty())
            check(stored.getString("body") == "等海边的风停下来。\n海边散步\n第二天")
            check(stored.getLong("day") == s.day && stored.getString("place") == "花园")
        } finally {
            withContext(Dispatchers.Main) { screen.finish() }
            withTimeout(30_000) { while (!screen.isDestroyed) delay(80) }
            withContext(Dispatchers.Main) {
                check(!drafts.isEditing(key))
                drafts.clear(key)
            }
        }
    }
}
