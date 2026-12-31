package com.localdiary.android

import android.app.Instrumentation
import android.os.Bundle
import android.os.Parcel
import androidx.room.Room
import androidx.room.withTransaction
import com.localdiary.android.data.*
import kotlinx.coroutines.runBlocking
import java.util.UUID

private fun Bundle.topicParcel(): Bundle {
    val p = Parcel.obtain()
    return try {
        p.writeBundle(this)
        check(p.dataSize() < 36 * 1024)
        p.setDataPosition(0)
        checkNotNull(p.readBundle(LinkEdits::class.java.classLoader))
    } finally { p.recycle() }
}

internal fun Instrumentation.verifyTopicSelection() = runBlocking {
    val available = List(4096) { "diary/" + UUID.randomUUID() }
    val initial = available.take(512)
    val selected = available.drop(512).reversed()
    val edits = LinkEdits.between(initial, selected)
    val store = LinkEditStore()
    val saved = store.save("topic/a", available, edits).topicParcel()
    check(LinkEditStore().restore("topic/a", available.reversed(), saved).applyTo(initial) == selected)
    val changed = listOf("diary/other") + available.drop(1)
    check(LinkEditStore().restore("topic/a", changed, saved).unavailable)
    check(store.restore("topic/b", available, saved).unavailable)
    check(store.restore("topic/a", changed, saved) == edits)
    val small = LinkEdits(listOf("diary/a", "thought/a"), listOf("food/c"))
    val smallBundle = store.save("topic/two", available, small).topicParcel()
    check(LinkEditStore().restore("topic/two", emptyList(), smallBundle) == small)
    check(small.checked(setOf("diary/a")).applyTo(listOf("food/c", "diary/latest")) ==
        listOf("diary/latest", "diary/a"))
    val enormous = LinkEdits(List(12000) { "food/$it" })
    val token = store.save("many", enormous.added, enormous).topicParcel()
    check(store.restore("many", emptyList(), token) == enormous)
    check(LinkEditStore().restore("many", emptyList(), token).unavailable)

    val db = Room.inMemoryDatabaseBuilder(targetContext, DiaryDatabase::class.java).build()
    try {
        val dao = db.keepsakes()
        val diary = DiaryEntry("shared", 1234, 1234, "", "冬日")
        val moment = Thought("shared", 1234, "UTC", "晚安")
        db.diaries().save(diary)
        db.thoughts().save(moment)
        val item=Keepsake("later","wish","去看海")
        val done=item.copy(completedAt=1_710_000_000_000L,epochDay=19791L)
        db.editCollection(null,item)
        db.updateWishDetail(item,done)
        val note="等到太阳出来，就去海边。".repeat(3000)
        val edited=item.copy(note=note,recordKeys=listOf("thought/shared"))
        db.editCollection(item,edited)
        val expected=done.copy(note=note,recordKeys=edited.recordKeys)
        check(dao.find(item.id)==expected)
        check(runCatching { db.editCollection(item,item.copy(title="旧标题")) }.isFailure)
        check(dao.find(item.id)==expected)
        val text=LongTextState(note)
        val textStore=LongTextStore()
        val owner="wish/"+item.id+"/note"
        val same=textStore.save(owner,text).topicParcel()
        check(LongTextStore().restore(owner,same,note).value==note)
        text.value=note+"今天出发"
        val changedNote=textStore.save(owner,text).topicParcel()
        check(LongTextStore().restore(owner,changedNote,note).unavailable)
        check(textStore.restore(owner,changedNote,note).value==note+"今天出发")
        val friend = Person("leaf", "小禾", excluded=listOf("diary/shared"))
        db.personal().save(friend)
        val picks = listOf("diary/shared", "thought/shared")
        db.linkPickedRecords(friend, picks, "提到")
        check(db.personal().person(friend.id)==friend.copy(mentions=picks,excluded=emptyList()))
        check(runCatching { db.linkPickedRecords(friend,picks,"见面") }.isFailure)
        check(db.personal().person(friend.id)?.meetings.orEmpty().isEmpty())
        db.personal().save(friend)
        val row = Keepsake("topic-a","topic","冬天", recordKeys=listOf("diary/shared"))
        db.editCollection(null, row)
        db.editCollection(null, row)
        // The same title can belong to several distinct topics. An old
        // pending copy, however, must never replace the saved row in the list.
        val old = PendingTopic(row.id, "旧名字", "grad")
        val first = PendingTopic("pending-1", row.title, "trip")
        val second = first.copy(id="pending-2",icon="cat")
        val options = TopicChoices(dao.snapshot(), listOf(old,first,second,first,old.copy(id=item.id)))
        check(options.pending==listOf(first,second))
        check(options.topics.map { it.id }==listOf(first.id,second.id,row.id))
        check(options.topics.last()==row && options.topics.all { it.title==row.title })
        val opening = TopicChanges(added=setOf(first.id,second.id),created=options.pending)
        check(options.results("diary/shared",opening,"冬天").first.map { it.id } ==
            listOf(second.id,first.id,row.id))
        val family = row.copy(id="longer",title="冬天的海风",recordKeys=emptyList())
        val short = family.copy(id="shorter",title="冬")
        val choices = TopicChoices(listOf(family,short,row), emptyList())
        val (exact, partial) = choices.results("diary/shared",TopicChanges(),"冬")
        check(exact == listOf(short) && partial == listOf(row,family))
        check(choices.results("diary/shared",TopicChanges(removed=setOf(row.id)),"").second.first()==family)
        val unlinked=TopicChanges(added=setOf(row.id)).toggle(options.topics.last(),"diary/shared")
        check(unlinked.added.isEmpty() && unlinked.removed==setOf(row.id))
        check(runCatching { db.editCollection(null, row.copy(title="覆盖")) }.isFailure)
        val other = Keepsake("topic-b","topic","另一份")
        dao.save(other)
        val batch = TopicChanges(added=setOf(row.id, other.id))
        check(runCatching { db.collectRecords(listOf("food/shared","diary/shared"), batch) }.isFailure)
        check(dao.find(other.id) == other && dao.find(row.id) == row)
        db.collectRecords(listOf("thought/shared","diary/shared","diary/shared"), batch)
        val merged = row.copy(recordKeys=listOf("diary/shared","thought/shared"))
        check(dao.find(row.id)==merged)
        // A title edit keeps links added since the editor was opened.
        db.editCollection(row,row.copy(note="海边"))
        val latest=merged.copy(note="海边")
        check(dao.find(row.id)==latest)
        check(runCatching { db.editCollection(row,row.copy(note="覆盖")) }.isFailure)
        check(db.trash().trashDiary("shared",12345)==1)
        val stale=expected.copy(recordKeys=expected.recordKeys+"diary/shared")
        check(runCatching { db.editCollection(expected,stale) }.isFailure)
        check(runCatching { db.updateWishDetail(expected,stale) }.isFailure)
        check(dao.find(item.id)==expected)
        db.recycle(expected)
        check(runCatching { db.editCollection(expected,expected.copy(title="恢复")) }.isFailure)
        check(dao.find(item.id)==null)
        check(runCatching { db.linkPickedRecords(friend,picks,"见面") }.isFailure)
        check(db.personal().person(friend.id)==friend)
        db.personal().remove(friend)
        check(runCatching { db.linkPickedRecords(friend,listOf("thought/shared"),"提到") }.isFailure)
        check(db.personal().person(friend.id)==null)
        db.editCollection(latest,latest.copy(title="原件在回收站"))
        check(dao.find(row.id)?.recordKeys == merged.recordKeys)
        val none=Keepsake("fresh","topic","新建")
        dao.save(none)
        check(runCatching { db.collectRecords(listOf("thought/shared","diary/shared"),TopicChanges(added=setOf(none.id))) }.isFailure)
        check(runCatching { db.editCollection(none,none.copy(recordKeys=merged.recordKeys)) }.isFailure)
        check(dao.find(none.id)==none)
        db.recycle(none)
        check(runCatching { db.editCollection(none,none.copy(title="复活")) }.isFailure)
        check(dao.find(none.id)==null)
        db.withTransaction {
            for(i in 0..809)db.diaries().save(diary.copy(id="bulk-$i"))
        }
        val bulk=(0..809).map{"diary/bulk-$it"}
        db.collectRecords(bulk,TopicChanges(added=setOf(other.id)))
        check(dao.find(other.id)?.recordKeys?.takeLast(bulk.size)==bulk)
    } finally { db.close() }
}
