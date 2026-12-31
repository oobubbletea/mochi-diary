package com.localdiary.android

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp

// Use the space left by the app bars, including in split screen. The map must
// stay out of the scroll container so that swipes on it always pan the map.
@Composable
internal fun MapWorkspace(
    title: String?,
    actions: @Composable () -> Unit,
    controls: @Composable () -> Unit,
    viewport: @Composable () -> Unit,
    focus: Place?,
    showingLocation: Boolean,
    details: LazyListScope.() -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val sideBySide = maxWidth >= 520.dp && maxWidth > maxHeight
        val reserve = 450.dp + 90.dp * (LocalDensity.current.fontScale - 1f).coerceAtLeast(0f)
        val compact = sideBySide || maxHeight < reserve + 150.dp
        val panelWidth = (maxWidth * .46f).coerceIn(264.dp, 390.dp)
        val mapHeight = (maxHeight * .43f).coerceIn(180.dp, 265.dp).coerceAtMost(maxHeight * .6f)
        val detailsHeight = (maxHeight - reserve).coerceIn(150.dp, 300.dp)
        val panel: @Composable (Modifier) -> Unit = { modifier ->
            // Bring a newly tapped pin into view even if the user was
            // looking at the end of the previous place's list of visits.
            val state = key(title, focus, showingLocation, compact) {
                rememberLazyListState(if (compact && (focus != null || showingLocation)) 1 else 0)
            }
            LazyColumn(modifier.fillMaxWidth(), state = state, contentPadding = PaddingValues(bottom = 10.dp)) {
                if (compact) item { controls() }
                details()
            }
        }
        val heading: @Composable () -> Unit = {
            if (title != null) {
                if (!compact) ScreenHeading(title, actions)
                else Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(title, Modifier.weight(1f).padding(start = 6.dp), style = MaterialTheme.typography.titleMedium)
                    actions()
                }
            }
        }
        when {
            sideBySide -> Row(Modifier.fillMaxSize().padding(horizontal = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.weight(1f).fillMaxHeight().padding(vertical = 4.dp)) { viewport() }
                Column(Modifier.width(panelWidth)) {
                    heading()
                    panel(Modifier.weight(1f))
                }
            }
            compact -> Column(Modifier.fillMaxSize().padding(horizontal = 14.dp)) {
                heading()
                Box(Modifier.fillMaxWidth().height(mapHeight)) { viewport() }
                panel(Modifier.weight(1f).padding(top = 8.dp))
            }
            else -> Column(Modifier.fillMaxSize()) {
                heading()
                Column(Modifier.fillMaxSize().padding(horizontal = 14.dp)) {
                    controls()
                    Box(Modifier.fillMaxWidth().weight(1f)) { viewport() }
                    panel(Modifier.heightIn(max = detailsHeight))
                }
            }
        }
    }
}
