package com.localdiary.android

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import com.localdiary.android.data.DiaryDatabase
import com.localdiary.android.data.LocalPhotos
import com.localdiary.android.data.inYear
import java.io.OutputStream

internal suspend fun writeDiaryYear(database: DiaryDatabase, photos: LocalPhotos, year: Int, book: Boolean, out: OutputStream) {
    if (book) writeDiaryBook(out, database.diaries().inYear(year), photos, photos.context.resources.getFont(R.font.noto_serif_sc))
    else exportJournal(database, photos, out, diaryYear = year)
}

@Composable
internal fun AnnualDiaryExport(year: Int, hasEntries: Boolean) {
    val app = LocalContext.current.applicationContext as DiaryApplication
    val export = LocalDocumentExport.current
    var menu by remember { mutableStateOf(false) }
    Box {
        val cancelling = export.canCancel
        RaisedIconAction({ if (cancelling) export.cancelPreparation() else menu = true },
            enabled = cancelling || (hasEntries && !export.busy)) {
            if (export.busy) Box(contentAlignment=Alignment.Center) {
                CircularProgressIndicator(Modifier.size(23.dp), strokeWidth=2.dp, color=Ink)
                if (cancelling) JournalIcon(JournalIcons.Close,"取消导出",Modifier.size(14.dp),tint=Ink)
            } else JournalIcon(JournalIcons.Download,"导出全年日记",Modifier.size(21.dp))
        }
        if (menu) AnnualExportSheet(year, { menu=false }) { book ->
            menu=false
            val name = if (book) "${year}年日记册.pdf" else "${year}年日记.zip"
            export.save(name, if (book) "application/pdf" else "application/zip", cancellable=true) { out ->
                writeDiaryYear(app.database, app.photos, year, book, out)
            }
        }
    }
}
