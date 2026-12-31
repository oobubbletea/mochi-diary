package com.localdiary.android

import androidx.room.withTransaction
import com.localdiary.android.data.*
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.*

// Save only the choice. The location, pixels and the EXIF date come from a
// fresh lookup, never from another record carrying the same attachment.
internal data class ComparisonPick(val ref:String,val owner:String?,val day:LocalDate?):java.io.Serializable
internal fun PrintInfo.pick()=ComparisonPick(ref,owner,day)
internal data class ComparisonStart(val ref:String,val owner:String?):java.io.Serializable

internal class ComparisonCatalog(val choices:List<PrintInfo>, rows:List<PrintInfo>) {
    private val exact=rows.associateBy { it.pick() }
    fun resolve(pick:ComparisonPick?)=exact[pick]
    fun initial(start:ComparisonStart?)=start?.let { from ->
        if(from.owner==null) choices.firstOrNull { it.ref==from.ref }
        else exact.values.firstOrNull { it.ref==from.ref && it.owner==from.owner }
    }
}

private suspend fun DiaryDatabase.extraPrint(start:ComparisonStart):PrintInfo? {
    val key=start.owner ?: return null
    val ref=start.ref
    return when(key.substringBefore('/')) {
        "editing" -> if(ref.startsWith("draft:") || ref.startsWith("content:"))
            PrintInfo(ref,null,owner=key) else null
        "favorite" -> keepsakes().find(key.substringAfter('/'))?.takeIf { it.kind=="favorite" && ref in it.photos }
            ?.let { PrintInfo(ref,null,owner=key) }
        "history" -> {
            val time=key.substringAfter('/').substringBefore('/').toLongOrNull() ?: return null
            val id=key.substringAfter("history/$time/")
            val active=diaries().find(id)?.takeIf { it.deletedAt==null } ?: return null
            val old=versions().list(id).firstOrNull { it.savedAt==time && ref in it.photos } ?: return null
            PrintInfo(ref, LocalDate.ofEpochDay(old.applyTo(active).epochDay),owner=key)
        }
        else -> null
    }
}

private fun String.extraSource()=substringBefore('/') in setOf("editing","history","favorite")

// Only the item opened from a version, a legacy snapshot or the editor may
// come from outside the three active record types. Never list it in the grid.
internal suspend fun comparisonCatalog(db:DiaryDatabase,photos:LocalPhotos,owners:Map<String,String>,
    start:ComparisonStart?=null):ComparisonCatalog=withContext(Dispatchers.IO) {
    val rows=db.diaries().albumSources()
    // Use the same anchor as the map even for a group member with no pictures.
    fun AlbumSource.coordinates():Pair<Double,Double>?=if(latitude!=null && longitude!=null)latitude to longitude else null
    val anchors=rows.filter { it.placeGroup!=null && it.coordinates()!=null }.groupBy { it.placeGroup }
        .mapValues { (_,members)->members.minBy {it.sourceKey}.coordinates() }
    val available=hashMapOf<String,Boolean>()
    val all=mutableListOf<PrintInfo>()
    val choice=linkedMapOf<String,PrintInfo>()
    for(row in rows.sortedByDescending { it.createdAt }) {
        if(row.photos.isEmpty())continue
        val day=row.epochDay?.let(LocalDate::ofEpochDay)
            ?: Instant.ofEpochMilli(row.createdAt).atZone(ZoneId.of(row.zoneId)).toLocalDate()
        val point=row.coordinates()?.let {anchors[row.placeGroup] ?: it}
        val owner=row.sourceKey.replaceFirstChar { it.lowercaseChar() }
        for(ref in row.photos) {
            ensureActive()
            if(!available.getOrPut(ref){ photos.hasAlbumImage(ref) })continue
            val info=PrintInfo(ref,day,point,owner=owner)
            all+=info
            if(ref !in choice || owners[ref]==owner)choice[ref]=info
        }
    }
    if(start!=null && start.owner?.extraSource()==true)db.extraPrint(start)?.let { all+=it }
    ComparisonCatalog(choice.values.sortedByDescending { it.day },all)
}

internal suspend fun comparisonIndex(db:DiaryDatabase,photos:LocalPhotos,owners:Map<String,String> = emptyMap())=
    comparisonCatalog(db,photos,owners).choices

internal suspend fun LocalPhotos.comparisonStamp(photo:PrintInfo):String?=withContext(Dispatchers.IO) {
    try {
        if(photo.ref.startsWith("content:"))open(photo.ref)?.contentHash()
        else versionOf(readableFile(photo.ref).photoStamp().toString())
    } catch(_:java.io.IOException){ null }
      catch(_:SecurityException){ null }
      catch(_:IllegalArgumentException){ null }
}

// Check only the two selected records after preview. A newly attached copy
// elsewhere, even one using the same file, cannot stand in for either owner.
internal suspend fun DiaryDatabase.comparisonCurrent(photos:LocalPhotos,pair:List<PrintInfo>,
    stamps:List<String>):Boolean=withContext(Dispatchers.IO) {
    if(pair.size!=2 || pair[0].ref==pair[1].ref || stamps.size!=2)return@withContext false
    for((i,photo) in pair.withIndex())if(photos.comparisonStamp(photo)!=stamps[i])return@withContext false
    withTransaction {
        for(photo in pair){
            val owner=photo.owner ?: return@withTransaction false
            if(owner.extraSource()){
                if(extraPrint(ComparisonStart(photo.ref,owner))?.pick()!=photo.pick())return@withTransaction false
            }else {
                val current=ownerOf(photo.ref,owner) ?: return@withTransaction false
                if(current.date!=photo.day)return@withTransaction false
            }
        }
        true
    }
}
