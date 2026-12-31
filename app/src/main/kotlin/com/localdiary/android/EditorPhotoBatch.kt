package com.localdiary.android

import android.net.Uri
import android.os.Bundle
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import com.localdiary.android.data.LocalPhotos
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

internal enum class PhotoDestination { Inline, Gallery, Tray, Moment, Media }

internal enum class PhotoBatchResult(val problem: String? = null) {
    Attached, AlreadyAttached,
    Unavailable("未能恢复所选附件，请重新选择"),
    Changed("记录已变动，请重新选择附件"),
    Failed("附件无法读取或保存到草稿"),
    WrongType("无法读取所选文件，请重新选择"),
    AudioRequired("请选择可播放的录音"),
    PhotoRequired("请选择可读取的照片")
}

// Only the revision and request id travel with a saved picker result. The
// ordered lists and text stay in the editor, even for a very long diary.
internal class PhotoBatchTarget(
    private val key: String,
    private val placed: List<String>,
    private val tray: List<String> = emptyList(),
    private val body: String = "",
    private val offsets: List<Int> = emptyList(),
    private val receipt: String? = null
) {
    fun revision(destination: PhotoDestination): String {
        val parts = org.json.JSONArray().put(key).put(org.json.JSONArray(placed)).put(org.json.JSONArray(tray))
        if (destination != PhotoDestination.Moment && destination != PhotoDestination.Tray) {
            // A previously valid caret may now fall inside a conversation.
            parts.put(versionOf(body)).put(org.json.JSONArray(offsets))
        }
        return versionOf(parts.toString())
    }

    fun rejected(batch: EditorPhotoBatch): PhotoBatchResult? = when {
        receipt == batch.id -> PhotoBatchResult.AlreadyAttached
        batch.sources.isEmpty() -> PhotoBatchResult.Unavailable
        batch.repair != null && (batch.sources.size != 1 || !batch.repair.ref.startsWith("draft:") ||
            batch.repair.ref !in placed && batch.repair.ref !in tray) -> PhotoBatchResult.Changed
        revision(batch.destination) != batch.before -> PhotoBatchResult.Changed
        else -> null
    }
}

// Retain just the ordered picker references and insertion point, never image data.
// A recreated editor retries the not-yet-committed batch with the original options.
internal data class EditorPhotoBatch(
    val sources: List<String>,
    val destination: PhotoDestination,
    val capture: Boolean,
    val chronological: Boolean = false,
    val run: Int = 0,
    val caret: Int = 0,
    val before: String,
    val id: String = java.util.UUID.randomUUID().toString(),
    val repair: RepairSlot? = null
) : java.io.Serializable

// Keep the receipt even when the source list was too large for saved state.
// If the draft has since completed this exact batch there's nothing to retry.
internal fun PickerStore.saveBatch(key: String, batch: EditorPhotoBatch): Bundle =
    save("copy/$key", PickerSelection(batch.sources)).apply {
        putSerializable("batch", batch.copy(sources = emptyList()))
    }

@Suppress("DEPRECATION")
internal fun PickerStore.restoreBatch(key: String, saved: Bundle): EditorPhotoBatch {
    val metadata = runCatching { saved.getSerializable("batch") as? EditorPhotoBatch }.getOrNull()
        ?: return EditorPhotoBatch(emptyList(), PhotoDestination.Inline, false, before = "")
    val selection = restore("copy/$key", saved)
    return metadata.copy(sources = selection.refs)
}

@Composable
internal fun rememberPhotoBatch(key: String): MutableState<EditorPhotoBatch?> {
    val store = rememberPickerStore()
    val saver = remember(store, key) {
        Saver<EditorPhotoBatch?, Bundle>(
            save = { batch -> batch?.let { store.saveBatch(key, it) } },
            restore = { saved -> store.restoreBatch(key, saved) }
        )
    }
    return rememberSaveable(key, stateSaver = saver) { mutableStateOf<EditorPhotoBatch?>(null) }
}

private class BatchRejected(val reason: PhotoBatchResult) : IOException()

internal suspend fun LocalPhotos.stageEditorBatch(batch: EditorPhotoBatch): List<String> {
    val refs = if (batch.chronological) captureOrder(batch.sources, context) else batch.sources
    val files = stageDraftPhotos(refs, includeCapture = batch.capture)
    // Check the private copy, not the picker MIME hint or a second read of a grant.
    try {
        withContext(Dispatchers.IO) {
            val slot = batch.repair
            when {
                slot != null -> {
                    if (!slot.media.accepts(this@stageEditorBatch, files.single())) {
                        throw BatchRejected(when (slot.media) {
                            RepairMedia.Voice -> PhotoBatchResult.AudioRequired
                            RepairMedia.Photo -> PhotoBatchResult.PhotoRequired
                            RepairMedia.Visual -> PhotoBatchResult.WrongType
                            RepairMedia.File -> PhotoBatchResult.WrongType
                        })
                    }
                    if (!draftAttachmentMissing(slot.ref)) throw BatchRejected(PhotoBatchResult.Changed)
                }
                batch.destination == PhotoDestination.Media ->
                    if (inspectMedia(readableFile(files.single())) == null) throw IOException("无法识别媒体")
                batch.destination == PhotoDestination.Tray -> {
                    if (files.any { !isImage(it) && inspectMedia(readableFile(it))?.kind != MediaKind.Video })
                        throw BatchRejected(PhotoBatchResult.WrongType)
                }
                files.any { !isImage(it) } -> throw BatchRejected(PhotoBatchResult.PhotoRequired)
            }
        }
        return files
    } catch (failure: Throwable) {
        withContext(Dispatchers.IO + NonCancellable) { files.forEach(::discardDraftPhoto) }
        throw failure
    }
}

internal suspend fun LocalPhotos.deliverEditorBatch(
    batch: EditorPhotoBatch,
    target: () -> PhotoBatchTarget,
    attach: (EditorPhotoBatch, List<String>) -> Unit
): PhotoBatchResult {
    // An Activity snapshot can predate a completed import. An actual receipt
    // lets us avoid reopening an expired URI without guessing from the count.
    target().rejected(batch)?.let { return it }
    val staged = try {
        stageEditorBatch(batch)
    } catch (cancelled: CancellationException) { throw cancelled }
    catch (invalid: BatchRejected) { return invalid.reason }
    catch (_: IOException) { return PhotoBatchResult.Failed }
    catch (_: SecurityException) { return PhotoBatchResult.Failed }
    catch (_: IllegalArgumentException) { return PhotoBatchResult.Failed }
    catch (_: IllegalStateException) { return PhotoBatchResult.Failed }
    target().rejected(batch)?.let { reason ->
        withContext(Dispatchers.IO + NonCancellable) { staged.forEach(::discardDraftPhoto) }
        return reason
    }
    // Attach and persist the receipt in the same edit, with no suspension.
    attach(batch, staged)
    return PhotoBatchResult.Attached
}

@Composable
internal fun StageEditorPhotos(
    batch: EditorPhotoBatch?,
    photos: LocalPhotos,
    target: () -> PhotoBatchTarget,
    finished: (PhotoBatchResult) -> Unit,
    attach: (EditorPhotoBatch, List<String>) -> Unit
) {
    val activity = LocalActivity.current
    val currentTarget by rememberUpdatedState(target)
    val currentAttach by rememberUpdatedState(attach)
    val currentFinish by rememberUpdatedState(finished)
    LaunchedEffect(batch) {
        if (batch == null) return@LaunchedEffect
        var rotating = false
        val outcome = try {
            if ((batch.destination == PhotoDestination.Media || batch.repair != null) && batch.sources.size == 1 &&
                currentTarget().rejected(batch) == null && PickerSelection(batch.sources).pack() != null) {
                photos.retainPickerAccess(Uri.parse(batch.sources.single()))
            }
            photos.deliverEditorBatch(batch, { currentTarget() }) { request, staged ->
                currentAttach(request, staged)
            }
        } catch (cancelled: CancellationException) {
            rotating = activity?.isChangingConfigurations == true
            throw cancelled
        } finally {
            if (!rotating) batch.sources.forEach(photos::releasePickerAccess)
        }
        currentFinish(outcome)
    }
}
