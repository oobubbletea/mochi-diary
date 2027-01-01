package com.localdiary.android

import android.graphics.Bitmap
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.localdiary.android.data.LocalPhotos

internal val diaryTextInset = 6.dp

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DiaryTextRun(text: String, index: Int, enabled: Boolean, focusHere: Boolean, onFocused: () -> Unit,
                          focusOffset:Int, scroll: androidx.compose.foundation.ScrollState,
                          onCursor: (Int) -> Unit, ink:List<InkRun> = emptyList(),
                          onRange:(TextRange)->Unit={},onText: (String, String) -> Unit) {
    var field by remember {
        val start=if(focusHere)focusOffset.coerceIn(0,text.length) else 0
        mutableStateOf(TextFieldValue(text,TextRange(start)))
    }
    val value = if (text == field.text) field else TextFieldValue(text, TextRange(field.selection.end.coerceIn(0,text.length)))
    SideEffect { if (field != value) field = value }
    val requester = remember { FocusRequester() }
    LaunchedEffect(focusHere) {
        if (focusHere) {
            val at=focusOffset.coerceIn(0,text.length)
            field = TextFieldValue(text, TextRange(at))
            requester.requestFocus()
            onCursor(at)
            onRange(TextRange(at))
            onFocused()
        }
    }
    val caretRequester = remember { BringIntoViewRequester() }
    var focused by remember { mutableStateOf(false) }
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val density = LocalDensity.current
    val keyboardBottom = WindowInsets.ime.getBottom(density)
    // Retain just a pair of offsets, never a second copy of the diary or its images.
    val lifecycle=androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    val keyboard=androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val window=androidx.compose.ui.platform.LocalWindowInfo.current
    val imeVisible by rememberUpdatedState(WindowInsets.isImeVisible || keyboardBottom>0)
    var selection by androidx.compose.runtime.saveable.rememberSaveable {mutableStateOf<IntArray?>(null)}
    var resume by remember {mutableStateOf(selection!=null)}
    if(focused) DisposableEffect(lifecycle) {
        val observer=androidx.lifecycle.LifecycleEventObserver { _,event ->
            if(event==androidx.lifecycle.Lifecycle.Event.ON_PAUSE && focused && enabled) {
                selection=intArrayOf(field.selection.start,field.selection.end,if(imeVisible)1 else 0)
            }
        }
        lifecycle.addObserver(observer)
        onDispose {lifecycle.removeObserver(observer)}
    }
    if(selection!=null) {
        androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_RESUME) { resume=true }
        LaunchedEffect(resume,window.isWindowFocused) {
            if(!resume || !window.isWindowFocused)return@LaunchedEffect
            val at=selection ?: return@LaunchedEffect
            selection=null
            resume=false
            if(enabled && !focusHere) {
                val range=TextRange(at[0].coerceIn(0,text.length),at[1].coerceIn(0,text.length))
                field=TextFieldValue(text,range)
                if(at[2]==1) {
                    requester.requestFocus()
                    onCursor(range.end)
                    onRange(range)
                    keyboard?.show()
                }
            }
        }
    }
    // A photo above this run can finish decoding, or the tray can change size,
    // without any movement of the selection. Leave manual scrolling alone.
    val extent = if (focused) scroll.maxValue else 0
    val viewport = if (focused) scroll.viewportSize else 0
    LaunchedEffect(focused, value.selection, layout, keyboardBottom, extent, viewport) {
        val measured = layout ?: return@LaunchedEffect
        // Floating keyboards and physical keys can edit a focused field with zero IME inset.
        if (focused && measured.layoutInput.text.text == value.text) {
            val caret = measured.getCursorRect(value.selection.end)
            val gap = with(density) { 6.dp.toPx() }
            caretRequester.bringIntoView(Rect(caret.left, caret.top, caret.right + 1f, caret.bottom + gap))
        }
    }
    val label = if (index == 0) "正文" else "照片后的正文"
    BasicTextField(value, { next ->
        // The IME can send several edits before the next composition, including
        // replacing a word and immediately changing it back.
        val previous=field.text
        field=next
        if (next.text != previous) onText(previous,next.text)
        onCursor(next.selection.end)
        onRange(next.selection)
    }, modifier = Modifier.fillMaxWidth().heightIn(min = 40.dp).focusRequester(requester)
        .onFocusChanged { focused = it.isFocused; if (focused) {onCursor(field.selection.end);onRange(field.selection)} }
        .semantics { contentDescription = label }, enabled = enabled,
        visualTransformation=remember(ink){androidx.compose.ui.text.input.VisualTransformation { source->
            androidx.compose.ui.text.input.TransformedText(source.inked(ink),androidx.compose.ui.text.input.OffsetMapping.Identity)
        }},
        onTextLayout = { layout = it },
        textStyle = MaterialTheme.typography.bodyLarge.copy(color=Ink, fontFamily=journalSerif), cursorBrush = SolidColor(Clay),
        decorationBox = { inner -> Box(Modifier.padding(vertical=diaryTextInset).bringIntoViewRequester(caretRequester)) {
            if (text.isEmpty()) Text(if (index == 0) "正文" else "接着写…", color=SecondaryInk, style=MaterialTheme.typography.bodyLarge)
            inner()
        } })
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun DiaryPhotoNote(ref: String, photos: LocalPhotos, enabled: Boolean, onView: () -> Unit,
                           onMove: (() -> Unit)? = null, onRemove: (() -> Unit)? = null, fresh:Boolean=false,
    voice:String?=null, recordVoice:(()->Unit)?=null, removeVoice:(()->Unit)?=null,crop:(()->Unit)?=null,located:(()->Unit)?=null,
    onGroupOptions: (() -> Unit)? = null) {
    var menu by remember(ref, enabled) { mutableStateOf(false) }
    var listen by remember(ref,voice) { mutableStateOf(false) }
    val media by key(photos,ref) { rememberDiaryMedia(photos, ref) }
    val clip = media
    val optionsLabel = if (onGroupOptions != null) "照片组排版" else (clip?.kind?.label ?: "照片") + "选项"
    val openOptions: (() -> Unit)? = when {
        !enabled -> null
        onGroupOptions != null -> onGroupOptions
        onMove != null && onRemove != null -> { { menu = true } }
        else -> null
    }
    var loading by remember(photos,ref) { mutableStateOf(true) }
    val image by key(photos,ref) { produceState<Bitmap?>(null,clip?.kind) {
        loading = true
        value = when(clip?.kind) {
            MediaKind.Video -> videoCover(photos.readableFile(ref), 800)
            MediaKind.Audio -> null
            else -> photos.decode(ref,800)
        }
        loading = false
    } }
    // Bring the picture into view after decoding has established its aspect ratio.
    // Reveal just the top of tall portraits when the keyboard limits the viewport.
    val reveal = if (located != null && !loading) {
        val requester = remember(ref) { BringIntoViewRequester() }
        val preview = with(LocalDensity.current) { 180.dp.toPx() }
        LaunchedEffect(ref) {
            withFrameNanos { }
            try {
                requester.bringIntoView(Rect(0f,0f,1f,preview))
            } finally {
                located()
            }
        }
        Modifier.bringIntoViewRequester(requester)
    } else Modifier
    Box(reveal.fillMaxWidth().bookmarkOnHold(ref).padding(vertical=5.dp).printArrival(fresh,image!=null), contentAlignment=Alignment.TopCenter) {
        val shape=RoundedCornerShape(3.dp)
        Column(Modifier.padding(top=7.dp).widthIn(max=300.dp).fillMaxWidth(.88f)
            .shadow(2.dp,shape).background(Color(0xFFFFFCF5),shape).border(1.dp,Hairline,shape).padding(7.dp)) {
            if (clip?.kind == MediaKind.Audio) {
                Text(clip.title.ifBlank { "音频" }, style = MaterialTheme.typography.labelLarge)
                DiaryPlayback(photos.readableFile(ref), clip)
            } else {
                val bitmap=image
                // Only editable covers own the long press. The reader keeps
                // its bookmark gesture and the playback controls stay separate.
                val viewLabel = clip?.kind?.label ?: "查看照片"
                val action = if (openOptions == null) Modifier.clickable(onClickLabel = viewLabel, onClick = onView)
                    else Modifier.combinedClickable(onClickLabel = viewLabel, onClick = onView,
                        onLongClickLabel = optionsLabel, onLongClick = openOptions)
                Box(Modifier.align(Alignment.CenterHorizontally).heightIn(max=600.dp).aspectRatio(
                    bitmap?.let { it.width.toFloat()/it.height } ?: 1.5f).background(ClayWash)
                    .then(action), contentAlignment=Alignment.Center) {
                    if (bitmap!=null) Image(bitmap.asImageBitmap(),"日记照片",Modifier.fillMaxSize(),contentScale=ContentScale.Fit)
                    else if (loading) JournalIcon(JournalIcons.Photo,"正在载入照片",tint=SecondaryInk)
                    else Text("暂时无法预览",style=MaterialTheme.typography.bodySmall,color=SecondaryInk)
                }
                if (voice!=null) TextButton(onClick={listen=true},modifier=Modifier.align(Alignment.CenterHorizontally)){
                    JournalIcon(JournalIcons.Audio,null,Modifier.size(19.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("听照片")
                }
                if (clip != null) Text(clip.caption, style = MaterialTheme.typography.labelMedium)
                if(LocalPhotoInfo.current && bitmap!=null && (clip==null || clip.kind==MediaKind.Motion)) CaptureLine(photos,ref)
            }
        }
        if(listen && voice!=null)PanelSheet("听照片",{listen=false}) {
            image?.let{Image(it.asImageBitmap(),null,Modifier.fillMaxWidth().heightIn(max=310.dp),contentScale=ContentScale.Fit)}
            PhotoSound(photos,voice,autoPlay=true)
        }
        Spacer(Modifier.rotate(-4f).size(48.dp,13.dp).background(Color(0xDDE9D9B8)))
        if (onMove != null && onRemove != null) Box(Modifier.align(Alignment.TopEnd)) {
            IconButton({ menu = true }, enabled = enabled) {
                JournalIcon(JournalIcons.More, optionsLabel, Modifier.size(19.dp), tint = SecondaryInk)
            }
            JournalActionMenu(menu, { menu = false }) {
                if(recordVoice!=null && image!=null && (clip==null || clip.kind==MediaKind.Motion)) {
                    JournalMenuOption(if(voice==null)"给照片录音" else "重新录音",icon=JournalIcons.Microphone){menu=false;recordVoice()}
                }
                if(voice!=null && removeVoice!=null)
                    JournalMenuOption("移除录音",destructive=true,icon=JournalIcons.Microphone){menu=false;removeVoice()}
                if(crop!=null && image!=null && clip?.kind!=MediaKind.Video)
                    JournalMenuOption("裁剪照片",icon=JournalIcons.Crop){menu=false;crop()}
                JournalMenuOption("移到光标处",icon=JournalIcons.MoveToCursor){menu=false;onMove()}
                JournalMenuOption(if(voice!=null)"移除照片和录音" else "移除" + (clip?.kind?.label ?: "照片"),
                    destructive = true, icon = JournalIcons.Trash) { menu=false;onRemove() }
            }
        }
    }
}

