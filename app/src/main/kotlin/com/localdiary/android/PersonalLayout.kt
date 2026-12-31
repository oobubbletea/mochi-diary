package com.localdiary.android

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.format.DateTimeFormatter

internal val personalCard = RoundedCornerShape(20.dp)
internal val personalInsets = PaddingValues(start=16.dp,end=16.dp,top=10.dp,bottom=28.dp)
internal fun LocalDate.compactDate() = compactDate(LocalDate.now())
internal fun LocalDate.compactDate(today: LocalDate) =
    format(DateTimeFormatter.ofPattern(if(year==today.year) "M月d日" else "yyyy年M月d日"))

@Composable internal fun PersonalEmpty(icon: ImageVector, title: String?, action: String, click: () -> Unit) {
        Column(Modifier.fillMaxWidth().padding(horizontal=20.dp,vertical=42.dp),horizontalAlignment=Alignment.CenterHorizontally,
            verticalArrangement=Arrangement.spacedBy(12.dp)) {
            if(icon==JournalIcons.Person) LittleConversation()
            else CompanionScene(when(icon) {
                JournalIcons.Calendar -> R.drawable.companion_idle
                else -> R.drawable.companion_letter
            },Modifier.width(92.dp))
            if(!title.isNullOrBlank()) Text(title,style=MaterialTheme.typography.titleSmall)
            FilledTonalButton(click) { Text(action) }
        }
}

@Composable internal fun PersonalPaper(content: @Composable ColumnScope.()->Unit) {
    Surface(shape=personalCard,color=CardPaper) {
        Column(Modifier.fillMaxWidth().padding(horizontal=16.dp,vertical=6.dp),content=content)
    }
}

@Composable internal fun EditorLine(label: String,value: String,hint: String,onChange: (String)->Unit, multiline: Boolean=false, enabled: Boolean=true) {
    Column(Modifier.fillMaxWidth().padding(vertical=10.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
        Text(label,color=SecondaryInk,style=MaterialTheme.typography.labelMedium)
        RecordInput(value,onChange,hint,Modifier.fillMaxWidth().heightIn(min=if(multiline) 50.dp else 32.dp).padding(vertical=4.dp),
            style=MaterialTheme.typography.bodyLarge,maxLines=if(multiline) Int.MAX_VALUE else 1,enabled=enabled)
    }
}

@Composable internal fun PersonalLabel(text: String) {
    Text(text,Modifier.padding(start=4.dp,top=8.dp),style=MaterialTheme.typography.labelLarge,color=SecondaryInk)
}

