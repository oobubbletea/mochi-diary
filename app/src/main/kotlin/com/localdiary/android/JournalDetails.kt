package com.localdiary.android

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected

@Composable internal fun JournalSelectionMark(selected:Boolean) {
    Box(Modifier.size(24.dp).background(if(selected) DateAccent else CardPaper,CircleShape)
        .then(if(selected) Modifier else Modifier.border(1.dp,Hairline,CircleShape)),contentAlignment=Alignment.Center) {
        if(selected) JournalIcon(JournalIcons.Check,null,Modifier.size(15.dp),tint=CardPaper)
    }
}

@Composable internal fun JournalChoiceRow(title:String,detail:String?=null,icon:ImageVector?=null,
    selected:Boolean?=null,enabled:Boolean=true,leading:(@Composable ()->Unit)?=null,onClick:()->Unit) {
    Surface(onClick=onClick,enabled=enabled,modifier=Modifier.semantics {if(selected!=null) this.selected=selected},shape=personalCard,color=QuietSurface.copy(alpha=.65f)) {
        Row(Modifier.fillMaxWidth().padding(horizontal=16.dp,vertical=14.dp),verticalAlignment=Alignment.CenterVertically,
            horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            if(leading!=null) leading() else if(icon!=null) Box(Modifier.size(38.dp).background(CardPaper,CircleShape),contentAlignment=Alignment.Center) {
                JournalIcon(icon,null,Modifier.size(20.dp),tint=SecondaryInk)
            }
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                Text(title,style=MaterialTheme.typography.bodyLarge,maxLines=2,overflow=TextOverflow.Ellipsis)
                if(!detail.isNullOrBlank()) Text(detail,style=MaterialTheme.typography.bodySmall,color=SecondaryInk,maxLines=3,overflow=TextOverflow.Ellipsis)
            }
            if(selected!=null) JournalSelectionMark(selected)
            else JournalIcon(JournalIcons.Forward,null,Modifier.size(17.dp),tint=SecondaryInk)
        }
    }
}

@Composable internal fun JournalEmptyState(title:String,detail:String,icon:ImageVector=JournalIcons.Diary) {
    Column(Modifier.fillMaxWidth().padding(horizontal=16.dp,vertical=28.dp),horizontalAlignment=Alignment.CenterHorizontally,
        verticalArrangement=Arrangement.spacedBy(12.dp)) {
        if(icon==JournalIcons.Search) MemoryCompanion(Pose.Seek,Modifier.width(112.dp))
        else if(icon==JournalIcons.Person || icon==JournalIcons.Conversation) LittleConversation()
        else CompanionScene(when(icon) {
            JournalIcons.Cup -> R.drawable.companion_tea
            JournalIcons.Photo -> R.drawable.companion_photo_look
            JournalIcons.Pencil,JournalIcons.Thoughts -> R.drawable.companion_typing
            JournalIcons.Folder,JournalIcons.Bookmark -> R.drawable.companion_letter
            else -> R.drawable.companion_idle
        }, Modifier.width(90.dp))
        Text(title,style=MaterialTheme.typography.titleSmall)
        if(detail.isNotBlank())Text(detail,style=MaterialTheme.typography.bodyMedium,color=SecondaryInk,textAlign=androidx.compose.ui.text.style.TextAlign.Center)
    }
}
