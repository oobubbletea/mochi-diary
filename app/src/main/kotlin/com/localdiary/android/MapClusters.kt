package com.localdiary.android

import kotlin.math.*

// Radius as a fraction of the projected world width; snap to quarter-zoom steps during pinch.
internal fun stablePinRadius(radius: Double): Double =
    if (radius.isFinite() && radius > 0) 2.0.pow(round(log2(radius) * 4) / 4) else 0.0

internal data class PinCluster(val pin: DiaryPin, val sites: List<DiaryPin>)

internal fun clusterPins(sites: List<DiaryPin>, radius: Double): List<PinCluster> {
    if (radius <= 0 || sites.size < 2) return sites.map { PinCluster(it, listOf(it)) }
    data class Bucket(val x: Double, val y: Double, val members: MutableList<DiaryPin>)
    val cells = floor(1 / radius).toInt().coerceAtLeast(1)
    val index = HashMap<Pair<Int, Int>, MutableList<Bucket>>()
    val buckets = mutableListOf<Bucket>()
    // Use an actual site as the anchor. Stable ordering avoids jumps when the map pans.
    for (site in sites.sortedWith(compareByDescending<DiaryPin> { it.count }.thenBy { it.point.lat }.thenBy { it.point.lon })) {
        val x = ((site.point.lon + 180.0) / 360.0) % 1.0
        val lat = Math.toRadians(site.point.lat.coerceIn(-85.05112878, 85.05112878))
        val y = (1 - asinh(tan(lat)) / PI) / 2
        val col = (x * cells).toInt()
        val row = floor(y * cells).toInt()
        var nearest: Bucket? = null
        var limit = radius * radius
        for (i in col-1..col+1) for (j in row-1..row+1) {
            val candidates = index[Math.floorMod(i, cells) to j] ?: continue
            for (bucket in candidates) {
                val raw = abs(x - bucket.x)
                val dx = min(raw, 1 - raw)
                val dy = y - bucket.y
                val distance = dx*dx + dy*dy
                if (distance <= limit) { nearest = bucket; limit = distance }
            }
        }
        if (nearest != null) nearest.members.add(site)
        else {
            val bucket = Bucket(x, y, mutableListOf(site))
            index.getOrPut(col to row) { mutableListOf() }.add(bucket)
            buckets.add(bucket)
        }
    }
    return buckets.map { bucket ->
        val members = bucket.members
        val first = members.first()
        val kind = first.kind.takeIf { value -> members.all { it.kind == value } }
        PinCluster(first.copy(count = members.sumOf { it.count }, kind = kind), members)
    }
}
