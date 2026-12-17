package com.example.babysleep

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZonedDateTime

@Composable
internal fun HistoryEditor(
    id: Long,
    timeline: SleepTimeline,
    labels: SleepDateLabels,
    onDismiss: () -> Unit,
    onSaved: (Long?) -> Unit,
    onChange: suspend (SleepTimeline, HistoryChange) -> HistoryError?,
) {
    val expected = remember(id) { timeline }
    val records = expected.history
    val index = records.indexOfFirst { it.id == id }
    val interval = records.getOrNull(index)
    val adding = id == NEW_INTERVAL_ID
    val previous = records.getOrNull(index - 1)
    val next = records.getOrNull(index + 1)

    if (!adding && interval == null) {
        AlertDialog(
            onDismissRequest = onDismiss,
            text = { Text(stringResource(R.string.error_changed)) },
            confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) } },
        )
        return
    }

    val initialNow = rememberSaveable { System.currentTimeMillis() }
    val roundedNow = initialNow - initialNow % MINUTE_MS
    val defaultEnd = if (roundedNow < expected.active.startedAt) {
        minOf(initialNow, expected.active.startedAt)
    } else {
        roundedNow
    }
    var start by rememberSaveable(id) {
        mutableLongStateOf(interval?.startedAt ?: defaultEnd - 30 * MINUTE_MS)
    }
    var end by rememberSaveable(id) { mutableLongStateOf(interval?.endedAt ?: defaultEnd) }
    var mode by rememberSaveable(id) { mutableStateOf(interval?.mode ?: SleepMode.ASLEEP) }
    var confirmDelete by rememberSaveable(id) { mutableStateOf(false) }
    var startGap by rememberSaveable(id) { mutableStateOf(false) }
    var endGap by rememberSaveable(id) { mutableStateOf(false) }
    val pickedGap = !confirmDelete && (startGap || endGap)
    var saveError by rememberSaveable(id) { mutableStateOf<HistoryError?>(null) }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    val change = when {
        confirmDelete -> HistoryChange.Delete(id)
        adding -> HistoryChange.Add(mode, start, end)
        else -> HistoryChange.Edit(id, start, end)
    }
    val preview = expected.plan(change, System.currentTimeMillis())
    val plan = preview as? HistoryResult.Planned
    val changedOutside = expected != timeline
    val error = when {
        changedOutside -> HistoryError.CHANGED
        pickedGap -> HistoryError.CLOCK_GAP
        else -> saveError ?: (preview as? HistoryResult.Rejected)?.error
    }

    val submit: () -> Unit = {
        if (!saving) {
            saving = true
            scope.launch {
                val failure = onChange(expected, change)
                saving = false
                saveError = failure
                if (failure == null) onSaved(if (adding) start else null)
            }
        }
    }
    val dismiss: () -> Unit = {
        if (!saving) {
            if (confirmDelete) {
                confirmDelete = false
                saveError = null
            } else {
                onDismiss()
            }
        }
    }

    AlertDialog(
        onDismissRequest = dismiss,
        title = {
            Text(
                stringResource(
                    when {
                        confirmDelete -> R.string.delete_title
                        adding -> R.string.add_title
                        else -> R.string.edit_title
                    },
                ),
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (confirmDelete && interval != null) {
                    val message = when {
                        previous == null -> stringResource(R.string.delete_first, labels.dateTime(interval.endedAt))
                        next == null -> stringResource(
                            R.string.delete_into_timer,
                            labels.dateTime(previous.startedAt),
                            stringResource(expected.active.mode.label),
                        )
                        else -> stringResource(
                            R.string.delete_merge,
                            labels.dateTime(previous.startedAt),
                            labels.dateTime(next.endedAt),
                            stringResource(previous.mode.label),
                        )
                    }
                    Text(message)
                } else {
                    if (adding) {
                        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                            SleepMode.entries.forEachIndexed { position, value ->
                                SegmentedButton(
                                    selected = mode == value,
                                    onClick = {
                                        mode = value
                                        saveError = null
                                    },
                                    enabled = !saving,
                                    shape = SegmentedButtonDefaults.itemShape(position, SleepMode.entries.size),
                                ) { Text(stringResource(value.label)) }
                            }
                        }
                    } else {
                        Text(stringResource(mode.label), style = MaterialTheme.typography.titleSmall)
                    }
                    IntervalTimeField(R.string.interval_start, start, labels, !saving) { value ->
                        startGap = value == null
                        if (value != null) start = value
                        saveError = null
                    }
                    IntervalTimeField(R.string.interval_end, end, labels, !saving) { value ->
                        endGap = value == null
                        if (value != null) end = value
                        saveError = null
                    }
                    if (end > start) {
                        Text(
                            stringResource(R.string.interval_duration, historyDuration(end - start)),
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                    if (adding) {
                        Text(stringResource(R.string.add_explanation))
                    } else if (plan != null && next != null) {
                        val shift = plan.history[index + 1].startedAt - next.startedAt
                        val uniform = records.indices.drop(index + 1).all { position ->
                            plan.history[position].startedAt - records[position].startedAt == shift
                        }
                        when {
                            !uniform -> Text(stringResource(R.string.shift_keep_duration))
                            shift > 0 -> Text(stringResource(R.string.shift_later, historyDuration(shift)))
                            shift < 0 -> Text(stringResource(R.string.shift_earlier, historyDuration(-shift)))
                        }
                    }
                    if (plan != null && previous != null && start != previous.endedAt) {
                        Text(stringResource(R.string.previous_will_end_at, labels.dateTime(start)))
                    }
                    if (plan != null && plan.activeStart != expected.active.startedAt) {
                        Text(stringResource(R.string.timer_will_start_at, labels.dateTime(plan.activeStart)))
                    }
                    if (!adding && !changedOutside) {
                        TextButton(
                            onClick = {
                                confirmDelete = true
                                saveError = null
                            },
                            enabled = !saving,
                        ) {
                            Text(stringResource(R.string.delete_interval), color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
                error?.let {
                    Text(
                        text = stringResource(it.message),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            val noChanges = change is HistoryChange.Edit &&
                start == interval?.startedAt && end == interval.endedAt
            Button(
                onClick = submit,
                enabled = plan != null && !changedOutside && !pickedGap && !saving && !noChanges,
            ) {
                Text(
                    stringResource(
                        when {
                            saving -> R.string.saving
                            confirmDelete && previous != null -> R.string.confirm_merge
                            confirmDelete -> R.string.confirm_delete
                            else -> R.string.save_interval
                        },
                    ),
                )
            }
        },
        dismissButton = {
            TextButton(onClick = dismiss, enabled = !saving) {
                Text(stringResource(if (confirmDelete) R.string.back_to_edit else R.string.cancel))
            }
        },
    )
}

@Composable
internal fun IntervalTimeField(
    label: Int,
    value: Long,
    labels: SleepDateLabels,
    enabled: Boolean,
    onValue: (Long?) -> Unit,
) {
    val context = LocalContext.current
    val dateTime = Instant.ofEpochMilli(value).atZone(labels.zone)
    val title = stringResource(label)
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                enabled = enabled,
                modifier = Modifier.weight(1.25f),
                onClick = {
                    DatePickerDialog(
                        context,
                        { _, year, month, day ->
                            val date = LocalDate.of(year, month + 1, day)
                            onValue(resolveTime(LocalDateTime.of(date, dateTime.toLocalTime()), dateTime))
                        },
                        dateTime.year,
                        dateTime.monthValue - 1,
                        dateTime.dayOfMonth,
                    ).apply {
                        datePicker.maxDate = System.currentTimeMillis()
                    }.show()
                },
            ) { Text(labels.date(value), maxLines = 1) }
            OutlinedButton(
                enabled = enabled,
                modifier = Modifier.weight(1f),
                onClick = {
                    TimePickerDialog(
                        context,
                        { _, hour, minute ->
                            val time = dateTime.toLocalTime().withHour(hour).withMinute(minute)
                            onValue(resolveTime(LocalDateTime.of(dateTime.toLocalDate(), time), dateTime))
                        },
                        dateTime.hour,
                        dateTime.minute,
                        DateFormat.is24HourFormat(context),
                    ).show()
                },
            ) { Text(labels.time(value, showSeconds = dateTime.second != 0)) }
        }
    }
}

private fun resolveTime(local: LocalDateTime, original: ZonedDateTime): Long? {
    if (original.zone.rules.getValidOffsets(local).isEmpty()) return null
    return ZonedDateTime.ofLocal(local, original.zone, original.offset).toInstant().toEpochMilli()
}

private val HistoryError.message: Int
    get() = when (this) {
        HistoryError.RANGE -> R.string.error_range
        HistoryError.FUTURE -> R.string.error_future
        HistoryError.FUTURE_SHIFT -> R.string.error_future_shift
        HistoryError.PREVIOUS_INTERVAL -> R.string.error_previous
        HistoryError.GAP -> R.string.error_gap
        HistoryError.CLOCK -> R.string.error_clock
        HistoryError.CLOCK_GAP -> R.string.error_clock_gap
        HistoryError.CHANGED -> R.string.error_changed
        HistoryError.STORAGE -> R.string.error_save
    }
