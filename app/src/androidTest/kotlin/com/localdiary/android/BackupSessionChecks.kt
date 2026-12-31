package com.localdiary.android

import android.app.Instrumentation
import android.content.Intent
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModelProvider
import androidx.room.withTransaction
import com.localdiary.android.data.Thought
import java.io.File
import java.util.UUID
import kotlinx.coroutines.*

internal fun Instrumentation.verifyBackupSession() {
    val app = targetContext.applicationContext as DiaryApplication
    check(app.packageName.endsWith(".daycheck")) { "Requires the isolated test application" }
    val db = app.database
    val original = Thought(UUID.randomUUID().toString(), 1700000000000, "Asia/Shanghai", "原来的内容")
    val local = original.copy(text = "在本机编辑过")
    val dir = File(app.cacheDir, "story-cards").apply { mkdirs() }
    val zip = File.createTempFile("transfer-session-", ".zip", dir)
    val uri = FileProvider.getUriForFile(app, app.packageName + ".cards", zip)
    val flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
    fun session(activity: ComponentActivity) = ViewModelProvider(activity)[BackupSession::class.java]
    fun await(label: String, checkNow: () -> Boolean) {
        val start = SystemClock.uptimeMillis()
        while (true) {
            var ok = false
            runOnMainSync { ok = checkNow() }
            if (ok) return
            check(SystemClock.uptimeMillis() - start < 20000) { label }
            SystemClock.sleep(60)
        }
    }
    fun imports() = app.cacheDir.listFiles().orEmpty().filter { it.name.startsWith("journal-import-") }.toSet()
    val before = imports()
    try {
        runBlocking { db.thoughts().save(original) }
        val screen = startActivitySync(Intent(app, MainActivity::class.java).addFlags(flags)) as MainActivity
        lateinit var export: BackupSession
        runBlocking {
            // Hold the writer before it can take the DB snapshot. Force a real recreation mid-export.
            val release = CompletableDeferred<Unit>()
            val locked = CompletableDeferred<Unit>()
            val transaction = launch(Dispatchers.IO) {
                db.withTransaction {
                    locked.complete(Unit)
                    withTimeout(30000) { release.await() }
                }
            }
            try {
                withTimeout(12000) { locked.await() }
                runOnMainSync {
                    export = session(screen)
                    export.export(uri, 0, null)
                    export.inspect(uri) // must not start concurrently
                    check(export.busy && export.progress != null)
                    screen.recreate()
                }
                await("rotation before snapshot") { screen.isDestroyed }
            } finally {
                release.complete(Unit)
                transaction.join()
            }
        }
        await("export not completed") { !export.busy }
        check(export.completed && export.message.contains("校验通过")) { export.message }
        check(runBlocking { inspectBackup(zip) }.missingDraftMedia == 0)
        val originalZip = zip.inputStream().contentHash()
        val completedAt = export.lastExport
        val previous = app.getSharedPreferences("backup-history", 0).all
        runOnMainSync { export.export(uri, 0L, null) }
        await("protect prior export") { !export.busy }
        check(!export.completed && "文件已有内容" in export.message)
        check(export.lastExport == completedAt && zip.inputStream().contentHash() == originalZip)
        check(app.getSharedPreferences("backup-history", 0).all == previous)
        runOnMainSync { export.inspect(uri) }
        await("inspection") { !export.busy }
        check(!export.message.contains("失败")) { export.message }
        runBlocking { db.thoughts().save(local) }

        val handoff = startActivitySync(Intent(app, ReceiveBackupActivity::class.java)
            .setAction(Intent.ACTION_VIEW).setDataAndType(uri, "application/zip").addFlags(flags)) as ReceiveBackupActivity
        lateinit var owner: BackupSession
        runOnMainSync { owner = session(handoff) }
        await("external preview") { owner.review?.let { it.preview != null || it.error.isNotEmpty() } == true }
        val review = checkNotNull(owner.review)
        val conflict = checkNotNull(review.preview) { review.error }.conflicts.single { it.id.endsWith(original.id) }
        val staged = (imports() - before).single()
        check(!staged.inactiveBackup())
        zip.writeText("source no longer available")
        runOnMainSync {
            review.confirm(false)
            check(!review.busy) // no implicit default for unresolved conflicts
            review.choices[conflict.id] = RestoreChoice.Backup
            handoff.recreate()
        }
        await("rotated preview") { handoff.isDestroyed }
        waitForIdleSync()
        check(owner.review === review && review.choices[conflict.id] == RestoreChoice.Backup)
        check(runBlocking { db.thoughts().find(original.id) } == local)
        check((imports() - before) == setOf(staged))
        // Another editor may have finished while the user was comparing versions.
        val newer = local.copy(text = "预览时又补了一句话")
        runBlocking { db.thoughts().save(newer) }
        runOnMainSync { review.confirm(false) }
        await("stale comparison did not refresh") { !review.busy && review.error.isNotEmpty() }
        check(review.choices.isEmpty() && review.preview?.conflicts?.single()?.localVersion != conflict.localVersion)
        check(runBlocking { db.thoughts().find(original.id) } == newer)
        runOnMainSync {
            review.choices[conflict.id] = RestoreChoice.Backup
            review.confirm(false)
            review.confirm(false)
        }
        await("confirmed restore did not finish") { owner.review == null || review.error.isNotBlank() }
        check(review.result != null) { review.error }
        check(runBlocking { db.thoughts().find(original.id) } == original)
        check(imports() == before)
        check(zip.readText() == "source no longer available")
    } finally {
        zip.delete()
        runBlocking { db.thoughts().delete(original.id) }
    }
}
