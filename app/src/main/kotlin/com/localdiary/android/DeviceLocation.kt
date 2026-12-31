package com.localdiary.android

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.CancellationSignal
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withTimeoutOrNull

private const val permissionHint = "请在应用权限中允许访问位置，再点一次定位"
private const val signalHint = "还没收到定位信号，可在窗边重试，或直接点地图选点"

internal data class LocationFix(val point: Place? = null, val hint: String = "")

internal fun hasLocationPermission(context: Context, permission: String): Boolean =
    ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

private fun Location.uncertainty() = if (hasAccuracy()) accuracy else Float.MAX_VALUE

internal fun recentDevicePlace(ctx: Context): Location? {
    val manager = ctx.getSystemService(LocationManager::class.java)
    if (!LocationManagerCompat.isLocationEnabled(manager)) return null
    val now = SystemClock.elapsedRealtimeNanos()
    return manager.getProviders(true).mapNotNull { provider ->
        try {
            manager.getLastKnownLocation(provider)?.takeIf { now - it.elapsedRealtimeNanos in 0L..60_000_000_000L }
        } catch (_: SecurityException) { null } catch (_: IllegalArgumentException) { null }
    }.minWithOrNull(compareBy<Location> { it.uncertainty() }.thenByDescending { it.elapsedRealtimeNanos })
}

internal suspend fun currentDevicePlace(ctx: Context): LocationFix {
    val manager = ctx.getSystemService(LocationManager::class.java)
    val fine = hasLocationPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION)
    if (!fine && !hasLocationPermission(ctx, Manifest.permission.ACCESS_COARSE_LOCATION)) return LocationFix(hint = permissionHint)
    if (!LocationManagerCompat.isLocationEnabled(manager)) return LocationFix(hint = "手机的定位服务已关闭，开启后可重试")

    val enabled = manager.getProviders(true)
    val providers = listOfNotNull("fused", LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER.takeIf { fine })
        .filter { it in enabled }
    val responses = Channel<Location?>(Channel.UNLIMITED)
    val tokens = mutableListOf<CancellationSignal>()
    var best: Location? = null
    try {
        val executor = ContextCompat.getMainExecutor(ctx)
        for (provider in providers) {
            val token = CancellationSignal()
            try {
                LocationManagerCompat.getCurrentLocation(manager, provider, token, executor) { responses.trySend(it) }
                tokens.add(token)
            } catch (_: SecurityException) { token.cancel() } catch (_: IllegalArgumentException) { token.cancel() }
        }
        var remaining = tokens.size
        var deadline = SystemClock.elapsedRealtime() + 30_000L
        while (remaining > 0) {
            // A provider can return null while another is still acquiring a fix.
            val response = withTimeoutOrNull(deadline - SystemClock.elapsedRealtime()) { responses.receiveCatching() } ?: break
            remaining--
            val fix = response.getOrNull() ?: continue
            if (best == null || fix.uncertainty() < best.uncertainty()) best = fix
            if (!fine || fix.uncertainty() <= 65f) break
            deadline = minOf(deadline, SystemClock.elapsedRealtime() + 3_000L)
        }
    } finally {
        tokens.forEach { it.cancel() }
        responses.close()
    }
    val fix = best ?: recentDevicePlace(ctx)
    return when {
        fix != null -> LocationFix(Place(fix.latitude, fix.longitude))
        providers.isEmpty() -> LocationFix(hint = "手机当前没有可用的定位来源，可检查系统定位设置或点地图选点")
        else -> LocationFix(hint = signalHint)
    }
}
