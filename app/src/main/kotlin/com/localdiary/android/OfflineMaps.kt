package com.localdiary.android

import android.content.Context
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.mapsforge.map.reader.MapFile
import java.io.File
import java.net.HttpURLConnection
import java.net.URL


internal data class Place(val lat: Double, val lon: Double, val name: String = "")
internal data class MapPackage(val path: String, val name: String, val size: String) {
    val special get() = name in listOf("香港", "澳门", "台湾")
    val displayName get() = if (special) "中国$name" else name
    val bundled get() = path == Starter || path == WestLake
    val mainland get() = path.startsWith("asia/china/") && !special
}
internal data class LocalMap(val file: File, val center: Place, val bounds: org.mapsforge.core.model.BoundingBox)
internal const val WestLake = "local/west-lake.map"
internal val LakeCenter = Place(30.2479, 120.1452)
internal const val Starter = "asia/china/macau.map"
internal val MacauCenter = Place(22.1931, 113.5407)

internal class OfflineMaps(private val context: Context) {
    private val folder = File(context.filesDir, "maps").apply { mkdirs() }
    private val preferences = context.getSharedPreferences("maps", Context.MODE_PRIVATE)
    var autoLocate: Boolean
        get() = preferences.getBoolean("auto", false)
        set(value) { preferences.edit().putBoolean("auto", value).apply() }
    val catalog = context.assets.open("map-catalog.tsv").bufferedReader().useLines { lines ->
        lines.map { it.split('\t') }.map { MapPackage(it[0], it[1], it[2]) }.toList()
    } + listOf(MapPackage(WestLake, "杭州 · 西湖", "7.0M"))
    val installed = MutableStateFlow<Map<String, LocalMap>>(emptyMap())
    private val downloads = Semaphore(2)
    val progress = MutableStateFlow<Map<String, Int>>(emptyMap())
    val failures = MutableStateFlow<Map<String, String>>(emptyMap())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val ready = scope.async(Dispatchers.IO) {
        for (path in listOf(Starter, WestLake)) {
            val file = target(path)
            if (!file.exists()) {
                val tmp = File(folder, file.name + ".tmp")
                context.assets.open(path.substringAfterLast('/')).use { src -> tmp.outputStream().use { src.copyTo(it) } }
                check(tmp.renameTo(file))
            }
        }
        installed.value = catalog.mapNotNull { pkg ->
            val file = target(pkg.path)
            if (file.isFile) runCatching { pkg.path to inspect(file) }.getOrNull() else null
        }.toMap()
    }
    val features = MapFeatureIndex(context)
    private val indexRequests = MutableStateFlow(0)
    fun retryIndex() { indexRequests.update { it + 1 } }
    init {
        scope.launch {
            ready.await()
            val labels = catalog.associate { it.path to it.displayName }
            installed.combine(indexRequests) { files, _ -> files }.collectLatest { features.synchronize(it, labels) }
        }
    }
    private fun target(path: String) = File(folder, path.replace('/', '_'))
    private fun inspect(file: File): LocalMap {
        val map = MapFile(file)
        return try {
            check(map.mapFileInfo.fileSize == file.length())
            val center = map.boundingBox().centerPoint
            LocalMap(file, Place(center.latitude, center.longitude), map.boundingBox())
        } finally { map.close() }
    }
    fun download(pkg: MapPackage) {
        if (pkg.path in progress.value || pkg.path in installed.value) return
        progress.update { it + (pkg.path to 0) }
        failures.update { it - pkg.path }
        scope.launch {
            try {
                ready.await()
                val result = downloads.withPermit { withContext(Dispatchers.IO) { fetch(pkg) } }
                installed.update { it + (pkg.path to result) }
            } catch (e: Exception) {
                failures.update { it + (pkg.path to (if (e is java.io.IOException && folder.usableSpace < 16_000_000) "手机空间不足" else "下载失败，请联网重试")) }
            } finally { progress.update { it - pkg.path } }
        }
    }
    private fun fetch(pkg: MapPackage): LocalMap {
        val file = target(pkg.path)
        val tmp = File(folder, file.name + ".part")
        val connection = URL("https://download.mapsforge.org/maps/v5/" + pkg.path).openConnection() as HttpURLConnection
        connection.connectTimeout = 20000
        connection.readTimeout = 45000
        try {
            check(connection.responseCode == 200)
            val total = connection.contentLengthLong
            if (total > 0 && total > folder.usableSpace) throw java.io.IOException("空间不足")
            connection.inputStream.use { source -> tmp.outputStream().buffered().use { out ->
                val buffer = ByteArray(65536)
                var done = 0L
                var percent = 0
                while (true) {
                    val count = source.read(buffer)
                    if (count < 0) break
                    out.write(buffer, 0, count)
                    done += count
                    val next = if (total > 0) (done * 100 / total).toInt() else -1
                    if (next != percent) {
                        percent = next
                        progress.update { it + (pkg.path to next) }
                    }
                }
            } }
            val checked = inspect(tmp)
            check(tmp.renameTo(file))
            return checked.copy(file = file)
        } finally {
            connection.disconnect()
            tmp.delete()
        }
    }
    fun remove(pkg: MapPackage) {
        if (!pkg.bundled && target(pkg.path).delete()) installed.update { it - pkg.path }
    }
}
