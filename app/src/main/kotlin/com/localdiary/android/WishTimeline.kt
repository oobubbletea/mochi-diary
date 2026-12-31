package com.localdiary.android

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.localdiary.android.data.Keepsake
import com.localdiary.android.data.LocalPhotos

private fun Keepsake.eventDate()=wishDay() ?: localDay(createdAt)

internal fun wishOrder(rows:List<Keepsake>)=rows.sortedWith(compareByDescending<Keepsake>{it.eventDate()}
    .thenByDescending{it.completedAt ?: it.createdAt}.thenBy{it.id})

internal fun LazyListScope.wishTimeline(rows:List<Keepsake>,photos:LocalPhotos,mixed:Boolean,words:List<String>,
    busy:Boolean,edit:(Keepsake)->Unit,remove:(Keepsake)->Unit,open:(Keepsake)->Unit) {
    collectionTimeline(wishOrder(rows),{it.id},{it.eventDate()}){ item ->
        var menu by remember(item.id) { mutableStateOf(false) }
        var deleting by rememberSaveable(item.id) { mutableStateOf(false) }
        Row(Modifier.fillMaxWidth().combinedClickable(role=Role.Button,onClick={open(item)},
            onLongClickLabel="小事操作",onLongClick=if(busy)null else {{menu=true}}).heightIn(min=48.dp),
            horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                Text(item.title,style=MaterialTheme.typography.titleSmall,maxLines=2,overflow=TextOverflow.Ellipsis)
                if(item.note.isNotBlank()) Text(item.note.diaryPreview().searchExcerpt(words),fontFamily=journalSerif,
                    style=MaterialTheme.typography.bodyMedium,maxLines=2,overflow=TextOverflow.Ellipsis)
                if(mixed || item.recordKeys.isNotEmpty()) Row(verticalAlignment=Alignment.CenterVertically,
                    horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                    if(mixed && item.completedAt!=null)JournalIcon(JournalIcons.Check,null,Modifier.size(14.dp),tint=DateAccent)
                    val caption=listOfNotNull(if(!mixed)null else if(item.completedAt!=null)"做到了" else "想做",
                        item.recordKeys.takeIf{it.isNotEmpty()}?.let{"${it.size} 条记录"}).joinToString(" · ")
                    Text(caption,style=MaterialTheme.typography.bodySmall,color=SecondaryInk)
                }
            }
            item.photos.firstOrNull()?.let {PhotoThumbnail(photos,it,Modifier.size(60.dp).clip(RoundedCornerShape(12.dp)))}
            JournalActionMenu(menu && !busy,{menu=false}) {
                JournalMenuOption("编辑",icon=JournalIcons.Pencil) { menu=false; edit(item) }
                JournalMenuOption("删除小事",destructive=true,icon=JournalIcons.Trash) { menu=false; deleting=true }
            }
        }
        if(deleting) ConfirmWishRemoval({deleting=false}) { deleting=false; if(!busy)remove(item) }
    }
}

// A round visits every unfinished wish once. Only the position and seed need saving.
internal fun wishDeck(items:List<Keepsake>,seed:Int) = items.filter{it.kind=="wish" && it.completedAt==null}
    .sortedBy{it.id}.shuffled(kotlin.random.Random(seed))

@Composable internal fun WishDraw(items:List<Keepsake>,close:()->Unit,open:(Keepsake)->Unit){
    val seed=rememberSaveable {kotlin.random.Random.nextInt()}
    val deck=remember(items,seed){wishDeck(items,seed)}
    if(deck.isEmpty())return
    var current by rememberSaveable {mutableStateOf(deck.first().id)}
    var previous by rememberSaveable {mutableIntStateOf(0)}
    val index=deck.indexOfFirst { it.id==current }.coerceAtLeast(0)
    val choice=deck[index]
    JournalFormSheet("抽一件小事",close,actions={
        if(previous>0 && deck.size>1) IconButton({
            current=deck[(index+deck.size-1)%deck.size].id
            previous--
        },Modifier.size(40.dp)){
            JournalIcon(JournalIcons.Undo,"上一件",Modifier.size(20.dp))
        }
    }) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
            horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(12.dp)){
            key(choice.id) {
                MemoryCompanion(Pose.DrawWish,Modifier.width(142.dp))
                Text(choice.title,textAlign=TextAlign.Center,style=MaterialTheme.typography.titleLarge,
                    maxLines=3,overflow=TextOverflow.Ellipsis)
                if(choice.note.isNotBlank())Text(choice.note.diaryPreview(),fontFamily=journalSerif,
                    textAlign=TextAlign.Center,color=SecondaryInk,maxLines=2,overflow=TextOverflow.Ellipsis)
            }
            Row(Modifier.fillMaxWidth().padding(top=8.dp),horizontalArrangement=Arrangement.SpaceEvenly,
                verticalAlignment=Alignment.CenterVertically) {
                if(deck.size>1)TextButton({
                    current=deck[(index+1)%deck.size].id
                    previous=(previous+1).coerceAtMost(deck.lastIndex)
                }){
                    JournalIcon(JournalIcons.Dice,null,Modifier.size(18.dp))
                    Spacer(Modifier.width(7.dp))
                    Text("换一件")
                }
                Button({open(choice)},colors=ButtonDefaults.buttonColors(containerColor=Ink,contentColor=CardPaper)){
                    Text("看看这件")
                }
            }
        }
    }
}
