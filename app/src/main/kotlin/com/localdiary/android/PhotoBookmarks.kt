package com.localdiary.android

import androidx.room.withTransaction
import com.localdiary.android.data.DiaryDatabase
import com.localdiary.android.data.Keepsake
import com.localdiary.android.data.KeepsakeDao
import com.localdiary.android.data.LocalPhotos
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

internal val bookmarkMediaLabels = listOf("照片", "音频", "视频")

internal data class PhotoOrigin(val key:String,val ref:String)

internal data class BookmarkMedia(val ref: String, val label: String, val info: DiaryMedia? = null)

// The archive field sourcePhotoKey is shared by all linked media, including Live photos.
internal fun LocalPhotos.bookmarkMedia(ref: String): BookmarkMedia? {
    return try {
        val file = original(ref)
        if (!file.isFile) return null
        if (isImage(ref)) return BookmarkMedia(ref, "照片")
        val info = inspectMedia(file) ?: return null
        BookmarkMedia(ref, if (info.kind == MediaKind.Motion) "照片" else info.kind.label, info)
    } catch (_: IOException) { null }
      catch (_: IllegalArgumentException) { null }
}

// Originals normally never change. A restored or repaired file can occupy a
// previously cached path, even with identical length and modification time.
internal data class PhotoFileStamp(val path: String, val device: Long, val inode: Long, val bytes: Long,
    val modified: Long, val changed: Long, val modifiedNanos: Long, val changedNanos: Long)

internal fun File.photoStamp(): PhotoFileStamp {
    val stat = try { android.system.Os.stat(absolutePath) }
        catch (failure: android.system.ErrnoException) { throw IOException(failure) }
    if (!android.system.OsConstants.S_ISREG(stat.st_mode) || stat.st_size <= 0L) throw IOException("无法读取附件")
    return PhotoFileStamp(absolutePath, stat.st_dev, stat.st_ino, stat.st_size, stat.st_mtime, stat.st_ctime,
        if (android.os.Build.VERSION.SDK_INT >= 27) stat.st_mtim.tv_nsec else 0L,
        if (android.os.Build.VERSION.SDK_INT >= 27) stat.st_ctim.tv_nsec else 0L)
}

private val photoKeys = android.util.LruCache<PhotoFileStamp, String>(128)
internal fun File.photoKey(): String {
    val before = photoStamp()
    // API 26 only exposes whole seconds for timestamps.
    if (android.os.Build.VERSION.SDK_INT >= 27) photoKeys.get(before)?.let { return it }
    val key = before.bytes.toString() + ":" + inputStream().contentHash()
    if (before != photoStamp()) throw IOException("附件已变化")
    if (android.os.Build.VERSION.SDK_INT >= 27) photoKeys.put(before, key)
    return key
}

internal suspend fun LocalPhotos.resolveBookmark(refs: List<String>, key: String): String? =
    withContext(Dispatchers.IO) {
        val size = key.substringBefore(':').toLongOrNull() ?: return@withContext null
        refs.firstOrNull { ref ->
            try {
                val file = original(ref)
                file.isFile && file.length() == size && file.photoKey() == key
            } catch (_: IOException) { false }
              catch (_: IllegalArgumentException) { false }
        }
    }

// A second save can have a different id, especially after a backup or trash restore.
// Keep separate links to the same bytes when they come from different records.
internal suspend fun KeepsakeDao.hasMediaBookmark(row: Keepsake): Boolean {
    if(row.kind!="favorite") return false
    val key = row.sourcePhotoKey ?: return false
    return bookmarksFor(key).any {
        it.recordKeys == row.recordKeys && it.title == row.title && it.note == row.note
    }
}

internal suspend fun DiaryDatabase.saveMediaBookmark(files: LocalPhotos, row: Keepsake, ref: String): Boolean {
    require(row.kind == "favorite" && row.title in bookmarkMediaLabels && row.photos.isEmpty())
    val source = row.recordKeys.single()
    val kind = source.substringBefore('/')
    val id = source.substringAfter('/', "")
    require(id.isNotBlank())
    val key = withContext(Dispatchers.IO) {
        require(files.bookmarkMedia(ref)?.label == row.title)
        if (row.title == "照片") require(files.readableImage(ref))
        files.original(ref).photoKey()
    }
    return withTransaction {
        val attached = when (kind) {
            "diary" -> diaries().find(id)?.takeIf { it.deletedAt == null }?.photos
            "thought", "food" -> thoughts().find(id)?.takeIf {
                it.deletedAt == null && it.isFood == (kind == "food")
            }?.photos
            else -> null
        }
        require(ref in attached.orEmpty() && files.original(ref).photoKey() == key)
        require(row.sourcePhotoKey == null || row.sourcePhotoKey == key)
        val bookmark = row.copy(sourcePhotoKey = key)
        val previous = keepsakes().find(row.id)
        if (previous == bookmark) return@withTransaction false
        require(previous == null)
        if (keepsakes().hasMediaBookmark(bookmark)) return@withTransaction false
        keepsakes().save(bookmark)
        true
    }
}
