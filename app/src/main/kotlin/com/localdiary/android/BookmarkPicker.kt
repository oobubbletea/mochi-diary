package com.localdiary.android

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.localdiary.android.data.LocalPhotos

internal fun bookmarkIcon(label: String) = when (label) {
    "音频" -> JournalIcons.Audio
    "视频" -> JournalIcons.Video
    else -> JournalIcons.Photo
}

@Composable
internal fun BookmarkClip(label: String, ref: String, info: DiaryMedia?, photos: LocalPhotos, number: Int? = null) {
    Row(Modifier.heightIn(min = 76.dp).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        if (label == "视频") {
            PhotoThumbnail(photos, ref, Modifier.size(78.dp,56.dp).clip(RoundedCornerShape(10.dp)))
        } else {
            Box(Modifier.size(46.dp).background(QuietSurface, CircleShape), contentAlignment = Alignment.Center) {
                JournalIcon(JournalIcons.Audio, null, Modifier.size(24.dp), tint = SecondaryInk)
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(info?.title?.takeIf { it.isNotBlank() } ?: (label + (number?.let { " $it" } ?: "")),
                style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (info != null) QuietText(mediaTime(info.duration))
        }
    }
}

@Composable
internal fun ColumnScope.BookmarkPicker(label: String, choices: List<BookmarkMedia>, selected: String?,
    photos: LocalPhotos, busy: Boolean, choose: (String) -> Unit) {
    fun Modifier.choice(index: Int, media: BookmarkMedia) = clip(personalCard).selectable(
        selected = selected == media.ref, enabled = !busy, role = Role.RadioButton,
        onClick = { choose(media.ref) }
    ).semantics { contentDescription = label + " " + (index + 1) }
    if (label == "照片") {
        val preview = rememberPhotoPreview(photos, { ref ->
            PreviewCheck(selected==ref, enabled=!busy, label=if(selected==ref)"已选照片" else "选择这张照片") { choose(ref) }
        }) { choices.map { it.ref } }
        LazyVerticalGrid(GridCells.Adaptive(106.dp), Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            itemsIndexed(choices, key = { _, media -> media.ref }) { index, media ->
                Box(Modifier.aspectRatio(1f).choice(index,media).background(Paper)) {
                    PhotoThumbnail(photos, media.ref, Modifier.fillMaxSize())
                    PhotoPreviewButton("照片 ${index+1}") { preview(media.ref) }
                    Box(Modifier.align(Alignment.TopEnd).padding(6.dp).background(CardPaper, CircleShape).padding(2.dp)) {
                        JournalSelectionMark(selected == media.ref)
                    }
                }
            }
        }
    } else {
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            itemsIndexed(choices, key = { _, media -> media.ref }) { index, media ->
                Row(Modifier.fillMaxWidth().choice(index,media).background(Paper).padding(end=14.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { BookmarkClip(label,media.ref,media.info,photos,index+1) }
                    JournalSelectionMark(selected == media.ref)
                }
            }
        }
    }
}
