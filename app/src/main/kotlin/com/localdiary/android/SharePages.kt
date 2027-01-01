package com.localdiary.android

import android.content.ClipData
import android.content.Intent
import android.graphics.Bitmap
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.Base64
import androidx.compose.ui.geometry.Rect
import androidx.core.content.FileProvider
import java.io.File
import java.nio.ByteBuffer
import java.security.MessageDigest
import kotlinx.coroutines.*

internal class CardChanged(message:String="卡片内容已变化，请重新预览") : IllegalArgumentException(message)

// Hash the exact decoded pixels used for drawing. This also guards against a
// file being replaced under an existing reference while the preview is open.
internal fun Bitmap.cardPixels():String {
    val hash=MessageDigest.getInstance("SHA-256")
    val pixels=IntArray(width*minOf(height,32))
    val bytes=ByteBuffer.allocate(pixels.size*4)
    val ints=bytes.asIntBuffer()
    for(y in 0 until height step 32){
        val h=minOf(32,height-y)
        getPixels(pixels,0,width,0,y,width,h)
        ints.clear()
        ints.put(pixels,0,width*h)
        hash.update(bytes.array(),0,width*h*4)
    }
    return "${width}x${height}/"+Base64.encodeToString(hash.digest(),Base64.NO_WRAP)
}

internal fun TextPaint.cardLayout(text:String,width:Int,centered:Boolean=false):StaticLayout=
    StaticLayout.Builder.obtain(text,0,text.length,this,width)
        .setAlignment(if(centered)Layout.Alignment.ALIGN_CENTER else Layout.Alignment.ALIGN_NORMAL)
        .setIncludePad(false).setLineSpacing(10f,1.12f).build()

// Split at measured line boundaries. A single photo stays intact, even when its
// aspect ratio forces a new page. Never hold a whole diary of bitmaps in memory.
internal suspend fun DiaryApplication.cardPages(source:CardContent,maskedWords:String=""):List<CardContent> = withContext(Dispatchers.IO) {
    // Hide words before measuring or splitting pages. Speaker IDs are needed
    // only while finding a word split across one person's consecutive bubbles.
    val mask=ShareTextMask(maskedWords)
    val card=source.copy(
        text=mask.mask(source.text),date=source.date?.let { mask.mask(it) },
        place=source.place?.let { mask.mask(it) },partner=source.partner?.let { mask.mask(it) },
        chat=mask.maskChat(source.chat).anonymousChat()
    )
    val limit=if(card.portrait) 1470 else 2680
    val pages=mutableListOf<CardContent>()
    val serif=resources.getFont(R.font.noto_serif_sc)
    val pen=TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply{typeface=serif}
    val meta=TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply{
        typeface=resources.getFont(R.font.oppo_sans_4)
        textSize=35f
    }
    fun caption(text:String)=if(text.isBlank())0 else meta.cardLayout(text,876).height+40
    val header=caption(listOfNotNull(card.date,card.place).joinToString("    ·    "))
    val partner=caption(card.partner.orEmpty())
    var used=header
    var prose=""
    val images=mutableListOf<String>()
    val versions=mutableListOf<String>()
    val chat=mutableListOf<ChatLine>()
    fun flush() {
        if(prose.isBlank() && images.isEmpty() && chat.isEmpty()){
            // Don't create pages of only blank lines or subtract them from the next page.
            prose=""
            used=if(pages.isEmpty())header else 0
            return
        }
        pages+=card.copy(text=prose,photos=images.toList(),photoVersions=versions.toList(),chat=chat.toList(),
            partner=card.partner.takeIf{chat.isNotEmpty()},date=card.date.takeIf{pages.isEmpty()},place=card.place.takeIf{pages.isEmpty()})
        used=0;prose="";images.clear();versions.clear();chat.clear()
    }
    fun flow(text:String,mine:Boolean?) {
        if(text.isEmpty())return
        pen.textSize=if(mine==null)47f else 42f
        val layout=pen.cardLayout(text,if(mine==null)876 else 650)
        fun padding()=if(mine==null)40 else 60+if(chat.isEmpty())partner else 0
        var start=0
        while(start<layout.lineCount) {
            ensureActive()
            if(used+padding()+layout.getLineBottom(start)-layout.getLineTop(start)>limit)flush()
            val pad=padding()
            var end=start+1
            while(end<layout.lineCount && used+pad+layout.getLineBottom(end)-layout.getLineTop(start)<=limit)end++
            if(end==layout.lineCount-1 && end-start>=4)end--
            val chunk=text.substring(layout.getLineStart(start),layout.getLineEnd(end-1))
            if(mine==null)prose=chunk else if(chunk.isNotBlank())chat+=ChatLine(mine,chunk)
            used+=layout.getLineBottom(end-1)-layout.getLineTop(start)+pad
            if(end<layout.lineCount)flush()
            start=end
        }
    }
    flow(card.text,null)
    for(ref in card.photos) {
        ensureActive()
        val bmp=requireNotNull(photos.decode(ref,1024)){"照片暂时无法读取"}
        try {
            val height=(876f/(bmp.width.toFloat()/bmp.height)).coerceAtMost(1350f).toInt()+28
            if(used+height>limit)flush()
            images+=ref
            versions+=bmp.cardPixels()
            used+=height
        } finally {bmp.recycle()}
    }
    card.chat.forEach {ensureActive();flow(it.text,it.mine)}
    flush()
    require(pages.isNotEmpty()){"没有可以分享的内容"}
    pages.mapIndexed { i,page->page.copy(page=i+1,total=pages.size) }
}

internal sealed interface CardShareScope {
    data object All : CardShareScope
    data class Current(val index:Int) : CardShareScope
}

internal suspend fun DiaryApplication.renderCardPages(pages:List<CardContent>,masks:List<List<Rect>>,
    scope:CardShareScope, write:suspend (Bitmap)->Unit)=withContext(Dispatchers.IO) {
    if(pages.isEmpty() || masks.size!=pages.size)throw CardChanged()
    val selected=when(scope) {
        CardShareScope.All -> pages.indices
        is CardShareScope.Current -> {
            if(scope.index !in pages.indices)throw CardChanged()
            scope.index..scope.index
        }
    }
    for(i in selected) {
        ensureActive()
        // A single page carries neither the original page count nor its position.
        // Keep the exact source pixels, version checks and masks at the same index.
        val page=if(scope is CardShareScope.Current)pages[i].copy(page=1,total=1) else pages[i]
        val rendered=cardBitmap(page)
        try {
            val flat=coveredCopy(rendered,masks[i])
            try {
                write(flat)
            } finally { if(flat!==rendered)flat.recycle() }
        } finally { rendered.recycle() }
    }
}

internal suspend fun DiaryApplication.sharePages(pages:List<CardContent>,masks:List<List<Rect>>,
    scope:CardShareScope=CardShareScope.All,
    deliver:((Intent)->Unit)?=null):Intent=withContext(Dispatchers.IO) {
    val folder=File(cacheDir,"story-cards").apply {mkdirs()}
    folder.clearExpiredCards()
    val files=mutableListOf<File>()
    var delivered=false
    try {
        val batch=java.util.UUID.randomUUID()
        renderCardPages(pages,masks,scope){flat->
            val file=File(folder,"diary-$batch-"+(files.size+1).toString().padStart(3,'0')+".png")
            files+=file
            file.outputStream().use { check(flat.compress(Bitmap.CompressFormat.PNG,100,it)) }
        }
        val uris=ArrayList(files.map{FileProvider.getUriForFile(this@sharePages,packageName+".cards",it)})
        val multiple=uris.size>1
        val chooser=Intent.createChooser(Intent(if(multiple)Intent.ACTION_SEND_MULTIPLE else Intent.ACTION_SEND).apply {
            type="image/png"
            if(multiple)putParcelableArrayListExtra(Intent.EXTRA_STREAM,uris) else putExtra(Intent.EXTRA_STREAM,uris.first())
            clipData=ClipData.newUri(contentResolver,"日记卡片",uris.first()).also { clip ->
                uris.drop(1).forEach {clip.addItem(ClipData.Item(it))}
            }
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        },"分享卡片")
        if(deliver!=null)withContext(Dispatchers.Main.immediate){
            deliver(chooser)
            delivered=true
        }
        chooser
    }catch(e:Throwable){if(!delivered)files.forEach {it.delete()};throw e}
}
