package com.localdiary.android

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.platform.LocalView
import androidx.compose.runtime.SideEffect
import androidx.core.view.WindowCompat

internal val journalFieldShape = RoundedCornerShape(14.dp)

@Composable
internal fun ConfirmAction(label: String, enabled: Boolean = true, onClick: () -> Unit) {
    RaisedIconAction(onClick, enabled, surface = Ink, tint = Color.White) {
        JournalIcon(JournalIcons.Check, label, Modifier.size(21.dp))
    }
}

@Composable
internal fun journalFieldColors() = TextFieldDefaults.colors(
    focusedContainerColor = ClayWash, unfocusedContainerColor = QuietSurface,
    focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
    disabledIndicatorColor = Color.Transparent, cursorColor = Ink,
    focusedLabelColor = Ink, unfocusedLabelColor = SecondaryInk
)

@Composable internal fun journalWindowSize():androidx.compose.ui.unit.DpSize {
    val size=LocalWindowInfo.current.containerSize
    return with(androidx.compose.ui.platform.LocalDensity.current) {
        androidx.compose.ui.unit.DpSize(size.width.toDp(),size.height.toDp())
    }
}

// Edge-to-edge dialogs have their own window and do not inherit the activity's icon contrast.
@Composable
internal fun JournalDialogBars() {
    val view = LocalView.current
    SideEffect {
        (view.parent as? DialogWindowProvider)?.window?.let { window ->
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = true
                isAppearanceLightNavigationBars = true
            }
        }
    }
}

// Keep the originating editor and its scroll position alive under a full-screen destination.
@Composable
internal fun JournalFullScreen(close: () -> Unit, canDismiss: Boolean = true, background:Color=CardPaper, content: @Composable ColumnScope.() -> Unit) {
    Dialog(onDismissRequest = { if (canDismiss) close() }, properties = DialogProperties(
        usePlatformDefaultWidth = false, decorFitsSystemWindows = false, dismissOnClickOutside = false,
        dismissOnBackPress = canDismiss
    )) {
        JournalDialogBars()
        Surface(Modifier.fillMaxSize(), color = background, contentColor = Ink) {
            FeatureGuideHost {
                Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding(), content = content)
            }
        }
    }
}

@Composable
internal fun JournalPage(title: String, close: () -> Unit, actions: @Composable () -> Unit,
                         canDismiss: Boolean = true, content: @Composable ColumnScope.() -> Unit) {
    JournalFullScreen(close, canDismiss) {
        CenteredBar(Modifier.padding(horizontal = 12.dp, vertical = 6.dp).heightIn(min = 52.dp),leading={
            IconButton(close, enabled = canDismiss) {
                JournalIcon(JournalIcons.Back, "返回", Modifier.size(22.dp))
            }
        },trailing={actions()},measureTitleText=true) { BarTitle(title) }
        Column(Modifier.fillMaxWidth().weight(1f).padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun JournalFormSheet(title: String, close: () -> Unit, actions: @Composable () -> Unit,
                              showCloseButton: Boolean = true,
                              fullPage: Boolean = false,
                              canDismiss: Boolean = true,
                              content: @Composable ColumnScope.() -> Unit) {
    if (fullPage) {
        JournalPage(title, close, actions, canDismiss, content)
        return
    }
    JournalBottomSheet(close,canDismiss) {
        JournalSheetBody(title,close,actions,showCloseButton,canDismiss,content)
    }
}

@Composable
internal fun JournalSheetBody(title:String, close:()->Unit, actions:@Composable ()->Unit,
    showCloseButton:Boolean, canDismiss:Boolean, content:@Composable ColumnScope.()->Unit) {
    val limit=journalWindowSize().height * .9f
    Column(Modifier.fillMaxWidth().heightIn(max=limit)
        .imePadding().padding(start = 22.dp,end = 22.dp,bottom = 20.dp)) {
        CenteredBar(Modifier.padding(bottom=16.dp),leading={
            if (showCloseButton) IconButton(close,Modifier.size(40.dp),enabled=canDismiss) { JournalIcon(JournalIcons.Close,"取消",Modifier.size(18.dp)) }
        },trailing={actions()},measureTitleText=true) { BarTitle(title) }
        Column(Modifier.fillMaxWidth().weight(1f,fill=false),verticalArrangement=Arrangement.spacedBy(12.dp),content=content)
    }
}

// Short, static option lists should still scroll in landscape or at large font sizes.
// Lazy grids, lists and editors own their scroll state and use JournalFormSheet directly.
@Composable
internal fun JournalOptionsSheet(title:String, close:()->Unit, canDismiss:Boolean=true,
    content:@Composable ColumnScope.()->Unit) {
    JournalFormSheet(title,close,actions={},canDismiss=canDismiss) {
        JournalOptionList(content)
    }
}

@Composable
internal fun JournalOptionList(content:@Composable ColumnScope.()->Unit) {
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
        verticalArrangement=Arrangement.spacedBy(12.dp),content=content)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun JournalPrompt(
    onDismissRequest: () -> Unit,
    title: @Composable () -> Unit,
    confirmButton: @Composable () -> Unit,
    text: (@Composable () -> Unit)? = null,
    dismissButton: (@Composable () -> Unit)? = null,
    canDismiss: Boolean = true,
) {
    JournalBottomSheet(onDismissRequest,canDismiss) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
            .padding(start = 22.dp, end = 22.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            ProvideTextStyle(MaterialTheme.typography.titleMedium, title)
            if (text != null) ProvideTextStyle(MaterialTheme.typography.bodyMedium, text)
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End,
                itemVerticalAlignment = Alignment.CenterVertically) {
                dismissButton?.invoke()
                Surface(shape=CircleShape,color=Ink) {
                    MaterialTheme(colorScheme=MaterialTheme.colorScheme.copy(primary=CardPaper)) { confirmButton() }
                }
            }
        }
    }
}

