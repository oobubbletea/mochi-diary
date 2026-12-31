package com.localdiary.android
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.room.withTransaction
import com.localdiary.android.data.DiaryDatabase
import com.localdiary.android.data.RecordComment
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.UUID

internal enum class CommentProblem(val label: String, val canCopy: Boolean = false) {
    Changed("这条评论已更新，未覆盖新内容。", true),
    Removed("这条评论已删除，输入已保留。", true),
    Reused("这条评论已保存过，内容不同。", true),
    Trashed("原记录在最近删除中，请先恢复。"),
    Unavailable("原记录已不存在，无法修改评论。")
}

internal class CommentConflict(val problem: CommentProblem) : IllegalStateException(problem.label)

internal class CommentSourceChanged(val revision: String, val date: String, val excerpt: String) :
    IllegalStateException("原记录已更新")

internal fun CommentDraft.afterConflict(reason: CommentProblem) = copy(
    problem = reason, copyOnly = copyOnly || reason.canCopy,
    token = if (reason == CommentProblem.Reused) UUID.randomUUID().toString() else token
)

private suspend fun DiaryDatabase.updateComments(id: String, diary: Boolean, source: String?,
    change: (List<RecordComment>) -> List<RecordComment>) {
    withTransaction {
        if (diary) {
            val entry = diaries().find(id) ?: throw CommentConflict(CommentProblem.Unavailable)
            if (entry.deletedAt != null) throw CommentConflict(CommentProblem.Trashed)
            if (source != null) {
                val current = entry.editorRevision()
                if (current != source) throw CommentSourceChanged(current, LocalDate.ofEpochDay(entry.epochDay).format(fullDateFormat),
                    entry.markdown.diaryPreview().take(200).ifBlank { "${entry.photos.size} 个附件" })
            }
            val updated = change(entry.comments)
            if (updated != entry.comments) diaries().save(entry.copy(comments = updated))
        } else {
            val entry = thoughts().find(id)?.takeUnless { it.isFood } ?: throw CommentConflict(CommentProblem.Unavailable)
            if (entry.deletedAt != null) throw CommentConflict(CommentProblem.Trashed)
            if (source != null) {
                val current = entry.editorRevision()
                if (current != source) throw CommentSourceChanged(current, thoughtTime(entry).format(commentClock),
                    entry.text.take(200).ifBlank { "${entry.photos.size} 个附件" })
            }
            val updated = change(entry.comments)
            if (updated != entry.comments) thoughts().save(entry.copy(comments = updated))
        }
    }
}

internal suspend fun DiaryDatabase.appendComment(id: String, diary: Boolean, comment: RecordComment, source: String? = null) {
    require(comment.id.isNotBlank() && comment.text.isNotBlank())
    comment.time()
    updateComments(id, diary, source) { comments ->
        val saved = comments.find { it.id == comment.id }
        when {
            saved == null -> comments + comment
            saved.text == comment.text -> comments // Retried after the first write committed.
            else -> throw CommentConflict(CommentProblem.Reused)
        }
    }
}

/** Check the editor's snapshot inside the same transaction that modifies the latest parent. */
internal suspend fun DiaryDatabase.changeComment(id: String, diary: Boolean, commentId: String, text: String?,
    expected: RecordComment? = null, source: String? = null) {
    require(text == null || text.isNotBlank())
    require(expected == null || expected.id == commentId)
    val replacement = text?.trim()
    updateComments(id, diary, source) { comments ->
        val current = comments.find { it.id == commentId }
        if (current == null) {
            if (expected == null && replacement == null) return@updateComments comments
            throw CommentConflict(CommentProblem.Removed)
        }
        if (expected != null && expected != current) {
            if (current.timestamp == expected.timestamp && current.text == replacement) return@updateComments comments
            throw CommentConflict(CommentProblem.Changed)
        }
        if (replacement == null) comments.filterNot { it.id == commentId }
        else comments.map { if (it.id == commentId) it.copy(text = replacement) else it }
    }
}

private val commentClock = DateTimeFormatter.ofPattern("yyyy年M月d日 HH:mm")

internal fun SearchFocus?.focusedComment(id: String, diary: Boolean, comments: List<RecordComment>): RecordComment? {
    val target = this?.takeIf { it.piece == -2 }?.commentTarget ?: return null
    val owner = (if (diary) "diary/" else "thought/") + id
    if (target.recordKey != owner || target.commentId.isBlank()) return null
    return comments.singleOrNull { it.id == target.commentId }
}

@Composable
internal fun RecordComments(id: String, diary: Boolean, comments: List<RecordComment>, focus:SearchFocus?=null,
    revision: (() -> String)? = null, tools:(@Composable ()->Unit)?=null) {
    val database = LocalAnnualDatabase.current ?: (LocalContext.current.applicationContext as DiaryApplication).database
    var draft by rememberCommentDraft(id, diary, comments)
    val write = key(id, diary) { rememberSaveOperation() }
    var justSaved by remember(id, diary) { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(),verticalAlignment = Alignment.CenterVertically) {
            if (tools==null && comments.isNotEmpty()) Text("评论", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            TextButton(enabled = !write.busy,onClick = {
                write.clearError()
                draft = CommentDraft(source = revision?.invoke())
            }) {
                JournalIcon(JournalIcons.Conversation, null, Modifier.size(17.dp))
                Spacer(Modifier.width(6.dp))
                Text("写评论")
            }
            if(tools!=null) {
                Spacer(Modifier.weight(1f))
                tools()
            }
        }
        if (draft?.unavailable == true) Row(Modifier.fillMaxWidth(),verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { QuietText("未能恢复上次输入的长评论，请重新编辑。") }
            TextButton({ draft = null }) { Text("知道了") }
        }
        var located by rememberSaveable(id,diary,focus){mutableStateOf(false)}
        val target = focus.focusedComment(id, diary, comments)
        comments.forEach { comment ->
            val active = focus?.takeIf { comment.id == target?.id }
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                Text(comment.time().format(commentClock), Modifier.weight(1f),style = MaterialTheme.typography.bodySmall,
                    color = if(active!=null)DateAccent else SecondaryInk)
                IconButton(enabled=!write.busy,onClick={
                    write.clearError()
                    draft = CommentDraft(original = comment, source = revision?.invoke())
                }) { JournalIcon(JournalIcons.Pencil,"编辑评论",Modifier.size(18.dp),tint=SecondaryInk) }
            }
            val requester=remember(id,diary,comment.id){BringIntoViewRequester()}
            val showSaved = justSaved == comment.id
            if(showSaved || (active!=null && !located))LaunchedEffect(active,requester,showSaved){
                withFrameNanos{}
                requester.bringIntoView()
                if (showSaved) justSaved = null
                if (active != null) located=true
            }
            Text(highlightMatches(comment.text,listOfNotNull(active?.word)), Modifier.bringIntoViewRequester(requester).padding(bottom = 8.dp),
                style = MaterialTheme.typography.bodyMedium, fontFamily = journalSerif)
        }
    }
    val edit = draft?.takeUnless { it.unavailable } ?: return
    val original = edit.original
    var confirmDelete by remember(edit.token) { mutableStateOf(false) }
    var review by remember(edit.token) { mutableStateOf<Pair<CommentSourceChanged, Boolean>?>(null) }
    val canCopy = edit.copyOnly
    val exit = editExit(edit.body != original?.text.orEmpty(), write.busy) { draft = null }
    fun submit(delete: Boolean = false, asCopy: Boolean = false, reviewed: String? = null) {
        val current = draft?.takeIf { it.token == edit.token } ?: return
        if (write.busy || current.copyOnly != asCopy || (delete && (original == null || asCopy))) return
        val text = if (delete) null else current.body.trim()
        if (text != null && text.isBlank()) return
        // Old saved states may not have a baseline. Require a review in that
        // case rather than silently adopting the newly loaded record.
        val source = reviewed ?: current.source ?: if (revision == null) null else ""
        write.run(if (delete) "删除失败，请重试" else "未能保存，输入已保留，请重试") {
            try {
                if (original != null && !asCopy) {
                    database.changeComment(id, diary, original.id, text, expected = original, source = source)
                } else {
                    database.appendComment(id, diary, RecordComment(edit.token, ZonedDateTime.now().toString(), checkNotNull(text)), source)
                }
                if (!delete) justSaved = if (original != null && !asCopy) original.id else edit.token
                draft = null
            } catch (changed: CommentSourceChanged) {
                confirmDelete = false
                review = changed to delete
            } catch (conflict: CommentConflict) {
                confirmDelete = false
                draft = current.afterConflict(conflict.problem)
            }
        }
    }
    JournalPage(if(original != null) "编辑评论" else "写评论", exit, actions = {
        if (original != null && !canCopy) RemoveMenu("删除评论",!write.busy){write.clearError();confirmDelete=true}
        if (!canCopy) ConfirmAction("保存评论", edit.body.isNotBlank() && !write.busy) { submit() }
    },canDismiss=!write.busy) {
        Letterhead(Stationery.Dusk,"写给那时的自己", (original?.time()?.toLocalDate() ?: java.time.LocalDate.now()).compactDate())
        RecordInput(edit.body, { value ->
            val current = draft
            if (!write.busy && current != null && current.token == edit.token) draft = current.copy(body = value)
        },
            "后来发生了什么？", Modifier.fillMaxWidth().weight(1f).padding(horizontal=6.dp,vertical=12.dp),
            style=MaterialTheme.typography.bodyLarge,enabled = !write.busy, contentFont = journalSerif)
        if(write.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        edit.problem?.let {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(it.label, Modifier.weight(1f), color = SecondaryInk, style = MaterialTheme.typography.bodySmall)
                if (canCopy) TextButton({ submit(asCopy = true) }, enabled = !write.busy && edit.body.isNotBlank()) {
                    Text("另存新评论")
                }
            }
        }
        write.error?.let {Text(it, color = MaterialTheme.colorScheme.error)}
    }
    review?.let { (changed, delete) ->
        JournalPrompt(onDismissRequest = { review = null }, title = { Text("原记录已更新") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    QuietText(changed.date)
                    Text(changed.excerpt, maxLines = 4, overflow = TextOverflow.Ellipsis, fontFamily = journalSerif)
                }
            }, confirmButton = {
                TextButton({
                    review = null
                    submit(delete = delete, asCopy = canCopy, reviewed = changed.revision)
                }, enabled = !write.busy) {
                    Text(when { delete -> "仍然删除"; canCopy -> "另存新评论"; else -> "仍然保存" })
                }
            }, dismissButton = { TextButton({ review = null }) { Text("取消") } })
    }
    if(confirmDelete) JournalPrompt(onDismissRequest={if(!write.busy)confirmDelete=false},
        title={Text("删除这条评论？")},text={
            Column { Text("原来的记录会保留。")
                write.error?.let {Text(it,color=MaterialTheme.colorScheme.error)} }
        },canDismiss=!write.busy,confirmButton={
            TextButton(enabled=!write.busy,onClick={ submit(delete = true) }) {Text(if(write.busy) "正在删除" else "删除")}
        },dismissButton={TextButton(enabled=!write.busy,onClick={confirmDelete=false}) {Text("取消")}})
}
