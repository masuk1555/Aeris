package com.stillflux.aeris

import android.content.Context
import android.util.Log
import android.os.SystemClock
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Phase 6 weather engine. Network and disk methods must be called on Dispatchers.IO.
 * Locations are selected by the user; cache entries are isolated by location.
 * Open-Meteo's model-based weather and CAMS air quality are separate data sources.
 */
internal enum class Condition(val description: String) {
    SUN("Clear sky"), MOSTLY_CLEAR("Mainly clear"), PARTLY("Partly cloudy"),
    CLOUD("Overcast"), FOG("Fog"), DRIZZLE("Drizzle"), RAIN("Rain"),
    FREEZING_RAIN("Freezing precipitation"), SNOW("Snow"), THUNDER("Thunderstorm"),
    MOON("Clear night"), PARTLY_NIGHT("Partly cloudy night"), UNKNOWN("Conditions unavailable");

    companion object {
        fun fromWmo(code: Int?, isDay: Boolean = true): Condition = when (code) {
            0 -> if (isDay) SUN else MOON
            1 -> if (isDay) MOSTLY_CLEAR else PARTLY_NIGHT
            2 -> if (isDay) PARTLY else PARTLY_NIGHT
            3 -> CLOUD
            45, 48 -> FOG
            51, 53, 55 -> DRIZZLE
            56, 57, 66, 67 -> FREEZING_RAIN
            61, 63, 65, 80, 81, 82 -> RAIN
            71, 73, 75, 77, 85, 86 -> SNOW
            95, 96, 99 -> THUNDER
            else -> UNKNOWN
        }
    }
}

internal data class Hour(
    val time: String, val temp: Int?, val condition: Condition, val rain: Int?,
    val localTime: LocalDateTime
)
internal data class Day(
    val name: String, val condition: Condition, val low: Int?, val high: Int?, val rain: Int?,
    val date: LocalDate
)
internal data class PressureReading(val localTime: LocalDateTime, val hPa: Double?)
internal data class AirQualityReading(
    val aqi: Int?,
    val pm25: Double?,
    val pm10: Double?,
    val localTime: LocalDateTime?
)
internal data class AtmosphericConditions(
    val humidity: Int?,
    val dewPoint: Int?,
    val windKmh: Int?,
    val gustKmh: Int?,
    val windFromDegrees: Double?,
    val uvIndex: Double?,
    val uvPeak: Double?,
    val airQuality: AirQualityReading,
    val visibilityKm: Double?,
    val pressureHpa: Double?,
    val pressureForecast: List<PressureReading>,
    val precipitationTodayMm: Double?,
    val precipitationTomorrowMm: Double?,
    val cloudCover: Int?,
    val sunrise: LocalDateTime?,
    val sunset: LocalDateTime?,
    val daylightSeconds: Long?,
    val lunarCycleFraction: Double
)

internal data class WeatherSnapshot(
    val city: String,
    val country: String,
    val timeZone: String,
    val currentTime: LocalDateTime,
    val fetchedAtMillis: Long,
    val temperature: Int,
    val feelsLike: Int?,
    val condition: Condition,
    val isDay: Boolean,
    val high: Int?,
    val low: Int?,
    val hours: List<Hour>,
    val days: List<Day>,
    val conditions: AtmosphericConditions
) {
    // Display the recorded fetch instant in the forecast location's time zone,
    // not the phone's zone. This is a timestamp, not a running clock.
    private val forecastZone: ZoneId
        get() = runCatching { ZoneId.of(timeZone) }.getOrDefault(ZoneId.of("UTC"))

    val updatedLabel: String
        get() = Instant.ofEpochMilli(fetchedAtMillis).atZone(forecastZone)
            .format(DateTimeFormatter.ofPattern("d MMM, HH:mm 'local'", Locale.UK))

    val updatedTimeLabel: String
        get() = Instant.ofEpochMilli(fetchedAtMillis).atZone(forecastZone)
            .format(DateTimeFormatter.ofPattern("d MMM, HH:mm 'GMT'xxx", Locale.UK))

    // Preserve the provider's local calendar reading, including any DST overlap.
    // The selected forecast zone is shown separately in the details dialog.
    val modelTimeLabel: String
        get() = currentTime.format(DateTimeFormatter.ofPattern("d MMM, HH:mm 'local'", Locale.UK))
}

internal fun tempText(value: Int?) = value?.let { "$it°" } ?: "—"
internal fun percentText(value: Int?) = value?.let { "$it%" } ?: "—"

internal class WeatherEngine(context: Context) {
    private val app = context.applicationContext
    private val storage = app.getSharedPreferences("aeris_weather_v1", Context.MODE_PRIVATE)

    companion object {
        private val HOUR_LABEL = DateTimeFormatter.ofPattern("HH:mm", Locale.UK)
        private val DAY_LABEL = DateTimeFormatter.ofPattern("EEE", Locale.UK)
        private const val FORECAST = "https://api.open-meteo.com/v1/forecast"
        private const val AIR = "https://air-quality-api.open-meteo.com/v1/air-quality"
        const val FRESH_FOR_MS = 15 * 60 * 1000L
        const val REFRESH_COOLDOWN_MS = 30 * 1000L
        // Fixed stripes avoid an ever-growing mutex map as cities are added/removed.
        // The logical device area always uses the same stripe, even after moving.
        private val fetchLocks = Array(32) { Mutex() }
        private const val MAX_DECODED = 8
        private const val MAX_ATTEMPTS = 32
        private val cacheGuard = Any()
        private data class Decoded(
            val location: WeatherLocation,
            val forecastRaw: String,
            val airRaw: String?,
            val fetched: Long,
            val snapshot: WeatherSnapshot
        )
        private val decoded = LinkedHashMap<String, Decoded>(MAX_DECODED, 0.75f, true)
        private val attempts = LinkedHashMap<String, Long>(MAX_ATTEMPTS, 0.75f, true)
        // Only entries for active network calls. A clear invalidates their writes.
        private val writeTickets = mutableMapOf<String, Any>()

        private fun <V> putBounded(map: LinkedHashMap<String, V>, key: String, value: V, size: Int) {
            map[key] = value
            while (map.size > size) map.remove(map.keys.first())
        }
    }

    private fun suffix(location: WeatherLocation): String =
        if (location == WeatherLocation.DHAKA) "" else "_${location.cacheKey}"

    fun readCache(location: WeatherLocation): WeatherSnapshot? = synchronized(cacheGuard) {
        runCatching {
            val suffix = suffix(location)
            val forecast = storage.getString("forecast$suffix", null) ?: return@synchronized null
            val fetched = storage.getLong("fetched$suffix", 0L)
            if (fetched <= 0L) return@synchronized null
            val air = storage.getString("air$suffix", null)
            val existing = decoded[suffix]
            if (existing != null && existing.location == location && existing.fetched == fetched &&
                existing.forecastRaw == forecast && existing.airRaw == air) {
                return@synchronized existing.snapshot
            }
            val snapshot = parse(location, JSONObject(forecast), air?.let { JSONObject(it) }, fetched)
            putBounded(decoded, suffix, Decoded(location, forecast, air, fetched, snapshot), MAX_DECODED)
            Log.d("AerisPerf", "Decoded cached forecast; retained=${decoded.size}")
            snapshot
        }.getOrNull()
    }

    fun clearCache(location: WeatherLocation) = synchronized(cacheGuard) {
        val suffix = suffix(location)
        decoded.remove(suffix)
        attempts.remove(suffix)
        writeTickets.remove(suffix)
        storage.edit().remove("forecast$suffix").remove("air$suffix").remove("fetched$suffix").apply()
    }

    /** Remove every persisted and decoded device-area forecast, including legacy entries. */
    fun clearDeviceAreaCache() {
        synchronized(cacheGuard) {
            val prefix = "_${WeatherLocation.CURRENT_AREA_ID}_"
            val editor = storage.edit()
            storage.all.keys.filter { key ->
                listOf("forecast", "air", "fetched").any { key.startsWith(it + prefix) }
            }.forEach { editor.remove(it) }
            editor.apply()
            decoded.keys.removeAll { it.startsWith(prefix) }
            attempts.keys.removeAll { it.startsWith(prefix) }
            writeTickets.keys.removeAll { it.startsWith(prefix) }
        }
    }

    // A queued refresh may have resolved a place just before it was removed.
    private fun locationStillSelected(location: WeatherLocation): Boolean {
        val store = LocationStore(app)
        return if (location.id == WeatherLocation.CURRENT_AREA_ID) {
            store.currentArea()?.cacheKey == location.cacheKey
        } else {
            store.saved().any { it.cacheKey == location.cacheKey }
        }
    }

    private fun checkLocation(location: WeatherLocation) {
        if (!locationStillSelected(location)) throw IOException("Location changed or was removed")
    }

    @Throws(IOException::class)
    suspend fun fetch(location: WeatherLocation, force: Boolean = false): WeatherSnapshot =
        fetchLocks[location.id.hashCode() and 31].withLock {
            currentCoroutineContext().ensureActive()
            checkLocation(location)
            // Recheck freshness *inside* the shared lock so simultaneous app and
            // widget requests don't fetch a city twice.
            val cached = readCache(location)
            val age = cached?.let { System.currentTimeMillis() - it.fetchedAtMillis }
            val limit = if (force) REFRESH_COOLDOWN_MS else FRESH_FOR_MS
            if (cached != null && age != null && age in 0L until limit) {
                Log.d("AerisPerf", "Refresh reused fresh cache; manual=$force")
                return@withLock cached
            }
            val suffix = suffix(location)
            val ticket = Any()
            synchronized(cacheGuard) {
                val now = SystemClock.elapsedRealtime()
                val previous = attempts[suffix]
                if (previous != null && now - previous in 0L until REFRESH_COOLDOWN_MS) {
                    // Throttle across the app and widgets even after a failed
                    // or cancelled request, without pretending it succeeded.
                    Log.d("AerisPerf", "Shared refresh cooldown")
                    throw IOException("A recent refresh attempt is cooling down")
                }
                putBounded(attempts, suffix, now, MAX_ATTEMPTS)
                writeTickets[suffix] = ticket
            }
            try {
                currentCoroutineContext().ensureActive()
                Log.d("AerisPerf", "Forecast network request; manual=$force")
                fetchUncached(location, ticket)
            } finally {
                synchronized(cacheGuard) {
                    if (writeTickets[suffix] === ticket) writeTickets.remove(suffix)
                }
            }
        }

    private suspend fun fetchUncached(location: WeatherLocation, ticket: Any): WeatherSnapshot {
        val suffix = suffix(location)
        val coords = "latitude=${location.latitude}&longitude=${location.longitude}"
        val current = "temperature_2m,relative_humidity_2m,apparent_temperature,is_day,weather_code," +
            "cloud_cover,pressure_msl,wind_speed_10m,wind_direction_10m,wind_gusts_10m"
        val hourly = "temperature_2m,precipitation_probability,weather_code,is_day,dew_point_2m,visibility,uv_index,pressure_msl"
        val daily = "weather_code,temperature_2m_max,temperature_2m_min,sunrise,sunset,precipitation_sum,precipitation_probability_max,uv_index_max,daylight_duration"
        val forecastUrl = "$FORECAST?$coords&current=$current&hourly=$hourly&daily=$daily" +
            "&forecast_days=10&timezone=auto&temperature_unit=celsius&wind_speed_unit=kmh&precipitation_unit=mm"
        checkLocation(location)
        val forecastRaw = OpenMeteoHttp.getJson(forecastUrl)
        val forecast = JSONObject(forecastRaw)
        currentCoroutineContext().ensureActive()
        // Parse/validate once before the independent AQI call. Merge the air
        // reading into the immutable snapshot instead of decoding weather twice.
        val weather = parse(location, forecast, null, System.currentTimeMillis())
        currentCoroutineContext().ensureActive()
        checkLocation(location)
        val airRaw = try {
            OpenMeteoHttp.getJson("$AIR?$coords&current=us_aqi,pm2_5,pm10&timezone=auto&forecast_days=1")
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            Log.w("AerisWeather", "Air quality update failed: ${failure.javaClass.simpleName}")
            null
        }
        val airJson = airRaw?.let { runCatching { JSONObject(it) }.getOrNull() }
        val fetched = System.currentTimeMillis()
        val snapshot = weather.copy(fetchedAtMillis = fetched,
            conditions = weather.conditions.copy(airQuality = parseAir(airJson)))
        currentCoroutineContext().ensureActive()
        val validAirRaw = if (airJson != null) airRaw else null
        // Publish disk and decoded-cache entries together. A city removed or
        // replaced while the network was busy must not repopulate its cache.
        synchronized(cacheGuard) {
            if (!locationStillSelected(location)) throw IOException("Location changed or was removed")
            if (writeTickets[suffix] === ticket) {
                storage.edit()
                    .putString("forecast$suffix", forecastRaw)
                    .putString("air$suffix", validAirRaw)
                    .putLong("fetched$suffix", fetched)
                    .apply()
                putBounded(decoded, suffix,
                    Decoded(location, forecastRaw, validAirRaw, fetched, snapshot), MAX_DECODED)
            }
        }
        return snapshot
    }

    private fun parseAir(air: JSONObject?): AirQualityReading {
        val current = air?.takeUnless { it.optBoolean("error") }?.optJSONObject("current")
        return AirQualityReading(
            aqi = current?.integer("us_aqi")?.takeIf { it >= 0 },
            pm25 = current?.number("pm2_5")?.takeIf { it >= 0.0 },
            pm10 = current?.number("pm10")?.takeIf { it >= 0.0 },
            localTime = parseLocalTime(current?.optString("time"))
        )
    }

    private fun parse(location: WeatherLocation, root: JSONObject, air: JSONObject?, fetched: Long): WeatherSnapshot {
        if (root.optBoolean("error")) throw IOException("Weather provider reported an error")
        val current = root.getJSONObject("current")
        val hourly = root.getJSONObject("hourly")
        val daily = root.getJSONObject("daily")
        val now = LocalDateTime.parse(current.getString("time"))
        val date = now.toLocalDate()
        val zone = runCatching { ZoneId.of(root.optString("timezone", location.timeZone)) }
            .getOrElse { runCatching { ZoneId.of(location.timeZone) }.getOrDefault(ZoneId.of("UTC")) }
        val temperature = current.number("temperature_2m")?.roundToInt()
            ?: throw IOException("Temperature missing from weather response")
        val feels = current.number("apparent_temperature")?.roundToInt()
        val isDay = current.integer("is_day") != 0
        val condition = Condition.fromWmo(current.integer("weather_code"), isDay)
        val hourTimes = hourly.getJSONArray("time")
        val hoursAt = (0 until hourTimes.length()).mapNotNull { index ->
            runCatching { LocalDateTime.parse(hourTimes.getString(index)) }.getOrNull()?.let { index to it }
        }
        // Use the latest complete hourly timestamp at or before the model current time.
        val currentHour = hoursAt.lastOrNull { (_, time) -> !time.isAfter(now) }?.first
        fun currentHourly(key: String): Double? = currentHour?.let { hourly.arrayNumber(key, it) }

        val futureHours = hoursAt.asSequence().filter { (_, time) -> time.isAfter(now) }.take(23).toList()
        val hours = mutableListOf(Hour("Now", temperature, condition, null, now))
        futureHours.forEach { (index, time) ->
            hours += Hour(
                time.format(HOUR_LABEL),
                hourly.arrayNumber("temperature_2m", index)?.roundToInt(),
                Condition.fromWmo(hourly.arrayNumber("weather_code", index)?.toInt(),
                    hourly.arrayNumber("is_day", index)?.toInt() != 0),
                hourly.arrayNumber("precipitation_probability", index)?.roundToInt()?.takeIf { it in 0..100 },
                time
            )
        }
        val dayTimes = daily.getJSONArray("time")
        val todayIndex = (0 until dayTimes.length()).firstOrNull { dayTimes.optString(it) == date.toString() }
            ?: throw IOException("Today's forecast missing")
        val days = (todayIndex until dayTimes.length()).take(10).map { index ->
            val day = java.time.LocalDate.parse(dayTimes.getString(index))
            Day(
                if (day == date) "Today" else day.format(DAY_LABEL),
                Condition.fromWmo(daily.arrayNumber("weather_code", index)?.toInt()),
                daily.arrayNumber("temperature_2m_min", index)?.roundToInt(),
                daily.arrayNumber("temperature_2m_max", index)?.roundToInt(),
                daily.arrayNumber("precipitation_probability_max", index)?.roundToInt()?.takeIf { it in 0..100 },
                day
            )
        }
        if (days.isEmpty() || hours.size < 2) throw IOException("Weather forecast is incomplete")
        fun nonNegative(value: Double?): Double? = value?.takeIf { it >= 0.0 }
        fun percentage(value: Int?): Int? = value?.takeIf { it in 0..100 }
        fun dailyTime(key: String): LocalDateTime? =
            daily.optJSONArray(key)?.optString(todayIndex)?.let { parseLocalTime(it) }

        val airReading = parseAir(air)
        val pressure = current.number("pressure_msl")?.takeIf { it > 0.0 }
        val pressureForecast = mutableListOf(PressureReading(now, pressure))
        futureHours.take(12).forEach { (index, time) ->
            pressureForecast += PressureReading(time,
                hourly.arrayNumber("pressure_msl", index)?.takeIf { it > 0.0 })
        }
        val sunrise = dailyTime("sunrise")
        val sunset = dailyTime("sunset")
        val derivedDaylight = if (sunrise != null && sunset != null && sunset.isAfter(sunrise)) {
            Duration.between(sunrise, sunset).seconds.takeIf { it in 0L..86_400L }
        } else null
        val daylight = daily.arrayNumber("daylight_duration", todayIndex)
            ?.takeIf { it in 0.0..86_400.0 }?.toLong() ?: derivedDaylight
        val tomorrowIndex = (todayIndex + 1).takeIf {
            it < dayTimes.length() && dayTimes.optString(it) == date.plusDays(1).toString()
        }
        val conditions = AtmosphericConditions(
            humidity = percentage(current.integer("relative_humidity_2m")),
            dewPoint = currentHourly("dew_point_2m")?.roundToInt(),
            windKmh = nonNegative(current.number("wind_speed_10m"))?.roundToInt(),
            gustKmh = nonNegative(current.number("wind_gusts_10m"))?.roundToInt(),
            windFromDegrees = current.number("wind_direction_10m")?.takeIf { it in 0.0..360.0 },
            uvIndex = nonNegative(currentHourly("uv_index")),
            uvPeak = nonNegative(daily.arrayNumber("uv_index_max", todayIndex)),
            airQuality = airReading,
            visibilityKm = nonNegative(currentHourly("visibility"))?.div(1000.0),
            pressureHpa = pressure,
            pressureForecast = pressureForecast,
            precipitationTodayMm = nonNegative(daily.arrayNumber("precipitation_sum", todayIndex)),
            precipitationTomorrowMm = tomorrowIndex?.let {
                nonNegative(daily.arrayNumber("precipitation_sum", it))
            },
            cloudCover = percentage(current.integer("cloud_cover")),
            sunrise = sunrise,
            sunset = sunset,
            daylightSeconds = daylight,
            lunarCycleFraction = moonCycleFraction(now.atZone(zone).toInstant())
        )
        return WeatherSnapshot(location.name, location.subtitle, zone.id,
            now, fetched, temperature, feels, condition, isDay, days.first().high, days.first().low,
            hours, days, conditions)
    }
}

internal object OpenMeteoHttp {
    fun getJson(address: String): String {
        val url = URL(address)
        // Keep weather coordinates and search terms on the expected HTTPS hosts.
        if (url.protocol != "https" || url.host !in setOf(
                "api.open-meteo.com", "air-quality-api.open-meteo.com", "geocoding-api.open-meteo.com"
            ) || url.userInfo != null || url.port !in listOf(-1, 443)) {
            throw IOException("Unexpected weather service endpoint")
        }
        val connection = url.openConnection() as HttpURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.requestMethod = "GET"
            connection.connectTimeout = 12_000
            connection.readTimeout = 15_000
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("User-Agent", "Aeris/0.6 (Stillflux)")
            val code = connection.responseCode
            if (code !in 200..299) throw IOException("Weather provider returned HTTP $code")
            return connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

}

private fun JSONObject.number(key: String): Double? =
    if (!has(key) || isNull(key)) null else optDouble(key).takeIf { it.isFinite() }
private fun JSONObject.integer(key: String): Int? = number(key)?.roundToInt()
private fun JSONObject.arrayNumber(key: String, index: Int): Double? = optJSONArray(key)?.number(index)
private fun JSONArray.number(index: Int): Double? =
    if (index !in 0 until length() || isNull(index)) null else optDouble(index).takeIf { it.isFinite() }

internal fun decimal(value: Double): String =
    if (value == value.roundToInt().toDouble()) value.roundToInt().toString()
    else String.format(Locale.UK, "%.1f", value)

internal fun compass(degrees: Double): String {
    val names = listOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")
    return names[((degrees / 45.0).roundToInt() % 8 + 8) % 8]
}

internal fun uvCategory(uv: Double) = when {
    uv < 3 -> "Low"
    uv < 6 -> "Moderate"
    uv < 8 -> "High"
    uv < 11 -> "Very high"
    else -> "Extreme"
}
internal fun aqiCategory(aqi: Int) = when {
    aqi <= 50 -> "Good"
    aqi <= 100 -> "Moderate"
    aqi <= 150 -> "Unhealthy for sensitive groups"
    aqi <= 200 -> "Unhealthy"
    aqi <= 300 -> "Very unhealthy"
    else -> "Hazardous"
}

private fun parseLocalTime(value: String?): LocalDateTime? =
    value?.takeIf { it.isNotBlank() }?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() }

// Approximate mean synodic cycle; neither an ephemeris nor apparent sky orientation.
private fun moonCycleFraction(now: Instant): Double {
    val reference = Instant.parse("2000-01-06T18:14:00Z")
    val elapsed = (now.epochSecond - reference.epochSecond) / 86_400.0
    val cycle = 29.530588
    return (((elapsed % cycle) + cycle) % cycle) / cycle
}
internal fun moonPhase(fraction: Double): String {
    val names = listOf("New moon", "Waxing crescent", "First quarter", "Waxing gibbous",
        "Full moon", "Waning gibbous", "Last quarter", "Waning crescent")
    return names[((fraction * 8.0).roundToInt()) % 8]
}
