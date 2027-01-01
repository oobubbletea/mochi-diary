package com.localdiary.android

import android.content.Context
import android.os.SystemClock
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.localdiary.android.data.DiaryEntry
import com.localdiary.android.data.LocalPhotos
import com.localdiary.android.data.PhotoCapture
import com.localdiary.android.data.Thought
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

internal data class ThoughtDetails(
    val draftMetadata: String,
    val time: ZonedDateTime?,
    val place: Place?,
    val ready: Boolean,
    val source: String?,
    val automaticPlace: Boolean,
    val locating: Boolean,
    val refreshStalePlace: () -> Boolean,
    val selectSource: (String) -> Unit,
    val setTime: (ZonedDateTime) -> Unit,
    val setPlace: (Place?) -> Unit,
    val replaceSource: (String, String) -> Unit = { _, _ -> },
)

private data class DevicePlace(val point: Place? = null, val locating: Boolean = true, val measuredAt: Long = 0L,
                             val refreshIfStale: () -> Boolean = { false })

@Composable
private fun rememberDevicePlace(): DevicePlace {
    val ctx = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val prefs = remember(ctx) { ctx.getSharedPreferences("thought-location", Context.MODE_PRIVATE) }
    var state by remember { mutableStateOf(DevicePlace()) }
    val locate = locationAction(askPermission = !prefs.getBoolean("asked", false)) {
        state = DevicePlace(it, locating = false, measuredAt = SystemClock.elapsedRealtime())
    }
    val request by rememberUpdatedState(locate)
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            val recent = recentDevicePlace(ctx)
            if (recent != null) state = DevicePlace(Place(recent.latitude, recent.longitude), locating = false, measuredAt = recent.elapsedRealtimeNanos / 1_000_000)
            else {
                state = DevicePlace()
                request()
                prefs.edit().putBoolean("asked", true).apply()
            }
        }
    }
    return state.copy(refreshIfStale = {
        val stale = !state.locating && SystemClock.elapsedRealtime() - state.measuredAt >= 60_000
        if (stale) {
            state = DevicePlace()
            request()
        }
        stale
    })
}

@Composable
internal fun rememberThoughtDetails(photos: LocalPhotos, refs: List<String>, old: Thought?, fallbackTime: ZonedDateTime? = null, draft: org.json.JSONObject? = null): ThoughtDetails {
    var chosen by rememberSaveable { mutableStateOf(draft?.optString("source")?.takeIf { it.isNotEmpty() }) }
    val source = chosen?.takeIf { it in refs } ?: refs.firstOrNull { old == null || it !in old.photos }
    var manualTime by rememberSaveable { mutableStateOf(draft?.optString("manualTime")?.takeIf { it.isNotEmpty() }) }
    var changedPlace by rememberSaveable { mutableStateOf(draft?.optBoolean("manualPlace") == true) }
    var latitude by rememberSaveable { mutableStateOf(draft?.optDouble("lat")?.takeIf { it.isFinite() }) }
    var longitude by rememberSaveable { mutableStateOf(draft?.optDouble("lon")?.takeIf { it.isFinite() }) }
    var label by rememberSaveable { mutableStateOf(draft?.optString("place").orEmpty()) }
    return key(source) {
        var capture by remember { mutableStateOf(if (source == null) PhotoCapture() else null) }
        LaunchedEffect(source) { if (source != null) capture = photos.capture(source) }
        val meta = capture
        val time = manualTime?.let(ZonedDateTime::parse) ?: meta?.time ?: old?.let(::thoughtTime) ?: fallbackTime
        // Do not attach the phone's current location to a draft from another day.
        val automatic = old == null && !changedPlace && meta != null && (meta.latitude == null || meta.longitude == null) &&
            (time == null || time.toLocalDate() == currentJournalDay())
        val device = if (automatic) rememberDevicePlace() else null
        val place = when {
            changedPlace -> latitude?.let { y -> longitude?.let { x -> Place(y, x, label) } }
            meta?.latitude != null && meta.longitude != null -> Place(meta.latitude, meta.longitude)
            old?.latitude != null && old.longitude != null -> Place(old.latitude, old.longitude, old.placeName.orEmpty())
            else -> device?.point
        }
        val name = displayPlaceName(place)
        val metadata = org.json.JSONObject().put("source", chosen?.takeIf { it in refs }).put("manualTime", manualTime)
            .put("manualPlace", true.takeIf { changedPlace }).put("lat", latitude.takeIf { changedPlace })
            .put("lon", longitude.takeIf { changedPlace }).put("place", label.takeIf { changedPlace })
        ThoughtDetails(metadata.toString(), time,
            place?.copy(name = name.orEmpty()), capture != null, source,
            automaticPlace = automatic, locating = device?.locating == true,
            refreshStalePlace = device?.refreshIfStale ?: { false },
            { chosen = it; manualTime = null; changedPlace = false }, { manualTime = it.toString() }, {
                changedPlace = true
                latitude = it?.lat
                longitude = it?.lon
                label = it?.name.orEmpty()
            }, { previous, replacement -> if (chosen == previous) chosen = replacement })
    }
}

private val captureFormat = DateTimeFormatter.ofPattern("yyyy年M月d日 HH:mm")

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ThoughtControls(details: ThoughtDetails, refs: List<String>, maps: OfflineMaps,
    entries: List<DiaryEntry>, enabled: Boolean, food: Boolean = false, trailingActions: (@Composable () -> Unit)? = null) {
    var menu by remember { mutableStateOf(false) }
    var picking by rememberSaveable { mutableStateOf(false) }
    var editingTime by rememberSaveable { mutableStateOf<String?>(null) }
    editingTime?.let { stamp ->
        RecordTimeSheet(ZonedDateTime.parse(stamp), onDismiss = { editingTime = null }, onApply = {
            details.setTime(it)
            editingTime = null
        })
    }
    if (picking) {
        Dialog(onDismissRequest = { picking = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Surface(modifier = Modifier.fillMaxSize(), color = Paper) {
                Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                    PlacePicker(maps, entries, details.place, onBack = { picking = false }, onSave = {
                        details.setPlace(it)
                        picking = false
                    })
                }
            }
        }
    }
    val compact = !food && trailingActions != null
    val sourceClock = journalClock()
    val dates = currentJournalDates()
    val displayedTime = details.time ?: run {
        val clock by produceState(sourceClock.now(), sourceClock, dates) {
            while (true) {
                val now = sourceClock.now()
                value = now
                delay(60_000L - Math.floorMod(now.toInstant().toEpochMilli(), 60_000L))
            }
        }
        clock
    }
    val timeFormat = if (compact && displayedTime.toLocalDate() == dates.today)
        DateTimeFormatter.ofPattern("HH:mm") else captureFormat
    Column {
        if (refs.size > 1 || (refs.isNotEmpty() && details.source == null)) {
            Box {
                TextButton(onClick = { menu = true }, enabled = enabled) {
                    val index = refs.indexOf(details.source)
                    Text(if (index >= 0) "采用第 ${index+1} 张照片的信息" else "采用照片信息")
                    MenuChevron()
                }
                JournalActionMenu(menu, { menu = false }) {
                    refs.forEachIndexed { i, ref ->
                        JournalMenuOption("第 ${i+1} 张照片", selected = ref == details.source, icon=JournalIcons.Photo, onClick = {
                            details.selectSource(ref)
                            menu = false
                        })
                    }
                }
            }
        }
        val timeAction: @Composable (Modifier) -> Unit = { modifier ->
            MetadataButton(compact, modifier, enabled = enabled && details.ready, onClick = {
                editingTime = (details.time ?: sourceClock.now()).toString()
            }) {
                if (compact) {
                    JournalIcon(JournalIcons.Clock, "修改时间", Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                }
                if (food && details.ready) {
                    Text(displayedTime.toLocalDate().compactDate(dates.today),
                        style=MaterialTheme.typography.titleLarge,color=Ink)
                    Spacer(Modifier.width(10.dp))
                    Text(displayedTime.format(DateTimeFormatter.ofPattern("HH:mm")),
                        style=MaterialTheme.typography.bodyMedium,color=SecondaryInk)
                } else Text(if (!details.ready) "读取照片信息…" else displayedTime.format(timeFormat),
                    style = MaterialTheme.typography.bodySmall)
            }
        }
        val placeAction: @Composable (Modifier) -> Unit = { modifier ->
            MetadataButton(compact, modifier, onClick = { picking = true }, enabled = enabled && details.ready) {
                JournalIcon(JournalIcons.Pin, "选择地点", Modifier.size(16.dp),tint=if(food)SecondaryInk else LocalContentColor.current)
                Spacer(Modifier.width(4.dp))
                Text(details.place?.name?.ifBlank { "已标记地点" } ?: when {
                    details.locating -> "正在定位…"
                    details.automaticPlace -> "未定位 · 选地点"
                    else -> "添加地点"
                },
                    maxLines = if (compact) 1 else Int.MAX_VALUE, overflow = TextOverflow.Ellipsis,
                    style = if (food) MaterialTheme.typography.labelLarge.copy(lineBreak = LineBreak.Heading,color=SecondaryInk)
                            else MaterialTheme.typography.bodySmall)
            }
        }
        if (food) {
            timeAction(Modifier)
            FlowRow(Modifier.fillMaxWidth()) {
                placeAction(Modifier)
                trailingActions?.invoke()
            }
        } else {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val scale=androidx.compose.ui.platform.LocalDensity.current.fontScale
                val backdated=displayedTime.toLocalDate()!=dates.today
                val split=compact && (maxWidth < (216+127*scale).dp || backdated || !details.ready)
                val dateNeedsRow=if(split && backdated && details.ready) {
                    val measure=androidx.compose.ui.text.rememberTextMeasurer()
                    val width=measure.measure(androidx.compose.ui.text.AnnotatedString(displayedTime.format(timeFormat)),
                        style=MaterialTheme.typography.bodySmall,maxLines=1).size.width
                    with(androidx.compose.ui.platform.LocalDensity.current){width.toDp()+36.dp>maxWidth*.63f}
                } else false
                if(dateNeedsRow) {
                    Column {
                        timeAction(Modifier)
                        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                            Box(Modifier.weight(1f)) {placeAction(Modifier)}
                            trailingActions?.invoke()
                        }
                    }
                    return@BoxWithConstraints
                }
                val timeMax=if(split) maxWidth*.63f else (78*scale).dp
                Column {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 0.dp)) {
                        timeAction(if(compact) Modifier.widthIn(max=timeMax)
                            else Modifier.weight(1f,fill=false))
                        placeAction(Modifier.weight(1f,fill=false))
                        if(!split)trailingActions?.invoke()
                    }
                    if(split) Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.End) {
                        trailingActions?.invoke()
                    }
                }
            }
        }
    }
}

@Composable
private fun MetadataButton(compact: Boolean, modifier: Modifier, enabled: Boolean, onClick: () -> Unit,
    content: @Composable RowScope.() -> Unit) {
    if (!compact) {
        TextButton(onClick, modifier = modifier, enabled = enabled, content = content)
        return
    }
    val interactions = remember { MutableInteractionSource() }
    Box(modifier.heightIn(min = 48.dp).clickable(interactionSource = interactions, indication = null,
        enabled = enabled, role = Role.Button, onClick = onClick), contentAlignment = Alignment.Center) {
        CompositionLocalProvider(LocalContentColor provides ButtonDefaults.textButtonColors().let {
            if (enabled) it.contentColor else it.disabledContentColor
        }) {
            Row(Modifier.clip(CircleShape).indication(interactions, ripple())
                .padding(horizontal = 7.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically, content = content)
        }
    }
}
