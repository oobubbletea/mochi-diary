package com.localdiary.android

import android.graphics.Canvas
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics

@Composable
internal fun ReadingCompanion(modifier: Modifier) {
    val sketch = remember { ReadingSketch() }
    MotionCanvas(modifier.semantics { contentDescription = "写日记的团子" }, playOnce = true) { canvas, w, h, _, seconds ->
        sketch.draw(canvas, w, h, seconds)
    }
}

private class ReadingSketch : MochiBrush() {
    private val brown = 0xff69635e

    fun draw(c: Canvas, w: Float, h: Float, seconds: Float) = with(c) {
        save()
        translate(w / 2, h / 2)
        val zoom = minOf(w / 282f, h / 250f)
        scale(zoom, zoom)
        translate(-222f, -203f)
        write(seconds.coerceAtMost(4.6f))
        restore()
    }

    private fun Canvas.write(s:Float) {
        val writing = s.beat(.1f,.5f,3.3f,4.1f)
        head(tilt=4*writing,dx=-10f,dy=9+7*writing,smile=.6f)
        box(113f,271f,218f,39f,10f,0xff70948c)
        for (i in intArrayOf(-1,1)) fill(0xfff4e9d7) {
            moveTo(222f,263f); quadTo(222+i*29f,247f,222+i*89f,257f)
            lineTo(222+i*101f,298f); quadTo(222+i*34f,289f,222f,304f)
        }
        line(0xffc8bda9,3f) { moveTo(222f,265f); lineTo(222f,299f) }
        paw(147f,261f,18f)
        val advance=s.between(.35f,3.6f)
        val x=242+advance*45
        val y=278f+wave(s*2)*4*writing
        line(0xff898f81,3f) {
            moveTo(241f,278f)
            for(i in 1..(advance*10).toInt()) lineTo(241+i*4.5f,if(i%2==0)275f else 280f)
        }
        translate(x,y-11*(1-writing))
        rotate(34f+writing*wave(s*1.5f)*6)
        fill(brown) { moveTo(-7f,-13f); lineTo(0f,1f); lineTo(7f,-13f) }
        box(-7f,-83f,14f,72f,4f,0xffe7af61)
        box(-7f,-86f,14f,12f,4f,0xffcd846d)
        paw(7f,-30f,-53f)
    }
}
