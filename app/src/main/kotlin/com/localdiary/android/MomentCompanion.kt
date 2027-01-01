package com.localdiary.android

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics

@Composable
internal fun MomentCompanion(mood: Mood, modifier: Modifier) = key(mood.id) {
    val context = LocalContext.current
    val art = remember { MomentStampMotion(context, mood.id) }
    val animate = remember { ValueAnimator.areAnimatorsEnabled() }
    MotionCanvas(modifier.semantics { contentDescription = mood.label + "团子" }) { canvas, w, h, _, seconds ->
        art.draw(canvas, w, h, if (animate) seconds else 0f)
    }
}

// Use the actual 180 × 160 share stamp. Split only at transparent gaps, except
// for the gift rim, which sits in front of the character. Never move one eye.
internal class MomentStampMotion(context: Context, private val id: String) {
    private val design = CardDesign.entries.first { it.group == StampGroup.Moment && it.tag == id }
    private val bitmap = BitmapFactory.decodeResource(context.resources, requireNotNull(design.image))
    private val brush = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val layers = split()

    private fun split(): List<Bitmap> {
        if (bitmap.width != 180 || bitmap.height != 160) return emptyList()
        val body = IntArray(180 * 160)
        bitmap.getPixels(body, 0, 180, 0, 0, 180, 160)
        val parts = List(if (id == "happy" || id == "tired") 3 else 2) {
            if (it == 0) body else IntArray(body.size)
        }
        for (i in body.indices) {
            if (body[i] == 0) continue
            val x = i % 180
            val y = i / 180
            val layer = when (id) {
                "happy" -> when {
                    x >= 120 && y <= 26 -> 2
                    x < 45 && y <= 43 || x < 39 && y in 44..52 -> 1
                    else -> 0
                }
                "hopeful" -> if (y >= 95 || y >= 90 && (x in 48..71 || x in 118..141)) 1 else 0
                "relaxed" -> if (x >= 128 && y <= 46) 1 else 0
                "irritated" -> if (x < 26) 1 else 0
                "hurt" -> if (y >= 135) 1 else 0
                "tired" -> when {
                    x >= 143 && y <= 33 -> 2
                    x >= 129 && y <= 44 || x >= 131 && y in 45..48 -> 1
                    else -> 0
                }
                else -> 0
            }
            if (layer == 0) continue
            parts[layer][i] = body[i]
            body[i] = if (id == "hopeful" && y < 95) 0xffcecece.toInt() else 0
        }
        return parts.map { Bitmap.createBitmap(it,180,160,Bitmap.Config.ARGB_8888) }
    }

    private fun Canvas.part(index: Int, x: Float, y: Float, dx: Float = 0f, dy: Float = 0f,
                            angle: Float = 0f, size: Float = 1f, opacity: Float = 1f) {
        save()
        translate(dx,dy)
        rotate(angle,x,y)
        scale(size,size,x,y)
        brush.alpha = (255 * opacity.coerceIn(0f,1f)).toInt()
        drawBitmap(layers[index],0f,0f,brush)
        restore()
    }

    fun draw(c: Canvas, w: Float, h: Float, seconds: Float) = with(c) {
        save()
        translate(w/2,h/2)
        val scale = minOf(w/180f,h/160f)
        scale(scale,scale)
        translate(-90f,-80f)
        val t = (seconds % 4f) / 4f
        val sway = wave(t)
        val drift = (1f - wave(t + .25f)) / 2
        if (t == 0f || layers.isEmpty()) {
            brush.alpha = 255
            drawBitmap(bitmap,0f,0f,brush)
        } else when (id) {
            "happy" -> {
                val rise = t.beat(.03f,.24f,.30f,.55f) + .45f*t.beat(.56f,.69f,.73f,.91f)
                part(0,93f,93f,4*rise,-10*rise,-4*rise)
                part(1,33f,41f,dx = -3*rise,dy = -5*rise,angle = 12*sway,size = 1+.26f*wave(t*2))
                part(2,128f,19f,angle = -18*sway,size = 1+.42f*wave(t*3))
            }
            "hopeful" -> {
                // Duck into the box, pause, then peek over the edge again.
                val duck = t.beat(.08f,.37f,.46f,.66f)
                val tilt = 3.5f*wave(t*2)*t.beat(.36f,.54f,.85f,1f)
                save()
                clipRect(0f,0f,180f,97f)
                // Tilt around the rim, keeping the low edge tucked behind it.
                part(0,96f,95f,dy = 10*duck + kotlin.math.abs(tilt),angle = tilt)
                restore()
                part(1,95f,95f)
            }
            "relaxed" -> {
                part(0,90f,104f,4*sway,-3*drift,6*sway)
                part(1,144f,33f,-3*sway,-10*drift,17*wave(t*2))
            }
            "irritated" -> {
                val grumble = t.beat(.02f,.10f,.22f,.35f) + .7f*t.beat(.51f,.59f,.67f,.82f)
                val tug = grumble*wave(t*9)
                part(0,94f,112f,2*tug,-3*grumble,3*tug)
                part(1,17f,84f,dx = -2*grumble,angle = -15*tug,size = 1+.3f*grumble)
            }
            "hurt" -> {
                val sob = t.beat(.02f,.12f,.14f,.27f) + .7f*t.beat(.28f,.36f,.38f,.52f)
                part(0,91f,127f,dy = -3*sob,angle = 1.6f*sob)
                val fall = t.between(.26f,.59f)
                val grow = t.between(.62f,.96f)
                if (t < .60f) part(1,97f,135f,dy = 11*fall*fall,opacity = 1-t.between(.46f,.59f))
                else part(1,97f,135f,size = grow,opacity = grow)
            }
            "tired" -> {
                part(0,90f,116f,dy = 2*drift,angle = 2*drift)
                part(1,138f,40f,2*drift,-7*drift,-7*sway,1+.14f*drift)
                part(2,154f,24f,4*drift,-10*drift,9*sway,1+.12f*drift,1-.62f*drift)
            }
            else -> part(0,90f,80f)
        }
        restore()
    }
}
