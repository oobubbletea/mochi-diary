package com.localdiary.android

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.localdiary.android.data.LocalPhotos
import com.localdiary.android.data.Thought
import org.json.JSONObject
import java.time.LocalDate
import java.util.UUID

// Only chat blocks live here. Plain text, including anything pasted by the user,
// is never interpreted as a speaker roster or exposed as internal markup.
internal fun String.thoughtChats() = if (isEmpty()) emptyList() else
    DiaryPhotoLayout(listOf(this), emptyList()).pieces().filterIsInstance<DiaryPiece.Conversation>()

internal fun String.validThoughtDialogue(): Boolean {
    if (isEmpty()) return true
    val ids = mutableSetOf<String>()
    var cursor = 0
    for (chat in thoughtChats()) {
        if (chat.start != cursor || !ids.add(chat.id) || runCatching { UUID.fromString(chat.id) }.isFailure) return false
        cursor = chat.end
    }
    return cursor == length
}

internal fun String.relinkThoughtDialogue(resolve: (String) -> String) =
    if (isEmpty()) this else DiaryPhotoLayout(listOf(this), emptyList()).relinkChatMembers(resolve).body

internal fun Thought.readableThought() = if (dialogue.isEmpty()) text else
    listOf(text, dialogue.diaryPreview()).filter(String::isNotBlank).joinToString("\n")

internal data class ThoughtTranscript(val blocks: String = "", val links: DiaryLinks = DiaryLinks()) {
    fun writeTo(row: JSONObject): JSONObject = row.apply {
        put("dialogue", blocks)
        if (!links.empty) put("links", links.json())
    }
}

internal class ThoughtChats(val drafts: DiaryDrafts, val key: String, draft: JSONObject?, saved: String) {
    var value by mutableStateOf(ThoughtTranscript(draft?.optString("dialogue", saved) ?: saved,
        DiaryLinks.read(draft?.optJSONObject("links"))))
    var pending by mutableStateOf(drafts.hasConversations(key))
    var slot by mutableStateOf<String?>(null)
    var menu by mutableStateOf(false)
    val chats by derivedStateOf { value.blocks.thoughtChats() }

    fun edit(id: String) { slot = id }
    fun insert() { if (pending) menu = true else edit(NEW_CONVERSATION) }
    fun remove(id: String) {
        val chat = chats.find { it.id == id } ?: return
        value = ThoughtTranscript(value.blocks.removeRange(chat.start, chat.end), value.links.withChat(id, ChatHints()))
        drafts.saveConversation(key, drafts.conversationDay(key) ?: LocalDate.now().toEpochDay(), id, null)
        pending = drafts.hasConversations(key)
    }
}

@Composable
internal fun ThoughtChatWindow(state: ThoughtChats, photos: LocalPhotos, session: EditorSession,
                               day: LocalDate, persist: () -> Unit) {
    val drafts = state.drafts
    val key = state.key
    val focus = LocalFocusManager.current
    var restoredSlot by rememberSaveable(key) { mutableStateOf<String?>(null) }
    if (state.menu) ContinueChatMenu(drafts, key, { state.menu = false }) {
        state.menu = false
        state.edit(it)
    }
    val slot = state.slot ?: restoredSlot ?: return
    LaunchedEffect(slot) {
        focus.clearFocus()
        restoredSlot = slot
    }
    val chat = state.chats.find { it.id == slot }
    val id = rememberSaveable(key, slot) { chat?.id ?: UUID.randomUUID().toString() }
    val pending = remember(key, slot) { drafts.conversation(key, slot) }
    val initialHints = state.value.links.chats[id] ?: ChatHints()
    val edit = remember(session, id) {
        session.conversation(id) { ConversationSession(it, chat, pending, initialHints) }
    }
    fun close() {
        session.closeConversation()
        state.slot = null
        restoredSlot = null
    }
    fun updateDraft(draft: ChatDraft?) {
        drafts.saveConversation(key, day.toEpochDay(), slot, draft)
        state.pending = drafts.hasConversations(key)
    }
    var hints = initialHints
    ConversationEditor(chat, photos, pending, ::updateDraft, ::close, initialHints,
        stageHints = { hints = it }, session = edit, insertLabel = "插入碎碎念"
    ) { lines, name, scene, members ->
        val current = state.value
        val start = chat?.start ?: current.blocks.length
        val layout = DiaryPhotoLayout(listOf(current.blocks), emptyList())
        val next = layout.writeConversation(0, start, chat?.end ?: start, id, lines, name, scene, members)
        state.value = ThoughtTranscript(next.body, current.links.withChat(id, hints))
        persist()
        updateDraft(null)
        close()
    }
}

@Composable
internal fun ThoughtChatButton(state: ThoughtChats, enabled: Boolean) {
    IconButton(onClick = state::insert, enabled = enabled) {
        Box(contentAlignment = Alignment.Center) {
            JournalIcon(JournalIcons.Conversation, "对话", Modifier.size(21.dp), tint = Ink)
            if (state.pending) Box(Modifier.align(Alignment.TopEnd).size(7.dp)
                .background(DateAccent, RoundedCornerShape(50))
                .semantics { contentDescription = "有未完成的对话" })
        }
    }
}

@Composable
internal fun ThoughtChatAttachments(state: ThoughtChats, enabled: Boolean) {
    if (state.chats.isEmpty()) return
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (chat in state.chats) key(chat.id) {
            ThoughtChatCard(chat, state.key, editor = state, enabled = enabled)
        }
    }
}

private fun DiaryPiece.Conversation.heading() =
    listOf(partnerName, scene).filter(String::isNotBlank).joinToString(" · ").ifBlank { "对话" } +
        " · " + messages.size + " 条"

@Composable
internal fun ThoughtChatTimeline(row: Thought, reading: Boolean = false) {
    val chats = remember(row.dialogue) { row.dialogue.thoughtChats() }
    for (chat in chats) key(chat.id) {
        ThoughtChatCard(chat, row.id, reading = reading)
    }
}

@Composable
private fun ThoughtChatCard(chat: DiaryPiece.Conversation, owner: String, editor: ThoughtChats? = null,
                            enabled: Boolean = true, reading: Boolean = false) {
    var expanded by rememberSaveable(owner, chat.id) { mutableStateOf(editor != null || reading) }
    var menu by remember { mutableStateOf(false) }
    var removing by rememberSaveable(owner, chat.id) { mutableStateOf(false) }
    if (removing && editor != null) RemoveConversationPrompt({ removing = false }) {
        if (enabled) editor.remove(chat.id)
    }
    val toggleLabel = if (expanded) "收起对话" else "展开对话"
    val toggle = Modifier.clickable(onClickLabel = toggleLabel) { expanded = !expanded }
    val labels = remember(chat.members) { chat.members.speakerLabels() }
    val openEditor: (() -> Unit)? = if (enabled && editor != null) ({
        expanded = true
        editor.edit(chat.id)
    }) else null
    val editing = editor != null
    val gesture = when {
        reading -> Modifier
        !editing -> toggle
        enabled -> Modifier.journalHold("对话选项",chat.id) { menu = true }
        else -> Modifier
    }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
        .background(if (editing || reading) Paper else CardPaper)
        .then(gesture)
        .padding(horizontal = 13.dp, vertical = if (editing) 5.dp else 10.dp),
        verticalArrangement = Arrangement.spacedBy(if (editing) 0.dp else 5.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).then(when {
                editing -> Modifier.heightIn(min = 48.dp).then(toggle)
                reading -> Modifier.heightIn(min = 36.dp).then(toggle)
                else -> Modifier
            }),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                JournalIcon(JournalIcons.Conversation, null, Modifier.size(16.dp), tint = SecondaryInk)
                Text(chat.heading(), Modifier.weight(1f), style = MaterialTheme.typography.labelMedium,
                    color = SecondaryInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
                JournalIcon(JournalIcons.Chevron, toggleLabel,
                    Modifier.size(16.dp).rotate(if (expanded) 180f else 0f), tint = SecondaryInk)
            }
            if (editing) Box {
                IconButton({ menu = true }, enabled = enabled) {
                    JournalIcon(JournalIcons.More, "对话选项", Modifier.size(19.dp), tint = SecondaryInk)
                }
                JournalActionMenu(menu, { menu = false }) {
                    JournalMenuOption("编辑对话", icon = JournalIcons.Pencil) { menu = false; openEditor?.invoke() }
                    JournalMenuOption("移除对话", destructive = true, icon = JournalIcons.Trash) {
                        menu = false; removing = true
                    }
                }
            }
        }
        if (expanded) {
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 300.dp),
                contentPadding = PaddingValues(bottom = if (editing) 8.dp else 0.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(chat.messages.size) { index -> ChatBubble(chat.messages[index], labels, openEditor) }
            }
        } else if (!editing) {
            for (line in chat.messages.take(2)) {
                val speaker = if (!line.mine && line.author == null) chat.partnerName.ifBlank { "对方" }
                    else line.displaySpeaker(labels)
                Text("$speaker：" + line.text, style = MaterialTheme.typography.bodyMedium, fontFamily = journalSerif,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
