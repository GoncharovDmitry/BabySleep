package com.example.babysleep

import android.content.res.Configuration
import android.text.format.DateFormat
import androidx.annotation.PluralsRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val russian = Locale.forLanguageTag("ru")
private val shortDate = DateTimeFormatter.ofPattern("d MMM", russian)
private val dayAndMonth = DateTimeFormatter.ofPattern("EEEE, d MMM", russian)
private val monthAndYear = DateTimeFormatter.ofPattern("LLLL yyyy", russian)
private val fullDate = DateTimeFormatter.ofPattern("d MMM yyyy", russian)

internal fun LocalDate.shortLabel(): String = format(shortDate)

internal fun LocalDate.dayLabel(): String =
    format(dayAndMonth).replaceFirstChar { it.titlecase(russian) }

internal fun YearMonth.monthLabel(): String =
    format(monthAndYear).replaceFirstChar { it.titlecase(russian) }

internal class SleepDateLabels(val zone: ZoneId, use24HourClock: Boolean) {
    private val timeFormat = clockFormat(if (use24HourClock) "Hm" else "hm")
    private val timeWithSeconds = clockFormat(if (use24HourClock) "Hms" else "hms")

    private fun clockFormat(skeleton: String): DateTimeFormatter =
        DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(russian, skeleton), russian)

    fun time(time: Long, showSeconds: Boolean = false): String =
        Instant.ofEpochMilli(time).atZone(zone).format(if (showSeconds) timeWithSeconds else timeFormat)

    fun date(time: Long): String = localDay(time, zone).format(fullDate)

    fun dateTime(time: Long, showSeconds: Boolean = false): String =
        "${date(time)}, ${time(time, showSeconds)}"
}

@Composable
internal fun russianQuantity(@PluralsRes resource: Int, quantity: Int): String {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val resources = remember(context, configuration) {
        val russianConfiguration = Configuration(configuration).apply { setLocale(russian) }
        context.createConfigurationContext(russianConfiguration).resources
    }
    return resources.getQuantityString(resource, quantity, quantity)
}
