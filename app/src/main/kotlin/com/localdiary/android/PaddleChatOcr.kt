package com.localdiary.android

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.json.JSONArray
import java.nio.FloatBuffer
import kotlin.math.abs
import kotlin.math.ceil

// PP-OCRv6_small_rec expects a 48-pixel-high BGR line, normalized to [-1,1].
private const val lineHeight = 48

internal suspend fun paddleChatLines(assets: AssetManager, image: Bitmap, bubbles: List<ScreenshotBubble>): List<LocatedChat> {
    if (bubbles.isEmpty()) return emptyList()
    val alphabet = assets.open("ocr/ppocrv6_small_chars.json").bufferedReader().use {
        val chars = JSONArray(it.readText())
        List(chars.length()) { index -> chars.getString(index) }
    }
    val env = OrtEnvironment.getEnvironment()
    val session = OrtSession.SessionOptions().use { options ->
        options.setIntraOpNumThreads(2)
        options.setInterOpNumThreads(1)
        assets.open("ocr/ppocrv6_small_rec.onnx").use { env.createSession(it.readBytes(), options) }
    }
    return session.use {
        val lines = mutableListOf<LocatedChat>()
        for (bubble in bubbles) {
            val parts = mutableListOf<String>()
            for (row in bubble.rows(image)) {
                currentCoroutineContext().ensureActive()
                val text = readPaddleRow(image, row, bubble.color, env, session, alphabet)
                if (text.isNotBlank()) parts += text
            }
            val message = joinRows(parts)
            if (message.isNotBlank() && !isComposerText(bubble.rect, image.height, message)) {
                val nick=if(bubble.mine)null else nicknameArea(image,bubble.rect,bubble.avatar)?.let { area ->
                    currentCoroutineContext().ensureActive()
                    val patch=nicknamePatch(image,area)
                    try {
                        cleanNickname(readPaddleRow(patch,Rect(0,0,patch.width,patch.height),Color.WHITE,env,session,alphabet))
                    }catch(_:ai.onnxruntime.OrtException){null}
                    finally{patch.recycle()}
                }
                lines += LocatedChat(ChatLine(bubble.mine,message),bubble.rect,nick,bubble.avatar)
            }
        }
        lines
    }
}

private fun readPaddleRow(image: Bitmap, row: Rect, background: Int, env: OrtEnvironment,
                          session: OrtSession, alphabet: List<String>): String {
    val pixels = IntArray(row.width() * row.height())
    image.getPixels(pixels, 0, row.width(), row.left, row.top, row.width(), row.height())
    var left = row.width()
    var right = -1
    for (i in pixels.indices) {
        val p = pixels[i]
        if (maxOf(abs(Color.red(p) - Color.red(background)), abs(Color.green(p) - Color.green(background)),
                abs(Color.blue(p) - Color.blue(background))) > 65) {
            val x = i % row.width()
            left = minOf(left, x)
            right = maxOf(right, x)
        }
    }
    if (right < left) return ""
    val glyphs = Rect(row.left + left, row.top, row.left + right + 1, row.bottom)
    val pad = maxOf(4, glyphs.height() / 6)
    val scale = lineHeight.toFloat() / (glyphs.height() + 2 * pad)
    val width = ceil((glyphs.width() + 2 * pad) * scale).toInt().coerceIn(1, 3200)
    val sx = width.toFloat() / (glyphs.width() + 2 * pad)
    val resized = Bitmap.createBitmap(width, lineHeight, Bitmap.Config.ARGB_8888)
    val rgb = IntArray(width * lineHeight)
    try {
        val canvas = Canvas(resized)
        canvas.drawColor(background)
        canvas.drawBitmap(image, glyphs, RectF(pad*sx, pad*scale, width-pad*sx, lineHeight-pad*scale),
            Paint(Paint.FILTER_BITMAP_FLAG))
        resized.getPixels(rgb, 0, width, 0, 0, width, lineHeight)
    } finally { resized.recycle() }
    val stride = maxOf(320, width)
    val plane = stride * lineHeight
    val data = FloatArray(3 * plane)
    for (i in rgb.indices) {
        val at = (i / width) * stride + i % width
        val p = rgb[i]
        data[at] = Color.blue(p) / 127.5f - 1
        data[at + plane] = Color.green(p) / 127.5f - 1
        data[at + 2 * plane] = Color.red(p) / 127.5f - 1
    }
    OnnxTensor.createTensor(env, FloatBuffer.wrap(data), longArrayOf(1,3,lineHeight.toLong(),stride.toLong())).use { input ->
        session.run(mapOf("x" to input)).use { result ->
            val tensor = result[0] as OnnxTensor
            check(tensor.info.shape.last() == alphabet.size.toLong())
            val scores = tensor.floatBuffer
            val step = FloatArray(alphabet.size)
            var previous = -1
            return buildString {
                while (scores.hasRemaining()) {
                    scores.get(step)
                    var best = 0
                    for (index in 1 until step.size) if (step[index] > step[best]) best = index
                    if (best != 0 && best != previous) append(alphabet[best])
                    previous = best
                }
            }.trim()
        }
    }
}
