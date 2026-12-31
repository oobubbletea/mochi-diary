package com.localdiary.android

import android.app.Instrumentation
import android.content.ContentValues
import android.net.Uri
import android.provider.MediaStore
import com.localdiary.android.data.loadDeviceAlbums
import java.io.File
import java.util.UUID
import kotlinx.coroutines.runBlocking

// Publish only our two generated fixtures on the disposable emulator, and remove their exact URIs.
internal fun Instrumentation.verifyMixedCatalog() = runBlocking {
    val app = targetContext.applicationContext as DiaryApplication
    check(app.packageName.endsWith(".daycheck"))
    if (android.os.Build.VERSION.SDK_INT < 29) return@runBlocking
    val album = "album-" + UUID.randomUUID()
    val movie = File(app.cacheDir,"$album.mp4")
    val resolver = app.contentResolver
    val written = mutableListOf<Uri>()
    fun add(video: Boolean):String {
        val collection = if (video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val uri = checkNotNull(resolver.insert(collection, ContentValues().apply {
            put("_display_name", if (video) "sample.mp4" else "sample.png")
            put("mime_type", if (video) "video/mp4" else "image/png")
            put("relative_path","DCIM/$album/")
            put("is_pending", 1)
        }))
        written.add(uri)
        checkNotNull(resolver.openOutputStream(uri)).use { output ->
            (if (video) movie.inputStream() else context.assets.open("sample-coffee.png")).use { it.copyTo(output) }
        }
        check(resolver.update(uri,ContentValues().apply { put("is_pending",0) },null,null)==1)
        return uri.lastPathSegment!!
    }
    try {
        renderCanvasMovie(movie,320,240,10,12) { canvas,i -> canvas.drawColor(0xff6789aa.toInt()+i) }
        val still = add(false)
        val clip = add(true)
        val mixed = loadDeviceAlbums(app,videos=true).folders.single { it.title==album }.images
        check(mixed.size==2 && mixed.zipWithNext().all { (a,b) -> a.stamp>=b.stamp })
        check(mixed.single { it.videoDuration==null }.uri.endsWith("/$still"))
        val video = mixed.single { it.videoDuration!=null }
        check(video.uri.endsWith("/$clip") && app.photos.isVideoUri(video.uri))
        check(loadDeviceAlbums(app).folders.single { it.title==album }.images.single().uri.endsWith("/$still"))
        check(loadDeviceAlbums(app,images=false,videos=true).folders.single { it.title==album }.images.single()==video)
    } finally {
        movie.delete()
        val deleted=written.map { resolver.delete(it,null,null) }
        check(deleted.all { it==1 })
    }
}
