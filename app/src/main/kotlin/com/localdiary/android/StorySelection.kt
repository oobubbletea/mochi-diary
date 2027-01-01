package com.localdiary.android

import com.localdiary.android.data.DiaryEntry
import com.localdiary.android.data.LocalPhotos
import kotlinx.coroutines.*

// An old or damaged speaker index makes the reader treat the entire chat
// as prose. Never let its raw roster, labels or messages into a share file.
private val unresolvedBlock=Regex("""<!--\s*/?diary-(?:chat|moment|gallery|voice)\b""")
internal fun String.shareableProse():String? {
    if("<!--" !in this)return this
    val plain=conversationPattern.replace(this,"")
    // A truncated block or a photo cutting through a delimiter is ambiguous.
    // Skip this diary instead of publishing a fragment or its attachments.
    return plain.takeUnless{unresolvedBlock.containsMatchIn(it)}
}

// Invalid offsets make it impossible to separate a quote's photos from the
// rest of the entry. Skip the entry rather than guessing their ownership.
internal fun DiaryEntry.storyLayout()=try {
    DiaryPhotoLayout.from(markdown,photos,photoOffsets)
} catch(_:IllegalArgumentException){null}

internal fun DiaryPhotoLayout.shareableParagraphs(pieces:List<DiaryPiece>):List<String>? {
    val parts=pieces.filterIsInstance<DiaryPiece.Prose>().map { piece ->
        runs[piece.run].substring(piece.start,piece.end).shareableProse() ?: return null
    }
    // A damaged import can split both comment delimiters across photo offsets.
    // Neither half contains a marker on its own. Reject the whole entry before
    // writing any of its text or offering its attachments for selection.
    if (parts.size>1 && parts.any { '<' in it } && unresolvedBlock.containsMatchIn(parts.joinToString(""))) return null
    return parts
}

// A topic can contain both a moment and a diary quoting a snapshot of it.
internal fun StoryOptions.includes(quote:DiaryPiece.Moment):Boolean {
    if(!quotes)return false
    val id=quote.sourceId
    // A whole snapshot of a cropped moment would republish its hidden sentences.
    fun hidden(key:String)=key in excluded || key in excerpts
    if(id!=null)return !hidden("thought/$id") && !hidden("food/$id")
    // Older snapshots have no source ID. Avoid including a possible copy of an excluded row.
    val prefix=if(quote.label=="吃喝")"food/" else "thought/"
    return excluded.none{it.startsWith(prefix)} && excerpts.keys.none{it.startsWith(prefix)}
}

// Keep only keys and decisions. A newly linked record needs an explicit
// selection, while a removed one can still have a snapshot in a listed diary.
internal fun Map<String,Boolean>.setStoryRows(recordKeys:Collection<String>,selected:Boolean)=
    HashMap(this).apply{for(key in recordKeys)put(key,selected)}

internal fun Map<String,Boolean>.storyExclusions(rows:List<RevisitRecord>):Set<String> {
    // A formerly selected source that has left the topic must not reappear
    // via a snapshot in a remaining diary, even after selecting all again.
    val hidden=keys.toMutableSet()
    for(row in rows){
        val key=row.source.key
        if(this[key]==true && !row.storyDeleted)hidden.remove(key) else hidden.add(key)
    }
    return hidden
}

internal data class StoryPhotoChoice(val ref:String,val copies:Set<String>,val uncertainSources:List<String> = emptyList()) {
    // A quote can group multiple identical originals into one checkbox. Hiding
    // that quote later must not silently select any part of the former group.
    fun updateOmissions(omitted:Collection<String>, selected:Boolean):ArrayList<String> {
        val hidden=omitted.toMutableSet()
        if(selected)hidden.removeAll(copies) else hidden.addAll(copies)
        return ArrayList(hidden)
    }
}

internal fun List<StoryPhotoChoice>.hiddenPhotos(omitted:Set<String>):Set<String> {
    if(omitted.isEmpty())return emptySet()
    val hidden=omitted.toMutableSet()
    for(choice in this)if(choice.copies.any{it in omitted})hidden+=choice.copies
    for(choice in this)if(choice.uncertainSources.any{it in hidden})hidden+=choice.copies
    return hidden
}

// Freeze the list the user actually saw. Files missing during selection may be
// readable again by the time the writer runs, even with an unchanged record.
internal class StoryPhotoSelection(available:List<StoryPhotoChoice>,omitted:Collection<String>) {
    val hidden=available.hiddenPhotos(omitted.toSet())
    val choices=available.filterNot{it.uncertainSources.any{source->source in hidden}}
    val includedCount=choices.count{it.ref !in hidden}
    val included by lazy { choices.filterNot{it.ref in hidden}.flatMapTo(mutableSetOf<String>()){it.copies} }
    fun forPreview(options:StoryOptions)=options.copy(omitted=hidden+options.omitted,
        reviewedPhotos=included)
}

// The topic picker is also the last review before generating the file. Do not
// use diaryPreview(): it includes private speaker names, scenes and quote times.
internal class StoryRowReview(private val options:StoryOptions) {
    private val mask=ShareTextMask(options.maskedWords)

    fun body(record:RevisitRecord):String {
        options.excerpts[record.source.key]?.let {
            return try{record.selectedProse(it,mask).text}catch(_:StaleStoryExcerpt){"原文已变，请重新选段"}
        }
        val diary=record.diary ?: return buildList {
            add(mask.mask(record.excerpt))
            if (options.chats) for (chat in record.moment?.dialogue.orEmpty().thoughtChats())
                mask.maskChat(chat.messages).anonymousChat().forEach { add(it.text) }
        }.filter(String::isNotBlank).joinToString(" ")
        val layout=diary.storyLayout() ?: return ""
        val pieces=layout.pieces()
        val paragraphs=layout.shareableParagraphs(pieces) ?: return ""
        val prose=mask.maskParagraphs(paragraphs).iterator()
        return buildList {
            for(piece in pieces)when(piece){
                is DiaryPiece.Prose -> add(prose.next().text)
                is DiaryPiece.Moment -> if(options.includes(piece))add(mask.mask(piece.text))
                is DiaryPiece.Conversation -> if(options.chats)
                    mask.maskChat(piece.messages).anonymousChat().forEach{add(it.text)}
                else -> Unit
            }
        }.filter{it.isNotBlank()}.joinToString(" ").trim()
    }
}

// The editor can insert a subset of a moment's photos. Indices and local file IDs
// can both change, so only group verified originals/copies from the same source.
internal suspend fun LocalPhotos.storyPhotoChoices(rows:List<RevisitRecord>,options:StoryOptions)=withContext(Dispatchers.IO){
    val selected=rows.filterNot{it.source.key in options.excluded || it.source.key in options.excerpts}
    if(selected.isEmpty())return@withContext emptyList<StoryPhotoChoice>()
    val sources=selected.mapNotNull{it.moment}.associateBy{it.id}
    val visible=linkedSetOf<String>()
    val aliases=mutableMapOf<String,MutableSet<String>>()
    val snapshots=mutableMapOf<String,MutableSet<String>>()
    val uncertain=mutableMapOf<String,List<String>>()
    val keys=mutableMapOf<String,String?>()
    fun key(ref:String):String?=keys.getOrPut(ref){
        runCatching{original(ref).takeIf{it.isFile}?.photoKey()}.getOrNull()
    }
    for(row in rows){
        ensureActive()
        val active=row.source.key !in options.excluded && row.source.key !in options.excerpts
        if(!active && !options.quotes)continue
        val diary=row.diary
        val blocked=mutableSetOf<String>()
        if(diary!=null && diary.photos.isNotEmpty()){
            val layout=diary.storyLayout() ?: continue
            val pieces=if ("<!--" in diary.markdown) layout.pieces() else emptyList()
            if (pieces.isNotEmpty() && layout.shareableParagraphs(pieces)==null) continue
            for(quote in pieces.filterIsInstance<DiaryPiece.Moment>()){
                if(!options.includes(quote)){
                    blocked+=quote.refs
                    continue
                }
                // Keep links across topic filters. Deselecting a diary must not
                // unhide its photo when a different diary quotes the same source.
                if(quote.sourceId!=null && quote.refs.isNotEmpty())
                    snapshots.getOrPut(quote.sourceId){linkedSetOf()}.addAll(quote.refs)
                if(!active)continue
                val source=quote.sourceId?.let(sources::get)
                val candidates=source?.photos ?: if(quote.sourceId==null)
                    sources.values.filter{it.isFood==(quote.label=="吃喝")}.flatMap{it.photos} else emptyList()
                if(candidates.isEmpty())continue
                for(copy in quote.refs){
                    ensureActive()
                    if(!hasAlbumImage(copy))continue
                    val stamp=if(source==null)null else key(copy)
                    val matches=if(stamp==null)emptyList() else {
                        val length=original(copy).length()
                        candidates.filter { ref->
                            ensureActive()
                            runCatching{original(ref).length()==length}.getOrDefault(false) && key(ref)==stamp
                        }
                    }
                    if(matches.isEmpty()){
                        // The original may have been cropped or replaced since insertion.
                        uncertain[copy]=candidates
                    } else {
                        val group=aliases.getOrPut(matches.first()){matches.toMutableSet()}
                        group.add(copy)
                        matches.forEach{aliases[it]=group}
                        aliases[copy]=group
                    }
                }
            }
        }
        if(active)visible+=row.photos.filterNot{it in blocked}
    }
    // The original moment may have been deleted, edited or left out of this
    // topic. Group its surviving snapshots only on an exact file match.
    for(siblings in snapshots.values){
        if(siblings.size<2 || siblings.none{it in visible})continue
        val bySize=siblings.groupBy{ref->
            ensureActive()
            runCatching{original(ref).length()}.getOrDefault(0L)
        }
        for((size,refs) in bySize){
            if(size<=0 || refs.size<2 || refs.none{it in visible})continue
            for((stamp,copies) in refs.groupBy{ensureActive();key(it)}){
                if(stamp==null || copies.size<2)continue
                val first=copies.firstOrNull{it in visible && hasAlbumImage(it)} ?: continue
                val group=aliases[first] ?: linkedSetOf(first)
                group.addAll(copies)
                copies.forEach{aliases[it]=group}
            }
        }
    }
    visible.mapNotNull { ref->
        ensureActive()
        val group=aliases[ref] ?: setOf(ref)
        if(ref!=group.first() || !hasAlbumImage(ref))null
        else StoryPhotoChoice(ref,group,uncertain[ref].orEmpty())
    }
}
