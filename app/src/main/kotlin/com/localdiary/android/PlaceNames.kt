package com.localdiary.android

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.location.Location
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.cos
import kotlin.math.roundToInt

internal data class SearchArea(val term: String, val bounds: List<String>)

internal class PlaceNames(private val context: Context) {
    private val db by lazy { openAsset("place-names-v1.db") }
    private val venues by lazy { openAsset("shenzhen-venues-v1.db") }
    private val addressLock = Mutex()
    private var cachedKey: String? = null
    private data class CachedAddress(val time: Long, val label: String?)
    private val recentAddresses = android.util.LruCache<Pair<Int,Int>, CachedAddress>(64)
    private val prefs = context.getSharedPreferences("place-search", Context.MODE_PRIVATE)
    var onlineNames: Boolean
        get() = prefs.getBoolean("online-names", context.getSharedPreferences("basemap", Context.MODE_PRIVATE)
            .getString("provider", null) != "offline")
        set(value) { prefs.edit().putBoolean("online-names", value).apply() }
    val landmarks by lazy { openAsset("search-places-v1.db") }
    val shenzhenPlaces by lazy { openAsset("shenzhen-places-pilot-v1.db") }
    private fun openAsset(asset: String): SQLiteDatabase {
        val file = File(context.noBackupFilesDir, asset)
        if (!file.exists()) {
            val part = File(file.parentFile, file.name + ".tmp")
            context.assets.open(file.name).use { input -> part.outputStream().use { input.copyTo(it) } }
            check(part.renameTo(file))
        }
        return SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS)
    }

    private data class DistrictBounds(val names: List<String>, val box: List<Double>)
    private val searchAreas by lazy {
        db.rawQuery("SELECT label,min(south),max(north),min(west),max(east) FROM district GROUP BY label", null).use { rows ->
            buildList {
                while (rows.moveToNext()) add(DistrictBounds(rows.getString(0).split(" · "), (1..4).map(rows::getDouble)))
            }
        }
    }

    fun splitArea(query: String): SearchArea? {
        var remaining = query.trim()
        var areas = searchAreas
        var matched = false
        for (level in 0..1) {
            fun prefix(area: DistrictBounds): String? {
                val name = area.names.getOrNull(level) ?: return null
                val short = name.trimEnd('市','县','区','州','盟','旗')
                return listOf(name, short).firstOrNull { it.length >= 2 && remaining.startsWith(it) && remaining.removePrefix(it).trim().length >= 2 }
            }
            val best = areas.mapNotNull(::prefix).maxByOrNull { it.length } ?: continue
            val matches = areas.filter { prefix(it) == best }
            if (level == 1 && matches.size > 1) continue
            remaining = remaining.removePrefix(best).trim()
            areas = matches
            matched = true
        }
        if (!matched) return null
        val box = (0..3).map { i ->
            val value = if (i % 2 == 0) areas.minOf { it.box[i] } else areas.maxOf { it.box[i] }
            (value * 1000000).roundToInt().toString()
        }
        return SearchArea(remaining, box)
    }

    suspend fun find(lat: Double, lon: Double, detailedOnline: Boolean = false): String? = withContext(Dispatchers.IO) {
        venue(lat, lon) ?: (if (detailedOnline && onlineNames) onlineAddress(lat, lon) else null)
            ?: nearbyRoad(lat, lon) ?: installedMapLabel(lat, lon) ?: district(lat, lon) ?: nearbyCity(lat, lon)
    }

    private fun installedMapLabel(lat: Double, lon: Double): String? {
        val maps = (context.applicationContext as DiaryApplication).maps
        return maps.features.nearbyLabel(lat, lon, maps.installed.value)
    }

    suspend fun recordName(point: Place?): String? {
        if (point == null || point.name.isNotBlank()) return point?.name
        return try { find(point.lat, point.lon, detailedOnline = true) }
            catch (_: java.io.IOException) { null } catch (_: android.database.SQLException) { null }
    }

    private suspend fun onlineAddress(lat: Double, lon: Double): String? = addressLock.withLock {
        val key = (context.applicationContext as DiaryApplication).amapKeys.web
        if (cachedKey != key) {
            recentAddresses.evictAll()
            cachedKey = key
        }
        if (key.isBlank()) return@withLock null
        val cell = (lat * 100000).roundToInt() to (lon * 100000).roundToInt()
        val now = android.os.SystemClock.elapsedRealtime()
        recentAddresses.get(cell)?.let { if (now - it.time < (if (it.label == null) 15000L else 1800000L)) return@withLock it.label }
        nearbyAddress(key, Place(lat, lon)).also { recentAddresses.put(cell, CachedAddress(now, it)) }
    }

    private fun nearbyRoad(lat: Double, lon: Double): String? {
        if (lat !in 22.39..22.9 || lon !in 113.65..114.66) return null
        val args = arrayOf((lon*100).toInt().toString(), (lat*100).toInt().toString())
        val scaleX = 111320.0 * cos(Math.toRadians(lat))
        var best = 80.0 * 80.0
        var name: String? = null
        venues.rawQuery("SELECT name,line FROM road WHERE cellX=? AND cellY=?", args).use { rows ->
            while (rows.moveToNext()) {
                val line = ByteBuffer.wrap(rows.getBlob(1)).order(ByteOrder.LITTLE_ENDIAN)
                fun x() = (line.int / 100000.0 - lon) * scaleX
                fun y() = (line.int / 100000.0 - lat) * 111320.0
                var ax = x()
                var ay = y()
                while (line.hasRemaining()) {
                    val bx = x()
                    val by = y()
                    val dx = bx - ax
                    val dy = by - ay
                    val length2 = dx*dx + dy*dy
                    val t = if (length2 == 0.0) 0.0 else (-(ax*dx + ay*dy)/length2).coerceIn(0.0,1.0)
                    val distance2 = (ax+t*dx)*(ax+t*dx) + (ay+t*dy)*(ay+t*dy)
                    if (distance2 < best) { best = distance2; name = rows.getString(0) }
                    ax = bx
                    ay = by
                }
            }
        }
        return name?.let { if (best <= 20.0*20.0) it else it + "附近" }
    }

    private fun venue(lat: Double, lon: Double): String? {
        if (lat !in 22.39..22.9 || lon !in 113.65..114.66) return null
        val params = arrayOf(lon.toString(), lon.toString(), lat.toString(), lat.toString())
        val sql = "SELECT name,rings FROM venue WHERE west<=? AND east>=? AND south<=? AND north>=? ORDER BY priority,area"
        venues.rawQuery(sql, params).use { rows ->
            val x = (lon * 100000).roundToInt()
            val y = (lat * 100000).roundToInt()
            while (rows.moveToNext()) if (contains(rows.getBlob(1), x, y)) return rows.getString(0)
        }
        return null
    }

    suspend fun search(query: String): List<MapMatch> = withContext(Dispatchers.IO) {
        val matches = mutableListOf<MapMatch>()
        val citySql = """SELECT DISTINCT name,lat,lon FROM city WHERE instr(lower(name),lower(?)) > 0
            ORDER BY (lower(name)=lower(?)) DESC, length(name), name, lat LIMIT 25"""
        db.rawQuery(citySql, arrayOf(query, query)).use { rows ->
            while (rows.moveToNext()) {
                val lat = rows.getDouble(1)
                val lon = rows.getDouble(2)
                matches += MapMatch(rows.getString(0), district(lat, lon) ?: "城市", Place(lat, lon), 12)
            }
        }
        // A district can have multiple islands. Use its largest polygon to frame the result.
        val districtSql = """SELECT label,west,east,south,north,max((east-west)*(north-south))
            FROM district WHERE instr(label,?) > 0 GROUP BY label ORDER BY length(label),label LIMIT 25"""
        db.rawQuery(districtSql, arrayOf(query)).use { rows ->
            while (rows.moveToNext()) {
                val lat = (rows.getDouble(3) + rows.getDouble(4)) / 2
                val lon = (rows.getDouble(1) + rows.getDouble(2)) / 2
                matches += MapMatch(rows.getString(0), "区县", Place(lat, lon), 11)
            }
        }
        matches
    }

    internal fun recordedCity(lat:Double?,lon:Double?):String? {
        if(lat==null || lon==null)return null
        return runCatching {
            val label=district(lat,lon)
            label?.substringBefore(" · ")?.takeIf { it.endsWith("市") || label.contains(" · ") }
                ?: nearbyCity(lat,lon)
        }.getOrNull()
    }

    private fun district(lat: Double, lon: Double): String? {
        val bounds = arrayOf(lon.toString(), lon.toString(), lat.toString(), lat.toString())
        db.rawQuery("SELECT label, rings FROM district WHERE west<=? AND east>=? AND south<=? AND north>=?", bounds).use { rows ->
            val x = (lon * 100000).roundToInt()
            val y = (lat * 100000).roundToInt()
            while (rows.moveToNext()) {
                if (contains(rows.getBlob(1), x, y)) return rows.getString(0)
            }
        }
        return null
    }

    // Rings include their closing vertex. Even-odd crossings also exclude interior holes.
    private fun contains(blob: ByteArray, x: Int, y: Int): Boolean {
        val data = ByteBuffer.wrap(blob).order(ByteOrder.LITTLE_ENDIAN)
        var inside = false
        while (data.hasRemaining()) {
            val count = data.int
            var ax = data.int
            var ay = data.int
            repeat(count - 1) {
                val bx = data.int
                val by = data.int
                if ((ay > y) != (by > y) && x < ax + (bx - ax).toDouble() * (y - ay) / (by - ay)) inside = !inside
                ax = bx
                ay = by
            }
        }
        return inside
    }

    private fun nearbyCity(lat: Double, lon: Double): String? {
        val span = 0.14 // A little over the 15 km lookup radius.
        val longitudeSpan = span / cos(Math.toRadians(lat)).coerceAtLeast(0.0001)
        var closest = 15000f
        var name: String? = null
        val distance = FloatArray(1)
        db.rawQuery("SELECT lat,lon,name FROM city WHERE lat BETWEEN ? AND ?",
            arrayOf((lat-span).toString(), (lat+span).toString())).use { rows ->
            while (rows.moveToNext()) {
                val cityLon = rows.getDouble(1)
                val difference = kotlin.math.abs(lon - cityLon)
                if (minOf(difference, 360 - difference) <= longitudeSpan) {
                    Location.distanceBetween(lat, lon, rows.getDouble(0), cityLon, distance)
                    if (distance[0] < closest) {
                        closest = distance[0]
                        name = rows.getString(2)
                    }
                }
            }
        }
        return name?.let { "${it}附近" }
    }
}

@Composable
internal fun displayPlaceName(point: Place?): String? {
    if (point == null) return null
    if (point.name.isNotBlank()) return point.name
    val app = LocalContext.current.applicationContext as DiaryApplication
    var resolved by remember(point.lat, point.lon) { mutableStateOf<String?>(null) }
    LaunchedEffect(point.lat, point.lon) {
        resolved = app.placeNames.recordName(point)
    }
    return resolved
}
