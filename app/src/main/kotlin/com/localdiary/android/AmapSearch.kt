package com.localdiary.android

import android.net.Uri
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import kotlin.math.*

internal class AmapError(message: String) : IOException(message)

internal suspend fun searchAmap(key: String, term: String): List<MapMatch> = withContext(Dispatchers.IO) {
    val uri = Uri.parse("https://restapi.amap.com/v5/place/text").buildUpon()
        .appendQueryParameter("key", key)
        .appendQueryParameter("keywords", term)
        .appendQueryParameter("page_size", "20")
        .build()
    parseAmapResults(requestAmap(uri))
}

private fun requestAmap(uri: Uri): JSONObject {
    val connection = URL(uri.toString()).openConnection() as HttpURLConnection
    try {
        connection.connectTimeout = 5000
        connection.readTimeout = 7000
        connection.instanceFollowRedirects = false
        if (connection.responseCode != 200) throw AmapError("高德服务暂时不可用，请稍后重试")
        return JSONObject(connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() })
    } finally {
        connection.disconnect()
    }
}

internal fun parseAmapResults(reply: JSONObject): List<MapMatch> {
    if (reply.optString("status") != "1") {
        throw AmapError(when (val code = reply.optString("infocode")) {
            "10001", "10002", "10005", "10007", "10009", "10012", "10013" -> "高德鉴权失败，请检查 Web 服务 Key 和服务权限（$code）"
            "10003", "10004", "10044" -> "高德搜索额度或频率已达上限（$code）"
            else -> "高德暂时无法搜索（$code）"
        })
    }
    val pois = reply.optJSONArray("pois") ?: return emptyList()
    return buildList {
        for (i in 0 until pois.length()) {
            val poi = pois.optJSONObject(i) ?: continue
            fun field(name: String) = (poi.opt(name) as? String).orEmpty().trim()
            val title = field("name")
            val xy = field("location").split(',')
            if (title.isBlank() || xy.size != 2) continue
            val lon = xy[0].toDoubleOrNull() ?: continue
            val lat = xy[1].toDoubleOrNull() ?: continue
            if (lat !in -90.0..90.0 || lon !in -180.0..180.0) continue
            val point = amapToMapPoint(lat, lon)
            val address = listOf(field("cityname"), field("adname"), field("address")).filter(String::isNotBlank).distinct().joinToString(" ")
            val detail = listOf(field("type").substringAfterLast(';'), address).filter(String::isNotBlank).joinToString(" · ")
            add(MapMatch(title, detail, point.copy(name = title), 17))
        }
    }
}

// Invert the GCJ-02 offset before placing a domestic search result on the WGS84 basemap.
internal fun amapToMapPoint(lat: Double, lon: Double): Place {
    if (lon !in 72.004..137.8347 || lat !in 0.8293..55.8271) return Place(lat, lon)
    var guess = Place(lat, lon)
    repeat(3) {
        val offset = amapOffset(guess.lat, guess.lon)
        guess = Place(lat - offset.lat, lon - offset.lon)
    }
    return guess
}

private fun amapOffset(y0: Double, x0: Double): Place {
    val x = x0 - 105
    val y = y0 - 35
    val ripple = (20*sin(6*x*PI) + 20*sin(2*x*PI))*2/3
    val dy = -100 + 2*x + 3*y + .2*y*y + .1*x*y + .2*sqrt(abs(x)) + ripple +
        (20*sin(y*PI) + 40*sin(y*PI/3) + 160*sin(y*PI/12) + 320*sin(y*PI/30))*2/3
    val dx = 300 + x + 2*y + .1*x*x + .1*x*y + .1*sqrt(abs(x)) + ripple +
        (20*sin(x*PI) + 40*sin(x*PI/3) + 150*sin(x*PI/12) + 300*sin(x*PI/30))*2/3
    val rad = y0*PI/180
    val e2 = 0.006693421622965943
    val m = 1 - e2*sin(rad).pow(2)
    return Place(dy*180/(6335552.717000426 / (m*sqrt(m))*PI), dx*180/(6378245.0 / sqrt(m)*cos(rad)*PI))
}

internal suspend fun nearbyAddress(key: String, point: Place): String? = withContext(Dispatchers.IO) {
    if (key.isBlank() || point.lon !in 72.004..137.8347 || point.lat !in 0.8293..55.8271) return@withContext null
    val delta = amapOffset(point.lat, point.lon)
    val xy = String.format(java.util.Locale.ROOT, "%.6f,%.6f", point.lon + delta.lon, point.lat + delta.lat)
    val uri = Uri.parse("https://restapi.amap.com/v3/geocode/regeo").buildUpon()
        .appendQueryParameter("key", key).appendQueryParameter("location", xy)
        .appendQueryParameter("radius", "150").appendQueryParameter("extensions", "all").build()
    try {
        addressLabel(requestAmap(uri))
    } catch (_: IOException) { null } catch (_: org.json.JSONException) { null }
}

internal fun addressLabel(reply: JSONObject): String? {
    if (reply.optString("status") != "1") return null
    val address = reply.optJSONObject("regeocode") ?: return null
    fun JSONObject.field(name: String) = (opt(name) as? String).orEmpty().trim()
    val parts = address.optJSONObject("addressComponent") ?: return null
    val road = parts.optJSONObject("streetNumber")
    val street = road?.field("street").orEmpty()
    val district = parts.field("district")
    fun label(detail: String) = listOf(district, detail).filter(String::isNotEmpty).distinct().joinToString(" · ")
    val areas = address.optJSONArray("aois")
    if (areas != null) {
        val containing = (0 until areas.length()).mapNotNull { areas.optJSONObject(it) }
            .filter { it.optDouble("distance") == 0.0 && it.field("name").isNotBlank() }
            .minByOrNull { it.optDouble("area").takeIf { size -> size > 0 } ?: Double.MAX_VALUE }
        if (containing != null) return containing.field("name")
    }
    val pois = address.optJSONArray("pois")
    if (pois != null) {
        val close = (0 until pois.length()).mapNotNull { i -> pois.optJSONObject(i) }
            .filter { it.field("name").isNotEmpty() && it.optDouble("distance") in 0.0..40.0 }
            .minByOrNull { it.optDouble("distance") }
        if (close != null) return label(close.field("name") + "附近")
    }
    if (street.isNotEmpty()) return label(street + road?.field("number").orEmpty())
    val roads = address.optJSONArray("roads")
    if (roads != null) {
        val closest = (0 until roads.length()).mapNotNull(roads::optJSONObject)
            .filter { it.field("name").isNotEmpty() && it.optDouble("distance") in 0.0..100.0 }
            .minByOrNull { it.optDouble("distance") }
        if (closest != null) return label(closest.field("name") + if (closest.optDouble("distance") > 20.0) "附近" else "")
    }
    return null
}
