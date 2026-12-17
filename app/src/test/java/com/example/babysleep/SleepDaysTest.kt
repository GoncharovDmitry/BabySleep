package com.example.babysleep

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class SleepDaysTest {
    private val zone = ZoneId.of("Europe/Moscow")
    private val day = LocalDate.of(2026, 11, 6)

    @Test
    fun historySplitsAtMidnightButUsesTheSameRecordForEditing() {
        val midnight = day.startMillis(zone)
        val overnight = CompletedInterval(
            1, SleepMode.ASLEEP, midnight - 2 * HOUR_MS, midnight + HOUR_MS, 3 * HOUR_MS,
        )
        val entries = historyByDay(listOf(overnight), zone)
        assertEquals(listOf(day, day.minusDays(1)), entries.keys.toList())
        assertEquals(HOUR_MS, entries.getValue(day).single().end - midnight)
        assertEquals(midnight, entries.getValue(day.minusDays(1)).single().end)
        assertTrue(entries.values.flatten().all { it.interval == overnight })
    }

    @Test
    fun dailyTotalsIncludeRunningTimeButExcludeIncompleteDaysFromAverages() {
        val start = day.startMillis(zone)
        val intervals = listOf(
            CompletedInterval(1, SleepMode.AWAKE, start - HOUR_MS, start + 10 * HOUR_MS, 11 * HOUR_MS),
            CompletedInterval(2, SleepMode.ASLEEP, start + 10 * HOUR_MS, start + 24 * HOUR_MS, 14 * HOUR_MS),
        )
        val timeline = SleepTimeline(
            ActiveInterval(3, SleepMode.AWAKE, start + 24 * HOUR_MS, 0, 1), intervals,
        )
        val report = sleepReport(timeline, 7, start + 26 * HOUR_MS, zone)
        assertEquals(7, report.days.size)
        assertEquals(1, report.completeDays)
        assertEquals(14 * HOUR_MS, report.averageSleep)
        assertEquals(10 * HOUR_MS, report.averageAwake)
        assertEquals(2 * HOUR_MS, report.days.last().awake)
        assertFalse(report.days.last().complete)
        assertEquals(0L, report.days.first().sleep + report.days.first().awake)
        assertNull(report.insight)
    }

    @Test
    fun flagsAnUnusuallyLongSleepDayAgainstOtherRecordedDays() {
        val intervals = mutableListOf<CompletedInterval>()
        for ((index, sleepHours) in listOf(12, 12, 14, 12).withIndex()) {
            val start = day.plusDays(index.toLong()).startMillis(zone)
            val end = start + sleepHours * HOUR_MS
            intervals += CompletedInterval(index * 2L + 1, SleepMode.ASLEEP, start, end, end - start)
            intervals += CompletedInterval(
                index * 2L + 2, SleepMode.AWAKE, end, start + 24 * HOUR_MS, start + 24 * HOUR_MS - end,
            )
        }
        val activeStart = day.plusDays(4).startMillis(zone)
        val active = ActiveInterval(9, SleepMode.ASLEEP, activeStart, 0, 1)
        val report = sleepReport(SleepTimeline(active, intervals), 30, activeStart + HOUR_MS, zone)
        assertEquals(30, report.days.size)
        assertEquals(4, report.completeDays)
        assertEquals(SleepInsight(day.plusDays(2), SleepMode.ASLEEP, 2 * HOUR_MS, 12 * HOUR_MS), report.insight)
    }

    @Test
    fun anExistingClockGapDoesNotBecomeTrackedTime() {
        val start = day.startMillis(zone)
        val beforeGap = CompletedInterval(1, SleepMode.ASLEEP, start, start + HOUR_MS, HOUR_MS)
        val active = ActiveInterval(2, SleepMode.AWAKE, start + 2 * HOUR_MS, 0, 1)
        val report = sleepReport(SleepTimeline(active, listOf(beforeGap)), 7, start + 25 * HOUR_MS, zone)
        val recordedDay = report.days.first { it.date == day }
        assertEquals(HOUR_MS, recordedDay.sleep)
        assertEquals(22 * HOUR_MS, recordedDay.awake)
        assertFalse(recordedDay.complete)
    }

    @Test
    fun aDayWithADaylightSavingChangeUsesItsActualLength() {
        val berlin = ZoneId.of("Europe/Berlin")
        val date = LocalDate.of(2026, 10, 25)
        val start = date.startMillis(berlin)
        val end = date.plusDays(1).startMillis(berlin)
        val active = ActiveInterval(1, SleepMode.ASLEEP, start, 0, 1)
        val report = sleepReport(SleepTimeline(active, emptyList()), 7, end + HOUR_MS, berlin)
        val longerDay = report.days.first { it.date == date }
        assertEquals(25 * HOUR_MS, longerDay.sleep)
        assertTrue(longerDay.complete)
        assertEquals(1, report.completeDays)
    }
}
