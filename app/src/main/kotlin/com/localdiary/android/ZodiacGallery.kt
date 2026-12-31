package com.localdiary.android

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import java.io.OutputStream

// Export the art itself, never a screenshot of the window or the underlying diary.
internal fun Context.writeZodiacArt(year:Int, output:OutputStream) {
    val art=requireNotNull(BitmapFactory.decodeResource(resources,yearFriend(year).cover))
    try {
        val width=art.height*420/900
        val page=Bitmap.createBitmap(art,(art.width-width)/2,0,width,art.height)
        try {
            check(page.compress(Bitmap.CompressFormat.JPEG,96,output))
        } finally { if(page!==art) page.recycle() }
    } finally { art.recycle() }
}

@Composable
internal fun ZodiacGallery(firstYear:Int, dismiss:()->Unit) {
    val pager=rememberPagerState { yearFriends.size }
    val year=firstYear+pager.currentPage
    val context=LocalContext.current.applicationContext
    val export=LocalDocumentExport.current
    val saving=export.busy
    Dialog({if(!saving)dismiss()},properties=DialogProperties(usePlatformDefaultWidth=false,decorFitsSystemWindows=false)){
        val view=LocalView.current
        SideEffect {
            (view.parent as? DialogWindowProvider)?.window?.let {
                WindowCompat.getInsetsController(it,view).apply {
                    isAppearanceLightStatusBars=yearFriend(year).cover!=R.drawable.front_sheep
                    isAppearanceLightNavigationBars=true
                }
            }
        }
        Box(Modifier.fillMaxSize()){
            HorizontalPager(pager,modifier=Modifier.fillMaxSize(),userScrollEnabled=!saving) { page ->
                YearIllustration(firstYear+page,showTitle=false)
            }
            Row(Modifier.align(Alignment.TopCenter).safeDrawingPadding().fillMaxWidth()
                .padding(horizontal=18.dp,vertical=14.dp),verticalAlignment=Alignment.CenterVertically){
                RaisedIconAction(dismiss,enabled=!saving){JournalIcon(JournalIcons.Close,"关闭画册")}
                Spacer(Modifier.weight(1f))
                RaisedIconAction({
                    export.save("团子·"+yearFriend(year).animal+"年.jpg","image/jpeg") {
                        context.writeZodiacArt(year,it)
                    }
                },enabled=!saving && !pager.isScrollInProgress){
                    if(saving) CircularProgressIndicator(Modifier.size(18.dp),strokeWidth=2.dp)
                    else JournalIcon(JournalIcons.Download,"保存无字壁纸")
                }
            }
            Row(Modifier.align(Alignment.BottomCenter).safeDrawingPadding().padding(bottom=26.dp)
                .background(Color.White.copy(alpha=.9f),CircleShape).padding(horizontal=18.dp,vertical=11.dp),
                horizontalArrangement=Arrangement.spacedBy(10.dp),verticalAlignment=Alignment.CenterVertically){
                Text("$year · "+yearFriend(year).animal+"年",color=Ink,style=MaterialTheme.typography.titleSmall)
                Text("${pager.currentPage+1} / ${yearFriends.size}",color=SecondaryInk,style=MaterialTheme.typography.bodySmall)
            }
        }
    }
}
