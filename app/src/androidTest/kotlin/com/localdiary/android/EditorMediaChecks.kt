package com.localdiary.android

import android.app.Instrumentation
import android.os.Parcel
import androidx.core.content.FileProvider
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.io.File
import java.io.IOException
import java.io.Serializable
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID

private inline fun <reified T : Serializable> recreateMediaRequest(value: T): T {
    val parcel = Parcel.obtain()
    try {
        parcel.writeSerializable(value)
        check(parcel.dataSize() < 4096)
        parcel.setDataPosition(0)
        @Suppress("DEPRECATION")
        return parcel.readSerializable() as T
    } finally { parcel.recycle() }
}

// Exercise recording handoff without requesting microphone access or capturing sound.
internal fun Instrumentation.verifyEditorMedia() {
    val app = targetContext.applicationContext as DiaryApplication
    val photos = app.photos
    val id = UUID.randomUUID().toString()
    val folder = File(app.filesDir, "draft-photos")
    fun drafts() = folder.listFiles().orEmpty().toSet()
    val before = drafts()
    val dir = File(app.cacheDir, "story-cards").apply { mkdirs() }
    val original = File.createTempFile("editor-", ".wav", dir)
    val wave = ByteBuffer.allocate(44 + 16000).order(ByteOrder.LITTLE_ENDIAN)
    wave.put("RIFF".toByteArray()).putInt(wave.capacity() - 8).put("WAVEfmt ".toByteArray())
        .putInt(16).putShort(1).putShort(1).putInt(8000).putInt(16000).putShort(2).putShort(16)
        .put("data".toByteArray()).putInt(16000)
    val refs = mutableListOf<String>()
    val recording = EditorRecording(app.cacheDir, id)
    try {
        var stops = 0
        var releases = 0
        recording.start { file ->
            VoiceCapture({ stops++; file.writeBytes(wave.array()) }, { releases++ }, { 0 })
        }
        recording.attach()
        recording.stop()
        check(recording.file.lastModified() > 0)
        check(recording.file.setLastModified(System.currentTimeMillis() - 172800000L))
        check(recording.file !in app.disposableFiles())
        recording.detach(recreating = true)
        check(recording.file in app.disposableFiles())
        check(stops == 1 && releases == 1 && recording.ready && recording.active == null)
        val restored = EditorRecording(app.cacheDir, id)
        check(restored.ready && restored.active == null)
        var unchecked = 0
        restored.confirm { unchecked++ }
        check(unchecked == 0 && restored.ready)
        runBlocking { restored.inspect() }
        check(restored.audio?.kind == MediaKind.Audio)
        restored.confirm { file -> photos.acceptRecording(file) { throw IOException("failed insertion") } }
        check(restored.ready && restored.error.isNotBlank() && drafts() == before)
        val target = recreateMediaRequest(RecordingTarget(0, 1, "second"))
        val layout = DiaryPhotoLayout(listOf("前后"), emptyList()).insertGallery(0, 1, listOf("first", "second"))
        restored.confirm { file ->
            photos.acceptRecording(file) { ref ->
                refs.add(ref)
                check(layout.withVoice(checkNotNull(target.photo), ref).voices == mapOf("second" to ref))
                check(photos.readableFile(ref).readBytes().contentEquals(wave.array()))
            }
        }
        restored.confirm { unchecked++ }
        check(unchecked == 0 && refs.size == 1 && !restored.ready && !EditorRecording(app.cacheDir, id).ready)
        val cancelled = EditorRecording(app.cacheDir, id)
        cancelled.start { file -> VoiceCapture({ file.writeBytes(wave.array()) }, { releases++ }, { 0 }) }
        cancelled.discard()
        check(!EditorRecording(app.cacheDir, id).ready && releases == 2)
        cancelled.start { file ->
            file.writeBytes(byteArrayOf(1))
            VoiceCapture({ throw IllegalStateException("too short") }, { releases++ }, { 0 })
        }
        cancelled.stop()
        check(releases == 3 && !EditorRecording(app.cacheDir, id).ready)

        // "Don't keep activities" can dispose a stopped Activity without a
        // rotation. Only the stopped take survives, never a live microphone.
        cancelled.attach()
        cancelled.start { file -> VoiceCapture({ file.writeBytes(wave.array()) }, { releases++ }, { 0 }) }
        cancelled.detach(recreating = false, stopped = true)
        check(releases == 4 && cancelled.file !in app.disposableFiles())
        val resumed = EditorRecording(app.cacheDir, id, expected = true)
        check(resumed.ready && resumed.active == null && resumed.audio == null)
        resumed.attach()
        runBlocking { resumed.inspect() }
        check((resumed.audio?.duration ?: 0L) > 0L)
        resumed.file.writeBytes(byteArrayOf(1, 2, 3))
        resumed.confirm { unchecked++ }
        check(unchecked == 0 && resumed.audio == null && resumed.error.isNotBlank())
        resumed.detach(recreating = false, stopped = true)

        // A process interruption can leave a partial but non-empty MP4. It
        // cannot replace an existing voice track or produce a draft file.
        val interrupted = EditorRecording(app.cacheDir, id, expected = true)
        interrupted.attach()
        runBlocking { interrupted.inspect() }
        interrupted.confirm { unchecked++ }
        check(unchecked == 0 && interrupted.audio == null && interrupted.error.isNotBlank())
        check(interrupted.file.exists() && drafts().size == before.size + refs.size)
        check(interrupted.discard())
        interrupted.detach(recreating = false, stopped = true)
        check(!interrupted.file.exists())
        check(EditorRecording(app.cacheDir, id, expected = true).error.isNotBlank())

        val finishing = EditorRecording(app.cacheDir, id)
        finishing.attach()
        finishing.start { file -> VoiceCapture({ file.writeBytes(wave.array()) }, { releases++ }, { 0 }) }
        finishing.detach(recreating = false, stopped = true, finishing = true)
        check(!finishing.file.exists() && releases == 5)

        // An in-flight metadata read must never revive a discarded take.
        val abandoned = EditorRecording(app.cacheDir, id)
        abandoned.start { file -> VoiceCapture({ file.writeBytes(wave.array()) }, {}, { 0 }) }
        abandoned.stop()
        runBlocking {
            val reading = launch(start = CoroutineStart.UNDISPATCHED) { abandoned.inspect() }
            check(abandoned.discard())
            reading.join()
        }
        abandoned.confirm { unchecked++ }
        check(unchecked == 0 && !abandoned.ready && abandoned.audio == null && !abandoned.file.exists())

        val uri = FileProvider.getUriForFile(app, app.packageName + ".cards", original).toString()
        val request = recreateMediaRequest(EditorPhotoBatch(listOf(uri), PhotoDestination.Media, false, caret = 1,
            before = PhotoBatchTarget("media", emptyList(), body = "前后").revision(PhotoDestination.Media)))
        original.writeBytes(wave.array())
        val sound = runBlocking { photos.stageEditorBatch(request) }
        refs.addAll(sound)
        check(inspectMedia(photos.readableFile(sound.single()))?.kind == MediaKind.Audio)
        check(DiaryPhotoLayout(listOf("前后"), emptyList()).insert(request.run, request.caret, sound).runs == listOf("前", "后"))
        original.writeText("invalid attachment")
        val ready = drafts()
        check(runCatching { runBlocking { photos.stageEditorBatch(request) } }.exceptionOrNull() is IOException)
        check(drafts() == ready)
    } finally {
        recording.detach(recreating = false)
        refs.forEach(photos::discardDraftPhoto)
        original.delete()
    }
    check(drafts() == before)
}
