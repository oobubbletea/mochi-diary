package com.localdiary.android

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.amap.api.maps.*
import com.amap.api.maps.model.*
import kotlin.math.roundToInt

@Composable
private fun connected(): Boolean {
    val ctx = LocalContext.current
    val manager = remember(ctx) { ctx.getSystemService(ConnectivityManager::class.java) }
    fun available() = manager.getNetworkCapabilities(manager.activeNetwork)?.run {
        hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) && !hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL)
    } == true
    var online by remember(manager) { mutableStateOf(available()) }
    DisposableEffect(manager) {
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) { online = available() }
            override fun onLost(network: Network) { online = available() }
        }
        manager.registerDefaultNetworkCallback(callback, Handler(Looper.getMainLooper()))
        online = available()
        onDispose { manager.unregisterNetworkCallback(callback) }
    }
    return online
}

@Composable
internal fun DiaryBasemap(files: Map<String, LocalMap>, camera: Camera, pins: List<DiaryPin>, onPick: ((Place) -> Unit)?,
                          openDownloads: (() -> Unit)? = null, onPin: (Place) -> Unit = {}, onPinRadius: ((Double) -> Unit)? = null, onCamera: (Place, Int) -> Unit) {
    val ctx = LocalContext.current
    val prefs = remember(ctx) { ctx.getSharedPreferences("basemap", Context.MODE_PRIVATE) }
    var choice by remember { mutableStateOf(prefs.getString("provider", null)) }
    val keys = (ctx.applicationContext as DiaryApplication).amapKeys
    val androidKey = keys.android
    var config by rememberSaveable { mutableStateOf(false) }
    var switchAfterSave by rememberSaveable { mutableStateOf(false) }
    var offer by rememberSaveable { mutableStateOf(choice == null) }
    val online = connected()
    var failed by remember(online, choice, androidKey) { mutableStateOf(false) }
    val useAmap = androidKey.isNotEmpty() && online && choice == "amap" &&
        prefs.getBoolean("amap-consent", false) && !failed
    fun choose(provider: String) {
        prefs.edit().putString("provider", provider).apply()
        choice = provider
        failed = false
        offer = false
    }
    fun requestAmap() {
        if (keys.android.isEmpty()) {
            switchAfterSave = true
            config = true
        }
        else if (prefs.getBoolean("amap-consent", false)) choose("amap")
        else offer = true
    }
    if (config) AmapSettings({ config = false }) {
        config = false
        if (switchAfterSave && keys.android.isNotEmpty()) requestAmap()
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        if (useAmap) key(androidKey) {
            OnlineMap(androidKey, camera, pins, onPick, onPin, onCamera, onPinRadius, onFailure = { failed = true })
        }
        else LocalBasemap(files, camera, pins, onPick, onPin, onCamera, onPinRadius,
            reserveActions = onPick == null && openDownloads != null)
        val covered = files.values.any { it.bounds.contains(camera.point.lat, camera.point.lon) }
        if (!useAmap && !covered && openDownloads != null) {
            val compact = maxHeight < 210.dp || with(LocalDensity.current) {
                maxWidth < 104.dp + 14.sp.toDp() * 8 + 12.sp.toDp() * 4
            }
            Surface(Modifier.align(Alignment.TopStart).padding(6.dp), shape = RoundedCornerShape(12.dp), color = CardPaper) {
                if (compact) IconButton(openDownloads) {
                    JournalIcon(JournalIcons.Download, "未覆盖 · 下载地图", Modifier.size(20.dp))
                } else TextButton(openDownloads) { Text("未覆盖 · 下载地图") }
            }
        }
        key(online) {
            var menu by remember { mutableStateOf(false) }
            Box(Modifier.align(Alignment.TopEnd).padding(6.dp)) {
                Surface(onClick = { menu = true }, shape = RoundedCornerShape(12.dp), color = CardPaper, contentColor = Ink) {
                    Row(
                        Modifier.heightIn(min = 38.dp).padding(horizontal = 11.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(if (useAmap) "高德地图" else "离线地图", style = MaterialTheme.typography.labelMedium)
                        MenuChevron()
                    }
                }
                JournalActionMenu(menu, { menu = false }) {
                    JournalMenuOption(if (failed) "重试高德地图" else "高德地图", selected = useAmap, icon=JournalIcons.Pin, onClick = {
                        menu = false
                        if (online) requestAmap()
                        else android.widget.Toast.makeText(ctx, "连接网络后可使用高德地图", android.widget.Toast.LENGTH_SHORT).show()
                    })
                    JournalMenuOption("离线地图", selected = !useAmap, icon=JournalIcons.OfflineMap, onClick = { menu = false; choose("offline") })
                    JournalMenuOption("高德设置", icon = JournalIcons.Settings) {
                        menu = false
                        switchAfterSave = false
                        config = true
                    }
                }
            }
        }
    }
    if (androidKey.isNotEmpty() && online && offer && !config) {
        val uri = LocalUriHandler.current
        JournalPrompt(onDismissRequest = { choose("offline") }, title = { Text("使用高德地图？") }, text = {
            Column {
                Text("显示附近街道和店铺时，高德地图 SDK 会接收地图请求、IP、设备信息和相关经纬度。断网时使用本机地图包。")
                TextButton({ uri.openUri("https://lbs.amap.com/pages/privacy/") }) { Text("高德地图隐私政策") }
            }
        }, confirmButton = { TextButton({
            prefs.edit().putBoolean("amap-consent", true).apply()
            choose("amap")
        }) { Text("使用高德地图") } }, dismissButton = { TextButton({ choose("offline") }) { Text("用离线地图") } })
    }
}

internal class AmapCoordinates(ctx: Context) {
    private val converter = CoordinateConverter(ctx).from(CoordinateConverter.CoordType.GPS)
    fun project(p: Place): LatLng {
        val gps = LatLng(p.lat, p.lon)
        return converter.coord(gps).convert() ?: gps
    }
    fun unproject(target: LatLng): Place {
        var point = Place(target.latitude, target.longitude)
        repeat(4) {
            val projected = project(point)
            val dy = target.latitude - projected.latitude
            val dx = target.longitude - projected.longitude
            if (kotlin.math.abs(dx) + kotlin.math.abs(dy) < 0.000001) return point
            point = Place(point.lat + dy, point.lon + dx)
        }
        return point
    }
}

@Composable
private fun OnlineMap(androidKey: String, camera: Camera, pins: List<DiaryPin>, onPick: ((Place) -> Unit)?, onPin: (Place) -> Unit,
                      onCamera: (Place, Int) -> Unit, onPinRadius: ((Double) -> Unit)?, onFailure: () -> Unit) {
    val ctx = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val pick by rememberUpdatedState(onPick)
    val select by rememberUpdatedState(onPin)
    val moved by rememberUpdatedState(onCamera)
    val scale by rememberUpdatedState(onPinRadius)
    val view = remember(ctx) {
        try {
            MapsInitializer.updatePrivacyShow(ctx, true, true)
            MapsInitializer.updatePrivacyAgree(ctx, true)
            MapsInitializer.setApiKey(androidKey)
            MapsInitializer.setProtocol(MapsInitializer.HTTPS)
            TextureMapView(ctx).apply { onCreate(null) }
        } catch (_: Exception) { null } catch (_: LinkageError) { null }
    }
    if (view == null) { LaunchedEffect(Unit) { onFailure() }; return }
    val map = remember(view) { view.map }
    if (map == null) {
        DisposableEffect(view) { onDispose { view.onDestroy() } }
        LaunchedEffect(view) { onFailure() }
        return
    }
    val coordinates = remember(view) { AmapCoordinates(ctx) }
    var loaded by remember(view) { mutableStateOf(false) }
    LaunchedEffect(view, loaded) {
        if (!loaded) {
            kotlinx.coroutines.delay(30_000)
            if (!loaded) onFailure()
        }
    }
    DisposableEffect(view, owner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> view.onResume()
                Lifecycle.Event.ON_PAUSE -> view.onPause()
                else -> Unit
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose {
            owner.lifecycle.removeObserver(observer)
            if (owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) view.onPause()
            view.onDestroy()
        }
    }
    val density by rememberUpdatedState(LocalDensity.current.density)
    DisposableEffect(map) {
        fun notifyScale(position: CameraPosition) {
            val callback = scale ?: return
            val circumference = 40075016.686 * kotlin.math.cos(Math.toRadians(position.target.latitude))
            callback(stablePinRadius(44.0 * density * map.scalePerPixel / circumference))
        }
        map.setOnMapLoadedListener { loaded = true; notifyScale(map.cameraPosition) }
        map.uiSettings.isZoomControlsEnabled = false
        map.uiSettings.isRotateGesturesEnabled = false
        map.uiSettings.isTiltGesturesEnabled = false
        map.setMinZoomLevel(3f)
        map.setMaxZoomLevel(19f)
        map.setOnMapClickListener { pick?.invoke(coordinates.unproject(it)) }
        map.setOnMarkerClickListener {
            (it.`object` as? Place)?.let { point -> (pick ?: select)(point) }
            true
        }
        map.setOnCameraChangeListener(object : AMap.OnCameraChangeListener {
            override fun onCameraChange(position: CameraPosition) { notifyScale(position) }
            override fun onCameraChangeFinish(position: CameraPosition) {
                notifyScale(position)
                moved(coordinates.unproject(position.target), position.zoom.roundToInt().coerceIn(3, 19))
            }
        })
        onDispose {
            map.setOnMapLoadedListener(null)
            map.setOnCameraChangeListener(null)
            map.setOnMapClickListener(null)
            map.setOnMarkerClickListener(null)
        }
    }
    DisposableEffect(map, pins) {
        val markers = pins.mapNotNull { pin ->
            map.addMarker(MarkerOptions().position(coordinates.project(pin.point)).anchor(.5f, if(pin.isCurrent) .5f else 1f)
                .icon(BitmapDescriptorFactory.fromBitmap(pin.bitmap(ctx))))?.also { if(!pin.isCurrent) it.`object` = pin.point }
        }
        onDispose { markers.forEach { it.remove() } }
    }
    LaunchedEffect(map, camera.move) {
        map.moveCamera(CameraUpdateFactory.newLatLngZoom(coordinates.project(camera.point), camera.zoom.toFloat()))
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        AndroidView({ view }, Modifier.fillMaxSize())
        if (!loaded) Surface(shape = RoundedCornerShape(16.dp), color = CardPaper) {
            Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text("正在加载地图", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

