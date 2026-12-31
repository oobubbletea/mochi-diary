package com.localdiary.android

import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.SpannableString
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.text.style.ForegroundColorSpan
import android.text.style.LeadingMarginSpan
import com.localdiary.android.data.DiaryEntry
import com.localdiary.android.data.LocalPhotos
import java.io.OutputStream
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.coroutines.CoroutineContext
import kotlin.math.min

private const val Width = 420
private const val Height = 595
private const val Measure = 324
private const val Bottom = 535f
private const val ContinuationTop = 55f
private val ink = Color.rgb(49,43,38)
private val umber = Color.rgb(139,77,51)
private val muted = Color.rgb(102,92,81)
private val paper = Color.rgb(254,252,248)

private data class BookText(val layout: StaticLayout, val gap: Float, val quote: Boolean, val speaker: String?) {
    val firstLines get() = layout.getLineBottom(if (layout.lineCount == 3) 2 else min(1, layout.lineCount - 1)).toFloat()
    val height get() = layout.height + gap
}

private class BookPage(private val doc: PdfDocument, private val face: Typeface, private val day: LocalDate,
                       private val previousPages: Int, private val context: CoroutineContext) {
    private var page: PdfDocument.Page? = null
    private val pending = ArrayDeque<BookText>()
    var number = previousPages
        private set
    private var y = 0f
    private val left get() = if (number % 2 == 1) 53f else 43f
    private val canvas get() = requireNotNull(page).canvas
    private fun paint(size: Float, color: Int) = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        typeface = if (android.os.Build.VERSION.SDK_INT >= 28) Typeface.create(face, if (size >= 15f) 570 else 420, false) else face
        textSize = size
        this.color = color
    }

    fun start(speaker: String? = null) {
        context.ensureActive()
        finish()
        number++
        page = doc.startPage(PdfDocument.PageInfo.Builder(Width,Height,number).create())
        canvas.drawColor(paper)
        val footer = paint(8.5f,muted)
        val folio = number.toString().padStart(2,'0')
        val odd = number % 2 == 1
        val edge = if (odd) left + Measure else left
        val textAt = if (odd) edge - footer.measureText(folio) else edge
        canvas.drawText(folio,textAt,565f,footer)
        val ruleX = if (odd) textAt - 21 else textAt + footer.measureText(folio) + 7
        canvas.drawRect(ruleX,561.8f,ruleX+14,562.4f,paint(1f,umber))
        if (number == previousPages + 1) {
            val date = day.format(DateTimeFormatter.ofPattern("EEEE",Locale.CHINA))
            canvas.drawRect(left,53f,left+20f,54.2f,paint(1f,umber))
            canvas.drawText(date,left+28f,56.5f,paint(8.6f,umber))
            y = 74f
        } else {
            val header = paint(8f,muted)
            val running = day.format(DateTimeFormatter.ofPattern("yyyy 年 M 月 d 日", Locale.CHINA))
            canvas.drawText(running,left,31f,header)
            if (speaker != null) {
                val suffix = " · 续"
                val space = Measure - header.measureText(running + suffix) - 15f
                val name = TextUtils.ellipsize(speaker, header, space, TextUtils.TruncateAt.END).toString() + suffix
                canvas.drawText(name, left + Measure - header.measureText(name), 31f, header)
            }
            canvas.drawRect(left,38f,left+Measure,38.45f,paint(1f,Color.rgb(206,197,185)))
            y = ContinuationTop
        }
    }

    fun finish() { page?.let(doc::finishPage); page = null }

    private fun measure(text: CharSequence, size: Float, color: Int, spacing: Float, gap: Float,
                        indented: Boolean = false, quote: Boolean = false, speaker: String? = null,
                        centered: Boolean = false): BookText {
        context.ensureActive()
        val content = SpannableString(text)
        if (indented) content.setSpan(LeadingMarginSpan.Standard((2*size).toInt(),0),0,content.length,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        val inset = if (quote) 10 else 0
        val builder = StaticLayout.Builder.obtain(content,0,content.length,paint(size,color),Measure-inset)
            .setAlignment(if (centered) Layout.Alignment.ALIGN_CENTER else Layout.Alignment.ALIGN_NORMAL)
            .setIncludePad(false).setBreakStrategy(android.graphics.text.LineBreaker.BREAK_STRATEGY_HIGH_QUALITY).setLineSpacing(spacing,1f)
        if (android.os.Build.VERSION.SDK_INT >= 28) builder.setUseLineSpacingFromFallbacks(true)
        return BookText(builder.build(), gap, quote, speaker)
    }

    // Measure the following block before committing a heading, quote label or
    // comment timestamp. Don't leave the label alone at the foot of the page.
    private fun keep(text: BookText) {
        if (pending.isNotEmpty() && pending.sumOf { it.height.toDouble() } + text.height > Bottom - ContinuationTop) {
            flush(text.firstLines)
        }
        pending.addLast(text)
    }

    fun flush(following: Float = 0f) {
        if (pending.isEmpty()) return
        val height = pending.sumOf { it.height.toDouble() }.toFloat() + following
        if (height <= Bottom - ContinuationTop && y + height > Bottom) start()
        while (pending.isNotEmpty()) {
            val text = pending.removeFirst()
            draw(text, pending.firstOrNull()?.firstLines ?: following)
        }
    }

    private fun write(text: BookText) {
        flush(text.firstLines)
        draw(text)
    }

    private fun draw(text: BookText, following: Float = 0f) {
        val layout = text.layout
        val inset = if (text.quote) 10 else 0
        var first = 0
        while (first < layout.lineCount) {
            context.ensureActive()
            val top = layout.getLineTop(first)
            val needed = if (layout.lineCount-first == 3) first+2 else min(first+1,layout.lineCount-1)
            if (y + layout.getLineBottom(needed)-top > Bottom) start()
            var end = first+1
            while (end < layout.lineCount && y+layout.getLineBottom(end)-top <= Bottom) end++
            if (end == layout.lineCount && following > 0f) {
                val remaining = text.height - top + following
                if (y + remaining > Bottom) {
                    if (remaining <= Bottom - ContinuationTop) {
                        start()
                        continue
                    }
                    if (end - first > 2) end -= 2
                }
            }
            if (layout.lineCount-end==1 && end-first>=3) end--
            val h = layout.getLineBottom(end-1)-top
            canvas.save()
            canvas.clipRect(left,y,left+Measure,y+h)
            if (text.quote) canvas.drawRect(left,y,left+1f,y+h,paint(1f,Color.rgb(207,187,168)))
            canvas.translate(left+inset,y-top)
            layout.draw(canvas)
            canvas.restore()
            y += h
            first=end
            if (first < layout.lineCount) start(text.speaker)
        }
        y += text.gap
    }

    fun heading(moods: List<String>, place: String?, time: String, weather: String?) {
        write(measure(day.format(DateTimeFormatter.ofPattern("yyyy 年 M 月 d 日", Locale.CHINA)),25.5f,ink,3f,7f))
        val details = (listOfNotNull(time, place?.takeIf(String::isNotBlank), DiaryWeather.label(weather).ifBlank { null }) + resolveDiaryMoods(moods).map { it.label }).joinToString("   /   ")
        write(measure(details,9f,muted,2f,4f))
        y += 12f
    }

    fun quote(moment: DiaryPiece.Moment) {
        val label = listOfNotNull(moment.clock, moment.label, thoughtMood(moment.mood)?.label).joinToString(" · ")
        keep(measure(label,8.5f,umber,2f,4f,quote = true))
        if (moment.text.isNotEmpty()) write(measure(moment.text,10.6f,muted,3f,6f,quote = true))
    }

    fun title(text: CharSequence) = keep(measure(text,15f,ink,2f,8f))

    fun prose(body: String, styles: List<InkRun> = emptyList()) {
        for (paragraph in bookParagraphs(body)) {
            val rich = paragraph.styled(body, styles)
            if (paragraph.heading) title(rich)
            else write(measure(rich,11.3f,ink,3.5f,7.5f,
                indented = rich.first().let { it.code in 0x3400..0x9fff || it in "“「《" }))
        }
    }

    fun conversation(chat: DiaryPiece.Conversation) {
        val label = listOf(chat.partnerName, chat.scene).filter { it.isNotBlank() }.joinToString(" · ")
        if (label.isNotEmpty()) keep(measure(label, 9.5f, umber, 2f, 5f, quote = true))
        for (message in chat.messages) {
            context.ensureActive()
            val speaker = message.speaker
            val line = SpannableString(speaker + "：" + message.text)
            line.setSpan(ForegroundColorSpan(umber), 0, speaker.length + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            val continuedBy = if (!message.mine && message.author == null) chat.partnerName.ifBlank { speaker } else speaker
            write(measure(line, 10.6f, ink, 3f, 6f, quote = true, speaker = continuedBy))
        }
    }

    fun comment(stamp: String, body: String) {
        keep(measure("评论 · $stamp", 8.5f, umber, 2f, 4f))
        if (body.isNotEmpty()) write(measure(body, 10.6f, muted, 3f, 7.5f))
    }

    fun attachment(item: BookAttachment, opening: Boolean, pasted: Boolean) {
        val caption = item.caption?.let { measure(it, 9.5f, muted, 2f, 12f, centered = true) }
        val bitmap = item.image
        if (bitmap == null) {
            if (caption != null) write(caption)
            return
        }
        val width = bitmap.width.toFloat()
        val height = bitmap.height.toFloat()
        val maxHeight = if (opening) (if (height > width) 238f else 220f) else 365f
        val inset = if (pasted) 6f else 0f
        var scale = min((Measure - 2*inset)/width,maxHeight/height)
        val reserve = 2*inset + if (caption == null) 12f else 6f + caption.firstLines
        val minimum = min(height*scale, maxOf(120f, .72f*height*scale))
        flush(minimum + reserve)
        val available = Bottom-y-reserve
        if (height*scale > available) {
            if (available >= minimum) scale = available/height else start()
        }
        val w=width*scale
        val h=height*scale
        val x=left+(Measure-w)/2
        if (pasted) {
            canvas.drawRect(x-inset,y+1f,x+w+inset,y+h+2*inset+1f,paint(1f,Color.rgb(224,216,203)))
            canvas.drawRect(x-inset,y,x+w+inset,y+h+2*inset,paint(1f,Color.WHITE))
        }
        canvas.drawBitmap(bitmap,null,RectF(x,y+inset,x+w,y+inset+h),Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        if (pasted) {
            val mid=x+w/2
            canvas.save()
            canvas.rotate(-4f,mid,y+1f)
            canvas.drawRect(mid-17f,y-2f,mid+17f,y+5f,paint(1f,Color.argb(225,230,213,178)))
            canvas.restore()
        }
        y += h + 2*inset
        if (caption == null) y += 16f else {
            y += 5f
            write(caption)
        }
    }
}

internal suspend fun writeDiaryBook(out: OutputStream, entries: List<DiaryEntry>, photos: LocalPhotos, face: Typeface) {
    require(entries.isNotEmpty()) { "这一年没有日记" }
    val zone = java.time.ZoneId.systemDefault()
    val timeFormat = DateTimeFormatter.ofPattern("HH:mm")
    val commentFormat = DateTimeFormatter.ofPattern("yyyy年M月d日 HH:mm")
    val context = currentCoroutineContext()
    val document = PdfDocument()
    try {
        var pages = 0
        for (entry in entries) {
            context.ensureActive()
            val day = LocalDate.ofEpochDay(entry.epochDay)
            val book = BookPage(document, face, day, pages, context)
            suspend fun photo(ref: String, opening: Boolean, pasted: Boolean = false, voice: String? = null) {
                val item = photos.bookAttachment(ref, voice)
                try {
                    context.ensureActive()
                    book.attachment(item, opening, pasted)
                } finally { item.image?.recycle() }
            }
            try {
                book.start()
                val written = java.time.Instant.ofEpochMilli(entry.createdAt).atZone(zone)
                val clock = (if (written.toLocalDate() == day.plusDays(1)) "次日 " else "") + written.format(timeFormat)
                book.heading(entry.moods, entry.placeName, clock, entry.weather)
                if (entry.title.isNotBlank()) {
                    val firstLine = entry.markdown.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty().trim()
                    if (firstLine.removePrefix("# ") != entry.title.trim()) book.title(entry.title)
                }
                val styles=entry.lettering.inkRuns()
                if (entry.photoOffsets.isEmpty() && entry.photos.isNotEmpty() && !entry.markdown.contains("<!-- diary-")) {
                    entry.photos.firstOrNull()?.let { photo(it, true) }
                    book.prose(entry.markdown,styles)
                    for (ref in entry.photos.drop(1)) photo(ref, false)
                } else {
                    val layout = DiaryPhotoLayout.from(entry.markdown, entry.photos, entry.photoOffsets)
                    val pieces=layout.pieces()
                    val starts=pieces.proseStarts()
                    for (piece in pieces) when (piece) {
                        is DiaryPiece.Prose -> {
                            val base=starts.getValue(piece)
                            book.prose(layout.runs[piece.run].substring(piece.start,piece.end),styles.clipInk(base,base+piece.end-piece.start))
                        }
                        is DiaryPiece.Photo -> photo(layout.photos[piece.index], piece.index == 0 && layout.runs[0].isBlank(),
                            pasted = true, voice = layout.bookVoice(piece.index))
                        is DiaryPiece.Gallery -> {
                            var index = piece.firstRun
                            while (index < piece.lastRun) {
                                val voice = layout.bookVoice(index, piece.lastRun)
                                photo(layout.photos[index], false, pasted = true, voice = voice)
                                index += if (voice == null) 1 else 2
                            }
                        }
                        is DiaryPiece.Conversation -> book.conversation(piece)
                        is DiaryPiece.Moment -> {
                            book.quote(piece)
                            for (ref in piece.refs) photo(ref,false)
                        }
                    }
                }
                for (comment in entry.comments) {
                    book.comment(comment.time().format(commentFormat), comment.text)
                }
                book.flush()
                pages = book.number
            } finally { book.finish() }
        }
        context.ensureActive()
        document.writeTo(out)
    } finally { document.close() }
}
