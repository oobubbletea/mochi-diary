package com.localdiary.android

import android.app.Instrumentation
import androidx.room.Room
import com.localdiary.android.data.DiaryDatabase
import com.localdiary.android.data.Thought
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.UUID
import kotlinx.coroutines.*

private suspend fun verifyFailedTargetProbes() {
    val privatePath = "模拟私密路径"
    for (size in listOf(0L, null)) {
        for (mode in listOf("read", "closeAfterByte", "closeAfterEnd", "cancelRead", "cancelClose")) {
            var reads = 0
            var closes = 0
            val failure = runCatching {
                verifyDocumentTarget(size) {
                    object : InputStream() {
                        override fun read(): Int {
                            reads++
                            return when (mode) {
                                "read" -> throw IOException(privatePath)
                                "cancelRead" -> throw CancellationException()
                                "closeAfterByte" -> 0 // NUL is a byte, not EOF.
                                else -> -1
                            }
                        }
                        override fun close() {
                            closes++
                            if (mode == "cancelClose") throw CancellationException()
                            if (mode.startsWith("close")) throw IOException(privatePath)
                        }
                    }
                }
            }.exceptionOrNull()
            check(reads == 1 && closes == 1)
            if (mode.startsWith("cancel")) {
                check(failure is CancellationException)
            } else {
                check(failure is BackupTargetProblem) { "$mode $size" }
                val message = failure.backupFeedback(BackupProgress(0, 0))
                val expected = if (mode == "closeAfterByte") "文件已有内容" else "无法确认"
                check(expected in message && privatePath !in message) { "$mode $size" }
            }
        }
    }
}

internal fun Instrumentation.verifyBackupDestination() = runBlocking {
    val app = targetContext.applicationContext as DiaryApplication
    check(app.packageName.endsWith(".daycheck"))
    val db = Room.inMemoryDatabaseBuilder(app, DiaryDatabase::class.java).build()
    val name = "backup-destination-" + UUID.randomUUID()
    val history = app.getSharedPreferences(name, 0)
    val secret = "模拟私密文件名及正文"
    val drafts = emptyMap<String, String>()
    try {
        val noSize = runCatching { verifyDocumentTarget(null) { null } }.exceptionOrNull()
        check(noSize is BackupTargetProblem && "无法确认" in noSize.backupFeedback(BackupProgress(0, 0)))
        verifyDocumentTarget(null) { byteArrayOf().inputStream() }
        verifyDocumentTarget(0) { byteArrayOf().inputStream() }
        verifyDocumentTarget(0) { throw SecurityException(secret) }
        check(runCatching { verifyDocumentTarget(0) { null } }.exceptionOrNull() is BackupTargetProblem)
        check(runCatching { verifyDocumentTarget(0) { throw IOException(secret) } }.exceptionOrNull() is BackupTargetProblem)
        check(runCatching { verifyDocumentTarget(null) { throw SecurityException(secret) } }.exceptionOrNull() is BackupTargetProblem)
        verifyFailedTargetProbes()
        // A writer can silently accept the input and truncate a regular file.
        val probe=java.io.File.createTempFile("verify-size-", ".tmp", app.cacheDir)
        try {
            probe.outputStream().use { out->
                out.write(byteArrayOf(1,2,3))
                check(out.checkDocumentLength(3))
                out.channel.truncate(1)
                check(runCatching {out.checkDocumentLength(3)}.exceptionOrNull() is BackupTargetProblem)
            }
            val pipe=android.os.ParcelFileDescriptor.createPipe()
            pipe[0].use {
                android.os.ParcelFileDescriptor.AutoCloseOutputStream(pipe[1]).use { out->
                    out.write(13)
                    check(!out.checkDocumentLength(1))
                }
            }
        } finally {probe.delete()}
        for (size in listOf(8000L, 0L, null)) {
            var reads = 0
            var closes = 0
            val rejected = runCatching {
                verifyDocumentTarget(size) {
                    object : InputStream() {
                        override fun read(): Int { reads++; return 42 }
                        override fun close() { closes++ }
                    }
                }
            }.exceptionOrNull()
            check(rejected is BackupTargetProblem && "文件已有内容" in rejected.message.orEmpty())
            check(reads == closes && reads == if (size == 8000L) 0 else 1)
        }
        val oldZip = ByteArrayOutputStream()
        db.thoughts().save(Thought("one", 1000, "Asia/Shanghai", "旧内容"))
        writeCompleteBackup(db, app.photos, oldZip, history, draftSnapshot = drafts) { oldZip.toByteArray().inputStream() }
        val baseline = history.all
        val oldFile = oldZip.toByteArray()
        db.thoughts().save(Thought("one", 1000, "Asia/Shanghai", "新内容"))
        fun unchanged() {
            check(baseline == history.all && oldZip.toByteArray().contentEquals(oldFile))
        }
        for (mode in listOf("space", "close", "open", "changed", "read")) {
            var closed = 0
            var read = false
            val sink = object : ByteArrayOutputStream() {
                override fun write(b: ByteArray, off: Int, len: Int) {
                    if (mode == "space") {
                        super.write(b, off, minOf(50, len))
                        throw IOException("ENOSPC /$secret")
                    }
                    super.write(b, off, len)
                }
                override fun close() {
                    closed++
                    if (mode == "close") throw IOException(secret)
                }
            }
            var phase = BackupProgress(0, 0)
            val failure = runCatching {
                writeCompleteBackup(db, app.photos, sink, history, update = { phase = it }, draftSnapshot = drafts) {
                    read = phase.verifying && phase.bytes == 0L && phase.total == sink.size().toLong()
                    when (mode) {
                        "open" -> throw SecurityException(secret)
                        "changed" -> sink.toByteArray().also { it[1] = (it[1].toInt() xor 1).toByte() }.inputStream()
                        "read" -> object : InputStream() { override fun read(): Int = throw IOException(secret) }
                        else -> error("Should not start verification")
                    }
                }
            }.exceptionOrNull()
            check(failure is Exception && failure !is CancellationException && closed == 1) { "$mode $closed $failure" }
            check(read == (mode !in listOf("space", "close")))
            val message = failure.backupFeedback(phase)
            check(secret !in message)
            check(when (mode) {
                "space" -> "空间不足" in message && sink.size() > 0
                "close" -> "导出未完成" in message
                else -> "未通过回读" in message
            }) { "$mode $message" }
            unchanged()
        }
        for (duringRead in listOf(false, true)) {
            var reached = false
            var readStarted = false
            val task = launch(Dispatchers.IO) {
                val owner = coroutineContext.job
                val sink = ByteArrayOutputStream()
                writeCompleteBackup(db, app.photos, sink, history, update = { p ->
                    if (p.verifying == duringRead && !reached) {
                        reached = true
                        owner.cancel()
                    }
                }, draftSnapshot = drafts) {
                    readStarted = true
                    sink.toByteArray().inputStream()
                }
            }
            task.join()
            check(task.isCancelled && reached && !readStarted)
            unchanged()
        }
        val cancelled = Job().apply { cancel() }
        val output = ByteArrayOutputStream()
        val writer = BackupWriter(output, 10, cancelled) {}
        check(runCatching { writer.write(5) }.exceptionOrNull() is CancellationException && output.size() == 0)
        check(secret !in IllegalArgumentException(secret).backupFeedback(null))
        check(secret !in IOException(secret).backupFeedback(BackupProgress(12, 12, true)))
        // A retry to a fresh target still records the updated baseline.
        val retry = ByteArrayOutputStream()
        writeCompleteBackup(db, app.photos, retry, history, draftSnapshot = drafts) { retry.toByteArray().inputStream() }
        check(history.getString("baseline", null) != baseline["baseline"])
    } finally {
        db.close()
        app.deleteSharedPreferences(name)
    }
    Unit
}
