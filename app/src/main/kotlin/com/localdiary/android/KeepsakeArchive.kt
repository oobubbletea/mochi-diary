package com.localdiary.android

import androidx.room.withTransaction
import com.localdiary.android.data.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

internal val keepsakeKinds = setOf("favorite", "wish", "topic", "cover", "letter", "reply", "link", "postcard")

// A photo back belongs to a record, even when the picture currently lives
// only in its version history. Favorites and calendar covers are independent.
internal fun postcardOwners(diaries: List<DiaryEntry>, moments: List<Thought>) = buildSet {
    for (row in diaries) if (row.deletedAt == null) add("diary/" + row.id)
    for (row in moments) if (row.deletedAt == null) add((if (row.isFood) "food/" else "thought/") + row.id)
}

internal fun List<Keepsake>.forBackup(owners: Set<String>) = filter { row ->
    row.kind != "postcard" || row.recordKeys.singleOrNull()?.let(owners::contains) == true
}

internal fun Keepsake.archiveRow(refs: List<String> = photos) = JSONObject()
    .put("id", id).put("kind", kind).put("title", title).put("note", note)
    .put("keys", JSONArray(recordKeys)).put("photos", JSONArray(refs))
    .put("sourcePhotoKey", sourcePhotoKey)
    .put("topicIcon", topicIcon)
    .put("created", createdAt).put("completed", completedAt).put("day", epochDay)

internal fun writeKeepsakes(zip: ZipOutputStream, photos: LocalPhotos, rows: List<Keepsake>) {
    val files = mutableMapOf<String, String>()
    val values = rows.map { row ->
        row.archiveRow(row.photos.map { ref -> files.getOrPut(ref) {
            val path = "keepsakes/photos/${files.size}.bin"
            zip.attachment(path,photos.backupOriginal(ref))
            path
        } })
    }
    zip.part("keepsakes.json") { it.write(JSONObject().put("version", 1).put("items", JSONArray(values)).toString().toByteArray()) }
}

private fun relatedCopyId(id: String, revision: String) =
    java.util.UUID.nameUUIDFromBytes("related/$id/$revision".toByteArray()).toString()

// A previous restore may have kept both messages, then the original went to
// the bin. Its vacant ID must remain free for undo. Older backups used the
// ordinary keep-both sequence, newer ones split alongside their parent.
private suspend fun KeepsakeDao.existingMessageCopy(
    mapped: Keepsake, incoming: String, linked: String, reserved: Set<String>
): String? {
    val id=mapped.id
    suspend fun findCopy(candidate: (Int)->String): String? {
        var index=0
        while (true) {
            val key=candidate(index++)
            if (key in reserved) continue
            val row=find(key) ?: return null
            // Both message kinds have no file attachments. Compare the entire
            // message, including the destination parent, before reusing it.
            if (row.copy(id=id)==mapped) return key
        }
    }
    return findCopy { if(it==0) relatedCopyId(id,linked) else restoreCopyId("related/$id",linked,it-1) }
        ?: findCopy { restoreCopyId("kept/$id",incoming,it) }
}

// Older "keep both" merges could give the copy of a day's cover a generated id.
// Recover only copies that match that exact derivation, never arbitrary invalid ids.
private fun legacyCoverCopies(rows: JSONArray, plan: RestorePlan): Set<Int> {
    val covers = mutableMapOf<String, JSONObject>()
    val copies = mutableListOf<Int>()
    for (i in 0 until rows.length()) {
        val row = rows.getJSONObject(i)
        if (row.getString("kind") != "cover") continue
        val key = "cover/" + row.getLong("day")
        if (row.getString("id") == key) covers[key] = row else copies.add(i)
    }
    val merged = mutableSetOf<Int>()
    for (i in copies) {
        val row = rows.getJSONObject(i)
        val copy = row.keptRow()
        val key = "cover/" + copy.epochDay
        val path = copy.photos.single()
        require(path.startsWith("keepsakes/photos/") && copy.sourcePhotoKey == null)
        val hash = plan.incoming(path)
        val revision = versionOf(copy.copy(id = key).archiveRow(listOf(hash)).toString())
        require(copy.id == relatedCopyId(key, revision))
        val original = covers[key]
        if (original == null) {
            covers[key] = row.put("id", key)
        } else {
            val kept = original.keptRow()
            val photo = kept.photos.single()
            require(photo.startsWith("keepsakes/photos/") && plan.incoming(photo) == hash &&
                kept.copy(id = copy.id, recordKeys = copy.recordKeys, photos = copy.photos) == copy)
            original.put("keys", JSONArray((kept.recordKeys + copy.recordKeys).distinct()))
            merged.add(i)
        }
    }
    return merged
}

internal suspend fun readKeepsakes(zip: ZipFile, dao: KeepsakeDao, photos: LocalPhotos, restore: Boolean,
    copied: MutableList<String>, remap: Map<String, String>, plan:RestorePlan, recordDays: Map<String, java.time.LocalDate>): Int {
    if (zip.getEntry("keepsakes.json") == null) return 0
    val manifest = JSONObject(zip.document("keepsakes.json"))
    require(manifest.getInt("version") == 1)
    val rows = manifest.getJSONArray("items")
    val mergedCovers = legacyCoverCopies(rows, plan)
    val archiveIds = (0 until rows.length()).mapTo(mutableSetOf()) { rows.getJSONObject(it).getString("id") }
    require(archiveIds.size == rows.length())
    val backs = mutableListOf<Keepsake>()
    val letterOwners = mutableMapOf<String, String>()
    var count = 0
    for (i in (0 until rows.length()).sortedBy{if(rows.getJSONObject(it).getString("kind")=="reply")1 else 0}) {
        val row = rows.getJSONObject(i)
        val id = row.getString("id")
        val kind = row.getString("kind")
        require(id.isNotBlank() && kind in keepsakeKinds)
        val keys = row.strings("keys").map { remap[it] ?: it }
        require(keys.all { it.substringBefore('/') in setOf("diary", "thought", "food") && it.substringAfter('/').isNotBlank() })
        val paths = row.strings("photos")
        require(paths.size <= 1)
        paths.forEach { require(it.startsWith("keepsakes/photos/") && (zip.getEntry(it)?.size ?: 0L) > 0L) }
        val day = if (row.isNull("day")) null else row.getLong("day").also { java.time.LocalDate.ofEpochDay(it) }
        if (i in mergedCovers) continue
        require(kind != "cover" || (day != null && id == "cover/$day" && paths.size == 1))
        if(kind=="letter") require(day!=null && paths.isEmpty())
        if(kind=="reply") require(row.getString("title").isNotBlank() && paths.isEmpty())
        if(kind=="link") require(keys.size==2 && keys.distinct().size==2 && keys.all {it.startsWith("diary/")} && paths.isEmpty())
        val value=row.keptRow()
        if(kind=="postcard")require(value.sourcePhotoKey!=null && value.note.isNotBlank())
        value.sourcePhotoKey?.let { key ->
            require((kind=="postcard" || (kind=="favorite" && value.title in bookmarkMediaLabels)) && keys.size==1 && paths.isEmpty())
            require(Regex("[1-9][0-9]{0,18}:[A-Za-z0-9+/]{43}=").matches(key))
        }
        if (kind == "postcard") {
            // Older archives could include notes for records already in the
            // source device's trash. Never attach one to an unrelated local ID.
            val owner = value.recordKeys.single()
            if (owner !in recordDays) {
                plan.skipped++
                continue
            }
            backs += value
            continue
        }
        val parent=if(kind=="reply")plan.link("kept/"+value.title).removePrefix("kept/") else value.title
        val mapped=value.copy(recordKeys=keys,title=parent)
        val old=dao.find(id)
        if (old == null && dao.hasMediaBookmark(mapped)) {
            plan.skipped++
            continue
        }
        fun Keepsake.revision(source:Boolean=false):String {
            val hashes=this.photos.map { if(source)plan.incoming(it) else plan.local(it) }
            return versionOf(copy(id=id).archiveRow(hashes).toString())
        }
        fun Keepsake.label():String{
            // A conflict preview can outlive a day or a time-zone change. Replies can
            // also belong to different parents on each device. Never cache their text.
            if (this.kind=="letter" || this.kind=="reply") {
                val sent = localDay(createdAt)
                val what = if (this.kind=="reply") "回信" else "写信"
                val delivery = if(this.kind=="letter") epochDay?.let { " · "+java.time.LocalDate.ofEpochDay(it)+" 送达" } else null
                val attached = if(recordKeys.isNotEmpty()) " · 附日记" else ""
                return "$sent $what"+delivery.orEmpty()+" · ${note.length} 字"+attached
            }
            return listOf(title,note.take(90),
                if(this.kind=="wish")if(completedAt!=null)"做到了" else "想做" else "",
                if(recordKeys.isNotEmpty())"${recordKeys.size} 条关联" else "",if(this.photos.isNotEmpty())"含照片" else "")
                .filter(String::isNotBlank).joinToString(" · ")
        }
        if ((kind=="letter" || kind=="reply") && (mapped!=value || old==null) && old!=mapped) {
            val copy=dao.existingMessageCopy(mapped,value.revision(true),mapped.revision(true),archiveIds)
            if (copy!=null) {
                if (kind=="letter") plan.links["kept/$id"]="kept/$copy"
                plan.skipped++
                continue
            }
        }
        var dest=id
        if(old!=null){
            val current=old.revision()
            val remote=value.revision(true)
            val remapped=mapped.revision(true)
            if(current==remapped){
                // A matching letter will split only if its attached diary splits.
                // In preview its replies must follow that diary's choice too.
                if (kind=="letter" && mapped==value) {
                    value.recordKeys.singleOrNull()?.takeIf { it.startsWith("diary/") }?.let {
                        letterOwners[id]=it.removePrefix("diary/")
                    }
                }
                plan.skipped++
                continue
            }
            // A cover has one fixed id per day, even if several records use its image.
            val mergeLinks = kind=="topic" || kind=="wish" || kind=="cover"
            if(mapped!=value && mergeLinks &&
                current==value.copy(recordKeys=(value.recordKeys+keys).distinct()).revision(true)){
                plan.skipped++
                continue
            }
            // If both letters are kept, each one keeps its own reply. A previous
            // restore may already have stored the remapped letter under a copy id.
            val replyTo = if(kind=="reply" && old.kind=="reply" && old.title==value.title)
                "kept/"+value.title else null
            if((current==remote && mapped!=value) || (replyTo!=null && parent!=value.title)){
                if(mergeLinks){
                    if(restore)dao.save(old.copy(recordKeys=(old.recordKeys+keys).distinct()))
                    count++
                    continue
                }
                dest=relatedCopyId(id,remapped)
                var index = 0
                var exists = false
                while (true) {
                    if (dest !in archiveIds) {
                        val found = dao.find(dest) ?: break
                        if (found.revision()==remapped) { exists=true; break }
                    }
                    dest=restoreCopyId("related/$id",remapped,index++)
                }
                if(kind=="letter") plan.links["kept/$id"]="kept/$dest"
                if(exists){plan.skipped++;continue}
            } else {
                dest=plan.target("kept/$id",id,keptLabels.getValue(kind)+" · 内容或关联",current,remote,
                    old.label(),value.label(),localDay(value.createdAt),kind!="cover",
                    separateWhenCopied=replyTo?.let { letterOwners[value.title] ?: it },
                    reservedIds=archiveIds,linkedReply=replyTo!=null){other->
                    dao.find(other)?.revision()?.let {
                        when {
                            it==remapped -> remote
                            it==remote -> "different-parent/$it"
                            else -> it
                        }
                    }
                }?:continue
            }
        }
        if (restore) {
            val refs = paths.map { path -> zip.getInputStream(zip.getEntry(path)).use(photos::importOriginal).also(copied::add) }
            dao.save(mapped.copy(id=dest,photos=refs))
            if(old!=null && dest==id)plan.retired+=old.photos
        }
        count++
    }
    // Resolve after record ids are final. A copied record must never steal the
    // original's back even when both rows have the same id in the ZIP.
    val distinctBacks = backs.groupPhotoBacks()
    plan.skipped += backs.size - distinctBacks.size
    for (back in distinctBacks) {
        val originalOwner = back.recordKeys.single()
        val mapped = back.copy(recordKeys = listOf(remap.getValue(originalOwner)))
        if (dao.restorePhotoBack(mapped, plan, archiveIds, recordDays.getValue(originalOwner))) count++
    }
    return count
}

private suspend fun KeepsakeDao.restorePhotoBack(back: Keepsake, plan: RestorePlan, archiveIds: Set<String>,
    recordDay: java.time.LocalDate): Boolean {
    val owner = back.recordKeys.single()
    val rows = photoBackRows(owner, requireNotNull(back.sourcePhotoKey))
    val current = rows.asPhotoBack()
    val key = "kept/" + back.id
    if (current?.note == back.note) {
        plan.skipped++
        return false
    }
    if (current == null) {
        require(!plan.hasDecision(key)) { "留言已变化，请重新预览备份" }
        if (plan.applying) {
            var destination = back.id
            if (find(destination) != null) {
                var i = 0
                do {
                    destination = restoreCopyId(key, owner, i++)
                } while (destination in archiveIds || find(destination) != null)
            }
            save(back.copy(id = destination))
        }
        return true
    }
    val parentKey = owner.removePrefix("diary/")
    val ownerLabel = when (owner.substringBefore('/')) {
        "diary" -> "日记"
        "food" -> "吃喝"
        else -> "碎碎念"
    }
    val start = (current.note.commonPrefixWith(back.note).length - 24).coerceAtLeast(0)
    fun excerpt(note: String): String {
        val first = if (note.getOrNull(start)?.isLowSurrogate() == true) start - 1 else start
        val end = minOf(first + 110, note.length)
        val last = if (note.getOrNull(end)?.isLowSurrogate() == true) end - 1 else end
        return (if (first > 0) "…" else "") + note.substring(first, last) + (if (last < note.length) "…" else "")
    }
    val destination = plan.target(key, current.id, "照片背面 · $ownerLabel",
        versionOf(current.archiveRow().toString()), versionOf(back.archiveRow().toString()),
        excerpt(current.note), excerpt(back.note), recordDay, allowCopy = false,
        separateWhenCopied = parentKey) { null } ?: return false
    if (plan.applying) {
        for (row in rows) if (row.id != destination) delete(row.id)
        save(back.copy(id = destination))
    }
    return true
}

/** Calendar covers own a copy. New media favorites only link to the source. */
internal suspend fun DiaryApplication.saveKeepsake(row: Keepsake, picture: String? = null) = withContext(kotlinx.coroutines.NonCancellable + Dispatchers.IO) {
    if (picture != null && row.kind == "favorite") {
        return@withContext database.saveMediaBookmark(photos, row, picture)
    }
    var copied: String? = null
    var old: Keepsake? = null
    var retained = row.photos
    try {
        val next = if (picture == null) row else row.copy(photos = listOf(
            photos.original(picture).inputStream().use(photos::importOriginal).also { copied = it }))
        database.withTransaction {
            old = database.keepsakes().find(row.id)
            database.keepsakes().save(next)
        }
        retained = next.photos
    } catch (e: Exception) { copied?.let(photos::remove); throw e }
    database.releasePast(photos, old?.photos.orEmpty() - retained.toSet())
    true
}

internal suspend fun DiaryApplication.removeKeepsake(row: Keepsake) = withContext(kotlinx.coroutines.NonCancellable + Dispatchers.IO) {
    val refs = database.withTransaction {
        val current = database.keepsakes().find(row.id)
        database.keepsakes().delete(row.id)
        current?.photos.orEmpty()
    }
    database.releasePast(photos, refs)
}
