package com.localdiary.android

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.localdiary.android.data.*
import java.time.*
import kotlinx.coroutines.*

import java.security.MessageDigest

@Composable
internal fun photoRemoval(session: EditorSession, selected: () -> List<String>, host: SnackbarHostState,
                          disabled: Boolean, details: ThoughtDetails?, update: (List<String>) -> Unit): (String) -> Unit {
    session.UndoMessage(host, disabled) { edit ->
        if (edit !is PendingEdit.Photo) return@UndoMessage
        val current = selected().toMutableList()
        if (edit.ref in current) return@UndoMessage
        if (edit.replacement == null) current.add(edit.index.coerceIn(0, current.size), edit.ref)
        else {
            val index = current.indexOf(edit.replacement)
            if (index < 0) return@UndoMessage
            current[index] = edit.ref
            details?.replaceSource?.invoke(edit.replacement, edit.ref)
        }
        update(current)
    }
    return { ref ->
        // Two taps can arrive before Compose has replaced the previous callback.
        val current = selected()
        val index = current.indexOf(ref)
        if (!disabled && index >= 0) {
            session.offer(PendingEdit.Photo(index, ref))
            update(current.toMutableList().apply { removeAt(index) })
        }
    }
}

// Use file size to narrow down candidates, then compare exact content. No gallery index is retained.
internal fun duplicatePhotos(photos:LocalPhotos, existing:List<String>, incoming:List<String>):Set<Int> {
    val lengths=mutableMapOf<String,Long>()
    fun length(ref:String) = lengths.getOrPut(ref) {
        runCatching {
            if(ref.startsWith("content:")) photos.context.contentResolver
                .openAssetFileDescriptor(android.net.Uri.parse(ref),"r")?.use { it.length } ?: -1L
            else photos.readableFile(ref).length()
        }.getOrDefault(-1L)
    }
    val hashes=mutableMapOf<String,List<Byte>?>()
    fun digest(ref:String) = hashes.getOrPut(ref) {
        runCatching {
            val hash=MessageDigest.getInstance("SHA-256")
            photos.open(ref)?.use { input ->
                val buf=ByteArray(65536)
                while(true) {
                    val n=input.read(buf)
                    if(n<0) break
                    hash.update(buf,0,n)
                }
                hash.digest().toList()
            }
        }.getOrNull()
    }
    val seen=existing.toMutableList()
    return incoming.indices.filterTo(mutableSetOf()) { i ->
        val ref=incoming[i]
        val duplicate=seen.any { old ->
            ref==old || ((length(ref)<0 || length(old)<0 || length(ref)==length(old)) &&
                digest(ref)?.let { it==digest(old) }==true)
        }
        if(!duplicate) seen+=ref
        duplicate
    }
}

@Composable
internal fun DuplicateReview(photos:LocalPhotos, existing:List<String>, incoming:List<String>,
                            done:()->Unit, add:(List<String>)->Unit, mixed:Boolean=false) {
    val duplicates by produceState<Set<Int>?>(null,existing,incoming) {
        value=withContext(Dispatchers.IO) { duplicatePhotos(photos,existing,incoming) }
    }
    fun finish(keep:List<String>) {
        done()
        incoming.filterNot { it in keep }.forEach(photos::releasePickerAccess)
        if(keep.isNotEmpty()) add(keep)
    }
    val repeated=duplicates
    if(repeated==null) {
        var waiting by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) { delay(350); waiting=true }
        if(waiting) JournalPrompt({finish(emptyList())},title={Text(if(mixed)"正在核对附件" else "正在核对照片")},text={LinearProgressIndicator()},
            confirmButton={ TextButton({finish(emptyList())}){Text("取消")} })
        return
    }
    if(repeated.isEmpty()) {
        LaunchedEffect(incoming) { finish(incoming) }
        return
    }
    val title = if (mixed) "有 ${repeated.size} 项重复了" else "有 ${repeated.size} 张照片重复了"
    JournalFormSheet(title, { finish(emptyList()) }, actions={}) {
        DuplicatePhotoChoices(photos, incoming, repeated, mixed, ::finish)
    }
}

@Composable
internal fun DuplicatePhotoChoices(photos: LocalPhotos, incoming: List<String>, repeated: Set<Int>, mixed:Boolean=false, finish: (List<String>) -> Unit) {
    val fresh = incoming.filterIndexed { index, _ -> index !in repeated }
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        LazyRow(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            items(repeated.toList()) { i -> PhotoThumbnail(photos,incoming[i],Modifier.size(96.dp).clip(journalFieldShape)) }
        }
        if (fresh.isEmpty()) PanelButton("取消添加",JournalIcons.Close) { finish(emptyList()) }
        else PanelButton(if(mixed)"只添加另外 ${fresh.size} 项" else "只添加另外 ${fresh.size} 张",JournalIcons.Check) { finish(fresh) }
        TextButton({ finish(incoming) }, Modifier.fillMaxWidth()) { Text("仍然全部添加") }
    }
}

@Composable
internal fun DiaryDirectory(pieces:List<DiaryPiece>,layout:DiaryPhotoLayout,photos:LocalPhotos,
                           close:()->Unit, jump:(Int)->Unit) {
    val sections=pieces.withIndex().filterNot { it.value is DiaryPiece.Prose }
    JournalFormSheet("日记目录",close,fullPage=sections.size>5,actions={}) {
        LazyColumn(Modifier.weight(1f,fill=false),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            itemsIndexed(sections) { n,(index,piece) ->
                val ref=when(piece) {
                    is DiaryPiece.Photo -> layout.photos[piece.index]
                    is DiaryPiece.Gallery -> piece.refs.firstOrNull()
                    else -> null
                }
                val kind by produceState<MediaKind?>(null,ref) {
                    if(ref!=null) value=withContext(Dispatchers.IO) { runCatching { inspectMedia(photos.readableFile(ref))?.kind }.getOrNull() }
                }
                val title=when(piece) {
                    is DiaryPiece.Conversation -> piece.partnerName.ifBlank { "对话" }
                    is DiaryPiece.Gallery -> "一组照片 · ${piece.refs.size} 张"
                    is DiaryPiece.Moment -> piece.clock+"  "+piece.label
                    else -> kind?.label ?: "照片"
                }
                val hint=when(piece) {
                    is DiaryPiece.Conversation -> piece.messages.firstOrNull()?.text
                    is DiaryPiece.Moment -> piece.text
                    else -> (pieces.getOrNull(index+1) as? DiaryPiece.Prose)?.let { layout.runs[it.run].substring(it.start,it.end) }
                }
                Row(Modifier.fillMaxWidth().clip(personalCard).background(CardPaper).clickable { jump(index) }.padding(14.dp),
                    verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                    QuietText((n+1).toString().padStart(2,'0'))
                    if(ref!=null && kind!=MediaKind.Audio && kind!=MediaKind.Video) {
                        PhotoThumbnail(photos,ref,Modifier.size(42.dp).clip(RoundedCornerShape(9.dp)))
                    } else JournalIcon(when {
                        piece is DiaryPiece.Conversation->JournalIcons.Conversation
                        piece is DiaryPiece.Moment->if(piece.label=="吃喝") JournalIcons.Cup else JournalIcons.Thoughts
                        kind==MediaKind.Audio->JournalIcons.Audio
                        else->JournalIcons.Video
                    }, null,Modifier.size(30.dp))
                    Column(Modifier.weight(1f)) {
                        Text(title,style=MaterialTheme.typography.titleSmall,maxLines=1,overflow=TextOverflow.Ellipsis)
                        if(!hint.isNullOrBlank()) Text(hint.trim(),style=MaterialTheme.typography.bodySmall,color=SecondaryInk,maxLines=1,overflow=TextOverflow.Ellipsis)
                    }
                    if(ref in layout.voices || (piece is DiaryPiece.Gallery && piece.refs.any { it in layout.voices }))
                        JournalIcon(JournalIcons.Microphone,"有配音",Modifier.size(18.dp))
                }
            }
        }
    }
}
