package com.localdiary.android

import android.app.Instrumentation
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.text.style.ForegroundColorSpan
import android.text.style.UnderlineSpan
import com.localdiary.android.data.DiaryEntry
import com.localdiary.android.data.LocalPhotos
import com.localdiary.android.data.RecordComment
import kotlinx.coroutines.runBlocking
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import kotlin.math.abs

internal fun Instrumentation.verifyBookPages() = runBlocking {
    val app = targetContext.applicationContext as DiaryApplication
    val root = File(app.cacheDir, "book-test-" + UUID.randomUUID()).apply { check(mkdirs()) }
    val photos = LocalPhotos(object : ContextWrapper(app) {
        override fun getFilesDir() = root
        override fun getSharedPreferences(name: String, mode: Int) = app.getSharedPreferences(root.name + name, mode)
    })
    val face = app.resources.getFont(R.font.noto_serif_sc)
    val day = LocalDate.of(2026, 12, 31)
    val written = day.plusDays(1).atTime(1, 20).atZone(ZoneId.systemDefault())
    val entry = DiaryEntry("book", day.toEpochDay(), written.toInstant().toEpochMilli(), "", "", placeName = "海边车站")
    val scale = 3
    fun render(file: File, inspect: (Int, Bitmap) -> Unit) {
        val descriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        PdfRenderer(descriptor).use { pdf ->
            check(pdf.pageCount > 0)
            for (n in 0 until pdf.pageCount) pdf.openPage(n).use { page ->
                check(page.width == 420 && page.height == 595)
                val image = Bitmap.createBitmap(page.width * scale, page.height * scale, Bitmap.Config.ARGB_8888)
                try {
                    image.eraseColor(Color.WHITE)
                    page.render(image, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    inspect(n, image)
                } finally { image.recycle() }
            }
        }
    }
    fun Bitmap.sample(name: String) {
        File(app.cacheDir, "book-$name.png").outputStream().use { check(compress(Bitmap.CompressFormat.PNG, 100, it)) }
    }
    suspend fun pdf(name: String, entries: List<DiaryEntry>): File =
        File(app.cacheDir, "book-$name.pdf").also { file ->
            file.outputStream().use { writeDiaryBook(it, entries, photos, face) }
        }
    fun picture(color: Int): String {
        val bitmap = Bitmap.createBitmap(600, 245, Bitmap.Config.ARGB_8888)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val canvas = Canvas(bitmap)
        canvas.drawColor(color)
        paint.color = Color.rgb(255, 245, 212)
        canvas.drawCircle(454f, 75f, 30f, paint)
        paint.color = Color.argb(110, 40, 62, 79)
        canvas.drawOval(-100f, 156f, 380f, 360f, paint)
        canvas.drawOval(195f, 122f, 780f, 355f, paint)
        val out = ByteArrayOutputStream()
        try { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) } finally { bitmap.recycle() }
        return photos.importOriginal(out.toByteArray().inputStream())
    }
    fun nearby(actual: Int, expected: Int) = abs(Color.red(actual) - Color.red(expected)) < 12 &&
        abs(Color.green(actual) - Color.green(expected)) < 12 && abs(Color.blue(actual) - Color.blue(expected)) < 12
    try {
        val prose = "重逢\r\n\t\r\n# 手写信\r\n重逢\r\n下一行\n## 又一封\n正文"
        val parts = bookParagraphs(prose).toList()
        check(parts.map { prose.substring(it.from, it.until) } == listOf("重逢", "手写信", "重逢\r\n下一行", "又一封", "正文"))
        check(parts.map { it.heading } == listOf(false, true, false, true, false))
        val at = prose.lastIndexOf("重逢")
        val style = InkRun(at, at + 2, Underlined or (4 shl 4))
        val rich = parts[2].styled(prose, listOf(style))
        val line = rich.getSpans(0, rich.length, UnderlineSpan::class.java).single()
        check(rich.getSpanStart(line) == 0 && rich.getSpanEnd(line) == 2)
        check(rich.getSpans(0, rich.length, ForegroundColorSpan::class.java).single().foregroundColor == style.argb)

        // Each numbered message line fits one physical line. Count the dark
        // baseline bands in the rendered PDF, excluding headers and margins.
        val lines = (1..92).map { "M" + it.toString().padStart(3, '0') + "  车窗外的浪花在追着晚霞跑。" }
        val author = ChatMember("friend", "小岚")
        val talk = DiaryPhotoLayout(listOf(""), emptyList()).writeConversation(0, 0, 0, UUID.randomUUID().toString(),
            listOf(ChatLine(false, lines.joinToString("\n"), author)), "旅行小队", "回家的路上")
        val chat = pdf("chat", listOf(entry.copy(markdown = talk.body)))
        var bands = 0
        var continued = 0
        render(chat) { n, image ->
            if (n < 2) image.sample("chat-${n + 1}")
            val pixels = IntArray(image.width)
            var previous = -100
            val top = if (n == 0) 125 else 50
            for (y in top * scale until 535 * scale) {
                image.getPixels(pixels, 0, image.width, 0, y, image.width, 1)
                if ((52 * scale until 225 * scale).any { x -> Color.red(pixels[x]) < 78 }) {
                    if (y - previous > 3 * scale) bands++
                    previous = y
                }
            }
            if (n > 0) {
                val label = (16 * scale until 36 * scale).any { y ->
                    (285 * scale until 378 * scale).any { x -> Color.red(image.getPixel(x, y)) < 165 }
                }
                check(label) { "Missing speaker on continuation page ${n + 1}" }
                continued++
            }
        }
        check(continued >= 2 && bands == lines.size) { "Rendered $bands lines, expected ${lines.size}" }

        // Move a multi-line heading past the page edge. The next two lines
        // must follow it on the same page at every tested starting height.
        val heading = "沿海的小路一直通向灯塔，候车室的那封信还没有寄出，等春天回来我们再一起读。".repeat(2)
        val following = "木桥那头是一间旧书店。\n橱窗里摆着一本海鸟图鉴。"
        val evenings = (12..19).map { count ->
            val prefix = List(count) { "等车的时间适合慢慢回忆。" }.joinToString("\n") + "\n# "
            val body = prefix + heading + "\n" + following
            val hues = listOf(InkRun(prefix.length, prefix.length + heading.length, 1 shl 4),
                InkRun(body.length - following.length, body.length, 4 shl 4))
            entry.copy(id = "edge-$count", markdown = body, lettering = hues.encoded())
        }
        var pairs = 0
        render(pdf("headings", evenings)) { n, image ->
            val pixels = IntArray(image.width)
            var red = false
            var blue = false
            for (y in 50 * scale until 535 * scale step 2) {
                image.getPixels(pixels, 0, image.width, 0, y, image.width, 1)
                for (x in 42 * scale until 380 * scale step 2) {
                    if (nearby(pixels[x], 0xff975055.toInt())) red = true
                    if (nearby(pixels[x], 0xff3f6589.toInt())) blue = true
                }
            }
            check(red == blue) { "Heading split from its paragraph on page ${n + 1}" }
            if (red && pairs++ == 0) image.sample("heading")
        }
        check(pairs == evenings.size)

        val colors = listOf(0xffeda87e.toInt(), 0xff91bca0.toInt(), 0xff769ac4.toInt())
        val pictures = colors.map(::picture)
        val wave = ByteBuffer.allocate(44 + 16000).order(ByteOrder.LITTLE_ENDIAN)
        wave.put("RIFF".toByteArray()).putInt(wave.capacity() - 8).put("WAVEfmt ".toByteArray())
            .putInt(16).putShort(1).putShort(1).putInt(8000).putInt(16000).putShort(2).putShort(16)
            .put("data".toByteArray()).putInt(16000)
        val sound = photos.importOriginal(wave.array().inputStream())
        val missing = UUID.randomUUID().toString()
        val damaged = photos.importOriginal("broken image".byteInputStream())
        for (ref in listOf(damaged, missing, "invalid-ref")) {
            val placeholder = photos.bookAttachment(ref, null)
            check(placeholder.image == null && placeholder.caption == "附件暂时无法读取")
        }
        check(photos.bookAttachment(sound, null).caption?.contains("音频") == true)
        val voiced = photos.bookAttachment(pictures[1], sound)
        check(voiced.image != null && voiced.caption == "照片配音 · " + mediaTime(1000))
        checkNotNull(voiced.image).recycle()
        check(photos.bookAttachment(missing, missing).caption?.contains("照片配音暂时无法读取") == true)
        val repeated = DiaryPhotoLayout(listOf("", DiaryPhotoLayout.voiceMarker, "", ""), listOf("same", sound, "same"))
        check(repeated.bookVoice(0) == sound && repeated.bookVoice(2) == null)

        val album = DiaryPhotoLayout(listOf("三张沿途的风景。"), emptyList())
            .insertGallery(0, 0, listOf(pictures[0], pictures[1], missing, pictures[2]))
            .withVoice(pictures[1], sound)
        val gallery = album.pieces().filterIsInstance<DiaryPiece.Gallery>().single()
        check(album.bookVoice(gallery.firstRun + 1, gallery.lastRun) == sound)
        val albumPdf = pdf("album", listOf(entry.copy(title = "车窗外", markdown = album.body, photos = album.photos,
            photoOffsets = album.offsets, comments = listOf(RecordComment("reply", written.toString(), "# 这是车票上的原话")))))
        val order = mutableListOf<Int>()
        render(albumPdf) { n, image ->
            if (n < 2) image.sample("album-${n + 1}")
            for (y in 0 until image.height step scale) {
                val color = image.getPixel(image.width / 2, y)
                val position = colors.indexOfFirst { nearby(color, it) }
                if (position >= 0 && order.lastOrNull() != position) order.add(position)
            }
        }
        check(order == listOf(0, 1, 2)) { "Photo order $order" }
    } finally {
        for (name in listOf("attachment-images", "draft-attachment-sources", "diary-drafts")) {
            app.deleteSharedPreferences(root.name + name)
        }
        root.deleteRecursively()
    }
}
