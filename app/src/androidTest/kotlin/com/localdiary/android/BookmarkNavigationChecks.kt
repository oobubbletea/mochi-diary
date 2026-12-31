package com.localdiary.android

import android.app.Instrumentation
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo as Node
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.localdiary.android.data.Keepsake
import com.localdiary.android.data.LocalPhotos
import java.util.concurrent.atomic.AtomicReference

internal suspend fun Instrumentation.verifyBookmarkNavigation(
    screen: MainActivity, files: LocalPhotos, restored: Map<String, RevisitRecord>, originals: List<String>
) {
    // The archive round trip supplied new IDs for every attachment. Keep the
    // original file as the separately owned copy in a pre-link favorite.
    val diary = checkNotNull(restored.getValue("diary/d").diary)
    val saved = originals[2]
    val target = diary.photos[2]
    check(saved != target)
    val sound = diary.photos[3]
    val layout = DiaryPhotoLayout(listOf("前后"), emptyList()).insertGallery(0, 1, diary.photos.take(3))
        .withVoice(target, sound)
    val page = diary.copy(markdown = layout.body, photos = layout.photos, photoOffsets = layout.offsets)
    val record = revisitRecords(listOf(page), emptyList()).single()
    val favorite = Keepsake("old-photo", "favorite", "照片", recordKeys = listOf(record.source.key), photos = listOf(saved))
    val linked = favorite.copy(photos = emptyList(), sourcePhotoKey = files.original(saved).photoKey())
    val duplicate = record.photos + saved
    val removed = record.photos - target
    check(files.bookmarkDestination(favorite, record.photos) == BookmarkDestination(saved, target))
    check(files.bookmarkDestination(favorite, record.photos.reversed()).target == target)
    check(files.bookmarkDestination(favorite, removed) == BookmarkDestination(saved, null))
    check(files.bookmarkDestination(favorite, emptyList()) == BookmarkDestination(saved, null))
    check(files.bookmarkDestination(favorite, duplicate) == BookmarkDestination(saved, null))
    check(files.bookmarkDestination(linked, duplicate) == BookmarkDestination(target, null))
    check(files.bookmarkDestination(linked, removed) == BookmarkDestination(null, null))
    check(files.bookmarkDestination(linked, record.photos) == BookmarkDestination(target, target))
    val audio = linked.copy(title = "音频", sourcePhotoKey = files.original(sound).photoKey())
    val recording = files.bookmarkDestination(audio, record.photos)
    check(recording.target == sound && page.bookmarkTarget(audio.title, "", recording.target)?.ref == target)
    for ((key, original) in listOf("thought/t" to originals[1], "food/m" to saved)) {
        val owner = restored.getValue(key)
        val old = favorite.copy(recordKeys = listOf(key), photos = listOf(original))
        check(files.bookmarkDestination(old, owner.photos).target == owner.photos.single())
    }

    val opened = AtomicReference<Triple<String, Boolean, String?>>()
    val open: (String, Boolean, String?) -> Unit = { id, isDiary, ref -> opened.set(Triple(id, isDiary, ref)) }
    val details = mutableStateOf(false)
    val current = mutableStateOf(record)
    runOnMainSync { screen.setContent { WarmTheme {
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp)) {
            if (details.value) FavoriteSourceRow(favorite, current.value, files, open)
            else MediaBookmarkRow(favorite, current.value, files, false, { _, _ -> error("No target") },
                { details.value = true }, { error("Unexpected removal") }, open)
        }
    } } }
    fun locate(node: Node?, label: String): Node? {
        if (node == null) return null
        if (node.text?.contains(label) == true || node.contentDescription?.contains(label) == true) return node
        for (i in 0 until node.childCount) locate(node.getChild(i), label)?.let { return it }
        return null
    }
    fun tap(label: String) {
        repeat(60) {
            uiAutomation.clearCache()
            var node = locate(uiAutomation.rootInActiveWindow, label)
            while (node != null && !node.isClickable) node = node.parent
            if (node != null && node.isEnabled && node.performAction(Node.ACTION_CLICK)) {
                waitForIdleSync()
                return
            }
            SystemClock.sleep(100)
        }
        error("收藏入口无法点击 $label")
    }
    fun verifyArrival(label: String) {
        tap(label)
        val result = checkNotNull(opened.getAndSet(null))
        check(result == Triple(diary.id, true, target))
        val focus = checkNotNull(page.bookmarkTarget(favorite.title, favorite.note, result.third))
        val gallery = layout.readablePieces()[focus.piece] as DiaryPiece.Gallery
        check(gallery.refs.indexOf(focus.ref) == 2)
    }
    verifyArrival("查看原记录")
    tap("更多操作")
    tap("查看已存照片")
    verifyArrival("日记 · ")
    // Returning to a changed source must invalidate the old selection.
    runOnMainSync { details.value = false; current.value = record.copy(photos = duplicate) }
    tap("查看原记录")
    check(opened.get() == Triple(diary.id, true, null))
}
