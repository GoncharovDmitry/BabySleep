package com.example.babysleep

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.YearMonth

internal fun LazyListScope.historyItems(
    days: Map<LocalDate, List<HistoryEntry>>,
    today: LocalDate,
    openDays: Set<LocalDate>,
    openMonths: Set<YearMonth>,
    labels: SleepDateLabels,
    onDay: (LocalDate) -> Unit,
    onMonth: (YearMonth) -> Unit,
    onEdit: (Long) -> Unit,
    onAdd: () -> Unit,
) {
    item(key = "history_heading") {
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.history),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f).semantics { heading() },
            )
            TextButton(onClick = onAdd) { Text(stringResource(R.string.add_interval)) }
        }
    }

    val todayEntries = days[today].orEmpty()
    dayItems(today, todayEntries, today, today in openDays, labels, onDay, onEdit)

    val otherDays = days.entries.filter { it.key != today }
        .groupBy { YearMonth.from(it.key) }
    val currentMonth = YearMonth.from(today)
    for ((month, entries) in otherDays) {
        if (month != currentMonth) {
            val expanded = month in openMonths
            item(key = "month_$month") {
                ExpandableHistoryHeader(
                    title = month.monthLabel(),
                    count = russianQuantity(R.plurals.recorded_days, entries.size),
                    expanded = expanded,
                    onClick = { onMonth(month) },
                )
            }
            if (!expanded) continue
        }
        for ((day, records) in entries) {
            dayItems(day, records, today, day in openDays, labels, onDay, onEdit)
        }
    }
}

private fun LazyListScope.dayItems(
    day: LocalDate,
    entries: List<HistoryEntry>,
    today: LocalDate,
    expanded: Boolean,
    labels: SleepDateLabels,
    onDay: (LocalDate) -> Unit,
    onEdit: (Long) -> Unit,
) {
    item(key = "day_$day") {
        ExpandableHistoryHeader(
            title = if (day == today) stringResource(R.string.today_history, day.shortLabel())
            else day.dayLabel(),
            count = russianQuantity(R.plurals.interval_count, entries.size),
            expanded = expanded,
            onClick = { onDay(day) },
        )
    }
    if (expanded && entries.isEmpty()) {
        item(key = "empty_$day") {
            Text(
                text = stringResource(R.string.history_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }
    }
    if (expanded) {
        items(entries, key = { "interval_${it.interval.id}_$day" }) { entry ->
            HistoryRow(entry, labels, onClick = { onEdit(entry.interval.id) })
        }
    }
}

@Composable
private fun ExpandableHistoryHeader(
    title: String,
    count: String,
    expanded: Boolean,
    onClick: () -> Unit,
) {
    val state = stringResource(if (expanded) R.string.expanded else R.string.collapsed)
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().semantics { stateDescription = state },
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            Text(count, style = MaterialTheme.typography.labelMedium)
            Icon(
                painterResource(R.drawable.ic_expand),
                contentDescription = null,
                modifier = Modifier.rotate(if (expanded) 180f else 0f),
            )
        }
    }
}

@Composable
private fun HistoryRow(entry: HistoryEntry, labels: SleepDateLabels, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val mode = entry.interval.mode
    val awake = mode == SleepMode.AWAKE
    val badge = if (awake) colors.tertiaryContainer else colors.secondaryContainer
    val iconTint = if (awake) colors.onTertiaryContainer else colors.onSecondaryContainer
    val spansDays = entry.start != entry.interval.startedAt || entry.end != entry.interval.endedAt
    val showSeconds = entry.end - entry.start < MINUTE_MS
    val endTime = if (localDay(entry.end, labels.zone) != localDay(entry.start, labels.zone)) {
        stringResource(R.string.end_of_day)
    } else {
        labels.time(entry.end, showSeconds)
    }

    Card(
        onClick = onClick,
        colors = CardDefaults.cardColors(containerColor = colors.surface),
        shape = RoundedCornerShape(18.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier.size(36.dp).background(badge, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(painterResource(mode.icon), null, Modifier.size(18.dp), iconTint)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(stringResource(mode.label), style = MaterialTheme.typography.titleSmall)
                Text(
                    text = stringResource(
                        R.string.history_range, labels.time(entry.start, showSeconds), endTime,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
            }
            Text(
                text = historyDuration(entry.end - entry.start),
                style = MaterialTheme.typography.labelMedium,
                color = colors.onSurfaceVariant,
                textAlign = TextAlign.End,
            )
            Icon(painterResource(R.drawable.ic_edit), null, Modifier.size(17.dp), colors.primary)
        }
        if (spansDays) {
            CrossDayDetails(
                entry,
                labels,
                modifier = Modifier.fillMaxWidth()
                    .padding(start = 12.dp, end = 12.dp, bottom = 12.dp)
                    .background(badge.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            )
        }
    }
}

@Composable
private fun CrossDayDetails(entry: HistoryEntry, labels: SleepDateLabels, modifier: Modifier) {
    val interval = entry.interval
    val asleep = interval.mode == SleepMode.ASLEEP
    val beforeDay = entry.start - interval.startedAt
    val afterDay = interval.endedAt - entry.end
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = stringResource(
                if (asleep) R.string.whole_sleep else R.string.whole_interval,
                historyDuration(interval.endedAt - interval.startedAt),
            ),
            style = MaterialTheme.typography.labelLarge,
        )
        Text(
            text = stringResource(
                if (asleep) R.string.sleep_started_at else R.string.interval_started_at,
                labels.dateTime(interval.startedAt, beforeDay in 1 until MINUTE_MS),
            ),
            style = MaterialTheme.typography.bodySmall,
        )
        Text(
            text = stringResource(
                if (asleep) R.string.sleep_ended_at else R.string.interval_ended_at,
                labels.dateTime(interval.endedAt, afterDay in 1 until MINUTE_MS),
            ),
            style = MaterialTheme.typography.bodySmall,
        )
        if (beforeDay > 0L) {
            Text(
                text = stringResource(R.string.interval_before_day, historyDuration(beforeDay)),
                style = MaterialTheme.typography.bodySmall,
            )
        }
        if (afterDay > 0L) {
            Text(
                text = stringResource(R.string.interval_after_day, historyDuration(afterDay)),
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
internal fun historyDuration(duration: Long): String {
    val seconds = duration.coerceAtLeast(0) / 1_000L
    val minutes = seconds / 60L
    return when {
        minutes >= 60 -> stringResource(R.string.duration_hours, minutes / 60, minutes % 60)
        minutes > 0 -> stringResource(R.string.duration_minutes, minutes, seconds % 60)
        else -> stringResource(R.string.duration_seconds, seconds)
    }
}
