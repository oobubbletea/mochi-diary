package com.localdiary.android.data

import android.content.ContentUris
import android.content.Context
import android.os.Build
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

internal data class AlbumImage(val uri: String, val name: String, val day: LocalDate, val stamp: Long = 0L,
    val bytes:Long=0, val videoDuration:Long?=null)
internal data class DeviceAlbum(val id: String, val title: String, val images: List<AlbumImage>)
internal data class DeviceAlbums(val recent: List<AlbumImage>, val folders: List<DeviceAlbum>)

internal suspend fun loadDeviceAlbums(context: Context, images: Boolean = true, videos: Boolean = false): DeviceAlbums = withContext(Dispatchers.IO) {
    val volumes = if (Build.VERSION.SDK_INT >= 29) MediaStore.getExternalVolumeNames(context) else setOf("external")
    data class Row(val folder: String, val title: String, val stamp: Long, val image: AlbumImage)
    val rows = mutableListOf<Row>()
    val zone = ZoneId.systemDefault()
    val columns = arrayOf("_id", "bucket_id", "bucket_display_name", "_display_name", "datetaken", "date_added", "_size")
    fun read(volume: String, video: Boolean) {
        val collection = if (video) MediaStore.Video.Media.getContentUri(volume) else MediaStore.Images.Media.getContentUri(volume)
        val projection = if (video) columns + "duration" else columns
        context.contentResolver.query(collection, projection, null, null, null)?.use { cursor ->
            while (cursor.moveToNext()) {
                val timestamp = cursor.getLong(4).takeIf { it > 0 } ?: cursor.getLong(5) * 1000
                val uri = ContentUris.withAppendedId(collection, cursor.getLong(0))
                val photo = AlbumImage(uri.toString(), cursor.getString(3).orEmpty(),
                    Instant.ofEpochMilli(timestamp).atZone(zone).toLocalDate(), timestamp,cursor.getLong(6),
                    if (video) cursor.getLong(7).coerceAtLeast(0) else null)
                rows += Row(volume + "/" + cursor.getString(1), cursor.getString(2) ?: "其他照片", timestamp, photo)
            }
        }
    }
    for (volume in volumes) {
        if (images) read(volume, false)
        if (videos) read(volume, true)
    }
    rows.sortWith(compareByDescending<Row> { it.stamp }.thenByDescending { it.image.uri })
    val albums = rows.groupBy { it.folder }.map { (id, group) ->
        DeviceAlbum(id, group.first().title, group.map { it.image })
    }
    DeviceAlbums(rows.map { it.image }, albums)
}

