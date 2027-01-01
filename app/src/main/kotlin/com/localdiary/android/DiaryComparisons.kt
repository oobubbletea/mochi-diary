package com.localdiary.android

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.localdiary.android.data.*
import java.time.*
import java.time.format.DateTimeFormatter

private val savedTime=DateTimeFormatter.ofPattern("yyyy年M月d日 HH:mm:ss")
private fun DiaryVersion.whenChanged()=Instant.ofEpochMilli(savedAt).atZone(ZoneId.systemDefault()).format(savedTime)

// A version can have different galleries from the active entry. Keep swiping
// within the quote or photo group that was opened on this side of the comparison.
internal fun List<DiaryPiece>.versionMediaGroup(ref: String, all: List<String>): List<String> {
    for (piece in this) when (piece) {
        is DiaryPiece.Moment -> if (ref in piece.refs) return piece.refs
        is DiaryPiece.Gallery -> if (ref in piece.refs) return piece.refs
        else -> Unit
    }
    return all
}

@Composable
private fun DiaryPageCard(label:String,entry:DiaryEntry,photos:LocalPhotos,versionTime:Long?=null) {
    val layout=remember(entry){DiaryPhotoLayout.from(entry.markdown,entry.photos,entry.photoOffsets)}
    val parts=remember(layout){layout.readablePieces()}
    val starts=remember(layout){layout.pieces().proseStarts()}
    val ink=remember(entry.lettering){entry.lettering.inkRuns()}
    var viewing by rememberSaveable(entry.id,entry.photos){mutableStateOf<String?>(null)}
    Surface(shape=personalCard,color=QuietSurface.copy(alpha=.58f)) {
        Column(Modifier.fillMaxWidth().padding(17.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
            Text(label,style=MaterialTheme.typography.titleMedium)
            QuietText(listOfNotNull(LocalDate.ofEpochDay(entry.epochDay).format(fullDateFormat),DiaryWeather.label(entry.weather).ifBlank { null },entry.placeName?.takeIf(String::isNotBlank)).joinToString("  ·  "))
            if(entry.moods.isNotEmpty()) MoodSummary(entry.moods)
            parts.forEach { part->when(part) {
                is DiaryPiece.Prose->Text(layout.styledProse(part,starts.getValue(part),ink),
                    fontFamily=journalSerif,style=MaterialTheme.typography.bodyLarge,color=Ink)
                is DiaryPiece.Photo->DiaryPhotoNote(layout.photos[part.index],photos,false,voice=layout.voices[layout.photos[part.index]],onView={viewing=layout.photos[part.index]})
                is DiaryPiece.Gallery->DiaryPhotoGallery(part,photos,voices=layout.voices,onView={viewing=it},enabled=false)
                is DiaryPiece.Moment->DiaryMomentQuote(part,photos,false,view={viewing=it})
                is DiaryPiece.Conversation->DiaryConversation(part)
            } }
        }
    }
    viewing?.takeIf { it in entry.photos }?.let { ref ->
        PhotoViewer(photos, ref, parts.versionMediaGroup(ref, entry.photos), voices = layout.voices,
            sourceKey = "diary/" + entry.id,compareOwner=versionTime?.let{"history/$it/"+entry.id}) { viewing = null }
    }
}

@Composable
internal fun ReadingExtras(entry:DiaryEntry,entries:List<DiaryEntry>,photos:LocalPhotos,db:DiaryDatabase?=null) {
    val app=LocalContext.current.applicationContext as DiaryApplication
    var mode by rememberSaveable(entry.id){mutableIntStateOf(0)}
    val today=currentJournalDay()
    val old=entry.epochDay<today.toEpochDay()
    var more by rememberSaveable(entry.id) {mutableStateOf(false)}
    Box {
        IconButton({more=true}){JournalIcon(JournalIcons.More,"更多阅读操作",Modifier.size(20.dp))}
        JournalActionMenu(more,{more=false}) {
            if(old) JournalMenuOption("那时候的我",icon=JournalIcons.Diary){more=false;mode=1}
            JournalMenuOption("寄给未来的自己",icon=JournalIcons.Envelope){more=false;mode=3}
            JournalMenuOption("历史版本",icon=JournalIcons.Clock){more=false;mode=2}
        }
    }
    if(mode==3) SendDiaryLetter(entry){mode=0}
    if(mode==1)JournalPage("那时候的我",{mode=0},{}) {
        val days=remember(today,entries){entries.filter{it.epochDay==today.toEpochDay()}.sortedBy{it.createdAt}}
        val ago=java.time.temporal.ChronoUnit.DAYS.between(LocalDate.ofEpochDay(entry.epochDay),today)
        LazyColumn(verticalArrangement=Arrangement.spacedBy(15.dp),contentPadding=PaddingValues(bottom=22.dp)) {
            item { PaperScene(Stationery.Post,"相隔 ${ago} 天","写给那时的自己",Modifier.clip(personalCard),large=true) }
            item { DiaryPageCard("那时候",entry,photos) }
            if(days.isEmpty())item {QuietText("今天还没写日记，也可以先给那时的自己留句话。")}
            itemsIndexed(days,key={_,e->e.id}) { i,e->DiaryPageCard(if(days.size>1)"今天 · 第 ${i+1} 篇" else "今天",e,photos) }
            item { RecordComments(entry.id,true,entry.comments,revision = entry::editorRevision) }
        }
    }
    if(mode==2)VersionPages(db?:app.database,entry,photos){mode=0}
}

@Composable internal fun VersionPages(db:DiaryDatabase,entry:DiaryEntry,photos:LocalPhotos,
    initialVersion:Long?=null,close:()->Unit){
    val snapshot by remember(entry.id){db.versions().watch(entry.id)}.collectAsState(initial=null)
    val history=snapshot.orEmpty()
    val op=rememberSaveOperation()
    var selected by rememberSaveable(entry.id,initialVersion){mutableStateOf(initialVersion)}
    var confirm by remember{mutableStateOf(false)}
    val version=history.find{it.savedAt==selected}
    fun back(){if(version==null || initialVersion!=null)close() else {selected=null;op.clearError()}}
    JournalPage(if(version==null)"历史版本" else "对照版本",::back,actions={
        if(history.isNotEmpty() && version==null && initialVersion==null) DeleteAction("清空历史版本",!op.busy){confirm=true}
        if(version!=null && initialVersion==null) Button({confirm=true},enabled=!op.busy,
            colors=ButtonDefaults.buttonColors(containerColor=Ink,contentColor=CardPaper),
            contentPadding=PaddingValues(horizontal=14.dp,vertical=6.dp)) { Text("恢复此版",style=MaterialTheme.typography.labelMedium) }
    },canDismiss=!op.busy){
        if(initialVersion!=null && version==null) {
            if(snapshot!=null) QuietText("这个版本已不在历史记录中")
        } else if(version==null){
            PaperScene(Stationery.Album,"最近三次修改","照片和视频共用原件",Modifier.clip(personalCard),large=true)
            if(history.isEmpty()) QuietText("下次修改并保存后，这里就会留下一份旧稿。")
            LazyColumn(verticalArrangement=Arrangement.spacedBy(10.dp)){
                items(history,key={it.savedAt}){v->
                    val prior=remember(v,entry){v.applyTo(entry)}
                    JournalChoiceRow(v.whenChanged()+" 修改前",prior.markdown.diaryPreview().ifBlank{"${prior.photos.size} 个附件"},JournalIcons.Diary){selected=v.savedAt}
                }
            }
        } else {
            LazyColumn(verticalArrangement=Arrangement.spacedBy(14.dp)){
                if(initialVersion==null) item { PaperScene(Stationery.Album,"对照修改前后","恢复时会保留评论和当前版本",Modifier.clip(personalCard),
                    portrait={MemoryCompanion(Pose.Books,Modifier.width(76.dp))}) }
                if(initialVersion==null) item { DiaryPageCard("当前版本",entry,photos) }
                item { DiaryPageCard(version.whenChanged()+" 修改前",remember(version,entry){version.applyTo(entry)},photos,version.savedAt) }
                if(initialVersion!=null) item { DiaryPageCard("当前版本",entry,photos) }
            }
        }
        if(confirm && (selected==null || version!=null)) {
            val hasDraft=version!=null && photos.hasUnfinishedEntry(entry.id)
            JournalPrompt({confirm=false},title={Text(if(version==null)"清空这篇的历史版本？" else "恢复到这个版本？")},
                text={Column {
                    Text(when {hasDraft->"这篇日记还有草稿或未插入的对话。请先到草稿箱处理，再恢复旧版本。"
                        version==null->"保留当前日记和评论。只在旧版本中使用的附件也会清理。"
                        else->"保留评论，当前内容会存入历史版本。"})
                    op.error?.let { Text(it,color=MaterialTheme.colorScheme.error) }
                }},canDismiss=!op.busy,dismissButton={TextButton({confirm=false},enabled=!op.busy){Text("取消")}},
                confirmButton={TextButton(enabled=!op.busy && !hasDraft,onClick={
                    op.run("日记或附件已变化，请重新打开再试") {
                        db.replaceFromHistory(photos,entry,selected)
                        confirm=false
                        close()
                    }
                }){Text(if(version==null)"清空" else "恢复")}})
        }
    }
}
