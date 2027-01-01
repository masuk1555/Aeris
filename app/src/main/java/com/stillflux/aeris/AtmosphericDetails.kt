package com.stillflux.aeris

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.Duration
import java.time.LocalDateTime
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt


private val aqiBoundaries = listOf(0f, 50f, 100f, 150f, 200f, 300f, 500f)
private val aqiColours = listOf(
    Color(0xFF41A46D), Color(0xFFE0B839), Color(0xFFE58C3E),
    Color(0xFFD9565D), Color(0xFF9E75BA), Color(0xFF8D3E63)
)
private val uvBoundaries = listOf(0f, 3f, 6f, 8f, 11f, 12f)
private val uvColours = listOf(
    Color(0xFF41A46D), Color(0xFFE0B839), Color(0xFFE58C3E),
    Color(0xFFD9565D), Color(0xFF9E75BA)
)

private fun number(value: Double?): String = value?.let(::decimal) ?: "—"
private fun durationLabel(seconds: Long?): String =
    seconds?.let { "${it / 3600} h ${(it % 3600) / 60} min" } ?: "—"

private data class DaylightStatus(val fraction: Float?, val description: String)

private fun daylightStatus(
    now: LocalDateTime, sunrise: LocalDateTime?, sunset: LocalDateTime?
): DaylightStatus {
    if (sunrise == null || sunset == null || !sunset.isAfter(sunrise)) {
        return DaylightStatus(null, "Daylight times unavailable")
    }
    if (now.isBefore(sunrise)) return DaylightStatus(null, "Before sunrise")
    if (now.isAfter(sunset)) return DaylightStatus(null, "After sunset")
    val total = Duration.between(sunrise, sunset).seconds
    if (total <= 0) return DaylightStatus(null, "Daylight times unavailable")
    val fraction = (Duration.between(sunrise, now).seconds.toFloat() / total.toFloat()).coerceIn(0f, 1f)
    return DaylightStatus(fraction, "${(fraction * 100).roundToInt()}% of daylight elapsed")
}

/** Each item remains independently lazy; there is no continuous animation or polling. */
internal fun LazyListScope.atmosphericItems(snapshot: WeatherSnapshot) {
    val conditions = snapshot.conditions
    item(key = "conditions_air") { AirQualityPanel(conditions.airQuality) }
    item(key = "conditions_wind") { WindPanel(conditions) }
    item(key = "conditions_uv_humidity") {
        ConditionPair(
            left = { UvContent(conditions) },
            right = { HumidityContent(conditions) }
        )
    }
    item(key = "conditions_feels_visibility") {
        ConditionPair(
            left = { FeelsLikeContent(snapshot) },
            right = { VisibilityContent(conditions) }
        )
    }
    item(key = "conditions_precip_cloud") {
        ConditionPair(
            left = { PrecipitationContent(conditions) },
            right = { CloudContent(conditions) }
        )
    }
    item(key = "conditions_pressure") { PressurePanel(conditions) }
    item(key = "conditions_daylight") { DaylightPanel(conditions, snapshot.currentTime) }
    item(key = "conditions_moon") { MoonPanel(conditions.lunarCycleFraction) }
}

@Composable
private fun ConditionPair(
    left: @Composable ColumnScope.() -> Unit,
    right: @Composable ColumnScope.() -> Unit
) {
    val fontScale = LocalDensity.current.fontScale
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (fontScale > 1.20f || maxWidth < 318.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Panel { left() }
                Panel { right() }
            }
        } else {
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Panel(Modifier.weight(1f).fillMaxHeight()) { left() }
                Panel(Modifier.weight(1f).fillMaxHeight()) { right() }
            }
        }
    }
}

@Composable
private fun ConditionTitle(title: String, symbol: AerisSymbol) {
    AerisHeading(symbol, title, compact = true)
}

@Composable
private fun MetricValue(value: String, unit: String = "", large: Boolean = false) {
    val cs = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(value, fontSize = if (large) 36.sp else 28.sp,
            fontWeight = FontWeight.SemiBold, color = cs.onSurface,
            letterSpacing = (-0.7).sp)
        if (unit.isNotEmpty() && value != "—") {
            Text(unit, style = MaterialTheme.typography.labelMedium,
                color = cs.onSurfaceVariant, modifier = Modifier.padding(bottom = 4.dp))
        }
    }
}

@Composable
private fun Detail(text: String) {
    Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun AirQualityPanel(air: AirQualityReading) {
    val preferences = LocalWeatherPreferences.current
    Panel {
        ConditionTitle("Air quality", AerisSymbol.AIR)
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                MetricValue(air.aqi?.toString() ?: "—", "US AQI", large = true)
                Text(air.aqi?.let(::aqiCategory) ?: "AQI unavailable",
                    fontWeight = FontWeight.Medium, style = MaterialTheme.typography.bodyMedium)
            }
        }
        if (air.aqi != null) {
            Spacer(Modifier.height(14.dp))
            BandedScale(air.aqi.toFloat(), aqiBoundaries, aqiColours, "0", "500+")
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            Column(Modifier.weight(1f)) {
                Detail("PM2.5")
                MetricValue(number(air.pm25), "µg/m³")
            }
            Column(Modifier.weight(1f)) {
                Detail("PM10")
                MetricValue(number(air.pm10), "µg/m³")
            }
        }
        Spacer(Modifier.height(8.dp))
        Detail(if (air.localTime != null) "CAMS ENSEMBLE · ${air.localTime.format(preferences.formatter("d MMM, "))}"
            else "CAMS ENSEMBLE · time unavailable")
    }
}

/** Linear, labelled AQI/UV scale; values outside the shown range are not truncated in text. */
@Composable
private fun BandedScale(
    value: Float,
    boundaries: List<Float>,
    colours: List<Color>,
    minLabel: String,
    maxLabel: String
) {
    val cs = MaterialTheme.colorScheme
    val maximum = boundaries.last()
    val minimum = boundaries.first()
    Column {
        Canvas(Modifier.fillMaxWidth().height(20.dp)) {
            val left = 6.dp.toPx().coerceAtMost(size.width / 4f)
            val span = (size.width - left * 2).coerceAtLeast(1f)
            val barHeight = 7.dp.toPx()
            val top = (size.height - barHeight) / 2f
            fun x(v: Float) = left + ((v - minimum) / (maximum - minimum)).coerceIn(0f, 1f) * span
            boundaries.zipWithNext().forEachIndexed { i, (a, b) ->
                val start = x(a)
                val width = (x(b) - start - 1.dp.toPx()).coerceAtLeast(0f)
                if (width > 0f) drawRoundRect(colours[i],
                    Offset(start, top), Size(width, barHeight), CornerRadius(2.dp.toPx()))
            }
            val marker = Offset(x(value), size.height / 2f)
            drawCircle(cs.surface, 6.dp.toPx(), marker)
            drawCircle(cs.onSurface, 4.3.dp.toPx(), marker)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(minLabel, style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
            Text(maxLabel, style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
        }
    }
}

@Composable
private fun PercentageBar(value: Int?, colour: Color) {
    val cs = MaterialTheme.colorScheme
    Canvas(Modifier.fillMaxWidth().height(8.dp)) {
        val radius = CornerRadius(size.height / 2)
        drawRoundRect(cs.surfaceVariant, cornerRadius = radius)
        if (value != null && value > 0) {
            drawRoundRect(colour, size = Size(size.width * (value.coerceIn(0, 100) / 100f), size.height),
                cornerRadius = radius)
        }
    }
}

@Composable
private fun UvContent(c: AtmosphericConditions) {
    // Use the same one-decimal value for the displayed number, band and category.
    val uv = c.uvIndex?.let { (it * 10.0).roundToInt() / 10.0 }
    ConditionTitle("UV index", AerisSymbol.UV)
    Spacer(Modifier.height(8.dp))
    MetricValue(number(uv))
    Text(uv?.let(::uvCategory) ?: "Unavailable",
        style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
    if (uv != null) {
        Spacer(Modifier.height(10.dp))
        BandedScale(uv.toFloat(), uvBoundaries, uvColours, "0", "12+")
    }
    Spacer(Modifier.height(8.dp))
    Detail("Today's peak: ${number(c.uvPeak)}")
}

@Composable
private fun HumidityContent(c: AtmosphericConditions) {
    val preferences = LocalWeatherPreferences.current
    ConditionTitle("Humidity", AerisSymbol.WATER)
    Spacer(Modifier.height(8.dp))
    MetricValue(percentText(c.humidity))
    Spacer(Modifier.height(8.dp))
    if (c.humidity != null) PercentageBar(c.humidity, MaterialTheme.colorScheme.primary)
    Spacer(Modifier.height(10.dp))
    Detail("Dew point: ${preferences.temp(c.dewPoint, full = true)}")
}

@Composable
private fun FeelsLikeContent(snapshot: WeatherSnapshot) {
    val preferences = LocalWeatherPreferences.current
    ConditionTitle("Feels like", AerisSymbol.TEMP)
    Spacer(Modifier.height(8.dp))
    MetricValue(preferences.temp(snapshot.feelsLike, full = true))
    Spacer(Modifier.height(7.dp))
    val difference = preferences.degrees(snapshot.feelsLike)?.minus((preferences.degrees(snapshot.temperature) ?: snapshot.temperature))
    Detail(when {
        difference == null -> "Apparent temperature unavailable"
        difference > 0 -> "${difference}° warmer than air temperature"
        difference < 0 -> "${-difference}° cooler than air temperature"
        else -> "Same as air temperature"
    })
}

@Composable
private fun VisibilityContent(c: AtmosphericConditions) {
    val preferences = LocalWeatherPreferences.current
    ConditionTitle("Visibility", AerisSymbol.EYE)
    Spacer(Modifier.height(8.dp))
    MetricValue(preferences.distance(c.visibilityKm), preferences.distanceUnit)
    Spacer(Modifier.height(7.dp))
    Detail("Horizontal viewing distance")
}

@Composable
private fun PrecipitationContent(c: AtmosphericConditions) {
    val preferences = LocalWeatherPreferences.current
    ConditionTitle("Precipitation", AerisSymbol.RAIN)
    Spacer(Modifier.height(8.dp))
    MetricValue(preferences.rainfall(c.precipitationTodayMm), preferences.rainUnit)
    Detail("Today’s forecast")
    Spacer(Modifier.height(9.dp))
    Detail("Tomorrow: ${preferences.rainfall(c.precipitationTomorrowMm)}${if (c.precipitationTomorrowMm != null) " ${preferences.rainUnit}" else ""}")
}

@Composable
private fun CloudContent(c: AtmosphericConditions) {
    ConditionTitle("Cloud cover", AerisSymbol.CLOUD)
    Spacer(Modifier.height(8.dp))
    MetricValue(percentText(c.cloudCover))
    Spacer(Modifier.height(8.dp))
    if (c.cloudCover != null) PercentageBar(c.cloudCover, MaterialTheme.colorScheme.secondary)
}

@Composable
private fun WindPanel(c: AtmosphericConditions) {
    Panel {
        ConditionTitle("Wind", AerisSymbol.WIND)
        Spacer(Modifier.height(9.dp))
        val fontScale = LocalDensity.current.fontScale
        if (fontScale > 1.2f) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                WindReadings(c)
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    WindCompass(c.windFromDegrees.takeUnless { c.windKmh == 0 })
                }
            }
        } else {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) { WindReadings(c) }
                WindCompass(c.windFromDegrees.takeUnless { c.windKmh == 0 })
            }
        }
    }
}

@Composable
private fun WindReadings(c: AtmosphericConditions) {
    val preferences = LocalWeatherPreferences.current
    val cs = MaterialTheme.colorScheme
    MetricValue(preferences.wind(c.windKmh), preferences.windUnit, large = true)
    Detail("Wind speed")
    Spacer(Modifier.height(10.dp))
    Text(c.gustKmh?.let { "${preferences.wind(it)} ${preferences.windUnit}" } ?: "—", fontWeight = FontWeight.SemiBold,
        style = MaterialTheme.typography.titleMedium)
    Detail("Gusts")
    Spacer(Modifier.height(10.dp))
    Text(if (c.windKmh == 0) "Calm"
        else c.windFromDegrees?.let { "From ${compass(it)} · ${it.roundToInt() % 360}°" }
            ?: "Direction unavailable", color = cs.onSurface, style = MaterialTheme.typography.bodyMedium)
}

/** The dot marks the source bearing, the arrow points downwind. */
@Composable
private fun WindCompass(degrees: Double?) {
    val cs = MaterialTheme.colorScheme
    Box(Modifier.size(126.dp)) {
        Canvas(Modifier.fillMaxSize()) {
            val centre = this.center
            val radius = size.minDimension / 2f - 20.dp.toPx()
            if (radius <= 0f) return@Canvas
            drawCircle(cs.surfaceVariant, radius, centre)
            drawCircle(cs.outlineVariant, radius, centre, style = Stroke(1.dp.toPx()))
            for (i in 0 until 16) {
                val angle = i * 2.0 * PI / 16
                val u = Offset(sin(angle).toFloat(), -cos(angle).toFloat())
                val inner = radius - if (i % 4 == 0) 8.dp.toPx() else 4.dp.toPx()
                drawLine(cs.outline, centre + u * inner, centre + u * radius,
                    strokeWidth = 1.dp.toPx(), cap = StrokeCap.Round)
            }
            if (degrees != null) {
                val rad = degrees * PI / 180.0
                val from = Offset(sin(rad).toFloat(), -cos(rad).toFloat())
                val flow = from * -1f
                val perpendicular = Offset(-flow.y, flow.x)
                val start = centre + from * radius * 0.76f
                val tip = centre + flow * radius * 0.57f
                drawLine(cs.primary, start, tip, 3.dp.toPx(), cap = StrokeCap.Round)
                val back = tip - flow * 10.dp.toPx()
                drawLine(cs.primary, tip, back + perpendicular * 6.dp.toPx(), 3.dp.toPx(), cap = StrokeCap.Round)
                drawLine(cs.primary, tip, back - perpendicular * 6.dp.toPx(), 3.dp.toPx(), cap = StrokeCap.Round)
                drawCircle(cs.primary, 4.dp.toPx(), centre + from * radius)
            }
        }
        Text("N", modifier = Modifier.align(Alignment.TopCenter), style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
        Text("E", modifier = Modifier.align(Alignment.CenterEnd), style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
        Text("S", modifier = Modifier.align(Alignment.BottomCenter), style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
        Text("W", modifier = Modifier.align(Alignment.CenterStart), style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
    }
}

@Composable
private fun PressurePanel(c: AtmosphericConditions) {
    val preferences = LocalWeatherPreferences.current
    val points = c.pressureForecast
    val available = points.mapNotNull { it.hPa }
    val hasForecast = points.drop(1).any { it.hPa != null } && available.size >= 2
    Panel {
        ConditionTitle("Pressure", AerisSymbol.GAUGE)
        Spacer(Modifier.height(8.dp))
        MetricValue(preferences.pressure(c.pressureHpa), preferences.pressureUnit, large = true)
        Detail("Mean sea-level pressure")
        Spacer(Modifier.height(12.dp))
        if (hasForecast) {
            Text("Next 12 hours", fontWeight = FontWeight.Medium, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(7.dp))
            PressureGraph(points)
            Spacer(Modifier.height(3.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Detail(preferences.time(points.first().localTime))
                Detail(preferences.time(points.last().localTime))
            }
            Spacer(Modifier.height(6.dp))
            Detail("Model range: ${preferences.pressure(available.minOrNull())}–${preferences.pressure(available.maxOrNull())} ${preferences.pressureUnit}")
        } else {
            Detail("Hourly pressure forecast unavailable")
        }
    }
}

@Composable
private fun PressureGraph(points: List<PressureReading>) {
    val cs = MaterialTheme.colorScheme
    val available = points.mapNotNull { it.hPa }
    if (available.size < 2) return
    val lo = available.minOrNull()!! - 0.5
    val hi = available.maxOrNull()!! + 0.5
    val fractions = remember(points) {
        val offsets = points.map { Duration.between(points.first().localTime, it.localTime).toMinutes() }
        if (offsets.last() > 0 && offsets.zipWithNext().all { (a, b) -> b > a })
            offsets.map { it.toFloat() / offsets.last().toFloat() }
        else points.indices.map { it.toFloat() / points.lastIndex.coerceAtLeast(1) }
    }
    Canvas(Modifier.fillMaxWidth().height(76.dp)) {
        val inset = 5.dp.toPx()
        val usableWidth = (size.width - 2 * inset).coerceAtLeast(1f)
        val usableHeight = (size.height - 2 * inset).coerceAtLeast(1f)
        fun x(i: Int) = inset + fractions[i] * usableWidth
        fun y(value: Double) = inset + ((hi - value) / (hi - lo)).toFloat() * usableHeight
        for (fraction in listOf(0f, 0.5f, 1f)) {
            val yy = inset + usableHeight * fraction
            drawLine(cs.outlineVariant, Offset(inset, yy), Offset(size.width - inset, yy))
        }
        for (i in 0 until points.lastIndex) {
            val a = points[i].hPa
            val b = points[i + 1].hPa
            if (a != null && b != null) drawLine(cs.primary,
                Offset(x(i), y(a)), Offset(x(i + 1), y(b)),
                strokeWidth = 2.5.dp.toPx(), cap = StrokeCap.Round)
        }
        points.forEachIndexed { i, point ->
            point.hPa?.let { drawCircle(cs.primary, 2.dp.toPx(), Offset(x(i), y(it))) }
        }
    }
}

@Composable
private fun DaylightPanel(c: AtmosphericConditions, modelTime: LocalDateTime) {
    val preferences = LocalWeatherPreferences.current
    val status = remember(modelTime, c.sunrise, c.sunset) { daylightStatus(modelTime, c.sunrise, c.sunset) }
    Panel {
        ConditionTitle("Daylight", AerisSymbol.SUN)
        Spacer(Modifier.height(13.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Column {
                AerisDetail(AerisSymbol.SUNRISE, "Sunrise")
                MetricValue(preferences.time(c.sunrise).substringBefore(" "), preferences.time(c.sunrise).substringAfter(" ", ""))
            }
            Column(horizontalAlignment = Alignment.End) {
                AerisDetail(AerisSymbol.SUNSET, "Sunset")
                MetricValue(preferences.time(c.sunset).substringBefore(" "), preferences.time(c.sunset).substringAfter(" ", ""))
            }
        }
        if (c.sunrise != null && c.sunset != null && c.sunset.isAfter(c.sunrise)) {
            Spacer(Modifier.height(8.dp))
            DaylightArc(status.fraction)
        }
        Spacer(Modifier.height(7.dp))
        Text(durationLabel(c.daylightSeconds), fontWeight = FontWeight.Medium,
            style = MaterialTheme.typography.titleMedium)
        Detail("Daylight duration · ${status.description}")
    }
}

/** A schematic timeline of daylight, not a solar-elevation or compass measurement. */
@Composable
private fun DaylightArc(fraction: Float?) {
    val cs = MaterialTheme.colorScheme
    val gold = if (cs.surface.luminance() < 0.3f) Color(0xFFFFCB75) else Color(0xFFAE752D)
    Canvas(Modifier.fillMaxWidth().height(70.dp)) {
        val inset = 9.dp.toPx()
        val span = (size.width - inset * 2).coerceAtLeast(1f)
        val horizon = size.height - inset
        val rise = (horizon - inset).coerceAtLeast(1f)
        fun x(t: Float) = inset + t * span
        fun y(t: Float) = horizon - sin(t * PI).toFloat() * rise
        val arc = Path().apply {
            moveTo(x(0f), y(0f))
            for (i in 1..64) {
                val t = i / 64f
                lineTo(x(t), y(t))
            }
        }
        val area = Path().apply {
            moveTo(x(0f), horizon)
            for (i in 1..64) {
                val t = i / 64f
                lineTo(x(t), y(t))
            }
            lineTo(x(1f), horizon)
            close()
        }
        drawPath(area, gold.copy(alpha = 0.10f))
        drawLine(cs.outlineVariant, Offset(inset, horizon), Offset(size.width - inset, horizon), 1.dp.toPx())
        drawPath(arc, gold, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round))
        // No marker before sunrise or after sunset: avoid a false position.
        fraction?.let {
            val centre = Offset(x(it), y(it))
            drawCircle(cs.surface, 7.dp.toPx(), centre)
            drawCircle(gold, 5.dp.toPx(), centre)
        }
    }
}

@Composable
private fun MoonPanel(phase: Double) {
    val illuminated = ((1.0 - cos(phase * 2.0 * PI)) * 50).roundToInt().coerceIn(0, 100)
    Panel {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(Modifier.weight(1f)) {
                ConditionTitle("Moon", AerisSymbol.MOON)
                Spacer(Modifier.height(8.dp))
                Text(moonPhase(phase), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(5.dp))
                Text("$illuminated% illuminated", style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(5.dp))
                Detail("Estimated phase · schematic")
            }
            MoonDisc(phase)
        }
    }
}

@Composable
private fun MoonDisc(phase: Double) {
    val cs = MaterialTheme.colorScheme
    Canvas(Modifier.size(86.dp)) {
        val centre = this.center
        val radius = size.minDimension * 0.43f
        val angle = phase * 2.0 * PI
        val terminator = cos(angle).toFloat()
        val waxing = phase <= 0.5
        val shade = if (cs.surface.luminance() < 0.3f) Color(0xFF334654) else Color(0xFFB0BAC3)
        val light = if (cs.surface.luminance() < 0.3f) Color(0xFFF1E4C3) else Color(0xFFFFF1D3)
        drawCircle(shade, radius, centre)
        val lit = Path().apply {
            for (i in 0..64) {
                val yy = -radius + 2 * radius * i / 64f
                val extent = sqrt((radius * radius - yy * yy).coerceAtLeast(0f))
                val boundary = (if (waxing) terminator else -terminator) * extent
                if (i == 0) moveTo(centre.x + boundary, centre.y + yy)
                else lineTo(centre.x + boundary, centre.y + yy)
            }
            for (i in 64 downTo 0) {
                val yy = -radius + 2 * radius * i / 64f
                val extent = sqrt((radius * radius - yy * yy).coerceAtLeast(0f))
                lineTo(centre.x + (if (waxing) extent else -extent), centre.y + yy)
            }
            close()
        }
        drawPath(lit, light)
        drawCircle(cs.outlineVariant, radius, centre, style = Stroke(1.dp.toPx()))
    }
}
