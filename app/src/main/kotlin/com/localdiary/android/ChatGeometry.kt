package com.localdiary.android

import android.graphics.Bitmap
import android.graphics.Rect
import kotlin.math.abs

// Work outwards from a bubble. The avatar can be anywhere in the screenshot
// when a desktop conversation list or a group member panel is open.
internal fun besideBubble(image: Bitmap, box: Rect, mine: Boolean): Rect? {
    val available = if (mine) image.width - box.right else box.left
    val limit = minOf(220, box.height() * 3 / 2, available)
    if (limit < 16) return null
    val depth = minOf(available, limit * 2)
    val start = maxOf(0, box.top - limit)
    val stop = minOf(image.height, box.top + limit + 4)
    val left = if (mine) box.right else box.left - depth
    val pixels = IntArray(depth * (stop - start))
    image.getPixels(pixels, 0, depth, left, start, depth, stop - start)
    fun pixel(d: Int, y: Int) = pixels[(y - start) * depth + if (mine) d else depth - 1 - d]
    // The vertical center of a named avatar is near the bubble's top;
    // without a caption it is about half a bubble further down.
    val band = minOf(24, box.height() / 3, stop - box.top)
    if (band < 4) return null
    val gutter = minOf(8, band / 2)
    val paper = IntArray(band) { pixel(gutter, box.top + it) }.apply { sort() }[band / 2]
    fun ink(d: Int, y: Int) = contrast(pixel(d, y), paper) > 22
    fun measure(offset: Int): Rect? {
        val top = box.top + offset
        val end = minOf(stop, top + band)
        if (top < start || end - top < 4) return null
        var near = -1
        var far = -1
        for (d in gutter/2 until depth) {
            var count = 0
            for (y in top until end) if (ink(d, y)) count++
            if (count * 4 >= end - top) {
                if (near < 0) near = d
                far = d
            } else if (near >= 0 && d - far >= 3) {
                if (far - near >= 12) break
                near = -1
            }
        }
        val w = far - near + 1
        if (near < 1 || w !in 16..limit || near > w * .76) return null
        val low = maxOf(start, box.top - w * 4 / 5)
        val high = minOf(stop, box.top + w * 5 / 4)
        // Pick one connected vertical band, not the last row of the previous avatar.
        fun occupied(y: Int): Boolean {
            var count = 0
            for (d in near..far) if (ink(d, y)) count++
            return count * 6 >= w
        }
        val mid = (top + end) / 2
        if (mid !in low until high || !occupied(mid)) return null
        var t = mid
        var b = mid + 1
        while (t > low && occupied(t - 1)) t--
        while (b < high && occupied(b)) b++
        val h = b - t
        if (abs(h - w) > maxOf(3, w / 7) || t > box.top + w / 6) return null
        val x = if (mine) box.right + near else box.left - far - 1
        // For circles, a band near the top can be narrower than the diameter.
        val side = maxOf(w, h)
        val x0 = x - (side - w + 1) / 2
        val y0 = t - (side - h + 1) / 2
        if (x0 < 0 || y0 < 0 || x0 + side > image.width || y0 + side > image.height) return null
        return Rect(x0, y0, x0 + side, y0 + side)
    }
    return measure(0) ?: measure(band / 2) ?: measure(-band / 2)
}
