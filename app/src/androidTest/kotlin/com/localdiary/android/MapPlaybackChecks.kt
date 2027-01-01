package com.localdiary.android

import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.localdiary.android.data.DiaryEntry
import com.localdiary.android.data.Thought
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs
import org.mapsforge.core.model.LatLong
import org.mapsforge.map.android.view.MapView

private fun checkMapSites() {
    fun row(id:Int, metres:Double, label:String, group:String?=null) =
        MapRecord(id.toString(),MapKind.entries[id%3],Place(22.6+metres/111200,114.0,label),
            LocalDate.of(2026,12,10),id.toLong(),"","",emptyList(),group)
    fun count(vararg rows:MapRecord) = MapSites(rows.toList()).groups(rows.toList()).size
    val dorm = List(7) { row(it,it*.85,listOf("宿舍","南山区 · 宿舍附近","宿舍 ","","南山区","宿舍","宿舍")[it]) }
    val sites = MapSites(dorm.reversed())
    check(sites.groups(dorm).values.single()==dorm)
    check(sites.groups(dorm.filter { it.kind==MapKind.Food }).size==1)
    check(sites.pinFor(dorm.last())==dorm.first().point)
    check(count(row(0,0.0,""),row(1,6.0,""),row(2,70.0,""))==2)
    check(count(row(0,0.0,"南方科技大学"),row(1,850.0,"南山区 · 南方科技大学附近"))==1)
    check(count(row(0,0.0,"海湾公园"),row(1,680.0,"海湾公园"),row(2,55000.0,"海湾公园"))==2)
    check(count(row(0,0.0,"中心商场"),row(1,350.0,"中心商场"))==1)
    check(count(row(0,0.0,"春风小区"),row(1,90.0,"春风小区附近"))==1)
    check(count(row(0,0.0,"社区超市"),row(1,5.0,"花店"))==2)
    check(count(row(0,0.0,"南山区"),row(1,600.0,"南山区"))==2)
    check(count(row(0,0.0,"图书馆"),row(1,5.0,"咖啡馆"))==2)
    check(count(row(0,0.0,"咖啡馆"),row(1,120.0,"咖啡馆"),row(2,240.0,"咖啡馆"))==2)
    check(count(row(0,0.0,"东门","campus"),row(1,3000.0,"西门","campus"))==1)
    check(count(row(0,0.0,"宿舍","a"),row(1,5.0,"宿舍","b"))==2)
}

internal fun Instrumentation.verifyMapPlayback() {
    checkMapSites()
    val app = targetContext.applicationContext as DiaryApplication
    check(app.packageName.endsWith(".daycheck"))
    val firstDay = LocalDate.of(2026, 6, 1)
    val middleDay = firstDay.plusDays(8)
    val lastDay = middleDay.plusDays(21)
    val dates = listOf(firstDay, middleDay, lastDay)
    check(playbackStep(dates, null) == -1)
    check(playbackStep(emptyList(), middleDay.toEpochDay()) == -1)
    check(playbackStep(dates, middleDay.toEpochDay()) == 1)
    check(playbackStep(listOf(firstDay, lastDay), middleDay.toEpochDay()) == 0)
    check(playbackStep(listOf(lastDay), middleDay.toEpochDay()) == 0)
    // Mapsforge scales tiles by display density. A 100 m ruler at the
    // equator is roughly 21 physical pixels at zoom 15 for a 256 px tile.
    val scale = checkNotNull(offlineScale(0.0, 15.0, 256, 30f))
    check(scale.metres == 100 && scale.pixels in 20.8f..21.1f)
    val north = checkNotNull(offlineScale(60.0, 15.0, 256, 30f))
    check(north.metres == 50 && abs(north.pixels - scale.pixels) < .1f)
    for (level in 6..38) {
        val width = checkNotNull(offlineScale(22.5, level / 2.0, 512, 152f)).pixels
        check(width in 60f..152.1f)
    }
    val bay = Place(64.146, -21.942, "蓝湾码头")
    val far = footprintCamera(listOf(bay, LakeCenter), 320f, 380f, followDay = true)
    check(far.point == bay && far.zoom == 15)
    val nearby = footprintCamera(listOf(LakeCenter, Place(30.27, 120.17)), 320f, 380f, followDay = true)
    check(nearby.point.lat in 30.25..30.26 && nearby.zoom in 10..14)

    val zone = ZoneId.of("Asia/Shanghai")
    fun noon(day: LocalDate) = day.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
    fun entry(day: LocalDate, name: String, point: Place, title: String) =
        DiaryEntry("map-$day", day.toEpochDay(), noon(day), title, "散步",
            latitude = point.lat, longitude = point.lon, placeName = name)
    val lake = entry(firstDay, "湖边小径", LakeCenter, "荷花刚开")
    val port = entry(lastDay, "小城南岸", MacauCenter, "归来的船")
    val note = Thought("map-bay", noon(middleDay), zone.id, "海风吹来一封信",
        latitude = bay.lat, longitude = bay.lon, placeName = bay.name)
    var showingDorm by mutableStateOf(true)
    val dorm = List(7) { i -> entry(firstDay.plusDays(i.toLong()),
        if(i%2==0) "宿舍" else "宿舍附近",Place(30.2659+i*.000008,120.119),"第 ${i+1} 天") }
    var entries by mutableStateOf(listOf(lake, port))
    var open by mutableStateOf<MapRecord?>(null)
    var target by mutableStateOf<String?>(null)
    val provider = app.getSharedPreferences("basemap", 0)
    val previous = provider.getString("provider", null)
    check(provider.edit().putString("provider", "offline").commit())
    val screen = try {
        startActivitySync(Intent(targetContext, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
    } catch (failure: Throwable) {
        provider.edit().putString("provider", previous).commit()
        throw failure
    }
    val owner = object : LifecycleOwner {
        override val lifecycle: LifecycleRegistry by lazy { LifecycleRegistry(this) }
    }
    fun root(view: View): RootForTest? {
        if (view is RootForTest) return view
        if (view is ViewGroup) for (i in 0 until view.childCount) root(view.getChildAt(i))?.let { return it }
        return null
    }
    fun map(view: View): MapView? {
        if (view is MapView) return view
        if (view is ViewGroup) for (i in 0 until view.childCount) map(view.getChildAt(i))?.let { return it }
        return null
    }
    fun await(label: String, test: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + 8000L
        do {
            var pass = false
            var failure: Throwable? = null
            runOnMainSync { failure = runCatching { pass = test() }.exceptionOrNull() }
            failure?.let { throw it }
            if (pass) return
            SystemClock.sleep(30)
        } while (SystemClock.uptimeMillis() < deadline)
        error("Map playback: $label")
    }
    fun find(label: String, clickable: Boolean = false): SemanticsNode? =
        root(screen.window.decorView)?.semanticsOwner?.getAllSemanticsNodes(true)?.firstOrNull {
            (!clickable || it.config.getOrNull(SemanticsActions.OnClick) != null) &&
                (label in it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() ||
                    it.config.getOrNull(SemanticsProperties.Text)?.any { text -> text.text == label } == true)
        }
    fun visible(label: String) = await(label) { find(label) != null }
    fun tap(label: String) = await("tap $label") {
        find(label, true)?.config?.getOrNull(SemanticsActions.OnClick)?.action?.invoke() == true
    }
    fun camera(point: Place) = await("camera at ${point.name}") {
        val center = map(screen.window.decorView)?.model?.mapViewPosition?.mapPosition?.latLong
        center != null && abs(center.latitude - point.lat) < .0001 && abs(center.longitude - point.lon) < .0001
    }
    fun capture(label: String, expected:String=note.text) {
        waitForIdleSync()
        SystemClock.sleep(350)
        visible(expected)
        val bitmap = checkNotNull(uiAutomation.takeScreenshot())
        try {
            File(targetContext.cacheDir, "map-playback-$label.png").outputStream().use {
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
        } finally { bitmap.recycle() }
    }
    try {
        runOnMainSync {
            owner.lifecycle.currentState = Lifecycle.State.RESUMED
            screen.setContent {
                WarmTheme {
                    val state = rememberSaveableStateHolder()
                    val reading = open
                    CompositionLocalProvider(LocalLifecycleOwner provides owner) {
                        Column(Modifier.fillMaxSize().background(Paper).systemBarsPadding()) {
                            if (showingDorm) {
                                DiaryMapScreen(app.maps,dorm,emptyList(),emptyList(),app.photos,target,{},{},{})
                            } else if (reading == null) state.SaveableStateProvider("map") {
                                DiaryMapScreen(app.maps, entries, listOf(note), emptyList(), app.photos, target, {}, {}) {
                                    open = it
                                }
                            } else Text("原文 · " + reading.title)
                        }
                    }
                }
            }
        }
        visible("1 个地点 · 7 条记录")
        capture("dorm","1 个地点 · 7 条记录")
        runOnMainSync { target="record:${dorm.last().mapRecord()!!.key}" }
        visible("7 个记录日 · 7 条记录")
        visible(dorm.last().title)
        runOnMainSync { target=null; showingDorm=false }
        visible("3 个地点 · 3 条记录")
        tap("地图时光机")
        visible("累计 1 条记录")
        camera(LakeCenter)
        tap("下一个记录日")
        visible(note.text)
        camera(bay)
        if (app.maps.installed.value.values.none { it.bounds.contains(bay.lat, bay.lon) }) visible("未覆盖 · 下载地图")
        capture("day")
        tap("在地图上查看蓝湾码头")
        visible("返回当天足迹")
        visible("1 个记录日 · 1 条记录")
        capture("pin")
        tap("返回当天足迹")
        visible("累计 2 条记录")
        camera(bay)

        // Simulate a user pan, opening the original and adding an earlier
        // journal day before returning through the same state holder.
        val shifted = Place(bay.lat + .002, bay.lon + .004)
        runOnMainSync { map(screen.window.decorView)!!.setCenter(LatLong(shifted.lat, shifted.lon)) }
        camera(shifted)
        waitForIdleSync()
        SystemClock.sleep(150)
        tap(note.text)
        visible("原文 · " + note.text)
        check(open?.key == note.mapRecord()?.key)
        runOnMainSync {
            entries = entries + entry(firstDay.minusDays(1), "木桥", LakeCenter, "更早的日记")
            open = null
        }
        visible(middleDay.format(fullDateFormat))
        visible("累计 3 条记录")
        camera(shifted)
        tap("播放足迹")
        visible("暂停回放")
        tap("吃喝")
        visible("还没有带地点的吃喝")
        visible("退出时光机")
        tap("碎碎念")
        visible("累计 1 条记录")
        visible(note.text)
        camera(bay)
        capture("filter")
        tap("日记")
        visible(firstDay.format(fullDateFormat))
        camera(LakeCenter)
        tap("全部")
        visible(middleDay.format(fullDateFormat))
        camera(bay)

        tap("播放足迹")
        visible("暂停回放")
        runOnMainSync { owner.lifecycle.currentState = Lifecycle.State.STARTED }
        visible("播放足迹")
        runOnMainSync { owner.lifecycle.currentState = Lifecycle.State.RESUMED }
        SystemClock.sleep(1350)
        visible(middleDay.format(fullDateFormat))
        tap("播放足迹")
        visible("暂停回放")
        tap(note.text)
        visible("原文 · " + note.text)
        runOnMainSync { open = null }
        visible("播放足迹")
        visible(middleDay.format(fullDateFormat))
        tap("播放足迹")
        visible(lastDay.format(fullDateFormat))
        camera(MacauCenter)
        visible("累计 4 条记录")
        tap("上一个记录日")
        visible(middleDay.format(fullDateFormat))
        camera(bay)
        tap("退出时光机")
        visible("搜索地点或记录")

        // The original's map target may be available before the list of records.
        val pier = Place(22.54, 114.27, "东岸")
        val late = entry(lastDay.plusDays(1), pier.name, pier, "新开的渡口")
        runOnMainSync { target = "record:" + checkNotNull(late.mapRecord()).key }
        await("record target before data") { find("地图") == null && find("搜索地点或记录") != null }
        runOnMainSync { entries = entries + late }
        visible(late.title)
        camera(pier)
    } finally {
        try {
            runOnMainSync {
                owner.lifecycle.currentState = Lifecycle.State.DESTROYED
                screen.finish()
            }
        } finally {
            check(provider.edit().putString("provider", previous).commit())
        }
    }
}
