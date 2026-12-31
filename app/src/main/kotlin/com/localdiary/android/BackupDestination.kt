package com.localdiary.android

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import android.system.ErrnoException
import android.system.OsConstants
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

// The system creates a fresh document. Also guard against a provider returning an
// existing one. Never delete a returned URI, even after an interrupted write.
internal class BackupTargetProblem(message: String) : IOException(message)
internal class BackupFormatProblem(message: String) : IllegalArgumentException(message)

internal suspend fun ContentResolver.requireNewDocument(uri: Uri) {
    currentCoroutineContext().ensureActive()
    val length = try {
        query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
            val index = cursor.getColumnIndex(OpenableColumns.SIZE)
            if (index >= 0 && cursor.moveToFirst() && !cursor.isNull(index))
                cursor.getLong(index).takeIf { it >= 0L }
            else null
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) { null }
    verifyDocumentTarget(length) { openInputStream(uri) }
}

internal suspend fun verifyDocumentTarget(length: Long?, peek: () -> java.io.InputStream?) {
    currentCoroutineContext().ensureActive()
    // A streaming provider can return a stale zero or no length at all. Read at
    // most one byte. Some providers only allow read access after the first write.
    var occupied = length != null && length > 0L
    var writeOnly = false
    val input = if (occupied) null else try {
        peek()
    } catch (e: CancellationException) {
        throw e
    } catch (_: SecurityException) {
        writeOnly = true
        null
    } catch (_: Exception) { null }
    // Only a write-only target may rely on the reported zero. Once opened,
    // read and close must both succeed. A close error cannot undo a byte read.
    val empty = if (input == null) writeOnly && length == 0L else try {
        input.use { occupied = it.read() >= 0 }
        !occupied
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) { false }
    currentCoroutineContext().ensureActive()
    if (occupied) throw BackupTargetProblem("文件已有内容\n已保留原文件，请换个文件名保存")
    if (!empty) throw BackupTargetProblem("无法确认文件是否为空\n请在手机上新建文件")
}

// Provider exceptions may contain a private path, filename or even document text.
internal fun Exception.backupFeedback(progress: BackupProgress?): String {
    val storageFull = generateSequence<Throwable>(this) { it.cause }.take(6).any { error ->
        error is ErrnoException && error.errno == OsConstants.ENOSPC || error is IOException &&
            (error.message?.contains("ENOSPC") == true ||
                error.message?.contains("No space left on device", ignoreCase = true) == true)
    }
    return when {
        this is BackupTargetProblem || this is UnavailableOriginals || this is BackupFormatProblem -> checkNotNull(message)
        storageFull -> if (progress == null) "手机空间不足，请先清理空间" else "保存位置空间不足\n请换个位置重新导出"
        progress?.verifying == true -> "未通过回读校验\n请保留上次备份，换个位置重新导出"
        progress != null -> "导出未完成\n请保留上次备份，另存为新文件"
        this is SecurityException -> "文件无法读取，请先下载到手机"
        this is RestoreEditorBusy -> message.orEmpty()
        this is java.util.zip.ZipException -> "压缩包无法读取，请重新下载完整文件"
        else -> "无法检查这份备份，请选择完整的日记备份 ZIP"
    }
}
