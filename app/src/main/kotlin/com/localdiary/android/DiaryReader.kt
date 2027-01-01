package com.localdiary.android

import androidx.compose.foundation.layout.*
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.takeWhile
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import com.localdiary.android.data.DiaryEntry
import com.localdiary.android.data.LocalPhotos
import java.time.LocalDate

@Composable
internal fun DiaryReader(entry: DiaryEntry, photos: LocalPhotos, scroll: LazyListState, focus: SearchFocus?, jump: Boolean, landed: () -> Unit, back: () -> Unit, edit: (() -> Unit)?, entries:List<DiaryEntry> = emptyList(), turn:((String)->Unit)?=null, follow:(String)->Unit = {}) {
    if(edit!=null) MarkOpened("diary/"+entry.id)

    val layout = remember(entry) { DiaryPhotoLayout.from(entry.markdown, entry.photos, entry.photoOffsets) }
    val pieces = remember(layout) { layout.readablePieces() }
    val starts=remember(layout){layout.pieces().proseStarts()}
    val inkRuns=remember(entry.lettering){entry.lettering.inkRuns()}
    val hasMetadata = entry.weather != null || entry.moods.isNotEmpty() || !entry.placeName.isNullOrBlank()
    // Keep saved positions in the old coordinate system for backup compatibility.
    if(edit!=null) key(entry.id,scroll) { ReadingBookmark(entry,scroll,focus!=null, if(hasMetadata) 0 else 1) }
    var lineTop by remember(entry, focus) { mutableIntStateOf(-1) }
    var flash by remember(entry,focus) { mutableStateOf(false) }
    LaunchedEffect(flash) { if(flash){ kotlinx.coroutines.delay(1700); flash=false } }
    // LazyColumn clamps the first jump near the end of a diary before the
    // image decoder has reported its aspect ratio. Re-anchor on resize only.
    LaunchedEffect(flash,focus,entry) {
        if(!flash || focus?.ref==null)return@LaunchedEffect
        val piece = pieces.getOrNull(focus.piece) ?: return@LaunchedEffect
        val target=focus.piece+1
        snapshotFlow {
            val info=scroll.layoutInfo
            val size=info.visibleItemsInfo.firstOrNull {it.index==target}?.size
            size to scroll.isScrollInProgress
        }.takeWhile { (size,moving)-> size!=null && !moving }.collect { (size,_) ->
            val info=scroll.layoutInfo
            val height=info.viewportEndOffset-info.afterContentPadding
            val block=info.visibleItemsInfo.firstOrNull {it.index==target} ?: return@collect
            if(block.offset+block.size>height) {
                val offset=if(piece is DiaryPiece.Moment) (checkNotNull(size)-height).coerceAtLeast(0) else 0
                scroll.scrollToItem(target,offset)
            }
        }
    }
    LaunchedEffect(entry.id, jump, focus) {
        if (!jump || focus == null) return@LaunchedEffect
        if(focus.piece == -2) scroll.scrollToItem(pieces.size+1+(if(entries.isNotEmpty())1 else 0))
        val piece = pieces.getOrNull(focus.piece)
        if (piece != null) {
            val index = focus.piece + 1
            scroll.scrollToItem(index)
            flash=focus.bookmark
            if (piece is DiaryPiece.Prose || (piece is DiaryPiece.Moment && piece.text.isNotEmpty() && focus.ref==null)) {
                val offset = snapshotFlow { lineTop }.first { it >= 0 }
                if (offset > 0) scroll.scrollToItem(index, offset)
            }
        }
        landed()
    }
    var viewing by rememberSaveable(entry.id) { mutableStateOf<String?>(null) }
    val context=LocalContext.current
    var reader by remember { mutableStateOf(context.readStyle()) }
    var options by rememberSaveable { mutableStateOf(false) }
    var quiet by rememberSaveable { mutableStateOf(false) }
    var sentence by rememberSaveable(entry.id){mutableStateOf<String?>(null)}
    sentence?.let { QuotePicker(entry,it){sentence=null} }
    if(options) ReadingOptions(reader,entry.markdown.diaryPreview(),{options=false}){reader=it;it.save(context)}
    BackHandler { if(quiet)quiet=false else back() }
    CompositionLocalProvider(LocalReadingKey provides ("diary/"+entry.id),LocalPhotoInfo provides reader.captions) {
    Column(Modifier.fillMaxSize().background(reader.color)){
    var directory by rememberSaveable(entry.id) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    if(directory) DiaryDirectory(pieces, layout, photos, { directory=false }) { index ->
        directory=false
        scope.launch { scroll.scrollToItem(index + 1) }
    }
    if (edit!=null && !quiet && !directory && !options && focus == null) FeatureTip(Tip.Reader)
    val date=LocalDate.ofEpochDay(entry.epochDay)
    val pastHeading by remember(scroll) { derivedStateOf { scroll.firstVisibleItemIndex > 0 } }
    if(!quiet) CenteredBar(Modifier.padding(horizontal=6.dp,vertical=6.dp),minimumTitleWidthPx=diaryDateWidth(date),leading={
        IconButton(back) { JournalIcon(JournalIcons.Back, "返回") }
        if(pieces.any{it !is DiaryPiece.Prose}) {
            Spacer(Modifier.width(4.dp))
            RaisedIconAction({directory=true}){JournalIcon(JournalIcons.ListView,"日记目录",Modifier.size(20.dp))}
        }
    },trailing={
        RaisedIconAction({options=true},modifier=Modifier.semantics{contentDescription="阅读设置"}){
            androidx.compose.foundation.text.BasicText("Aa", Modifier.padding(horizontal=4.dp),
                maxLines=1, softWrap=false,
                style=MaterialTheme.typography.titleMedium.copy(
                    fontFamily=journalSerif,color=LocalContentColor.current,lineHeight=1.2.em),
                autoSize=androidx.compose.foundation.text.TextAutoSize.StepBased(
                    minFontSize=10.sp,maxFontSize=17.sp))
        }
        if(edit!=null) RaisedIconAction(edit){JournalIcon(JournalIcons.Pencil,"编辑日记")}
    }) {
        androidx.compose.foundation.text.BasicText(if (pastHeading) date.format(fullDateFormat) else "日记",
            maxLines=1,style=MaterialTheme.typography.titleLarge.copy(color=Ink),
            autoSize=androidx.compose.foundation.text.TextAutoSize.StepBased(
                minFontSize=13.sp,maxFontSize=19.sp,stepSize=.5.sp))
    }
    LazyColumn(Modifier.fillMaxSize().pointerInput(Unit){detectTapGestures {quiet=!quiet}}.turnDiary(entry,entries,turn), state = scroll, contentPadding = PaddingValues(horizontal = 22.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            if(!quiet) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Text(date.dayOfMonth.toString().padStart(2,'0'), fontFamily = androidx.compose.ui.text.font.FontFamily.Serif,
                        fontSize = 48.sp, lineHeight = 54.sp, color = Ink)
                    Column(Modifier.weight(1f).padding(start = 14.dp)) {
                        Text("${date.year}年${date.monthValue}月", style = MaterialTheme.typography.titleMedium)
                        Text(date.dayOfWeek.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.CHINA),
                            style = MaterialTheme.typography.bodyMedium, color = SecondaryInk)
                    }
                    ReadingCompanion(Modifier.fillMaxWidth(.30f).wrapContentWidth().widthIn(max = 100.dp).fillMaxWidth())
                }
                HorizontalDivider(color = Hairline)
                if (hasMetadata) FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    itemVerticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                ) {
                    androidx.compose.runtime.key(entry.id) { MoodSummary(entry.moods,play=true) }
                    entry.weather?.let { DiaryWeatherButton(it, enabled = true) }
                    entry.placeName?.takeIf { it.isNotBlank() }?.let {
                        Text(highlightMatches(it, listOfNotNull(focus?.takeIf { anchor -> anchor.piece == -1 }?.word)),
                            modifier=Modifier.openPlace(entry.mapRecord()), style=MaterialTheme.typography.bodySmall, color=SecondaryInk)
                    }
                }
            }
        }
        itemsIndexed(pieces, key = { index, piece -> "${entry.id}/$index/${piece.key}" }) { index, piece ->
            val anchor = focus?.takeIf { it.piece == index }
            val measured: (androidx.compose.ui.text.TextLayoutResult) -> Unit = { text ->
                if (jump && anchor != null) {
                    val offset = anchor.offset.coerceIn(0, text.layoutInput.text.length)
                    lineTop = text.getLineTop(text.getLineForOffset(offset)).toInt()
                }
            }
            val mark=anchor?.bookmark==true && flash
            val emphasis by androidx.compose.animation.core.animateFloatAsState(if(mark).18f else 0f,label="收藏位置")
            androidx.compose.foundation.layout.Column(Modifier.fillMaxWidth().background(Clay.copy(alpha=emphasis),journalFieldShape)) {
            val word=anchor?.takeIf{!it.bookmark || flash}?.word
            when (piece) {
            is DiaryPiece.Prose -> {
                val styled=remember(layout,piece,inkRuns,word) {
                    layout.styledProse(piece,starts.getValue(piece),inkRuns,word)
                }
                val body=styled.text
                var metrics by remember(body){mutableStateOf<androidx.compose.ui.text.TextLayoutResult?>(null)}
                Text(styled,Modifier.pointerInput(body){
                    detectTapGestures(onTap={quiet=!quiet},onLongPress={point->
                        metrics?.let { sentence=sentenceAt(body,it.getOffsetForPosition(point)).takeIf(String::isNotBlank) }
                    })
                },onTextLayout={metrics=it;measured(it)},
                    fontFamily=journalSerif,style=MaterialTheme.typography.bodyLarge.copy(fontSize=reader.bodySize.sp,lineHeight=reader.lineHeight.sp),color=Ink)
            }
            is DiaryPiece.Photo -> {
                val ref = layout.photos[piece.index]
                DiaryPhotoNote(ref, photos, enabled = false, voice=layout.voices[ref], onView = { viewing = ref })
            }
            is DiaryPiece.Gallery -> DiaryPhotoGallery(piece, photos, voices=layout.voices, onView = { viewing = it },initialRef=anchor?.ref)
            is DiaryPiece.Moment -> DiaryMomentQuote(piece, photos, enabled = false, view = { viewing = it }, searchWord = word, measured = measured, initialRef=anchor?.ref)
            is DiaryPiece.Conversation -> DiaryConversation(piece, search = anchor?.takeUnless{it.bookmark})
            }
        } }
        if(!quiet && entries.isNotEmpty()) item(key="links") {
            Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                ReaderVisitLinks(entry.id,date)
                StoryLinks(entry,entries,follow)
            }
        }
        if(!quiet && edit!=null)item(key = "comments") {
            val record=remember(entry){revisitRecords(listOf(entry),emptyList()).single()}
            HorizontalDivider(color=Paper,modifier=Modifier.padding(bottom=4.dp))
            LocalShortcuts.current?.let { actions ->
                TextButton({actions.start(RecordStart(previous="diary/"+entry.id))}) {
                    JournalIcon(JournalIcons.Pencil,null,Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("写后续")
                }
            }
            RecordComments(entry.id,true,entry.comments,focus?.takeIf{it.piece == -2}, revision = entry::editorRevision) {
                KeepRecordAction(record)
                ShareCardAction(record,entry.placeName,resolveDiaryMoods(entry.moods),weather=entry.weather)
                ReadingExtras(entry,entries,photos)
            }
        }
    }
    } }
    viewing?.let { ref ->
        val gallery = pieces.filterIsInstance<DiaryPiece.Moment>().firstOrNull { ref in it.refs }?.refs
            ?: pieces.filterIsInstance<DiaryPiece.Gallery>().firstOrNull { ref in it.refs }?.refs ?: entry.photos
        PhotoViewer(photos, ref, gallery,voices=layout.voices,sourceKey="diary/"+entry.id) { viewing = null }
    }
}
