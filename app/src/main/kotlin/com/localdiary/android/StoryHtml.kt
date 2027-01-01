package com.localdiary.android

import android.content.ClipData
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Bundle
import android.util.Base64
import android.util.Base64OutputStream
import androidx.core.content.FileProvider
import java.io.File
import java.io.OutputStream
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.*

internal data class StoryOptions(val dates:Boolean=true,val photos:Boolean=true,val chats:Boolean=false,
    val quotes:Boolean=true,val compact:Boolean=false,val omitted:Set<String> = emptySet(),
    val maskedWords:String="",val excluded:Set<String> = emptySet(),val reviewedPhotos:Set<String>?=null,
    val excerpts:Map<String,StoryExcerpt> = emptyMap())

internal class EmptyStory:Exception()
internal class LargeStory:Exception()
internal class StoryFile(val file:File,val records:Int,val photos:Int,val missing:Int,
                         val skipped:Int=0,val bytes:Long=file.length(),val sourceVersion:String?=null) {
    var shared=false
    fun available()=bytes in 1L..limit && file.isFile && file.length()==bytes
    fun discard(){if(!shared)file.delete()}

    // The file is already filtered and redacted. Never rebuild it from live records on restore.
    fun previewState()=Bundle().apply {
        putString("name",file.name)
        putString("sourceVersion",sourceVersion)
        putLong("bytes",bytes)
        putInt("records",records)
        putInt("photos",photos)
        putInt("missing",missing)
        putInt("skipped",skipped)
        putBoolean("shared",shared)
    }
}

internal fun DiaryApplication.restoreStory(state:Bundle):StoryFile? {
    val name=state.getString("name") ?: return null
    if(!name.matches(Regex("""diary-[a-zA-Z0-9_-]+\.html""")))return null
    val file=File(File(cacheDir,"story-cards"),name)
    return StoryFile(file,state.getInt("records"),state.getInt("photos"),state.getInt("missing"),
        state.getInt("skipped"),state.getLong("bytes"),state.getString("sourceVersion")).apply { shared=state.getBoolean("shared") }
}

internal fun DiaryApplication.sendStory(story:StoryFile):Intent {
    check(story.available())
    val uri=FileProvider.getUriForFile(this,packageName+".cards",story.file)
    return Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
        type="text/html"
        putExtra(Intent.EXTRA_STREAM,uri)
        clipData=ClipData.newUri(contentResolver,"离线网页",uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    },"分享网页文件")
}

private const val limit=18L*1024*1024
private val dayLabel=DateTimeFormatter.ofPattern("yyyy.MM.dd  EEEE",Locale.CHINA)

private const val paperStyle="""
*{box-sizing:border-box}
html{color-scheme:light;background:#edf0f2;color:#303536;font-family:system-ui,"PingFang SC",sans-serif;-webkit-text-size-adjust:100%}
body{margin:0 auto;max-width:680px;background:#fffefa;padding:0 clamp(20px,6vw,48px);overflow-wrap:anywhere}
header{padding:42px 0 28px;display:flex;align-items:center;gap:12px;border-bottom:1px solid #dae1de}
header img{width:24%;max-width:110px}
header div{flex:1}
small,footer,time,b{font-size:13px;font-weight:500;letter-spacing:.05em;color:#617c74}
small,footer{letter-spacing:.2em;font-size:11px}
h1{font-size:clamp(21px,6.6vw,34px);line-height:1.38;margin:8px 0 0;letter-spacing:.025em;text-wrap:balance}
article{padding:30px 0 22px;break-inside:auto}
article+article{border-top:1px dashed #d4dbd7}
time{display:block;margin-bottom:20px}
p,blockquote{font:18px/1.94 "Songti SC",STSong,"Noto Serif CJK SC",serif;white-space:pre-wrap;margin:0 0 1.2em}
figure{margin:20px 0}figure img{width:auto;max-width:100%;height:auto;display:block;margin:auto;border-radius:14px}
aside{display:flex;gap:10px;overflow-x:auto;scroll-snap-type:x mandatory;margin:18px 0}
aside figure{margin:0;flex:0 0 86%;align-self:center;scroll-snap-align:center}
blockquote{padding:0 0 0 17px;border-left:3px solid #b6cfc4;color:#51605d;font-size:16px}
blockquote b{display:block}
section{display:flex;flex-direction:column;gap:10px;margin:20px 0 26px}
section p{align-self:flex-start;background:#eeede9;border-radius:6px 18px 18px 18px;padding:10px 16px;max-width:85%;margin:0;font:16px/1.65 system-ui,sans-serif}
section .me{align-self:flex-end;background:#e0ede3;border-radius:18px 6px 18px 18px}
footer{padding:22px 0 36px;text-align:center}
footer a{color:inherit;text-decoration:none}
@media print{aside{display:block}figure,section p{break-inside:avoid}body{padding:0;background:white}footer{display:none}}
"""

private class StoryWriter(val app:DiaryApplication,val out:OutputStream,val file:File,val options:StoryOptions) {
    private val redaction=ShareTextMask(options.maskedWords)
    private fun String.html()=android.text.TextUtils.htmlEncode(redaction.mask(this))
    var pictures=0
    var missing=0
    var records=0
    private var heading=""
    private fun put(raw:String){out.write(raw.toByteArray())}
    private fun begin() {
        if(heading.isNotEmpty()){put(heading);heading="";records++}
    }
    private fun image(bitmap:Bitmap,decor:Boolean=false){
        put(if(decor)"<img alt='' src='data:image/png;base64," else "<figure><img alt='照片' src='data:image/jpeg;base64,")
        Base64OutputStream(out,Base64.NO_WRAP or Base64.NO_CLOSE).use { stream->
            check(bitmap.compress(if(decor)Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG,
                if(options.compact)70 else 83,stream))
        }
        put(if(decor)"'>" else "'></figure>")
        if(file.length()>limit) throw LargeStory()
    }
    fun start(title:String,topic:Boolean) {
        put("""<!doctype html><html lang="zh-CN"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<meta name="format-detection" content="telephone=no,email=no,address=no">
<meta http-equiv="Content-Security-Policy" content="default-src 'none';img-src data:;style-src 'unsafe-inline';base-uri 'none';form-action 'none'">
<title>${title.html()}</title><style>$paperStyle</style></head><body id="top"><header><div><small>${if(topic)"MOMENTS" else "JOURNAL"}</small><h1>${title.html()}</h1></div>""")
        val seal=Bitmap.createBitmap(320,270,Bitmap.Config.ARGB_8888)
        try {
            MochiArtist().paint(Canvas(seal),320f,270f,if(topic)Pose.OldPhoto else Pose.Read,1.2f)
            image(seal,true)
        } finally { seal.recycle() }
        put("</header>")
    }
    private suspend fun pictures(refs:List<String>,gallery:Boolean=false) {
        if(!options.photos)return
        var opened=false
        val visible=refs.filterNot{it in options.omitted}
        for(ref in visible) {
            currentCoroutineContext().ensureActive()
            if(options.reviewedPhotos?.contains(ref)==false || !app.photos.hasAlbumImage(ref)){missing++;continue}
            val photo=app.photos.decode(ref,if(options.compact)720 else 1344)
            if(photo==null){missing++;continue}
            try {
                begin()
                if(!opened && gallery && visible.size>1){put("<aside>");opened=true}
                image(photo)
                pictures++
            } finally {photo.recycle()}
        }
        if(opened) put("</aside>")
    }
    private fun prose(visible:String,styles:List<InkRun> = emptyList()) {
        if(visible.isBlank())return
        begin()
        val body=visible.trim('\n','\r')
        // Only pre-masked text reaches the renderer. Styling never indexes
        // the original, even if a private name crosses several styled runs.
        if(styles.isEmpty()) {
            put("<p>"+android.text.TextUtils.htmlEncode(body)+"</p>")
            return
        }
        val offset=visible.indexOf(body)
        put("<p>")
        var at=0
        for(style in styles.clipInk(offset,offset+body.length)) {
            put(android.text.TextUtils.htmlEncode(body.substring(at,style.from)))
            put("<span style='"+style.css()+"'>"+android.text.TextUtils.htmlEncode(body.substring(style.from,style.until))+"</span>")
            at=style.until
        }
        put(android.text.TextUtils.htmlEncode(body.substring(at))+"</p>")
    }
    private fun conversation(messages: List<ChatLine>) {
        if (!options.chats) return
        begin()
        put("<section>")
        for (line in redaction.maskChat(messages).anonymousChat()) {
            put(if (line.mine) "<p class='me'>" else "<p>")
            put(android.text.TextUtils.htmlEncode(line.text) + "</p>")
        }
        put("</section>")
    }

    suspend fun record(row:RevisitRecord) {
        val date=if(options.dates) row.source.date.format(dayLabel).html()+"　" else ""
        heading="<article><time>"+date+row.source.type.html()+"</time>"
        val diary=row.diary
        val excerpt=options.excerpts[row.source.key]
        if(excerpt!=null){
            val selected=row.selectedProse(excerpt,redaction)
            prose(selected.text,selected.styles)
        } else if(diary==null) {
            prose(redaction.mask(row.excerpt))
            for (chat in row.moment?.dialogue.orEmpty().thoughtChats()) conversation(chat.messages)
            pictures(row.photos,true)
        } else {
            val layout=diary.storyLayout() ?: return
            val pieces=layout.pieces()
            val paragraphs=layout.shareableParagraphs(pieces) ?: return
            val visible=redaction.maskParagraphs(paragraphs)
            val ink=diary.lettering.inkRuns()
            var part=0
            var original=0
            for(piece in pieces){
                currentCoroutineContext().ensureActive()
                when(piece) {
                    is DiaryPiece.Prose -> {
                        val text=paragraphs[part]
                        val length=piece.end-piece.start
                        val styles=if(length==text.length)ink.clipInk(original,original+length) else emptyList()
                        val masked=visible[part]
                        prose(masked.text,masked.visibleInk(styles))
                        part++
                        original+=length
                    }
                    is DiaryPiece.Photo -> pictures(listOf(layout.photos[piece.index]))
                    is DiaryPiece.Gallery -> pictures(piece.refs,true)
                    is DiaryPiece.Moment -> if(options.includes(piece)){
                        if(piece.text.isNotBlank()){
                            begin()
                            put("<blockquote><b>"+piece.label.html()+"</b>"+piece.text.html()+"</blockquote>")
                        }
                        pictures(piece.refs.filterNot{it in layout.voices.values},true)
                    }
                    is DiaryPiece.Conversation -> conversation(piece.messages)
                }
            }
        }
        if(heading.isEmpty())put("</article>")
        if(file.length()>limit)throw LargeStory()
    }
    fun end(){
        if(records==0)throw EmptyStory()
        put("""<footer><a href="#top">↑　回到开头</a></footer></body></html>""")
    }
}

// Stream into the app's private share cache. No external resources or original file URIs.
internal suspend fun DiaryApplication.storyHtml(rows:List<RevisitRecord>,options:StoryOptions,
    topicTitle:String?=null):StoryFile=storyHtml(StorySource(rows,options,topicTitle))

internal suspend fun DiaryApplication.storyHtml(source:StorySource):StoryFile {
    var temporary:File?=null
    try {
        return withContext(Dispatchers.IO) {
            val rows=source.rows
            val options=source.options
            val topicTitle=source.title
            val sourceVersion=source.version(photos)
            val selected=rows.filterNot{it.source.key in options.excluded}
            val effective=if(options.photos && options.quotes && options.omitted.isNotEmpty()){
                val hidden=photos.storyPhotoChoices(rows,options).hiddenPhotos(options.omitted)
                options.copy(omitted=hidden)
            } else options
            val dir=File(cacheDir,"story-cards").apply{mkdirs()}
            dir.clearExpiredCards()
            val file=File.createTempFile("diary-",".html",dir)
            temporary=file
            val content=file.outputStream().buffered().use {out->
                val writer=StoryWriter(this@storyHtml,out,file,effective)
                writer.start(topicTitle?.ifBlank{"生活片段"} ?: when(selected.firstOrNull()?.source?.type){
                    "碎碎念"->"一则碎碎念";"吃喝"->"吃喝手记";else->"一篇日记"
                },topicTitle!=null)
                for(row in selected){ensureActive();writer.record(row)}
                writer.end()
                writer
            }
            if(file.length()>limit)throw LargeStory()
            StoryFile(file,content.records,content.pictures,content.missing,selected.size-content.records,
                sourceVersion=sourceVersion)
        }
    } catch(t:Throwable){temporary?.delete();throw t}
}
