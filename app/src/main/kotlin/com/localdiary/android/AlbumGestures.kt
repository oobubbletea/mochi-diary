package com.localdiary.android

import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.localdiary.android.data.AlbumImage
import com.localdiary.android.data.DiaryEntry
import com.localdiary.android.data.LocalPhotos
import java.io.DataInputStream
import java.io.File
import java.io.IOException
import kotlinx.coroutines.*

// Always rebuild the swept range from the initial selection so dragging back undoes only this gesture.
internal class AlbumRanges(private val images:List<String>, private val attached:Set<String>) {
    private val indices=images.withIndex().associate { it.value to it.index }
    fun index(key:Any?)=indices[key as? String]?.takeUnless { key in attached }
    fun range(original:List<String>,first:Int,last:Int):ArrayList<String> {
        val next=original.toCollection(linkedSetOf())
        val remove=images[first] in next
        for(i in if(first<=last)first..last else first downTo last) {
            val uri=images[i]
            if(uri !in attached) { if(remove)next.remove(uri) else next.add(uri) }
        }
        return ArrayList(next)
    }
}

internal fun Modifier.sweepPhotos(grid:LazyGridState, ranges:AlbumRanges, rtl:Boolean, selection:()->List<String>,
    update:(ArrayList<String>)->Unit)=pointerInput(grid,ranges,rtl) {
    val edge=48.dp.toPx()
    val previewSize = PhotoPreviewTarget.toPx()
    val step=12.dp.toPx()
    coroutineScope {
        var finger=Offset.Zero
        var first=-1
        var last=-1
        var before=emptyList<String>()
        var scroll:Job?=null
        fun hit(starting: Boolean = false):Int? {
            val item=grid.layoutInfo.visibleItemsInfo.firstOrNull {
                finger.x>=it.offset.x && finger.x<it.offset.x+it.size.width &&
                    finger.y>=it.offset.y && finger.y<it.offset.y+it.size.height
            }
            if (starting && item != null && finger.y >= item.offset.y + item.size.height - previewSize) {
                val x = finger.x - item.offset.x
                val fromEnd = if (rtl) x else item.size.width - x
                if (fromEnd <= previewSize) return null
            }
            return ranges.index(item?.key)
        }
        fun extend() {
            if(first<0)return
            val end=hit() ?: return
            if(end==last)return
            last=end
            update(ranges.range(before,first,end))
        }
        fun finish(){scroll?.cancel();first=-1;last=-1;before=emptyList()}
        detectDragGesturesAfterLongPress(onDragStart={ p ->
            finger=p
            first=hit(starting = true) ?: -1
            if(first>=0) {
                before=selection()
                extend()
                scroll=launch {
                    while(isActive) {
                        delay(30)
                        val height=grid.layoutInfo.viewportSize.height
                        val speed=when {
                            finger.y<edge -> (finger.y-edge)/edge
                            finger.y>height-edge -> (finger.y-height+edge)/edge
                            else -> 0f
                        }
                        if(speed!=0f && grid.scrollBy(speed.coerceIn(-1f,1f)*step)!=0f) extend()
                    }
                }
            }
        },onDragEnd=::finish,onDragCancel=::finish) { change,_ ->
            change.consume()
            finger=Offset(change.position.x.coerceIn(0f,(size.width-1).coerceAtLeast(0).toFloat()),
                change.position.y.coerceIn(0f,(size.height-1).coerceAtLeast(0).toFloat()))
            extend()
        }
    }
}

// No gallery scan or permanent fingerprints. Check only visible images with matching byte lengths.
internal class DiaryImageUsage(private val photos: LocalPhotos, entries:List<DiaryEntry>, exclude:String?) {
    private val files=entries.asSequence().filter { it.id!=exclude && it.deletedAt==null }
        .flatMap { it.photos.asSequence() }.distinct().mapNotNull { ref ->
            runCatching { photos.original(ref) }.getOrNull()
        }.groupBy { it.length() }
    private val known=android.util.LruCache<String,Boolean>(512)
    suspend fun contains(image:AlbumImage):Boolean {
        val possible=files[image.bytes]?.takeIf { image.bytes>0 } ?: return false
        known.get(image.uri)?.let {return it}
        return withContext(Dispatchers.IO) {
            val found=possible.any { file ->
                matches(image.uri,file,false) || matches(image.uri,file,true)
            }
            known.put(image.uri,found)
            found
        }
    }
    private suspend fun matches(uri:String,file:File,original:Boolean):Boolean {
        try {
            val source=(if(original)photos.openCapture(uri) else photos.open(uri)) ?: return false
            DataInputStream(source.buffered()).use { a ->
                file.inputStream().buffered().use { b ->
                    val local=ByteArray(32768)
                    val device=ByteArray(local.size)
                    while(true) {
                        currentCoroutineContext().ensureActive()
                        val n=b.read(local)
                        if(n<0)return a.read()==-1
                        a.readFully(device,0,n)
                        if(!local.contentEquals(device))return false
                    }
                }
            }
        } catch (_:IOException) {return false}
          catch (_:SecurityException) {return false}
          catch (_:IllegalArgumentException) {return false}
    }
}
