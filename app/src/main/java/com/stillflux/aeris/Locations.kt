package com.stillflux.aeris

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Address
import android.location.Geocoder
import android.location.Location
import android.location.LocationRequest
import android.location.LocationListener
import android.location.LocationManager
import android.os.SystemClock
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.io.IOException
import java.net.URLEncoder
import java.time.ZoneId
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import kotlin.coroutines.resume
import kotlin.math.round

/** Only saved city coordinates or the latest rounded device area are retained. */
internal data class WeatherLocation(
    val id: String,
    val name: String,
    val country: String,
    val admin: String,
    val latitude: Double,
    val longitude: Double,
    val timeZone: String
) {
    val cacheKey: String = String.format(Locale.US, "%s_%.4f_%.4f", id, latitude, longitude)
    private val regionParts: List<String>
        get() = listOf(admin, country).filter { it.isNotBlank() && it != name }.distinct()
    val subtitle: String get() = regionParts.joinToString(" · ")
        .ifBlank { if (id == CURRENT_AREA_ID) "Approximate area" else "Saved location" }
    val detectedSubtitle: String get() = (regionParts + "Approximate area").joinToString(" · ")

    init {
        require(id.isNotBlank() && name.isNotBlank())
        require(latitude.isFinite() && latitude in -90.0..90.0)
        require(longitude.isFinite() && longitude in -180.0..180.0)
    }

    fun toJson() = JSONObject().put("id", id).put("name", name).put("country", country)
        .put("admin", admin).put("latitude", latitude).put("longitude", longitude).put("timezone", timeZone)

    companion object {
        const val CURRENT_AREA_ID = "device_area"
        val DHAKA = WeatherLocation("dhaka", "Dhaka", "Bangladesh", "", 23.8103, 90.4125, "Asia/Dhaka")
        fun fromJson(json: JSONObject) = WeatherLocation(
            json.getString("id"), json.getString("name"), json.optString("country"),
            json.optString("admin"), json.getDouble("latitude"), json.getDouble("longitude"),
            json.optString("timezone", "UTC")
        )
    }
}

internal class LocationStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("aeris_locations_v1", Context.MODE_PRIVATE)

    init {
        // Migrate the single legacy device_area row, preserving its forecast cache key.
        // Earlier consent was for a one-shot fix, not continuous foreground following.
        val legacy = readSaved()
        val device = legacy.firstOrNull { it.id == WeatherLocation.CURRENT_AREA_ID }
        if (device != null) {
            val cities = legacy.filterNot { it.id == WeatherLocation.CURRENT_AREA_ID }
            val editor = prefs.edit().putString("saved", encodeCities(cities))
            if (!prefs.contains("current_area")) editor.putString("current_area", device.toJson().toString())
            editor.apply()
        }
    }

    private fun readSaved(): List<WeatherLocation> {
        val raw = prefs.getString("saved", null) ?: return listOf(WeatherLocation.DHAKA)
        return runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { index ->
                runCatching { WeatherLocation.fromJson(array.getJSONObject(index)) }.getOrNull()
            }.distinctBy { it.id }
        }.getOrDefault(listOf(WeatherLocation.DHAKA))
    }

    fun saved(): List<WeatherLocation> =
        readSaved().filterNot { it.id == WeatherLocation.CURRENT_AREA_ID }

    fun currentArea(): WeatherLocation? =
        prefs.getString("current_area", null)?.let { raw ->
            runCatching { WeatherLocation.fromJson(JSONObject(raw)) }.getOrNull()
                ?.takeIf { it.id == WeatherLocation.CURRENT_AREA_ID }
        }

    fun setCurrentArea(area: WeatherLocation) {
        require(area.id == WeatherLocation.CURRENT_AREA_ID)
        prefs.edit().putString("current_area", area.toJson().toString()).apply()
    }

    /** Forget device data without changing manually saved cities. */
    fun clearCurrentArea() {
        prefs.edit().remove("current_area").putBoolean("follow_current", false).apply()
    }

    fun followsLocation(): Boolean = prefs.getBoolean("follow_current", false)

    fun setFollowing(enabled: Boolean) {
        prefs.edit().putBoolean("follow_current", enabled).apply()
    }

    fun saveCity(city: WeatherLocation): List<WeatherLocation> {
        require(city.id != WeatherLocation.CURRENT_AREA_ID)
        val old = saved()
        val index = old.indexOfFirst { it.id == city.id }
        val list = if (index >= 0) old.toMutableList().apply { set(index, city) }
            else old + city
        prefs.edit().putString("saved", encodeCities(list)).apply()
        return list
    }

    fun removeCity(city: WeatherLocation): List<WeatherLocation> {
        val list = saved().filterNot { it.id == city.id }
        prefs.edit().putString("saved", encodeCities(list)).apply()
        return list
    }

    private fun encodeCities(locations: List<WeatherLocation>): String =
        JSONArray().apply { locations.forEach { put(it.toJson()) } }.toString()
}

internal object LocationSearch {
    private data class SearchEntry(val at: Long, val locations: List<WeatherLocation>)
    private val cache = LinkedHashMap<String, SearchEntry>(12, 0.75f, true)
    private const val SEARCH_TTL = 5 * 60_000L

    fun search(query: String): List<WeatherLocation> {
        val text = query.trim()
        if (text.length < 3) return emptyList()
        val key = text.lowercase(Locale.ROOT)
        synchronized(cache) {
            val existing = cache[key]
            if (existing != null && SystemClock.elapsedRealtime() - existing.at in 0L until SEARCH_TTL)
                return existing.locations
            cache.remove(key)
        }
        val encoded = URLEncoder.encode(text, Charsets.UTF_8.name())
        val url = "https://geocoding-api.open-meteo.com/v1/search?name=$encoded&count=12&language=en&format=json"
        val root = JSONObject(OpenMeteoHttp.getJson(url))
        if (root.optBoolean("error")) throw IOException("Location search failed")
        val results = root.optJSONArray("results") ?: return emptyList()
        val locations = (0 until results.length()).mapNotNull { index ->
            runCatching {
                val json = results.getJSONObject(index)
                val name = json.getString("name")
                val country = json.optString("country")
                // Preserve the original Dhaka cache for its default, commonly selected city.
                if (name.equals("Dhaka", ignoreCase = true) && country.equals("Bangladesh", ignoreCase = true))
                    WeatherLocation.DHAKA
                else WeatherLocation(
                    "geo_" + json.getLong("id"), name, country, json.optString("admin1"),
                    json.getDouble("latitude"), json.getDouble("longitude"), json.optString("timezone", "UTC")
                )
            }.getOrNull()
        }.distinctBy { it.id }
        synchronized(cache) {
            cache[key] = SearchEntry(SystemClock.elapsedRealtime(), locations)
            while (cache.size > 12) cache.remove(cache.keys.first())
        }
        return locations
    }
}

/**
 * User-initiated foreground acquisition. Never return a position from before
 * this request. Android can heavily throttle coarse-only location updates.
 * If the user opts into precise access, only rounded coordinates leave here.
 */
internal data class DetectedArea(val location: WeatherLocation, val named: Boolean)

private class NoFreshLocationException(message: String) : IOException(message)

internal fun hasCoarseLocation(context: Context): Boolean =
    context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

// The release manifest removes ACCESS_FINE_LOCATION. Keep the existing
// emulator troubleshooting option only in debuggable local test builds.
private fun allowsPrecisionRetry(context: Context): Boolean =
    (context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0

private fun hasPreciseLocation(context: Context): Boolean =
    allowsPrecisionRetry(context) &&
        context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

private data class RoundedFix(val latitude: Double, val longitude: Double, val accuracyMeters: Float)

internal suspend fun locateApproximate(context: Context): DetectedArea =
    nameRoundedFix(context, freshRoundedFix(context, automatic = false))

/** Null means a fresh fix is still within the previous area's weather-scale radius. */
internal suspend fun locateMovedArea(context: Context, previous: WeatherLocation?): WeatherLocation? {
    val fix = freshRoundedFix(context, automatic = true)
    if (previous != null) {
        val distance = FloatArray(1)
        // Compare rounded coordinates only. Coarse accuracy may be several kilometres;
        // ignore movement smaller than either the weather-scale radius or its uncertainty.
        Location.distanceBetween(previous.latitude, previous.longitude, fix.latitude, fix.longitude, distance)
        if (distance[0] < maxOf(2_000f, fix.accuracyMeters)) return null
    }
    return nameRoundedFix(context, fix).location
}

private suspend fun freshRoundedFix(context: Context, automatic: Boolean): RoundedFix {
    val tag = "AerisLocation"
    if (!hasCoarseLocation(context))
        throw SecurityException("Location permission not granted")
    val precise = hasPreciseLocation(context)
    val manager = context.getSystemService(LocationManager::class.java)
        ?: throw IOException("Location service unavailable")
    if (!manager.isLocationEnabled) throw IOException("Turn on location in Android settings")

    val enabled = manager.getProviders(true)
    val providers = listOf(
        LocationManager.GPS_PROVIDER,
        LocationManager.FUSED_PROVIDER,
        LocationManager.NETWORK_PROVIDER
    ).filter { it in enabled }
    Log.d(tag, "Location request: automatic=$automatic; permission=${if (precise) "precise" else "approximate"}; providers=$providers")
    if (providers.isEmpty()) throw IOException("No active location provider. Check Android location settings or search for a city.")

    // Monotonic timestamp, not the phone's adjustable wall clock.
    val requestStartedNanos = SystemClock.elapsedRealtimeNanos()
    fun ageMs(value: Location): Long =
        (SystemClock.elapsedRealtimeNanos() - value.elapsedRealtimeNanos) / 1_000_000L

    fun acceptable(value: Location): Boolean {
        if (!value.latitude.isFinite() || !value.longitude.isFinite()) return false
        if (value.latitude !in -90.0..90.0 || value.longitude !in -180.0..180.0) return false
        val age = ageMs(value)
        // An immediate cached callback can precede the request even if its age
        // is only a few seconds; never label that as a newly acquired fix.
        return value.elapsedRealtimeNanos >= requestStartedNanos && age in 0L..120_000L &&
            (!value.hasAccuracy() || (value.accuracy.isFinite() && value.accuracy in 0f..50_000f))
    }

    val listeners = mutableListOf<LocationListener>()
    val fresh = try {
        withTimeoutOrNull(32_000L) {
            suspendCancellableCoroutine<Location?> { continuation ->
                var registered = 0
                for (provider in providers) {
                    if (!continuation.isActive) break
                    val listener = object : LocationListener {
                        override fun onLocationChanged(location: Location) {
                            if (!continuation.isActive) return
                            val valid = acceptable(location)
                            Log.d(tag, "$provider callback: ageMs=${ageMs(location)}, postRequest=${location.elapsedRealtimeNanos >= requestStartedNanos}, accepted=$valid")
                            if (valid) continuation.resume(location)
                        }
                    }
                    try {
                        val quality = if (!automatic && precise && provider != LocationManager.NETWORK_PROVIDER)
                            LocationRequest.QUALITY_HIGH_ACCURACY
                        else LocationRequest.QUALITY_BALANCED_POWER_ACCURACY
                        val request = LocationRequest.Builder(if (automatic) 5_000L else 1_000L)
                            .setQuality(quality)
                            .setDurationMillis(30_000L)
                            .build()
                        // Permission may have changed since the initial check. Keep
                        // this explicit check at the protected framework call.
                        if (context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) !=
                            PackageManager.PERMISSION_GRANTED) {
                            throw SecurityException("Location permission not granted")
                        }
                        manager.requestLocationUpdates(provider, request, context.mainExecutor, listener)
                        listeners.add(listener)
                        registered++
                        Log.d(tag, "$provider request registered")
                    } catch (failure: SecurityException) {
                        // A provider can reject an otherwise authorised request;
                        // if permission was revoked, stop rather than try others.
                        runCatching { manager.removeUpdates(listener) }
                        if (!hasCoarseLocation(context)) throw failure
                        Log.w(tag, "$provider request denied: SecurityException")
                    } catch (failure: Exception) {
                        Log.w(tag, "$provider request failed: ${failure.javaClass.simpleName}")
                        runCatching { manager.removeUpdates(listener) }
                    }
                }
                if (registered == 0 && continuation.isActive) continuation.resume(null)
            }
        }
    } finally {
        listeners.forEach { listener -> runCatching { manager.removeUpdates(listener) } }
        Log.d(tag, "Location acquisition ended; listeners removed")
    }

    if (!hasCoarseLocation(context))
        throw SecurityException("Location permission not granted")

    // Cache diagnostics only. A stale fix never becomes a new area candidate.
    val result = fresh ?: run {
        (providers + LocationManager.PASSIVE_PROVIDER).distinct().forEach { provider ->
            try {
                if (context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) !=
                    PackageManager.PERMISSION_GRANTED) {
                    throw SecurityException("Location permission not granted")
                }
                val cached = manager.getLastKnownLocation(provider)
                Log.d(tag, "$provider cached: " + if (cached == null) "none" else
                    "ageMs=${ageMs(cached)}; not used")
            } catch (failure: SecurityException) {
                if (!hasCoarseLocation(context)) throw failure
                Log.w(tag, "$provider cache unavailable: SecurityException")
            } catch (failure: Exception) {
                Log.w(tag, "$provider cache unavailable: ${failure.javaClass.simpleName}")
            }
        }
        val message = if (precise)
            "Android did not provide a new location. Try again or choose a saved city."
        else
            "Android has not provided a fresh approximate fix. Try again later, or use a saved city."
        throw NoFreshLocationException(message)
    }
    Log.d(tag, "Fresh location acquired via ${result.provider}; ageMs=${ageMs(result)}")

    return RoundedFix(
        round(result.latitude * 100.0) / 100.0,
        round(result.longitude * 100.0) / 100.0,
        if (result.hasAccuracy() && result.accuracy.isFinite()) result.accuracy.coerceAtLeast(0f) else 0f
    )
}

private suspend fun nameRoundedFix(context: Context, fix: RoundedFix): DetectedArea {
    val lat = fix.latitude
    val lon = fix.longitude
    // Resolve a city using only the rounded coordinates and the Android geocoder.
    // No street, address line or house number is retained.
    val address = resolveAreaName(context, lat, lon)
    val city = address?.locality?.takeIf { it.isNotBlank() }
        ?: address?.subAdminArea?.takeIf { it.isNotBlank() }
        ?: address?.adminArea?.takeIf { it.isNotBlank() }
    val region = address?.adminArea.orEmpty()
    val country = address?.countryName.orEmpty()
    return DetectedArea(
        WeatherLocation(WeatherLocation.CURRENT_AREA_ID, city ?: "Current area", country, region,
            lat, lon, ZoneId.systemDefault().id),
        named = city != null
    )
}

private suspend fun resolveAreaName(context: Context, lat: Double, lon: Double): Address? {
    if (!Geocoder.isPresent()) return null
    return withTimeoutOrNull(6_000L) {
        suspendCancellableCoroutine<Address?> { continuation ->
            try {
                Geocoder(context, Locale.UK).getFromLocation(lat, lon, 1, object : Geocoder.GeocodeListener {
                    override fun onGeocode(addresses: MutableList<Address>) {
                        if (continuation.isActive) continuation.resume(addresses.firstOrNull())
                    }
                    override fun onError(errorMessage: String?) {
                        if (continuation.isActive) continuation.resume(null)
                    }
                })
            } catch (_: Exception) {
                if (continuation.isActive) continuation.resume(null)
            }
        }
    }
}

@Composable
internal fun LocationsDialog(
    active: WeatherLocation?,
    saved: List<WeatherLocation>,
    currentArea: WeatherLocation?,
    currentPage: Boolean,
    following: Boolean,
    foreground: Boolean,
    onSelect: (WeatherLocation) -> Unit,
    onUseArea: (WeatherLocation) -> Unit,
    onFollowChanged: (Boolean) -> Unit,
    onCurrentPage: () -> Unit,
    onRemove: (WeatherLocation) -> Unit,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<WeatherLocation>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var searchError by remember { mutableStateOf<String?>(null) }
    var locating by remember { mutableStateOf(false) }
    var detectionRequested by remember { mutableStateOf(false) }
    var locationError by remember { mutableStateOf<String?>(null) }
    var detectedArea by remember { mutableStateOf<DetectedArea?>(null) }
    var showPrecisionRetry by remember { mutableStateOf(false) }

    LaunchedEffect(query, foreground) {
        val term = query.trim()
        results = emptyList()
        searchError = null
        if (!foreground || term.length < 3) {
            searching = false
            return@LaunchedEffect
        }
        searching = true
        try {
            delay(450)
            results = withContext(Dispatchers.IO) { LocationSearch.search(term) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            Log.w("AerisLocation", "City search failed: ${failure.javaClass.simpleName}")
            searchError = "Couldn't search. Check your internet connection."
        } finally {
            // A cancelled older search must not turn off the progress state
            // of the newer query or a resumed foreground search.
            if (currentCoroutineContext().isActive) searching = false
        }
    }

    fun startLocation() {
        if (locating || detectionRequested) return
        query = ""
        focusManager.clearFocus()
        locationError = null
        detectedArea = null
        showPrecisionRetry = false
        detectionRequested = true
    }

    // Permission results may be delivered before the activity resumes. Defer
    // acquisition until foreground, and cancel listeners if it is paused.
    LaunchedEffect(detectionRequested, foreground) {
        if (!detectionRequested || !foreground) return@LaunchedEffect
        locating = true
        try {
            detectedArea = locateApproximate(context)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            Log.w("AerisLocation", "Detection failed: ${failure.javaClass.simpleName}")
            showPrecisionRetry = allowsPrecisionRetry(context) && failure is NoFreshLocationException && !hasPreciseLocation(context)
            locationError = when (failure) {
                is SecurityException -> "Location permission not granted. You can still use city search."
                is IOException -> failure.message
                else -> "Location unavailable. Search for a city instead."
            }
        } finally {
            locating = false
            detectionRequested = false
        }
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startLocation()
        else locationError = "Location permission not granted. You can still use city search."
    }

    // Optional precision upgrade after a failed approximate acquisition.
    val precisionPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        if (hasPreciseLocation(context)) startLocation()
        else {
            showPrecisionRetry = true
            locationError = "Precise access was not granted. Approximate detection and city search remain available."
        }
    }

    fun requestDetection() {
        if (locating || detectionRequested) return
        if (hasCoarseLocation(context)) startLocation()
        else permission.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
    }

    AlertDialog(
        onDismissRequest = onClose,
        title = { AerisHeading(AerisSymbol.LOCATIONS, "Locations") },
        containerColor = MaterialTheme.colorScheme.surface,
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    OutlinedTextField(
                        value = query, onValueChange = { query = it }, singleLine = true,
                        label = { Text("City or postcode") },
                        leadingIcon = { AerisIcon(AerisSymbol.SEARCH, Modifier.size(20.dp)) },
                        modifier = Modifier.weight(1f)
                    )
                    AerisAction(AerisSymbol.TARGET, "Detect current area", ::requestDetection,
                        enabled = !locating && !detectionRequested, tonal = true)
                }
                // Current area is independent of the city list and is always page one.
                if (query.isBlank()) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = onCurrentPage, modifier = Modifier.weight(1f)) {
                            Column(Modifier.fillMaxWidth()) {
                                Text("Current location", fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface)
                                Text(currentArea?.name?.let { if (currentPage) "Selected · $it" else it }
                                    ?: "Not set up",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("Follow", style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Switch(checked = following, onCheckedChange = { enable ->
                                if (!enable) onFollowChanged(false)
                                else if (currentArea != null && hasCoarseLocation(context)) onFollowChanged(true)
                                else requestDetection()
                            }, modifier = Modifier.semantics { contentDescription = "Follow current location" })
                        }
                    }
                }
                Text("Follow checks your area while the Current location page is open. Rounded coordinates go to Android for area names and Open-Meteo for forecasts. Widgets refresh the last known area, not your live location.",
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (locating) LinearProgressIndicator(Modifier.fillMaxWidth())
                locationError?.let { Text(it, color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall) }
                if (allowsPrecisionRetry(context) && showPrecisionRetry && !locating) {
                    Text("Android may delay approximate updates. If you choose precise access, Aeris rounds the position before saving or requesting weather. You can also search for a city without location permission.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedButton(
                        onClick = {
                            precisionPermission.launch(arrayOf(
                                Manifest.permission.ACCESS_FINE_LOCATION,
                                Manifest.permission.ACCESS_COARSE_LOCATION
                            ))
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Try with precise location") }
                }
                detectedArea?.let { candidate ->
                    Surface(
                        shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.primaryContainer
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text(if (candidate.named) "Detected: ${candidate.location.name}" else "Area name unavailable",
                                fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onPrimaryContainer)
                            Text(candidate.location.detectedSubtitle, style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer)
                            Text(String.format(Locale.US, "Approx. %.2f°, %.2f°",
                                candidate.location.latitude, candidate.location.longitude),
                                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
                            Text("Confirm this area and follow changes while its page is open.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Button(onClick = { onUseArea(candidate.location) }) { Text("Use & follow") }
                                TextButton(onClick = { detectedArea = null }) { Text("Cancel") }
                            }
                        }
                    }
                }

                if (query.trim().length >= 3) {
                    Text("Search results", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    when {
                        searching -> LinearProgressIndicator(Modifier.fillMaxWidth())
                        searchError != null -> Text(searchError.orEmpty(), color = MaterialTheme.colorScheme.error)
                        results.isEmpty() -> Text("No matching locations.", style = MaterialTheme.typography.bodySmall)
                        else -> Column {
                            results.forEach { place ->
                                key(place.id) { LocationRow(place, active?.id == place.id, { onSelect(place) }, null) }
                            }
                        }
                    }
                } else {
                    Text("Saved locations", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    if (saved.isEmpty()) Text("Search to add a city.", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Column {
                        saved.forEach { place ->
                            key(place.id) {
                                val selected = active?.id == place.id
                                LocationRow(place, selected, { onSelect(place) },
                                    if (selected) null else ({ onRemove(place) }))
                            }
                        }
                    }
                    if (query.isNotBlank()) Text("Enter at least three characters to search.",
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Done") } }
    )
}

@Composable
private fun LocationRow(
    place: WeatherLocation,
    selected: Boolean,
    onSelect: () -> Unit,
    onRemove: (() -> Unit)?
) {
    Column {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onSelect, modifier = Modifier.weight(1f)) {
                Column(Modifier.fillMaxWidth()) {
                    Text(place.name, color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.SemiBold)
                    Text(if (selected) "Selected • ${place.subtitle}" else place.subtitle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall)
                }
            }
            if (onRemove != null) AerisAction(AerisSymbol.TRASH, "Remove ${place.name}", onRemove)
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
    }
}
