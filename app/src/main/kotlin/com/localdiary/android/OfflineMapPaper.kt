package com.localdiary.android

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import org.mapsforge.core.model.BoundingBox
import org.mapsforge.core.model.Point
import org.mapsforge.core.model.Rotation
import org.mapsforge.core.util.MercatorProjection
import org.mapsforge.map.android.graphics.AndroidGraphicFactory
import org.mapsforge.map.layer.Layer
import kotlin.math.*

// Give pan gestures a visible reference even outside every installed tile.
// The lines follow projected world coordinates, never a fictitious street map.
internal class OfflineMapPaper(
    private val coverage: List<BoundingBox>,
    private val paper: Int,
    line: Int,
    density: Float
) : Layer() {
    private val pen = AndroidGraphicFactory.INSTANCE.createPaint().apply {
        setColor(line)
        setStrokeWidth(max(1f, density * .42f))
    }

    override fun draw(bounds: BoundingBox, zoom: Byte, canvas: org.mapsforge.core.graphics.Canvas,
                      origin: Point, rotation: Rotation) {
        if (coverage.any { it.intersects(bounds) }) return
        val step = max(1.0, displayModel.tileSize / 4.0)
        canvas.fillColor(paper)
        var x = ceil(origin.x / step) * step - origin.x
        while (x < canvas.width) {
            canvas.drawLine(x.roundToInt(), 0, x.roundToInt(), canvas.height, pen)
            x += step
        }
        var y = ceil(origin.y / step) * step - origin.y
        while (y < canvas.height) {
            canvas.drawLine(0, y.roundToInt(), canvas.width, y.roundToInt(), pen)
            y += step
        }
    }
}

internal data class OfflineScale(val metres: Int, val pixels: Float)

// Distances apply at the centre latitude. Take the longest whole 1/2/5 unit
// below the available width, using the renderer's actual fractional zoom.
internal fun offlineScale(lat: Double, zoom: Double, tile: Int, available: Float): OfflineScale? {
    if (tile <= 0 || !zoom.isFinite() || !lat.isFinite() || !available.isFinite()) return null
    val metresPerPixel = MercatorProjection.calculateGroundResolutionWithScaleFactor(
        lat.coerceIn(-85.05, 85.05), 2.0.pow(zoom), tile)
    val limit = available * metresPerPixel
    if (!limit.isFinite() || limit < 1.0) return null
    val base = 10.0.pow(floor(log10(limit)))
    val metres = ((if (limit >= 5 * base) 5 else if (limit >= 2 * base) 2 else 1) * base).toInt()
    return OfflineScale(metres, (metres / metresPerPixel).toFloat())
}

@Composable
internal fun OfflineRuler(scale: OfflineScale) {
    val color = SecondaryInk
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(start = 6.dp)) {
        Text(if (scale.metres >= 1000) "${scale.metres / 1000} km" else "${scale.metres} m",
            style = MaterialTheme.typography.labelSmall, color = color)
        val width = with(LocalDensity.current) { scale.pixels.toDp() }
        Canvas(Modifier.width(width).height(5.dp)) {
            val stroke = 1.25.dp.toPx()
            val y = size.height - stroke / 2
            val left = Offset(stroke / 2, y)
            val right = Offset(size.width - stroke / 2, y)
            drawLine(color, left, right, stroke, StrokeCap.Round)
            drawLine(color, left, left.copy(y = stroke / 2), stroke, StrokeCap.Round)
            drawLine(color, right, right.copy(y = stroke / 2), stroke, StrokeCap.Round)
        }
        Spacer(Modifier.height(8.dp))
    }
}
