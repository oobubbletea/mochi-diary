package com.localdiary.android

import android.app.Instrumentation
import android.content.ContextWrapper
import android.os.Bundle
import android.os.Parcel
import com.localdiary.android.data.DiaryEntry
import com.localdiary.android.data.Thought
import java.io.File
import java.util.UUID
import kotlinx.coroutines.runBlocking

// Isolated originals and HTML. No library records, chooser or document picker.
internal fun Instrumentation.verifyStorySource()=runBlocking {
    val dir=File(targetContext.cacheDir,"story-check-"+UUID.randomUUID()).apply{check(mkdirs())}
    val prefs=mutableSetOf<String>()
    val isolated=object:ContextWrapper(targetContext){
        override fun getFilesDir()=dir
        override fun getCacheDir()=dir
        override fun getSharedPreferences(name:String,mode:Int)=
            super.getSharedPreferences((dir.name+name).also{prefs.add(it)},mode)
    }
    val app=Instrumentation.newApplication(DiaryApplication::class.java,isolated) as DiaryApplication
    try {
        fun photo()=context.assets.open("sample-coffee.png").use{app.photos.importOriginal(it)}
        val original=photo()
        val copy=photo()
        val replacement=photo()
        val note=Thought("coffee",1000,"UTC","旧事私语",photos=listOf(original))
        val ignored=Thought("unused",2000,"UTC","另一个故事")
        val block=DiaryPhotoLayout(listOf("在东街散步"),emptyList()).insertMoment(0,5,"17:37",
            note.text,listOf(copy),UUID.randomUUID(),sourceId=note.id)
        val page=DiaryEntry("walk",20000,0,"",block.body,block.offsets,photos=block.photos)
        fun rows(diary:DiaryEntry=page,moment:Thought?=note,other:Thought=ignored)=
            revisitRecords(listOf(diary),listOfNotNull(moment,other))
        val initial=StoryChoiceIndex(rows(),"weekend").initial()
            .afterPhotoScan(app.photos.storyPhotoChoices(rows(),StoryOptions()))
        val form=initial.copy(title="周末",words="东街",dates=false,
            picked=initial.picked.setStoryRows(listOf("thought/unused"),selected=false))
        suspend fun source(records:List<RevisitRecord> = rows(),choice:StoryChoices=form,topic:String="weekend"):StorySource {
            val index=StoryChoiceIndex(records,topic)
            val excluded=choice.picked.storyExclusions(records)
            val photos=app.photos.storyPhotoChoices(records,StoryOptions(quotes=choice.quotes,excluded=excluded))
            val reviewed=choice.afterPhotoScan(photos)
            val selected=StoryPhotoSelection(photos,reviewed.hidden(index,photos))
            return StorySource(records,reviewed.options(excluded,selected),reviewed.title,index.owner)
        }
        // A saved attachment ID can outlive its local file. Re-selecting the
        // topic after that file comes back must not add it to the HTML.
        val late=UUID.randomUUID().toString()
        val pending=note.copy(id="late",photos=listOf(original,late))
        val lateRows=revisitRecords(emptyList(),listOf(pending))
        val lateIndex=StoryChoiceIndex(lateRows,"weekend")
        val first=lateIndex.initial().afterPhotoScan(app.photos.storyPhotoChoices(lateRows,StoryOptions()))
        val incomplete=app.storyHtml(source(lateRows,first))
        try { check(incomplete.photos==1 && incomplete.missing==1) } finally { incomplete.discard() }
        app.photos.original(original).copyTo(app.photos.original(late))
        val none=first.copy(picked=first.picked.setStoryRows(lateIndex.records,false)).afterPhotoScan(emptyList())
        val all=none.copy(picked=none.picked.setStoryRows(lateIndex.records,true))
        val rescanned=app.storyHtml(source(lateRows,all))
        try { check(rescanned.photos==1 && rescanned.missing==0) } finally { rescanned.discard() }
        val restoredPhoto=app.photos.storyPhotoChoices(lateRows,StoryOptions()).single{it.ref==late}
        val explicit=app.storyHtml(source(lateRows,all.toggle(restoredPhoto,true)))
        try { check(explicit.photos==2) } finally { explicit.discard() }
        val before=source()
        val story=app.storyHtml(before)
        try {
            val html=story.file.readText()
            check("旧事私语" in html && "在＊＊散步" in html && story.photos==2 && story.records==2)
            val parcel=Parcel.obtain()
            val state=try {
                parcel.writeBundle(story.previewState())
                check(parcel.dataSize()<2048)
                parcel.setDataPosition(0)
                checkNotNull(parcel.readBundle())
            } finally {parcel.recycle()}
            val restored=checkNotNull(app.restoreStory(state))
            check(source().matches(restored,app.photos))
            val legacy=checkNotNull(app.restoreStory(Bundle(state).apply{remove("sourceVersion")}))
            check(!before.matches(legacy,app.photos))
            check(source(rows(other=ignored.copy(text="不分享的记录改动"))).matches(restored,app.photos))
            check(!source(topic="different").matches(restored,app.photos))
            check(!source(choice=form.copy(words="东街、旧事私语")).matches(restored,app.photos))
            check(!source(choice=form.copy(quotes=false)).matches(restored,app.photos))
            val edit=page.copy(markdown=page.markdown.replace("散步","见面"))
            check(!source(rows(diary=edit)).matches(restored,app.photos))
            check(!source(rows(moment=note.copy(text="换了内容"))).matches(restored,app.photos))
            check(!source(rows(moment=note.copy(photos=listOf(replacement)))).matches(restored,app.photos))

            // Removed, or already marked deleted while the topic still links
            // to it. Neither the text nor its copied photo may resurface.
            for(records in listOf(rows(moment=null),rows(moment=note.copy(deletedAt=3000)))){
                val next=source(records)
                check("thought/coffee" in next.options.excluded && !next.matches(restored,app.photos))
                val refreshed=app.storyHtml(next)
                try {
                    val text=refreshed.file.readText()
                    check("在＊＊散步" in text && "旧事私语" !in text && "data:image/jpeg" !in text)
                    check(refreshed.photos==0 && refreshed.records==1)
                } finally {refreshed.discard()}
            }
            app.photos.remove(original)
            check(restored.available() && !before.matches(restored,app.photos))
            check(story.file.readText()==html)
        } finally {story.discard()}
    } finally {
        prefs.forEach{targetContext.deleteSharedPreferences(it)}
        dir.deleteRecursively()
    }
}
