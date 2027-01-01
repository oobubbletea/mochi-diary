package com.localdiary.android

import org.mapsforge.core.model.LatLong
import java.util.TreeMap

// Group records once, before applying the date/kind filters or clustering screen pixels.
// A pin always points to a real fix. Never write an inferred location back to a record.
internal class MapSites(records: List<MapRecord>) {
    private val anchors = HashMap<String, Place>()

    fun pinFor(row: MapRecord): Place = anchors[row.key] ?: row.point
    fun groups(rows: List<MapRecord>) = rows.groupBy { pinFor(it).let { p -> p.lat to p.lon } }

    init {
        val index = SiteIndex()
        val manual = records.filter { it.placeGroup != null }.groupBy { it.placeGroup }
        for (members in manual.values) {
            val pin = members.minBy { it.key }.point
            for (row in members) anchors[row.key] = pin
            // A singleton is an explicit split. It must not absorb the next GPS fix.
            if (members.size > 1) index.add(pin, siteName(pin.name))
        }
        val automatic = records.asSequence().filter { it.placeGroup == null }
            .map { it to siteName(it.point.name) }
            .sortedWith(compareBy<Pair<MapRecord,String>> { it.second.isEmpty() }
                .thenBy { it.first.createdAt }.thenBy { it.first.key })
        for ((row,name) in automatic) {
            // Only anchors are indexed. A trail of small GPS errors can't join distant places.
            anchors[row.key] = index.nearest(row.point,name) ?: row.point.also { index.add(it,name) }
        }
    }
}

private val areaLabel = Regex(".*(省|市|区|县|街道|镇|乡)$")
private val venueLabel = Regex(".*(小区|社区|园区|景区|校区|街区|度假区|超市|夜市|集市)$")
private val genericLabels = setOf("当前位置","我的位置","未知地点","未命名地点")
private val largeSite = Regex(".*(大学|学院|学校|校区|公园|景区|风景区|度假区|机场)$")
private val shoppingSite = Regex(".*(商场|购物中心|广场|万象城|商厦|商城|mall)$")
private val roadLabel = Regex(".*(大道|公路|路|街|巷)$")
private fun String.isAreaLabel() = areaLabel.matches(this) && !venueLabel.matches(this)

private fun siteName(label: String): String {
    val name = nameKey(label).filterNot { it.isWhitespace() }.removeSuffix("附近")
    val detail = if (name.substringBefore('·').isAreaLabel()) name.substringAfter('·') else name
    return if (detail in genericLabels || detail.isAreaLabel()) "" else detail
}

private class SiteIndex {
    private val byName = HashMap<String, MutableList<Place>>()
    private val byLatitude = TreeMap<Double, MutableList<Place>>()
    fun add(point: Place, name: String) {
        if (name.isNotEmpty()) byName.getOrPut(name) { mutableListOf() }.add(point)
        byLatitude.getOrPut(point.lat) { mutableListOf() }.add(point)
    }

    fun nearest(point: Place, name: String): Place? {
        val radius = when {
            name.isEmpty() || roadLabel.matches(name) -> 20.0
            largeSite.matches(name) -> 1800.0
            shoppingSite.matches(name) -> 600.0
            else -> 150.0
        }
        val candidates = if (name.isEmpty()) {
            // About 22 m of latitude on either side, then check the actual distance.
            byLatitude.subMap(point.lat-.0002,true,point.lat+.0002,true).values.asSequence().flatten()
        } else byName[name]?.asSequence() ?: return null
        val here = LatLong(point.lat,point.lon)
        var best: Place? = null
        var limit = radius
        for (candidate in candidates) {
            val distance = here.sphericalDistance(LatLong(candidate.lat,candidate.lon))
            if (distance <= limit) {
                limit = distance
                best = candidate
            }
        }
        return best
    }
}
