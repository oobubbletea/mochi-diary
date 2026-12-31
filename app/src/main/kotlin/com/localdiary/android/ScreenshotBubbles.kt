package com.localdiary.android

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

internal data class ScreenshotBubble(val rect: Rect, val color: Int, val mine: Boolean, val avatar: Rect? = null,
                                    val avatarSize: Int? = avatar?.width()) {
    fun rows(image: Bitmap): List<Rect> {
        // Stay inside the rounded corners, then project the glyphs onto the Y axis.
        val scaleWidth = avatarSize?.times(10) ?: image.width
        val inset = minOf(max(3,scaleWidth/85),rect.width()/6,rect.height()/5)
        val left = rect.left+inset
        val width = rect.width()-inset*2
        val row = IntArray(width)
        val bands = mutableListOf<Rect>()
        val gap = max(3,scaleWidth/150)
        var lastInk = -100
        for (y in rect.top+inset until rect.bottom-inset) {
            image.getPixels(row,0,width,left,y,width,1)
            val ink = row.count { contrast(it,color) > 68 }
            if (ink < max(2,width/130)) continue
            if (bands.isEmpty() || y-lastInk>gap) bands += Rect(left,y,left+width,y+1)
            else bands.last().bottom=y+1
            lastInk=y
        }
        return bands.filter { it.height() >= max(3,scaleWidth/240) }
    }

    // OCR resizes long lines internally. Cut at blank columns so fine strokes
    // retain their resolution, without slicing a glyph in two.
    fun segments(image: Bitmap, row: Rect): List<Rect> {
        val width = row.width()
        val height = row.height()
        val pixels = IntArray(width * height)
        image.getPixels(pixels, 0, width, row.left, row.top, width, height)
        val ink = BooleanArray(width) { x ->
            (0 until height).any { y -> contrast(pixels[y * width + x], color) > 68 }
        }
        var start = ink.indexOfFirst { it }
        if (start < 0) return emptyList()
        val end = ink.indexOfLast { it } + 1
        val result = mutableListOf<Rect>()
        while (end - start > height * 9) {
            val target = start + height * 7
            val cut = (target - height .. target + height)
                .filter { !ink[it] && !ink[it - 1] }
                .minByOrNull { abs(it - target) } ?: break
            result += Rect(row.left + start, row.top, row.left + cut, row.bottom)
            start = cut
        }
        result += Rect(row.left + start, row.top, row.left + end, row.bottom)
        return result
    }
}

internal fun contrast(a: Int,b: Int) = maxOf(abs(Color.red(a)-Color.red(b)),abs(Color.green(a)-Color.green(b)),abs(Color.blue(a)-Color.blue(b)))

internal fun screenshotBubbles(source: Bitmap): List<ScreenshotBubble> {
    val wide = source.width * 4 >= source.height * 3
    if (wide) {
        val desktop = bubbleComponents(source, true)
        if (desktop.isNotEmpty()) return desktop
    }
    val phone = bubbleComponents(source, false)
    if (!wide && phone.none { it.avatar != null }) {
        val cropped = bubbleComponents(source, true)
        if (cropped.isNotEmpty()) return cropped
    }
    return phone
}

// Flood-fill at small scale so glyph holes and rounded corners are inexpensive.
// Header bars, timestamps and avatars do not have the margins of chat bubbles.
private fun bubbleComponents(source: Bitmap, desktop: Boolean): List<ScreenshotBubble> {
    val w = minOf(source.width, if (desktop) 1200 else 360)
    val scale = source.width.toFloat()/w
    val h = max(1,(source.height/scale).roundToInt())
    val small = Bitmap.createScaledBitmap(source,w,h,false)
    val pixels = IntArray(w*h)
    small.getPixels(pixels,0,w,0,0,w,h)
    if (small !== source) small.recycle()
    val visited = BooleanArray(pixels.size)
    val queue = IntArray(pixels.size)
    val result = mutableListOf<ScreenshotBubble>()
    val unanchored = mutableListOf<ScreenshotBubble>()
    // A JPEG often loses chroma around the text and the edge of a green bubble.
    // A larger tolerance on white would merge the message into the chat background.
    fun outgoing(c: Int) = Color.green(c)>Color.red(c)+15 && Color.green(c)>Color.blue(c)+18
    for (seed in pixels.indices) {
        if (visited[seed]) continue
        val color = pixels[seed]
        val neutral = maxOf(Color.red(color),Color.green(color),Color.blue(color)) -
            minOf(Color.red(color),Color.green(color),Color.blue(color)) < 22
        val green = outgoing(color)
        if (!neutral && !green) continue
        var head=0
        var count=1
        queue[0]=seed
        visited[seed]=true
        var minX=w; var maxX=0; var minY=h; var maxY=0
        fun visit(i: Int) {
            if (visited[i]) return
            val delta = contrast(pixels[i], color)
            if (delta <= (if (desktop) 5 else 8) || (green && delta <= 56 && outgoing(pixels[i]))) {
                visited[i]=true
                queue[count++]=i
            }
        }
        while (head<count) {
            val i=queue[head++]
            val x=i%w; val y=i/w
            minX=minOf(minX,x); maxX=maxOf(maxX,x); minY=minOf(minY,y); maxY=maxOf(maxY,y)
            if (x>0) visit(i-1)
            if (x+1<w) visit(i+1)
            if (y>0) visit(i-w)
            if (y+1<h) visit(i+w)
        }
        val width=maxX-minX+1
        val height=maxY-minY+1
        val right=w-1-maxX
        val edge=minOf(minX,right)
        if (count<width*height*.55) continue
        if (desktop) {
            if (edge < 1 || width*scale < 18 || height*scale < 15 || width>w*.92 ||
                height >= h*.9 || (if (green) right else minX)*scale < 16) continue
        } else if (edge !in (w*.065).toInt()..(w*.27).toInt() || width<w*.045 ||
            width>w*.88 || height<w*.03) continue
        // A wide message can have equal margins. Its tail still extends beyond
        // the straight side on a few scanlines; trim that extension before OCR.
        val leftEdges = IntArray(height) { maxX }
        val rightEdges = IntArray(height) { minX }
        for (k in 0 until count) {
            val x = queue[k] % w
            val row = queue[k] / w - minY
            leftEdges[row] = minOf(leftEdges[row], x)
            rightEdges[row] = maxOf(rightEdges[row], x)
        }
        // Photo and wallpaper fragments have ragged sides. Bubble sides are
        // straight through most of their height, even when a tail is present.
        leftEdges.sort()
        rightEdges.sort()
        val bodyLeft = leftEdges[height/2]
        val bodyRight = rightEdges[height/2]
        if (bodyRight <= bodyLeft ||
            leftEdges[height*3/4] - leftEdges[height/4] > 2 ||
            rightEdges[height*3/4] - rightEdges[height/4] > 2) continue
        val tail = (maxX - bodyRight) - (bodyLeft - minX)
        val mine = when {
            desktop -> green
            abs(tail) >= max(2, w / 160) -> tail > 0
            abs(minX-right) >= w*.025 -> right < minX
            else -> continue
        }
        val rect=Rect((bodyLeft*scale).toInt(),(minY*scale).toInt(),
            ((bodyRight+1)*scale).roundToInt().coerceAtMost(source.width),
            ((maxY+1)*scale).roundToInt().coerceAtMost(source.height))
        val avatar = besideBubble(source,rect,mine)
        val fill = if (green) pixels[queue[count/2]] else color
        val bubble = ScreenshotBubble(rect,fill,mine,avatar)
        if (desktop && avatar == null) unanchored += bubble else result += bubble
    }
    // A pale avatar may disappear into the desktop background. Only recover
    // messages aligned with a verified column, never by searching the sidebar.
    if (unanchored.isNotEmpty() && result.isNotEmpty()) {
        val columns = result.toList()
        val side = columns.mapNotNull { it.avatar?.width() }.sorted()[columns.size/2]
        for (bubble in unanchored) {
            val r = bubble.rect
            if (r.height() < side*.6 || r.width() < side*.55) continue
            val aligned = columns.firstOrNull { other ->
                val delta = if (bubble.mine) other.rect.right-r.right else other.rect.left-r.left
                bubble.mine == other.mine && abs(delta) <= max(2,side/10)
            }
            if (aligned != null) {
                val slot = Rect(requireNotNull(aligned.avatar))
                slot.offset(0,r.top-aligned.rect.top)
                if (slot.top>=0 && slot.bottom<=source.height) result += bubble.copy(avatar=slot,avatarSize=slot.width())
            } else if (bubble.mine && columns.none { it.mine } &&
                source.width-r.right in side..side*3 && columns.any { it.rect.left < r.left }) {
                // Green replies at the right edge need no identity lookup.
                result += bubble.copy(avatarSize=side)
            }
        }
    }
    // A dense glyph or pattern inside a bubble can itself form a small solid component.
    val outer = mutableListOf<ScreenshotBubble>()
    for (candidate in result.sortedByDescending { it.rect.width()*it.rect.height() }) {
        if (outer.none { it.rect.contains(candidate.rect) }) outer += candidate
    }
    return outer.sortedBy { it.rect.top }
}
