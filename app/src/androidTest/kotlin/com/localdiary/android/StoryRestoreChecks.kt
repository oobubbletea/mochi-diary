package com.localdiary.android

import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.os.Parcel
import androidx.core.content.FileProvider
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import com.localdiary.android.data.DiaryEntry
import com.localdiary.android.data.Thought
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID
import kotlinx.coroutines.*

// Exercise both saved-state boundaries without starting a real picker or sharing diary content.
internal fun Instrumentation.verifyStoryRestore() = runBlocking {
    val app=targetContext.applicationContext as DiaryApplication
    val refs=mutableListOf<String>()
    try {
        repeat(2) { context.assets.open("sample-coffee.png").use { refs+=app.photos.importOriginal(it) } }
        val entry=DiaryEntry("first",20_000L,0L,"","在小巷喝咖啡",listOf(0),photos=listOf(refs.first()))
        val omitted=entry.copy(id="second",markdown="",photos=listOf(refs.last()))
        val story=app.storyHtml(revisitRecords(listOf(entry,omitted),emptyList()),
            StoryOptions(omitted=setOf(refs.last()),maskedWords="小巷"),"小巷的回忆")
        try {
            val expected=story.file.readBytes()
            val html=expected.decodeToString()
            check("小巷" !in html && "在＊＊喝咖啡" in html && "<title>＊＊的回忆</title>" in html)
            check(story.records==1 && story.photos==1 && story.skipped==1 && story.missing==0)
            val parcel=Parcel.obtain()
            val saved=try {
                parcel.writeBundle(story.previewState())
                check(parcel.dataSize()<2048)
                parcel.setDataPosition(0)
                checkNotNull(parcel.readBundle())
            } finally { parcel.recycle() }
            check(app.restoreStory(Bundle(saved).apply{putString("name","../other.html")})==null)
            val changed=checkNotNull(app.restoreStory(Bundle(saved).apply{putLong("bytes",story.bytes+1)}))
            check(!changed.available() && runCatching { app.sendStory(changed) }.isFailure)
            val restored=checkNotNull(app.restoreStory(saved))
            check(restored.available() && restored.skipped==1 && !restored.shared)
            check(restored.file.readBytes().contentEquals(expected))
            val shared=checkNotNull(app.restoreStory(Bundle(saved).apply{putBoolean("shared",true)}))
            shared.discard()
            check(restored.available())
            val output=File.createTempFile("check-story-",".html",story.file.parentFile)
            try {
                val uri=FileProvider.getUriForFile(app,app.packageName+".cards",output)
                withContext(Dispatchers.Main) {
                    val state=SavedStateHandle()
                    val owner=ViewModelStore()
                    val export=ViewModelProvider(owner, object : ViewModelProvider.Factory {
                        override fun <T : ViewModel> create(modelClass: Class<T>): T =
                            requireNotNull(modelClass.cast(DocumentExport(app,state)))
                    })[DocumentExport::class.java]
                    suspend fun request(discard:Boolean)=coroutineScope {
                        val launched=CompletableDeferred<Intent>()
                        val listener=launch { export.openWhenReady { launched.complete(it) } }
                        try {
                            export.saveFile("小记.html","text/html",restored.file)
                            if(discard)restored.discard()
                            val intent=withTimeout(10_000){launched.await()}
                            check(intent.action==Intent.ACTION_CREATE_DOCUMENT && intent.type=="text/html")
                        } finally { listener.cancelAndJoin() }
                    }
                    try {
                        request(discard=false)
                        export.finish(null)
                        withTimeout(10_000){while(export.busy)delay(10)}
                        check(restored.available())
                        check(state.get<String>("pickerFile") == null && state.get<String>("pickerDigest") == null)
                        // The picker may stay open through recreation. Refuse any swapped
                        // copy even if the replacement happens to have the same length.
                        request(discard=false)
                        val cached = File(app.cacheDir, "pending-prints/" + checkNotNull(state.get<String>("pickerFile")))
                        check(cached.length() == expected.size.toLong())
                        cached.writeBytes(expected.copyOf().apply { this[10] = (this[10].toInt() xor 1).toByte() })
                        export.finish(uri)
                        withTimeout(10_000){while(export.busy)delay(10)}
                        check(output.length()==0L && !cached.exists() && restored.available())
                        // Never overwrite a non-empty file returned instead of a new document.
                        request(discard=false)
                        output.writeText("之前保存的页面")
                        export.finish(uri)
                        withTimeout(10_000){while(export.busy)delay(10)}
                        check(output.readText()=="之前保存的页面")
                        output.writeBytes(byteArrayOf())
                        val wrongKey=SavedStateHandle(mapOf("pickerFile" to "../story-cards/" + output.name))
                        val invalid=DocumentExport(app, wrongKey)
                        check(!invalid.busy)
                        invalid.finish(null)
                        check(output.exists())
                        request(discard=true)
                        val snapshot=state.keys().associateWith { state.get<Any?>(it) }
                        // Simulate the old Activity being destroyed behind the system picker.
                        owner.clear()
                        val resumed=DocumentExport(app,SavedStateHandle(snapshot))
                        check(resumed.busy)
                        resumed.finish(uri)
                        withTimeout(10_000){while(resumed.busy)delay(10)}
                    } finally { owner.clear() }
                }
                check(!restored.available() && !restored.file.exists())
                check(output.readBytes().contentEquals(expected))
            } finally { output.delete() }
        } finally { story.discard() }
        checkStoryExclusions(app,refs)
    } finally { refs.forEach(app.photos::remove) }
}

private suspend fun checkStoryExclusions(app:DiaryApplication,refs:MutableList<String>) {
    val original=refs[0]
    val copy=refs[1]
    fun sample(color:Int):String {
        val image=Bitmap.createBitmap(48,48,Bitmap.Config.ARGB_8888)
        val bytes=ByteArrayOutputStream()
        try {
            image.eraseColor(color)
            check(image.compress(Bitmap.CompressFormat.PNG,100,bytes))
        } finally { image.recycle() }
        return app.photos.importOriginal(bytes.toByteArray().inputStream()).also { refs+=it }
    }
    val other=sample(android.graphics.Color.GREEN)
    val unmatched=sample(android.graphics.Color.BLUE)
    val moment=Thought("source",0L,"UTC","不公开的留言",photos=listOf(other,original),placeName="定位字段")
    val layout=DiaryPhotoLayout(listOf("散步"),emptyList()).insertMoment(0,0,"18:07",
        "写进正文的地名\n"+moment.text,listOf(copy,unmatched),UUID.randomUUID(),sourceId=moment.id)
    val diary=DiaryEntry("quoted",20_000L,0L,"",layout.body,layout.offsets,photos=layout.photos)
    val rows=revisitRecords(listOf(diary),listOf(moment))
    val exclude=StoryOptions(excluded=setOf("thought/source"))
    val quote=layout.pieces().filterIsInstance<DiaryPiece.Moment>().single()
    check(!exclude.includes(quote.copy(sourceId=null)) && !StoryOptions(quotes=false).includes(quote))
    check(StoryOptions().includes(quote.copy(sourceId=null)))
    check(StoryOptions(excluded=setOf("food/source")).includes(quote.copy(sourceId="different")))
    check(!StoryOptions(excluded=setOf("food/source")).includes(quote.copy(label="吃喝")))
    check(app.photos.storyPhotoChoices(rows,exclude).isEmpty())
    val topic=app.storyHtml(rows,exclude)
    try {
        val text=topic.file.readText()
        check(topic.photos==0 && topic.records==1 && topic.skipped==0)
        check("散步" in text && moment.text !in text && "写进正文的地名" !in text && "data:image/jpeg" !in text)
    } finally { topic.discard() }
    val alone=app.storyHtml(revisitRecords(listOf(diary),emptyList()),StoryOptions(dates=false))
    try {
        val text=alone.file.readText()
        check(alone.photos==2 && moment.text in text && "写进正文的地名" in text)
        check("18:07" !in text && "定位字段" !in text)
    } finally { alone.discard() }
    val choices=app.photos.storyPhotoChoices(rows,StoryOptions())
    check(choices.single{it.ref==original}.copies==setOf(original,copy))
    check(choices.hiddenPhotos(setOf(original))==setOf(original,copy,unmatched))
    check(choices.hiddenPhotos(setOf(other))==setOf(other,unmatched))
    for((omitted,count) in listOf(original to 1,copy to 1,other to 2)){
        val page=app.storyHtml(rows,StoryOptions(omitted=setOf(omitted)))
        try { check(page.photos==count && "定位字段" !in page.file.readText()) }
        finally { page.discard() }
    }
}
