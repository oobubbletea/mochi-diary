package com.localdiary.android

import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import android.os.SystemClock
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

// Render the real, theme-aware vectors together for a visual size and palette check.
internal fun Instrumentation.verifyMenuArt() {
    val app=targetContext.applicationContext
    check(app.packageName.endsWith(".daycheck"))
    val art=with(JournalIcons) { listOf(
        "新建" to ComposeNew, "重做输入" to RedoInput, "移到光标处" to MoveToCursor,
        "上下铺开" to Unfold, "分享网页" to Web, "双人拍贴" to PhotoStrip,
        "原记录" to Diary, "取消收藏" to Unsave, "解除关联" to Unlink,
        "补记" to AddDate, "就医详情" to MedicalNotes, "想做的小事" to DonePage,
        "当前位置" to Locate, "离线地图" to OfflineMap, "字体许可" to FontLicense
    ) }
    check(art.distinctBy { it.second.name }.size == art.size)
    for ((name,icon) in art) {
        check(icon.name.startsWith("Journal/")) { name }
        for (style in Appearance.entries) {
            val version=JournalIcons.variant(icon,style)
            check(version.root.size>0 && version.defaultWidth==24.dp && version.defaultHeight==24.dp)
        }
    }
    val screen=startActivitySync(Intent(app,HealthDataNoticeActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as HealthDataNoticeActivity
    val shown=CountDownLatch(1)
    try {
        runOnMainSync {
            screen.setContent {
                WarmTheme {
                    Column(Modifier.fillMaxSize().background(CardPaper).safeDrawingPadding()
                        .padding(horizontal=17.dp,vertical=24.dp).onGloballyPositioned { shown.countDown() }) {
                        Text("日记里的小图标",Modifier.padding(16.dp),style=MaterialTheme.typography.headlineSmall,color=Ink)
                        art.chunked(3).forEach { items ->
                            Row(Modifier.weight(1f).fillMaxWidth()) {
                                for ((name,icon) in items) Column(Modifier.weight(1f).fillMaxHeight(),
                                    horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center) {
                                    JournalIcon(icon,null,Modifier.size(36.dp),theme=Appearance.SOFT)
                                    Spacer(Modifier.height(12.dp))
                                    Text(name,style=MaterialTheme.typography.bodyMedium,color=SecondaryInk)
                                }
                            }
                        }
                    }
                }
            }
        }
        check(shown.await(18,TimeUnit.SECONDS))
        waitForIdleSync()
        SystemClock.sleep(600)
        val image=checkNotNull(uiAutomation.takeScreenshot())
        try {
            File(app.cacheDir,"menu-art.png").outputStream().use { check(image.compress(Bitmap.CompressFormat.PNG,100,it)) }
        } finally { image.recycle() }
    } finally { runOnMainSync { screen.finish() } }
}
