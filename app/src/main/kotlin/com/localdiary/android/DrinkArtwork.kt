package com.localdiary.android

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream

// Only small, re-encoded illustrations are kept. No gallery URI, EXIF or full-size photo.
internal const val ART_SIZE = 320
internal fun Context.drinkArtPrefs() = getSharedPreferences("drink-art-v1", Context.MODE_PRIVATE)
internal fun artKey(name:String) = nameKey(drinkShopKey(name)).substringBefore('(')
    .substringBefore('·').trim().ifEmpty { nameKey(name) }

internal fun Bitmap.stampData():String {
    require(width in 1..ART_SIZE && height in 1..ART_SIZE)
    val bytes=ByteArrayOutputStream()
    check(compress(Bitmap.CompressFormat.PNG,100,bytes))
    return Base64.encodeToString(bytes.toByteArray(),Base64.NO_WRAP)
}

internal fun decodeStamp(value:String):Bitmap {
    require(value.length in 1..700000)
    val bytes=Base64.decode(value,Base64.NO_WRAP)
    val bounds=BitmapFactory.Options().apply { inJustDecodeBounds=true }
    BitmapFactory.decodeByteArray(bytes,0,bytes.size,bounds)
    require(bounds.outWidth in 1..ART_SIZE && bounds.outHeight in 1..ART_SIZE && bounds.outMimeType=="image/png")
    return requireNotNull(BitmapFactory.decodeByteArray(bytes,0,bytes.size))
}

internal data class ShopDrawing(val name:String,val host:String,val seal:String) {
    fun json()=JSONObject().put("name",name).put("host",host).put("seal",seal).toString()
    companion object {
        fun read(value:String):ShopDrawing {
            val data=JSONObject(value)
            return ShopDrawing(data.getString("name"),data.getString("host"),data.getString("seal"))
        }
    }
}

internal fun Context.drawingSnapshot():JSONObject {
    val json=JSONObject()
    drinkArtPrefs().all.forEach { (key,value)-> if(value is String)json.put(key,JSONObject(value)) }
    return json
}

internal fun JSONObject.checkedDrawings():List<ShopDrawing> {
    val arts=optJSONObject("drinkArt")?:return emptyList()
    return arts.keys().asSequence().map { key->
        val drawing=ShopDrawing.read(arts.getJSONObject(key).toString())
        require(drawing.name.isNotBlank() && drawing.name.length<=128 && key==artKey(drawing.name))
        val images=listOf(drawing.host,drawing.seal).filter {it.isNotEmpty()}
        require(images.isNotEmpty())
        images.forEach { decodeStamp(it).recycle() }
        drawing
    }.toList()
}

internal fun Context.mergeDrawings(items:List<ShopDrawing>) {
    val prefs=drinkArtPrefs()
    val add=prefs.edit()
    items.forEach { val key=artKey(it.name); if(!prefs.contains(key))add.putString(key,it.json()) }
    add.apply()
}

@Composable internal fun shopDrawings():Map<String,ShopDrawing> {
    val prefs=LocalContext.current.applicationContext.drinkArtPrefs()
    fun snapshot()=prefs.all.mapNotNull { (key,data)->
        runCatching { key to ShopDrawing.read(data as String) }.getOrNull()
    }.toMap()
    var drawings by remember(prefs){mutableStateOf(snapshot())}
    DisposableEffect(prefs){
        val listener=SharedPreferences.OnSharedPreferenceChangeListener { _,_->drawings=snapshot() }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose {prefs.unregisterOnSharedPreferenceChangeListener(listener)}
    }
    return drawings
}

@Composable internal fun stampPainter(image:String?,fallback:Int):Painter {
    if(image.isNullOrBlank())return painterResource(fallback)
    val custom by key(image) {
        produceState<BitmapPainter?>(null) {
            value=withContext(Dispatchers.Default){runCatching {BitmapPainter(decodeStamp(image).asImageBitmap())}.getOrNull()}
        }
    }
    return custom ?: painterResource(fallback)
}

@Composable internal fun ShopDrawing?.hostPainter(fallback:Int)=stampPainter(this?.run {host.ifBlank{seal}},fallback)
@Composable internal fun ShopDrawing?.sealPainter(fallback:Int)=stampPainter(this?.run {seal.ifBlank{host}},fallback)
