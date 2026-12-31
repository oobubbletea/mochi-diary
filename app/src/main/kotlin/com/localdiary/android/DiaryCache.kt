package com.localdiary.android

import java.io.Closeable
import java.io.File

// More than one activity can own a preview while Android is recreating it.
// Final age/ownership checks and unlinking must be a single operation.
internal class CacheUse(private val file: File) : Closeable {
    private var closed = false

    init {
        synchronized(owners) { owners[file] = (owners[file] ?: 0) + 1 }
    }

    override fun close() = synchronized(owners) {
        if (!closed) {
            closed = true
            val left = owners.getValue(file) - 1
            if (left == 0) owners.remove(file) else owners[file] = left
        }
    }

    companion object {
        private val owners = mutableMapOf<File, Int>()
        fun active(file: File) = synchronized(owners) { file in owners }
        fun clear(item: OldCache) = synchronized(owners) {
            val file = item.file
            if (file in owners || !file.expiredCache() || file.length() != item.bytes ||
                file.lastModified() != item.modified) 0L
            else if (file.delete()) item.bytes else if (!file.exists()) 0L else null
        }
    }
}

private const val day = 86_400_000L
private const val uuid = "[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}"
private val cardName = Regex("""diary-(?:-?\d+\.(?:png|html)|$uuid-\d{3,}\.png)""")
private val printName = Regex(uuid)
private val partialName = Regex("""$uuid\.part""")

internal data class OldCache(val file: File, val bytes: Long, val modified: Long)

private fun File.expiredCache() = isFile && lastModified() in 1 until System.currentTimeMillis() - day

private fun File.oldCache(eligible: (File) -> Boolean): List<OldCache> =
    listFiles().orEmpty().mapNotNull { file ->
        if (eligible(file) && file.expiredCache() && !CacheUse.active(file))
            OldCache(file, file.length(), file.lastModified()) else null
    }

private fun File.cards() = oldCache { cardName.matches(it.name) }
internal fun String.isPendingPrint() = printName.matches(this)
private fun File.prints() = oldCache { it.name.isPendingPrint() }

internal fun File.clearExpiredCards() { cards().forEach { CacheUse.clear(it) } }
internal fun File.clearExpiredPrints() { prints().forEach { CacheUse.clear(it) } }

internal fun DiaryApplication.oldCache(): List<OldCache> =
    File(cacheDir, "story-cards").cards() + File(cacheDir, "pending-prints").prints() +
        File(filesDir, "attachment-work").oldCache { partialName.matches(it.name) } +
        cacheDir.oldCache { it.inactiveBackup() || it.inactiveRecording() ||
            (it.name.startsWith("diary-year-") && it.extension == "tmp") }

internal fun clearOldCache(files: List<OldCache>) = files.sumOf { checkNotNull(CacheUse.clear(it)) }

internal fun DiaryApplication.disposableFiles(): List<File> = oldCache().map { it.file }
