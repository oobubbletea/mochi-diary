package com.localdiary.android

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import org.json.JSONObject

internal fun Context.cityArtPrefs()=getSharedPreferences("city-art-v1",Context.MODE_PRIVATE)

internal fun JSONObject.checkedCityArt():Map<String,String>{
    if(!has("cityArt"))return emptyMap()
    val images=getJSONObject("cityArt")
    return images.keys().asSequence().associateWith { name ->
        require(name.isNotBlank() && name.length<=256 && name==name.trim())
        images.getString(name).also { decodeStamp(it).recycle() }
    }
}

internal fun Context.mergeCityArt(images:Map<String,String>){
    if(images.isEmpty())return
    val prefs=cityArtPrefs()
    val edit=prefs.edit()
    images.forEach{(name,data)-> if(!prefs.contains(name))edit.putString(name,data)}
    edit.apply()
}

@Composable internal fun CityStampEditor(city:CityMark,original:String?,close:()->Unit,saved:()->Unit) {
    val app=LocalContext.current.applicationContext as DiaryApplication
    val scope=rememberCoroutineScope()
    var draft by remember(city.name){mutableStateOf(original)}
    var busy by remember { mutableStateOf(false) }
    var error by remember {mutableStateOf("")}
    val pick=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri->
        if(uri!=null)scope.launch {
            busy=true
            error=""
            try{
                draft=withContext(Dispatchers.IO){
                    val image=requireNotNull(app.photos.decode(uri.toString(),ART_SIZE))
                    try { image.stampData() } finally { image.recycle() }
                }
            }catch(e:CancellationException){throw e}
            catch(_:Exception){error="没能打开这张图，换一张 PNG 或 JPG 试试。"}
            finally{busy=false}
        }
    }
    fun commit(){
        if(busy)return
        busy=true
        scope.launch {
            try{
                val ok=withContext(Dispatchers.IO){
                    val write=app.cityArtPrefs().edit()
                    if(draft==null)write.remove(city.name) else write.putString(city.name,draft)
                    write.commit()
                }
                if(ok)saved() else error="未能保存，请检查存储空间。"
            }finally{busy=false}
        }
    }
    // A second input can arrive before the sheet recomposes with canDismiss=false.
    PanelSheet(city.name+"邮戳",{if(!busy)close()},canDismiss=!busy,actions={
        ConfirmAction("保存邮戳",!busy && draft!=original,::commit)
    }){
        CityStamp(city,Modifier.align(Alignment.CenterHorizontally).widthIn(max=258.dp).fillMaxWidth().padding(9.dp),draft)
        PanelCard {
            PanelOption(if(draft==null)"选择我的画" else "换一张画","建议用 7∶5 横图，可用透明底 PNG",JournalIcons.Photo,!busy){
                pick.launch(arrayOf("image/*"))
            }
            if(draft!=null){
                PanelRule()
                PanelOption("恢复默认图案","只换插画，保留所有记录",JournalIcons.Postmark,!busy){
                    draft=null
                    error=""
                }
            }
        }
        if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
        if(error.isNotEmpty())Text(error,color=MaterialTheme.colorScheme.error)
    }
}
