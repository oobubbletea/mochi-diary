package com.localdiary.android

import android.app.Activity
import android.app.Application
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.lifecycle.*
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.lang.ref.WeakReference
import java.security.DigestOutputStream
import java.security.MessageDigest
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull

// Count the bytes that actually reached the destination when it exposes a
// regular file. A pipe has no meaningful length and must not be treated as empty.
internal fun OutputStream.checkDocumentLength(expected: Long): Boolean {
    flush()
    if (this !is FileOutputStream) return false
    val stat = try { android.system.Os.fstat(fd) }
        catch (_: android.system.ErrnoException) { return false }
    if (!android.system.OsConstants.S_ISREG(stat.st_mode)) return false
    if (stat.st_size != expected) throw BackupTargetProblem("文件大小不符，请换个位置重新保存")
    return true
}

// A prepared file can wait for the next RESUMED activity. Keep neither
// the old activity nor a full-sized preview alive while it waits.
internal class PrintCheck(image: Bitmap?) : () -> Unit {
    private val original = WeakReference(image)
    private val generation = image?.generationId
    private var valid = image != null
    fun invalidate() { valid = false }
    val current: Boolean
        get() = valid && original.get()?.let { !it.isRecycled && it.generationId == generation } != false

    override fun invoke() {
        if (!current) throw CardChanged("图片已变化，请重新预览")
    }
}

/** The picker can outlive the composable that produced a postcard, or even its activity.
 * Only an opaque cache key and a digest cross process death, never the content. */
internal class DocumentExport(app: Application, private val state: SavedStateHandle) : AndroidViewModel(app) {
    private val folder = File(app.cacheDir, "pending-prints")
    private val resolver = app.contentResolver
    private val pendingKey = "pickerFile"
    private val digestKey = "pickerDigest"
    private var pending: String?
        get() = state.get<String>(pendingKey)?.takeIf { it.isPendingPrint() }
        set(value) { state[pendingKey] = value }

    private fun notice(message: String) =
        Toast.makeText(getApplication<Application>(), message, Toast.LENGTH_SHORT).show()

    var busy by mutableStateOf(pending != null)
        private set
    var preparingPrint by mutableStateOf<PrintCheck?>(null)
        private set

    private var cancellableJob by mutableStateOf<Job?>(null)
    val canCancel: Boolean get() = cancellableJob != null

    fun cancelPreparation() {
        cancellableJob?.cancel()
        cancellableJob = null
    }

    private data class Request(val file: File, val digest: String, val intent: Intent)
    private val ready = MutableStateFlow<Request?>(null)

    private var claim = pending?.let { CacheUse(File(folder, it)) }

    init {
        // Another window may still be waiting for its system file picker.
        viewModelScope.launch(Dispatchers.IO) { folder.clearExpiredPrints() }
    }

    fun saveImage(name: String, image: Bitmap, preview: PrintCheck) = save(name, "image/png", preview = preview) {
        check(image.compress(Bitmap.CompressFormat.PNG, 100, it))
    }

    fun saveFile(name: String, mime: String, source: File) {
        if (busy) return
        // The preview may be dismissed and its file unlinked immediately after this call.
        val input = try { source.inputStream() } catch (_: Exception) {
            notice("无法读取预览，请重新生成")
            return
        }
        prepare(name, mime, false, null, { input.close() }) { out -> input.copyTo(out) }
    }

    fun save(name: String, mime: String, cancellable: Boolean = false, preview: PrintCheck? = null,
             write: suspend (OutputStream) -> Unit) = prepare(name, mime, cancellable, preview, {}, write)

    private fun prepare(name: String, mime: String, cancellable: Boolean, preview: PrintCheck?,
                        release: () -> Unit, write: suspend (OutputStream) -> Unit) {
        if (busy) return
        busy = true
        preparingPrint = preview
        val file = File(folder, UUID.randomUUID().toString())
        viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            var handedOff = false
            claim = CacheUse(file)
            if (cancellable) cancellableJob = coroutineContext.job
            try {
                val hash = withContext(Dispatchers.IO) {
                    folder.mkdirs()
                    val digest = MessageDigest.getInstance("SHA-256")
                    val job = coroutineContext.job
                    file.outputStream().use { stream ->
                        // Check cancellation per buffered chunk, including when zipping large videos.
                        val target = if (!cancellable) stream else object : java.io.FilterOutputStream(stream) {
                            override fun write(bytes: ByteArray, offset: Int, length: Int) {
                                job.ensureActive()
                                out.write(bytes, offset, length)
                            }
                        }
                        DigestOutputStream(target, digest).buffered().use { write(it) }
                    }
                    check(file.length() > 0)
                    android.util.Base64.encodeToString(digest.digest(), android.util.Base64.NO_WRAP)
                }
                ensureActive()
                ready.value = Request(file, hash, Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = mime
                    putExtra(Intent.EXTRA_TITLE, name)
                })
                handedOff = true
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                notice("文件生成失败，请检查附件和可用空间")
            } finally {
                runCatching { release() }
                if (cancellable) cancellableJob = null
                if (!handedOff) {
                    preparingPrint = null
                    file.delete()
                    claim?.close()
                    claim = null
                    busy = false
                }
            }
        }
    }

    suspend fun openWhenReady(launch: (Intent) -> Unit) {
        ready.filterNotNull().collect { request ->
            // Until the picker opens, turning a date off or changing a photo
            // retracts this request. After handoff the file is a fixed snapshot.
            val current = preparingPrint?.current != false
            preparingPrint = null
            pending = request.file.name
            state[digestKey] = request.digest
            ready.value = null
            if (!current) {
                finish(null)
                notice("图片已变化，请重新保存")
                return@collect
            }
            try {
                launch(request.intent)
            } catch (_: Exception) {
                finish(null)
                notice("无法打开文件选择器")
            }
        }
    }

    fun finish(uri: Uri?) {
        val file = File(folder, pending ?: return)
        val expected = state.remove<String>(digestKey)
        pending = null
        val writing = claim
        claim = null
        viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                if (uri != null) {
                    // The user has picked a destination. Keep our input until copying finishes.
                    val checked = withContext(NonCancellable + Dispatchers.IO) {
                        val bytes = file.length()
                        if (expected == null || !file.isFile || bytes == 0L ||
                            file.inputStream().contentHash() != expected
                        ) throw BackupTargetProblem("待保存的文件已变化，请重新生成")
                        resolver.requireNewDocument(uri)
                        file.inputStream().use { input ->
                            checkNotNull(resolver.openOutputStream(uri, "wt")).use { out ->
                                check(input.copyTo(out) == bytes)
                                out.checkDocumentLength(bytes)
                            }
                        }
                    }
                    notice(if (checked) "已保存" else "已写入，请检查文件")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: BackupTargetProblem) {
                notice(e.message.orEmpty())
            } catch (_: Exception) {
                notice("未能保存，请重试")
            } finally {
                file.delete()
                writing?.close()
                busy = false
            }
        }
    }

    override fun onCleared() {
        ready.value?.file?.delete()
        // Android may destroy this activity while the system picker owns
        // the screen. Its saved request ID can still receive a result. Keep
        // that file for finish() or the normal inactive-file expiry.
        claim?.close()
        claim = null
    }
}

internal object LocalDocumentExport {
    val current: DocumentExport
        @Composable get() {
            val activity = LocalActivity.current as ComponentActivity
            return remember(activity) { ViewModelProvider(activity)[DocumentExport::class.java] }
        }
}

internal fun ComponentActivity.bindDocumentExports() {
    val export = ViewModelProvider(this)[DocumentExport::class.java]
    val picker = activityResultRegistry.register(
        "diary.print", this, ActivityResultContracts.StartActivityForResult()
    ) { result ->
        export.finish(result.data?.data?.takeIf { result.resultCode == Activity.RESULT_OK })
    }
    lifecycleScope.launch {
        repeatOnLifecycle(Lifecycle.State.RESUMED) {
            export.openWhenReady { picker.launch(it) }
        }
    }
}
