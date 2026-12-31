package com.localdiary.android

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics

private val calendarOutline=mochiOutline(50f,52f,85f).asComposePath()

/** Small illustrations share the filled, rounded brush marks of the diary stickers. */
@Composable internal fun CalendarModeArtwork(photo: Boolean, modifier: Modifier = Modifier) {
    Canvas(modifier.semantics { contentDescription = if(photo) "照片日历" else "心情日历" }) {
        withTransform({ scale(size.width / 100f, size.height / 100f, Offset.Zero) }) {
            if (!photo) {
                drawPath(calendarOutline,Color(0xFFB9BEC7))
                val ink=Color(0xFF716A65)
                for(x in listOf(24f,60f)) drawPath(Path().apply {
                    moveTo(x,48f); cubicTo(x+4f,50f,x+9f,50f,x+14f,47f)
                    cubicTo(x+19f,45f,x+19f,51f,x+14f,54f)
                    cubicTo(x+8f,57f,x-1f,56f,x,48f); close()
                },ink)
                drawPath(Path().apply {
                    moveTo(44f,64f); cubicTo(48f,66f,52f,66f,56f,63f)
                    cubicTo(60f,61f,60f,66f,56f,69f)
                    cubicTo(51f,72f,44f,70f,42f,67f)
                    cubicTo(41f,65f,42f,63f,44f,64f); close()
                },ink)
            } else {
                // A second print peeks out; broad shapes stay legible at toolbar size.
                withTransform({rotate(-12f,Offset(45f,53f))}) {
                    drawPath(Path().apply {
                        moveTo(15f,17f); quadraticTo(12f,16f,12f,22f); lineTo(12f,80f)
                        quadraticTo(12f,85f,18f,85f); lineTo(72f,85f)
                        quadraticTo(77f,84f,77f,79f); lineTo(77f,22f)
                        quadraticTo(77f,16f,71f,17f); close()
                    },Color(0xFFB8C0CB))
                }
                withTransform({rotate(7f,Offset(58f,52f))}) {
                    drawPath(Path().apply {
                        moveTo(29f,13f); cubicTo(42f,12f,70f,14f,84f,13f)
                        quadraticTo(90f,13f,90f,20f); lineTo(89f,85f)
                        quadraticTo(89f,92f,82f,91f); lineTo(30f,90f)
                        quadraticTo(24f,90f,24f,83f); lineTo(24f,20f)
                        quadraticTo(24f,13f,29f,13f); close()
                    },Color(0xFF8B9197))
                    drawPath(Path().apply {
                        moveTo(30f,17f); lineTo(83f,18f); quadraticTo(86f,18f,86f,22f)
                        lineTo(85f,84f); quadraticTo(85f,87f,81f,87f)
                        lineTo(31f,86f); quadraticTo(28f,86f,28f,82f)
                        lineTo(28f,21f); quadraticTo(28f,17f,30f,17f); close()
                    },Color(0xFFF7F7F4))
                    val window=Path().apply {
                        moveTo(34f,24f); lineTo(80f,25f); lineTo(79f,71f); lineTo(33f,70f); close()
                    }
                    clipPath(window) {
                        drawRect(Color(appearance.pigment(0xffc0d4e0)),Offset(31f,23f),Size(52f,51f))
                        drawCircle(if(appearance==Appearance.COLOR) Color(0xffe7d5a9) else Color.White,7f,Offset(67f,36f))
                        drawPath(Path().apply {
                            moveTo(30f,64f); cubicTo(38f,44f,48f,44f,61f,65f)
                            cubicTo(69f,52f,76f,49f,85f,60f)
                            lineTo(85f,75f); lineTo(30f,75f); close()
                        },if(appearance==Appearance.COLOR) Color(0xff91ab9d) else Color(appearance.pigment(0xff7d9bb1)))
                    }
                }
            }
        }
    }
}
