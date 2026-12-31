package com.localdiary.android

import android.app.Instrumentation
import android.content.ContextWrapper
import android.os.Bundle
import android.os.Parcel
import androidx.room.Room
import androidx.room.withTransaction
import com.localdiary.android.data.DiaryDatabase
import com.localdiary.android.data.LocalPhotos
import com.localdiary.android.data.Visit
import kotlinx.coroutines.*
import java.io.File
import java.util.UUID

internal fun Instrumentation.verifyVisitState() {
    val owner = "visit/test/reports"
    val store = LongTextStore()
    val rows = List(500) { VisitReport("content://test/$it", "报告 $it.pdf") }
    val original = Visit("test", 21000, "复查", reports = rows.map { it.ref }, reportNames = rows.map { it.name })
    val json = original.reportRows().reportJson()
    check(json.length > 8192)
    val list = VisitReports(LongTextState(json))
    val baseline = store.save(owner, list.state)
    check(LongTextStore().restore(owner, baseline, json).let { !it.unavailable && it.value == json })
    val changed = original.copy(reportNames = original.reportNames.reversed())
    check(original.revisionForEditor() != changed.revisionForEditor())
    check(LongTextStore().restore(owner, baseline, changed.reportRows().reportJson()).unavailable)

    val name = "一份\"检查\"\n📄".repeat(1500) + ".pdf"
    val first = VisitReport("content://test/一/$name", name)
    val second = VisitReport("content://test/二", name)
    list.add(listOf(first, second, first.copy(name = "重复选择")))
    check(list.rows == rows + first + second)
    val note = LongTextState("身体感受").apply { value = "途中记下的情况".repeat(5000) }
    val saved = Bundle().apply {
        putBundle("reports", store.save(owner, list.state))
        putBundle("note", store.save("visit/test/note", note))
        putString("preview", first.previewId)
    }
    val parcel = Parcel.obtain()
    val snapshot = try {
        parcel.writeBundle(saved)
        check(parcel.dataSize() < 4096)
        parcel.setDataPosition(0)
        checkNotNull(parcel.readBundle())
    } finally { parcel.recycle() }
    val reportBundle = checkNotNull(snapshot.getBundle("reports"))
    val noteBundle = checkNotNull(snapshot.getBundle("note"))
    val preview = checkNotNull(snapshot.getString("preview"))
    val rotated = VisitReports(store.restore(owner, reportBundle, json))
    check(!rotated.state.unavailable && rotated.rows == list.rows)
    check(store.restore("visit/test/note", noteBundle, "身体感受").value == note.value)
    check(rotated.remove(rows.first().ref))
    check(!rotated.remove(rows.first().ref))
    check(rotated.rows.previewReport(preview) == first)
    check(rotated.remove(first.ref))
    check(rotated.rows.previewReport(preview) == null)
    check(rotated.rows.last() == second && rotated.refs == rows.drop(1).map { it.ref } + second.ref)

    // Losing the process should never silently accept the old list or another field.
    val cold = LongTextStore()
    val missing = VisitReports(cold.restore(owner, reportBundle, json))
    check(missing.state.unavailable && missing.rows == rows && missing.rows.previewReport(preview) == null)
    check(cold.restore(owner, cold.save(owner, missing.state), json).unavailable)
    missing.state.acknowledge()
    check(!missing.state.unavailable && missing.rows == rows)
    val typed = cold.restore("visit/test/note", noteBundle, "身体感受")
    check(typed.unavailable && typed.value == "身体感受")
    typed.value = "重写"
    check(!typed.unavailable)
    val short = cold.save("visit/test/note", typed)
    check(LongTextStore().restore("visit/test/note", short, "身体感受").value == "重写")
    check(cold.restore("visit/another/note", short, "原文").let { it.unavailable && it.value == "原文" })

    verifyVisitSubmit()
}

private fun Instrumentation.verifyVisitSubmit() = runBlocking {
    val namespace = "visit-submit-" + UUID.randomUUID()
    val folder = File(targetContext.cacheDir, namespace)
    val files = LocalPhotos(object : ContextWrapper(targetContext) {
        override fun getFilesDir() = folder
        override fun getSharedPreferences(name: String, mode: Int) = super.getSharedPreferences(namespace, mode)
    })
    val db = Room.inMemoryDatabaseBuilder(targetContext, DiaryDatabase::class.java).build()
    try {
        val save = VisitSave()
        val record = Visit("new", 21000, "测试", selfRecorded = true, temperatureTenths = 368)
        suspend fun awaitResult() = withContext(Dispatchers.Main) {
            withTimeout(10_000L) {
                while (save.status?.saved != true && save.status?.error == null) delay(10)
                checkNotNull(save.status)
            }
        }
        // The second submission races a blocked first insert. The same token also
        // guards the gap between a successful insert and the new screen returning.
        db.withTransaction {
            withContext(Dispatchers.Main) {
                save.submit("one", db, files, null, record, emptyList())
                save.submit("one", db, files, null, record.copy(id = "extra"), emptyList())
                check(save.status == VisitSave.Status("one") && save.locked("one"))
            }
        }
        check(awaitResult().saved)
        withContext(Dispatchers.Main) {
            save.submit("one", db, files, null, record.copy(id = "other"), emptyList())
            check(save.status?.saved == true && save.locked("one") && !save.locked("two"))
        }
        check(db.personal().allVisits() == listOf(record))
        withContext(Dispatchers.Main) {
            save.submit("two", db, files, record.copy(note = "过期"), record.copy(note = "不应覆盖"), emptyList())
        }
        check(awaitResult().error == RecordChanged().message)
        check(db.personal().visit(record.id) == record)
        val old = Visit("visit", 21000, "复查", reports = listOf("a", "b"), reportNames = listOf("甲.pdf", "乙.pdf"))
        db.personal().save(old)
        val next = old.copy(reportNames = old.reportNames.reversed())
        withContext(Dispatchers.Main) {
            save.submit("three", db, files, old, next, old.reports.reversed())
        }
        check(awaitResult().saved)
        check(db.personal().visit(old.id)?.reportRows() == old.reportRows().reversed())
    } finally {
        db.close()
        targetContext.deleteSharedPreferences(namespace)
        folder.deleteRecursively()
    }
}
