package com.stillflux.aeris

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.Duration
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor

private enum class TrendPeriod(val label: String) { HOURLY("24 h"), DAILY("10 days") }
private enum class TrendMetric(val label: String) { TEMPERATURE("Temperature"), RAIN("Precip. chance") }

private data class TrendPoint(
    val tick: String,
    val title: String,
    val x: Float,
    val value: Int?,
    val lower: Int? = null
)

private data class TrendScale(val minimum: Int, val step: Int) {
    val maximum: Int get() = minimum + step * 4
    val ticks: List<Int> get() = (4 downTo 0).map { minimum + step * it }
    fun fraction(value: Int): Float =
        ((value.toDouble() - minimum) / (maximum - minimum)).toFloat().coerceIn(0f, 1f)
}

private val dayTitle = DateTimeFormatter.ofPattern("EEE, d MMM", Locale.UK)
private val dayTick = DateTimeFormatter.ofPattern("d MMM", Locale.UK)

private fun equalPosition(index: Int, count: Int): Float =
    if (count <= 1) 0.5f else index.toFloat() / (count - 1)

private fun trendPoints(
    snapshot: WeatherSnapshot,
    period: TrendPeriod,
    metric: TrendMetric,
    cached: Boolean,
    preferences: WeatherPreferences
): List<TrendPoint> {
    if (period == TrendPeriod.DAILY) {
        return snapshot.days.mapIndexed { i, day ->
            TrendPoint(
                tick = day.date.format(dayTick),
                title = day.date.format(dayTitle),
                x = equalPosition(i, snapshot.days.size),
                value = if (metric == TrendMetric.TEMPERATURE) preferences.degrees(day.high) else day.rain,
                lower = if (metric == TrendMetric.TEMPERATURE) preferences.degrees(day.low) else null
            )
        }
    }
    val hours = snapshot.hours
    if (hours.isEmpty()) return emptyList()
    // Place observations by forecast-local time, including the partial first hour.
    // If a time-zone transition creates non-increasing local timestamps, use the
    // ordered forecast samples instead of reversing or overlapping the axis.
    val offsets = hours.map { Duration.between(hours.first().localTime, it.localTime).toMinutes() }
    val ordered = offsets.size > 1 && offsets.last() > 0L &&
        offsets.zipWithNext().all { (a, b) -> b > a }
    return hours.mapIndexed { i, hour ->
        TrendPoint(
            tick = if (i == 0 && hour.time == "Now") {
                if (cached) "Saved" else "Now"
            } else preferences.time(hour.localTime, compact = true),
            title = hour.localTime.format(preferences.formatter("EEE, d MMM · ")),
            x = if (ordered) offsets[i].toFloat() / offsets.last().toFloat() else equalPosition(i, hours.size),
            value = if (metric == TrendMetric.TEMPERATURE) preferences.degrees(hour.temp) else hour.rain
        )
    }
}

private fun temperatureScale(points: List<TrendPoint>): TrendScale {
    val values = points.flatMap { listOfNotNull(it.value, it.lower) }
    if (values.isEmpty()) return TrendScale(0, 5)
    val low = values.minOrNull()!! - 1
    val high = values.maxOrNull()!! + 1
    // Four evenly spaced intervals, with an integer scale that also handles
    // negative temperatures and constant forecasts.
    val steps = listOf(1, 2, 3, 5, 10, 15, 20, 25, 50, 100, 250, 500)
    for (step in steps) {
        val bottom = (floor(low.toDouble() / step) * step).toInt()
        if (bottom + step * 4 >= high) return TrendScale(bottom, step)
    }
    // Defensive fallback for any unexpected out-of-domain numeric data.
    val step = ((high.toLong() - low.toLong() + 3) / 4).coerceAtMost(500_000_000L).toInt().coerceAtLeast(1)
    return TrendScale(low, step)
}

private fun nearestPoint(points: List<TrendPoint>, x: Float, width: Float, inset: Float): Int {
    val fraction = ((x - inset) / (width - 2 * inset).coerceAtLeast(1f)).coerceIn(0f, 1f)
    return points.indices.minByOrNull { abs(points[it].x - fraction) } ?: 0
}

/** Uses only existing forecast data and native Compose drawing APIs. */
@Composable
internal fun ForecastTrends(snapshot: WeatherSnapshot, isCached: Boolean) {
    val preferences = LocalWeatherPreferences.current
    var periodName by rememberSaveable { mutableStateOf(TrendPeriod.HOURLY.name) }
    var metricName by rememberSaveable { mutableStateOf(TrendMetric.TEMPERATURE.name) }
    val period = TrendPeriod.valueOf(periodName)
    val metric = TrendMetric.valueOf(metricName)
    val points = remember(snapshot, period, metric, isCached, preferences) {
        trendPoints(snapshot, period, metric, isCached, preferences)
    }
    val firstAvailable = points.indexOfFirst { it.value != null || it.lower != null }.coerceAtLeast(0)
    var selection by rememberSaveable(
        snapshot.city, snapshot.currentTime.toString(), periodName, metricName
    ) { mutableIntStateOf(firstAvailable) }
    val selected = selection.coerceIn(0, (points.size - 1).coerceAtLeast(0))
    val point = points.getOrNull(selected)
    val scale = remember(points, metric) {
        if (metric == TrendMetric.RAIN) TrendScale(0, 25) else temperatureScale(points)
    }
    val cs = MaterialTheme.colorScheme
    val dark = cs.surface.luminance() < 0.3f
    val warm = if (dark) Color(0xFFFFC47A) else Color(0xFFAB621E)
    val cool = if (dark) Color(0xFF86D6D0) else Color(0xFF237C80)
    val rain = cs.primary

    Panel {
        AerisHeading(AerisSymbol.CHART, "Forecast trends")
        Spacer(Modifier.height(12.dp))
        TrendOptions("Forecast period", TrendPeriod.entries.map { it.label }, period.ordinal) {
            periodName = TrendPeriod.entries[it].name
        }
        Spacer(Modifier.height(7.dp))
        TrendOptions("Weather metric", TrendMetric.entries.map { it.label }, metric.ordinal,
            symbols = listOf(AerisSymbol.TEMP, AerisSymbol.WATER)) {
            metricName = TrendMetric.entries[it].name
        }
        Spacer(Modifier.height(14.dp))
        if (point == null || points.none { it.value != null || it.lower != null }) {
            Text("No data available for this chart.", style = MaterialTheme.typography.bodyMedium,
                color = cs.onSurfaceVariant, modifier = Modifier.padding(vertical = 16.dp))
        } else {
            Column(Modifier.fillMaxWidth()) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(point.title, modifier = Modifier.weight(1f), color = cs.onSurfaceVariant,
                        style = MaterialTheme.typography.labelMedium)
                    AerisAction(AerisSymbol.PREVIOUS, "Previous forecast reading",
                        onClick = { selection = selected - 1 }, enabled = selected > 0)
                    AerisAction(AerisSymbol.NEXT, "Next forecast reading",
                        onClick = { selection = selected + 1 }, enabled = selected < points.lastIndex)
                }
                Column {
                    if (metric == TrendMetric.TEMPERATURE && period == TrendPeriod.DAILY) {
                        Row(horizontalArrangement = Arrangement.spacedBy(14.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Column {
                                AerisDetail(AerisSymbol.HIGH, "High", warm)
                                Text(tempText(point.value), fontSize = 26.sp, fontWeight = FontWeight.SemiBold, color = cs.onSurface)
                            }
                            Column {
                                AerisDetail(AerisSymbol.LOW, "Low", cool)
                                Text(tempText(point.lower), fontSize = 26.sp, fontWeight = FontWeight.SemiBold, color = cs.onSurface)
                            }
                        }
                    } else {
                        Text(if (metric == TrendMetric.RAIN) percentText(point.value) else tempText(point.value),
                            fontSize = 32.sp, fontWeight = FontWeight.SemiBold, color = cs.onSurface)
                    }
                }
            }
            Spacer(Modifier.height(9.dp))
            TrendPlot(
                points = points, scale = scale, metric = metric, daily = period == TrendPeriod.DAILY,
                selected = selected, onSelect = { selection = it }, main = if (metric == TrendMetric.RAIN) rain else warm,
                lower = cool
            )
            Spacer(Modifier.height(8.dp))
            if (metric == TrendMetric.RAIN && period == TrendPeriod.DAILY) {
                Text("Daily maximum hourly precipitation probability", color = cs.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall)
            } else if (metric == TrendMetric.RAIN) {
                Text("Hourly precipitation probability", color = cs.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall)
            } else {
                Text("${preferences.temperature.symbol} · Local forecast time · Tap or drag to explore", color = cs.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall)
            }
            if (isCached) Text("Saved forecast · ${preferences.updated(snapshot)}", color = cs.onSurfaceVariant,
                style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(top = 5.dp))
        }
    }
}

@Composable
private fun TrendOptions(label: String, options: List<String>, selected: Int,
    symbols: List<AerisSymbol>? = null, onSelect: (Int) -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(cs.surfaceVariant)
            .padding(4.dp).selectableGroup().semantics { contentDescription = label },
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        options.forEachIndexed { index, option ->
            val active = index == selected
            Box(
                Modifier.weight(1f).clip(RoundedCornerShape(12.dp))
                    .background(if (active) cs.primaryContainer else Color.Transparent)
                    .selectable(selected = active, role = Role.Tab, onClick = { onSelect(index) })
                    .heightIn(min = 48.dp).padding(horizontal = 5.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center
            ) {
                val tint = if (active) cs.onPrimaryContainer else cs.onSurfaceVariant
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    symbols?.getOrNull(index)?.let { AerisIcon(it, Modifier.size(17.dp), tint = tint) }
                    Text(option, style = MaterialTheme.typography.labelMedium,
                        color = tint, fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                        textAlign = TextAlign.Center)
                }
            }
        }
    }
}

@Composable
private fun TrendPlot(
    points: List<TrendPoint>,
    scale: TrendScale,
    metric: TrendMetric,
    daily: Boolean,
    selected: Int,
    onSelect: (Int) -> Unit,
    main: Color,
    lower: Color
) {
    if (points.isEmpty()) return
    val cs = MaterialTheme.colorScheme
    val unit = LocalWeatherPreferences.current.temperature.symbol
    val select by rememberUpdatedState(onSelect)
    val chosen = points[selected]
    fun displayReading(value: Int?): String = value?.let { "$it$unit" } ?: "—"
    val reading = if (metric == TrendMetric.RAIN) percentText(chosen.value)
        else if (daily) "High ${displayReading(chosen.value)}, Low ${displayReading(chosen.lower)}"
        else displayReading(chosen.value)
    val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val axisWidth = (48f * fontScale).dp
    val tickLineHeight = with(LocalDensity.current) { 18.sp.roundToPx().toDp() }
    val edge = 12.dp
    val plotHeight = maxOf(176.dp, tickLineHeight * 6)
    Column {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            Column(
                Modifier.width(axisWidth).height(plotHeight).padding(horizontal = 3.dp),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.End
            ) {
                scale.ticks.forEach { value ->
                    Text(if (metric == TrendMetric.RAIN) "$value%" else "$value°",
                        color = cs.onSurfaceVariant, fontSize = 13.sp, lineHeight = 18.sp, maxLines = 1)
                }
            }
            Canvas(
                Modifier.weight(1f).height(plotHeight)
                    .semantics {
                        contentDescription = "Interactive forecast graph"
                        stateDescription = "${chosen.title}: $reading"
                    }
                    .pointerInput(points) {
                        detectTapGestures { position ->
                            select(nearestPoint(points, position.x, size.width.toFloat(), edge.toPx()))
                        }
                    }
                    .pointerInput(points) {
                        detectHorizontalDragGestures(
                            onDragStart = { position ->
                                select(nearestPoint(points, position.x, size.width.toFloat(), edge.toPx()))
                            }
                        ) { change, _ ->
                            select(nearestPoint(points, change.position.x, size.width.toFloat(), edge.toPx()))
                        }
                    }
            ) {
                val inset = edge.toPx().coerceAtMost(size.width / 3f)
                val top = (tickLineHeight / 2).toPx()
                val bottom = (size.height - top).coerceAtLeast(top + 1f)
                val width = (size.width - 2 * inset).coerceAtLeast(1f)
                fun x(p: TrendPoint) = inset + width * p.x
                fun y(value: Int) = bottom - scale.fraction(value) * (bottom - top)
                val gridColor = cs.outlineVariant.copy(alpha = 0.75f)
                scale.ticks.forEach { tick ->
                    drawLine(gridColor, Offset(inset, y(tick)), Offset(size.width - inset, y(tick)), strokeWidth = 1.dp.toPx())
                }

                if (metric == TrendMetric.RAIN) {
                    val barWidth = (width / points.size * 0.58f).coerceIn(1.dp.toPx(), 16.dp.toPx())
                    points.forEachIndexed { index, p ->
                        p.value?.let { value ->
                            val colour = main.copy(alpha = if (index == selected) 1f else 0.52f)
                            val height = bottom - y(value)
                            // Zero is a known reading, not an unavailable value.
                            if (value == 0) {
                                drawLine(colour, Offset(x(p) - barWidth / 2, bottom),
                                    Offset(x(p) + barWidth / 2, bottom), strokeWidth = 1.5.dp.toPx(), cap = StrokeCap.Round)
                            } else {
                                drawRoundRect(colour, Offset(x(p) - barWidth / 2, y(value)),
                                    Size(barWidth, height.coerceAtLeast(1f)), CornerRadius(3.dp.toPx()))
                            }
                        }
                    }
                } else if (daily) {
                    // Only fill between days for which both high and low exist.
                    points.zipWithNext().forEach { (a, b) ->
                        val ah = a.value; val al = a.lower; val bh = b.value; val bl = b.lower
                        if (ah != null && al != null && bh != null && bl != null && ah >= al && bh >= bl) {
                            val band = Path().apply {
                                moveTo(x(a), y(ah)); lineTo(x(b), y(bh))
                                lineTo(x(b), y(bl)); lineTo(x(a), y(al)); close()
                            }
                            drawPath(band, main.copy(alpha = 0.10f))
                        }
                    }
                } else {
                    // Area segments never bridge missing model values.
                    points.zipWithNext().forEach { (a, b) ->
                        val av = a.value; val bv = b.value
                        if (av != null && bv != null) {
                            val area = Path().apply {
                                moveTo(x(a), bottom); lineTo(x(a), y(av))
                                lineTo(x(b), y(bv)); lineTo(x(b), bottom); close()
                            }
                            drawPath(area, Brush.verticalGradient(
                                listOf(main.copy(alpha = 0.24f), main.copy(alpha = 0.025f)),
                                startY = top, endY = bottom
                            ))
                        }
                    }
                }

                if (metric == TrendMetric.TEMPERATURE) {
                    fun drawSeries(color: Color, value: (TrendPoint) -> Int?) {
                        points.zipWithNext().forEach { (a, b) ->
                            val av = value(a); val bv = value(b)
                            if (av != null && bv != null) {
                                drawLine(color, Offset(x(a), y(av)), Offset(x(b), y(bv)),
                                    strokeWidth = 2.5.dp.toPx(), cap = StrokeCap.Round)
                            }
                        }
                        points.forEach { p ->
                            value(p)?.let { v ->
                                drawCircle(color, radius = if (daily) 2.7.dp.toPx() else 1.8.dp.toPx(),
                                    center = Offset(x(p), y(v)))
                            }
                        }
                    }
                    drawSeries(main) { it.value }
                    if (daily) drawSeries(lower) { it.lower }
                }

                val selectedX = x(chosen)
                drawLine(cs.onSurfaceVariant.copy(alpha = 0.60f), Offset(selectedX, top),
                    Offset(selectedX, bottom), strokeWidth = 1.dp.toPx())
                fun marker(value: Int?, color: Color) {
                    value?.let {
                        val center = Offset(selectedX, y(it))
                        drawCircle(cs.surface, 5.dp.toPx(), center)
                        drawCircle(color, 3.5.dp.toPx(), center)
                    }
                }
                marker(chosen.value, main)
                if (daily && metric == TrendMetric.TEMPERATURE) marker(chosen.lower, lower)
            }
        }

        // Choose fewer tick labels as available width shrinks or fonts grow.
        BoxWithConstraints(Modifier.fillMaxWidth().padding(start = axisWidth)
            .height(tickLineHeight + 8.dp)) {
            val wantedWidth = (65f * fontScale).dp
            val count = (maxWidth.value / wantedWidth.value).toInt().coerceIn(2, 4)
            val indices = if (points.size <= count) points.indices.toList()
                else (0 until count).map { it * points.lastIndex / (count - 1) }.distinct()
            val labelWidth = minOf(wantedWidth, maxWidth / indices.size.coerceAtLeast(1))
            val usableWidth = (maxWidth - edge * 2).coerceAtLeast(0.dp)
            indices.forEach { index ->
                val left = (edge + usableWidth * points[index].x - labelWidth / 2)
                    .coerceIn(0.dp, (maxWidth - labelWidth).coerceAtLeast(0.dp))
                Text(points[index].tick, modifier = Modifier.offset(x = left).width(labelWidth),
                    textAlign = TextAlign.Center, fontSize = 13.sp, lineHeight = 18.sp,
                    maxLines = 1, color = cs.onSurfaceVariant)
            }
        }
    }
}
