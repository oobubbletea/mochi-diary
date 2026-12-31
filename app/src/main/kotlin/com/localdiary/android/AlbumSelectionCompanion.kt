package com.localdiary.android

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.os.SystemClock
import android.util.LruCache
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.localdiary.android.data.LocalPhotos
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

private val printAngles = floatArrayOf(-3f, 4f, -2f, 3f, -4f, 2f, -3f, 4f, -2f, 2f)
private const val COVERED_EYES = 6

internal class AlbumFace : MochiBrush() {
    fun draw(c:android.graphics.Canvas, x:Float, y:Float) = with(c) {
        save()
        translate(x,y)
        // Preserve the eye line relative to the stack as it covers the face.
        scale(.39f,.39f)
        translate(-222f,-224f)
        head(dx=-6f)
        restore()
    }
}

@Composable
internal fun AlbumSelectionCompanion(selected: List<String>, lastEdit: Long, photos: LocalPhotos,
                                     cache: LruCache<String, Bitmap>) {
    if (selected.isEmpty()) return
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val face = remember { AlbumFace() }
    val peek = remember { Animatable(0f) }
    val bury = remember { Animatable(0f) }
    val surpriseAt = remember { kotlin.random.Random.nextInt(8, 20) }
    LaunchedEffect(selected, lastEdit) {
        val elapsed = SystemClock.elapsedRealtime() - lastEdit
        if (bury.value > 0f) bury.animateTo(0f, tween(170))
        if (peek.value > 0f) peek.animateTo(0f, tween(180))
        if (lastEdit == 0L || selected.size < COVERED_EYES || elapsed > 1000L) return@LaunchedEffect
        delay((lastEdit + 1000L - SystemClock.elapsedRealtime()).coerceAtLeast(0L))
        if (!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return@LaunchedEffect
        if (selected.size == surpriseAt) {
            bury.animateTo(1f, tween(430))
            delay(590)
            bury.animateTo(0f, tween(480))
        }
        peek.animateTo(1f, tween(850))
        delay(1250)
        peek.animateTo(0f, tween(850))
    }
    val prints = selected.takeLast(printAngles.size).map { uri -> key(uri) { albumBitmap(uri, photos, cache) } }
    val layers by animateFloatAsState(prints.size.toFloat(), tween(220), label = "相纸叠放")
    val paint = remember { Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG) }
    Canvas(Modifier.size(width = 80.dp, height = 62.dp)) {
        drawIntoCanvas { composeCanvas ->
            face.paintStack(composeCanvas.nativeCanvas,size.width,size.height,paint,prints,layers,peek.value,bury.value)
        }
    }
}

internal fun AlbumFace.paintStack(c:android.graphics.Canvas,w:Float,h:Float,paint:Paint,
                                  prints:List<Bitmap?>,layers:Float,lean:Float,bury:Float) {
    c.save()
    c.scale(w / 132f, h / 102f)
    val dip = ((layers - 4f) / 5f).coerceIn(0f, 1f)
    val faceX = 54f + 15f * lean
    val faceY = 40f + 15f * dip * dip * (3f - 2f * dip) - 3f * lean
    c.save()
    if (bury > 0f) c.clipRect(0f, 0f, 132f, 92f - 14f * bury)
    c.rotate(14f * lean, 72f, 83f)
    draw(c, faceX, faceY + 64f * bury)
    c.restore()

    c.save()
    c.rotate(-6f * lean, 54f, 85f)
    prints.forEachIndexed { index, image ->
        val y = 76f - 5.35f * minOf(index.toFloat(), (layers - 1f).coerceAtLeast(0f))
        val x = 54f + (index % 3 - 1) * .9f
        c.save()
        c.translate(x, y)
        c.rotate(printAngles[index])
        paint.color = 0xffcac8c3.toInt()
        c.drawRoundRect(-40f, -12.5f, 40f, 12.5f, 3f, 3f, paint)
        paint.color = 0xfffffaf6.toInt()
        c.drawRoundRect(-39f, -11.5f, 39f, 11.5f, 2f, 2f, paint)
        if (image != null) {
            val width = minOf(image.width, (image.height * 74f / 17f).roundToInt()).coerceAtLeast(1)
            val height = minOf(image.height, (width * 17f / 74f).roundToInt()).coerceAtLeast(1)
            val left = (image.width - width) / 2
            val top = (image.height - height) / 2
            paint.color = android.graphics.Color.WHITE
            c.drawBitmap(image, Rect(left, top, left + width, top + height), RectF(-37f, -10.5f, 37f, 6.5f), paint)
        }
        c.restore()
    }
    c.restore()
    paint.color = 0xffaaa8a5.toInt()
    fun paw(x: Float, y: Float, tilt: Float) {
        c.save()
        c.rotate(tilt, x, y)
        c.drawOval(x - 7.5f, y - 4.5f, x + 7.5f, y + 4.5f, paint)
        c.restore()
    }
    paw(24f, 85f, 21f)
    paw(84f, 88f, -22f)
    c.restore()
}
