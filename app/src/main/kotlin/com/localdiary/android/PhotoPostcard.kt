package com.localdiary.android

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.room.withTransaction
import com.localdiary.android.data.*
import kotlinx.coroutines.*
import org.json.JSONObject
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.UUID

internal data class PhotoOwner(val key:String,val date:LocalDate,val place:String?)
internal suspend fun DiaryDatabase.ownerOf(ref:String, sourceKey:String?):PhotoOwner? {
    val key = sourceKey ?: diaries().photoOwners(JSONObject.quote(ref)).singleOrNull() ?: return null
    val id = key.substringAfter('/', "")
    return when (key.substringBefore('/')) {
        "diary" -> diaries().find(id)?.takeIf { it.deletedAt == null && ref in it.photos }?.let {
            PhotoOwner(key, LocalDate.ofEpochDay(it.epochDay), it.placeName)
        }
        "thought", "food" -> thoughts().find(id)?.takeIf {
            it.deletedAt == null && ref in it.photos && it.isFood == key.startsWith("food/")
        }?.let { PhotoOwner(key, thoughtTime(it).toLocalDate(), it.placeName) }
        else -> null
    }
}

// Pin both identities across restoration. A reused original may have unrelated
// notes in another record. Never adopt a freshly loaded note as an edit baseline.
internal data class PostcardPin(val owner: String, val ref: String, val fingerprint: String,
    val revision: String?) : java.io.Serializable {
    fun samePhoto(other: PostcardPin) =
        owner == other.owner && ref == other.ref && fingerprint == other.fingerprint
}

internal data class PostcardData(val fingerprint:String, val owner:PhotoOwner, val row:Keepsake?,
    val ref:String, val original:java.io.File) {
    val pin = PostcardPin(owner.key, ref, fingerprint, row?.let {versionOf(it.archiveRow().toString())})
}

// A back is identified by its owner and image, not by the random id assigned
// when the first line was written. Legacy imports could leave multiple rows.
// Preserve distinct paragraphs until the user explicitly edits or clears them.
internal fun List<Keepsake>.asPhotoBack(): Keepsake? {
    if (size < 2) return singleOrNull()
    val ordered = sortedWith(compareByDescending<Keepsake> { it.createdAt }.thenBy { it.id })
    return ordered.first().copy(note = ordered.map { it.note }.distinct().joinToString("\n\n"))
}

internal fun List<Keepsake>.groupPhotoBacks() = filter { it.kind == "postcard" && it.note.isNotBlank() }
    .groupBy { it.recordKeys to it.sourcePhotoKey }.values.mapNotNull { it.asPhotoBack() }

internal suspend fun KeepsakeDao.photoBackRows(owner:String, fingerprint:String) =
    postcards(fingerprint).filter { it.recordKeys == listOf(owner) }

private suspend fun DiaryDatabase.latestPostcard(owner:String, fingerprint:String) =
    keepsakes().photoBackRows(owner, fingerprint).asPhotoBack()

internal fun String.isPendingPhoto() = startsWith("draft:") || startsWith("content:")

internal suspend fun DiaryDatabase.postcard(photos:LocalPhotos,ref:String,sourceKey:String?=null):PostcardData? {
    if (ref.isPendingPhoto()) return null
    val file = photos.original(ref)
    if (!photos.readableImage(ref)) return null
    val fingerprint = withContext(Dispatchers.IO) { file.photoKey() }
    return withTransaction {
        val owner = ownerOf(ref,sourceKey) ?: return@withTransaction null
        if (file.photoKey() != fingerprint) return@withTransaction null
        PostcardData(fingerprint, owner, latestPostcard(owner.key, fingerprint), ref, file)
    }
}

internal suspend fun DiaryDatabase.currentPostcard(photos: LocalPhotos, showing: String, data: PostcardData): Boolean {
    return try {
        val display = photos.original(showing)
        withTransaction {
            ownerOf(data.ref, data.owner.key) == data.owner &&
                latestPostcard(data.owner.key, data.fingerprint) == data.row &&
                data.original.photoKey() == data.fingerprint &&
                (display == data.original || display.photoKey() == data.fingerprint)
        }
    } catch (cancel:CancellationException) { throw cancel }
      catch (_:Exception) { false }
}

internal suspend fun DiaryDatabase.writePostcard(ref:String,data:PostcardData,note:String)=withTransaction {
    check(ref == data.ref && ownerOf(ref,data.owner.key)?.key == data.owner.key)
    check(data.original.photoKey() == data.fingerprint)
    val dao=keepsakes()
    val keys=listOf(data.owner.key)
    val rows=dao.photoBackRows(data.owner.key, data.fingerprint)
    val old=rows.asPhotoBack()
    val next = note.trim()
    if (old?.note.orEmpty() == next) return@withTransaction
    check(old==data.row)
    for (row in rows) if (row.id != old?.id) dao.delete(row.id)
    if (next.isEmpty()) {
        if(old!=null)dao.delete(old.id)
    } else {
        val base=old ?: Keepsake(UUID.randomUUID().toString(),"postcard","照片背面",recordKeys=keys,sourcePhotoKey=data.fingerprint)
        dao.save(base.copy(note=next,createdAt=System.currentTimeMillis()))
    }
}

// Save alongside the viewer. Dialog content can leave composition before the
// containing tab's SaveableStateHolder takes its snapshot.
internal class PostcardEditorState(
    val ref:String, val owner:String?, val input:LongTextState,
    val pin:MutableState<PostcardPin?>, val edited:MutableState<Boolean>, val printing:MutableState<Boolean>
)

@Composable internal fun rememberPostcardEditor(ref:String,sourceKey:String?,ownerOf:((String)->String?)?):PostcardEditorState {
    // A disappearing explicit owner is not permission to use another record.
    val owner = rememberSaveable(ref) {
        mutableStateOf(if (ownerOf != null) ownerOf(ref).orEmpty() else sourceKey)
    }
    val input=rememberLongText("postcard/$ref")
    val pin=rememberSaveable(ref){mutableStateOf<PostcardPin?>(null)}
    val edited=rememberSaveable(ref){mutableStateOf(false)}
    val printing=rememberSaveable(ref){mutableStateOf(false)}
    return remember(ref,owner,input,pin,edited,printing) {
        PostcardEditorState(ref,owner.value,input,pin,edited,printing)
    }
}

@Composable internal fun PostcardBack(photos:LocalPhotos,editor:PostcardEditorState,onTurn:()->Unit,
    exit:MutableState<(() -> Unit)?>,resolveSource:(suspend (String)->PhotoOrigin?)?) {
    val ref=editor.ref
    val sourceKey=editor.owner
    val app=photos.context.applicationContext as DiaryApplication
    val db=LocalAnnualDatabase.current ?: app.database
    val focus=androidx.compose.ui.platform.LocalFocusManager.current
    val op=rememberSaveOperation()
    var loaded by remember(ref){mutableStateOf(false)}
    var data by remember(ref){mutableStateOf<PostcardData?>(null)}
    var caption by remember(ref){mutableStateOf("")}
    var pin by editor.pin
    val input=editor.input
    var edited by editor.edited
    var printing by editor.printing
    var leaving by remember(ref){mutableStateOf(false)}
    var review by remember(ref){mutableStateOf<PostcardData?>(null)}
    var refresh by remember(ref){mutableIntStateOf(0)}
    var failed by remember(ref){mutableStateOf(false)}
    val original=data?.row?.note.orEmpty()
    val text=if(edited) input.value else original
    val changed=edited && (data==null || text.trim()!=original)
    val ready=loaded && data!=null && !op.busy && !input.unavailable
    guardProfileReturn(changed, op.busy)
    fun leave(){if(!op.busy){if(changed)leaving=true else onTurn()}}
    LaunchedEffect(changed){if(!changed)leaving=false}
    SideEffect {exit.value={leave()} }
    DisposableEffect(ref){onDispose {exit.value=null}}

    suspend fun resolve():PostcardData? {
        val baseline=pin
        val found=if(resolveSource==null) null else resolveSource(ref) ?: return null
        val origin=found?.ref ?: ref
        val owner=found?.key ?: sourceKey ?: baseline?.owner
        if (baseline != null && (baseline.ref != origin || baseline.owner != owner)) return null
        val fresh = db.postcard(photos,origin,owner) ?: return null
        if (baseline != null && !baseline.samePhoto(fresh.pin)) return null
        if (origin != ref && !db.currentPostcard(photos,ref,fresh)) return null
        return fresh
    }

    LaunchedEffect(ref,refresh) {
        loaded=false
        failed=false
        data=null
        caption=""
        try {
            val fresh=resolve()
            if((fresh==null && pin!=null) || (edited && pin==null)) {
                printing=false
                return@LaunchedEffect
            }
            if(pin!=fresh?.pin || input.unavailable || fresh==null) printing=false
            if(!edited) pin=fresh?.pin
            data=fresh
        } catch(e:CancellationException){throw e}
          catch(_:Exception){failed=true}
        finally {loaded=true}
    }
    // The local location index can be slow to open. A missing caption should
    // never block typing or turn a successfully loaded note into a read error.
    LaunchedEffect(ref,data,loaded) {
        if(!loaded || failed || (data==null && (pin!=null || edited))) {
            caption=""
            return@LaunchedEffect
        }
        val owner=data?.owner
        val exif=try { photos.capture(ref) }
            catch(e:CancellationException){throw e}
            catch(_:Exception){PhotoCapture()}
        val date=exif.time?.format(DateTimeFormatter.ofPattern("yyyy.MM.dd   HH:mm"))
            ?:owner?.date?.format(DateTimeFormatter.ofPattern("yyyy.MM.dd"))?.let{"记录于  "+it}
        val place=owner?.place?.takeIf { it.isNotBlank() }?.let{"记录地点 · "+it}
        caption=listOfNotNull(date,place).joinToString("\n")
        if(exif.latitude!=null && exif.longitude!=null) {
            val gps=try { app.placeNames.find(exif.latitude,exif.longitude,detailedOnline=false) }
                catch(e:CancellationException){throw e}
                catch(_:Exception){null}
            if(gps!=null) caption=listOfNotNull(date,gps).joinToString("\n")
        }
    }

    fun save(confirmed:PostcardPin?=null) {
        if (!ready || !changed) return
        val expected = confirmed ?: pin ?: return
        val value = input.value.trim()
        op.run("未能保存，请重试") {
            val fresh=resolve()
            when {
                fresh==null -> data=null
                fresh.row?.note.orEmpty()==value -> onTurn()
                expected!=fresh.pin || (value.isEmpty() && confirmed==null) -> review=fresh
                else -> { db.writePostcard(fresh.ref,fresh,value); onTurn() }
            }
        }
    }
    fun refreshBack(){
        op.clearError()
        printing=false
        refresh++
    }
    Column(Modifier.fillMaxSize().background(Paper).safeDrawingPadding().imePadding()){
        CenteredBar(Modifier.padding(horizontal=10.dp,vertical=5.dp),measureTitleText=true,leading={
            IconButton({leave()},enabled=!op.busy){JournalIcon(JournalIcons.Back,"回到正面")}
        },trailing={ConfirmAction("保存留言",changed && ready) {save()}}) { BarTitle("照片背面") }
        op.error?.let{ Text(it,Modifier.padding(horizontal=22.dp),color=MaterialTheme.colorScheme.error) }
        Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(horizontal=22.dp,vertical=18.dp),
            verticalArrangement=Arrangement.Center,horizontalAlignment=Alignment.CenterHorizontally) {
            Column(Modifier.widthIn(max=390.dp).fillMaxWidth().shadow(6.dp,RoundedCornerShape(6.dp))
                .background(Color.White).padding(15.dp)) {
                Column(Modifier.fillMaxWidth().background(Color(0xfff4f3ef)).padding(19.dp),
                    verticalArrangement=Arrangement.spacedBy(14.dp)){
                    Row(verticalAlignment=Alignment.CenterVertically){
                        Text(caption,Modifier.weight(1f),style=MaterialTheme.typography.labelMedium,color=SecondaryInk)
                        Image(painterResource(R.drawable.drink_booth_mail),null,Modifier.size(62.dp).rotate(7f))
                    }
                    HorizontalDivider(color=Color(0xffdeddd6))
                    if(!loaded)LinearProgressIndicator()
                    else if(data!=null || edited) RecordInput(text,{input.value=it;edited=true;op.clearError()},"给这张照片写几句话…",
                        Modifier.fillMaxWidth().heightIn(min=128.dp),style=MaterialTheme.typography.bodyLarge,
                        contentFont=journalSerif,enabled=!op.busy)
                    else if(pin==null) QuietText(when {
                        failed -> "暂时无法读取这张照片"
                        ref.isPendingPhoto() -> "保存到记录后，就能在背面留言。"
                        sourceKey==null -> "请从原记录打开照片。"
                        else -> "原记录已移除或照片不可用。"
                    })
                    if(loaded && input.unavailable) {
                        QuietText("未恢复上次输入的长留言，请重新填写。")
                        if(original.isNotEmpty()) TextButton({
                            focus.clearFocus()
                            input.acknowledge()
                            edited=false
                            pin=data?.pin
                        }) { Text("使用已保存的留言") }
                    }
                    if(loaded && data==null && (pin!=null || edited || failed || resolveSource!=null ||
                            (!sourceKey.isNullOrBlank() && !ref.contains(':')))) {
                        if(pin!=null || edited) QuietText("找不到原记录或照片。")
                        TextButton(::refreshBack) { Text("重新检查") }
                    } else if (loaded && edited && data!=null && pin!=data?.pin && changed)
                        QuietText("留言有变化，保存时请核对。")
                }
                Row(Modifier.fillMaxWidth().padding(start=5.dp,top=14.dp,bottom=3.dp),verticalAlignment=Alignment.CenterVertically) {
                    PhotoThumbnail(photos,ref,Modifier.size(42.dp).rotate(-5f))
                    Spacer(Modifier.weight(1f))
                    if(data!=null && text.isNotBlank()) TextButton({
                        focus.clearFocus()
                        op.run("无法制作明信片，请重试") {
                            if(db.currentPostcard(photos,ref,requireNotNull(data))) printing=true
                            else refreshBack()
                        }
                    },enabled=ready && (!changed || pin==data?.pin)){
                        JournalIcon(JournalIcons.Envelope,null,Modifier.size(19.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("做明信片")
                    } else TextButton({leave()}){Text("翻回正面")}
                }
            }
        }
    }
    if(printing && ready && text.isNotBlank()) data?.let { current ->
        PostcardStudio(photos,ref,text.trim(),current.owner.date,verify={
            db.currentPostcard(photos,ref,current).also { if(!it) refreshBack() }
        }) {printing=false}
    }
    review?.let { fresh ->
        val deleting = text.isBlank()
        JournalPrompt(onDismissRequest={review=null},title={
            Text(when {
                fresh.row==null -> "原留言已删除"
                fresh.pin!=pin -> "留言已更新"
                else -> "删除这条留言？"
            })
        },text={
            fresh.row?.let { row ->
                if (!deleting && fresh.pin != pin) {
                    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        QuietText("已保存")
                        androidx.compose.foundation.text.selection.SelectionContainer {
                            Text(row.note, fontFamily=journalSerif)
                        }
                        HorizontalDivider(Modifier.padding(vertical=4.dp),color=Hairline)
                        QuietText("这次写的")
                        androidx.compose.foundation.text.selection.SelectionContainer {
                            Text(text.trim(), fontFamily=journalSerif)
                        }
                    }
                } else Text(row.note,fontFamily=journalSerif)
            }
        },confirmButton={
            TextButton({review=null;save(fresh.pin)},enabled=!op.busy){
                if(deleting) JournalIcon(JournalIcons.Trash,"删除") else Text(if(fresh.row==null)"重新保存" else "用我的替换")
            }
        },dismissButton={
            TextButton({review=null}){Text("取消")}
            val saved = fresh.row?.note
            if (!deleting && fresh.pin != pin && !saved.isNullOrBlank()) {
                TextButton({
                    // Stage the two paragraphs for editing. Don't write until the
                    // user confirms, and recheck this snapshot at that point.
                    input.value=saved.trimEnd()+"\n\n"+text.trim()
                    edited=true
                    data=fresh
                    pin=fresh.pin
                    review=null
                    op.clearError()
                },enabled=!op.busy) { Text("合并编辑") }
            }
        })
    }
    if(leaving && changed) PanelSheet("留言还没保存",{leaving=false},actions={
        MemoryCompanion(Pose.Thinking,Modifier.width(76.dp))
    }) {
        PanelCard {
            if(ready) JournalMenuOption(if(text.isBlank()) "删除留言…" else "保存并翻回",icon=if(text.isBlank()) JournalIcons.Trash else JournalIcons.DonePage) {
                leaving=false
                save()
            }
            JournalMenuOption("继续写",icon=JournalIcons.Pencil) { leaving=false }
            JournalMenuOption("放弃修改",destructive=true,icon=JournalIcons.Close) { leaving=false;onTurn() }
        }
    }
}
