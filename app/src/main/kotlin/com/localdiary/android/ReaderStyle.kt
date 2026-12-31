package com.localdiary.android

import android.content.Context
import android.net.Uri
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.localdiary.android.data.LocalPhotos
import kotlinx.coroutines.*
import java.time.format.DateTimeFormatter

internal fun Context.photoInfoEnabled()=getSharedPreferences("reader",0).getBoolean("photoInfo",false)
internal val LocalPhotoInfo=compositionLocalOf { false }

internal fun sortedCaptures(rows:List<Pair<String,Long?>>)=rows.sortedBy {it.second?:Long.MAX_VALUE}.map{it.first}

internal suspend fun LocalPhotos.captureOrder(
    batch: List<String>, context: Context, videoRefs: Set<String>? = null
) = withContext(Dispatchers.IO) {
    sortedCaptures(batch.map { ref ->
        ensureActive()
        // The tray has usually classified the batch already. Sorting can also
        // start before that scan finishes, or with the original picker URIs.
        val content = ref.startsWith("content:")
        val video = videoRefs?.contains(ref) ?: if (content) isVideoUri(ref)
            else runCatching { !isImage(ref) }.getOrDefault(false)
        val embedded = if (video) videoCaptureTime(ref) else capture(ref).time?.toInstant()?.toEpochMilli()
        val stamp = embedded ?: if (content) try {
            context.contentResolver.query(Uri.parse(ref),arrayOf("datetaken"),null,null,null)?.use {
                if(it.moveToFirst())it.getLong(0).takeIf{v->v>0} else null
            }
        } catch(e:RuntimeException){if(e is CancellationException)throw e;null} else null
        ref to stamp
    })
}

@Composable internal fun CaptureLine(photos:LocalPhotos,ref:String){
    val app=LocalContext.current.applicationContext as DiaryApplication
    val label by key(ref){produceState("",ref){
        val data=photos.capture(ref)
        val place=if(data.latitude!=null && data.longitude!=null)try{
            app.placeNames.find(data.latitude,data.longitude,detailedOnline=false)
        }catch(e:Exception){if(e is CancellationException) throw e; null} else null
        value=listOfNotNull(data.time?.format(DateTimeFormatter.ofPattern("M月d日 HH:mm")),place).joinToString(" · ")
    }}
    if(label.isNotBlank())Text(label,Modifier.padding(start=3.dp,top=6.dp),style=MaterialTheme.typography.bodySmall,color=SecondaryInk)
}

internal data class ReadStyle(val size:Int,val gap:Int,val paper:Int,val captions:Boolean) {
    val color get()=listOf(CardPaper,Color(0xfff8f5ee),Color(0xffedf3ef))[paper]
    val bodySize get()=listOf(14,15,17,19)[size]
    val lineHeight get()=bodySize+listOf(7,11,15)[gap]
    fun save(context:Context){
        context.getSharedPreferences("reader",0).edit().putInt("size",size).putInt("gap",gap)
            .putInt("paper",paper).putBoolean("photoInfo",captions).apply()
    }
}
internal fun Context.readStyle()=getSharedPreferences("reader",0).let{
    ReadStyle(it.getInt("size",1).coerceIn(0,3),it.getInt("gap",1).coerceIn(0,2),
        it.getInt("paper",0).coerceIn(0,2),photoInfoEnabled())
}

@Composable internal fun ReadingOptions(value:ReadStyle,sample:String,close:()->Unit,update:(ReadStyle)->Unit){
    var choice by remember { mutableStateOf(value) }
    JournalFormSheet("阅读设置",close,actions={ConfirmAction("保存阅读设置"){update(choice);close()}}){
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)){
            Surface(shape=personalCard,color=choice.color) {
                Text(sample.ifBlank{"日记正文预览"},Modifier.fillMaxWidth().padding(14.dp),maxLines=2,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    fontFamily=journalSerif,fontSize=choice.bodySize.sp,lineHeight=choice.lineHeight.sp)
            }
            Text("字号",style=MaterialTheme.typography.labelLarge)
            JournalSegments(listOf(0,1,2,3),choice.size,{listOf("小","标准","大","特大")[it]}){choice=choice.copy(size=it)}
            Text("行距",style=MaterialTheme.typography.labelLarge)
            JournalSegments(listOf(0,1,2),choice.gap,{listOf("紧凑","标准","宽松")[it]}){choice=choice.copy(gap=it)}
            Text("纸色",style=MaterialTheme.typography.labelLarge)
            JournalSegments(listOf(0,1,2),choice.paper,{listOf("白纸","米白","浅绿")[it]}){choice=choice.copy(paper=it)}
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                Column(Modifier.weight(1f)){
                    Text("照片下显示拍摄时间和地点",style=MaterialTheme.typography.bodyMedium)
                    Text("只用照片自带的信息，地点离线识别",style=MaterialTheme.typography.bodySmall,color=SecondaryInk)
                }
                JournalToggle(checked=choice.captions,onCheckedChange={choice=choice.copy(captions=it)})
            }
            Text("轻点正文可隐藏或显示工具栏",style=MaterialTheme.typography.bodySmall,color=SecondaryInk)
        }
    }
}
