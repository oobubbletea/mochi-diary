package com.localdiary.android

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.os.Parcel
import android.os.SystemClock
import androidx.activity.compose.setContent
import androidx.compose.runtime.*
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModelProvider
import androidx.room.Room
import com.localdiary.android.data.*
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*

private fun awaitTransfer(label: String, done: () -> Boolean) {
    val start = SystemClock.uptimeMillis()
    while (!done()) {
        check(SystemClock.uptimeMillis() - start < 12_000) { label }
        SystemClock.sleep(40)
    }
}

internal fun Instrumentation.verifyTransfers() {
    val app = targetContext.applicationContext as DiaryApplication
    val photos = app.photos
    val dir = File(app.cacheDir, "story-cards").apply { mkdirs() }
    val files = List(4) { File.createTempFile("transfer-", ".png", dir) }
    fun uri(file: File) = FileProvider.getUriForFile(app, app.packageName + ".cards", file)
    val folder = File(app.filesDir, "draft-photos")
    fun current() = folder.listFiles().orEmpty().toSet()
    val before = current()
    val target = PhotoBatchTarget("test", emptyList(), body = "前后")
    val batch = EditorPhotoBatch(files.take(2).map { uri(it).toString() }, PhotoDestination.Gallery, false, caret = 1,
        before = target.revision(PhotoDestination.Gallery))
    val bitmap = Bitmap.createBitmap(28, 19, Bitmap.Config.ARGB_8888)
    try {
        files.take(2).forEachIndexed { index, file ->
            bitmap.eraseColor(if (index == 0) Color.BLUE else Color.RED)
            file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        }

        // Delay delivery to the calling dispatcher until IO has already produced both files.
        runBlocking {
            val copying = launch(start = CoroutineStart.UNDISPATCHED) {
                photos.stageDraftPhotos(batch.sources)
                error("Cancelled import delivered files")
            }
            try {
                awaitTransfer("both copies on disk") { (current() - before).count { it.length() > 0 } == 2 }
            } finally { copying.cancelAndJoin() }
        }
        check(current() == before) { "Orphaned files after cancellation" }
        val parcel = Parcel.obtain()
        val resumed = try {
            parcel.writeSerializable(batch)
            check(parcel.dataSize() < 4096)
            parcel.setDataPosition(0)
            @Suppress("DEPRECATION")
            parcel.readSerializable() as EditorPhotoBatch
        } finally { parcel.recycle() }
        check(resumed == batch)
        val screen = startActivitySync(Intent(targetContext, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as MainActivity
        val attached = CompletableDeferred<List<String>>()
        val finished = CountDownLatch(1)
        runOnMainSync {
            screen.setContent {
                var pending by rememberPhotoBatch("test")
                LaunchedEffect(Unit) { pending = resumed }
                StageEditorPhotos(pending, photos, { target }, finished = { result ->
                    if (result != PhotoBatchResult.Attached) attached.completeExceptionally(AssertionError("Photo retry failed"))
                    pending = null
                    finished.countDown()
                }) { request, refs ->
                    check(request == batch)
                    check(attached.complete(refs))
                }
            }
        }
        check(finished.await(12, TimeUnit.SECONDS))
        val refs = runBlocking { withTimeout(4_000) { attached.await() } }
        try {
            check(refs.size == 2 && current().size == before.size + 2)
            refs.forEachIndexed { i, ref -> check(photos.readableFile(ref).readBytes().contentEquals(files[i].readBytes())) }
            val layout = DiaryPhotoLayout(listOf("前后"), emptyList()).insertGallery(resumed.run, resumed.caret, refs)
            val gallery = layout.pieces().filterIsInstance<DiaryPiece.Gallery>().single()
            check(gallery.refs == refs)
            check(layout.unfoldGallery(gallery).runs == listOf("前", "", "后"))
        } finally { refs.forEach(photos::discardDraftPhoto) }
        check(current() == before)

        val db = Room.inMemoryDatabaseBuilder(app, DiaryDatabase::class.java).build()
        try {
            val yearEnd = java.time.LocalDate.of(2026, 12, 31)
            val written = yearEnd.plusDays(1).atTime(1, 20).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
            val last = DiaryEntry("last", yearEnd.toEpochDay(), written, "", "去年最后的晚霞")
            runBlocking {
                db.diaries().save(last)
                db.diaries().save(last.copy(id="next", epochDay=last.epochDay+1, markdown="今年第一杯咖啡"))
                db.thoughts().save(Thought("chat",written,"Asia/Shanghai","不应出现在年度日记"))
                files[2].outputStream().use { writeDiaryYear(db,photos,2026,false,it) }
                java.util.zip.ZipFile(files[2]).use { zip ->
                    val manifest = org.json.JSONObject(zip.getInputStream(zip.getEntry("journal.json")).bufferedReader().use { it.readText() })
                    val rows = manifest.getJSONArray("records")
                    check(!manifest.getBoolean("complete") && rows.length()==1 && rows.getJSONObject(0).getString("id")=="last")
                }
                files[2].outputStream().use { writeDiaryYear(db,photos,2026,true,it) }
                val descriptor=android.os.ParcelFileDescriptor.open(files[2],android.os.ParcelFileDescriptor.MODE_READ_ONLY)
                android.graphics.pdf.PdfRenderer(descriptor).use { check(it.pageCount == 1) }
            }
        } finally { db.close() }

        // Keep the existing PDF and use a fresh target, as CreateDocument does.
        val prior = files[2].readBytes()
        check(prior.isNotEmpty() && files.last().length()==0L)
        // Recreate the real activity during encoding. Only the replacement activity may
        // launch the picker, and its result must save the exact bytes of the captured frame.
        val picker = addMonitor(IntentFilter(Intent.ACTION_CREATE_DOCUMENT).apply {
            addDataType("image/png"); addCategory(Intent.CATEGORY_OPENABLE)
        }, Instrumentation.ActivityResult(Activity.RESULT_OK, Intent().setData(uri(files.last()))), true)
        val started = CountDownLatch(1)
        val wait = CountDownLatch(1)
        try {
            lateinit var export: DocumentExport
            runOnMainSync {
                export = ViewModelProvider(screen)[DocumentExport::class.java]
                export.save("空白.pdf", "application/pdf", cancellable = true) {
                    it.write(13)
                    started.countDown()
                    awaitCancellation()
                }
            }
            check(started.await(8, TimeUnit.SECONDS))
            runOnMainSync { check(export.canCancel); export.cancelPreparation() }
            awaitTransfer("cancel annual preparation") { !export.busy }
            check(!export.canCancel)
            runOnMainSync {
                export.save("合照.png", "image/png") { output ->
                    check(wait.await(14, TimeUnit.SECONDS))
                    check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output))
                }
                screen.recreate()
            }
            awaitTransfer("activity recreation") { screen.isDestroyed }
            wait.countDown()
            awaitTransfer("new activity did not finish export") { !export.busy }
            check(picker.hits == 1)
            check(files[2].readBytes().contentEquals(prior))
            val png = checkNotNull(BitmapFactory.decodeFile(files.last().path))
            try { check(png.sameAs(bitmap)) } finally { png.recycle() }
        } finally { wait.countDown(); removeMonitor(picker) }
    } finally {
        bitmap.recycle()
        files.forEach { it.delete() }
    }
}
