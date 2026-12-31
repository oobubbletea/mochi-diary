package com.localdiary.android

import android.net.Uri
import com.localdiary.android.data.*
import java.io.*
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject

// Write only text and ZIP headers to a counting sink. Media is already compressed on most phones.
internal class BackupSizer : OutputStream() {
    var bytes=0L
    override fun write(value:Int){ bytes++ }
    override fun write(buffer:ByteArray,offset:Int,length:Int){bytes+=length}
}
internal class SizingZip(val sink:BackupSizer):ZipOutputStream(sink)

internal fun ZipOutputStream.attachment(path:String,file:File) {
    val length=file.length()
    require(file.isFile && length>0L && file.canRead()){"备份附件缺失或为空"}
    part(path){ stream->
        if(this is SizingZip)sink.bytes+=length
        else file.inputStream().use { check(it.copyTo(stream,65536)==length){"备份时附件发生变化，请重试"} }
    }
}

internal data class DraftExport(val rows:Map<String,*>,val missing:Int,val fingerprint:String?,val unreadable:Int=0)
internal data class BackupEstimate(val bytes:Long,val missing:Int,val fingerprint:String?,val unreadable:Int=0,
    val originals:OriginalGaps?=null)

internal fun draftGaps(missing:Int, unreadable:Int) = listOfNotNull(
    if (unreadable > 0) "$unreadable 份草稿" else null,
    if (missing > 0) "$missing 个草稿附件" else null
).joinToString("、")

internal fun LocalPhotos.draftAttachmentMissing(ref: String): Boolean {
    val file = try { readableFile(ref) } catch (_: IllegalArgumentException) { return true }
    return !file.isFile || file.length() == 0L
}

// Only the leading, placed attachments split the text. Tray and crop slots refer
// to the entire photo list, including the unplaced tail.
private fun JSONObject.retainDraftMedia(refs:List<String>, unavailable:Set<Int>) {
    val keep=refs.indices.filterNot{it in unavailable}
    val placed=attachedPhotos()
    val placedSlots=keep.takeWhile{it<placed.size}
    if(has("photoOffsets") && placedSlots.size!=placed.size){
        val body = optString("body")
        val layout=DiaryPhotoLayout.from(body,placed,photoOffsets())
        // When every photo in a block is missing, an invisible gallery or
        // photo-only quote would otherwise remain in the restored editor.
        val start = IntArray(layout.runs.size)
        val end = IntArray(layout.runs.size) { layout.runs[it].length }
        fun omitEmptyBlock(first: Int, from: Int, last: Int, after: Int) {
            if (first == last || (first until last).any { it !in unavailable }) return
            end[first] = from
            for (i in first + 1 until last) end[i] = 0
            start[last] = after
        }
        if ("<!-- diary-gallery:" in body || "<!-- diary-moment:" in body) {
            for (piece in layout.pieces()) when (piece) {
                is DiaryPiece.Gallery -> omitEmptyBlock(piece.firstRun, piece.from, piece.lastRun, piece.until)
                is DiaryPiece.Moment -> if (piece.text.isEmpty()) {
                    omitEmptyBlock(piece.firstRun, piece.from, piece.lastRun, piece.until)
                }
                else -> Unit
            }
        }
        // A broken voice pair leaves the surviving attachment on its own.
        val runs=layout.runs.mapIndexed { i, text ->
            if(i in 1 until placed.size && text==DiaryPhotoLayout.voiceMarker &&
                (i in unavailable || i-1 in unavailable)) "" else text.substring(start[i], end[i])
        }
        val cuts=layout.copy(runs=runs).offsets
        val offsets=placedSlots.map{cuts[it]}
        put("body",runs.joinToString(""))
        put("photoOffsets",JSONArray(offsets))
        optJSONArray("position")?.let { position ->
            val oldRun=position.optInt(0,-1)
            if(oldRun in runs.indices){
                val run=placedSlots.count{it<oldRun}
                val merged=(cuts.getOrNull(oldRun-1) ?: 0)-(offsets.getOrNull(run-1) ?: 0)
                val caret=(position.optInt(1)-start[oldRun]).coerceIn(0,runs[oldRun].length)
                position.put(0,run).put(1,merged+caret)
            }
        }
    }
    if(has("traySlots") || has("trayTail")){
        val newIndex=IntArray(refs.size){-1}
        keep.forEachIndexed{index,old->newIndex[old]=index}
        val slots=getJSONArray("traySlots")
        val tray=(0 until slots.length()).mapNotNull { i->
            newIndex[slots.getInt(i)].takeIf{it>=0}
        }
        val inTray=tray.toSet()
        require((placedSlots.size until keep.size).all{it in inTray}){"草稿照片托盘不完整"}
        if(tray.isEmpty()){
            remove("traySlots")
            remove("trayTail")
        } else {
            put("traySlots",JSONArray(tray))
            put("trayTail",keep.size-placedSlots.size)
        }
    }
    optJSONArray("cropKeys")?.let { keys->
        val remaining=keep.map{keys.optString(it)}
        if(remaining.any(String::isNotBlank))put("cropKeys",JSONArray(remaining)) else remove("cropKeys")
    }
    val source=if(has("source"))refs.indexOf(optString("source")) else optInt("sourceIndex",-1)
    if(source in refs.indices && source !in unavailable)put("source",refs[source]) else remove("source")
    remove("sourceIndex") // writeDraftArchive resolves it against the new order.
    put("photos",JSONArray(keep.map{refs[it]}))
}

// Work on serialized copies only. Preserve the text and the offsets for every surviving attachment.
internal fun prepareDraftExport(photos:LocalPhotos, snapshot:Map<String,*>):DraftExport {
    val rows = linkedMapOf<String, String>()
    val missing = sortedSetOf<String>()
    val skipped = JSONArray()
    val reduced = JSONArray()
    // A conversation and its editor have the same owner. Never export a partial
    // pair that might overwrite its intact counterpart during a later restore.
    for (key in snapshot.keys.map { it.removePrefix("chats/") }.toSortedSet()) {
        val raw = snapshot[key]
        val chat = snapshot["chats/$key"]
        val pair = readDraftPair(key, raw, chat)
        if (pair == null || (raw == null && chat == null)) {
            // Bind consent to the actual omitted contents, not only their count.
            skipped.put(versionOf(JSONArray().put(key).put(raw?.toString()).put(chat?.toString()).toString()))
            continue
        }
        val body = pair.body
        if (body != null) {
            val refs = body.strings("photos")
            val unavailable = refs.indices.filterTo(mutableSetOf()) { i ->
                val ref = refs[i]
                photos.draftAttachmentMissing(ref).also { if (it) missing.add(ref) }
            }
            rows[key] = if (unavailable.isEmpty()) raw as String else {
                // The same missing file can move between two drafts while the picker is open.
                // A previous decision only applies to these exact owners, edits and slots.
                reduced.put(versionOf(JSONArray().put(key).put(raw).put(chat).put(JSONArray(unavailable)).toString()))
                body.retainDraftMedia(refs, unavailable)
                body.toString()
            }
        }
        if (chat is String) rows["chats/$key"] = chat
    }
    val fingerprint = if (missing.isEmpty() && skipped.length() == 0) null else
        versionOf(JSONArray().put(JSONArray(missing)).put(skipped).put(reduced).toString())
    return DraftExport(rows, missing.size, fingerprint, skipped.length())
}

internal suspend fun estimateBackup(db:DiaryDatabase,photos:LocalPhotos,drafts:Map<String,*> = photos.draftPreferences.all):BackupEstimate =
    withContext(Dispatchers.IO) {
        val snapshot=prepareDraftExport(photos,drafts)
        val sink=BackupSizer()
        // Healthy estimates already walk every attachment. Only trace each
        // affected owner when that pass cannot finish.
        try {
            exportJournal(db,photos,sink,draftSnapshot=snapshot.rows,missingDraftMedia=snapshot.missing,unreadableDrafts=snapshot.unreadable)
            BackupEstimate(sink.bytes,snapshot.missing,snapshot.fingerprint,snapshot.unreadable)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val gaps = db.missingOriginals(photos) ?: throw e
            BackupEstimate(-1,snapshot.missing,snapshot.fingerprint,snapshot.unreadable,gaps)
        }
    }

internal data class BackupProgress(val bytes:Long,val total:Long,val verifying:Boolean=false) {
    val fraction get()=if(total>0L)(bytes.toDouble()/total).coerceIn(0.0,1.0).toFloat() else 0f
}

internal class BackupWriter(private val output:OutputStream,private val estimated:Long,
    private val job:Job?,private val update:(BackupProgress)->Unit):OutputStream(){
    var count=0L
        private set
    private var next=0L
    override fun write(value:Int) { job?.ensureActive(); output.write(value); advance(1) }
    override fun write(buffer:ByteArray,offset:Int,length:Int) {
        job?.ensureActive()
        output.write(buffer,offset,length)
        advance(length)
    }
    // Both the ZIP stream and the outer digest own a close path.
    private var closed = false
    override fun flush() { if (!closed) output.flush() }
    override fun close() {
        if (!closed) {
            closed = true
            output.close()
        }
    }
    private fun advance(n:Int){
        count+=n
        if(count>=next){
            next=count+262144L
            update(BackupProgress(count,estimated))
        }
    }
}

private val tempPattern=Regex("""journal-(check|import)-[0-9-]+\.zip""")
internal fun File.inactiveBackup():Boolean = tempPattern.matches(name) && !CacheUse.active(this)

// Only the private staging file is disposable. Never move or delete the original URI.
internal suspend fun <T> DiaryApplication.withBackupCopy(uri:Uri,checkOnly:Boolean,block:suspend (File,BackupHealth)->T):T =
    withContext(Dispatchers.IO) {
        val prefix=if(checkOnly)"journal-check-" else "journal-import-"
        val file=File.createTempFile(prefix,".zip",cacheDir)
        val claim = CacheUse(file)
        try {
            requireNotNull(contentResolver.openInputStream(uri)){"无法打开文件"}.use { input->
                val buffer=ByteArray(65536)
                val available=cacheDir.usableSpace-16L*1024*1024
                var copied=0L
                file.outputStream().use { out->
                    while(true) {
                        ensureActive()
                        val n=input.read(buffer)
                        if(n<0)break
                        copied+=n
                        if (copied > available) throw BackupTargetProblem("手机空间不足，请先清理空间")
                        out.write(buffer,0,n)
                    }
                }
            }
            val health=inspectBackup(file)
            block(file,health)
        } finally {
            file.delete()
            claim.close()
        }
    }

