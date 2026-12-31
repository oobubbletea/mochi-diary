package com.localdiary.android

import android.app.Instrumentation
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Parcel
import androidx.core.content.FileProvider
import java.io.File
import java.util.UUID
import kotlinx.coroutines.runBlocking

internal fun Instrumentation.verifyPhotoBatches() = runBlocking {
    val app = targetContext.applicationContext as DiaryApplication
    check(app.packageName.endsWith(".daycheck"))
    val photos = app.photos
    val drafts = app.drafts
    val key = "new-diary/" + UUID.randomUUID()
    val folder = File(app.filesDir, "draft-photos")
    fun inventory() = folder.listFiles().orEmpty().toSet()
    val before = inventory()
    val cache = File(app.cacheDir, "story-cards").apply { mkdirs() }
    val source = File.createTempFile("batch-", ".png", cache)
    val uri = FileProvider.getUriForFile(app, app.packageName + ".cards", source).toString()
    val written = mutableListOf<String>()
    val image = Bitmap.createBitmap(16, 13, Bitmap.Config.ARGB_8888)
    try {
        image.eraseColor(Color.BLUE)
        source.outputStream().use { check(image.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        val original = listOf("first", "second")
        val tray = listOf("first", "unplaced")
        val text = "前后".repeat(170000)
        val initial = PhotoBatchTarget(key, original, tray, text, listOf(1, 3))
        fun request(where: PhotoDestination) = EditorPhotoBatch(
            listOf(uri, uri), where, false, before = initial.revision(where))
        val gallery = request(PhotoDestination.Gallery)
        val restored = Parcel.obtain().let { parcel ->
            try {
                parcel.writeSerializable(gallery)
                check(parcel.dataSize() < 4096)
                parcel.setDataPosition(0)
                @Suppress("DEPRECATION")
                parcel.readSerializable() as EditorPhotoBatch
            } finally { parcel.recycle() }
        }
        check(gallery == restored)
        val stale = listOf(
            PhotoBatchTarget(key, original.reversed(), tray, text, listOf(1, 3)),
            PhotoBatchTarget(key, original, tray.reversed(), text, listOf(1, 3)),
            PhotoBatchTarget(key, original, tray, text, listOf(1, 4)),
            PhotoBatchTarget(key, original, tray, text.reversed(), listOf(1, 3)),
            PhotoBatchTarget(key, original + listOf("other-1", "other-2"), tray),
            PhotoBatchTarget(key, original + "unplaced", listOf("first"), text, listOf(1, 3, 4)),
            PhotoBatchTarget("other", original, tray, text, listOf(1, 3))
        )
        for (candidate in stale) check(photos.deliverEditorBatch(restored, { candidate }) { _, _ ->
            error("Modified layout accepted old selection")
        } == PhotoBatchResult.Changed)
        check(initial.rejected(restored) == null)
        check(stale[3].rejected(request(PhotoDestination.Media)) == PhotoBatchResult.Changed)
        check(stale[3].rejected(request(PhotoDestination.Tray)) == null)
        check(stale[0].rejected(request(PhotoDestination.Moment)) == PhotoBatchResult.Changed)
        var reads = 0
        check(photos.deliverEditorBatch(restored, { if (reads++ == 0) initial else stale.first() }) { _, _ ->
            error("Changed while copying")
        } == PhotoBatchResult.Changed)
        check(reads == 2 && inventory() == before)
        val empty = PhotoBatchTarget(key, emptyList())
        val insert = restored.copy(before = empty.revision(restored.destination))
        check(photos.deliverEditorBatch(insert, { empty }) { applied, refs ->
            written.addAll(refs)
            check(refs.size == 2 && refs.distinct().size == 2)
            val layout = DiaryPhotoLayout(listOf(""), emptyList()).insertGallery(0, 0, refs)
            drafts.write(key, 20000L, layout.body, layout.photos, emptyList(), null, layout.offsets,
                photoReceipt = applied.id)
        } == PhotoBatchResult.Attached)
        check(source.delete())
        val row = checkNotNull(drafts.read(key))
        val after = PhotoBatchTarget(key, row.attachedPhotos(), receipt = row.getString("photoReceipt"))
        check(photos.deliverEditorBatch(insert, { after }) { _, _ -> error("Inserted twice") } ==
            PhotoBatchResult.AlreadyAttached)
        check(photos.deliverEditorBatch(insert.copy(id = UUID.randomUUID().toString()), { after }) { _, _ ->
            error("Another batch was mistaken for this one")
        } == PhotoBatchResult.Changed)
        check(photos.deliverEditorBatch(insert, { empty }) { _, _ -> error("Expired URI accepted") } ==
            PhotoBatchResult.Failed)
        check(inventory() - before == written.map(photos::readableFile).toSet())
    } finally {
        image.recycle()
        drafts.clear(key)
        written.forEach(photos::discardDraftPhoto)
        source.delete()
    }
    check(inventory() == before)
}
