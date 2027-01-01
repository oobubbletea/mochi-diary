package com.localdiary.android

import android.Manifest
import android.content.ContentValues
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.*
import java.io.File
import java.util.UUID

@Composable
internal fun rememberAlbumPermission(): (() -> Unit) -> Unit {
    val context = LocalContext.current
    var pending by remember { mutableStateOf<(() -> Unit)?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        val action = pending
        pending = null
        if (allowed) action?.invoke()
        else Toast.makeText(context, "未获得相册写入权限", Toast.LENGTH_SHORT).show()
    }
    return { action ->
        val permission = Manifest.permission.WRITE_EXTERNAL_STORAGE
        if (Build.VERSION.SDK_INT >= 29 || context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED) {
            action()
        } else if (pending == null) {
            pending = action
            launcher.launch(permission)
        }
    }
}

// Only accept the composed image. Never copy source photos or their metadata.
@Suppress("DEPRECATION")
internal suspend fun DiaryApplication.saveInAlbum(
    checkCurrent: suspend () -> Unit,
    render: suspend (suspend (Bitmap) -> Unit) -> Unit
): List<Uri> = withContext(Dispatchers.IO) {
    val resolver = contentResolver
    val saved = mutableListOf<Uri>()
    val batch = UUID.randomUUID().toString().take(12)
    val modern = Build.VERSION.SDK_INT >= 29
    val directory = Environment.DIRECTORY_PICTURES + "/Mochi"
    try {
        render { bitmap ->
            currentCoroutineContext().ensureActive()
            val name = "Mochi-$batch-" + (saved.size + 1).toString().padStart(3,'0') + ".png"
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, name)
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                if (modern) {
                    put(MediaStore.Images.Media.RELATIVE_PATH, directory)
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                } else {
                    val folder = File(Environment.getExternalStorageDirectory(), directory)
                    check(folder.isDirectory || folder.mkdirs())
                    put(MediaStore.Images.Media.DATA, File(folder, name).absolutePath)
                }
            }
            val uri = checkNotNull(resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values))
            saved += uri
            checkNotNull(resolver.openOutputStream(uri)).use {
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
        }
        check(saved.isNotEmpty())
        withContext(Dispatchers.Main.immediate) { checkCurrent() }
        if (modern) {
            val publish = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
            for (uri in saved) {
                ensureActive()
                check(resolver.update(uri, publish, null, null) == 1)
            }
        }
        saved
    } catch (error: Throwable) {
        saved.forEach { uri -> runCatching { resolver.delete(uri, null, null) } }
        throw error
    }
}
