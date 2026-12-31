package com.localdiary.android

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.health.connect.*
import android.health.connect.datatypes.*
import android.health.connect.datatypes.SleepSessionRecord.StageType
import android.os.Build
import android.os.Bundle
import android.os.OutcomeReceiver
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RequiresApi
import androidx.compose.material3.Text
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.suspendCancellableCoroutine
import java.time.LocalDate
import java.time.ZoneId
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.roundToInt

private val readPermissions = listOf("STEPS", "ACTIVE_CALORIES_BURNED", "SLEEP", "MENSTRUATION").map { "android.permission.health.READ_" + it }
private fun Context.granted(permission: String) = checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

@Composable
internal fun HealthAccessRow() {
    if (Build.VERSION.SDK_INT < 34) return
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var granted by remember { mutableIntStateOf(0) }
    fun refresh() { granted = readPermissions.count(context::granted) }
    LaunchedEffect(lifecycle) { lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { refresh() } }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { refresh() }
    val settings = Intent(HealthConnectManager.ACTION_MANAGE_HEALTH_PERMISSIONS).putExtra(Intent.EXTRA_PACKAGE_NAME, context.packageName)
    val prefs = remember { context.getSharedPreferences("health-access", Context.MODE_PRIVATE) }
    SettingRow("健康数据", if (granted == 0) "连接健康数据中心" else "已允许读取 ${granted} 项",symbol=JournalIcons.Heart) {
        if (prefs.getBoolean("requested", false) || granted > 0) {
            if(runCatching {context.startActivity(settings)}.isSuccess)return@SettingRow
            if(runCatching {context.startActivity(Intent("android.health.connect.action.HEALTH_HOME_SETTINGS"))}.isSuccess)return@SettingRow
        }
        prefs.edit().putBoolean("requested", true).apply()
        launcher.launch(readPermissions.toTypedArray())
    }
}

class HealthDataNoticeActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { WarmTheme {
            Column(Modifier.fillMaxSize().background(Paper).safeDrawingPadding()) {
              SummaryPage("健康数据", onBack = ::finish) {
                PersonalPaper { Column(Modifier.padding(vertical=16.dp),verticalArrangement=Arrangement.spacedBy(16.dp)) {
                    Text("按你的授权读取步数、活动消耗热量、睡眠和经期。日期旁的粉色水滴只标记已有的经期记录。",style=MaterialTheme.typography.bodyLarge)
                    Text("数据只在手机上展示，不会上传或写入备份。可随时在系统健康数据中心调整授权。",color=SecondaryInk,style=MaterialTheme.typography.bodyMedium)
                } }
              }
            }
        } }
    }
}

@Composable
internal fun calendarHealth(day: LocalDate): DailyHealth? = key(day) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var result by remember { mutableStateOf<DailyHealth?>(null) }
    LaunchedEffect(day, lifecycle) {
        if (Build.VERSION.SDK_INT >= 34) lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            result = null
            result = readDay(context, day)
        }
    }
    result
}

@RequiresApi(34)
private suspend fun <T> receive(block: (OutcomeReceiver<T, HealthConnectException>) -> Unit): T =
    suspendCancellableCoroutine { continuation -> block(object : OutcomeReceiver<T, HealthConnectException> {
        override fun onResult(result: T) { if (continuation.isActive) continuation.resume(result) }
        override fun onError(error: HealthConnectException) { if (continuation.isActive) continuation.resumeWithException(error) }
    }) }

@RequiresApi(34)
private suspend fun readDay(context: Context, day: LocalDate): DailyHealth? {
    if (readPermissions.none(context::granted)) return null
    val manager = context.getSystemService(HealthConnectManager::class.java) ?: return null
    val zone = ZoneId.systemDefault()
    val start = day.atStartOfDay(zone)
    val end = day.plusDays(1).atStartOfDay(zone)
    fun range(from: java.time.Instant) = TimeInstantRangeFilter.Builder().setStartTime(from).setEndTime(end.toInstant()).build()
    suspend fun <T> metric(index: Int, read: suspend () -> T?): T? {
        if (!context.granted(readPermissions[index])) return null
        return try { read() } catch (_: HealthConnectException) { null } catch (_: SecurityException) { null }
    }
    suspend fun <T> total(type: AggregationType<T>): T? {
        val request = AggregateRecordsRequest.Builder<T>(range(start.toInstant())).addAggregationType(type).build()
        val response = receive<AggregateRecordsResponse<T>> { manager.aggregate(request, context.mainExecutor, it) }
        return response.get(type)
    }
    val steps = metric(0) { total(StepsRecord.STEPS_COUNT_TOTAL)?.toInt() }
    val energy = metric(1) { total(ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL)?.let { (it.inCalories / 1000).roundToInt() } }
    val sleep = metric(2) {
        val periods = readPeriods(context,manager,range(start.minusDays(1).toInstant()),zone)
        sleepMinutesForWakeDay(day, periods)
    }
    val period = metric(3) {
        // A session may start days before the date being viewed. Never infer a future period.
        val query = ReadRecordsRequestUsingFilters.Builder(MenstruationPeriodRecord::class.java)
            .setTimeRangeFilter(range(start.minusDays(28).toInstant())).build()
        receive<ReadRecordsResponse<MenstruationPeriodRecord>> {
            manager.readRecords(query,context.mainExecutor,it)
        }.records.any { periodOverlaps(it.startTime,it.endTime,start.toInstant(),end.toInstant()) }
    }
    val flow = if(period==true) null else metric(3) {
        val query = ReadRecordsRequestUsingFilters.Builder(MenstruationFlowRecord::class.java)
            .setTimeRangeFilter(range(start.toInstant())).build()
        receive<ReadRecordsResponse<MenstruationFlowRecord>> {
            manager.readRecords(query,context.mainExecutor,it)
        }.records.any { it.flow != MenstruationFlowRecord.MenstruationFlowType.FLOW_UNKNOWN }
    }
    return DailyHealth(steps, energy, sleep,period==true || flow==true)
}

@RequiresApi(34)
private suspend fun readPeriods(context:Context,manager:HealthConnectManager,range:TimeInstantRangeFilter,zone:ZoneId):List<SleepPeriod> {
    val periods = mutableListOf<SleepPeriod>()
    var token = -1L
    do {
        val builder = ReadRecordsRequestUsingFilters.Builder(SleepSessionRecord::class.java)
            .setTimeRangeFilter(range)
        if (token != -1L) builder.setPageToken(token)
        val page = receive<ReadRecordsResponse<SleepSessionRecord>> { manager.readRecords(builder.build(), context.mainExecutor, it) }
        periods += page.records.map { record ->
            SleepPeriod(record.startTime, record.endTime.atZone(record.endZoneOffset ?: zone),
                record.stages.map { stage ->
                    val state = when (stage.type) {
                        StageType.STAGE_TYPE_SLEEPING, StageType.STAGE_TYPE_SLEEPING_LIGHT,
                        StageType.STAGE_TYPE_SLEEPING_DEEP, StageType.STAGE_TYPE_SLEEPING_REM -> SleepState.Asleep
                        StageType.STAGE_TYPE_AWAKE, StageType.STAGE_TYPE_AWAKE_IN_BED,
                        StageType.STAGE_TYPE_AWAKE_OUT_OF_BED -> SleepState.Awake
                        else -> SleepState.Unknown
                    }
                    SleepStage(stage.startTime, stage.endTime, state)
                })
        }
        token = page.nextPageToken
    } while (token != -1L)
    return periods
}

@RequiresApi(34)
internal suspend fun readYearHealth(context:Context,year:Int):HealthYear {
    val manager=context.getSystemService(HealthConnectManager::class.java) ?: return HealthYear()
    val zone=ZoneId.systemDefault()
    val start=LocalDate.of(year,1,1)
    val end=minOf(start.plusYears(1),LocalDate.now(zone).plusDays(1))
    if(end<=start)return HealthYear()
    var failed=false
    suspend fun <T> read(index:Int,block:suspend (LocalDate)->T):T? {
        if(!context.granted(readPermissions[index]))return null
        val recent=LocalDate.now(zone).minusDays(28)
        val ranges=if(recent>start && recent<end)listOf(start,recent) else listOf(start)
        for(from in ranges) {
            try {return block(from)}catch(e:kotlinx.coroutines.CancellationException){throw e}
            catch(_:HealthConnectException){failed=true}
            catch(_:RuntimeException){failed=true}
        }
        return null
    }
    val steps=read(0) { from ->
        val range=LocalTimeRangeFilter.Builder().setStartTime(from.atStartOfDay()).setEndTime(end.atStartOfDay()).build()
        val type=StepsRecord.STEPS_COUNT_TOTAL
        val request=AggregateRecordsRequest.Builder<Long>(range).addAggregationType(type).build()
        val rows=receive<List<AggregateRecordsGroupedByPeriodResponse<Long>>> {
            manager.aggregateGroupByPeriod(request,java.time.Period.ofDays(1),context.mainExecutor,it)
        }
        rows.mapNotNull { row -> row.get(type)?.let { row.startTime.toLocalDate() to it } }.toMap()
    }.orEmpty()
    val sleep=read(2) { from ->
        val range=TimeInstantRangeFilter.Builder().setStartTime(from.minusDays(1).atStartOfDay(zone).toInstant())
            .setEndTime(end.atStartOfDay(zone).toInstant()).build()
        val periods=readPeriods(context,manager,range,zone)
        sleepByDay(year,periods).filterKeys { it>=from && it<end }
    }.orEmpty()
    return HealthYear(steps,sleep,failed)
}
