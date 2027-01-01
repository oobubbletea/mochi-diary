package com.localdiary.android

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.unit.dp
import com.localdiary.android.data.DiaryEntry
import com.localdiary.android.data.LocalPhotos
import com.localdiary.android.data.Thought
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
internal fun ThoughtReader(entry: Thought, photos: LocalPhotos, entries: List<DiaryEntry>,
                           back: () -> Unit, edit: () -> Unit, focus: SearchFocus? = null) {
    val date = thoughtTime(entry)
    val record = remember(entry) { revisitRecords(emptyList(), listOf(entry)).single() }
    val mood = thoughtMood(entry.mood)
    val work = remember(entry.text) { workNote(entry.text) }
    val body = if (work == null) entry.text else entry.text.substringAfter('\n', "")
    var viewing by rememberSaveable(entry.id) { mutableStateOf<String?>(null) }
    SummaryHeading("碎碎念", back) {
        RaisedIconAction(edit) { JournalIcon(JournalIcons.Pencil, "编辑碎碎念", Modifier.size(20.dp)) }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
            val sheet = RoundedCornerShape(18.dp)
            Column(Modifier.padding(top = 11.dp).fillMaxWidth().shadow(2.dp, sheet)
                .background(CardPaper).padding(horizontal = 18.dp, vertical = 22.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(date.format(DateTimeFormatter.ofPattern("yyyy年M月d日", Locale.CHINA)),
                            style = MaterialTheme.typography.titleMedium)
                        QuietText(date.format(DateTimeFormatter.ofPattern("EEEE · HH:mm", Locale.CHINA)))
                        entry.placeName?.takeIf { it.isNotBlank() }?.let {
                            Box(Modifier.openPlace(entry.mapRecord())) { QuietText(it) }
                        }
                    }
                    if (mood != null) MomentCompanion(mood, Modifier.width(96.dp))
                    else MemoryCompanion(when {
                        work != null -> Pose.Books
                        entry.dialogue.isNotEmpty() -> Pose.Read
                        entry.photos.isNotEmpty() -> Pose.OldPhoto
                        else -> Pose.Daydream
                    }, Modifier.width(90.dp))
                }
                val ink = Hairline
                Canvas(Modifier.fillMaxWidth().height(1.dp)) {
                    drawLine(ink, Offset.Zero, Offset(size.width, 0f), 1.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx())))
                }
                if (work != null) WorkMark(work, Modifier.fillMaxWidth())
                if (body.isNotBlank()) SelectionContainer {
                    Text(body, fontFamily = journalSerif, style = MaterialTheme.typography.bodyLarge)
                }
                if (entry.dialogue.isNotEmpty()) ThoughtChatTimeline(entry, reading = true)
                val single = entry.photos.singleOrNull()
                if (single != null) {
                    Box(Modifier.fillMaxWidth().bookmarkArrival(focus?.ref == single), contentAlignment = Alignment.Center) {
                        PhotoThumbnail(photos, single, Modifier.widthIn(max = 360.dp).heightIn(max = 420.dp)
                            .clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = "查看照片") { viewing = single },
                            usePhotoAspect = true)
                    }
                } else PhotoStrip(photos, entry.photos, 240, { viewing = it }, initialRef = focus?.ref)
                if (mood != null) Row(Modifier.align(Alignment.End), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ThoughtSticker(mood, Modifier.size(30.dp), null)
                    QuietText(mood.label)
                }
            }
            Box(Modifier.rotate(-4f).size(88.dp, 22.dp)
                .background(DateAccent.copy(alpha = 0.24f), RoundedCornerShape(2.dp)))
        }
        RecordComments(entry.id, false, entry.comments, focus, revision = entry::editorRevision) {
            KeepRecordAction(record)
            ShareCardAction(record, entry.placeName, listOfNotNull(mood))
        }
        MomentDiaryLinks(entry.id, entries)
    }
    viewing?.let { PhotoViewer(photos, it, entry.photos, sourceKey = record.source.key) { viewing = null } }
}
