package com.stillflux.aeris

import android.content.Context
import androidx.compose.runtime.staticCompositionLocalOf
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

internal enum class TemperatureUnit(val symbol: String) { CELSIUS("°C"), FAHRENHEIT("°F") }
internal enum class MeasurementUnit { METRIC, IMPERIAL }
internal enum class ClockFormat { H24, H12 }

/** Stored forecasts always retain the provider's canonical units and timestamps. */
internal data class WeatherPreferences(
    val temperature: TemperatureUnit = TemperatureUnit.CELSIUS,
    val measurements: MeasurementUnit = MeasurementUnit.METRIC,
    val clock: ClockFormat = ClockFormat.H24
) {
    val imperial get() = measurements == MeasurementUnit.IMPERIAL
    val clockPattern get() = if (clock == ClockFormat.H12) "h:mm a" else "HH:mm"
    val windUnit get() = if (imperial) "mph" else "km/h"
    val distanceUnit get() = if (imperial) "mi" else "km"
    val rainUnit get() = if (imperial) "in" else "mm"
    val pressureUnit get() = if (imperial) "inHg" else "hPa"

    fun degrees(celsius: Int?): Int? = celsius?.let {
        if (temperature == TemperatureUnit.FAHRENHEIT) (it * 1.8 + 32).roundToInt() else it
    }
    fun temp(value: Int?, full: Boolean = false): String =
        degrees(value)?.let { "$it" + if (full) temperature.symbol else "°" } ?: "—"

    fun wind(kmh: Int?): String = kmh?.let {
        (if (imperial) (it / 1.609344).roundToInt() else it).toString()
    } ?: "—"
    fun distance(km: Double?): String = format(km?.let { if (imperial) it / 1.609344 else it }, 1)
    fun rainfall(mm: Double?): String = format(mm?.let { if (imperial) it / 25.4 else it }, if (imperial) 2 else 1)
    fun pressure(hpa: Double?): String = format(hpa?.let { if (imperial) it / 33.8638866667 else it }, if (imperial) 2 else 1)

    private fun format(value: Double?, decimals: Int): String {
        if (value == null || !value.isFinite()) return "—"
        return String.format(Locale.UK, "%.${decimals}f", value).trimEnd('0').trimEnd('.')
    }

    fun formatter(prefix: String = "", suffix: String = ""): DateTimeFormatter =
        DateTimeFormatter.ofPattern(prefix + clockPattern + suffix, Locale.UK)
    fun time(value: LocalDateTime?, compact: Boolean = false): String {
        if (value == null) return "—"
        val pattern = if (compact && clock == ClockFormat.H12 && value.minute == 0) "h a" else clockPattern
        return value.format(DateTimeFormatter.ofPattern(pattern, Locale.UK))
    }
    fun updated(snapshot: WeatherSnapshot, details: Boolean = false): String {
        val zone = runCatching { ZoneId.of(snapshot.timeZone) }.getOrDefault(ZoneId.of("UTC"))
        return Instant.ofEpochMilli(snapshot.fetchedAtMillis).atZone(zone)
            .format(formatter("d MMM, ", if (details) " 'GMT'xxx" else " 'local'"))
    }
    fun modelTime(snapshot: WeatherSnapshot): String =
        snapshot.currentTime.format(formatter("d MMM, ", " 'local'"))
}

internal val LocalWeatherPreferences = staticCompositionLocalOf { WeatherPreferences() }

internal object WeatherPreferencesStore {
    private const val FILE = "aeris_visuals_v1"
    fun read(context: Context): WeatherPreferences {
        val p = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        return WeatherPreferences(
            temperature = runCatching { TemperatureUnit.valueOf(p.getString("temperature_unit", "CELSIUS") ?: "CELSIUS") }.getOrDefault(TemperatureUnit.CELSIUS),
            measurements = runCatching { MeasurementUnit.valueOf(p.getString("measurement_units", "METRIC") ?: "METRIC") }.getOrDefault(MeasurementUnit.METRIC),
            clock = runCatching { ClockFormat.valueOf(p.getString("clock_format", "H24") ?: "H24") }.getOrDefault(ClockFormat.H24)
        )
    }
    fun save(context: Context, value: WeatherPreferences) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
            .putString("temperature_unit", value.temperature.name)
            .putString("measurement_units", value.measurements.name)
            .putString("clock_format", value.clock.name)
            .apply()
    }
}
