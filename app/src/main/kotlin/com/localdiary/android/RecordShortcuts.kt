package com.localdiary.android

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalContext
import androidx.room.withTransaction
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.localdiary.android.data.*
import java.time.LocalDate
import java.time.ZonedDateTime
import org.json.JSONArray
import org.json.JSONObject

internal data class RecordStart(
    val kind: RecordKind = RecordKind.Diary,
    val day: LocalDate? = null,
    val person: String? = null,
    val place: Place? = null,
    val previous: String? = null,
    val topic: String? = null,
    val wish: String? = null,
    val drink: FoodDetails? = null,
    val work: WorkNote? = null
) {
    val hasContext get() = person!=null || place!=null || previous!=null || topic!=null || wish!=null || drink!=null || work!=null
}

internal class RecordShortcuts(
    val start: (RecordStart) -> Unit,
    val person: (String) -> Unit,
    val map: (String) -> Unit,
    val edit: (CalendarRecord) -> Unit,
    val locations: Lazy<List<MapRecord>>,
    val photoOwners: Lazy<Map<String,String>>
)
internal val LocalShortcuts = compositionLocalOf<RecordShortcuts?> { null }

// Carry references through the normal draft path. Only saving a record commits links.
internal fun DiaryDrafts.seed(key:String, start:RecordStart, day:LocalDate, now:ZonedDateTime) {
    val people = listOfNotNull(start.person)
    val point = start.place
    if(start.kind==RecordKind.Diary) {
        val links=DiaryLinks(TopicChanges(added=setOfNotNull(start.topic)),wish=start.wish)
        write(key,day.toEpochDay(),"",emptyList(),emptyList(),point,
            previous=start.previous?.let { listOf(it) },added=people,links=links)
    } else {
        val row=JSONObject().put("added",JSONArray(people)).put("photos",JSONArray()).put("body","")
        if(start.kind==RecordKind.Thought && start.work!=null)row.put("body",start.work.line)
        if(day!=now.toLocalDate())row.put("start",momentCreationTime(now,day).toString())
        if(point!=null)row.put("manualPlace",true).put("lat",point.lat).put("lon",point.lon).put("place",point.name)
        start.drink?.run {
            row.put("kind",FoodKind.Drink.name).put("shop",shopName).put("drink",drinkName)
                .put("drinkCategory",drinkCategory).put("drinkTemperature",drinkTemperature?.name)
                .put("drinkSugar",drinkSugar?.name)
        }
        writeMoment(key,row)
    }
}

@Composable internal fun WriteHere(label:String, day:LocalDate?=null, person:String?=null, place:Place?=null) {
    val actions=LocalShortcuts.current ?: return
    var menu by rememberSaveable { mutableStateOf(false) }
    Box {
        if(place==null) RaisedIconAction({menu=true}){JournalIcon(JournalIcons.Plus,label,Modifier.size(20.dp))}
        else IconButton({menu=true}) { JournalIcon(JournalIcons.Plus,label,Modifier.size(20.dp)) }
        JournalActionMenu(menu,{menu=false}) {
            RecordCreationOptions(day,showDateOnce=day!=null) { kind, selected ->
                menu=false
                actions.start(RecordStart(kind,selected,person,place))
            }
        }
    }
}

@Composable internal fun Modifier.openPlace(record:MapRecord?):Modifier {
    val actions=LocalShortcuts.current
    return if(record==null || actions==null)this else clickable(onClickLabel="在地图查看"){actions.map(record.key)}
}

@Composable internal fun TimelineActions(item:CalendarRecord, actions:RecordShortcuts, close:()->Unit) {
    val key=item.sourceKey
    val row=remember(item){
        when(item){
            is CalendarRecord.Diary -> revisitRecords(listOf(item.entry),emptyList()).single()
            is CalendarRecord.Moment -> revisitRecords(emptyList(),listOf(item.entry)).single()
            else -> null
        }
    } ?: return
    var page by rememberSaveable(key){mutableStateOf("")}
    val app=LocalContext.current.applicationContext as DiaryApplication
    val op=rememberSaveOperation()
    when(page){
        "topic" -> TopicShortcut(key,close,close)
        "favorite" -> FavoriteComposer(row,app.photos,op.busy,close){title,note,picture->
            op.run("收藏失败，请重试"){
                val added=app.saveKeepsake(Keepsake(java.util.UUID.randomUUID().toString(),"favorite",title,note,listOf(key)),picture)
                android.widget.Toast.makeText(app,if(added)"已放进单条收藏" else "已经收藏过了",android.widget.Toast.LENGTH_SHORT).show()
                close()
            }
        }
        "web" -> StoryShare(listOf(row),close=close)
        "card" -> CardComposer(row,row.diary?.placeName ?: row.moment?.placeName,
            row.diary?.let{resolveDiaryMoods(it.moods)} ?: listOfNotNull(thoughtMood(row.moment?.mood)),
            row.diary?.weather,row.moment?.takeIf{it.isFood}?.foodDetails,close)
        else -> JournalOptionsSheet(row.source.type+" · "+row.source.date.compactDate(),close) {
            JournalChoiceRow("编辑",icon=JournalIcons.Pencil){close();actions.edit(item)}
            JournalChoiceRow("收藏一个细节",icon=JournalIcons.Bookmark){page="favorite"}
            JournalChoiceRow("加入专题",icon=JournalIcons.Folder){page="topic"}
            JournalChoiceRow("分享图片",icon=JournalIcons.Photo){page="card"}
            JournalChoiceRow("分享网页",icon=JournalIcons.Web){page="web"}
        }
    }
    op.error?.let{error->LaunchedEffect(error){android.widget.Toast.makeText(app,error,android.widget.Toast.LENGTH_SHORT).show()}}
}

internal val LocalReadingKey=compositionLocalOf<String?>{null}

internal suspend fun DiaryDatabase.bookmarkChat(key:String,id:String):Boolean = withTransaction {
    val original=requireNotNull(diaries().find(key.substringAfter('/'))?.takeIf{it.deletedAt==null})
    val raw=conversationPattern.findAll(original.markdown).first{it.groupValues[1]==id}.value
    val dao=keepsakes()
    if(dao.chatBookmarks().any{key in it.recordKeys && conversationPattern.find(it.note)?.groupValues?.get(1)==id})
        return@withTransaction false
    dao.save(Keepsake(java.util.UUID.randomUUID().toString(),"favorite","对话",raw,listOf(key)))
    true
}

@Composable internal fun rememberBookmark(key:String,ref:String?=null,chat:String?=null):()->Unit {
    val app=LocalContext.current.applicationContext as DiaryApplication
    val db=LocalAnnualDatabase.current ?: app.database
    val scope=rememberCoroutineScope()
    return {
        scope.launch {
            val message=try {
                val saved=if(chat!=null)db.bookmarkChat(key,chat) else kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    val media=requireNotNull(app.photos.bookmarkMedia(requireNotNull(ref)))
                    db.saveMediaBookmark(app.photos,Keepsake(java.util.UUID.randomUUID().toString(),"favorite",
                        media.label,"",listOf(key)),media.ref)
                }
                if(saved)"已放进单条收藏" else "已经收藏过了"
            }catch(cancel:kotlinx.coroutines.CancellationException){throw cancel}
            catch(_:Exception){"暂时无法收藏，请重试"}
            android.widget.Toast.makeText(app,message,android.widget.Toast.LENGTH_SHORT).show()
        }
    }
}

@Composable internal fun Modifier.bookmarkOnHold(ref:String?=null,chat:String?=null):Modifier {
    val key=LocalReadingKey.current ?: return this
    val save=rememberBookmark(key,ref,chat)
    val action=if(chat!=null)"收藏这段对话" else "收藏媒体"
    return journalHold(action,Triple(key,ref,chat),save)
}

// For a block with its own buttons or scrollable children. Ignore ordinary
// taps and drags. Only consume the release once the long press wins.
@Composable internal fun Modifier.journalHold(label:String, target:Any?, show:()->Unit):Modifier {
    val latest by rememberUpdatedState(show)
    val haptics=androidx.compose.ui.platform.LocalHapticFeedback.current
    return semantics{onLongClick(label){latest();true}}.pointerInput(target,label) {
        awaitEachGesture {
            val down=awaitFirstDown(requireUnconsumed=false)
            val held=awaitLongPressOrCancellation(down.id)
            if(held!=null){
                held.consume()
                haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                latest()
                do {
                    val event=awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                    event.changes.forEach{it.consume()}
                }while(event.changes.any{it.pressed})
            }
        }
    }
}

internal fun photoOwners(entries:List<DiaryEntry>,moments:List<Thought>):Map<String,String> = buildMap {
    val shared = hashSetOf<String>()
    fun addOwner(ref: String, owner: String) {
        if (ref in shared) return
        val previous = put(ref, owner)
        if (previous != null && previous != owner) {
            remove(ref)
            shared += ref
        }
    }
    for(entry in entries)if(entry.deletedAt==null)for(ref in entry.photos)addOwner(ref,"diary/"+entry.id)
    for(row in moments)if(row.deletedAt==null)for(ref in row.photos)addOwner(ref,(if(row.isFood)"food/" else "thought/")+row.id)
}
