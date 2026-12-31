package com.localdiary.android

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp

// The available height already excludes the keyboard and system bars. Keep
// the actual editor in the same composition while the keyboard animates.
@Composable
internal fun WritingViewport(
    hasTray: Boolean, formatting: Boolean,
    heading: @Composable () -> Unit,
    body: @Composable ColumnScope.() -> Unit,
    feedback: @Composable () -> Unit,
    tray: @Composable (Boolean) -> Unit,
    ribbon: @Composable () -> Unit,
    tools: @Composable (Boolean) -> Unit
) {
    val scroll = rememberScrollState()
    var focused by remember { mutableStateOf(false) }
    // Reveal Save on the first downward drag, even at the end of a long
    // entry. Let the remaining distance scroll the text as usual.
    val reveal = remember(scroll) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput || available.y == 0f ||
                    scroll.maxValue !in 1 until Int.MAX_VALUE) return Offset.Zero
                return Offset(0f, -scroll.dispatchRawDelta(-available.y))
            }
        }
    }
    Column(Modifier.fillMaxSize()) {
        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
            val height = constraints.maxHeight
            val minimum = minOf(height, with(LocalDensity.current) { 76.dp.roundToPx() })
            // Normal windows keep the heading and metadata pinned. In a very
            // short window, scroll them off together instead of cutting a date
            // or covering the caret. A downward drag still reveals everything.
            LaunchedEffect(focused, height, scroll.maxValue) {
                val limit = scroll.maxValue
                if (limit in 1 until Int.MAX_VALUE && (focused || height - limit < minimum))
                    scroll.scrollTo(limit)
            }
            Layout(modifier = Modifier.fillMaxWidth().verticalScroll(scroll), content = {
                Column { heading() }
                Column(Modifier.nestedScroll(reveal).onFocusChanged { focused = it.hasFocus }.focusGroup(), content = body)
                Column { feedback() }
            }) { children, bounds ->
                val top = children[0].measure(bounds.copy(minHeight = 0))
                val notice = children[2].measure(bounds.copy(minHeight = 0))
                val room = height - top.height - notice.height
                val above = height - notice.height < minimum
                val pageHeight = when {
                    room >= minimum -> room
                    // Move the whole notice with the heading. A clipped Undo
                    // button would look enabled without a usable touch target.
                    above -> height
                    else -> height - notice.height
                }
                val page = children[1].measure(bounds.copy(minHeight = pageHeight, maxHeight = pageHeight))
                layout(bounds.maxWidth, top.height + page.height + notice.height) {
                    top.placeRelative(0, 0)
                    page.placeRelative(0, top.height + if (above) notice.height else 0)
                    notice.placeRelative(0, top.height + if (above) 0 else page.height)
                }
            }
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val compact = maxHeight < 380.dp || (maxHeight < 450.dp && LocalDensity.current.fontScale > 1.3f)
            val showTray = hasTray && !(compact && formatting)
            // One auxiliary row in tight spaces. Closing Aa restores the tray.
            // On wide phones the tools and the tray can share the same line.
            val minimumWidth = if (formatting) 576.dp else 480.dp
            val beside = compact && (showTray || formatting) && (maxWidth >= minimumWidth || maxHeight < 192.dp)
            val width = if (beside) maxOf(minimumWidth, maxWidth) else maxWidth
            val stripScroll = rememberScrollState()
            Layout(modifier = Modifier.fillMaxWidth().horizontalScroll(stripScroll).width(width), content = {
                Column {
                    if (hasTray) {
                        // Aa can borrow this row without losing the position
                        // of a long strip of thumbnails.
                        val saved = rememberSaveableStateHolder()
                        if (showTray) saved.SaveableStateProvider("tray") { tray(beside) }
                    }
                }
                Column { if (formatting) ribbon() }
                Box(contentAlignment = Alignment.BottomCenter) { tools(compact) }
            }) { children, bounds ->
                val extra = if (beside) maxOf(
                    (if (formatting) 290.dp else 206.dp).roundToPx(),
                    (bounds.maxWidth * .42f).toInt()
                ) else bounds.maxWidth
                val side = bounds.copy(minWidth = extra, maxWidth = extra)
                val photos = children[0].measure(side)
                val format = children[1].measure(side)
                val toolWidth = if (beside) bounds.maxWidth - extra else bounds.maxWidth
                val bar = children[2].measure(bounds.copy(minWidth = toolWidth, maxWidth = toolWidth))
                val row = photos.height + format.height
                val h = if (beside) maxOf(row, bar.height) else row + bar.height
                layout(bounds.maxWidth, h.coerceAtMost(bounds.maxHeight)) {
                    val left = if (beside) toolWidth else 0
                    val top = if (beside) (h - row) / 2 else 0
                    photos.placeRelative(left, top)
                    format.placeRelative(left, top + photos.height)
                    bar.placeRelative(0, h - bar.height)
                }
            }
        }
    }
}
