package com.localdiary.android

import com.localdiary.android.data.*
import org.json.JSONObject
import org.json.JSONArray

// Slots survive draft export, which rewrites file names. Only carry the first original through repeated crops.
internal fun JSONObject.putCropLinks(origins:Map<String,String>):JSONObject {
    if(origins.isEmpty())return this
    val slots=strings("photos").map { origins[it].orEmpty() }
    if(slots.any(String::isNotBlank))put("cropKeys",JSONArray(slots))
    return this
}

internal fun JSONObject?.cropLinks():Map<String,String> {
    val slots=this?.optJSONArray("cropKeys") ?: return emptyMap()
    return strings("photos").mapIndexedNotNull { i,ref ->
        slots.optString(i).takeIf(String::isNotBlank)?.let { ref to it }
    }.toMap()
}

// Called on the photo IO dispatcher before committing the record.
internal fun LocalPhotos.cropKeys(old:List<String>,sources:List<String>,saved:List<String>,origins:Map<String,String>):Map<String,String> {
    if(origins.isEmpty())return emptyMap()
    val changes=mutableMapOf<String,String>()
    sources.distinct().forEachIndexed { i,source ->
        val key=origins[source] ?: return@forEachIndexed
        if(old.none { ref -> original(ref).let { it.isFile && it.length().toString()==key.substringBefore(':') && it.photoKey()==key } })return@forEachIndexed
        val updated=original(saved[i]).photoKey()
        if(updated!=key)changes[key]=updated
    }
    return changes
}

// Shares the record transaction: cancelling, undoing or failing a save never moves a link.
internal suspend fun DiaryDatabase.moveCropLinks(owner:String,changes:Map<String,String>) {
    if(changes.isEmpty())return
    val dao=keepsakes()
    val rows=changes.flatMap { (from,to) ->
        (dao.bookmarksFor(from)+dao.postcards(from)).filter {it.recordKeys==listOf(owner)}.map {it.copy(sourcePhotoKey=to)}
    }
    for(row in rows)dao.save(row)
}

// Each revision only describes its own edit. Walk the edits backwards, including
// past restores, and verify both endpoints before rebinding a photo annotation.
internal fun LocalPhotos.cropRewind(current:DiaryEntry,target:DiaryEntry,steps:List<DiaryVersion>):Map<String,String> {
    val reverse=steps.map {step->
        val edits=JSONObject(step.content).optJSONObject("photoReplacements") ?: return@map emptyMap<String,String>()
        edits.keys().asSequence().groupBy { edits.optString(it) }
            .mapNotNull { (to,from) -> from.singleOrNull()?.let{to to it} }.toMap()
    }
    fun contains(refs:List<String>,key:String):Boolean {
        val bytes=key.substringBefore(':').toLongOrNull() ?: return false
        return refs.any { ref -> original(ref).let {it.isFile && it.length()==bytes && it.photoKey()==key} }
    }
    // Removing a cropped image leaves its bookmark and postcard on the last
    // crop. It may now exist only in a version between the current and target.
    // Prefer the newest verified endpoint, keeping the undo map one-to-one.
    val sources = listOf(current.photos) + steps.dropLast(1).map { it.photos }
    val candidates = reverse.flatMap { it.keys }.distinct().mapNotNull { from ->
        val index = sources.indexOfFirst { contains(it, from) }
        if (index < 0 || contains(target.photos, from)) return@mapNotNull null
        val to = reverse.drop(index).fold(from) { key, undo -> undo[key] ?: key }
        if (from == to || !contains(target.photos, to)) return@mapNotNull null
        // Two photos visible together are not interchangeable, even if one
        // happens to have the same bytes as an older crop.
        if (sources.take(index + 1).any { contains(it, to) }) return@mapNotNull null
        Triple(index, from, to)
    }
    return candidates.groupBy { it.third }.mapNotNull { (destination, options) ->
        val latest = options.minOf { it.first }
        options.singleOrNull { it.first == latest }?.let { it.second to destination }
    }.toMap()
}
