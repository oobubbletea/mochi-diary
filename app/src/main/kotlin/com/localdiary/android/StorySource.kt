package com.localdiary.android

import android.util.Base64
import com.localdiary.android.data.LocalPhotos
import java.security.MessageDigest
import kotlinx.coroutines.*

internal val RevisitRecord.storyDeleted get()=diary?.deletedAt!=null || moment?.deletedAt!=null

// A preview represents one selection at one point in time. IDs alone cannot
// distinguish an edited entry from the version that was reviewed.
internal class StorySource(
    val rows:List<RevisitRecord>,settings:StoryOptions,val title:String?,private val owner:String=""
) {
    val options=if(rows.none{it.storyDeleted})settings else
        settings.copy(excluded=settings.excluded+rows.filter{it.storyDeleted}.map{it.source.key})

    suspend fun matches(story:StoryFile,photos:LocalPhotos):Boolean=withContext(Dispatchers.IO) {
        try {story.available() && story.sourceVersion!=null && story.sourceVersion==version(photos)}
        catch(e:CancellationException){throw e}
        catch(_:Exception){false}
    }

    // Stream the digest so large topics never need a second joined body.
    // Only the digest is added to the preview's saved state.
    suspend fun version(photos:LocalPhotos):String {
        val hash=MessageDigest.getInstance("SHA-256")
        fun add(value:String){
            val bytes=value.toByteArray()
            hash.update(bytes.size.toString().toByteArray())
            hash.update(':'.code.toByte())
            hash.update(bytes)
        }
        // Older previews may include a differently grouped phone number.
        if(options.maskedWords.isNotBlank())add("share-mask-v4")
        add(owner)
        add(if(title==null)"single" else "topic/"+title)
        add(options.maskedWords)
        add("${options.dates}/${options.photos}/${options.chats}/${options.quotes}/${options.compact}")
        for(row in rows){
            currentCoroutineContext().ensureActive()
            if(row.source.key in options.excluded)continue
            add("record")
            add(row.source.key)
            add(row.source.type)
            options.excerpts[row.source.key]?.let { cut->
                add("excerpt/"+cut.version)
                add(cut.ranges.joinToString(","))
            }
            if(options.dates)add(row.source.date.toString())
            val diary=row.diary
            add(diary?.markdown ?: row.source.body)
            row.moment?.dialogue?.takeIf(String::isNotEmpty)?.let { add(it) }
            if(diary!=null){
                add(diary.lettering)
                add(diary.photoOffsets.joinToString(","))
                if(options.quotes && "<!-- diary-moment:" in diary.markdown){
                    for(piece in diary.storyLayout()?.pieces().orEmpty())
                        if(piece is DiaryPiece.Moment)add("quote/"+options.includes(piece))
                }
            }
            if(options.photos)for((i,ref) in (diary?.photos ?: row.photos).withIndex()){
                if(ref in options.omitted || options.reviewedPhotos?.contains(ref)==false)continue
                // Imported originals are immutable. Also notice a vanished
                // attachment before the record list has been refreshed.
                val file=runCatching{photos.original(ref)}.getOrNull()
                add("photo/"+i)
                add(ref)
                add("${file?.length()}/${file?.lastModified()}")
            }
        }
        return Base64.encodeToString(hash.digest(),Base64.NO_WRAP)
    }
}
