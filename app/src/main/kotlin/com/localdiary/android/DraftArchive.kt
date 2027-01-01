package com.localdiary.android

import com.localdiary.android.data.LocalPhotos
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

// Older text-only drafts and pending messages may omit fields the restore
// format requires. Apply the same defaults when comparing local revisions.
private fun JSONObject.fillChatDefaults(body: JSONObject?) {
    if (!has("day") && body?.has("day") == true) put("day", body.getLong("day"))
    val items = getJSONObject("items")
    for (slot in items.keys()) {
        val entry = items.getJSONObject(slot)
        for (field in listOf("name", "scene", "input")) if (!entry.has(field)) entry.put(field, "")
        if (!entry.has("mine")) entry.put("mine", false)
        if (!entry.has("lines")) entry.put("lines", JSONArray())
    }
}

internal fun writeDraftArchive(zip: ZipOutputStream, photos: LocalPhotos, snapshot: Map<String, *>) {
    val groups = JSONObject()
    val media = mutableMapOf<java.io.File, String>()
    for ((key, raw) in snapshot) {
        val id = key.removePrefix("chats/")
        val group = groups.optJSONObject(id) ?: JSONObject().also { groups.put(id, it) }
        val obj = JSONObject(raw as String).withQuickDefaults(key)
        // A picker receipt belongs to the source activity, never to a restored draft.
        obj.remove("photoReceipt")
        obj.remove("baseVersion") // The baseline includes local media identifiers.
        if (key.startsWith("chats/")) {
            obj.fillChatDefaults(if (obj.has("day")) null else (snapshot[id] as? String)?.let(::JSONObject))
        } else if (!obj.has("photos") && (obj.has("body") || obj.has("title"))) {
            obj.put("photos", JSONArray())
        }
        if (obj.has("photos")) {
            val refs = obj.strings("photos")
            val paths = refs.map { ref ->
                val file = photos.readableFile(ref)
                media.getOrPut(file) {
                    val path = "draft-media/${media.size}"
                    zip.attachment(path,file)
                    path
                }
            }
            obj.put("photos", JSONArray(paths))
            refs.indexOf(obj.optString("source")).takeIf { it >= 0 }?.let { obj.put("source", paths[it]).put("sourceIndex", it) }
        }
        group.put(if (key.startsWith("chats/")) "chat" else "body", obj)
    }
    zip.part("drafts.json") { it.write(groups.toString().toByteArray(Charsets.UTF_8)) }
}

// If a later import step fails, roll back only pairs we still own. A newer
// local edit to either half also keeps its staged files and pending messages.
internal fun rollbackDraftArchive(
    photos: LocalPhotos, previous: Map<String, String?>, inserted: Map<String, String>,
    staged: Collection<String>, copied: Collection<String>
) {
    val prefs = photos.draftPreferences
    if (previous.isNotEmpty()) {
        val latest = prefs.all
        val rollback = prefs.edit()
        for (keys in previous.keys.groupBy { it.removePrefix("chats/") }.values) {
            if (keys.all { latest[it] == inserted[it] }) {
                for (key in keys) rollback.putString(key, previous[key])
            }
        }
        // A failed commit can still leave the new values in memory. Keep
        // the bytes on disk until we know which state survived.
        if (!rollback.commit()) return
    }
    val remaining = prefs.all
    unusedByDrafts(remaining, staged).forEach(photos::discardDraftPhoto)
    unusedByDrafts(remaining, copied).forEach(photos::remove)
}

internal data class DraftCounts(val count: Int = 0, val images: Int = 0, val skipped: Int = 0, val separated: Int = 0)

// Only the application's own file store shares the open editors. Independent
// archives can legitimately have the same IDs in another preferences file.
internal val LocalPhotos.liveDrafts: DiaryDrafts?
    get() = (context.applicationContext as? DiaryApplication)?.takeIf { it.photos === this }?.drafts

internal class RestoreEditorBusy : IllegalStateException("请先退出正在编辑的记录，或选择「两份都留」。")

// Main is where an editor can attach, including a widget or a stopped window.
// Keep the last check together with publishing the new preferences. Parsing,
// hashing and copying files all happen off the main thread.
internal suspend fun DiaryDrafts?.publishRestore(keys: Collection<String>, publish: () -> Unit) {
    val store = this ?: return publish()
    withContext(Dispatchers.Main.immediate) {
        if (keys.any(store::isEditing)) throw RestoreEditorBusy()
        publish()
    }
}

// Different draft attachments can point to one file in the ZIP. They receive
// distinct IDs on import, so tray membership must be checked by slot, not path.
internal fun JSONObject.checkDraftMedia(key: String) {
    val paths = strings("photos")
    if (has("sourceIndex")) {
        val slot = getInt("sourceIndex")
        val source = optString("source")
        require(slot in paths.indices && (source !in paths || paths[slot] == source)) {
            "草稿照片信息来源不一致"
        }
    }
    if (isQuickDraft(key) || key.startsWith("moment/")) return
    val placed = attachedPhotos()
    val inTray = mutableSetOf<Int>()
    if (has("traySlots")) {
        val slots = getJSONArray("traySlots")
        for (i in 0 until slots.length()) {
            val slot = slots.getInt(i)
            require(slot in paths.indices && inTray.add(slot)) { "草稿照片托盘位置异常" }
        }
    }
    require((placed.size until paths.size).all { it in inTray }) { "草稿照片托盘不完整" }
    // Validate split points without allocating a second copy of every text run
    // each time autosave compares the old and new draft.
    val cuts = photoOffsets()
    if (cuts.isNotEmpty()) {
        require(cuts.size == placed.size) { "草稿照片数量不符" }
        val length = optString("body").length
        var previous = 0
        for (end in cuts) {
            require(end in previous..length) { "草稿照片位置异常" }
            previous = end
        }
    }
}

private fun draftRevision(body:JSONObject?,chat:JSONObject?,hash:(String)->String):String {
    val data=body?.let{JSONObject(it.toString())}
    data?.remove("updatedAt")
    data?.remove("position")
    data?.remove("photoReceipt")
    data?.remove("baseVersion")
    if (data != null && !data.has("photos")) data.put("photos", JSONArray())
    if(data?.has("photos")==true){
        val paths=data.strings("photos")
        val index=data.optInt("sourceIndex",paths.indexOf(data.optString("source")))
        data.remove("sourceIndex")
        if(index in paths.indices)data.put("source",index)
        data.put("photos",JSONArray(paths.map(hash)))
    }
    val conversation=chat?.let{JSONObject(it.toString()).apply { remove("updatedAt"); fillChatDefaults(data) }}
    return versionOf(JSONArray().put(data).put(conversation).toString())
}

internal suspend fun restoreDraftArchive(zip: ZipFile, photos: LocalPhotos, restore: Boolean, staged: MutableList<String>, inserted: MutableMap<String, String>,plan:RestorePlan, previous:MutableMap<String,String?>): DraftCounts {
    if (zip.getEntry("drafts.json") == null) return DraftCounts()
    val groups = JSONObject(zip.document("drafts.json"))
    val prefs = photos.draftPreferences
    val edit = prefs.edit()
    val restoredSources = mutableMapOf<String, String>()
    var count = 0
    var images = 0
    var skipped = 0
    var separated = 0
    val editors = photos.liveDrafts
    // Make both the decision and the final compare-before-write against the
    // same pair. An unreadable part makes the entire slot occupied, not free.
    val local = prefs.all
    val expected = mutableMapOf<String, String?>()
    // After an empty editor closes there may be no primary left at all.
    // Only hash a new draft's media when a generated copy could exist.
    // restoreCopyId uses UUID.nameUUIDFromBytes (version 3).
    val copyPrefixes = local.keys.mapNotNullTo(hashSetOf()) { raw ->
        val key = raw.removePrefix("chats/")
        val suffix = key.substringAfterLast('/')
        if (suffix.length == 36 && suffix[14] == '3') key.dropLast(36) else null
    }
    val blocked = "!unreadable" // Cannot equal a base64 revision.
    fun revision(key:String):String? {
        val pair = readDraftPair(key, local[key], local["chats/$key"]) ?: return blocked
        val body = pair.body
        if (body == null && pair.chat == null) return null
        return try {
            if (!isQuickDraft(key) && !key.startsWith("moment/")) body?.mergeDraftTitle()
            draftRevision(body, pair.chat) { ref ->
                val file = photos.readableFile(ref)
                if (file.isFile) file.inputStream().contentHash() else "missing:$ref"
            }
        } catch (_: IllegalArgumentException) {
            blocked // A malformed old attachment ID cannot be compared.
        } catch (_: ClassCastException) {
            blocked // A damaged attachment-source preference is also occupied.
        } catch (_: java.io.IOException) {
            blocked
        } catch (_: SecurityException) {
            blocked
        }
    }
    val copiedPeople = plan.links.keys.any { it.startsWith("person/") }
    val copiedMoments = plan.links.any { (key, dest) ->
        key != dest && (key.startsWith("thought/") || key.startsWith("food/"))
    }
    // A previous restore's copy can itself be a draft in this ZIP. Reserve
    // every incoming destination before allocating any more copies.
    val routes = groups.keys().asSequence().associateWith { sourceKey ->
        require(sourceKey.isNotBlank() && !sourceKey.startsWith("chats/"))
        val body = groups.getJSONObject(sourceKey).optJSONObject("body")
        val food=sourceKey.startsWith("moment/") && (isFoodDraft(sourceKey.removePrefix("moment/")) || !body?.optString("kind").isNullOrBlank())
        val moment=sourceKey.startsWith("moment/")
        val raw=sourceKey.removePrefix("moment/")
        val parent=if(moment)(if(food)"food/" else "thought/")+raw else "diary/$raw"
        val target=plan.links[parent]?.let{(if(moment)"moment/" else "")+it.substringAfter('/')}?:sourceKey
        target to food
    }
    val reserved = routes.values.mapTo(mutableSetOf()) { it.first }
    val claimed = mutableSetOf<String>()
    drafts@ for ((sourceKey, route) in routes) {
        val (target, food) = route
        val moment = sourceKey.startsWith("moment/")
        val group = groups.getJSONObject(sourceKey)
        val body = if (group.has("body")) group.getJSONObject("body") else null
        body?.remove("photoReceipt")
        body?.remove("baseVersion")
        val chat = if (group.has("chat")) group.getJSONObject("chat") else null
        require(body != null || chat != null)
        checkedDraftPair(sourceKey, body, chat)
        chat?.fillChatDefaults(body)
        // Decisions refer to the original backup. Stored drafts refer to the selected local copies.
        val current = if (target in claimed) blocked else revision(target)
        if (current == null && target == sourceKey) {
            require(!plan.hasDecision("draft/$sourceKey")) { "本机草稿已变化，请重新预览备份" }
        }
        val active = editors?.isEditing(target) == true
        val prefix = when { food -> "moment/new-food/"; moment || isQuickDraft(target) -> "quick/"; else -> "new-diary/" }
        val remote = if (current != null || active || prefix in copyPrefixes) draftRevision(body, chat, plan::incoming) else null
        if (!moment && !isQuickDraft(sourceKey)) body?.mergeDraftTitle()
        // Do this before comparing revisions, including uninserted chat drafts.
        // A copied person must not turn back into their local namesake on reopening.
        if ((copiedPeople || copiedMoments) && body != null && !moment && !isQuickDraft(sourceKey)) {
            body.relinkDraftBody(plan)
        }
        if (copiedPeople) {
            if (body != null && body.has("dialogue")) {
                body.put("dialogue", body.getString("dialogue").relinkThoughtDialogue(plan::person))
            }
            chat?.getJSONObject("items")?.let { items ->
                for (slot in items.keys()) items.getJSONObject(slot).relinkChatDraft(plan)
            }
        }
        body?.let{ obj->
            for(field in listOf("added","removed","previous")) if(obj.has(field)){
                obj.put(field,JSONArray(obj.strings(field).map { value->
                    if(field=="previous")plan.link(value) else plan.link("person/$value").removePrefix("person/")
                }))
            }
        }
        // A topic copied on restore has its own ID. A pending add/remove must
        // follow the copy rather than change an unrelated local topic.
        body?.optJSONObject("links")?.let { value ->
            val pending=DiaryLinks.read(value)
            val changes=pending.topics
            fun topicId(value:String)=plan.link("kept/"+value).removePrefix("kept/")
            val topics=changes.copy(added=changes.added.mapTo(linkedSetOf(),::topicId),
                removed=changes.removed.mapTo(linkedSetOf(),::topicId))
            // Never teach a nickname to a different profile after a conflict.
            fun visitId(id:String)=plan.link("visit/"+id).removePrefix("visit/")
            body.put("links",pending.copy(topics=topics,wish=pending.wish?.let(::topicId),
                visitAdds=pending.visitAdds.mapTo(linkedSetOf(),::visitId),
                visitRemoves=pending.visitRemoves.mapTo(linkedSetOf(),::visitId),
                chats=pending.chats.mapValues{(_,hints)->
                hints.withoutConflicts(plan)
            }).json())
        }
        var id=target
        if (remote != null) {
            fun preview(obj:JSONObject?)=obj?.optString("body")?.take(100)?.takeIf{it.isNotBlank()}
                ?: obj?.optString("drink")?.takeIf{it.isNotBlank()} ?: "附件或对话草稿"
            val linked=draftRevision(body,chat,plan::incoming)
            if(current==linked){skipped++;continue}
            val key = "draft/$sourceKey"
            fun copyRevision(other: String): String? {
                if (other in reserved || other in claimed) return blocked
                val saved = revision(other)
                if (saved == null && editors?.isEditing(other) == true) return blocked
                return if (saved == linked) remote else saved
            }
            if (current == blocked || current == null || (active && !plan.hasDecision(key))) {
                // An open editor may only have an in-memory document. Never
                // hand that key a different body, tray or pending conversation.
                if (current == blocked) require(!plan.hasDecision(key)) { "本机草稿已变化，请重新预览备份" }
                var index = 0
                while (true) {
                    val candidate = prefix + restoreCopyId(key, remote, index++)
                    val saved = copyRevision(candidate)
                    if (saved == null) {
                        if (current == blocked || active) id = candidate
                        if (active) separated++
                        break
                    }
                    if (saved == remote) { skipped++; continue@drafts }
                }
            } else {
                val saved = (local[target] as? String)?.let(::JSONObject)
                id = plan.target(key,target,"草稿 · 未保存的内容",current,remote,
                    preview(saved),preview(body),copyPrefix=prefix) { copyRevision(it) } ?:continue
            }
        }
        check(claimed.add(id))
        if(restore){
            if (editors?.isEditing(id) == true) throw RestoreEditorBusy()
            for(key in listOf(id,"chats/$id")){
                expected[key] = local[key] as String?
                edit.remove(key)
            }
        }
        if (body != null) {
            val paths = body.strings("photos")
            val refs = paths.map { path ->
                require(path.matches(Regex("draft-media/[0-9]+")))
                val entry = requireNotNull(zip.getEntry(path)) { "缺少草稿附件" }
                require(entry.size > 0)
                val options = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                zip.getInputStream(entry).use { android.graphics.BitmapFactory.decodeStream(it, null, options) }
                if (options.outWidth > 0) images++
                if (!restore) path else {
                    val sourceId = restoredSources.getOrPut(path) { UUID.randomUUID().toString() }
                    photos.restoreDraftPhoto(sourceId, entry.size) { zip.getInputStream(entry) }.also(staged::add)
                }
            }
            val sourceIndex = body.optInt("sourceIndex", paths.indexOf(body.optString("source")))
            if (sourceIndex in refs.indices) body.put("source", refs[sourceIndex])
            body.remove("sourceIndex")
            body.put("photos", JSONArray(refs))
            inserted[id] = body.toString()
        }
        if (chat != null) inserted["chats/$id"] = chat.toString()
        count++
    }
    if (restore && count > 0) {
        inserted.forEach { (key, value) -> edit.putString(key, value) }
        editors.publishRestore(claimed) {
            val latest = prefs.all
            require(expected.all { (key, value) -> latest[key] == value }) { "本机草稿已变化，请重新预览备份" }
            previous.putAll(expected)
            check(edit.commit()) { "无法保存草稿" }
        }
    }
    return DraftCounts(count, images, skipped, separated)
}

internal fun RestorePlan.person(id: String): String = link("person/$id").removePrefix("person/")

private fun JSONObject.relinkDraftBody(plan: RestorePlan) {
    val original = DiaryPhotoLayout.from(optString("body"), attachedPhotos(), photoOffsets())
    val position = optJSONArray("position")
    val caret = position?.optInt(1) ?: 0
    var afterQuotes = caret
    val linked = original.relinkMomentSources(plan::link) { run, end, delta ->
        if (position?.optInt(0) == run && end <= caret) afterQuotes += delta
    }
    // Chat positions are relative to the text after the quote IDs changed.
    var afterChats = afterQuotes
    val next = linked.relinkChatMembers(plan::person) { run, end, delta ->
        if (position?.optInt(0) == run && end <= afterQuotes) afterChats += delta
    }
    if (next === original) return
    put("body", next.body)
    if (photoOffsets().isNotEmpty()) put("photoOffsets", JSONArray(next.offsets))
    if (afterChats != caret) position?.put(1, afterChats)
}

private fun JSONObject.relinkChatDraft(plan: RestorePlan) {
    fun relink(row: JSONArray, at: Int) {
        val id = row.optString(at)
        val linked = plan.person(id)
        if (linked != id) row.put(at, linked)
    }
    optJSONArray("members")?.let { members ->
        for (i in 0 until members.length()) relink(members.getJSONArray(i), 0)
    }
    val lines = getJSONArray("lines")
    for (i in 0 until lines.length()) relink(lines.getJSONArray(i), 2)
    if (has("speaker")) put("speaker", plan.person(getString("speaker")))
    optJSONObject("hints")?.let { put("hints", ChatHints.read(it).withoutConflicts(plan).json()) }
}

private fun ChatHints.withoutConflicts(plan:RestorePlan):ChatHints =
    only((names.keys+avatars.keys).filterTo(mutableSetOf()){ "person/"+it !in plan.links })
