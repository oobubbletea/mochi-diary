package com.localdiary.android

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.YearMonth

// Keep the print and the hit targets on the very same grid, including 4- and 6-row months.
internal class FlowerGrid(val month: YearMonth) {
    private val lead = month.atDay(1).dayOfWeek.value - 1
    val rows = (lead + month.lengthOfMonth() + 6) / 7
    val rowHeight = 908f / rows
    val columnWidth = 134f
    fun x(day: Int) = 138f + (lead + day - 1) % 7 * columnWidth
    fun y(day: Int) = 372f + ((lead + day - 1) / 7 + .5f) * rowHeight
}

// Snow and white walls can disappear against the paper. Give only these pale
// pigments a little more density, leaving the hue and the sample strip intact.
internal fun inkOnPaper(rgb: Int): Int {
    val lightestBase = minOf(Color.red(rgb), Color.green(rgb), Color.blue(rgb))
    if (lightestBase <= 204) return rgb
    val wash = (lightestBase - 204) * .004f
    fun glaze(channel: Int) = (channel + (55 - channel) * wash + .5f).toInt()
    return Color.rgb(glaze(Color.red(rgb)), glaze(Color.green(rgb)), glaze(Color.blue(rgb)))
}

// No photos or references are passed to the renderer, just dates and opaque pigments.
internal fun flowerPrint(grid: FlowerGrid, shades: Map<LocalDate,Int>): Bitmap {
    val month = grid.month
    val selected = shades.filterKeys { YearMonth.from(it) == month }.toSortedMap()
    val colors = selected.values.toList()
    val print = Bitmap.createBitmap(1080, 1440, Bitmap.Config.ARGB_8888)
    val c = Canvas(print)
    val paper = 0xfffcfbf7.toInt()
    val ink = 0xff373737.toInt()
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    val serif = Typeface.create("serif", Typeface.NORMAL)
    c.drawColor(paper)
    fun type(text:String, x:Float, baseline:Float, size:Float, color:Int, font:Typeface=serif) {
        p.typeface=font
        p.textSize=size
        p.color=color
        c.drawText(text, x, baseline, p)
    }
    val stamp = month.monthValue.toString().padStart(2,'0')
    type(stamp, 79f, 208f, 165f, ink)
    val yearX = 79f + p.measureText(stamp) + 24f
    p.letterSpacing = .12f
    type(month.year.toString(), yearX, 198f, 37f, 0xff636764.toInt(), Typeface.DEFAULT)
    p.letterSpacing = 0f
    c.save()
    c.translate(64f,41f)
    PalettePainter().draw(c,946f,276f, colors.lastOrNull()?.let(::inkOnPaper) ?: 0xff9eb5af.toInt())
    c.restore()
    p.textAlign=Paint.Align.CENTER
    "一二三四五六日".forEachIndexed { i, day ->
        type(day.toString(),138f+i*grid.columnWidth,344f,27f,0xff727775.toInt(),Typeface.DEFAULT)
    }
    val petal = Path().apply {
        moveTo(-6f,1f)
        cubicTo(-26f,-8f,-31f,-47f,-12f,-49f)
        cubicTo(6f,-58f,24f,-46f,22f,-29f)
        quadTo(20f,-12f,4f,1f)
        close()
    }
    for (n in 1..month.lengthOfMonth()) {
        val x=grid.x(n)
        val y=grid.y(n)
        val pigment=selected[month.atDay(n)]?.let(::inkOnPaper)
        if(pigment!=null) {
            c.save()
            c.translate(x,y)
            c.rotate((n*31%60-30).toFloat())
            val petals=if(n%3==0) 6 else 5
            repeat(petals) { i ->
                c.save()
                val w=if(petals==6) .87f else 1f
                c.scale(w, .94f+((n+2*i)%5)*.04f)
                p.color = pigment
                c.drawPath(petal,p)
                p.color=if(i%2==0) 0x11ffffff else 0x08000000
                c.drawPath(petal,p)
                c.restore()
                c.rotate(360f / petals)
            }
            p.color = paper
            c.drawCircle(0f,0f,24f,p)
            c.restore()
        }
        val size = if(pigment==null) 37f else 30f
        type(n.toString(), x, y+size*.34f, size, if(pigment==null) 0xff747675.toInt() else ink)
    }
    // At the foot of the sheet the colours appear again, in the order they were collected.
    val width = minOf(68f, 904f/colors.size.coerceAtLeast(1))
    colors.forEachIndexed { i, color ->
        val x = 540f + (i - colors.lastIndex*.5f)*width
        c.save()
        c.rotate(if(i%2==0)-3f else 2f,x,1345f)
        p.color=color
        if(inkOnPaper(color)!=color) {
            p.color=inkOnPaper(color)
            c.drawRoundRect(x-width*.48f-1f,1328f,x+width*.48f+1f,1362f,6f,7f,p)
            p.color=color
        }
        c.drawRoundRect(x-width*.48f,1329f,x+width*.48f,1361f,5f,6f,p)
        c.restore()
    }
    return print
}

@Composable internal fun ColorCalendar(shades:Map<LocalDate,Int>, back:()->Unit, open:(LocalDate)->Unit) {
    val month = YearMonth.from(shades.keys.first())
    val grid = remember(month) { FlowerGrid(month) }
    val picture by key(grid,shades){produceState<Bitmap?>(null) {
        value=withContext(Dispatchers.Default) { flowerPrint(grid,shades) }
    }}
    PanelPage("拾色月历",back,actions={ PrintActions(picture,"拾色月历-$month") }) {
        BoxWithConstraints(Modifier.fillMaxSize().padding(bottom=16.dp), contentAlignment=Alignment.Center) {
            val width = minOf(maxWidth,maxHeight*.75f,480.dp)
            val image = picture
            if (image==null) CircularProgressIndicator(color=DateAccent)
            else Surface(Modifier.width(width).aspectRatio(.75f),shape=RoundedCornerShape(10.dp),shadowElevation=3.dp) {
                Box(Modifier.fillMaxSize()) {
                    Image(image.asImageBitmap(), "${month.year}年${month.monthValue}月拾色月历",Modifier.fillMaxSize())
                    val unit=width/1080f
                    shades.keys.forEach { day ->
                        val n=day.dayOfMonth
                        Box(Modifier.offset(unit*(grid.x(n)-grid.columnWidth/2), unit*(grid.y(n)-grid.rowHeight/2))
                            .size(unit*grid.columnWidth,unit*grid.rowHeight)
                            .semantics { contentDescription="查看${n}日照片" }
                            .clickable { open(day) })
                    }
                }
            }
        }
    }
}
