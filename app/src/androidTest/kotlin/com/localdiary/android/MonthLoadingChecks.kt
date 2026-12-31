package com.localdiary.android

import android.app.Instrumentation
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.media.ExifInterface
import com.localdiary.android.data.DiaryEntry
import com.localdiary.android.data.LocalPhotos
import com.localdiary.android.data.Thought
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import java.util.UUID
import kotlinx.coroutines.*

// Synthetic originals only. The address book, diary database and library are never opened.
internal fun Instrumentation.verifyMonthLoading() = runBlocking {
    val dir=File(targetContext.cacheDir,"month-"+UUID.randomUUID()).apply { check(mkdir()) }
    val files=LocalPhotos(object:ContextWrapper(targetContext){
        override fun getFilesDir()=dir
        override fun getCacheDir()=dir
        override fun getSharedPreferences(name:String,mode:Int)=super.getSharedPreferences(dir.name,mode)
    })
    try {
        val fixture=File(dir,"sample.jpg")
        val bitmap=Bitmap.createBitmap(72,48,Bitmap.Config.ARGB_8888)
        try {
            bitmap.eraseColor(0xff8ab3ce.toInt())
            fixture.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.JPEG,90,it)) }
        } finally {bitmap.recycle()}
        val plain=fixture.readBytes()
        fun image(time:String?=null):String {
            if(time==null)return plain.inputStream().use { files.importOriginal(it) }
            fixture.writeBytes(plain)
            ExifInterface(fixture.path).apply {
                setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL,time)
                saveAttributes()
            }
            return fixture.inputStream().use { files.importOriginal(it) }
        }
        fun day(number:Int)=LocalDate.of(2026,12,number)
        fun timestamp(number:Int,time:String)=day(number).atTime(LocalTime.parse(time))
            .toInstant(ZoneOffset.UTC).toEpochMilli()
        fun moment(id:String,number:Int,time:String,vararg refs:String)=CalendarRecord.Moment(
            Thought(id,timestamp(number,time),"UTC","雨过天晴",photos=refs.toList()))
        fun diary(id:String,number:Int,layout:DiaryPhotoLayout)=CalendarRecord.Diary(
            DiaryEntry(id,day(number).toEpochDay(),timestamp(number,"10:15"),"",layout.body,
                layout.offsets,photos=layout.photos),ZoneOffset.UTC)

        val missing=UUID.randomUUID().toString()
        val broken=UUID.randomUUID().toString()
        val voice=UUID.randomUUID().toString()
        val shared=image()
        files.original(broken).writeBytes(byteArrayOf(0x01,0x02,0x03))
        files.original(voice).writeText("voice attachment")
        val invalid=moment("unreadable",31,"18:00",broken,missing)
        val owner=diary("first-owner",4,DiaryPhotoLayout(listOf("",DiaryPhotoLayout.voiceMarker,""),listOf(shared,voice)))
        val later=image("2027:01:02 10:15:00")
        val earlier=image("2026:11:06 10:15:00")
        val afternoon=image("2026:11:05 14:24:00")
        val a=image()
        val b=image()
        val c=image()
        val morning=image()
        val middle=image()
        val attachments=listOf(later,a,afternoon,shared,missing,b,earlier)
        val top=diary("many",30,DiaryPhotoLayout(List(attachments.size+1){""},attachments))
        // The original input order assigns ownership before date sorting.
        // The latest calendar day has no valid files. One valid day spans
        // non-adjacent rows, including a second occurrence of the same ref.
        val rows=listOf(owner,invalid,top,moment("middle",19,"15:00",middle,shared),
            moment("other",30,"10:15",a,c),moment("morning",30,"07:01",morning))
        val firstDay=listOf(morning,earlier,a,b,c,later,afternoon)
        val expected=dayPhotos(rows,files).sortedWith(compareByDescending<DayPhoto>{it.source.day}.thenBy{it.order})
        check(expected.map{it.ref}==firstDay+middle+shared){"Unexpected month fixture order"}
        val snapshots=mutableListOf<List<DayPhoto>>()
        val result=monthPhotos(rows,files){batch->
            check(batch==expected.take(batch.size)){"Month progress is not a prefix"}
            check(batch.size>=snapshots.lastOrNull().orEmpty().size)
            if(batch.isNotEmpty() && batch.size<expected.size){
                check(batch.last().source.day!=expected[batch.size].source.day){"Split day in month progress"}
            }
            snapshots.add(batch)
        }
        check(result==expected)
        check(snapshots.first{it.isNotEmpty()}.map{it.ref}==firstDay){"First complete day was delayed or mutated"}
        check(result.single{it.ref==shared}.let{it.source.sourceKey==owner.sourceKey && it.voice==voice})
        check(result.single{it.ref==a}.source.sourceKey==top.sourceKey)
        check(result.none{it.ref==broken || it.ref==missing || it.ref==voice})
        // In the main gallery and a person's album a voice recording is
        // attached to its picture, never a separate tile or another owner's.
        val original=owner.albumPictures { true }.single()
        check(original.ref==shared && original.voice==voice)
        val otherTop=top.albumPictures { it==shared }.single()
        check(otherTop.voice==null && otherTop.source!=original.source)
        val otherVoice=UUID.randomUUID().toString()
        val reused=diary("second-owner",4,DiaryPhotoLayout(listOf("",DiaryPhotoLayout.voiceMarker,""),listOf(shared,otherVoice)))
        val duplicate=reused.albumPictures { true }.single()
        val album=listOf(original,duplicate)
        check(galleryDay(album,original).single().voice==voice)
        check(galleryDay(album,duplicate).single().voice==otherVoice)
        check(monthPhotos(listOf(invalid),files){check(it.isEmpty())}.isEmpty())
        check(monthPhotos(emptyList(),files){check(it.isEmpty())}.isEmpty())

        // Cancel exactly while the first usable page is being delivered.
        // No sleeps, timing assumptions or reads of real user records.
        withTimeout(10_000L) {
            val delivered=CompletableDeferred<Unit>()
            var finished=false
            val job=launch {
                monthPhotos(rows,files) { batch->
                    if(batch.isNotEmpty()){
                        check(delivered.complete(Unit))
                        awaitCancellation()
                    }
                }
                finished=true
            }
            delivered.await()
            job.cancelAndJoin()
            check(job.isCancelled && !finished)
        }

        // Equal bytes in different records still need that owner's keys.
        val stamp=files.original(a).photoKey()
        check(files.albumNote(a,setOf(stamp)) && files.albumNote(b,setOf(stamp)))
        check(!files.albumNote(shared,emptySet()))
        check(!files.albumNote(a,setOf(files.original(a).length().toString()+":different")))
        check(!files.albumNote(later,setOf(stamp)) && !files.albumNote(missing,setOf(stamp)))
    } finally {
        targetContext.deleteSharedPreferences(dir.name)
        dir.deleteRecursively()
    }
}
