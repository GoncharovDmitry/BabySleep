package com.example.babysleep

internal data class SleepTimeline(
    val active: ActiveInterval,
    val history: List<CompletedInterval>,
) {
    fun plan(change: HistoryChange, now: Long): HistoryResult {
        val modes = history.map { it.mode } + active.mode
        if (active.startedAt > now || history.any { it.endedAt < it.startedAt || it.duration < 0 } ||
            modes.zipWithNext().any { (earlier, later) -> earlier == later }
        ) {
            return HistoryResult.Rejected(HistoryError.CLOCK)
        }

        val result = when (change) {
            is HistoryChange.Edit -> edit(change, now)
            is HistoryChange.Delete -> delete(change.id)
            is HistoryChange.Add -> add(change, now)
        }
        if (result is HistoryResult.Planned && !result.hasValidTimes(now, active.mode)) {
            return HistoryResult.Rejected(HistoryError.CLOCK)
        }
        return result
    }

    private fun edit(change: HistoryChange.Edit, now: Long): HistoryResult {
        val index = history.indexOfFirst { it.id == change.id }
        if (index < 0) return HistoryResult.Rejected(HistoryError.CHANGED)
        validateRange(change.start, change.end, now)?.let { return HistoryResult.Rejected(it) }

        val previous = history.getOrNull(index - 1)
        if (previous != null && change.start <= previous.startedAt) {
            return HistoryResult.Rejected(HistoryError.PREVIOUS_INTERVAL)
        }

        val selected = history[index]
        val following = history.subList(index + 1, history.size)
        var boundary = change.end
        val shifted = following.map { interval ->
            interval.withRange(boundary, boundary + interval.duration).also { boundary = it.endedAt }
        }
        if (boundary > now) return HistoryResult.Rejected(HistoryError.FUTURE_SHIFT)

        val earlier = history.take(index).toMutableList()
        if (previous != null) {
            earlier[earlier.lastIndex] = previous.withRange(previous.startedAt, change.start)
        }
        val corrected = selected.withRange(change.start, change.end)
        return HistoryResult.Planned(earlier + corrected + shifted, boundary)
    }

    private fun delete(id: Long): HistoryResult {
        val index = history.indexOfFirst { it.id == id }
        if (index < 0) return HistoryResult.Rejected(HistoryError.CHANGED)

        val previous = history.getOrNull(index - 1)
        val next = history.getOrNull(index + 1)
        return when {
            previous == null -> HistoryResult.Planned(history.drop(1), active.startedAt)
            next == null -> HistoryResult.Planned(history.take(index - 1), previous.startedAt)
            else -> {
                val merged = previous.withRange(previous.startedAt, next.endedAt)
                HistoryResult.Planned(
                    history.take(index - 1) + merged + history.drop(index + 2),
                    active.startedAt,
                )
            }
        }
    }

    private fun add(
        change: HistoryChange.Add,
        now: Long,
    ): HistoryResult {
        validateRange(change.start, change.end, now)?.let { return HistoryResult.Rejected(it) }

        val running = CompletedInterval(
            active.id, active.mode, active.startedAt, now, now - active.startedAt,
        )
        val timeline = history + running
        if (timeline.none { it.startedAt <= change.end && it.endedAt >= change.start }) {
            return HistoryResult.Rejected(HistoryError.GAP)
        }

        val activeStart = maxOf(active.startedAt, change.end, history.lastOrNull()?.endedAt ?: 0)
        val before = timeline.filter { it.startedAt < change.start }.map { interval ->
            val piece = interval.withRange(interval.startedAt, minOf(interval.endedAt, change.start))
            // Keep the live timer ID when a manual entry splits it.
            if (piece.id == active.id) piece.copy(id = NEW_INTERVAL_ID) else piece
        }
        val after = timeline.filter { it.endedAt > change.end || it.id == active.id }.map { interval ->
            if (interval.id == active.id) {
                interval.withRange(activeStart, now)
            } else {
                val piece = interval.withRange(maxOf(interval.startedAt, change.end), interval.endedAt)
                if (interval.startedAt < change.start) piece.copy(id = NEW_INTERVAL_ID) else piece
            }
        }
        val replaced = history.firstOrNull {
            it.mode == change.mode && it.startedAt == change.start && it.endedAt == change.end
        }
        val entered = replaced ?: CompletedInterval(
            NEW_INTERVAL_ID, change.mode, change.start, change.end, change.end - change.start,
        )

        val merged = mutableListOf<CompletedInterval>()
        for (piece in before + entered + after) {
            if (piece.duration == 0L && piece.id != active.id) continue
            val last = merged.lastOrNull()
            if (last != null && last.mode == piece.mode && last.endedAt >= piece.startedAt) {
                val id = if (piece.id == active.id || last.id == NEW_INTERVAL_ID) piece.id else last.id
                val end = maxOf(last.endedAt, piece.endedAt)
                merged[merged.lastIndex] = last.withRange(last.startedAt, end).copy(id = id)
            } else {
                merged.add(piece)
            }
        }
        return HistoryResult.Planned(merged.dropLast(1), merged.last().startedAt)
    }

    private fun validateRange(start: Long, end: Long, now: Long): HistoryError? = when {
        start < 0 || end <= start -> HistoryError.RANGE
        end > now -> HistoryError.FUTURE
        else -> null
    }
}

internal const val NEW_INTERVAL_ID = 0L
internal const val CLOCK_TOLERANCE_MS = 1_000L

private fun CompletedInterval.withRange(start: Long, end: Long): CompletedInterval =
    copy(startedAt = start, endedAt = end, duration = end - start)

internal sealed interface HistoryChange {
    data class Edit(val id: Long, val start: Long, val end: Long) : HistoryChange
    data class Delete(val id: Long) : HistoryChange
    data class Add(val mode: SleepMode, val start: Long, val end: Long) : HistoryChange
}

internal sealed interface HistoryResult {
    data class Planned(val history: List<CompletedInterval>, val activeStart: Long) : HistoryResult {
        fun hasValidTimes(now: Long, activeMode: SleepMode): Boolean = activeStart in 0..now &&
            history.all { it.startedAt in 0..it.endedAt && it.endedAt <= now } &&
            history.zipWithNext().none { (left, right) ->
                left.mode == right.mode || left.endedAt - right.startedAt > CLOCK_TOLERANCE_MS
            } &&
            history.lastOrNull()?.let {
                it.mode != activeMode && it.endedAt - activeStart <= CLOCK_TOLERANCE_MS
            } != false
    }
    data class Rejected(val error: HistoryError) : HistoryResult
}

internal enum class HistoryError {
    RANGE,
    FUTURE,
    FUTURE_SHIFT,
    PREVIOUS_INTERVAL,
    GAP,
    CLOCK,
    CLOCK_GAP,
    CHANGED,
    STORAGE,
}
