package com.localdiary.android

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import androidx.activity.compose.LocalActivity

@Suppress("DEPRECATION")
internal fun Intent.incomingBackup():Uri? {
    if(type !in setOf("application/zip","application/x-zip-compressed"))return null
    val uri=when(action) {
        Intent.ACTION_VIEW -> data
        Intent.ACTION_SEND -> getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
            ?: clipData?.takeIf{it.itemCount==1}?.getItemAt(0)?.uri
        else -> null
    }
    return uri?.takeIf{it.scheme=="content" && !it.authority.isNullOrBlank()}
}

class ReceiveBackupActivity:ComponentActivity() {
    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState)
        val uri=runCatching{intent.incomingBackup()}.getOrNull()
        if(uri==null){
            Toast.makeText(this,"请打开日记备份 ZIP",Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        enableEdgeToEdge()
        setContent {
            WarmTheme {
                if (!(application as DiaryApplication).draftsReady()) return@WarmTheme
                Box(Modifier.fillMaxSize().background(Paper)){
                    RestoreBackup(uri) { result->
                        if(result!=null)Toast.makeText(this@ReceiveBackupActivity,result,Toast.LENGTH_LONG).show()
                        finish()
                    }
                }
            }
        }
    }
}

// Both file picker and external hand-off share this preview. No writes until the user confirms.
@Composable
internal fun RestoreBackup(uri:Uri,finish:(String?)->Unit) {
    val app = LocalContext.current.applicationContext
    val activity = LocalActivity.current
    val session = backupSession()
    val onFinish by rememberUpdatedState(finish)
    var useReading by rememberSaveable(uri) {
        mutableStateOf(!app.getSharedPreferences("backup-history", 0).contains("lastCompleteExport"))
    }
    var current by remember(uri, session) { mutableStateOf<RestoreReview?>(null) }
    DisposableEffect(uri, session, activity) {
        val review = session.open(uri)
        current = review
        onDispose { if (activity?.isChangingConfigurations != true) session.close(review) }
    }
    val review = current ?: return
    val snapshot = review.preview
    val error = review.error
    val choices = review.choices
    val busy = review.busy || review.result != null
    LaunchedEffect(review.result) {
        review.result?.let { result ->
            session.close(review)
            onFinish(result)
        }
    }
    PanelPage("恢复预览",{
        if (!review.busy && review.result == null) {
            session.close(review)
            onFinish(null)
        }
    },actions={
        if(snapshot!=null) ConfirmAction(if(busy)"恢复中" else "确认恢复",
            enabled=!busy && snapshot.visibleConflicts(choices).all { it.id in choices }) { review.confirm(useReading) }
    },enabled=!busy) {
        if(snapshot==null) {
            Spacer(Modifier.height(8.dp))
            PanelCard {
                PanelOption(if(error.isBlank())"正在检查备份" else "无法打开备份",
                    if(error.isBlank())"核对记录和附件后显示预览" else error,JournalIcons.Folder,
                    trailing={MemoryCompanion(Pose.Lookup,Modifier.width(80.dp))})
                if(error.isBlank())LinearProgressIndicator(Modifier.fillMaxWidth(),color=Ink,trackColor=Paper)
            }
        }else{
            if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
            RestorePreviewContent(snapshot,choices,busy,error,Modifier.weight(1f),review.missing,useReading,{useReading=it},review.unreadable){id,choice->choices[id]=choice}
        }
    }
}

