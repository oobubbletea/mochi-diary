package com.localdiary.android

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.*
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.isActive
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

internal val journalTimeActions = setOf(Intent.ACTION_DATE_CHANGED, Intent.ACTION_TIMEZONE_CHANGED, Intent.ACTION_TIME_CHANGED)

internal class JournalClock(
    val changes: Flow<Unit>,
    val observed: (ZonedDateTime) -> Unit = {},
    val now: () -> ZonedDateTime = { ZonedDateTime.now() }
)
internal val LocalJournalClock = staticCompositionLocalOf<JournalClock?> { null }

// All visible screens in one activity share a single receiver. There is no
// receiver or timer running on behalf of a stopped calendar.
internal class CalendarClockModel(app: Application) : AndroidViewModel(app) {
    val clock = JournalClock(callbackFlow<Unit> {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) { trySend(Unit) }
        }
        val filter = IntentFilter().apply { journalTimeActions.forEach(::addAction) }
        ContextCompat.registerReceiver(app, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        trySend(Unit)
        awaitClose { app.unregisterReceiver(receiver) }
    }.conflate().shareIn(viewModelScope, SharingStarted.WhileSubscribed()),
        observed = { (app as? DiaryApplication)?.refreshWidgetsIfStale(it) })
}

@Composable internal fun journalClock(): JournalClock {
    LocalJournalClock.current?.let { return it }
    val owner = LocalActivity.current as ComponentActivity
    return remember(owner) { ViewModelProvider(owner)[CalendarClockModel::class.java].clock }
}

internal data class JournalDates(val today: LocalDate, val diaryDay: LocalDate, val zone: ZoneId)

internal fun ZonedDateTime.journalDates(cutoff: Int) =
    JournalDates(toLocalDate(), diaryAttributionDay(this, null, cutoff), zone)

// Midnight and the writing cutoff are different boundaries. A clock change
// can skip or repeat a wall-clock hour, so also wake at an earlier transition.
internal fun nextJournalBoundary(now: ZonedDateTime, cutoff: Int): Instant {
    val dates = now.journalDates(cutoff)
    val midnight = dates.today.plusDays(1).atStartOfDay(now.zone)
    val cutoffTime = dates.diaryDay.plusDays(1).atTime(cutoff, 0).atZone(now.zone)
    val boundary = listOf(midnight, cutoffTime)
        .map { if (it.isAfter(now)) it else it.withLaterOffsetAtOverlap() }
        .filter { it.isAfter(now) }.minOf { it.toInstant() }
    val transition = now.zone.rules.nextTransition(now.toInstant())?.instant
    return if (transition != null && transition < boundary) transition else boundary
}

@Composable internal fun currentJournalDates(cutoff: Int = 0): JournalDates {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val clock = journalClock()
    val dates by key(clock, lifecycle, cutoff) {
        produceState(clock.now().journalDates(cutoff)) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                clock.changes.onStart { emit(Unit) }.collectLatest {
                    while (isActive) {
                        val now = clock.now()
                        value = now.journalDates(cutoff)
                        clock.observed(now)
                        val wait = Duration.between(now.toInstant(), nextJournalBoundary(now, cutoff))
                        delay(wait.toMillis() + 1L)
                    }
                }
            }
        }
    }
    return dates
}

@Composable internal fun currentJournalDay(cutoffHour: Int = 0): LocalDate =
    currentJournalDates(cutoffHour).diaryDay
