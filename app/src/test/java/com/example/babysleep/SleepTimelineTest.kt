package com.example.babysleep

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SleepTimelineTest {
    private val base = 1_800_000_000_000L
    private val now = time(240)
    private val awake = SleepMode.AWAKE
    private val asleep = SleepMode.ASLEEP

    private val history = listOf(
        interval(1, asleep, 0, 60),
        interval(2, awake, 60, 120),
        interval(3, asleep, 120, 180),
    )
    private val active = ActiveInterval(4, awake, time(180), 0, 1)
    private val timeline = SleepTimeline(active, history)

    @Test
    fun extendingAnEarlyIntervalShiftsAllLaterIntervalsAndConsumesCurrentTime() {
        val result = plan(HistoryChange.Edit(1, time(0), time(90)))
        assertEquals(
            listOf(interval(1, asleep, 0, 90), interval(2, awake, 90, 150), interval(3, asleep, 150, 210)),
            result.history,
        )
        assertEquals(time(210), result.activeStart)
        assertEquals(30 * MINUTE_MS, now - result.activeStart)
    }

    @Test
    fun movingTheStartAdjustsThePreviousInterval() {
        val result = plan(HistoryChange.Edit(2, time(45), time(120)))
        assertEquals(listOf(interval(1, asleep, 0, 45), interval(2, awake, 45, 120), history.last()), result.history)
        assertEquals(active.startedAt, result.activeStart)
    }

    @Test
    fun extendingLatestIntervalUpdatesTheRunningTimer() {
        val result = plan(HistoryChange.Edit(3, time(120), time(210)))
        assertEquals(history.take(2) + interval(3, asleep, 120, 210), result.history)
        assertEquals(30 * MINUTE_MS, now - result.activeStart)
    }

    @Test
    fun shorteningAnIntervalMovesFollowingRecordsEarlier() {
        val result = plan(HistoryChange.Edit(1, time(0), time(30)))
        assertEquals(interval(2, awake, 30, 90), result.history[1])
        assertEquals(time(150), result.activeStart)
    }

    @Test
    fun rejectsFutureReversedOrOverlappingRangesBeforeWriting() {
        assertEquals(
            HistoryResult.Rejected(HistoryError.FUTURE_SHIFT),
            timeline.plan(HistoryChange.Edit(1, time(0), time(121)), now),
        )
        assertEquals(
            HistoryResult.Rejected(HistoryError.FUTURE),
            timeline.plan(HistoryChange.Edit(3, time(120), time(241)), now),
        )
        assertEquals(
            HistoryResult.Rejected(HistoryError.RANGE),
            timeline.plan(HistoryChange.Edit(3, time(180), time(180)), now),
        )
        assertEquals(
            HistoryResult.Rejected(HistoryError.PREVIOUS_INTERVAL),
            timeline.plan(HistoryChange.Edit(3, time(60), time(180)), now),
        )
        assertEquals(now, plan(HistoryChange.Edit(3, time(120), now)).activeStart)
    }

    @Test
    fun deletingInTheMiddleMergesBothNeighborsAndCoversTheDeletedTime() {
        val result = plan(HistoryChange.Delete(2))
        assertEquals(listOf(interval(1, asleep, 0, 180)), result.history)
        assertEquals(active.startedAt, result.activeStart)
    }

    @Test
    fun deletingTheLatestIntervalMergesIntoTheActiveTimer() {
        val result = plan(HistoryChange.Delete(3))
        assertEquals(history.take(1), result.history)
        assertEquals(time(60), result.activeStart)
    }

    @Test
    fun deletingTheFirstIntervalMovesTheStartOfTheDiary() {
        val result = plan(HistoryChange.Delete(1))
        assertEquals(history.drop(1), result.history)
        assertEquals(active.startedAt, result.activeStart)
    }

    @Test
    fun manualEntrySplitsOneExistingIntervalAndKeepsTimeCovered() {
        val result = plan(HistoryChange.Add(asleep, time(80), time(100)))
        assertEquals(
            listOf(
                history.first(), interval(2, awake, 60, 80),
                interval(0, asleep, 80, 100), interval(0, awake, 100, 120), history.last(),
            ),
            result.history,
        )
        assertEquals(active.startedAt, result.activeStart)
    }

    @Test
    fun manualEntryCanJoinBothSleepingIntervals() {
        val result = plan(HistoryChange.Add(asleep, time(60), time(120)))
        assertEquals(listOf(interval(1, asleep, 0, 180)), result.history)
        assertEquals(active.startedAt, result.activeStart)
    }

    @Test
    fun manualEntryDuringTheTimerKeepsTheActiveModeAfterIt() {
        val result = plan(HistoryChange.Add(asleep, time(200), time(220)))
        assertEquals(
            history + interval(0, awake, 180, 200) + interval(0, asleep, 200, 220),
            result.history,
        )
        assertEquals(time(220), result.activeStart)
    }

    @Test
    fun rejectsManualEntrySeparatedFromTheFirstRecord() {
        assertEquals(
            HistoryResult.Rejected(HistoryError.GAP),
            timeline.plan(HistoryChange.Add(asleep, time(-60), time(-1)), now),
        )
        assertEquals(
            interval(1, asleep, -60, 60),
            plan(HistoryChange.Add(asleep, time(-60), time(0))).history.first(),
        )
    }

    @Test
    fun updatingAnOldRecordRetainsTheLengthOfFollowingRecordsDespiteAnOldGap() {
        val old = timeline.copy(history = listOf(history[0].copy(endedAt = time(59), duration = 59 * MINUTE_MS)) +
            history.drop(1))
        val result = old.plan(HistoryChange.Edit(1, time(0), time(80)), now) as HistoryResult.Planned
        assertEquals(interval(2, awake, 80, 140), result.history[1])
        assertEquals(interval(3, asleep, 140, 200), result.history[2])
        assertEquals(time(200), result.activeStart)
    }

    @Test
    fun manualEntryOnAnEmptyDiaryCanStartBeforeFirstLaunch() {
        val empty = SleepTimeline(ActiveInterval(1, awake, now, 0, 1), emptyList())
        val result = empty.plan(HistoryChange.Add(asleep, time(180), now), now) as HistoryResult.Planned
        assertEquals(listOf(interval(0, asleep, 180, 240)), result.history)
        assertEquals(now, result.activeStart)
    }

    @Test
    fun aManualEntryThatExactlyMatchesARecordKeepsItsIdentity() {
        val result = plan(HistoryChange.Add(asleep, time(120), time(180)))
        assertEquals(history, result.history)
    }

    private fun plan(change: HistoryChange): HistoryResult.Planned {
        val result = timeline.plan(change, now) as HistoryResult.Planned
        assertTrue(result.history.all { it.startedAt <= it.endedAt })
        result.history.zipWithNext().forEach { (left, right) ->
            assertEquals(left.endedAt, right.startedAt)
            assertTrue(left.mode != right.mode)
        }
        assertEquals(result.activeStart, result.history.last().endedAt)
        assertTrue(result.history.last().mode != active.mode)
        return result
    }

    private fun time(minutes: Int): Long = base + minutes * MINUTE_MS

    private fun interval(id: Long, mode: SleepMode, start: Int, end: Int): CompletedInterval =
        CompletedInterval(id, mode, time(start), time(end), time(end) - time(start))
}
