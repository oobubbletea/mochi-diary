package com.localdiary.android

import android.graphics.Bitmap
import android.content.res.AssetManager
import android.graphics.Color
import android.graphics.Canvas
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Rect
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.max
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.coroutines.suspendCoroutine

private const val minOcrSide = 32
private val lightTextToDark = ColorMatrixColorFilter(floatArrayOf(
    -1f,0f,0f,0f,255f, 0f,-1f,0f,0f,255f, 0f,0f,-1f,0f,255f, 0f,0f,0f,1f,0f,
))

internal fun isComposerText(rect: Rect, height: Int, text: String) = rect.top > height * .90f &&
    text.filterNot(Char::isWhitespace) in setOf("可按住转文字", "按住说话", "松开发送")

internal suspend fun recognizeChatScreenshot(bitmap: Bitmap, assets: AssetManager): List<ChatLine> =
    readChatScreen(bitmap,assets).map{it.line}

internal data class LocatedChat(val line:ChatLine,val box:Rect,val nick:String?=null,val avatar:Rect?=null)

internal suspend fun readChatScreen(bitmap: Bitmap, assets: AssetManager): List<LocatedChat> = withContext(Dispatchers.Default) {
    if (minOf(bitmap.width, bitmap.height) < minOcrSide) return@withContext emptyList()
    val bubbles = screenshotBubbles(bitmap)
    val local = try {
        paddleChatLines(assets, bitmap, bubbles)
    } catch (_: ai.onnxruntime.OrtException) {
        emptyList()
    } catch (_: UnsatisfiedLinkError) {
        emptyList()
    }
    if (local.isNotEmpty()) {
        if (BuildConfig.DEBUG) android.util.Log.d("ChatOCR", "Paddle small: ${local.size} messages")
        return@withContext local
    }
    val recognizer = TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
    try {
        suspend fun read(image: Bitmap) = suspendCoroutine<com.google.mlkit.vision.text.Text> { continuation ->
            recognizer.process(InputImage.fromBitmap(image,0))
                .addOnSuccessListener { continuation.resume(it) }
                .addOnFailureListener { continuation.resumeWithException(it) }
        }
        suspend fun withNicknames(located:List<LocatedChat>)=located.map { row ->
            val area=if(row.line.mine)null else nicknameArea(bitmap,row.box,row.avatar)
            if(area==null)row else {
                val patch=nicknamePatch(bitmap,area)
                try { row.copy(nick=cleanNickname(read(patch).text)) }
                catch (_:com.google.mlkit.common.MlKitException){row}
                finally { patch.recycle() }
            }
        }
        val messages = mutableListOf<LocatedChat>()
        for (bubble in bubbles) {
            val rect = bubble.rect
            val paint = Paint().apply {
                if (Color.luminance(bubble.color) < 0.25f) colorFilter = lightTextToDark
            }
            val rows = bubble.rows(bitmap)
            if (rows.size > 1 && rows.any { it.width() > 9 * it.height() }) {
                val parts = mutableListOf<String>()
                val segments = rows.flatMap { bubble.segments(bitmap, it) }
                for (segment in segments) {
                    currentCoroutineContext().ensureActive()
                    val pad = max(16, segment.height() / 2)
                    val crop = Bitmap.createBitmap(segment.width() + pad * 2, segment.height() + pad * 2, Bitmap.Config.ARGB_8888)
                    val canvas = Canvas(crop)
                    canvas.drawColor(if (paint.colorFilter == null) bubble.color else bubble.color xor 0x00ffffff)
                    canvas.drawBitmap(bitmap, segment, Rect(pad,pad,pad+segment.width(),pad+segment.height()), paint)
                    val part = try { read(crop).text.trim() } finally { crop.recycle() }
                    if (part.isEmpty()) break
                    parts += part
                }
                if (parts.isNotEmpty() && parts.size == segments.size) {
                    messages += LocatedChat(ChatLine(bubble.mine, joinRows(parts)),rect,avatar=bubble.avatar)
                    continue
                }
            }
            // Give the model neighboring characters and lines for context,
            // especially for white text on the dark theme.
            if (rect.width() >= minOcrSide && rect.height() >= minOcrSide) {
                val crop = Bitmap.createBitmap(rect.width(), rect.height(), Bitmap.Config.ARGB_8888)
                Canvas(crop).drawBitmap(bitmap, rect, Rect(0,0,crop.width,crop.height), paint)
                val text = try { read(crop).text } finally { crop.recycle() }
                val lines = text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
                if (lines.isNotEmpty()) {
                    val message = joinRows(lines)
                    if (!isComposerText(rect, bitmap.height, message)) messages += LocatedChat(ChatLine(bubble.mine, message),rect,avatar=bubble.avatar)
                    continue
                }
            }
            val parts = mutableListOf<String>()
            for (row in rows) {
                currentCoroutineContext().ensureActive()
                val inset = max(8,row.height()/2)
                val width = max(minOcrSide, row.width() + 2 * inset)
                val height = max(minOcrSide, row.height() + 2 * inset)
                val left = (width - row.width()) / 2
                val top = (height - row.height()) / 2
                val crop = Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888)
                val canvas = Canvas(crop)
                canvas.drawColor(bubble.color)
                canvas.drawBitmap(bitmap,row,Rect(left,top,left+row.width(),top+row.height()),Paint())
                try {
                    val text = read(crop).text.trim().replace('\n',' ')
                    if (text.isNotBlank()) parts.add(text)
                } finally { crop.recycle() }
            }
            if (parts.isNotEmpty()) messages += LocatedChat(ChatLine(bubble.mine,joinRows(parts)),rect,avatar=bubble.avatar)
        }
        if (messages.isNotEmpty()) return@withContext withNicknames(messages)
        val result = read(bitmap)
        val lines = result.textBlocks.flatMap { block -> block.lines.mapNotNull { line ->
            line.boundingBox?.let { it to line.text.trim() }
        } }
        withNicknames(groupChatLines(bitmap,lines))
    } finally { recognizer.close() }
}

internal fun joinRows(parts: List<String>) = buildString {
    for (part in parts) {
        if (isNotEmpty() && last().isLetterOrDigit() && last().code < 128 &&
            part.first().isLetterOrDigit() && part.first().code < 128) append(' ')
        append(part)
    }
}

private fun similar(a: Int,b: Int) = maxOf(abs(Color.red(a)-Color.red(b)),
    abs(Color.green(a)-Color.green(b)),abs(Color.blue(a)-Color.blue(b))) <= 9

private data class BubbleLine(val text: String, val box: Rect, val bubble: Rect, val mine: Boolean)

// Trace the background in the padding beside the glyphs. Distinct bubbles are
// separated by a band of page background even for consecutive turns by one person.
internal fun groupChatLines(image: Bitmap, lines: List<Pair<Rect,String>>): List<LocatedChat> {
    val width = image.width
    val height = image.height
    fun detect(box: Rect,text: String): BubbleLine? {
        if (text.isBlank() || box.width() < 2 || box.height() < 2 ||
            box.left <= 0 || box.right >= width-1 || box.top < 0 || box.bottom > height) return null
        val y = box.centerY()
        val padding = max(2,box.height()/6)
        val x1 = (box.left-padding).coerceAtLeast(0)
        val x2 = (box.right+padding).coerceAtMost(width-1)
        val color = image.getPixel(x1,y)
        if (!similar(color,image.getPixel(x2,y))) return null
        var left = x1
        var right = x2
        while (left > 0 && similar(color,image.getPixel(left-1,y))) left--
        while (right < width-1 && similar(color,image.getPixel(right+1,y))) right++
        if (left < width*.025 || right > width*.975 || right-left > width*.89) return null
        val leftGap = left
        val rightGap = width-right
        if (abs(leftGap-rightGap) < width*.035) return null
        var top = y
        var bottom = y
        while (top > 0 && similar(color,image.getPixel(x1,top-1))) top--
        while (bottom < height-1 && similar(color,image.getPixel(x1,bottom+1))) bottom++
        val bubble = Rect(left,top,right+1,bottom+1)
        if (bubble.height() < box.height()*.8 || bubble.height()>height*.85) return null
        return BubbleLine(text,box,bubble,rightGap < leftGap)
    }
    val detected = lines.mapNotNull { (box,text) -> detect(box,text) }
        .sortedWith(compareBy({it.box.top},{it.box.left}))
    val groups = mutableListOf<MutableList<BubbleLine>>()
    for (line in detected) {
        val last = groups.lastOrNull()?.last()
        val sameBubble = last != null && last.mine == line.mine &&
            abs(last.bubble.left-line.bubble.left) < width*.025 &&
            abs(last.bubble.right-line.bubble.right) < width*.025 &&
            last.bubble.bottom >= line.box.centerY() && line.bubble.top <= last.box.centerY()
        if (sameBubble) groups.last().add(line) else groups.add(mutableListOf(line))
    }
    return groups.map { group ->
        LocatedChat(ChatLine(group.first().mine,joinRows(group.map { it.text })),group.first().bubble)
    }
}
