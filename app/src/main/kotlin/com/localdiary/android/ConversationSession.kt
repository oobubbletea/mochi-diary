package com.localdiary.android

import android.content.res.AssetManager
import androidx.compose.runtime.*
import com.localdiary.android.data.LocalPhotos
import kotlinx.coroutines.*

// Application data only. Never retain an Activity, a composable, or its callbacks.
// The durable ChatDraft contains text and confirmed speaker choices, not screenshots.
internal class ConversationSession(
    private val scope: CoroutineScope,
    original: DiaryPiece.Conversation?,
    draft: ChatDraft?,
    initialHints: ChatHints,
) {
    // Confirmation and ON_PAUSE can run back-to-back. Never put a closed
    // draft back after insertion, or encode an unchanged transcript on rotation.
    private var lastSaved = draft
    private var blankGroup: SavedChatGroup? = null
    private var closed = false

    fun persist(value: ChatDraft?, write: (ChatDraft?) -> Unit) {
        if (closed) return
        // Looking at a preset and backing out must not create an empty draft.
        val pendingDraft = value?.takeUnless {
            blankGroup!=null && it.lines.isEmpty() && it.input.isEmpty() && it.hints.empty &&
                blankGroup==SavedChatGroup(it.name,it.scene,it.members)
        }
        if (pendingDraft == lastSaved) return
        write(pendingDraft)
        lastSaved = pendingDraft
    }

    fun close() {
        closed = true
        lastSaved = null
        cancelScan()
    }

    val scene = mutableStateOf(draft?.scene ?: original?.scene.orEmpty())
    val name = mutableStateOf(draft?.name ?: original?.partnerName.orEmpty())
    val lines = mutableStateOf<List<ChatLine>>(draft?.lines ?: original?.messages.orEmpty().toList())
    val editing = mutableStateOf(draft?.lines?.indexOfFirst { it.text.isBlank() }?.takeIf { it >= 0 })
    val mine = mutableStateOf(draft?.mine ?: false)
    class Removed(val index: Int, val message: ChatLine)
    var removed by mutableStateOf<Removed?>(null)
        private set

    fun insertLine(anchor: Int, after: Boolean): Int? {
        val current = lines.value
        val neighbour = current.getOrNull(anchor) ?: return null
        if (current.any { it.text.isBlank() }) return null
        finishRemoval()
        val index = if (after) anchor + 1 else anchor
        lines.value = ArrayList(current).apply { add(index, neighbour.copy(text = "")) }
        editing.value = index
        return index
    }

    // Destination is the final row index, after lifting the original out.
    fun moveLine(from: Int, to: Int): Boolean {
        val current = lines.value
        if (from !in current.indices || to !in current.indices || from == to ||
            current.any { it.text.isBlank() }) return false
        finishRemoval()
        lines.value = ArrayList(current).apply { add(to, removeAt(from)) }
        editing.value = when (val i = editing.value) {
            null -> null
            from -> to
            in (from + 1)..to -> i - 1
            in to until from -> i + 1
            else -> i
        }
        return true
    }

    fun removeLine(index: Int) {
        val previous = lines.value.getOrNull(index) ?: return
        editing.value = null
        removed = Removed(index, previous)
        lines.value = ArrayList(lines.value).apply { removeAt(index) }
    }

    fun finishRemoval(previous: Removed? = removed, restore: Boolean = false) {
        if (previous == null || removed !== previous) return
        removed = null
        if (restore) {
            val index = previous.index.coerceAtMost(lines.value.size)
            lines.value = ArrayList(lines.value).apply { add(index, previous.message) }
            if (previous.message.text.isBlank()) editing.value = index
        }
    }
    val members = mutableStateOf<List<ChatMember>>(draft?.members ?: original?.members.orEmpty().toList())
    val speaker = mutableStateOf(draft?.speaker.orEmpty())
    val input = mutableStateOf(draft?.input.orEmpty())
    val hints = mutableStateOf(draft?.hints ?: initialHints)
    val choosingMethod = mutableStateOf(original == null && draft == null)
    // Only a fresh editor has a method picker. Never replace work in progress.
    fun startGroup(group:SavedChatGroup, roster:List<ChatMember>) {
        if(!choosingMethod.value || pending.isNotEmpty() || lines.value.isNotEmpty() ||
            input.value.isNotEmpty() || members.value.isNotEmpty() || roster.size<2)return
        name.value=group.title
        scene.value=group.scene
        members.value=roster
        blankGroup=group.copy(members=roster)
        speaker.value=roster.first().id
        mine.value=false
        choosingMethod.value=false
    }
    val originals = mutableStateOf<List<String>>(emptyList())
    var ordering by mutableStateOf<List<String>>(emptyList())
        private set
    private var failure by mutableStateOf<Pair<String, String>?>(null)
    val failedIndex get() = failure?.let { ordering.indexOf(it.first) } ?: -1
    val error get() = failure?.let {
        val index = failedIndex
        if (index < 0) it.second else "第 " + (index + 1) + " 张" + it.second
    }.orEmpty()
    // Only the current selection can reuse local OCR results. No full screenshot bitmaps.
    private val pages = mutableMapOf<String, ChatScan>()

    fun arrange(refs: List<String>) {
        if (pending.isNotEmpty()) return
        val retained = refs.toCollection(linkedSetOf())
        pages.keys.retainAll(retained)
        failure = failure?.takeIf { it.first in retained }
        ordering = retained.toList()
    }

    var pending by mutableStateOf<List<String>>(emptyList())
        private set
    var progress by mutableIntStateOf(0)
        private set
    var review by mutableStateOf<SpeakerReview?>(null)
        private set
    private var reading: Job? = null

    fun read(refs: List<String>, photos: LocalPhotos, assets: AssetManager) {
        recognize(refs) { uri ->
            val image = photos.decode(uri, 3200) ?: throw java.io.IOException()
            try {
                withContext(Dispatchers.Default) { groupSpeakers(image, readChatScreen(image, assets)) }
            } finally { image.recycle() }
        }
    }

    fun recognize(refs: List<String>, readPage: suspend (String) -> ChatScan) {
        if (refs.isEmpty() || pending.isNotEmpty()) return
        val batch = refs.distinct()
        pages.keys.retainAll(batch.toSet())
        progress = 1
        pending = batch
        ordering = emptyList()
        failure = null
        reading = scope.launch {
            try {
                var result = ChatScan(emptyList(), emptyList())
                for ((index, uri) in batch.withIndex()) {
                    progress = index + 1
                    val page = pages[uri] ?: readPage(uri)
                    ensureActive()
                    if (page.lines.isEmpty()) {
                        failed("没找到文字气泡")
                        return@launch
                    }
                    pages[uri] = page
                    result = result.appendScreen(page)
                }
                pages.clear()
                if (result.speakers.isNotEmpty()) review = SpeakerReview(result)
                else accept(result.lines)
            } catch (cancel: CancellationException) { throw cancel }
            catch (e: Exception) {
                ensureActive()
                failed(when (e) {
                    is java.io.IOException, is SecurityException -> "无法读取，请重新选图"
                    is com.google.mlkit.common.MlKitException -> "未完成文字识别，请重试"
                    else -> "识别失败，请重试"
                })
            }
        }
    }

    private fun failed(reason: String) {
        failure = pending[progress - 1] to reason
        if (pending.size > 1) ordering = pending
        pending = emptyList()
    }

    fun accept(assigned: List<ChatLine>) {
        lines.value = ArrayList(assigned)
        members.value = ArrayList(assigned.mapNotNull { it.author }.distinctBy { it.id })
        speaker.value = members.value.firstOrNull()?.id.orEmpty()
        name.value = members.value.defaultChatTitle()
        originals.value = ArrayList(pending)
        review = null
        pending = emptyList()
        choosingMethod.value = false
    }

    fun cancelScan() {
        reading?.cancel()
        reading = null
        pages.clear()
        failure = null
        ordering = emptyList()
        review = null
        pending = emptyList()
    }
}

// Index-based choices only make sense for the exact scan they came from.
internal class SpeakerReview(val scan: ChatScan) {
    val guests = scan.speakers.indices.map { scan.guest(it) }
    // Number the original rows once. Linking one row must not renumber the
    // others or teach these display labels as aliases.
    val sourceLabels = buildMap<String,String> {
        for(group in guests.groupBy { it.name.lowercase() }.values) {
            group.forEachIndexed { i,guest ->
                put(guest.id,if(group.size==1)guest.name else "${guest.name}（${i+1}）")
            }
        }
    }
    fun sourceLabel(index:Int)=sourceLabels.getValue(guests[index].id)
    val choices = mutableStateOf<Map<Int,ChatMember>>(emptyMap())
    val exceptions = mutableStateOf<Map<Int,ChatMember>>(emptyMap())
    val skipped = mutableStateOf<List<Int>>(emptyList())
    val skippedAvatars = mutableStateOf<List<Int>>(emptyList())
    val choosing = mutableIntStateOf(-1)
    val single = mutableIntStateOf(-1)
    val expanded = mutableIntStateOf(-1)
}
