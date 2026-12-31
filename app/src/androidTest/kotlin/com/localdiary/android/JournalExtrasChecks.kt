package com.localdiary.android

import android.app.Instrumentation
import android.content.*
import android.graphics.Bitmap
import androidx.room.Room
import androidx.room.withTransaction
import com.localdiary.android.data.*
import kotlinx.coroutines.runBlocking
import java.io.*
import java.time.*
import java.util.UUID
import java.util.zip.*
import org.json.JSONArray
import org.json.JSONObject

internal fun Instrumentation.verifyJournalExtras()=runBlocking {
    val token="extras-"+UUID.randomUUID()
    val dir=File(targetContext.cacheDir,token).apply{mkdirs()}
    val prefs=mutableSetOf<String>()
    val isolated=object:ContextWrapper(targetContext){
        override fun getFilesDir()=dir
        override fun getSharedPreferences(name:String,mode:Int):SharedPreferences {
            prefs.add(token+name)
            return super.getSharedPreferences(token+name,mode)
        }
    }
    val photos=LocalPhotos(isolated)
    val source=Room.inMemoryDatabaseBuilder(targetContext,DiaryDatabase::class.java).build()
    val target=Room.inMemoryDatabaseBuilder(targetContext,DiaryDatabase::class.java).build()
    fun image():String {
        val b=Bitmap.createBitmap(36,48,Bitmap.Config.ARGB_8888)
        b.eraseColor(0xff8d9eac.toInt())
        val data=ByteArrayOutputStream()
        b.compress(Bitmap.CompressFormat.PNG,100,data)
        b.recycle()
        return photos.importOriginal(data.toByteArray().inputStream())
    }
    try{
        verifyPartialDraftBackup(photos,source,target,dir,isolated.getSharedPreferences("partial-history",0))
        val photo=image()
        val literal="\n\n![照片 1](../photos/0.png)\n\n"
        val prose="🍧"+literal+"示例"
        val paths=listOf("photos/0.png")
        val linked=archiveLayout(prose+literal+"完",paths,listOf(prose.length))
        check(linked.runs==listOf(prose,"完"))
        check(archiveLayout(literal+"完",paths,emptyList()).runs==listOf("","完"))
        check(runCatching{archiveLayout(prose+literal,paths,listOf(1))}.isFailure)
        val day=LocalDate.of(2026,11,22)
        val stamp=day.plusDays(1).atTime(5,1).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val comment=RecordComment("one",ZonedDateTime.now().toString(),"后来又去了一次。")
        val original=DiaryEntry("journal",day.toEpochDay(),stamp,"","海边的傍晚。",photoOffsets=listOf(2),photos=listOf(photo),
            latitude=22.0,longitude=114.0,placeName="公园",comments=listOf(comment))
        val highlight=InkRun(1,4,Marked or Strong or Underlined or (3 shl 4))
        val styled=original.copy(lettering=listOf(highlight).encoded()).asVersion(12).applyTo(original)
        val layout=DiaryPhotoLayout.from(styled.markdown,styled.photos,styled.photoOffsets)
        val starts=layout.pieces().proseStarts()
        val passages=layout.readablePieces().filterIsInstance<DiaryPiece.Prose>().map {
            layout.styledProse(it,starts.getValue(it),styled.lettering.inkRuns())
        }
        check(passages.map { it.text } == listOf("海边","的傍晚。"))
        check(passages.map { it.spanStyles.single().let { s->s.start to s.end } } == listOf(1 to 2,0 to 2))
        check(passages.all { it.spanStyles.single().item == highlight.span() })
        var row=original
        source.diaries().save(row)
        check(row.readingRevision()!=row.copy(photoOffsets=listOf(1)).readingRevision())
        repeat(4){i->
            val next=if(i==3)row.copy(markdown="第四次修改",photos=emptyList(),photoOffsets=emptyList())
                else row.copy(markdown="海边的傍晚 $i")
            val expired=source.withTransaction {
                val obsolete=source.rememberPrior(row,next)
                source.diaries().save(next)
                obsolete
            }
            source.releasePast(photos,expired)
            row=next
        }
        val history=source.versions().list(row.id)
        check(history.size==3 && photos.original(photo).exists())
        val details=FoodDetails(FoodKind.Drink,"小店","抹茶","换燕麦奶","MilkTea",DrinkTemperature.LessIce,DrinkSugar.Three)
        val order=Thought("drink",stamp,"Asia/Shanghai","和小雨吃饭",true,details)
        source.thoughts().save(order)
        val index=RecordSearchIndex(listOf(row),emptyList(),listOf(order),emptyList())
        check(index.search("抹茶 三分糖 少冰 换燕麦奶").single().record.key=="food/drink")
        check(index.search("五分糖").isEmpty())
        check(lifeYear(2026,listOf(row),emptyList(),emptyList(),emptyList(),cutoff=6).nights==1)
        check(lifeYear(2026,listOf(row),emptyList(),emptyList(),emptyList(),cutoff=4).nights==0)
        check(placePrints(listOfNotNull(original.mapRecord(),original.mapRecord()),photos).size==1)
        val setting=isolated.getSharedPreferences("writing",0)
        val marks=isolated.getSharedPreferences("bookmarks",0)
        val backup=isolated.getSharedPreferences("backup-history",0)
        setting.edit().putInt("cutoff",6).apply()
        val mark="${row.readingRevision()},1,37,100"
        marks.edit().putString(row.id,mark).apply()
        val transparent=Bitmap.createBitmap(40,30,Bitmap.Config.ARGB_8888)
        transparent.setPixel(8,8,0xff889977.toInt())
        val shopArt=ShopDrawing("街角奶茶铺",transparent.stampData(),"")
        transparent.recycle()
        isolated.mergeDrawings(listOf(shopArt))
        isolated.mergeCityArt(mapOf("铜陵" to shopArt.host))
        val file=File(dir,"sample.zip")
        check(runCatching {writeCompleteBackup(source,photos,file.outputStream(),backup){byteArrayOf(0).inputStream()}}.isFailure)
        check(!backup.contains("lastCompleteExport"))
        writeCompleteBackup(source,photos,file.outputStream(),backup){file.inputStream()}
        val estimate=estimateBackup(source,photos,emptyMap<String,String>())
        check(estimate.missing==0 && kotlin.math.abs(estimate.bytes-file.length())<1024)
        val staleRef=UUID.randomUUID().toString()
        for(pair in listOf(listOf(photo,staleRef),listOf(staleRef,photo))){
            val marker=DiaryPhotoLayout.voiceMarker
            val voiceDraft=org.json.JSONObject().put("body","前"+marker+"后")
                .put("photos",org.json.JSONArray(pair+photo))
                .put("photoOffsets",org.json.JSONArray(listOf(1,1+marker.length,1+marker.length)))
            val snapshot=prepareDraftExport(photos,mapOf("new-diary/voice" to voiceDraft.toString()))
            val remaining=org.json.JSONObject(snapshot.rows.values.single() as String)
            check(remaining.getString("body")=="前后" && remaining.photoOffsets()==listOf(1,1))
            check(remaining.strings("photos")==listOf(photo,photo))
        }
        val draft=org.json.JSONObject().put("day",day.toEpochDay()).put("body","原文")
            .put("photos",org.json.JSONArray(listOf(staleRef,photo))).put("photoOffsets",org.json.JSONArray(listOf(0,2)))
            .put("moods",org.json.JSONArray()).toString()
        val drafts=mapOf("new-diary/qa" to draft)
        val reduced=prepareDraftExport(photos,drafts)
        check(missingDraftCount(photos, org.json.JSONObject(draft)) == reduced.missing)
        check(missingDraftCount(photos, org.json.JSONObject(reduced.rows.values.single() as String)) == 0)
        check(reduced.missing==1 && reduced.fingerprint!=null && drafts.values.single()==draft)
        check(org.json.JSONObject(reduced.rows.values.single() as String).photoOffsets()==listOf(2))
        val partial=File(dir,"partial.zip")
        val last=backup.getLong("lastCompleteExport",0)
        writeCompleteBackup(source,photos,partial.outputStream(),backup,draftSnapshot=reduced.rows,missingDraftMedia=reduced.missing){partial.inputStream()}
        check(backup.getLong("lastCompleteExport",0)==last)
        check(inspectBackup(partial).let{!it.full && it.missingDraftMedia==1})
        check(readJournal(target,photos,partial,false).drafts==1)
        ZipFile(partial).use { zip ->
            val group=org.json.JSONObject(zip.document("drafts.json")).getJSONObject("new-diary/qa")
            val body=group.getJSONObject("body")
            check(body.getString("body")=="原文" && body.photoOffsets()==listOf(2))
            check(zip.getEntry(body.strings("photos").single()).size>0)
        }
        val report=inspectBackup(file)
        check(report.full && report.versions==3 && report.attachments==1 && report.records==2)
        setting.edit().clear().apply()
        marks.edit().clear().apply()
        isolated.drinkArtPrefs().edit().clear().apply()
        isolated.cityArtPrefs().edit().clear().apply()
        val preview=readJournal(target,photos,file,false)
        check(isolated.cityArtPrefs().all.isEmpty())
        check(isolated.drinkArtPrefs().all.isEmpty())
        check(preview.hasReading && target.diaries().snapshot().isEmpty() && isolated.diaryCutoff()==4)
        readJournal(target,photos,file,true,restoreReading=true)
        check(isolated.writingSnapshot(emptyList()).checkedDrawings()==listOf(shopArt))
        check(isolated.cityArtPrefs().getString("铜陵",null)==shopArt.host)
        check(isolated.diaryCutoff()==6 && marks.getString(row.id,null)==mark)
        check(target.thoughts().find(order.id)==order)
        val prior=target.versions().list(row.id)
        check(prior.size==3 && prior.flatMap{it.photos}.distinct().size==1)
        val recovered=prior.last().photos.single()
        check(photos.original(recovered).isFile)
        val imported=checkNotNull(target.diaries().find(row.id))
        val chatOnly = DiaryDrafts(photos)
        chatOnly.saveConversation(imported.id, imported.epochDay,"pending",
            ChatDraft("小禾","书店",emptyList(),"还没写完",false))
        check(photos.hasUnfinishedEntry(imported.id))
        check(runCatching { target.replaceFromHistory(photos,imported,prior.last().savedAt) }.isFailure)
        check(target.diaries().find(row.id)==imported && target.versions().list(row.id)==prior)
        chatOnly.saveConversation(imported.id,imported.epochDay,"pending",null)
        target.replaceFromHistory(photos,imported,prior.last().savedAt)
        val reverted=checkNotNull(target.diaries().find(row.id))
        check(reverted.markdown=="海边的傍晚 0" && reverted.comments==listOf(comment) && reverted.photos==listOf(recovered))
        val undo=target.versions().list(row.id).first()
        target.replaceFromHistory(photos,reverted,undo.savedAt)
        check(target.diaries().find(row.id)==imported)
        target.replaceFromHistory(photos,imported,null)
        check(!photos.original(recovered).exists() && photos.original(photo).exists())
        val missing=File(dir,"missing.zip")
        ZipFile(file).use{zip->ZipOutputStream(missing.outputStream()).use{out->
            for(item in zip.entries().asSequence())if(!item.name.startsWith("photos/"))out.part(item.name){s->zip.getInputStream(item).use{it.copyTo(s)}}
        }}
        check(runCatching{inspectBackup(missing)}.isFailure)
        RandomAccessFile(file,"rw").use{it.setLength(file.length()/2)}
        check(runCatching{inspectBackup(file)}.isFailure)
        val morning = day.atTime(8, 3, 5)
        check(backupFileName(morning) == "日记备份-2026-11-22-080305.zip")
        check(backupFileName(morning) < backupFileName(morning.plusHours(12)))
        source.trash().trashDiary(row.id,1L)
        source.purgeExpired(photos)
        check(!photos.original(photo).exists() && source.versions().list(row.id).isEmpty())
    } finally {
        source.close();target.close()
        prefs.forEach { targetContext.deleteSharedPreferences(it) }
        dir.deleteRecursively()
    }
}

private suspend fun verifyPartialDraftBackup(
    photos:LocalPhotos, source:DiaryDatabase, target:DiaryDatabase, directory:File, history:SharedPreferences
) {
    val drafts=DiaryDrafts(photos)
    val day=LocalDate.of(2026,11,22).toEpochDay()
    fun picture(color:Int):String {
        val image=Bitmap.createBitmap(8,8,Bitmap.Config.ARGB_8888)
        val bytes=ByteArrayOutputStream()
        try {
            image.eraseColor(color)
            check(image.compress(Bitmap.CompressFormat.PNG,100,bytes))
        } finally { image.recycle() }
        return photos.importOriginal(bytes.toByteArray().inputStream())
    }
    val (a,b,c,d,e)=List(5){picture(0xff448800.toInt()+it)}
    val voice=photos.importOriginal(byteArrayOf(1,2,3).inputStream())
    val missing=UUID.randomUUID().toString()
    val empty=UUID.randomUUID().toString()
    check(photos.original(empty).createNewFile())
    val missingTail="draft:"+UUID.randomUUID()
    val marker=DiaryPhotoLayout.voiceMarker
    val layout=DiaryPhotoLayout(listOf("前",marker,"中","文",marker,"后","尾"),listOf(a,empty,missing,b,voice,c))
    val mixed="new-diary/mixed"
    val trayOnly="new-diary/tray"
    val used="new-diary/used"
    val none="new-diary/none"
    val quick="quick/source"
    val lostSource="quick/missing"
    drafts.write(mixed,day,layout.body,layout.photos,emptyList(),null,layout.offsets,
        tray=listOf(d,c,missing,b,missingTail,e,a),position=intArrayOf(3,1,37),
        crops=mapOf(missing to "lost",b to "before-b",c to "before-c",e to "before-e"))
    drafts.write(trayOnly,day,"待插入",emptyList(),emptyList(),null,tray=listOf(missingTail,e))
    drafts.write(used,day,"已插入",listOf(a),emptyList(),null,listOf(1),tray=listOf(missingTail,a))
    drafts.write(none,day,"保留文字",listOf(missing),emptyList(),null,listOf(1),
        tray=listOf(missing,missingTail),crops=mapOf(missing to "lost"))
    for((key,origin) in listOf(quick to b,lostSource to missing)){
        drafts.writeMoment(key,JSONObject().put("body","碎碎念").put("photos",JSONArray(listOf(missing,b,c)))
            .put("source",origin).putCropLinks(mapOf(missing to "lost",b to "before-b")))
    }
    val keys=listOf(mixed,trayOnly,used,none,quick,lostSource)
    val snapshot=keys.associateWith{checkNotNull(photos.draftPreferences.getString(it,null))}
    val reduced=prepareDraftExport(photos,snapshot)
    check(reduced.missing==3 && reduced.fingerprint!=null)
    val estimate=estimateBackup(source,photos,snapshot)
    check(estimate.missing==3 && estimate.fingerprint==reduced.fingerprint)
    val file=File(directory,"tray-partial.zip")
    check(history.edit().putLong("lastCompleteExport",123L).putString("baseline","{}").commit())
    val previous=history.all
    writeCompleteBackup(source,photos,file.outputStream(),history,draftSnapshot=reduced.rows,
        missingDraftMedia=reduced.missing){ file.inputStream() }
    check(history.all==previous)
    check(inspectBackup(file).let{!it.full && it.missingDraftMedia==3 && it.attachments==6})
    check(snapshot.all{(key,raw)->photos.draftPreferences.getString(key,null)==raw})
    // Force a fresh import. A conflict with an existing local draft can skip layout validation.
    keys.forEach(drafts::clear)
    check(readJournal(target,photos,file,false).drafts==keys.size)
    check(readJournal(target,photos,file,true).drafts==keys.size)
    val restored=checkNotNull(drafts.read(mixed))
    val all=restored.strings("photos")
    val originals=listOf(a,b,voice,c,d,e)
    check(all.size==originals.size && all.indices.all { i->
        photos.readableFile(all[i]).readBytes().contentEquals(photos.original(originals[i]).readBytes())
    })
    check(restored.attachedPhotos()==all.take(4))
    check(restored.trayPhotos()==listOf(all[4],all[3],all[1],all[5],all[0]))
    check(restored.cropLinks()==mapOf(all[1] to "before-b",all[3] to "before-c",all[5] to "before-e"))
    val placed=DiaryPhotoLayout.from(restored.getString("body"),restored.attachedPhotos(),restored.photoOffsets())
    check(placed.runs==listOf("前","中文",marker,"后","尾") && placed.voices==mapOf(all[1] to all[2]))
    check(restored.getJSONArray("position").toString()=="[1,2,37]")
    val tray=checkNotNull(drafts.read(trayOnly))
    check(tray.attachedPhotos().isEmpty() && tray.trayPhotos()==tray.strings("photos") && tray.trayPhotos().size==1)
    val placedOnly=checkNotNull(drafts.read(used))
    check(placedOnly.trayPhotos()==placedOnly.attachedPhotos() && placedOnly.photoOffsets()==listOf(1))
    val text=checkNotNull(drafts.read(none))
    check(text.getString("body")=="保留文字" && text.photoOffsets().isEmpty() && text.cropLinks().isEmpty())
    check(text.trayPhotos().isEmpty() && text.strings("photos").isEmpty())
    val moment=checkNotNull(drafts.read(quick))
    check(moment.getString("source")==moment.strings("photos").first())
    check(moment.cropLinks()==mapOf(moment.getString("source") to "before-b"))
    check(!checkNotNull(drafts.read(lostSource)).has("source"))
    keys.forEach(drafts::clear)
}
