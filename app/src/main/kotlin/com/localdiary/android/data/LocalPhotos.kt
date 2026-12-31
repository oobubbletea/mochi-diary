package com.localdiary.android.data

import android.content.Context
import com.localdiary.android.CacheUse
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

internal class MissingDraftAttachment(val number: Int) : IOException()

class LocalPhotos(internal val context: Context) {
    private val resolver = context.contentResolver
    private val directory = File(context.filesDir, "photos")

    internal val draftPreferences get() = context.getSharedPreferences("diary-drafts", Context.MODE_PRIVATE)
    private val draftSources = context.getSharedPreferences("draft-attachment-sources", Context.MODE_PRIVATE)
    private val retainedSources = File(context.filesDir, "draft-sources")
    private val imageTypes = context.getSharedPreferences("attachment-images", Context.MODE_PRIVATE)

    fun retainPickerAccess(uri: Uri) {
        try {
            resolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: SecurityException) {
            // Some pickers only grant temporary access.
        }
    }

    fun releasePickerAccess(reference: String) {
        val uri = Uri.parse(reference)
        if (uri.scheme != "content") return
        try {
            resolver.releasePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: SecurityException) {
            // A temporary grant needs no explicit release.
        }
    }

    suspend fun save(
        draft: List<String>,
        existing: List<String>,
        includeCapture: Boolean = false,
        retainForHistory: Boolean = false,
        persist: suspend (List<String>) -> Unit,
    ) = withContext(NonCancellable + Dispatchers.IO) {
        val copied = mutableListOf<String>()
        val resolved = try {
            draft.distinct().mapIndexed { index, source ->
                if (source in existing) {
                    source
                } else {
                    val uri = Uri.parse(source)
                    require(uri.scheme == "content" || source.startsWith("draft:"))
                    if (source.startsWith("draft:") && readableFile(source).length() == 0L) throw MissingDraftAttachment(index + 1)
                    val reference = UUID.randomUUID().toString()
                    val file = resolve(reference)
                    if (!directory.isDirectory && !directory.mkdirs()) throw IOException("Photo directory unavailable")
                    copied += reference
                    copyAttachment(source, file, includeCapture)
                    isImage(reference)
                    reference
                }
            }.also { persist(it) }
        } catch (error: Exception) {
            copied.forEach(::remove)
            throw error
        }
        if (!retainForHistory) existing.filterNot(resolved::contains).forEach(::remove)
    }

    suspend fun decode(reference: String, maxSide: Int): Bitmap? = withContext(Dispatchers.IO) {
        try {
            val uri = Uri.parse(reference)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val source = if (uri.scheme == "content") {
                    ImageDecoder.createSource(resolver, uri)
                } else {
                    ImageDecoder.createSource(readableFile(reference))
                }
                ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    val scale = (maxSide.toFloat() / maxOf(info.size.width, info.size.height)).coerceAtMost(1f)
                    decoder.setTargetSize(
                        (info.size.width * scale).toInt().coerceAtLeast(1),
                        (info.size.height * scale).toInt().coerceAtLeast(1),
                    )
                }
            } else {
                decodeLegacy(reference, maxSide)
            }
        } catch (_: IOException) {
            null
        } catch (_: SecurityException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private fun decodeLegacy(reference: String, maxSide: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        open(reference)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        val size = maxOf(bounds.outWidth, bounds.outHeight)
        if (size <= 0) return null
        var sample = 1
        while (size / sample > maxSide) sample *= 2
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        val bitmap = open(reference)?.use { BitmapFactory.decodeStream(it, null, options) } ?: return null
        val orientation = try { open(reference)?.use {
            ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        } } catch (_: IOException) { null }
        val transform = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> transform.setScale(-1f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> transform.setRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> transform.setScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { transform.setRotate(90f); transform.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_ROTATE_90 -> transform.setRotate(90f)
            ExifInterface.ORIENTATION_TRANSVERSE -> { transform.setRotate(-90f); transform.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_ROTATE_270 -> transform.setRotate(-90f)
            else -> return bitmap
        }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, transform, true)
    }

    internal suspend fun capture(reference: String): PhotoCapture = withContext(Dispatchers.IO) {
        try {
            openCapture(reference)?.use(::readPhotoCapture) ?: PhotoCapture()
        } catch (_: IOException) {
            PhotoCapture()
        } catch (_: SecurityException) {
            PhotoCapture()
        } catch (_: IllegalArgumentException) {
            PhotoCapture()
        }
    }

    internal fun openCapture(reference: String): InputStream? {
        val uri = Uri.parse(reference)
        if (Build.VERSION.SDK_INT >= 29 && uri.scheme == "content" &&
            context.checkSelfPermission(android.Manifest.permission.ACCESS_MEDIA_LOCATION) ==
                android.content.pm.PackageManager.PERMISSION_GRANTED) {
            try {
                val media = if (uri.authority == android.provider.MediaStore.AUTHORITY) uri
                    else android.provider.MediaStore.getMediaUri(context, uri)
                if (media != null) resolver.openInputStream(android.provider.MediaStore.setRequireOriginal(media))?.let { return it }
            } catch (_: RuntimeException) {
                // A document provider can grant file access without exposing a media URI.
            } catch (_: IOException) {
                // The selected document may still be readable using the original grant.
            }
        }
        return open(reference)
    }

    internal fun open(reference: String): InputStream? {
        val uri = Uri.parse(reference)
        return if (uri.scheme == "content") resolver.openInputStream(uri) else readableFile(reference).inputStream()
    }

    internal fun readableFile(ref: String): File {
        if (!ref.startsWith("draft:")) return resolve(ref)
        val id = UUID.fromString(ref.removePrefix("draft:"))
        val original = draftSources.getString(ref, null) ?: return File(context.filesDir, "draft-photos/$id")
        return resolve(original).takeIf { it.exists() } ?: File(retainedSources, original)
    }

    // Normalised bounds are in display orientation, just like decode(). Never edit the source.
    internal suspend fun stageCrop(source:String, bounds:android.graphics.RectF, includeCapture:Boolean):String {
        val ref="draft:"+UUID.randomUUID()
        val file=readableFile(ref)
        fun area(w:Int,h:Int):android.graphics.Rect {
            val x=Math.round(bounds.left*w).coerceIn(0,w-1)
            val y=Math.round(bounds.top*h).coerceIn(0,h-1)
            return android.graphics.Rect(x,y,Math.round(bounds.right*w).coerceIn(x+1,w),Math.round(bounds.bottom*h).coerceIn(y+1,h))
        }
        try {
            withContext(Dispatchers.IO) {
                writeAttachment(file) { part ->
                    val image=if(Build.VERSION.SDK_INT>=28) {
                        val uri=Uri.parse(source)
                        val input=if(uri.scheme=="content") ImageDecoder.createSource(resolver,uri)
                            else ImageDecoder.createSource(readableFile(source))
                        ImageDecoder.decodeBitmap(input) { decoder, info, _ ->
                            decoder.allocator=ImageDecoder.ALLOCATOR_SOFTWARE
                            val size=info.size
                            val rect=area(size.width,size.height)
                            val scale=minOf(1f,4096f/maxOf(rect.width(),rect.height()),8192f/maxOf(size.width,size.height))
                            val w=(size.width*scale).toInt().coerceAtLeast(1)
                            val h=(size.height*scale).toInt().coerceAtLeast(1)
                            decoder.setTargetSize(w,h)
                            decoder.crop=area(w,h)
                        }
                    } else {
                        val base=decodeLegacy(source,3072) ?: throw IOException()
                        val rect=area(base.width,base.height)
                        Bitmap.createBitmap(base,rect.left,rect.top,rect.width(),rect.height()).also { if(it!==base)base.recycle() }
                    }
                    val png=image.hasAlpha()
                    try {
                        part.outputStream().buffered().use { stream ->
                            if(!image.compress(if(png) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG,95,stream))throw IOException()
                        }
                    } finally { image.recycle() }
                    if(includeCapture && !png) {
                        val tags=listOf("DateTimeOriginal","OffsetTimeOriginal","GPSLatitude","GPSLongitude","GPSLatitudeRef","GPSLongitudeRef")
                        val attrs=runCatching { openCapture(source)?.use { input ->
                            val from=ExifInterface(input)
                            tags.mapNotNull { k->from.getAttribute(k)?.let { k to it } }
                        }}.getOrNull()
                        if(!attrs.isNullOrEmpty()) {
                            val exif=ExifInterface(part.path)
                            for((k,v) in attrs)exif.setAttribute(k,v)
                            exif.saveAttributes()
                        }
                    }
                }
            }
            return ref
        } catch(error:Throwable) {
            file.delete()
            throw error
        }
    }

    internal fun discardDraftPhoto(ref: String) {
        if (!ref.startsWith("draft:")) return
        synchronized(draftSources) {
            val original = draftSources.getString(ref, null)
            if (original == null) readableFile(ref).delete()
            else {
                check(draftSources.edit().remove(ref).commit())
                if (original !in draftSources.all.values) File(retainedSources, original).delete()
            }
        }
    }

    internal fun isImage(reference: String): Boolean {
        val permanent = !reference.contains(':')
        if (permanent && imageTypes.contains(reference)) return imageTypes.getBoolean(reference, false)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        open(reference)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        val image = bounds.outWidth > 0 && bounds.outHeight > 0
        if (permanent) imageTypes.edit().putBoolean(reference, image).apply()
        return image
    }

    // A killed import must not leave a half-written file indistinguishable
    // from a real original. Publish only complete bytes on the same volume.
    private inline fun writeAttachment(target: File, write: (File) -> Unit) {
        val work = File(context.filesDir, "attachment-work")
        if (!work.isDirectory && !work.mkdirs() && !work.isDirectory) throw IOException("无法创建临时目录")
        val part = File(work, UUID.randomUUID().toString() + ".part")
        CacheUse(part).use {
            try {
                write(part)
                target.parentFile?.mkdirs()
                if (part.length() == 0L || target.exists() || !part.renameTo(target))
                    throw IOException("无法写入附件")
            } finally {
                part.delete()
            }
        }
    }

    private fun copyAttachment(source: String, target: File, includeCapture: Boolean) {
        val input = (if (includeCapture) openCapture(source) else open(source)) ?: throw IOException("无法读取附件")
        input.use { stream ->
            writeAttachment(target) { part ->
                part.outputStream().use { if (stream.copyTo(it) == 0L) throw IOException("附件为空") }
            }
        }
    }

    internal suspend fun stageDraftPhotos(refs: List<String>, includeCapture: Boolean = false): List<String> {
        val written = mutableListOf<String>()
        // Cancellation can arrive after IO finishes but before the caller receives the list.
        return try {
            withContext(Dispatchers.IO) {
                for (ref in refs) {
                    ensureActive()
                    val name = "draft:" + UUID.randomUUID()
                    written.add(name)
                    if (!ref.contains(':')) {
                        synchronized(draftSources) {
                            if (resolve(ref).length() == 0L) throw IOException("原附件已丢失")
                            check(draftSources.edit().putString(name, ref).commit())
                        }
                    } else {
                        val file = readableFile(name)
                        file.parentFile?.mkdirs()
                        copyAttachment(ref, file, includeCapture)
                    }
                }
                written.toList()
            }
        } catch (e: Throwable) {
            withContext(Dispatchers.IO + NonCancellable) { written.forEach(::discardDraftPhoto) }
            throw e
        }
    }

    internal fun restoreDraftPhoto(sourceId: String, expectedBytes: Long, open: () -> InputStream): String {
        val ref = "draft:" + UUID.randomUUID()
        synchronized(draftSources) {
            retainedSources.mkdirs()
            val source = File(retainedSources, UUID.fromString(sourceId).toString())
            val create = !source.exists()
            try {
                if (create) writeAttachment(source) { part ->
                    open().use { input ->
                        part.outputStream().use { require(input.copyTo(it) == expectedBytes) { "草稿附件不完整" } }
                    }
                }
                check(draftSources.edit().putString(ref, sourceId).commit())
            } catch (error: Throwable) {
                if (create) source.delete()
                throw error
            }
        }
        return ref
    }

    internal fun original(reference: String): File = resolve(reference)

    internal fun importOriginal(input: InputStream): String {
        directory.mkdirs()
        val reference = UUID.randomUUID().toString()
        val file = resolve(reference)
        try {
            writeAttachment(file) { part -> part.outputStream().use { require(input.copyTo(it) > 0) } }
            isImage(reference)
        } catch (e: Throwable) { file.delete(); throw e }
        return reference
    }

    private fun resolve(reference: String) = File(directory, UUID.fromString(reference).toString())

    internal fun remove(reference: String) {
        synchronized(draftSources) {
            val file = resolve(reference)
            if (file.exists()) {
                if (reference in draftSources.all.values) {
                    // A draft still uses these bytes after its source record is removed.
                    retainedSources.mkdirs()
                    if (!file.renameTo(File(retainedSources, reference))) throw IOException("无法保留草稿附件")
                } else if (!file.delete()) throw IOException("无法清理附件")
            }
            imageTypes.edit().remove(reference).apply()
        }
    }
}
