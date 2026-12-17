package com.example.babysleep

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.time.ZoneId
import kotlin.math.abs

private val periods = listOf(7, 30)

@Composable
internal fun AnalyticsScreen(
    timeline: SleepTimeline,
    now: Long,
    zone: ZoneId,
    period: Int,
    onPeriodChange: (Int) -> Unit,
) {
    val report = remember(timeline, now, zone, period) { sleepReport(timeline, period, now, zone) }
    var selected by rememberSaveable(period, report.days.last().date) { mutableIntStateOf(period - 1) }
    val day = report.days[selected]
    val colors = MaterialTheme.colorScheme

    LazyColumn(
        contentPadding = PaddingValues(start = 20.dp, top = 14.dp, end = 20.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                periods.forEachIndexed { index, days ->
                    SegmentedButton(
                        selected = days == period,
                        onClick = { onPeriodChange(days) },
                        shape = SegmentedButtonDefaults.itemShape(index, periods.size),
                    ) { Text(stringResource(R.string.report_period, days)) }
                }
            }
        }
        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = colors.surface),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        stringResource(R.string.report_daily),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        LegendItem(stringResource(R.string.report_sleep), colors.primary)
                        LegendItem(stringResource(R.string.report_awake), colors.onTertiaryContainer)
                    }
                    DayChart(report.days, selected) { selected = it }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(colors.background, RoundedCornerShape(12.dp))
                            .padding(start = 12.dp, end = 4.dp, bottom = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                day.date.dayLabel(),
                                modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.titleSmall,
                            )
                            IconButton(onClick = { selected -= 1 }, enabled = selected > 0) {
                                Icon(
                                    painterResource(R.drawable.ic_expand),
                                    stringResource(R.string.report_previous_day),
                                    Modifier.rotate(90f),
                                )
                            }
                            IconButton(onClick = { selected += 1 }, enabled = selected < period - 1) {
                                Icon(
                                    painterResource(R.drawable.ic_expand),
                                    stringResource(R.string.report_next_day),
                                    Modifier.rotate(-90f),
                                )
                            }
                        }
                        val coverage = day.sleep + day.awake
                        if (coverage > 0L) {
                            Text(
                                stringResource(
                                    R.string.report_day_totals,
                                    historyDuration(day.sleep),
                                    historyDuration(day.awake),
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                        val detail = when {
                            coverage == 0L -> R.string.report_no_data
                            !day.complete -> R.string.report_partial
                            else -> null
                        }
                        if (detail != null) {
                            Text(
                                stringResource(detail),
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
        item { ReportSummary(report) }
    }
}

@Composable
private fun LegendItem(label: String, color: Color) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(10.dp).background(color, CircleShape))
        Text(label, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun DayChart(days: List<DayTotals>, selected: Int, onSelect: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val scaleHours = if (days.any { it.length > 24 * HOUR_MS }) 28 else 24
    val scale = scaleHours * HOUR_MS
    val height = 144.dp
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(
                modifier = Modifier.height(height),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.End,
            ) {
                for (tick in 4 downTo 0) {
                    Text(
                        stringResource(R.string.chart_hours, tick * scaleHours / 4),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant,
                    )
                }
            }
            Canvas(
                modifier = Modifier.weight(1f).height(height).pointerInput(days.size) {
                    detectTapGestures { tap ->
                        val index = (tap.x / size.width * days.size).toInt()
                        onSelect(index.coerceIn(days.indices))
                    }
                },
            ) {
                val slot = size.width / days.size
                val chartTop = 6.dp.toPx()
                val chartBottom = size.height - chartTop
                val chartHeight = chartBottom - chartTop
                drawRect(
                    color = colors.secondaryContainer.copy(alpha = 0.65f),
                    topLeft = Offset(slot * selected, 0f),
                    size = Size(slot, size.height),
                )
                for (line in 0..4) {
                    val y = chartTop + chartHeight * line / 4f
                    drawLine(colors.outlineVariant, Offset(0f, y), Offset(size.width, y))
                }
                days.forEachIndexed { index, day ->
                    val width = slot * 0.68f
                    val x = slot * index + (slot - width) / 2f
                    val sleep = chartHeight * (day.sleep.toFloat() / scale).coerceIn(0f, 1f)
                    val awake = chartHeight * (day.awake.toFloat() / scale).coerceIn(0f, 1f - sleep / chartHeight)
                    val alpha = if (day.complete) 1f else 0.62f
                    drawRect(colors.primary.copy(alpha = alpha), Offset(x, chartBottom - sleep), Size(width, sleep))
                    drawRect(
                        colors.onTertiaryContainer.copy(alpha = alpha),
                        Offset(x, chartBottom - sleep - awake),
                        Size(width, awake),
                    )
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 29.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            for (index in listOf(0, days.size / 2, days.lastIndex)) {
                Text(days[index].date.shortLabel(), style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable
private fun ReportSummary(report: SleepReport) {
    val colors = MaterialTheme.colorScheme
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = colors.surface),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val averageSleep = report.averageSleep
            val averageAwake = report.averageAwake
            if (averageSleep != null && averageAwake != null) {
                Text(stringResource(R.string.report_average), style = MaterialTheme.typography.titleMedium)
                Text(
                    stringResource(
                        R.string.report_day_totals,
                        historyDuration(averageSleep),
                        historyDuration(averageAwake),
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    russianQuantity(R.plurals.report_complete_days, report.completeDays),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
            }
            Text(stringResource(R.string.report_observation), style = MaterialTheme.typography.titleMedium)
            val insight = report.insight
            Text(
                when {
                    insight != null -> stringResource(
                        when (insight.mode) {
                            SleepMode.ASLEEP -> if (insight.difference > 0) R.string.report_more_sleep
                            else R.string.report_less_sleep
                            SleepMode.AWAKE -> if (insight.difference > 0) R.string.report_more_awake
                            else R.string.report_less_awake
                        },
                        insight.date.shortLabel(),
                        historyDuration(abs(insight.difference)),
                        historyDuration(insight.typical),
                    )
                    report.completeDays < 4 -> stringResource(R.string.report_need_days)
                    else -> stringResource(R.string.report_no_outlier)
                },
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}
