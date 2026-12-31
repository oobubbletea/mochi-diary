package com.localdiary.android

import android.media.MediaRecorder
import androidx.compose.runtime.*
import com.localdiary.android.data.LocalPhotos
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.Serializable
import java.util.UUID

// A gallery can settle on a different page while the activity is being rebuilt.
// Resolve the original photo by its stable attachment reference.
internal data class RecordingTarget(val run: Int, val caret: Int, val photo: String? = null) : Serializable

internal class VoiceCapture(val stop: () -> Unit, val release: () -> Unit, val peak: () -> Int)

@Suppress("DEPRECATION")
private fun microphone(file: File): VoiceCapture {
    val engine = MediaRecorder()
    try {
        engine.setAudioSource(MediaRecorder.AudioSource.MIC)
        engine.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
        engine.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
        engine.setOutputFile(file.path)
        engine.prepare()
        engine.start()
        return VoiceCapture(engine::stop, engine::release) { engine.maxAmplitude }
    } catch (failure: Exception) {
        engine.release()
        throw failure
    }
}

// Only a random cache filename survives recreation. A stopped take belongs to
// this dialog until the user explicitly discards it or inserts it into a draft.
private val recordingName = Regex("""journal-recording-[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}\.m4a""")
internal fun File.inactiveRecording() = recordingName.matches(name) && !CacheUse.active(this)

internal class EditorRecording(cache: File, id: String, expected: Boolean = false) {
    val file = File(cache, "journal-recording-" + UUID.fromString(id) + ".m4a")
    var active by mutableStateOf<VoiceCapture?>(null)
        private set
    var ready by mutableStateOf(file.length() > 0)
        private set
    var audio by mutableStateOf<DiaryMedia?>(null)
        private set
    var error by mutableStateOf(if (expected && !ready) "未能恢复上次的录音，请重新录制" else "")
        private set
    private var revision = 0
    private var checkedModified = 0L

    private var claim: CacheUse? = null
    fun attach() { if (claim == null) claim = CacheUse(file) }

    fun detach(recreating: Boolean, stopped: Boolean = false, finishing: Boolean = false) {
        // Android can destroy a stopped activity without a configuration change.
        // Leave the one cache file available for its saved ID, subject to normal
        // inactive-cache cleanup. Closing the editor and finishing do not retain it.
        if (!finishing && (recreating || stopped)) stop() else discard()
        revision++
        audio = null
        claim?.close()
        claim = null
    }

    fun start(open: (File) -> VoiceCapture = ::microphone) {
        if (active != null || ready) return
        revision++
        audio = null
        error = ""
        try {
            active = open(file)
        } catch (_: Exception) {
            file.delete()
            error = "麦克风暂不可用，请重试"
        }
    }

    fun stop() {
        val capture = active ?: return
        active = null
        try {
            capture.stop()
            ready = file.length() > 0
        } catch (_: Exception) {
            ready = false
        } finally {
            runCatching { capture.release() }
        }
        if (!ready) {
            file.delete()
            error = "录音太短或已中断，请重新录制"
        }
    }

    fun discard(): Boolean {
        stop()
        revision++
        audio = null
        val cleared = runCatching {
            if (file.exists() && !file.delete()) {
                // If unlink fails, empty the private file before closing the dialog.
                file.outputStream().close()
                file.delete()
            }
            file.length() == 0L
        }.getOrDefault(false)
        ready = !cleared
        if (!cleared) {
            error = "未能清除录音，请重试"
        }
        return cleared
    }

    // A process interruption can leave an incomplete MP4 with a nonzero length.
    // The preview and both insertion paths share this check.
    suspend fun inspect() {
        if (!ready) return
        val current = ++revision
        val modified = file.lastModified()
        audio = null
        error = ""
        val clip = withContext(Dispatchers.IO) { inspectMedia(file) }
        if (current != revision || !ready) return
        if (clip == null || clip.kind != MediaKind.Audio || clip.duration <= 0L || clip.length != file.length() ||
            modified != file.lastModified()) {
            error = "暂时无法读取这段录音，请重试或放弃后重录"
            return
        }
        checkedModified = modified
        audio = clip
    }

    fun confirm(insert: (File) -> Unit) {
        val clip = audio ?: return
        if (!ready) return
        if (file.lastModified() != checkedModified || file.length() != clip.length) {
            audio = null
            error = "录音文件已变化，请重新检查"
            return
        }
        try {
            insert(file)
            ready = false
            audio = null
        } catch (_: Exception) {
            ready = file.length() > 0
            if (!ready) audio = null
            error = if (ready) "录音未插入，请重试" else "录音文件不可用，请重新录制"
        }
    }
}

// The cache and draft directories are private to this app. Hand off the file
// with a rename so a rotation cannot interrupt a second copy of a long take.
internal fun LocalPhotos.acceptRecording(file: File, attach: (String) -> Unit) {
    val ref = "draft:" + UUID.randomUUID()
    val destination = readableFile(ref)
    destination.parentFile?.mkdirs()
    if (file.length() == 0L || !file.renameTo(destination)) throw IOException("未能转存录音")
    try {
        attach(ref)
    } catch (failure: Exception) {
        destination.renameTo(file)
        throw failure
    }
}
