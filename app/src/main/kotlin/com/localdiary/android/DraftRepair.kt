package com.localdiary.android

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.localdiary.android.data.LocalPhotos
import java.io.Serializable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal fun List<String>.replaceSlot(from: String, to: String) =
    ArrayList(this).apply { set(indexOf(from), to) }

internal enum class RepairMedia {
    Photo, Voice, File, Visual;

    fun types() = when (this) {
        Photo -> arrayOf("image/*")
        Visual -> arrayOf("image/*", "video/*")
        Voice -> arrayOf("audio/*")
        File -> arrayOf("image/*", "audio/*", "video/*")
    }

    suspend fun accepts(photos: LocalPhotos, ref: String): Boolean {
        if (this != Voice && photos.isImage(ref)) {
            val thumb = photos.decode(ref, 96) ?: return false
            thumb.recycle()
            return true
        }
        if (this == Photo) return false
        val kind = inspectMedia(photos.readableFile(ref))?.kind ?: return false
        return when (kind) {
            MediaKind.Video -> this == Visual || this == File
            MediaKind.Audio -> this == Voice || this == File
            else -> false
        }
    }
}

internal data class RepairSlot(val ref: String, val media: RepairMedia, val title: String) : Serializable

// A missing temporary file belongs to a single position in this draft. Never
// write to its old path: another draft or undo step may also refer to it.
internal fun LocalPhotos.missingSlots(
    placed: List<String>, tray: List<String>, layout: DiaryPhotoLayout?, cropped: Set<String>
): List<RepairSlot> {
    val missing = (placed + tray).toSet().filter { it.startsWith("draft:") && draftAttachmentMissing(it) }
    if (missing.isEmpty()) return emptyList()
    val voices = layout?.voices.orEmpty()
    val sounds = voices.entries.associate { it.value to it.key }
    val photoGroups = layout?.pieces().orEmpty().flatMap { piece ->
        when (piece) {
            is DiaryPiece.Gallery -> piece.refs
            is DiaryPiece.Moment -> piece.refs
            else -> emptyList()
        }
    }.toSet()
    val positions = placed.withIndex().associate { it.value to it.index + 1 }
    val slots = tray.withIndex().associate { it.value to it.index + 1 }
    return missing.map { ref ->
        val n = positions[ref]
        val owner = sounds[ref]
        when {
            owner != null -> RepairSlot(ref, RepairMedia.Voice, "附件 ${positions[owner]} 的录音")
            n == null -> RepairSlot(ref, RepairMedia.Visual, "托盘项目 ${slots[ref]}")
            layout == null -> RepairSlot(ref, RepairMedia.Photo, "照片 $n")
            ref in photoGroups || ref in voices || ref in cropped ->
                RepairSlot(ref, RepairMedia.Photo, "附件 $n · 照片")
            ref in slots -> RepairSlot(ref, RepairMedia.Visual, "附件 $n · 照片或视频")
            else -> RepairSlot(ref, RepairMedia.File, "附件 $n")
        }
    }
}

internal class DraftRepairs(
    val slots: List<RepairSlot>, val enabled: Boolean, val choose: (RepairSlot) -> Unit
) {
    fun open(ref: String): (() -> Unit)? {
        if (!enabled) return null
        val slot = slots.firstOrNull { it.ref == ref } ?: return null
        return { choose(slot) }
    }
}

@Composable
internal fun rememberDraftRepairs(
    owner: String, photos: LocalPhotos, placed: List<String>, enabled: Boolean, capture: Boolean,
    tray: List<String> = emptyList(), layout: DiaryPhotoLayout? = null, cropped: Set<String> = emptySet(),
    target: () -> PhotoBatchTarget, beforePick: () -> Unit,
    error: (String) -> Unit, submit: (EditorPhotoBatch) -> Unit
): DraftRepairs {
    var refresh by remember(owner) { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { refresh++ }
    // Avoid checking every file on each keystroke. The draft owns new immutable
    // attachment lists when a photo, tray slot or voice recording changes.
    val slots by key(owner, placed, tray) {
        produceState(emptyList<RepairSlot>(), refresh) {
            val origins = cropped.toSet()
            value = withContext(Dispatchers.IO) { photos.missingSlots(placed, tray, layout, origins) }
        }
    }
    var pending by rememberSaveable(owner) { mutableStateOf<EditorPhotoBatch?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val request = pending
        pending = null
        if (uri != null) {
            if (request == null || !enabled) error("记录已变动，请重新选择附件")
            else if (uri.scheme != "content" || uri.authority.isNullOrBlank()) error("无法读取所选文件，请重新选择")
            else submit(request.copy(sources = listOf(uri.toString())))
        }
    }
    val focus = LocalFocusManager.current
    return DraftRepairs(slots, enabled && pending == null) { slot ->
        if (enabled && pending == null && slot in slots) {
            focus.clearFocus()
            beforePick()
            val where = if (layout == null) PhotoDestination.Moment else PhotoDestination.Inline
            pending = EditorPhotoBatch(emptyList(), where, capture && slot.media != RepairMedia.Voice,
                before = target().revision(where), repair = slot)
            try {
                picker.launch(slot.media.types())
            } catch (_: android.content.ActivityNotFoundException) {
                pending = null
                error("无法打开文件选择器")
            } catch (_: SecurityException) {
                pending = null
                error("无法访问文件选择器")
            }
        }
    }
}

@Composable
internal fun DraftRepairBar(repairs: DraftRepairs, message: String? = null) {
    val slots = repairs.slots
    if (slots.isEmpty()) return
    var list by rememberSaveable { mutableStateOf(false) }
    val single = slots.singleOrNull()
    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        JournalIcon(if (single?.media == RepairMedia.Voice) JournalIcons.Audio else JournalIcons.Folder,
            null, Modifier.size(18.dp), tint = SecondaryInk)
        Spacer(Modifier.width(8.dp))
        Text(message ?: single?.let { it.title + " 缺失" } ?: "${slots.size} 个附件缺失",
            Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = SecondaryInk)
        TextButton({ if (single == null) list = true else repairs.choose(single) }, enabled = repairs.enabled) {
            Text(if (single == null) "补回附件" else "重新选择", color = DateAccent)
        }
    }
    if (list) JournalFormSheet("补回附件", { list = false }, actions = {}) {
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(slots, key = { it.ref }) { slot ->
                val icon = when (slot.media) {
                    RepairMedia.Photo, RepairMedia.Visual -> JournalIcons.Photo
                    RepairMedia.Voice -> JournalIcons.Audio
                    RepairMedia.File -> JournalIcons.Folder
                }
                JournalChoiceRow(slot.title, icon = icon, enabled = repairs.enabled) {
                    list = false
                    repairs.choose(slot)
                }
            }
        }
    }
}
