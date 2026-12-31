package com.localdiary.android

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo as Node
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.compose.setContent
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.core.app.ActivityOptionsCompat
import androidx.core.content.FileProvider
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.LocalDate
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.runBlocking

private fun lost() = "draft:" + UUID.randomUUID()

internal fun Instrumentation.verifyDraftRepair() = runBlocking {
    val app = targetContext.applicationContext as DiaryApplication
    check(app.packageName.endsWith(".daycheck"))
    val photos = app.photos
    val location = File(app.filesDir, "draft-photos")
    fun inventory() = location.listFiles().orEmpty().toSet()
    val original = inventory()
    val folder = File(app.cacheDir, "story-cards").apply { mkdirs() }
    val image = File.createTempFile("sample-", ".png", folder)
    val sound = File.createTempFile("sample-", ".wav", folder)
    val broken = File.createTempFile("sample-", ".png", folder)
    val held = mutableSetOf<String>()
    val key = newShareKey(RecordKind.Diary)
    val a = lost()
    val b = lost()
    val voice = lost()
    val tail = lost()
    val single = lost()
    val saved = UUID.randomUUID().toString()
    val layout = DiaryPhotoLayout(listOf("前后"), emptyList()).insertGallery(0, 1, listOf(a, b))
        .withVoice(b, voice).let { it.insert(it.runs.lastIndex, it.runs.last().length, listOf(single)) }
    val tray = listOf(b, tail)
    val target = PhotoBatchTarget(key, layout.photos, tray, layout.body, layout.offsets)
    fun link(file: File) = FileProvider.getUriForFile(app, app.packageName + ".cards", file).toString()
    try {
        image.writeBytes(context.assets.open("sample-coffee.png").use { it.readBytes() })
        sound.writeBytes(ByteBuffer.allocate(44 + 16000).order(ByteOrder.LITTLE_ENDIAN)
            .put("RIFF".toByteArray()).putInt(16036).put("WAVEfmt ".toByteArray())
            .putInt(16).putShort(1).putShort(1).putInt(8000).putInt(16000).putShort(2).putShort(16)
            .put("data".toByteArray()).putInt(16000).array())
        broken.writeText("not a photo")
        val choices = photos.missingSlots(layout.photos, tray, layout, emptySet()).associateBy { it.ref }
        check(choices.size == 5 && choices.getValue(a).media == RepairMedia.Photo)
        check(choices.getValue(b).media == RepairMedia.Photo && choices.getValue(tail).media == RepairMedia.Visual)
        check(choices.getValue(single).media == RepairMedia.File)
        check(choices.getValue(voice).media == RepairMedia.Voice)
        check(photos.missingSlots(listOf(saved, single), emptyList(), null, emptySet()).single().media == RepairMedia.Photo)
        fun request(ref: String, file: File) = EditorPhotoBatch(listOf(link(file)), PhotoDestination.Inline,
            false, before = target.revision(PhotoDestination.Inline), repair = choices.getValue(ref))
        suspend fun refused(req: EditorPhotoBatch, result: PhotoBatchResult) {
            val before = inventory()
            check(photos.deliverEditorBatch(req, { target }) { _, _ -> error("stale or wrong file was used") } == result)
            check(inventory() == before)
        }
        refused(request(b, sound), PhotoBatchResult.PhotoRequired)
        refused(request(voice, image), PhotoBatchResult.AudioRequired)
        refused(request(single, broken), PhotoBatchResult.WrongType)
        refused(request(a, image).copy(before = "old"), PhotoBatchResult.Changed)
        refused(request(a, image).copy(repair = RepairSlot(saved, RepairMedia.Photo, "")), PhotoBatchResult.Changed)
        val found = photos.readableFile(a)
        check(!found.exists())
        found.parentFile?.mkdirs()
        found.writeBytes(image.readBytes())
        held += a
        refused(request(a, image), PhotoBatchResult.Changed)
        check(found.readBytes().contentEquals(image.readBytes()))

        suspend fun replace(request: EditorPhotoBatch): String {
            val restored = PickerStore().restoreBatch(key, PickerStore().saveBatch(key, request))
            check(restored == request)
            var result: String? = null
            check(photos.deliverEditorBatch(restored, { target }) { _, refs ->
                result = refs.single()
                held += refs
            } == PhotoBatchResult.Attached)
            return checkNotNull(result)
        }
        val photo = replace(request(b, image))
        val soundRef = replace(request(voice, sound))
        val changed = layout.copy(photos = layout.photos.replaceSlot(b, photo).replaceSlot(voice, soundRef))
        val newTray = tray.replaceSlot(b, photo)
        check(changed.voices[photo] == soundRef)
        check(changed.pieces().filterIsInstance<DiaryPiece.Gallery>().single().refs == listOf(a, photo))
        check(changed.runs == layout.runs && changed.offsets == layout.offsets)
        check(newTray == listOf(photo, tail))
        check(photos.readableFile(soundRef).readBytes().contentEquals(sound.readBytes()))
        check(photos.draftAttachmentMissing(b) && photos.draftAttachmentMissing(voice))
        check(photos.missingSlots(changed.photos, newTray, changed, emptySet()).map { it.ref } == listOf(single, tail))
    } finally {
        held.forEach(photos::discardDraftPhoto)
        listOf(image, sound, broken).forEach { it.delete() }
    }
    check(inventory() == original)
}

internal fun Instrumentation.verifyRepairUi() {
    val app = targetContext.applicationContext as DiaryApplication
    check(app.packageName.endsWith(".daycheck"))
    val sample = File.createTempFile("repair-", ".png", File(app.cacheDir, "story-cards").apply { mkdirs() })
    sample.writeBytes(context.assets.open("sample-coffee.png").use { it.readBytes() })
    val uri = FileProvider.getUriForFile(app, app.packageName + ".cards", sample)
    val id = newShareKey(RecordKind.Diary)
    val first = lost()
    val second = lost()
    val layout = DiaryPhotoLayout(listOf("出发。回来。"), emptyList()).insertGallery(0, 3, listOf(first, second))
    val count = AtomicInteger()
    val owner = object : ActivityResultRegistryOwner {
        override val activityResultRegistry = object : ActivityResultRegistry() {
            override fun <I,O> onLaunch(requestCode: Int, contract: ActivityResultContract<I,O>,
                input: I, options: ActivityOptionsCompat?) {
                check(contract is ActivityResultContracts.OpenDocument)
                check((input as Array<*>).toList() == listOf("image/*"))
                if (count.incrementAndGet() == 1) dispatchResult(requestCode, Activity.RESULT_CANCELED, null)
                else dispatchResult(requestCode, Activity.RESULT_OK, Intent().setData(uri))
            }
        }
    }
    fun find(n: Node?, label: String): Node? {
        if (n == null) return null
        if (n.isVisibleToUser && (n.text?.toString() == label || n.contentDescription?.toString() == label)) return n
        for (i in 0 until n.childCount) find(n.getChild(i), label)?.let { return it }
        return null
    }
    fun waitFor(label: String, tap: Boolean = false, hold: Boolean = false) {
        val deadline = SystemClock.uptimeMillis() + 35_000
        do {
            if (android.os.Build.VERSION.SDK_INT >= 33) uiAutomation.clearCache()
            val window = uiAutomation.rootInActiveWindow?.takeIf { it.packageName?.toString() == app.packageName }
            var node = find(window, label)
            if (!tap && !hold && node != null) return
            while (node != null && !(if (hold) node.isLongClickable else node.isClickable)) node = node.parent
            if (node != null && node.isEnabled && node.performAction(if (hold) Node.ACTION_LONG_CLICK else Node.ACTION_CLICK)) return
            SystemClock.sleep(80)
        } while (SystemClock.uptimeMillis() < deadline)
        error("Missing control $label")
    }
    fun shot(name: String) {
        SystemClock.sleep(480)
        check(uiAutomation.rootInActiveWindow?.packageName?.toString() == app.packageName)
        val image = checkNotNull(uiAutomation.takeScreenshot())
        try {
            File(app.cacheDir, "repair-$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG,100,it) }
        } finally { image.recycle() }
    }
    val day = LocalDate.of(2026, 12, 12)
    val screen = startActivitySync(Intent(targetContext, MainActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as MainActivity
    try {
        app.drafts.write(id, day.toEpochDay(), layout.body, layout.photos, emptyList(), null,
            layout.offsets, tray = listOf(second))
        runOnMainSync {
            screen.setContent {
                WarmTheme {
                    CompositionLocalProvider(LocalActivityResultRegistryOwner provides owner) {
                        Column(Modifier.fillMaxSize().background(CardPaper).systemBarsPadding().imePadding()) {
                            RecordEditor(id, true, "", emptyList(), day, app.photos, false, onBack = {},
                                onSave = { _,_,_,_,_,_,_,_ -> error("unexpected save") }, onDelete = null)
                        }
                    }
                }
            }
        }
        waitFor("补回附件")
        shot("editor")
        waitFor("补回附件", true)
        waitFor("附件 2 · 照片")
        shot("list")
        waitFor("附件 2 · 照片", true)
        waitFor("补回附件", true)
        check(count.get() == 1 && app.drafts.read(id)?.attachedPhotos() == layout.photos)
        waitFor("附件 2 · 照片", true)
        waitFor("撤销", true)
        waitFor("补回附件")
        check(app.drafts.read(id)?.attachedPhotos() == layout.photos)
        check(app.drafts.read(id)?.trayPhotos() == listOf(second))
        waitFor("托盘项目 1，缺失", hold = true)
        waitFor("附件暂不可用")
        waitFor("重新选择", true)
        waitFor("托盘照片 1，已插入")
        waitFor("重新选择")
        val doc = checkNotNull(app.drafts.read(id))
        check(doc.getString("body") == layout.body && doc.photoOffsets() == layout.offsets)
        val refs = doc.attachedPhotos()
        check(refs.first() == first && refs[1] != second && doc.trayPhotos() == listOf(refs[1]))
        check(app.photos.isImage(refs[1]))
        waitFor("重新选择", true)
        waitFor("已补回附件")
        val result = checkNotNull(app.drafts.read(id))
        check(result.attachedPhotos().none { app.photos.draftAttachmentMissing(it) })
        check(result.photoOffsets() == layout.offsets && result.getString("body") == layout.body)
        check(count.get() == 4)
    } finally {
        runOnMainSync { screen.finish() }
        waitForIdleSync()
        app.drafts.clear(id)
        sample.delete()
    }
}
