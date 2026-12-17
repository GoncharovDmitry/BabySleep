package com.example.babysleep

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.os.SystemClock
import android.provider.Settings
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.core.database.sqlite.transaction
import java.io.File

internal enum class SleepMode(
    @get:StringRes val label: Int,
    @get:StringRes val action: Int,
    @get:DrawableRes val icon: Int,
) {
    AWAKE(R.string.awake, R.string.fell_asleep, R.drawable.ic_sun),
    ASLEEP(R.string.asleep, R.string.woke_up, R.drawable.ic_moon);

    val next: SleepMode
        get() = if (this == AWAKE) ASLEEP else AWAKE
}

internal data class ActiveInterval(
    val id: Long,
    val mode: SleepMode,
    val startedAt: Long,
    val startedElapsed: Long,
    val bootCount: Int,
)

internal data class CompletedInterval(
    val id: Long,
    val mode: SleepMode,
    val startedAt: Long,
    val endedAt: Long,
    val duration: Long,
)

internal data class ClockReading(
    val wallTime: Long,
    val elapsed: Long,
    val bootCount: Int,
) {
    fun durationOf(interval: ActiveInterval): Long {
        val duration = if (bootCount >= 0 && bootCount == interval.bootCount) {
            elapsed - interval.startedElapsed
        } else {
            wallTime - interval.startedAt
        }
        return duration.coerceAtLeast(0)
    }

    companion object {
        fun now(context: Context): ClockReading {
            val bootCount = Settings.Global.getInt(
                context.contentResolver,
                Settings.Global.BOOT_COUNT,
                -1,
            )
            return ClockReading(System.currentTimeMillis(), SystemClock.elapsedRealtime(), bootCount)
        }
    }
}

internal class SleepStore(context: Context) : SQLiteOpenHelper(
    context,
    // Keep this file and use additive migrations so APK updates retain the existing diary.
    File(context.noBackupFilesDir, "sleep.db").absolutePath,
    null,
    1,
) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE intervals (
                id INTEGER PRIMARY KEY,
                mode TEXT NOT NULL,
                started_at INTEGER NOT NULL,
                started_elapsed INTEGER NOT NULL,
                boot_count INTEGER NOT NULL,
                ended_at INTEGER,
                duration INTEGER
            )
            """.trimIndent(),
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        error("Missing sleep database migration from $oldVersion to $newVersion")
    }

    fun current(now: ClockReading, initialize: Boolean): ActiveInterval? =
        writableDatabase.transaction {
            val active = findActive()
            if (active == null && initialize) start(SleepMode.AWAKE, now) else active
        }

    fun switch(expectedId: Long, now: ClockReading): ActiveInterval? =
        writableDatabase.transaction {
            val active = findActive()
            if (active == null || active.id != expectedId || now.wallTime < active.startedAt) {
                return@transaction null
            }

            val completed = ContentValues().apply {
                put("ended_at", now.wallTime)
                put("duration", now.wallTime - active.startedAt)
            }
            update("intervals", completed, "id = ?", arrayOf(active.id.toString()))
            start(active.mode.next, now)
        }

    fun history(): List<CompletedInterval> = readableDatabase.readHistory()

    fun change(
        expected: SleepTimeline,
        change: HistoryChange,
        now: ClockReading,
    ): HistoryError? = writableDatabase.transaction {
        val active = findActive() ?: return@transaction HistoryError.CHANGED
        val timeline = SleepTimeline(active, readHistory())
        if (timeline != expected) return@transaction HistoryError.CHANGED

        when (val result = timeline.plan(change, now.wallTime)) {
            is HistoryResult.Rejected -> result.error
            is HistoryResult.Planned -> {
                saveHistory(timeline.history, result.history)
                if (result.activeStart != active.startedAt) {
                    moveActiveStart(active, result.activeStart, now)
                }
                null
            }
        }
    }

    fun clearDiary(cutoff: Long?, now: ClockReading): HistoryError? = writableDatabase.transaction {
        if (cutoff == null) {
            // Use a new ID so a tap queued on the old widget cannot switch the new timer.
            val active = start(SleepMode.AWAKE, now)
            delete("intervals", "id != ?", arrayOf(active.id.toString()))
        } else {
            if (cutoff > now.wallTime) return@transaction HistoryError.FUTURE

            delete("intervals", "ended_at <= ?", arrayOf(cutoff.toString()))
            execSQL(
                """
                UPDATE intervals SET started_at = ?, duration = ended_at - ?
                WHERE started_at < ? AND ended_at > ?
                """.trimIndent(),
                arrayOf(cutoff, cutoff, cutoff, cutoff),
            )
            val active = findActive()
            if (active != null && active.startedAt < cutoff) {
                moveActiveStart(active, cutoff, now)
            }
        }
        null
    }

    private fun SQLiteDatabase.moveActiveStart(active: ActiveInterval, startedAt: Long, now: ClockReading) {
        val values = ContentValues().apply {
            put("started_at", startedAt)
            put("started_elapsed", now.elapsed - (now.wallTime - startedAt))
            put("boot_count", now.bootCount)
        }
        update("intervals", values, "id = ?", arrayOf(active.id.toString()))
    }

    private fun SQLiteDatabase.saveHistory(
        previous: List<CompletedInterval>,
        updated: List<CompletedInterval>,
    ) {
        val retainedIds = updated.mapTo(mutableSetOf()) { it.id }
        val previousById = previous.associateBy { it.id }
        // Allocate new IDs before deleting any rows so SQLite cannot recycle an ID in this edit.
        for (interval in updated) {
            if (previousById[interval.id] == interval) continue
            val values = ContentValues().apply {
                put("mode", interval.mode.name)
                put("started_at", interval.startedAt)
                put("ended_at", interval.endedAt)
                put("duration", interval.duration)
            }
            if (interval.id == NEW_INTERVAL_ID) {
                values.put("started_elapsed", 0L)
                values.put("boot_count", -1)
                insertOrThrow("intervals", null, values)
            } else {
                update("intervals", values, "id = ?", arrayOf(interval.id.toString()))
            }
        }
        for (interval in previous) {
            if (interval.id !in retainedIds) {
                delete("intervals", "id = ?", arrayOf(interval.id.toString()))
            }
        }
    }

    private fun SQLiteDatabase.readHistory(): List<CompletedInterval> = rawQuery(
        """
        SELECT id, mode, started_at, ended_at, duration
        FROM intervals WHERE ended_at IS NOT NULL ORDER BY started_at, ended_at, id
        """.trimIndent(),
        null,
    ).use { rows ->
        buildList {
            while (rows.moveToNext()) {
                add(
                    CompletedInterval(
                        rows.getLong(0),
                        SleepMode.valueOf(rows.getString(1)),
                        rows.getLong(2),
                        rows.getLong(3),
                        rows.getLong(4),
                    ),
                )
            }
        }
    }

    private fun SQLiteDatabase.findActive(): ActiveInterval? = rawQuery(
        """
        SELECT id, mode, started_at, started_elapsed, boot_count
        FROM intervals WHERE ended_at IS NULL ORDER BY id DESC LIMIT 1
        """.trimIndent(),
        null,
    ).use { row ->
        if (!row.moveToFirst()) return@use null
        ActiveInterval(
            row.getLong(0),
            SleepMode.valueOf(row.getString(1)),
            row.getLong(2),
            row.getLong(3),
            row.getInt(4),
        )
    }

    private fun SQLiteDatabase.start(mode: SleepMode, now: ClockReading): ActiveInterval {
        val values = ContentValues().apply {
            put("mode", mode.name)
            put("started_at", now.wallTime)
            put("started_elapsed", now.elapsed)
            put("boot_count", now.bootCount)
        }
        val id = insertOrThrow("intervals", null, values)
        return ActiveInterval(id, mode, now.wallTime, now.elapsed, now.bootCount)
    }
}
