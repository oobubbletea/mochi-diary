package com.localdiary.android

import androidx.compose.runtime.*
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.localdiary.android.data.DiaryDatabase
import com.localdiary.android.data.LocalPhotos
import com.localdiary.android.data.Visit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray

internal data class VisitReport(val ref: String, val name: String) {
    // A document URI can itself contain an entire filename.
    val previewId by lazy { versionOf(ref) }
}

internal fun Visit.reportRows() = reports.mapIndexed { index, ref ->
    VisitReport(ref, reportNames.getOrNull(index) ?: if (selfRecorded) "附件" else "检查报告")
}

internal fun List<VisitReport>.previewReport(id: String?) =
    if (id == null) null else firstOrNull { it.previewId == id }

// One saved value keeps names and references together even if a long edit is lost.
internal fun List<VisitReport>.reportJson(): String = JSONArray().also { data ->
    for (row in this) data.put(row.ref).put(row.name)
}.toString()

internal class VisitReports(val state: LongTextState) {
    val rows by derivedStateOf {
        val data = JSONArray(state.value)
        List(data.length() / 2) { VisitReport(data.getString(it * 2), data.getString(it * 2 + 1)) }
    }
    val refs by derivedStateOf { rows.map { it.ref } }

    fun add(picked: List<VisitReport>) {
        if (picked.isNotEmpty()) state.value = (rows + picked).distinctBy { it.ref }.reportJson()
    }

    fun remove(ref: String): Boolean {
        if (ref !in refs) return false
        state.value = rows.filterNot { it.ref == ref }.reportJson()
        return true
    }
}

internal fun Visit.revisionForEditor() = versionOf(archiveRow(reports).toString())

// One editor per activity. Keep only the outcome for its unique session, never
// an Activity callback or a second copy of a medical record after completion.
internal class VisitSave : ViewModel() {
    data class Status(val token: String, val saved: Boolean = false, val error: String? = null)
    var status by mutableStateOf<Status?>(null)
        private set

    fun locked(token: String) = status?.let { it.error == null && (!it.saved || it.token == token) } == true

    fun submit(token: String, db: DiaryDatabase, photos: LocalPhotos, opened: Visit?,
               edited: Visit?, sources: List<String>) {
        if (locked(token)) return
        status = Status(token)
        viewModelScope.launch {
            try {
                withContext(NonCancellable) {
                    val old = opened?.reports.orEmpty()
                    if (edited == null) db.commitVisit(requireNotNull(opened), null)
                    else if (opened!=null && sources==old && edited.reports==old) db.commitVisit(opened,edited)
                    else photos.save(sources, old, retainForHistory = true) { permanent ->
                        require(permanent.size == edited.reportNames.size)
                        db.commitVisit(opened, edited.copy(reports = permanent))
                    }
                    // A cleanup failure after Room commits must not offer another insert.
                    status = Status(token, saved = true)
                    sources.forEach(photos::releasePickerAccess)
                    if (edited != null) db.releasePast(photos, old - sources.toSet())
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (status == Status(token)) {
                    val message = when {
                        e is RecordChanged -> e.message.orEmpty()
                        (edited ?: opened)?.selfRecorded == true -> "保存失败，请重试。"
                        else -> "保存失败，请检查报告文件后重试。"
                    }
                    status = Status(token, error = message)
                }
            }
        }
    }
}
