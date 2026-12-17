package com.example.babysleep

import android.content.Context
import android.net.Uri
import android.util.JsonWriter
import androidx.core.content.FileProvider
import java.io.File
import java.io.OutputStream
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

internal class SleepExport(
    private val timeline: SleepTimeline,
    private val exportedAt: Long,
    private val zone: ZoneId,
) {
    val fileName: String get() = fileName(exportedAt, zone)

    fun writeTo(output: OutputStream) {
        JsonWriter(output.bufferedWriter(Charsets.UTF_8)).use { json ->
            json.setIndent("  ")
            json.beginObject()
            json.name("format").value("baby_sleep_diary")
            json.name("schema_version").value(1L)
            json.name("exported_at").value(timestamp(exportedAt))
            json.name("time_zone").value(zone.id)

            val days = recordedDayTotals(timeline, exportedAt, zone).toSortedMap()
            json.name("days").beginArray()
            for ((date, totals) in days) {
                json.beginObject()
                json.name("date").value(date.toString())
                json.name("full_day_recorded").value(totals.complete)
                json.name("day_length_seconds").value(totals.length / 1_000.0)
                json.name("sleep_seconds").value(totals.sleep / 1_000.0)
                json.name("sleep_hms").value(durationHms(totals.sleep))
                json.name("awake_seconds").value(totals.awake / 1_000.0)
                json.name("awake_hms").value(durationHms(totals.awake))
                json.endObject()
            }
            json.endArray()

            json.name("intervals").beginArray()
            for (interval in timeline.history) {
                writeInterval(json, interval.mode, interval.startedAt, interval.endedAt, interval.duration)
            }
            json.endArray()

            val active = timeline.active
            json.name("active_interval")
            writeInterval(
                json, active.mode, active.startedAt, endedAt = null,
                duration = (exportedAt - active.startedAt).coerceAtLeast(0),
            )
            json.endObject()
        }
    }

    fun prepareShare(context: Context): Uri {
        val directory = File(context.cacheDir, SHARE_DIRECTORY)
        directory.mkdirs()
        val expiration = System.currentTimeMillis() - 24 * HOUR_MS
        directory.listFiles()?.filter { it.lastModified() < expiration }?.forEach { it.delete() }
        val file = File.createTempFile("baby-sleep-", ".json", directory)
        try {
            writeTo(file.outputStream())
            return FileProvider.getUriForFile(context, "${context.packageName}.exports", file, fileName)
        } catch (error: Exception) {
            file.delete()
            throw error
        }
    }

    private fun writeInterval(
        json: JsonWriter,
        mode: SleepMode,
        startedAt: Long,
        endedAt: Long?,
        duration: Long,
    ) {
        json.beginObject()
        json.name("mode").value(if (mode == SleepMode.ASLEEP) "sleep" else "awake")
        json.name("started_at").value(timestamp(startedAt))
        json.name("ended_at").value(endedAt?.let(::timestamp))
        json.name("duration_seconds").value(duration / 1_000.0)
        json.name("duration_hms").value(durationHms(duration))
        json.endObject()
    }

    private fun timestamp(time: Long): String =
        timestampFormat.format(Instant.ofEpochMilli(time).atZone(zone))

    private fun durationHms(duration: Long): String {
        val seconds = duration / 1_000L
        return String.format(Locale.ROOT, "%02d:%02d:%02d", seconds / 3_600, seconds / 60 % 60, seconds % 60)
    }

    companion object {
        const val MIME_TYPE = "application/json"
        private const val SHARE_DIRECTORY = "sleep-exports"
        private val timestampFormat =
            DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss.SSSxxxxx", Locale.ROOT)

        fun fileName(time: Long, zone: ZoneId): String = "baby-sleep-${localDay(time, zone)}.json"
    }
}

class SleepExportProvider : FileProvider()
