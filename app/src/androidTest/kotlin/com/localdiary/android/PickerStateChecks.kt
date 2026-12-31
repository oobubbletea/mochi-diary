package com.localdiary.android

import android.app.Instrumentation
import android.os.Bundle
import android.os.Parcel
import kotlinx.coroutines.runBlocking

private fun Bundle.pickerRoundTrip(limit: Int): Bundle {
    val parcel = Parcel.obtain()
    try {
        parcel.writeBundle(this)
        check(parcel.dataSize() < limit) { "Picker state used ${parcel.dataSize()} bytes" }
        parcel.setDataPosition(0)
        return checkNotNull(parcel.readBundle(EditorPhotoBatch::class.java.classLoader))
    } finally { parcel.recycle() }
}

// Only synthetic names. A rejected restore must never open any of the URIs.
internal fun Instrumentation.verifyPickerState() = runBlocking {
    val owner = "new-diary/one"
    val target = PhotoBatchTarget(owner, listOf("placed"), listOf("held"), "前后", listOf(1))
    val revision = target.revision(PhotoDestination.Inline)
    val refs = List(3000) { "content://media/external/images/media/${90000 + it}" }
    val document = "content://pick/document/海边🌙%20灯塔"
    val other = "content://pick/document/第二张"
    val store = PickerStore()

    // Grid taps and a sweep may remove a URI that originally came from Files.
    // A later picker result must not add it back unless it was explicitly picked.
    val first = PickerSelection().addDocuments(listOf(document, refs[2], refs[3], refs[2]), listOf(refs[3]))
    check(first.refs == listOf(document, refs[2]))
    val cleared = first.select(listOf(document))
    val again = cleared.addDocuments(listOf(other, document), emptyList())
    check(again.refs == listOf(document, other) && again.files == setOf(document, other))
    val last = again.select(emptyList())
    check(last.files.isEmpty() && last.refs.isEmpty())
    val reordered = first.select(listOf(refs[2], document)).addDocuments(listOf(other), emptyList())
    check(reordered.refs == listOf(refs[2], document, other))

    val album = PickerSelection(refs.reversed() + document, setOf(document, refs[2]))
    for (phase in listOf("album/$owner", "preview/$owner", "duplicates/$owner", owner)) {
        val saved = store.save(phase, album, revision).pickerRoundTrip(36 * 1024)
        check(PickerStore().restore(phase, saved, revision) == album)
        check(PickerStore().restore(phase, saved, "changed").unavailable)
        check(PickerStore().restore("other", saved, revision).let { it.unavailable && it.refs.isEmpty() })
        val damaged = Bundle(saved).apply { putByteArray("selection", byteArrayOf(0, 1)) }
        check(store.restore(phase, damaged, revision).unavailable)
    }
    val large = PickerSelection(List(12000) { "content://pick/$it/" + "长文件名".repeat(16) })
    val longUri = PickerSelection(listOf("content://pick/" + "图".repeat(200000)))
    for (selection in listOf(large, longUri)) {
        val saved = store.save(owner, selection, revision).pickerRoundTrip(1024)
        check(!saved.containsKey("selection"))
        check(PickerStore().restore(owner, saved, revision).unavailable)
        check(store.restore(owner, saved, revision) == selection)
    }

    for (where in PhotoDestination.entries) {
        val sources = if (where == PhotoDestination.Media) listOf(document) else album.refs
        val batch = EditorPhotoBatch(sources, where, capture = false, chronological = true,
            run = 1, caret = 1, before = target.revision(where))
        val saved = store.saveBatch(owner, batch).pickerRoundTrip(36 * 1024)
        val restored = PickerStore().restoreBatch(owner, saved)
        check(restored == batch && target.rejected(restored) == null)
        check(target.rejected(store.restoreBatch("other", saved)) == PhotoBatchResult.Unavailable)
        check(PhotoBatchTarget(owner, emptyList()).rejected(restored) == PhotoBatchResult.Changed)

        val huge = batch.copy(sources = if (where == PhotoDestination.Media) longUri.refs else large.refs)
        val small = store.saveBatch(owner, huge).pickerRoundTrip(4096)
        check(store.restoreBatch(owner, small) == huge)
        val lost = PickerStore().restoreBatch(owner, small)
        val files = (targetContext.applicationContext as DiaryApplication).photos
        check(files.deliverEditorBatch(lost, { target }) { _, _ -> error("Inserted an incomplete batch") } ==
            PhotoBatchResult.Unavailable)
        val committed = PhotoBatchTarget(owner, emptyList(), receipt = batch.id)
        check(files.deliverEditorBatch(lost, { committed }) { _, _ -> error("Inserted twice") } ==
            PhotoBatchResult.AlreadyAttached)
    }
}
