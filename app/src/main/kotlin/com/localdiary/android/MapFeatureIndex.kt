package com.localdiary.android

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.database.sqlite.SQLiteStatement
import android.os.SystemClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import org.mapsforge.core.model.LatLong
import org.mapsforge.core.model.Tag
import org.mapsforge.core.model.Tile
import org.mapsforge.map.reader.MapFile
import java.util.Locale
import kotlin.math.cos
import kotlin.math.roundToInt

internal data class FeatureProgress(val message: String = "", val failed: Boolean = false, val revision: Long = 0)

// This database is derived solely from the installed maps. Diary data stays in Room.
internal class MapFeatureIndex(context: Context) {
    private val helper = object : SQLiteOpenHelper(context, "map-features.db", null, 2) {
        override fun onConfigure(db: SQLiteDatabase) { db.setForeignKeyConstraintsEnabled(true) }
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE region(path TEXT PRIMARY KEY, stamp TEXT NOT NULL, nextBlock INTEGER NOT NULL)")
            db.execSQL("""CREATE TABLE feature(region TEXT NOT NULL REFERENCES region(path) ON DELETE CASCADE,
                name TEXT NOT NULL, category TEXT NOT NULL, address TEXT NOT NULL, keywords TEXT NOT NULL,
                lat INTEGER NOT NULL, lon INTEGER NOT NULL, UNIQUE(region,name,category,lat,lon))""")
            onUpgrade(db, 1, 2)
        }
        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            if (oldVersion < 2) db.execSQL("CREATE INDEX IF NOT EXISTS feature_area ON feature(region,lat,lon)")
        }
    }.apply { setWriteAheadLoggingEnabled(true) }
    val progress = MutableStateFlow(FeatureProgress())
    private fun report(message: String, failed: Boolean = false) {
        progress.value = FeatureProgress(message, failed, progress.value.revision + 1)
    }

    suspend fun synchronize(files: Map<String, LocalMap>, labels: Map<String,String>) = withContext(Dispatchers.IO) {
        val failures = mutableListOf<String>()
        try {
            val db = helper.writableDatabase
            val old = db.rawQuery("SELECT path FROM region", null).use { rows ->
                buildList { while (rows.moveToNext()) add(rows.getString(0)) }
            }
            for (key in old - files.keys) db.delete("region", "path=?", arrayOf(key))
            for ((key, local) in files.entries.sortedBy { it.value.file.length() }) {
                val region = labels[key] ?: key
                try {
                    indexMap(db, key, local, region)
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) {
                    android.util.Log.w("MapFeatureIndex", "Unable to index $key", e)
                    failures += region
                }
            }
            if (failures.isEmpty()) report("") else report("部分地点索引未完成（${failures.joinToString("、")}）", true)
        } catch (e: android.database.SQLException) {
            report("地点索引暂时不可用，请检查手机剩余空间", true)
        }
    }

    private suspend fun indexMap(db: SQLiteDatabase, key: String, local: LocalMap, label: String) {
        val file = MapFile(local.file, "zh")
        try {
            val maxZoom = file.mapFileInfo.zoomLevelMax
            val grid = file.mapFileHeader.getSubFileParameter(maxZoom.toInt())
            // Read each storage block once, including names visible only at street-level zoom.
            file.setMapCallback { maxZoom }
            val stamp = "${file.mapFileInfo.mapDate}/${local.file.length()}/${local.file.lastModified()}"
            val saved = db.rawQuery("SELECT nextBlock FROM region WHERE path=? AND stamp=?", arrayOf(key,stamp)).use {
                if (it.moveToFirst()) it.getLong(0) else null
            }
            if (saved == grid.numberOfBlocks) return
            if (saved == null) db.execSQL("INSERT OR REPLACE INTO region VALUES(?,?,0)", arrayOf(key,stamp))
            var cursor = saved ?: 0
            report("正在整理${label}的离线地点 · ${cursor*100/grid.numberOfBlocks}%")
            var lastUpdate = SystemClock.elapsedRealtime()
            db.compileStatement("INSERT OR IGNORE INTO feature VALUES(?,?,?,?,?,?,?)").use { insert ->
                while (cursor < grid.numberOfBlocks) {
                    currentCoroutineContext().ensureActive()
                    val end = minOf(cursor + 48, grid.numberOfBlocks)
                    db.beginTransactionNonExclusive()
                    try {
                        while (cursor < end) {
                            currentCoroutineContext().ensureActive()
                            val x = grid.boundaryTileLeft + cursor % grid.blocksWidth
                            val y = grid.boundaryTileTop + cursor / grid.blocksWidth
                            val tile = Tile(x.toInt(), y.toInt(), grid.baseZoomLevel, 256)
                            val features = checkNotNull(file.readNamedItems(tile)) { "Unreadable map block $cursor" }
                            features.pois.forEach { add(insert, key, it.tags, it.position, local) }
                            features.ways.forEach { way ->
                                val line = way.latLongs.firstOrNull()
                                val point = way.labelPosition ?: line?.getOrNull(line.size / 2)
                                if (point != null) add(insert, key, way.tags, point, local)
                            }
                            cursor++
                        }
                        db.execSQL("UPDATE region SET nextBlock=? WHERE path=?", arrayOf<Any>(cursor, key))
                        db.setTransactionSuccessful()
                    } finally { db.endTransaction() }
                    val now = SystemClock.elapsedRealtime()
                    if (now - lastUpdate > 1800 || cursor == grid.numberOfBlocks) {
                        report("正在整理${label}的离线地点 · ${cursor*100/grid.numberOfBlocks}%")
                        lastUpdate = now
                    }
                }
            }
        } finally { file.close() }
    }

    private fun add(insert: SQLiteStatement, key: String, tags: List<Tag>, point: LatLong, local: LocalMap) {
        if (!local.bounds.contains(point)) return
        fun tag(key: String) = tags.firstOrNull { it.key == key }?.value.orEmpty()
        val street = tag("addr:street")
        val number = tag("addr:housenumber")
        val address = street + number
        val name = tag("name").ifBlank { address.takeIf { street.isNotBlank() && number.isNotBlank() }.orEmpty() }.trim()
        if (name.isEmpty()) return
        val category = when {
            tag("railway") in setOf("station","halt","subway_entrance","tram_stop") || tag("public_transport") == "station" -> "轨道交通"
            tag("highway") == "bus_stop" || tag("amenity") == "bus_station" -> "公交站"
            tag("highway").isNotEmpty() -> "道路"
            tag("shop").isNotEmpty() -> "商店"
            tag("amenity") in setOf("cafe","restaurant","fast_food","bar") -> "餐饮"
            tag("tourism").isNotEmpty() || tag("leisure") == "park" -> "景点"
            number.isNotEmpty() -> "门牌"
            tag("building").isNotEmpty() -> "建筑"
            else -> "地点"
        }
        val alternate = tags.filter { it.key.startsWith("name:") || it.key == "alt_name" || it.key == "brand" }.joinToString(" ") { it.value }
        val station = if (category == "轨道交通") name.removeSuffix("站") + "站 " + name.removeSuffix("站") + "地铁站" else ""
        val keywords = (name + " " + alternate + " " + tag("addr:city") + address + " " + station).lowercase(Locale.ROOT)
        insert.bindString(1, key)
        insert.bindString(2, name)
        insert.bindString(3, category)
        insert.bindString(4, address)
        insert.bindString(5, keywords)
        insert.bindLong(6, (point.latitude * 1000000).roundToInt().toLong())
        insert.bindLong(7, (point.longitude * 1000000).roundToInt().toLong())
        insert.executeInsert()
    }

    private data class Hit(val match: MapMatch, val kind: String, val rank: Int, val distance: Double)

    // Downloaded map indexes contain representative points, not venue boundaries.
    fun nearbyLabel(lat: Double, lon: Double, files: Map<String,LocalMap>): String? {
        val origin = LatLong(lat, lon)
        val regions = files.filterValues { it.bounds.contains(origin) }.keys
        if (regions.isEmpty()) return null
        val spanY = 0.00075
        val spanX = spanY / cos(Math.toRadians(lat)).coerceAtLeast(0.01)
        val bounds = listOf(lat-spanY,lat+spanY,lon-spanX,lon+spanX).map { (it*1000000).roundToInt().toString() }
        val sql = "SELECT name,category,lat,lon FROM feature WHERE region=? AND lat BETWEEN ? AND ? AND lon BETWEEN ? AND ?"
        var best = 80.0
        var label: String? = null
        for (region in regions) helper.readableDatabase.rawQuery(sql, (listOf(region)+bounds).toTypedArray()).use { rows ->
            while (rows.moveToNext()) {
                val point = LatLong(rows.getInt(2)/1000000.0, rows.getInt(3)/1000000.0)
                val distance = origin.sphericalDistance(point)
                if (distance < best && (rows.getString(1) == "道路" || distance <= 30)) {
                    best = distance
                    label = rows.getString(0) + "附近"
                }
            }
        }
        return label
    }

    private fun sameSiteRadius(kind: String, name: String) = when (kind) {
        "道路" -> 600
        "轨道交通", "建筑" -> 200
        "地点" -> if (name.endsWith("天地") || name.endsWith("广场") || name.endsWith("购物中心")) 500 else 280
        "景点", "公园" -> 280
        else -> 35
    }

    suspend fun search(query: String, center: Place, regions: Map<String,String>, names: PlaceNames): List<MapMatch> = withContext(Dispatchers.IO) {
        val area = names.splitArea(query)
        val terms = (area?.term ?: query).lowercase(Locale.ROOT).split(Regex("\\s+")).filter { it.isNotEmpty() }.take(12)
        if (terms.isEmpty()) return@withContext emptyList()
        val baseline = mapOf("cn" to "中国地名库", "asia/china/guangdong.map" to "广东")
        val hits = mutableListOf<Hit>()
        hits += lookup(names.shenzhenPlaces, query, area, terms, center, mapOf("sz-osm" to "深圳 · OSM", "sz-overture" to "深圳 · Overture"))
        if (regions.isNotEmpty()) hits += lookup(helper.readableDatabase, query, area, terms, center, regions)
        hits += lookup(names.landmarks, query, area, terms, center, baseline)
        val chosen = mutableListOf<Hit>()
        for (hit in hits.sortedWith(compareBy<Hit> { it.rank }.thenBy { it.distance })) {
            val p = hit.match.point
            if (chosen.none { other ->
                val q = other.match.point
                other.kind == hit.kind && other.match.title == hit.match.title &&
                    LatLong(p.lat,p.lon).sphericalDistance(LatLong(q.lat,q.lon)) < sameSiteRadius(hit.kind, hit.match.title)
            }) chosen += hit
            if (chosen.size == 40) break
        }
        chosen.map { it.match }
    }

    private fun lookup(db: SQLiteDatabase, query: String, area: SearchArea?, terms: List<String>,
                       center: Place, regions: Map<String,String>): List<Hit> {
        val regionFilter = regions.keys.joinToString(",") { "?" }
        val match = terms.joinToString(" AND ") { "instr(keywords,?)>0" }
        val lat = center.lat * 1000000
        val lon = center.lon * 1000000
        val scale = cos(Math.toRadians(center.lat))
        val term = terms.joinToString("")
        val station = if (term.endsWith("站")) 1 else 0
        val transit = "category IN ('轨道交通','公交站')"
        val areaFilter = if (area == null) "" else "AND lat BETWEEN ? AND ? AND lon BETWEEN ? AND ?"
        val sql = """SELECT name,category,address,region,lat,lon,
            CASE WHEN $station AND lower(name)=? AND category='轨道交通' THEN -3
            WHEN lower(name)=? AND ($station OR NOT $transit) THEN -2
            WHEN $station AND category='轨道交通' AND instr(keywords,?)>0 THEN -1
            WHEN lower(name)=? AND ($station OR NOT $transit) THEN 0
            WHEN lower(name)=? AND ?<>? THEN 1
            WHEN substr(lower(name),-length(?))=? AND NOT $transit THEN 2
            WHEN lower(name) IN (?,?) THEN 3 WHEN instr(lower(name),?)>0 THEN 4 ELSE 5 END AS priority
            FROM feature WHERE region IN ($regionFilter) AND $match $areaFilter ORDER BY priority,
            (lat - ?)*(lat - ?)+(lon - ?)*(lon - ?)*? LIMIT 320"""
        val full = query.lowercase(Locale.ROOT)
        val args = listOf(full,full,full,term,full,full,term,term,term,full,term,term) + regions.keys + terms + area?.bounds.orEmpty() +
            listOf(lat, lat, lon, lon, scale*scale).map { it.toString() }
        val results = mutableListOf<Hit>()
        val positions = mutableMapOf<Pair<String,String>,MutableList<LatLong>>()
        db.rawQuery(sql, args.toTypedArray()).use { rows ->
            while (rows.moveToNext() && results.size < 40) {
                val title = rows.getString(0)
                val kind = rows.getString(1)
                val pos = LatLong(rows.getInt(4) / 1000000.0, rows.getInt(5) / 1000000.0)
                val others = positions.getOrPut(title to kind) { mutableListOf() }
                if (others.any { it.sphericalDistance(pos) < sameSiteRadius(kind, title) }) continue
                others += pos
                val meters = pos.sphericalDistance(LatLong(center.lat, center.lon))
                val distance = if (meters < 1000) "${meters.roundToInt()} 米" else String.format(Locale.CHINA,"%.1f 公里",meters/1000)
                val detail = listOfNotNull(regions[rows.getString(3)], kind, rows.getString(2).takeIf { it.isNotBlank() && it != title }, "距地图中心$distance").joinToString(" · ")
                val display = if (kind == "轨道交通" && !title.endsWith("站")) "$title（车站）" else title
                results += Hit(MapMatch(display, detail, Place(pos.latitude,pos.longitude), if (kind == "道路") 17 else 18), kind, rows.getInt(6), meters)
            }
        }
        return results
    }
}
