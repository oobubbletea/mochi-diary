package com.localdiary.android

import android.graphics.BitmapFactory
import androidx.room.withTransaction
import com.localdiary.android.data.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.*
import java.time.*
import java.util.zip.*

private fun JSONObject.nullString(key: String) = if (isNull(key)) null else getString(key)
private fun JSONObject.recordComments(): List<RecordComment> =
    if (has("comments")) PhotoReferences().decodeComments(getJSONArray("comments").toString()) else emptyList()

private fun JSONObject.withComments(comments: List<RecordComment>): JSONObject = apply {
    if (comments.isNotEmpty()) put("comments", JSONArray(PhotoReferences().encodeComments(comments)))
}

private fun JSONObject.number(key: String) = if (isNull(key)) null else getDouble(key)
internal fun JSONObject.photoOffsets(): List<Int> = optJSONArray("photoOffsets")?.let { a -> List(a.length()) { a.getInt(it) } }.orEmpty()
internal fun JSONObject.strings(key: String): List<String> = getJSONArray(key).let { a -> List(a.length()) { a.getString(it) } }
internal fun ZipOutputStream.part(path: String, writer: (OutputStream) -> Unit) {
    val item=ZipEntry(path)
    putNextEntry(item)
    writer(this)
    closeEntry()
    if(path.endsWith(".json") || path.endsWith(".md")) {
        require(item.size <= MAX_DOCUMENT_BYTES) { "备份中的文字超出读取上限，未完成导出" }
    }
}

internal suspend fun exportJournal(database: DiaryDatabase, photos: LocalPhotos, out: OutputStream, diaryYear: Int? = null,
    draftSnapshot: Map<String, *>? = null, missingDraftMedia:Int=0, unreadableDrafts:Int=0,
    onHistorySnapshot: ((List<DiaryVersion>) -> Unit)? = null,
    onKeepsakeSnapshot: ((List<Keepsake>) -> Unit)? = null,
    onWritingSnapshot: ((JSONObject) -> Unit)? = null,
    onSnapshot: ((List<DiaryEntry>, List<Thought>, List<Person>, List<Visit>, List<AnnualDate>) -> Unit)? = null) = withContext(Dispatchers.IO) {
    val archive=if(out is BackupSizer)SizingZip(out) else ZipOutputStream(BufferedOutputStream(out))
    archive.use { zip ->
        val rows = JSONArray()
        val imagePaths = mutableMapOf<String,String>()
        fun mediaPath(ref:String)=imagePaths.getOrPut(ref) {
                val file = photos.backupOriginal(ref)
                require(file.isFile && file.length()>0){"记录附件缺失或为空"}
                if(zip is SizingZip) {
                    val path="photos/"+imagePaths.size+".bin"
                    zip.attachment(path,file)
                    return@getOrPut path
                }
                val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(file.path, options)
                val media = if (options.outMimeType == null) inspectMedia(file) else null
                val ext = options.outMimeType?.substringAfter('/')?.takeIf { it.matches(Regex("[a-zA-Z0-9]+")) }
                    ?: media?.let { android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(it.mime) } ?: "bin"
                val prefix = when (media?.kind) {
                    MediaKind.Audio -> "audio-"
                    MediaKind.Video -> "video-"
                    else -> ""
                }
                val path = "photos/" + prefix + imagePaths.size + "." + ext
                zip.attachment(path,file)
                path
        }
        fun record(type: String, id: String, day: LocalDate, stamp: Long, title: String, body: String,
                   refs: List<String>, latitude: Double?, longitude: Double?, place: String?, group: String?, offsets: List<Int> = emptyList()): JSONObject {
            val label = title.replace(Regex("""[^\p{L}\p{N} _·-]+""")," ").trim().take(32)
            val bodyPath = type + "/" + listOf(day.toString(), (rows.length()+1).toString(), label).filter { it.isNotEmpty() }.joinToString("-") + ".md"
            val paths = refs.map(::mediaPath)
            val markdown = if (offsets.isEmpty()) body else {
                val layout = DiaryPhotoLayout.from(body,paths,offsets)
                buildString {
                    layout.runs.forEachIndexed { i, run ->
                        append(run)
                        paths.getOrNull(i)?.let { append(archivePhotoLink(i,it)) }
                    }
                }
            }
            zip.part(bodyPath) { it.write(markdown.toByteArray(Charsets.UTF_8)) }
            return JSONObject().put("linkedPhotos",offsets.isNotEmpty()).put("type",type).put("id",id).put("day",day.toEpochDay()).put("created",stamp)
                .put("title",title).put("body",bodyPath).put("photos",JSONArray(paths)).put("lat",latitude)
                .put("lon",longitude).put("place",place).put("group",group).also { rows.put(it) }
        }
        database.withTransaction {
            val entries = if (diaryYear == null) database.diaries().snapshot() else database.diaries().inYear(diaryYear)
            require(diaryYear == null || entries.isNotEmpty()) { "这一年没有日记" }
            val versions=if(diaryYear==null)database.versions().snapshot() else emptyList()
            onHistorySnapshot?.invoke(versions)
            val byParent=versions.groupBy{it.parent}
            for (e in entries) record("diary",e.id,LocalDate.ofEpochDay(e.epochDay),e.createdAt,e.title,
                e.markdown,e.photos,e.latitude,e.longitude,e.placeName,e.placeGroup,e.photoOffsets).put("moods",JSONArray(e.moods)).put("weather",e.weather).put("lettering",e.lettering).put("photoOffsets",JSONArray(e.photoOffsets)).withComments(e.comments).also { row->
                    byParent[e.id]?.let { history -> row.put("history",JSONArray(history.map{ it.backupRow(::mediaPath) })) }
                }
            val thoughts = if (diaryYear == null) database.thoughts().snapshot() else emptyList()
            if (diaryYear == null) {
                val settings=photos.context.writingSnapshot(entries)
                zip.part("reading.json"){ it.write(settings.toString().toByteArray()) }
                onWritingSnapshot?.invoke(settings)
                val people = database.personal().allPeople()
                val visits = database.personal().allVisits()
                val dates = database.personal().allDates()
                writePersonal(zip, photos, people, visits, dates)
                val keepsakes = database.keepsakes().snapshot().forBackup(postcardOwners(entries, thoughts))
                writeKeepsakes(zip, photos, keepsakes)
                onKeepsakeSnapshot?.invoke(keepsakes)
                onSnapshot?.invoke(entries, thoughts, people, visits, dates)
            }
            for (t in thoughts) record(if (t.isFood) "food" else "thought",t.id,thoughtTime(t).toLocalDate(),
                t.createdAt,"",t.text,t.photos,t.latitude,t.longitude,t.placeName,t.placeGroup)
                .apply { if (t.dialogue.isNotEmpty()) put("dialogue", t.dialogue) }
                .put("zone",t.zoneId).put("mood",t.mood).put("kind",t.foodDetails.foodKind?.name)
                .put("shop",t.foodDetails.shopName).put("drink",t.foodDetails.drinkName)
                .put("drinkTemperature",t.foodDetails.drinkTemperature?.name).put("drinkSugar",t.foodDetails.drinkSugar?.name)
                .put("drinkCategory",t.foodDetails.drinkCategory).put("nextOrder",t.foodDetails.nextOrder).withComments(t.comments)
        }
        if (diaryYear == null) writeDraftArchive(zip, photos, draftSnapshot ?: photos.draftPreferences.all)
        zip.part("journal.json") { it.write(JSONObject().put("format","localdiary").put("version",1).put("complete",diaryYear==null && missingDraftMedia==0 && unreadableDrafts==0)
            .put("unreadableDrafts",unreadableDrafts)
            .put("missingDraftMedia",missingDraftMedia).put("records",rows).toString().toByteArray(Charsets.UTF_8)) }
    }
}

private fun archivePhotoLink(index: Int, path: String): String {
    val label = when {
        path.startsWith("photos/audio-") -> "[音频"
        path.startsWith("photos/video-") -> "[视频"
        else -> "![照片"
    }
    return "\n\n" + label + " " + (index + 1) + "](../" + path + ")\n\n"
}

internal fun archiveLayout(text: String, paths: List<String>, offsets: List<Int>): DiaryPhotoLayout {
    // Only legacy exports lack offsets. A literal example link in the diary must stay text.
    require(offsets.isEmpty() || offsets.size == paths.size) { "备份中的附件数量不匹配" }
    var start = 0
    var inserted = 0
    val runs = paths.mapIndexed { i,path ->
        val link = archivePhotoLink(i,path)
        val end = if(offsets.isEmpty()) text.indexOf(link,start) else offsets[i]+inserted
        require(end >= start && text.startsWith(link,end)) { "备份中的图文顺序无效" }
        inserted += link.length
        text.substring(start,end).also { start = end+link.length }
    } + text.substring(start)
    return DiaryPhotoLayout(runs,paths)
}

private const val MAX_DOCUMENT_BYTES=64L*1024*1024
internal fun ZipFile.document(name: String): String {
    val entry = requireNotNull(getEntry(name)) { "文件缺失" }
    require(entry.size in 0..MAX_DOCUMENT_BYTES) { "文本文件过大" }
    return getInputStream(entry).bufferedReader(Charsets.UTF_8).use { it.readText() }
}

internal enum class RestoreChoice(val label: String) {
    Local("保留本机"), Backup("使用备份"), Both("两份都留")
}

internal data class DiaryConflict(val id: String, val localVersion: String, val backupVersion: String,
    val localPreview: String, val backupPreview: String, val day: LocalDate, val differences: String,val caption:String?=null,val allowCopy:Boolean=true,
    val separateWhenCopied: String? = null, val linkedReply: Boolean = false)

// A copied record owns its photo backs and a copied letter owns its replies.
// Keep previous answers in memory if the user toggles back to one record.
internal fun ArchiveCount.visibleConflicts(choices: Map<String, RestoreChoice>) =
    conflicts.filterNot { row -> row.separateWhenCopied?.let { choices[it] == RestoreChoice.Both } == true }

internal data class RestoreDecision(val localVersion: String, val backupVersion: String, val choice: RestoreChoice)

internal fun InputStream.contentHash(progress:((Long)->Unit)?=null): String = use { input ->
    var bytes=0L
    val digest = java.security.MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
    while (true) {
        val n = input.read(buffer)
        if (n < 0) break
        digest.update(buffer, 0, n)
        bytes+=n
        progress?.invoke(bytes)
    }
    android.util.Base64.encodeToString(digest.digest(), android.util.Base64.NO_WRAP)
}

private fun DiaryEntry.version(hashes: List<String>): String {
    val offsets = if (photoOffsets.isEmpty()) List(hashes.size) { markdown.length } else photoOffsets
    return backupSignatures(listOf(copy(photos = hashes, photoOffsets = offsets)), emptyList()).values.single()
}

private fun DiaryEntry.restorePreview(other: DiaryEntry): String {
    val text = markdown.diaryPreview()
    val start = (text.commonPrefixWith(other.markdown.diaryPreview()).length - 24).coerceAtLeast(0)
    val excerpt = if (text == other.markdown.diaryPreview()) text.take(100) else
        (if (start > 0) "…" else "") + text.drop(start).take(100)
    return listOf(LocalDate.ofEpochDay(epochDay).toString(), excerpt, placeName.orEmpty(),
        comments.takeIf { it != other.comments }?.lastOrNull()?.let { "评论：" + it.text.take(72) }.orEmpty(),
        moods.joinToString(" · "), DiaryWeather.label(weather), if (photos.isEmpty()) "" else "附件 ${photos.size} 个")
        .filter(String::isNotBlank).joinToString(" · ")
}

internal data class ArchiveCount(val diaries: Int, val thoughts: Int, val food: Int, val skipped: Int, val people: Int = 0, val visits: Int = 0, val dates: Int = 0, val drafts: Int = 0, val draftImages: Int = 0, val conflicts: List<DiaryConflict> = emptyList(), val keepsakes: Int = 0,val hasReading:Boolean=false, val separatedDrafts: Int = 0) {
    val total get()=diaries+thoughts+food+people+visits+dates+drafts+keepsakes
    fun description() = "日记 " + diaries + " 篇，碎碎念 " + thoughts + " 条，吃喝 " + food + " 条，人物 " + people + " 位，健康记录 " + visits + " 条，生日与纪念日 " + dates + " 个，草稿 " + drafts + " 份，草稿照片 " + draftImages + " 张，收藏/小事/专题/封面 " + keepsakes + " 项。已有 " + skipped + " 条会跳过。"
}

internal suspend fun readJournal(database: DiaryDatabase, photos: LocalPhotos, file: File, restore: Boolean,
    decisions: Map<String, RestoreDecision> = emptyMap(),restoreReading:Boolean=false): ArchiveCount = withContext(Dispatchers.IO) {
    ZipFile(file).use { zip ->
        val manifest = JSONObject(zip.document("journal.json"))
        require(manifest.getString("format") == "localdiary" && manifest.getInt("version") == 1) { "不支持的备份格式" }
        val reading=if(zip.getEntry("reading.json")!=null) JSONObject(zip.document("reading.json")) else null
        val drawings=reading?.checkedDrawings().orEmpty()
        val cityArt=reading?.checkedCityArt().orEmpty()
        val marks=mutableMapOf<String,String>()
        fun mark(id:String,entry:DiaryEntry,original:DiaryEntry=entry) {
            if (!restoreReading) return
            val value=reading?.optJSONObject("bookmarks")?.optString(id)?:return
            if (!value.validReadingMark(original)) return
            val adjusted = entry.readingRevision().toString() + "," + value.substringAfter(',')
            if (adjusted.validReadingMark(entry)) marks[entry.id] = adjusted
        }
        val rows = manifest.getJSONArray("records")
        // A previous "keep both" copy may now be an independent record in
        // this ZIP. Reserve every ID before looking for a matching or vacant
        // copy, even if the two records currently have identical contents.
        val diaryIds = mutableSetOf<String>()
        val momentIds = mutableSetOf<String>()
        for (i in 0 until rows.length()) {
            val row = rows.getJSONObject(i)
            val ids = when (row.getString("type")) {
                "diary" -> diaryIds
                "thought", "food" -> momentIds
                else -> throw IllegalArgumentException("未知记录类型")
            }
            val id = row.getString("id")
            require(id.isNotBlank() && ids.add(id)) { "记录编号重复或为空" }
        }
        val copied = mutableListOf<String>()
        val staged = mutableListOf<String>()
        val inserted = mutableMapOf<String, String>()
        val previousDrafts=mutableMapOf<String,String?>()
        val editors = photos.liveDrafts
        val draftSources = DisplacedDraftSources(editors)
        val retired = mutableSetOf<String>()
        val result = try {
            database.withTransaction {
                var diary = 0; var thought = 0; var food = 0; var skipped = 0
                val conflicts = mutableListOf<DiaryConflict>()
                val localHashes = mutableMapOf<String, String>()
                val zipHashes = mutableMapOf<String, String>()
                fun localHash(ref: String) = localHashes.getOrPut(ref) {
                    val file = photos.original(ref)
                    if (file.isFile) file.inputStream().contentHash() else "missing:$ref"
                }
                val plan=RestorePlan(zip,photos,restore,decisions,conflicts,retired)
                val remap = plan.links
                val priorSpeakers = PriorSpeakerCopies(zip, database.personal())
                val importedReferences = mutableMapOf<String,String>()
                val importedHistory = mutableListOf<com.localdiary.android.data.DiaryVersion>()
                // A diary can cite either kind of moment. Resolve those IDs first,
                // including copies recognised on a repeat preview of the same file.
                val diaryConflicts = mutableListOf<DiaryConflict>()
                val recordDays = mutableMapOf<String, LocalDate>()
                for (diaryPass in listOf(false, true)) for (i in 0 until rows.length()) {
                    val r = rows.getJSONObject(i)
                    val type = r.getString("type")
                    if ((type == "diary") != diaryPass) continue
                    val id = r.getString("id")
                    remap["$type/$id"] = "$type/$id"
                    val local = if (type == "diary") database.diaries().find(id) else null
                    val localMoment = if (type == "diary") null else database.thoughts().find(id)
                    if (local?.deletedAt != null || localMoment?.deletedAt!=null) {
                        skipped++
                        continue
                    }
                    val day = LocalDate.ofEpochDay(r.getLong("day"))
                    recordDays["$type/$id"] = day
                    val stamp = r.getLong("created")
                    val lat=r.number("lat"); val lon=r.number("lon")
                    require((lat==null && lon==null) || (lat!=null && lon!=null && lat in -90.0..90.0 && lon in -180.0..180.0))
                    val group=r.nullString("group"); val place=r.nullString("place")
                    val bodyPath=r.getString("body")
                    require(bodyPath.startsWith(type+"/") && bodyPath.endsWith(".md"))
                    val content = zip.document(bodyPath)
                    val layout = if (r.optBoolean("linkedPhotos")) archiveLayout(content,r.strings("photos"),r.photoOffsets()) else null
                    val body = layout?.body ?: content
                    val paths = r.strings("photos")
                    val attachments = paths.map { path ->
                        require(path.startsWith("photos/"))
                        val entry=requireNotNull(zip.getEntry(path)) { "照片缺失" }
                        require(!entry.isDirectory && entry.size > 0)
                        entry
                    }
                    fun importRefs() = attachments.map { entry ->
                        zip.getInputStream(entry).use(photos::importOriginal).also(copied::add)
                    }
                    if (type=="diary") {
                        val offsets = layout?.offsets ?: r.photoOffsets()
                        DiaryPhotoLayout.from(body,r.strings("photos"),offsets)
                        val content = com.localdiary.android.data.mergeDiaryTitle(r.optString("title"), body, offsets)
                        val entry=DiaryEntry(id,day.toEpochDay(),stamp,"",content.body,photoOffsets=content.offsets,placeGroup=group,latitude=lat,longitude=lon,placeName=place,photos=paths,moods=r.strings("moods"),weather=r.weatherCode(),lettering=r.optString("lettering"),comments=r.recordComments())
                        val past=r.pastVersions(zip,entry)
                        var destination = id
                        var reuse = emptyMap<String, ArrayDeque<String>>()
                        if (local != null) {
                            val hashes = attachments.map { e -> zipHashes.getOrPut(e.name) { zip.getInputStream(e).contentHash() } }
                            val incoming = entry.version(hashes)
                            val linked = entry.relinkSources(plan::link)
                            val linkedRevision = if (linked === entry) incoming else linked.version(hashes)
                            val previousHashes = local.photos.map(::localHash)
                            val current = local.version(previousHashes)
                            suspend fun matches(saved: DiaryEntry, revision: String): Boolean =
                                revision == incoming || revision == linkedRevision ||
                                    priorSpeakers.previous(linked, saved)?.version(hashes) == revision ||
                                    // A previously skipped diary stays untouched if a moment is copied this time.
                                    (linked !== entry && priorSpeakers.previous(entry, saved)?.version(hashes) == revision)
                            if (matches(local, current)) { mark(id,local,entry);skipped++; continue }
                            var copyIndex = 0
                            var alreadyCopied = false
                            while (true) {
                                val seed = "localdiary-copy/$id/$incoming/${copyIndex++}"
                                destination = java.util.UUID.nameUUIDFromBytes(seed.toByteArray(Charsets.UTF_8)).toString()
                                if (destination in diaryIds) continue
                                val saved = database.diaries().find(destination) ?: break
                                if (saved.deletedAt == null && matches(saved, saved.version(saved.photos.map(::localHash)))) {
                                    mark(id, saved, entry)
                                    alreadyCopied = true
                                    break
                                }
                            }
                            if (alreadyCopied) { remap["diary/$id"] = "diary/$destination"; skipped++; continue }
                            if (!restore) {
                                diaryConflicts += DiaryConflict(id, current, incoming, local.restorePreview(entry),
                                    entry.restorePreview(local), day, buildList {
                                        if (local.markdown != entry.markdown || local.title != entry.title) add("正文")
                                        if (local.comments != entry.comments) add("评论")
                                        if (previousHashes != hashes) add("附件")
                                        if (local.photoOffsets != entry.photoOffsets) add("图文顺序")
                                        if (local.moods != entry.moods) add("心情")
                                        if (local.weather != entry.weather) add("天气")
                                        if (local.lettering != entry.lettering) add("文字格式")
                                        if (local.epochDay != entry.epochDay || local.createdAt != entry.createdAt) add("日期或时间")
                                        if (local.latitude != lat || local.longitude != lon || local.placeName != place || local.placeGroup != group) add("地点")
                                    }.joinToString("、"))
                                continue
                            }
                            val decision = decisions[id]
                            require(decision != null && decision.localVersion == current && decision.backupVersion == incoming) {
                                "日记版本已变化，请重新预览备份"
                            }
                            when (decision.choice) {
                                RestoreChoice.Local -> { skipped++; continue }
                                RestoreChoice.Both -> Unit
                                RestoreChoice.Backup -> {
                                    destination = id
                                    reuse = local.photos.groupBy(::localHash).mapValues { ArrayDeque(it.value) }
                                    retired += local.photos
                                }
                            }
                        }
                        remap["diary/$id"] = "diary/$destination"
                        if (restore) {
                            val refs = attachments.map { attachment ->
                                reuse[zipHashes[attachment.name]]?.removeFirstOrNull() ?: zip.getInputStream(attachment).use(photos::importOriginal).also(copied::add)
                            }
                            val restored=entry.copy(id=destination,photos=refs)
                            if (destination == id && local != null) {
                                draftSources.replacing(id, local.photos, restored.photos)
                                retired += database.rememberPrior(local, restored)
                            }
                            database.diaries().save(restored)
                            if ("diary-chat:" in restored.markdown || "diary-moment:" in restored.markdown)
                                importedReferences[destination] = id
                            else mark(id,restored)
                            // A fresh copy receives its own history. Replacing an existing entry keeps its local undo chain.
                            if(local==null || destination!=id) {
                                val attachmentIds=paths.zip(refs).toMap().toMutableMap()
                                for(v in past) {
                                    val oldRefs=v.photos.map { path->attachmentIds.getOrPut(path) {
                                        zip.getInputStream(requireNotNull(zip.getEntry(path))).use(photos::importOriginal).also(copied::add)
                                    } }
                                    val archived = v.copy(parent=destination,photos=oldRefs)
                                    if ("diary-chat:" in archived.content || "diary-moment:" in archived.content)
                                        importedHistory += archived
                                    else database.versions().add(archived)
                                }
                            }
                        }
                        diary++
                    } else {
                        val isFood=type=="food"
                        val details=FoodDetails(r.nullString("kind")?.let(FoodKind::valueOf),r.optString("shop"),r.optString("drink"),r.optString("nextOrder"),r.nullString("drinkCategory"),
                            DrinkTemperature.parse(r.nullString("drinkTemperature")),DrinkSugar.parse(r.nullString("drinkSugar")))
                        val dialogue = r.optString("dialogue")
                        require(dialogue.isEmpty() || (!isFood && dialogue.validThoughtDialogue()))
                        val moment=Thought(id,stamp,ZoneId.of(r.getString("zone")).id,body,isFood,details,placeGroup=group,mood=r.nullString("mood"),latitude=lat,longitude=lon,placeName=place,photos=emptyList(),comments=r.recordComments(),
                            dialogue=dialogue.relinkThoughtDialogue(plan::person))
                        var target=id
                        if(localMoment!=null){
                            val oldRefs=localMoment.photos.map(plan::local)
                            val newRefs=paths.map(plan::incoming)
                            val localVersion=localMoment.revision(oldRefs)
                            val remoteVersion=moment.revision(newRefs)
                            val draftKey = "moment/$id"
                            val supplement=localVersion!=remoteVersion && oldRefs==newRefs && localMoment.canSupplement(moment) &&
                                editors?.isEditing(draftKey) != true && !plan.hasDecision("$type/$id")
                            val changes=buildList {
                                add(if(isFood)"吃喝" else "碎碎念")
                                if(oldRefs!=newRefs)add("照片")
                                if(localMoment.text!=body)add("正文")
                                if(localMoment.dialogue!=moment.dialogue)add("对话")
                                if(localMoment.foodDetails!=details)add("点单信息")
                                if(localMoment.comments!=moment.comments)add("评论")
                                if(localMoment.mood!=moment.mood)add("心情")
                                if(localMoment.createdAt!=stamp || localMoment.zoneId!=moment.zoneId)add("时间")
                                if(localMoment.latitude!=lat||localMoment.longitude!=lon||localMoment.placeName!=place||localMoment.placeGroup!=group)add("地点")
                            }
                            target=plan.target("$type/$id",id,changes.joinToString(" · "),localVersion,remoteVersion,
                                localMoment.summaryForRestore(),moment.summaryForRestore(),day,
                                supplement=supplement,copySeed={moment.legacyCopySeed(newRefs)},reservedIds=momentIds){ other->
                                database.thoughts().find(other)?.let{if(it.deletedAt!=null)"deleted" else it.revision(it.photos.map(plan::local))}
                            } ?: continue
                            if (restore && target == id) {
                                // Changed sets are always reimported with new IDs.
                                draftSources.replacing(draftKey, localMoment.photos, if (oldRefs == newRefs) localMoment.photos else emptyList())
                                if (oldRefs != newRefs) retired += localMoment.photos
                            }
                            if(restore && target==id && oldRefs==newRefs)database.thoughts().save(moment.copy(photos=localMoment.photos))
                            else if(restore)database.thoughts().save(moment.copy(id=target,photos=importRefs()))
                        }else if (restore) database.thoughts().save(moment.copy(photos = importRefs()))
                        if (isFood) food++ else thought++
                    }
                }
                conflicts.addAll(0, diaryConflicts)
                val keepsakeCount = readKeepsakes(zip, database.keepsakes(), photos, restore, copied, remap, plan, recordDays)
                val personal = readPersonal(zip,database.personal(),photos,restore,copied,plan)
                // Resolve both directions inside this transaction. Never rewrite skipped
                // local diaries or the undo versions created by rememberPrior.
                for ((destination, source) in importedReferences) {
                    val original = checkNotNull(database.diaries().find(destination))
                    val linked = original.relinkSources(plan::link).relinkSpeakers(plan::person)
                    if (linked !== original) database.diaries().save(linked)
                    mark(source, linked, original)
                }
                for (v in importedHistory) database.versions().add(v.relinkReferences(plan))
                val draftCounts = restoreDraftArchive(zip, photos, restore, staged, inserted,plan,previousDrafts)
                if (restore) draftSources.retain(photos, staged, inserted, previousDrafts)
                ArchiveCount(diary,thought,food,skipped+personal.skipped+draftCounts.skipped+plan.skipped,personal.people,personal.visits,personal.dates,
                    draftCounts.count,draftCounts.images,conflicts,keepsakeCount,reading!=null,draftCounts.separated)
            }
        } catch (e: Throwable) {
            if (restore) try {
                rollbackDraftArchive(photos, previousDrafts, inserted, staged, copied)
            } catch (cleanup: Exception) {
                e.addSuppressed(cleanup)
            }
            throw e
        }
        if(restore && restoreReading && reading!=null) {
            photos.context.applyWritingSnapshot(reading,marks)
            photos.context.mergeDrawings(drawings)
            photos.context.mergeCityArt(cityArt)
        }
        if(restore && previousDrafts.isNotEmpty()){
            // An edit draft can be the final owner of an expired record's
            // originals. Recheck the other drafts, history and trash as usual.
            val old = previousDrafts.filterKeys { !it.startsWith("chats/") }.values.filterNotNull().flatMap { raw ->
                val row = JSONObject(raw)
                if (row.has("photos")) row.strings("photos") else emptyList()
            }
            val (stagedRefs, originals) = old.partition { it.startsWith("draft:") }
            retired.addAll(originals)
            unusedByDrafts(photos.draftPreferences.all, stagedRefs).forEach(photos::discardDraftPhoto)
        }
        if (restore) database.releasePast(photos, retired.toList())
        result
    }
}

