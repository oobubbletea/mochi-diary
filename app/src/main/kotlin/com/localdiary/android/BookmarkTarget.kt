package com.localdiary.android

import androidx.compose.foundation.border
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.relocation.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import com.localdiary.android.data.DiaryEntry
import com.localdiary.android.data.Keepsake

internal val LocalOpenPhotoSource=staticCompositionLocalOf<((String,Boolean,String)->Unit)?> { null }

// Newest first. A saved excerpt can outlive the sentence it came from.
internal fun DiaryEntry.flashbackFocus(saved: List<Keepsake>): SearchFocus? {
    val owner = "diary/$id"
    return saved.firstNotNullOfOrNull { item ->
        if (item.kind=="favorite" && item.title=="文字" && item.recordKeys.singleOrNull()==owner && item.note.isNotBlank())
            bookmarkTarget(item.title,item.note,null)
        else null
    }
}

// Resolve against the current layout. A moved message keeps its id even when edited.
internal fun DiaryEntry.bookmarkTarget(title:String, note:String, ref:String?):SearchFocus? {
    val layout=DiaryPhotoLayout.from(markdown,photos,photoOffsets)
    // The pager indexes photos, not their attached recordings. Standalone audio keeps its own ref.
    val target = if (ref == null) null else layout.voices.entries.firstOrNull { it.value == ref }?.key ?: ref
    val chat=if(title=="对话")conversationPattern.find(note)?.groupValues?.get(1) else null
    val snippet=if(title=="文字")note.trim() else ""
    for((index,piece) in layout.readablePieces().withIndex()) {
        val hit=when(piece) {
            is DiaryPiece.Photo -> layout.photos[piece.index] == target
            is DiaryPiece.Moment -> target != null && target in piece.refs
            is DiaryPiece.Gallery -> target != null && target in piece.refs
            is DiaryPiece.Conversation -> chat!=null && piece.id==chat
            else -> false
        }
        if(hit)return SearchFocus(index,0,"",bookmark=true,ref=target)
        if(snippet.isNotEmpty()) {
            val body=when(piece) {
                is DiaryPiece.Prose->layout.runs[piece.run].substring(piece.start,piece.end)
                is DiaryPiece.Moment->piece.text
                else->continue
            }
            val at=body.indexOf(snippet)
            if(at>=0)return SearchFocus(index,at,snippet,bookmark=true)
        }
    }
    return null
}

internal fun Modifier.bookmarkArrival(active:Boolean):Modifier=if(!active)this else composed {
    val request=remember { BringIntoViewRequester() }
    var flash by androidx.compose.runtime.saveable.rememberSaveable {mutableStateOf(true)}
    LaunchedEffect(Unit) {
        if(!flash)return@LaunchedEffect
        withFrameNanos { }
        request.bringIntoView()
        kotlinx.coroutines.delay(1700)
        flash=false
    }
    val alpha by androidx.compose.animation.core.animateFloatAsState(if(flash).65f else 0f,label="收藏照片")
    bringIntoViewRequester(request).border(2.dp,Clay.copy(alpha=alpha),journalFieldShape)
}
