package com.example.babysleep

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteException
import android.net.Uri
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.ZoneId

internal sealed interface TrackerState {
    data object Loading : TrackerState
    data object StorageError : TrackerState

    data class Ready(
        val timeline: SleepTimeline,
        val elapsedBase: Long,
        val observedAt: Long,
        val timerStartedAt: Long,
    ) : TrackerState
}

internal object SleepTracker {
    // Keep database changes and the corresponding widget and notification updates in order.
    private val dispatcher = Dispatchers.IO.limitedParallelism(1)
    private val worker = CoroutineScope(SupervisorJob() + dispatcher)
    private var store: SleepStore? = null
    private val mutableState = MutableStateFlow<TrackerState>(TrackerState.Loading)
    val state = mutableState.asStateFlow()

    fun refresh(
        context: Context,
        initialize: Boolean = false,
        onComplete: (() -> Unit)? = null,
    ) = update(context, onComplete) { database, now -> database.current(now, initialize) }

    fun switch(
        context: Context,
        expectedId: Long,
        onSwitched: (() -> Unit)? = null,
        onComplete: (() -> Unit)? = null,
    ) = update(context, onComplete) { database, now ->
        val active = database.switch(expectedId, now)
        if (active != null) onSwitched?.invoke()
        active ?: database.current(now, initialize = false)
    }

    suspend fun change(
        context: Context,
        expected: SleepTimeline,
        change: HistoryChange,
    ): HistoryError? = mutate(context) { database, now -> database.change(expected, change, now) }

    suspend fun clearDiary(context: Context, cutoff: Long?): HistoryError? =
        mutate(context) { database, now -> database.clearDiary(cutoff, now) }

    suspend fun exportSnapshot(context: Context): SleepExport = withContext(dispatcher) {
        val appContext = context.applicationContext
        val database = database(appContext)
        val now = ClockReading.now(appContext)
        val active = checkNotNull(database.current(now, initialize = false))
        SleepExport(SleepTimeline(active, database.history()), now.wallTime, ZoneId.systemDefault())
    }

    private suspend fun mutate(
        context: Context,
        operation: (SleepStore, ClockReading) -> HistoryError?,
    ): HistoryError? = withContext(dispatcher) {
        val appContext = context.applicationContext
        try {
            val database = database(appContext)
            val now = ClockReading.now(appContext)
            val error = operation(database, now)
            if (error == null) {
                val active = checkNotNull(database.current(now, initialize = false))
                publish(appContext, database, active, now)
            }
            error
        } catch (error: SQLiteException) {
            Log.e("SleepTracker", "Could not update sleep history", error)
            HistoryError.STORAGE
        }
    }

    private fun update(
        context: Context,
        onComplete: (() -> Unit)?,
        operation: (SleepStore, ClockReading) -> ActiveInterval?,
    ) {
        val appContext = context.applicationContext
        worker.launch {
            try {
                val database = database(appContext)
                val now = ClockReading.now(appContext)
                val active = operation(database, now) ?: return@launch
                publish(appContext, database, active, now)
            } catch (error: SQLiteException) {
                Log.e("SleepTracker", "Could not access sleep history", error)
                mutableState.value = TrackerState.StorageError
            } finally {
                onComplete?.invoke()
            }
        }
    }

    private fun database(context: Context): SleepStore =
        store ?: SleepStore(context).also { store = it }

    private fun publish(
        context: Context,
        database: SleepStore,
        active: ActiveInterval,
        now: ClockReading,
    ) {
        val duration = now.durationOf(active)
        val elapsedBase = now.elapsed - duration
        val timerStartedAt = now.wallTime - duration
        mutableState.value = TrackerState.Ready(
            SleepTimeline(active, database.history()), elapsedBase, now.wallTime, timerStartedAt,
        )
        SleepWidget.update(context, active, elapsedBase)
        SleepNotification.update(context, active, timerStartedAt)
    }
}

class SleepActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_SWITCH, ACTION_WIDGET_SWITCH -> {
                val intervalId = intent.data?.lastPathSegment?.toLongOrNull() ?: return
                if (intent.action == ACTION_WIDGET_SWITCH && WidgetSwitchService.tryStart(context, intervalId)) {
                    return
                }
                val feedback: (() -> Unit)? = if (intent.action == ACTION_WIDGET_SWITCH) {
                    { confirmWidgetSwitch(context) }
                } else null
                SleepTracker.switch(context, intervalId, feedback, onComplete = goAsync()::finish)
            }
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED,
            -> SleepTracker.refresh(context, onComplete = goAsync()::finish)
        }
    }

    companion object {
        private const val ACTION_SWITCH = "com.example.babysleep.SWITCH_STATE"

        private const val ACTION_WIDGET_SWITCH = "com.example.babysleep.WIDGET_SWITCH_STATE"

        internal fun switchIntent(
            context: Context,
            intervalId: Long,
            fromWidget: Boolean = false,
        ): PendingIntent {
            // A queued tap from an older widget or notification must not switch a newer interval.
            val intent = Intent(context, SleepActionReceiver::class.java)
                .setAction(if (fromWidget) ACTION_WIDGET_SWITCH else ACTION_SWITCH)
                .setData(Uri.parse("babysleep://interval/$intervalId"))
            if (fromWidget) intent.addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
            return PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_IMMUTABLE)
        }
    }
}

internal fun openTrackerIntent(context: Context): PendingIntent {
    val intent = Intent(context, MainActivity::class.java).addFlags(
        Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP,
    )
    return PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_IMMUTABLE)
}
