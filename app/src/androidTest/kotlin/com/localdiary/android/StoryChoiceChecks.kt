package com.localdiary.android

import android.app.Instrumentation
import android.os.Bundle
import android.os.Parcel
import java.time.LocalDate
import java.util.UUID

private fun Bundle.storyParcel(limit:Int):Bundle {
    val parcel=Parcel.obtain()
    try {
        parcel.writeBundle(this)
        check(parcel.dataSize()<limit){"Story choices took "+parcel.dataSize()+" bytes"}
        parcel.setDataPosition(0)
        return checkNotNull(parcel.readBundle())
    } finally {parcel.recycle()}
}

private fun StoryChoices.checkBlocked(rows:List<RevisitRecord>) {
    check(unavailable && !dates && !images && !chats && !quotes)
    check(picked.storyExclusions(rows).size==rows.size)
    check(runCatching{options(emptySet(),StoryPhotoSelection(emptyList(),emptyList()))}.isFailure)
}

// IDs only. No fixture files, database, picker, network or actual sharing.
internal fun Instrumentation.verifyStoryChoices(){
    val day=LocalDate.of(2026,12,29)
    fun sample(i:Int):RevisitRecord{
        val key="diary/"+UUID(1L,i.toLong())
        val source=PersonRecord(key,"日记",day,i.toLong(),"散步")
        return RevisitRecord(source,List(3){UUID(2L,3L*i+it).toString()},emptyList())
    }
    val rows=List(4096,::sample)
    val index=StoryChoiceIndex(rows,"周末")
    check(index.records.size==4096 && index.photos.size==12288)
    val selected=index.initial().afterPhotoScan(index.photos.map { StoryPhotoChoice(it,setOf(it)) }).copy(
        picked=rows.mapIndexed{i,row->row.source.key to (i%3!=0)}.toMap(),
        omitted=index.photos.filterIndexed{i,_->i%4!=0}.toSet(),
        title="散步日记🍊",words="小巷、花园路\n海边",dates=false,chats=true,quotes=false,compact=true)
    val store=StoryChoiceStore()
    val saved=store.save(index,selected).storyParcel(8192)
    val reordered=StoryChoiceIndex(rows.reversed().map{it.copy(photos=it.photos.reversed())},"周末")
    check(StoryChoiceStore().restore(reordered,saved)==selected)
    val wrong=StoryChoiceIndex(rows,"另一个专题")
    store.restore(wrong,saved).checkBlocked(rows)
    val corrupt=Bundle(saved).apply{
        val raw=checkNotNull(getByteArray("choices"))
        putByteArray("choices",raw.copyOf(raw.size-1))
    }
    StoryChoiceStore().restore(index,corrupt).checkBlocked(rows)
    StoryChoiceStore().restore(index,Bundle()).checkBlocked(rows)

    // Preserve the old decisions by ID over a rotation. A new record and
    // a new photo inside a selected record must both start unchecked.
    val added=sample(rows.size)
    val newRef=UUID(3L,1L).toString()
    val changed=rows.drop(2)+rows[1].copy(photos=rows[1].photos+newRef)+added
    val updated=StoryChoiceIndex(changed,"周末")
    val warm=store.restore(updated,saved)
    check(warm==selected && newRef in warm.hidden(updated))
    val excluded=warm.picked.storyExclusions(changed)
    check(added.source.key in excluded && rows.first().source.key in excluded && rows[1].source.key !in excluded)
    StoryChoiceStore().restore(updated,saved).checkBlocked(changed)
    val fresh=StoryChoiceStore().restore(updated,store.save(updated,warm).storyParcel(8192))
    check(fresh==warm)
    val newPhoto=StoryPhotoChoice(newRef,setOf(newRef))
    val before=fresh.options(excluded,StoryPhotoSelection(listOf(newPhoto),fresh.hidden(updated)))
    check(before.reviewedPhotos?.isEmpty()==true && before.maskedWords==selected.words)
    val all=fresh.picked.setStoryRows(updated.records,false).setStoryRows(updated.records,true)
    val chosen=fresh.toggle(newPhoto,selected=true).copy(picked=all)
    check(chosen.picked.storyExclusions(changed)==setOf(rows.first().source.key))
    check(newRef !in chosen.hidden(updated) && chosen.omitted==selected.omitted)
    val after=chosen.options(chosen.picked.storyExclusions(changed),
        StoryPhotoSelection(listOf(newPhoto),chosen.hidden(updated)))
    check(after.reviewedPhotos==setOf(newRef) && !after.dates && after.chats && !after.quotes && after.compact)

    // Oversize title/mask pairs stay in memory across configuration changes.
    // A cold restore may never return the normal all-selected default.
    val long=chosen.copy(words="花园路，海边🍊、".repeat(60000),title="周末".repeat(10000))
    val oversized=store.save(updated,long).storyParcel(1024)
    check(!oversized.containsKey("choices") && store.restore(updated,oversized)==long)
    val cold=StoryChoiceStore()
    val lost=cold.restore(updated,oversized)
    lost.checkBlocked(changed)
    StoryChoiceStore().restore(updated,cold.save(updated,lost).storyParcel(1024)).checkBlocked(changed)
    val restart=updated.review()
    check(!restart.unavailable && restart.picked.values.none{it} && restart.hidden(updated)==updated.photos)
    val single=StoryChoiceIndex(listOf(added),null)
    val one=single.review()
    check(one.picked[added.source.key]==true && !one.images && !one.chats && !one.quotes && !one.dates)
    check(one.hidden(single)==single.photos)
    cold.restore(single,saved).checkBlocked(listOf(added))

    // Returning to the same IDs cannot turn an empty first scan into an
    // all-selected one. Exercise retained and parcel-only restoration.
    val returned=added.photos.map { StoryPhotoChoice(it,setOf(it)) }
    val missing=single.initial().afterPhotoScan(emptyList())
    val snapshot=store.save(single,missing).storyParcel(1024)
    for(restored in listOf(missing,store.restore(single,snapshot),StoryChoiceStore().restore(single,snapshot))){
        val rescanned=restored.afterPhotoScan(returned)
        check(rescanned.hidden(single,returned)==single.photos)
        val manual=rescanned.toggle(returned.first(),true).afterPhotoScan(returned)
        check(manual.hidden(single,returned)==single.photos-returned.first().ref)
    }
    check(single.initial().afterPhotoScan(returned).hidden(single,returned).isEmpty())
    check(single.review().afterPhotoScan(returned).hidden(single,returned)==single.photos)

    // A single visible thumbnail can represent originals and verified quoted
    // copies. The operation must not re-enable any unreviewed or hidden photo.
    val group=StoryPhotoChoice(added.photos.first(),added.photos.take(2).toSet())
    val uncertain=returned.last().copy(uncertainSources=listOf(group.ref))
    val mixed=listOf(group,uncertain)
    val base=single.initial().afterPhotoScan(mixed).copy(words="小舟",dates=false,compact=true)
    check(base.onlyPhoto(single,uncertain)===base)
    val oneGroup=base.onlyPhoto(single,group)
    val grouped=StoryPhotoSelection(mixed,oneGroup.hidden(single,mixed))
    check(grouped.includedCount==1 && grouped.choices.single{it.ref !in grouped.hidden}==group)
    check(uncertain.ref in grouped.hidden)
    val undo=StoryPhotoUndo(base,oneGroup)
    // The candidate original is still selected, so the unverified copy
    // stays available for review, but must not be checked automatically.
    check(grouped.choices==mixed && grouped.includedCount==1)
    check(undo.restore(oneGroup.copy(words="小舟、阿真",title="周末",dates=true))==
        base.copy(words="小舟、阿真",title="周末",dates=true))
    val manual=oneGroup.toggle(group,false)
    check(undo.restore(manual)==null && undo.restore(manual.toggle(group,true))==null)
    check(undo.restore(oneGroup.copy(unavailable=true))==null)
    val options=oneGroup.options(emptySet(),grouped)
    check(options.reviewedPhotos==group.copies && !options.dates && options.maskedWords=="小舟" && options.compact)
    check(StoryChoiceStore().restore(single,store.save(single,oneGroup).storyParcel(2048))==oneGroup)
    val subset=chosen.onlyPhoto(updated,newPhoto)
    check(subset.picked==chosen.picked && subset.knownPhotos==setOf(newRef))
    check(subset.hidden(index).containsAll(index.photos))
    check(StoryChoiceStore().restore(updated,store.save(updated,subset).storyParcel(8192))==subset)
}
