package com.localdiary.android

import android.app.Instrumentation
import android.content.Intent
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import androidx.activity.compose.setContent
import androidx.compose.runtime.*
import org.mapsforge.map.android.view.MapView
import org.mapsforge.map.layer.overlay.Marker

internal fun Instrumentation.verifyMapClusters(online: Boolean) {
    val campus = DiaryPin(Place(22.60, 114.0), 3, MapKind.Diary)
    val sites = listOf(campus, DiaryPin(Place(22.602, 114.001), 1, MapKind.Thought),
        DiaryPin(Place(22.54, 114.27), 2, MapKind.Food), DiaryPin(Place(39.9, 116.4), 1, MapKind.Diary))
    fun counts(clusters: List<PinCluster>) = clusters.map { it.pin.count }.sorted()
    val world = clusterPins(sites, 0.002)
    check(counts(world) == listOf(1, 6))
    check(world.single { it.pin.count == 6 }.pin.kind == null)
    check(clusterPins(sites.reversed(), 0.002) == world)
    check(counts(clusterPins(sites.filter { it.kind == MapKind.Diary }, 0.002)) == listOf(1, 3))
    check(clusterPins(listOf(campus.copy(point = Place(0.0,179.99)), campus.copy(point = Place(0.0,-179.99))), 0.001).single().pin.count == 6)

    val activity = startActivitySync(Intent(targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
    val app = activity.application as DiaryApplication
    val observed = java.util.concurrent.atomic.AtomicReference<List<Int>>()
    fun findMap(view: View): View? {
        if (view is MapView || view is com.amap.api.maps.TextureMapView) return view
        if (view is ViewGroup) for (i in 0 until view.childCount) findMap(view.getChildAt(i))?.let { return it }
        return null
    }
    try {
        if (online) app.getSharedPreferences("basemap",0).edit()
            .putBoolean("amap-consent",true).putString("provider","amap").apply()
        runOnMainSync { activity.setContent {
            var radius by remember { mutableDoubleStateOf(0.0) }
            val files by app.maps.installed.collectAsState()
            val clusters = remember(radius) { clusterPins(sites, radius) }
            SideEffect { observed.set(counts(clusters)) }
            if (online) DiaryBasemap(files, Camera(campus.point,5), clusters.map { it.pin }, null,
                onPinRadius = { radius = it }, onCamera = { _, _ -> })
            else LocalBasemap(files, Camera(campus.point, 5), clusters.map { it.pin }, null, onPinRadius = { radius = it })
        } }
        fun verify(zoom: Int, expected: List<Int>) {
            var zoomSet = false
            val until = SystemClock.uptimeMillis() + 20000
            while (SystemClock.uptimeMillis() < until) {
                var pass = false
                runOnMainSync {
                    val view = findMap(activity.window.decorView) ?: return@runOnMainSync
                    if (online && view is com.amap.api.maps.TextureMapView) {
                        if (!zoomSet) { view.map.moveCamera(com.amap.api.maps.CameraUpdateFactory.zoomTo(zoom.toFloat())); zoomSet = true }
                        pass = observed.get() == expected && view.map.mapScreenMarkers.any { it.`object` == campus.point }
                    } else if (!online && view is MapView) {
                        if (!zoomSet) { view.setZoomLevel(zoom.toByte()); zoomSet = true }
                        pass = observed.get() == expected && view.layerManager.layers.count { it is Marker } == expected.size
                    }
                }
                if (pass) return
                SystemClock.sleep(100)
            }
            error("zoom " + zoom + " expected " + expected + " saw " + observed.get())
        }
        verify(5, listOf(1,6))
        verify(12, listOf(1,2,4))
        verify(18, listOf(1,1,2,3))
        verify(5, listOf(1,6))
    } finally { runOnMainSync { activity.finish() } }
}
