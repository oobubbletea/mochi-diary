package com.localdiary.android

import android.content.Context
import com.localdiary.android.data.*
import org.json.JSONArray
import org.json.JSONObject
import java.util.zip.ZipFile

// Portable across device-specific attachment IDs, sensitive to changes in text layout and header.
internal fun DiaryEntry.readingRevision()=listOf(markdown,photos.size,
    photoOffsets.ifEmpty { List(photos.size){markdown.length} },moods,placeName).let { if (weather == null) it else it + weather }.hashCode()

internal fun String.validReadingMark(entry:DiaryEntry):Boolean {
    val fields=split(',')
    return fields.size==4 && fields[0].toIntOrNull()==entry.readingRevision() &&
        fields[1].toIntOrNull()?.let{it in 0..(entry.markdown.length+entry.photos.size*2+10)}==true &&
        fields[2].toIntOrNull()?.let{it in 0..10_000_000}==true && fields[3].toLongOrNull()!=null
}

// A shop's illustration and matching seal are one set. Keep only digests in backup history.
internal fun artworkSignatures(shops: Map<String,*>, cities: Map<String,*>) = buildMap {
    for ((key, value) in shops) put(versionOf("drinkArt/$key"), versionOf(value.toString()))
    for ((key, value) in cities) put(versionOf("cityArt/$key"), versionOf(value.toString()))
}

internal fun JSONObject.artworkSignatures(): Map<String, String> {
    fun drawings(group: String): Map<String, Any> {
        val items = optJSONObject(group) ?: return emptyMap()
        return items.keys().asSequence().associateWith { items.get(it) }
    }
    return artworkSignatures(drawings("drinkArt"), drawings("cityArt"))
}

internal fun Context.writingSnapshot(entries:List<DiaryEntry>):JSONObject {
    val stored=getSharedPreferences("bookmarks",0).all
    val marks=JSONObject()
    entries.forEach { entry->
        val mark=stored[entry.id] as? String ?:return@forEach
        if(mark.validReadingMark(entry))marks.put(entry.id,mark)
    }
    return JSONObject().put("cutoff",diaryCutoff()).put("bookmarks",marks)
        .put("drinkArt",drawingSnapshot())
        .put("cityArt",JSONObject(cityArtPrefs().all))
}
internal fun Context.applyWritingSnapshot(settings:JSONObject,marks:Map<String,String>) {
    val h=settings.optInt("cutoff",-1)
    if(h in 0..8)getSharedPreferences("writing",0).edit().putInt("cutoff",h).apply()
    val store=getSharedPreferences("bookmarks",0)
    val edit=store.edit()
    for((id,mark) in marks)edit.putString(id,mark)
    edit.apply()
}

internal fun JSONObject.pastVersions(zip:ZipFile,entry:DiaryEntry):List<DiaryVersion> {
    if(!has("history"))return emptyList()
    val past=getJSONArray("history")
    require(past.length()<=3)
    return List(past.length()){ i->
        val item=past.getJSONObject(i)
        val stamp=item.getLong("stamp")
        require(stamp in 1..253402300799999L)
        val paths=item.strings("photos")
        require(paths.distinct().size==paths.size)
        paths.forEach { require(it.startsWith("photos/") && (zip.getEntry(it)?.size?:0)>0){"历史版本的附件缺失"} }
        val v=DiaryVersion(entry.id,stamp,item.getJSONObject("content").toString(),paths)
        v.applyTo(entry)
        v
    }.also { require(it.distinctBy{v->v.savedAt}.size==it.size) }
}
internal fun DiaryVersion.backupRow(media:(String)->String)=JSONObject()
    .put("stamp",savedAt).put("content",JSONObject(content)).put("photos",JSONArray(photos.map(media)))
