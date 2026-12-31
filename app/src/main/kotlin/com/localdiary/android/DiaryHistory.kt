package com.localdiary.android

import androidx.room.withTransaction
import com.localdiary.android.data.*
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

// Comments stay attached to the entry. Versions contain the editable fields and the original media IDs.
internal fun DiaryEntry.asVersion(stamp:Long)=DiaryVersion(id,stamp,JSONObject()
    .put("day",epochDay).put("body",markdown).put("title",title).put("offsets",JSONArray(photoOffsets))
    .put("moods",JSONArray(moods)).put("weather",weather).put("lettering",lettering).put("lat",latitude).put("lon",longitude)
    .put("place",placeName).put("group",placeGroup).toString(),photos)

internal fun DiaryVersion.applyTo(entry:DiaryEntry):DiaryEntry {
    require(parent==entry.id)
    val row=JSONObject(content)
    val day=row.getLong("day")
    LocalDate.ofEpochDay(day)
    val body=row.getString("body")
    val offsets=row.stringsAsOffsets()
    require(offsets.isEmpty() || (offsets.size==photos.size && offsets.all{it in 0..body.length} &&
        offsets.zipWithNext().all{it.first<=it.second}))
    val lat=row.optDouble("lat").takeIf{it.isFinite()}
    val lon=row.optDouble("lon").takeIf{it.isFinite()}
    require((lat==null && lon==null) || (lat!=null && lon!=null && lat in -90.0..90.0 && lon in -180.0..180.0))
    return entry.copy(epochDay=day,title=row.optString("title"),markdown=body,photoOffsets=offsets,
        photos=photos,moods=row.strings("moods"),weather=row.weatherCode(),lettering=row.optString("lettering"),latitude=lat,longitude=lon,
        placeName=row.optString("place").takeIf{row.has("place")},placeGroup=row.optString("group").takeIf{row.has("group")})
}
private fun JSONObject.stringsAsOffsets()=getJSONArray("offsets").let { a->List(a.length()){a.getInt(it)} }

// Call inside the same transaction as the replacement.
internal suspend fun DiaryDatabase.rememberPrior(old:DiaryEntry, next:DiaryEntry,crops:Map<String,String> = emptyMap()):List<String> {
    val versions=versions()
    if(old.asVersion(0)==next.asVersion(0))return emptyList()
    val prior=versions.list(old.id)
    val stamp=maxOf(System.currentTimeMillis(),(prior.firstOrNull()?.savedAt?:0L)+1L)
    val version=old.asVersion(stamp)
    versions.add(if(crops.isEmpty())version else version.copy(
        content=JSONObject(version.content).put("photoReplacements",JSONObject(crops)).toString()))
    val obsolete=prior.drop(2)
    if(obsolete.isNotEmpty())versions.remove(obsolete)
    return obsolete.flatMap { it.photos }
}

// LocalPhotos resolves UUIDs to canonical filenames. Don't let a malformed
// or shortened old ID pass the owner check under a different spelling.
internal fun String.isOriginalAttachment() =
    length == 36 && runCatching { java.util.UUID.fromString(this).toString() == this }.getOrDefault(false)

internal suspend fun DiaryDatabase.releasePast(files:LocalPhotos,refs:List<String>) {
    if(refs.isEmpty())return
    withContext(NonCancellable+Dispatchers.IO) {
        for(ref in unusedByDrafts(files.draftPreferences.all, refs)) {
            if (!ref.isOriginalAttachment()) continue
            val key=JSONObject.quote(ref)
            // A cleanup error after commit must never roll back the media for the new entry.
            try {
                if(!trash().usesPhoto(key)) files.remove(ref)
            } catch (_:java.io.IOException) { /* Keep the original if it is still in use. */ }
        }
    }
}

internal fun LocalPhotos.hasUnfinishedEntry(id:String) =
    draftPreferences.contains(id) || draftPreferences.contains("chats/"+id)

internal suspend fun DiaryDatabase.replaceFromHistory(files:LocalPhotos,expected:DiaryEntry,stamp:Long?) {
    val obsolete=withTransaction {
        val current=requireNotNull(diaries().find(expected.id))
        check(current==expected && current.deletedAt==null)
        val prior=versions().list(current.id)
        if(stamp==null) {
            versions().remove(prior)
            prior.flatMap { it.photos }
        } else {
            check(!files.hasUnfinishedEntry(current.id))
            val target=prior.single{it.savedAt==stamp}.applyTo(current)
            check(target.photos.all { ref -> files.original(ref).let { it.isFile && it.length() > 0L } })
            val changes=files.cropRewind(current,target,prior.takeWhile {it.savedAt>=stamp})
            val old=rememberPrior(current,target,changes)
            moveCropLinks("diary/"+current.id,changes)
            diaries().save(target)
            old
        }
    }
    releasePast(files,obsolete)
}
