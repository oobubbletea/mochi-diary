package com.localdiary.android

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.util.BitSet
import java.util.UUID

// All privacy decisions travel together. Losing the mask while preserving the
// selected records would be worse than asking for a fresh review.
internal data class StoryChoices(
    val picked:Map<String,Boolean>,
    val knownPhotos:Set<String>,
    val omitted:Set<String> = emptySet(),
    val title:String="",val words:String="",
    val dates:Boolean=true,val chats:Boolean=false,val quotes:Boolean=true,
    val images:Boolean=true,val compact:Boolean=false,val unavailable:Boolean=false,
    // Candidates for the first scan only. Never persist them as reviewed
    // photos if the process dies while the scanner is still running.
    private val initialPhotoRefs:Set<String> = emptySet(),
    val excerpts:Map<String,StoryExcerpt> = emptyMap()
) {
    fun afterPhotoScan(available:List<StoryPhotoChoice>):StoryChoices {
        if(initialPhotoRefs.isEmpty())return this
        val seen=available.flatMapTo(hashSetOf()){it.copies}
        seen.retainAll(initialPhotoRefs)
        // Consume the initial defaults even if no files could be opened.
        return copy(knownPhotos=seen,initialPhotoRefs=emptySet())
    }

    fun toggle(choice:StoryPhotoChoice,selected:Boolean)=copy(
        knownPhotos=if(knownPhotos.containsAll(choice.copies))knownPhotos else knownPhotos+choice.copies,
        omitted=choice.updateOmissions(omitted,selected).toSet())

    // Include only this group of verified copies, even if a record temporarily
    // left the topic or quotes are turned back on. A changed snapshot cannot
    // be shared independently of its possible originals.
    fun onlyPhoto(index:StoryChoiceIndex,choice:StoryPhotoChoice):StoryChoices {
        if(choice.uncertainSources.isNotEmpty() || choice.ref !in index.photos)return this
        return copy(knownPhotos=choice.copies,omitted=(omitted+index.photos+knownPhotos)-choice.copies)
    }

    fun hidden(index:StoryChoiceIndex,available:List<StoryPhotoChoice>?=null):Set<String> {
        if(knownPhotos===index.photos)return omitted
        if(available==null)return omitted+(index.photos-knownPhotos)
        // Let the writer count missing files. An unavailable attachment is
        // outside reviewedPhotos already, not a deliberate omission.
        val hidden=omitted.toMutableSet()
        for(choice in available)if(!knownPhotos.containsAll(choice.copies))hidden+=choice.copies
        return hidden
    }

    fun options(excluded:Set<String>,selection:StoryPhotoSelection):StoryOptions {
        check(!unavailable)
        return selection.forPreview(StoryOptions(dates=dates,photos=images,chats=chats,
            quotes=quotes,compact=compact,maskedWords=words,excluded=excluded,excerpts=excerpts))
    }
}

// Single-photo undo is deliberately limited to this live selection. A stale
// action must never bring back a photo that the user unchecked afterwards.
internal class StoryPhotoUndo(before:StoryChoices,after:StoryChoices) {
    private val known=before.knownPhotos
    private val omitted=before.omitted
    private val expectedKnown=after.knownPhotos
    private val expectedOmitted=after.omitted

    fun restore(current:StoryChoices):StoryChoices? {
        if(current.unavailable || current.knownPhotos!==expectedKnown || current.omitted!==expectedOmitted)return null
        return current.copy(knownPhotos=known,omitted=omitted)
    }
}

// Stable order for a cold restore, independent of the topic's display order.
// Only identifiers go into the fingerprint. No entries or photos are retained.
internal class StoryChoiceIndex(rows:List<RevisitRecord>,topicId:String?) {
    private val single=topicId==null
    val owner=if(single)"record/"+versionOf(rows.singleOrNull()?.source?.key.orEmpty())
        else "topic/"+versionOf(topicId.orEmpty())
    val records=rows.mapTo(sortedSetOf()){it.source.key}
    val photos=rows.flatMapTo(sortedSetOf()){it.photos}
    val fingerprint by lazy {
        versionOf(buildString {
            append("v2/").append(owner).append('/').append(records.size).append('/')
            for(key in records)append(key.length).append(':').append(key)
            for(ref in photos)append(ref.length).append(':').append(ref)
        })
    }

    fun initial()=StoryChoices(records.associateWith{true},emptySet(),initialPhotoRefs=photos)
    fun review()=StoryChoices(records.associateWith{single},emptySet(),dates=false,quotes=false,images=false)
}

private const val maxPayload=32*1024
private val unavailable=StoryChoices(emptyMap(),emptySet(),dates=false,quotes=false,images=false,unavailable=true)

// Two bits per record and per attachment. A missing decision is different
// from a deliberate exclusion: the latter also suppresses surviving quotes.
private fun StoryChoiceIndex.pack(state:StoryChoices):ByteArray? {
    if(state.unavailable || state.title.length.toLong()+state.words.length>8192 ||
        records.size.toLong()+photos.size>maxPayload*4)return null
    val bytes=ByteArrayOutputStream()
    DataOutputStream(bytes).use { out->
        out.writeUTF(fingerprint)
        out.writeUTF(state.title)
        out.writeUTF(state.words)
        out.writeBoolean(state.dates)
        out.writeBoolean(state.chats)
        out.writeBoolean(state.quotes)
        out.writeBoolean(state.images)
        out.writeBoolean(state.compact)
        out.writeInt(state.excerpts.size)
        for((key,cut) in state.excerpts){
            if(key.length>8192 || cut.ranges.size>maxPayload/8 || bytes.size()>maxPayload)return null
            out.writeUTF(key)
            out.writeUTF(cut.version)
            out.writeInt(cut.ranges.size)
            for(range in cut.ranges){
                out.writeInt(range.first)
                out.writeInt(range.last)
            }
        }
        // Keep off-list choices too. Removing an excluded source must not
        // republish copies of it when the remaining topic is selected.
        val extra=state.picked.filterKeys{it !in records}
        val refs=(state.knownPhotos-photos)+(state.omitted-photos)
        if(extra.size+refs.size>maxPayload/4)return null
        out.writeInt(extra.size)
        for((key,selected) in extra){
            if(key.length>8192 || bytes.size()>maxPayload)return null
            out.writeUTF(key)
            out.writeBoolean(selected)
        }
        out.writeInt(refs.size)
        for(ref in refs){
            if(ref.length>8192 || bytes.size()>maxPayload)return null
            out.writeUTF(ref)
            out.writeBoolean(ref in state.knownPhotos)
            out.writeBoolean(ref in state.omitted)
        }
        val bits=BitSet()
        var bit=0
        for(key in records){
            bits[bit++]=key in state.picked
            bits[bit++]=state.picked[key]==true
        }
        for(ref in photos){
            bits[bit++]=ref in state.knownPhotos
            bits[bit++]=ref in state.omitted
        }
        out.write(bits.toByteArray())
    }
    return if(bytes.size()<=maxPayload)bytes.toByteArray() else null
}

private fun StoryChoiceIndex.unpack(bytes:ByteArray):StoryChoices=bytes.inputStream().buffered().let { stream->
    java.io.DataInputStream(stream).use { input->
        require(input.readUTF()==fingerprint)
        val title=input.readUTF()
        val words=input.readUTF()
        val dates=input.readBoolean()
        val chats=input.readBoolean()
        val quotes=input.readBoolean()
        val images=input.readBoolean()
        val compact=input.readBoolean()
        val excerpts=mutableMapOf<String,StoryExcerpt>()
        repeat(input.readInt().also{require(it in 0..maxPayload/8)}){
            val key=input.readUTF()
            val version=input.readUTF()
            val count=input.readInt().also {require(it in 1..maxPayload/8)}
            excerpts[key]=StoryExcerpt(version,List(count){input.readInt()..input.readInt()})
        }
        val picked=hashMapOf<String,Boolean>()
        val known=hashSetOf<String>()
        val omitted=hashSetOf<String>()
        repeat(input.readInt().also{require(it in 0..maxPayload/4)}){
            picked[input.readUTF()]=input.readBoolean()
        }
        repeat(input.readInt().also{require(it in 0..maxPayload/4)}){
            val ref=input.readUTF()
            if(input.readBoolean())known+=ref
            if(input.readBoolean())omitted+=ref
        }
        val bits=BitSet.valueOf(input.readBytes())
        var bit=0
        for(key in records){
            if(bits[bit])picked[key]=bits[bit+1]
            bit+=2
        }
        for(ref in photos){
            if(bits[bit++])known+=ref
            if(bits[bit++])omitted+=ref
        }
        StoryChoices(picked,known,omitted,title,words,dates,chats,quotes,images,compact,excerpts=excerpts)
    }
}

internal class StoryChoiceStore:ViewModel(){
    private val retained=linkedMapOf<String,Pair<String,StoryChoices>>()

    fun save(index:StoryChoiceIndex,state:StoryChoices)=Bundle().apply {
        val token=UUID.randomUUID().toString()
        retained[token]=index.owner to state
        if(retained.size>4)retained.remove(retained.keys.first())
        putString("token",token)
        putString("owner",index.owner)
        index.pack(state)?.let { bytes->
            putByteArray("choices",bytes)
            putString("version",bytes.inputStream().contentHash())
        }
    }

    fun restore(index:StoryChoiceIndex,saved:Bundle):StoryChoices {
        return try {
            if(saved.getString("owner")!=index.owner)return unavailable
            val token=saved.getString("token") ?: return unavailable
            retained[token]?.takeIf{it.first==index.owner}?.let{return it.second}
            val bytes=saved.getByteArray("choices") ?: return unavailable
            if(bytes.size>maxPayload || bytes.inputStream().contentHash()!=saved.getString("version"))return unavailable
            index.unpack(bytes)
        } catch(_:Exception){unavailable}
    }
}

@Composable internal fun rememberStoryChoices(index:StoryChoiceIndex):MutableState<StoryChoices>{
    val activity=LocalActivity.current as ComponentActivity
    val store=remember(activity){ViewModelProvider(activity)[StoryChoiceStore::class.java]}
    val saver=remember(store,index){
        Saver<StoryChoices,Bundle>(save={store.save(index,it)},restore={store.restore(index,it)})
    }
    return rememberSaveable(stateSaver=saver){mutableStateOf(index.initial())}
}
