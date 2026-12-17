package com.example.babysleep

import android.os.SystemClock
import android.text.format.DateFormat
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Tab
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.example.babysleep.ui.theme.AsleepAccent
import com.example.babysleep.ui.theme.AwakeAccent
import com.example.babysleep.ui.theme.TimerCardEnd
import com.example.babysleep.ui.theme.TimerCardStart
import com.example.babysleep.ui.theme.TimerInk
import com.example.babysleep.ui.theme.TimerMuted
import com.example.babysleep.ui.theme.TimerText
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.util.Locale

private const val MODE_TRANSITION_MS = 180

private val ExpandedDaysSaver = Saver<Set<LocalDate>, LongArray>(
    save = { days -> days.map(LocalDate::toEpochDay).toLongArray() },
    restore = { days -> days.map(LocalDate::ofEpochDay).toSet() },
)

private val ExpandedMonthsSaver = Saver<Set<YearMonth>, ArrayList<String>>(
    save = { months -> months.mapTo(ArrayList(), YearMonth::toString) },
    restore = { months -> months.map(YearMonth::parse).toSet() },
)

@Composable
internal fun SleepScreen(
    state: TrackerState,
    notificationsEnabled: Boolean,
    canRequestNotifications: Boolean,
    onSwitch: (Long) -> Unit,
    onEnableNotifications: () -> Unit,
    onRetry: () -> Unit,
    onChange: suspend (SleepTimeline, HistoryChange) -> HistoryError?,
    onClearDiary: suspend (Long?) -> HistoryError?,
    onShareJson: () -> Unit,
    onSaveJson: () -> Unit,
) {
    val context = LocalContext.current
    val now by rememberWallTime()
    val zone = ZoneId.systemDefault()
    val use24HourClock = DateFormat.is24HourFormat(context)
    val labels = remember(zone, use24HourClock) { SleepDateLabels(zone, use24HourClock) }
    val today = localDay(now, zone)
    var analytics by rememberSaveable { mutableStateOf(false) }
    var dataSettingsOpen by rememberSaveable { mutableStateOf(false) }

    Column(modifier = Modifier.widthIn(max = 600.dp).fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 20.dp, top = 8.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.app_name),
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            IconButton(
                onClick = { dataSettingsOpen = true },
                enabled = state is TrackerState.Ready,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_settings),
                    contentDescription = stringResource(R.string.data_settings),
                )
            }
        }
        PrimaryTabRow(selectedTabIndex = if (analytics) 1 else 0) {
            Tab(!analytics, onClick = { analytics = false }, text = { Text(stringResource(R.string.journal)) })
            Tab(analytics, onClick = { analytics = true }, text = { Text(stringResource(R.string.analytics)) })
        }
        when (state) {
            TrackerState.Loading -> Box(
                modifier = Modifier.fillMaxWidth().padding(32.dp),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator()
            }
            TrackerState.StorageError -> Column(Modifier.padding(20.dp)) {
                Text(stringResource(R.string.storage_error))
                TextButton(onClick = onRetry) { Text(stringResource(R.string.retry)) }
            }
            is TrackerState.Ready -> {
                val journalScroll = rememberLazyListState()
                var openDays by rememberSaveable(stateSaver = ExpandedDaysSaver) {
                    mutableStateOf(setOf(today))
                }
                var openMonths by rememberSaveable(stateSaver = ExpandedMonthsSaver) {
                    mutableStateOf(emptySet())
                }
                var lastToday by rememberSaveable { mutableLongStateOf(today.toEpochDay()) }
                LaunchedEffect(today) {
                    val epochDay = today.toEpochDay()
                    if (lastToday != epochDay) {
                        openDays = openDays + today
                        lastToday = epochDay
                    }
                }
                var editorId by remember { mutableStateOf<Long?>(null) }
                var reportDays by rememberSaveable { mutableStateOf(7) }
                if (analytics) {
                    val reportTime = remember(now, state.timeline) { System.currentTimeMillis() }
                    AnalyticsScreen(state.timeline, reportTime, zone, reportDays) { reportDays = it }
                } else {
                    val days = remember(state.timeline, zone) {
                        historyByDay(state.timeline.history, zone)
                    }
                    LazyColumn(
                        state = journalScroll,
                        contentPadding = PaddingValues(start = 20.dp, top = 14.dp, end = 20.dp, bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        item(key = "timer") {
                            val active = state.timeline.active
                            val start = state.timerStartedAt
                            TimerCard(
                                mode = active.mode,
                                since = if (localDay(start, zone) == today) labels.time(start)
                                else labels.dateTime(start),
                                elapsedBase = state.elapsedBase,
                                canSwitch = active.startedAt <= maxOf(now, state.observedAt),
                                onSwitch = { onSwitch(active.id) },
                            )
                        }
                        if (!notificationsEnabled) {
                            item(key = "notifications") {
                                NotificationPrompt(canRequestNotifications, onEnableNotifications)
                            }
                        }
                        historyItems(
                            days = days,
                            today = today,
                            openDays = openDays,
                            openMonths = openMonths,
                            labels = labels,
                            onDay = { day ->
                                openDays = if (day in openDays) openDays - day else openDays + day
                            },
                            onMonth = { month ->
                                openMonths = if (month in openMonths) openMonths - month else openMonths + month
                            },
                            onEdit = { editorId = it },
                            onAdd = { editorId = NEW_INTERVAL_ID },
                        )
                    }
                }
                if (dataSettingsOpen) {
                    DataSettingsDialog(
                        timeline = state.timeline,
                        labels = labels,
                        onClearDiary = onClearDiary,
                        onShareJson = onShareJson,
                        onSaveJson = onSaveJson,
                        onDismiss = { dataSettingsOpen = false },
                        onCleared = { reset ->
                            dataSettingsOpen = false
                            if (reset) {
                                analytics = false
                                openDays = setOf(today)
                                openMonths = emptySet()
                                journalScroll.requestScrollToItem(0)
                            }
                        },
                    )
                }
                editorId?.let { id ->
                    HistoryEditor(
                        id = id,
                        timeline = state.timeline,
                        labels = labels,
                        onDismiss = { editorId = null },
                        onSaved = { start ->
                            if (start != null) {
                                val day = localDay(start, zone)
                                openDays = openDays + day
                                openMonths = openMonths + YearMonth.from(day)
                            }
                            editorId = null
                        },
                        onChange = onChange,
                    )
                }
            }
        }
    }
}

@Composable
private fun rememberWallTime(): State<Long> {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    return produceState(System.currentTimeMillis(), lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (isActive) {
                value = System.currentTimeMillis()
                delay(MINUTE_MS - value % MINUTE_MS)
            }
        }
    }
}

@Composable
private fun TimerCard(
    mode: SleepMode,
    since: String,
    elapsedBase: Long,
    canSwitch: Boolean,
    onSwitch: () -> Unit,
) {
    val accent by animateColorAsState(
        targetValue = if (mode == SleepMode.AWAKE) AwakeAccent else AsleepAccent,
        animationSpec = tween(MODE_TRANSITION_MS),
        label = "Mode color",
    )
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                Brush.linearGradient(listOf(TimerCardStart, TimerCardEnd)),
                RoundedCornerShape(28.dp),
            )
            .padding(horizontal = 20.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier.size(48.dp).background(accent.copy(alpha = 0.16f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Crossfade(targetState = mode, animationSpec = tween(MODE_TRANSITION_MS), label = "Mode icon") { shown ->
                Icon(painterResource(shown.icon), contentDescription = null, tint = accent)
            }
        }
        Text(
            text = stringResource(mode.label),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Medium,
            color = TimerText,
            modifier = Modifier.padding(top = 10.dp).semantics { liveRegion = LiveRegionMode.Polite },
        )
        RunningTimer(elapsedBase)
        Text(
            text = stringResource(R.string.since, since),
            style = MaterialTheme.typography.bodyMedium,
            color = TimerMuted,
            modifier = Modifier.padding(bottom = 20.dp),
        )
        if (!canSwitch) {
            Text(
                text = stringResource(R.string.error_clock),
                color = TimerText,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(bottom = 12.dp),
            )
        }
        Button(
            onClick = onSwitch,
            enabled = canSwitch,
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
            colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = TimerInk),
        ) {
            Text(
                text = stringResource(mode.action),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
private fun RunningTimer(elapsedBase: Long) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val duration by produceState(
        initialValue = (SystemClock.elapsedRealtime() - elapsedBase).coerceAtLeast(0),
        key1 = elapsedBase,
        key2 = lifecycle,
    ) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (isActive) {
                value = (SystemClock.elapsedRealtime() - elapsedBase).coerceAtLeast(0)
                delay(1_000L - value % 1_000L)
            }
        }
    }
    val seconds = duration / 1_000L
    BasicText(
        text = String.format(
            Locale.getDefault(),
            "%02d:%02d:%02d",
            seconds / 3_600,
            seconds / 60 % 60,
            seconds % 60,
        ),
        modifier = Modifier.fillMaxWidth(),
        style = MaterialTheme.typography.displayMedium.copy(
            color = TimerText,
            fontWeight = FontWeight.Medium,
            fontFeatureSettings = "tnum",
            textAlign = TextAlign.Center,
        ),
        autoSize = TextAutoSize.StepBased(minFontSize = 24.sp, maxFontSize = 54.sp, stepSize = 2.sp),
        maxLines = 1,
    )
}

@Composable
private fun NotificationPrompt(canRequestPermission: Boolean, onEnable: () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(18.dp),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(start = 16.dp, top = 14.dp, end = 16.dp, bottom = 2.dp),
        ) {
            Text(
                text = stringResource(R.string.notification_prompt),
                style = MaterialTheme.typography.titleSmall,
            )
            TextButton(onClick = onEnable, contentPadding = PaddingValues(end = 12.dp)) {
                Text(
                    stringResource(
                        if (canRequestPermission) R.string.enable_notifications
                        else R.string.notification_settings,
                    ),
                )
            }
        }
    }
}
