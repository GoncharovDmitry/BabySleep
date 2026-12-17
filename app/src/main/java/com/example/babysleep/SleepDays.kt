package com.example.babysleep

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs

internal const val MINUTE_MS = 60_000L
internal const val HOUR_MS = 60 * MINUTE_MS

internal fun localDay(time: Long, zone: ZoneId): LocalDate =
    Instant.ofEpochMilli(time).atZone(zone).toLocalDate()

internal fun LocalDate.startMillis(zone: ZoneId): Long = atStartOfDay(zone).toInstant().toEpochMilli()

internal data class HistoryEntry(
    val interval: CompletedInterval,
    val start: Long,
    val end: Long,
)

internal fun historyByDay(
    intervals: List<CompletedInterval>,
    zone: ZoneId,
): Map<LocalDate, List<HistoryEntry>> {
    val days = mutableMapOf<LocalDate, MutableList<HistoryEntry>>()
    for (interval in intervals.asReversed()) {
        var start = interval.startedAt
        var day = localDay(start, zone)
        do {
            val nextDay = day.plusDays(1)
            val end = minOf(interval.endedAt, nextDay.startMillis(zone))
            if (end > start || interval.startedAt == interval.endedAt) {
                days.getOrPut(day, ::mutableListOf).add(HistoryEntry(interval, start, end))
            }
            start = end
            day = nextDay
        } while (start < interval.endedAt)
    }
    return days.toSortedMap(reverseOrder())
}

internal data class DayTotals(
    val date: LocalDate,
    val sleep: Long,
    val awake: Long,
    val length: Long,
    val ended: Boolean,
) {
    val complete: Boolean get() = ended && length > 0 && sleep + awake == length
}

internal fun recordedDayTotals(
    timeline: SleepTimeline,
    now: Long,
    zone: ZoneId,
    firstDay: LocalDate? = null,
): Map<LocalDate, DayTotals> {
    val earliest = firstDay?.startMillis(zone) ?: Long.MIN_VALUE
    val active = timeline.active
    val intervals = buildList {
        for ((index, interval) in timeline.history.withIndex()) {
            val nextStart = timeline.history.getOrNull(index + 1)?.startedAt ?: active.startedAt
            // Older builds could record neighboring boundaries a few milliseconds apart.
            val end = if (abs(nextStart - interval.endedAt) <= CLOCK_TOLERANCE_MS) {
                nextStart
            } else {
                minOf(interval.endedAt, nextStart)
            }
            val start = maxOf(earliest, interval.startedAt)
            val clippedEnd = minOf(now, end)
            if (clippedEnd > start) {
                add(interval.copy(startedAt = start, endedAt = clippedEnd, duration = clippedEnd - start))
            }
        }
        val activeStart = maxOf(earliest, active.startedAt)
        if (now > activeStart) {
            add(CompletedInterval(active.id, active.mode, activeStart, now, now - activeStart))
        }
    }

    return historyByDay(intervals, zone).mapValues { (date, entries) ->
        var sleep = 0L
        var awake = 0L
        for (entry in entries) {
            val duration = entry.end - entry.start
            if (entry.interval.mode == SleepMode.ASLEEP) sleep += duration else awake += duration
        }
        dayTotals(date, sleep, awake, now, zone)
    }
}

private fun dayTotals(date: LocalDate, sleep: Long, awake: Long, now: Long, zone: ZoneId): DayTotals {
    val start = date.startMillis(zone)
    val end = date.plusDays(1).startMillis(zone)
    return DayTotals(date, sleep, awake, end - start, end <= now)
}

internal data class SleepInsight(
    val date: LocalDate,
    val mode: SleepMode,
    val difference: Long,
    val typical: Long,
)

internal data class SleepReport(
    val days: List<DayTotals>,
    val completeDays: Int,
    val averageSleep: Long?,
    val averageAwake: Long?,
    val insight: SleepInsight?,
)

internal fun sleepReport(
    timeline: SleepTimeline,
    days: Int,
    now: Long,
    zone: ZoneId,
): SleepReport {
    val today = localDay(now, zone)
    val firstDay = today.minusDays((days - 1).toLong())
    val recorded = recordedDayTotals(timeline, now, zone, firstDay)
    val totals = List(days) { index ->
        val date = firstDay.plusDays(index.toLong())
        recorded[date] ?: dayTotals(date, 0, 0, now, zone)
    }
    val complete = totals.filter { it.complete }
    return SleepReport(
        days = totals,
        completeDays = complete.size,
        averageSleep = complete.takeIf { it.isNotEmpty() }?.let { it.sumOf(DayTotals::sleep) / it.size },
        averageAwake = complete.takeIf { it.isNotEmpty() }?.let { it.sumOf(DayTotals::awake) / it.size },
        insight = findInsight(complete),
    )
}

private fun findInsight(days: List<DayTotals>): SleepInsight? {
    if (days.size < 4) return null
    return days.flatMap { day ->
        val otherDays = days.filter { it.date != day.date }
        val typicalSleep = median(otherDays.map { it.sleep })
        val typicalAwake = median(otherDays.map { it.awake })
        listOf(
            SleepInsight(day.date, SleepMode.ASLEEP, day.sleep - typicalSleep, typicalSleep),
            SleepInsight(day.date, SleepMode.AWAKE, day.awake - typicalAwake, typicalAwake),
        )
    }
        // This is a diary comparison threshold, independent of age.
        .filter { abs(it.difference) >= HOUR_MS }
        .maxWithOrNull(compareBy({ abs(it.difference) }, { it.date }, { it.difference }))
}

private fun median(values: List<Long>): Long {
    val sorted = values.sorted()
    return (sorted[(sorted.size - 1) / 2] + sorted[sorted.size / 2]) / 2
}
