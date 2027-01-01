package com.stillflux.aeris

import android.app.Activity
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.drawable.Icon as DrawableIcon
import android.graphics.Bitmap
import android.graphics.Canvas as BitmapCanvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.os.Bundle
import android.util.Log
import android.util.SizeF
import android.widget.RemoteViews
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.work.*
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Android 14+ home-screen widgets.
 * Only a user-selected saved city's coordinates or the already confirmed
 * device area are used. This code never acquires a location in the background.
 */

private const val WIDGET_TAG = "AerisWidget"
private const val REFRESH_ACTION = "com.stillflux.aeris.widget.REFRESH"
internal const val OPEN_WIDGET_ACTION = "com.stillflux.aeris.widget.OPEN"
internal const val EXTRA_WIDGET_LOCATION = "com.stillflux.aeris.widget.LOCATION"
private const val KEY_WIDGET_ID = "widget_id"
private const val KEY_FORCE = "force"
private const val PERIODIC_WORK = "aeris.widget.periodic"
private const val WIDGET_WORK_TAG = "aeris.widget.work"

private fun widgetProviders(context: Context): List<ComponentName> = listOf(
    ComponentName(context, AerisWidgetProvider::class.java),
    ComponentName(context, AerisForecastWidgetProvider::class.java),
    ComponentName(context, AerisDailyWidgetProvider::class.java)
)

private fun installedWidgets(context: Context): IntArray {
    val manager = AppWidgetManager.getInstance(context)
    return widgetProviders(context).flatMap { manager.getAppWidgetIds(it).asIterable() }
        .distinct().toIntArray()
}

private class WidgetPreferences(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("aeris_widgets_v1", Context.MODE_PRIVATE)
    fun choice(id: Int): String? = prefs.getString("choice_$id", null)
    fun save(id: Int, choice: String) { prefs.edit().putString("choice_$id", choice).apply() }
    fun remove(id: Int) { prefs.edit().remove("choice_$id").apply() }
    fun clear() { prefs.edit().clear().apply() }
    // Store only the logical city ID and a time, never an extra device fix.
    fun lastAttempt(choice: String): Long = prefs.getLong("attempt_$choice", 0L)
    fun recordAttempt(choice: String) {
        prefs.edit().putLong("attempt_$choice", System.currentTimeMillis()).apply()
    }
    fun restore(oldIds: IntArray, newIds: IntArray) {
        val editor = prefs.edit()
        val choices = oldIds.map { choice(it) }
        oldIds.forEach { editor.remove("choice_$it") }
        newIds.forEachIndexed { i, id ->
            choices.getOrNull(i)?.let { editor.putString("choice_$id", it) }
        }
        editor.apply()
    }
}

private fun resolveWidgetLocation(store: LocationStore, choice: String?): WeatherLocation? =
    if (choice == WeatherLocation.CURRENT_AREA_ID) store.currentArea()
    else store.saved().firstOrNull { it.id == choice }

private fun widgetDark(context: Context): Boolean {
    val appearance = context.getSharedPreferences("aeris_visuals_v1", Context.MODE_PRIVATE)
        .getString("appearance", "SYSTEM")
    return when (appearance) {
        "DARK" -> true
        "LIGHT" -> false
        else -> (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
    }
}

/** Safe to call from the app after new forecast data or appearance changes. */
internal object WidgetCoordinator {
    fun renderFromCache(context: Context, locationId: String? = null) {
        // Called on IO. Settings changes update all widgets; a fetched forecast
        // updates only widgets displaying that logical location.
        WidgetRenderer.renderAll(context, onlyChoices = locationId?.let { setOf(it) })
    }

    fun schedulePeriodic(context: Context) {
        if (installedWidgets(context).isEmpty()) return
        val request = PeriodicWorkRequestBuilder<AerisWidgetWorker>(60, TimeUnit.MINUTES)
            .setInitialDelay(60, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED)
                .setRequiresBatteryNotLow(true).build())
            .addTag(WIDGET_WORK_TAG)
            .build()
        WorkManager.getInstance(context)
            .enqueueUniquePeriodicWork(PERIODIC_WORK, ExistingPeriodicWorkPolicy.UPDATE, request)
    }

    fun requestRefresh(context: Context, id: Int, force: Boolean, replace: Boolean = false) {
        if (id !in installedWidgets(context)) return
        val choice = WidgetPreferences(context).choice(id) ?: return
        if (!force) {
            val location = resolveWidgetLocation(LocationStore(context), choice)
            if (location == null) {
                if (replace) cancelWidget(context, id)
                return
            }
            val cached = WeatherEngine(context).readCache(location)
            val age = cached?.let { System.currentTimeMillis() - it.fetchedAtMillis }
            if (age != null && age in 0L until WeatherEngine.FRESH_FOR_MS) {
                Log.d("AerisPerf", "Skipped redundant widget startup work; cache is fresh")
                if (replace) cancelWidget(context, id)
                return
            }
        }
        // No network constraint: a manual offline request can finish and show saved data.
        val request = OneTimeWorkRequestBuilder<AerisWidgetWorker>()
            .setInputData(workDataOf(KEY_WIDGET_ID to id, KEY_FORCE to force))
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .addTag(WIDGET_WORK_TAG)
            .build()
        WorkManager.getInstance(context)
            .enqueueUniqueWork("aeris.widget.refresh.$id",
                if (replace) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP, request)
    }

    fun cancelWidget(context: Context, id: Int) {
        WorkManager.getInstance(context).cancelUniqueWork("aeris.widget.refresh.$id")
    }

    fun cancelIfUnused(context: Context) {
        if (installedWidgets(context).isNotEmpty()) return
        WorkManager.getInstance(context).cancelAllWorkByTag(WIDGET_WORK_TAG)
        WidgetPreferences(context).clear()
    }
}

open class AerisWidgetProvider : AppWidgetProvider() {
    // Broadcasts render only cached data and enqueue durable work; network is never
    // performed in the receiver. goAsync always finishes its pending result.
    private fun cachedTask(block: () -> Unit) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try { block() }
            catch (failure: Exception) { Log.w(WIDGET_TAG, "Widget update failed: ${failure.javaClass.simpleName}") }
            finally { pending.finish() }
        }
    }

    override fun onUpdate(context: Context, manager: AppWidgetManager, appWidgetIds: IntArray) {
        val app = context.applicationContext
        cachedTask {
            WidgetCoordinator.schedulePeriodic(app)
            for (id in appWidgetIds) {
                if (id !in installedWidgets(app)) continue
                WidgetRenderer.render(app, id)
                WidgetCoordinator.requestRefresh(app, id, force = false)
            }
        }
    }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, appWidgetId: Int, newOptions: Bundle) {
        val app = context.applicationContext
        cachedTask { WidgetRenderer.render(app, appWidgetId) }
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != REFRESH_ACTION) {
            super.onReceive(context, intent)
            return
        }
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        val app = context.applicationContext
        if (id !in installedWidgets(app) || WidgetPreferences(app).choice(id) == null) return
        cachedTask {
            WidgetRenderer.render(app, id, "Updating…")
            try { WidgetCoordinator.requestRefresh(app, id, force = true) }
            catch (failure: Exception) {
                WidgetRenderer.render(app, id, failed = true)
                Log.w(WIDGET_TAG, "Couldn't schedule refresh: ${failure.javaClass.simpleName}")
            }
        }
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        val prefs = WidgetPreferences(context)
        appWidgetIds.forEach { id ->
            prefs.remove(id)
            WidgetCoordinator.cancelWidget(context, id)
        }
        WidgetCoordinator.cancelIfUnused(context)
    }

    override fun onDisabled(context: Context) { WidgetCoordinator.cancelIfUnused(context) }

    override fun onRestored(context: Context, oldWidgetIds: IntArray, newWidgetIds: IntArray) {
        WidgetPreferences(context).restore(oldWidgetIds, newWidgetIds)
    }
}

/** A direct full-width widget-picker entry; shares the same rendering and workers. */
class AerisForecastWidgetProvider : AerisWidgetProvider()

/** Daily outlook widget: shares the same configuration, cache and update workers. */
class AerisDailyWidgetProvider : AerisWidgetProvider()

/** WorkManager may defer jobs under Android power or quota restrictions. */
class AerisWidgetWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    companion object { private val widgetFetchLock = Mutex() }

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val context = applicationContext
        val id = inputData.getInt(KEY_WIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        val force = inputData.getBoolean(KEY_FORCE, false)
        val installed = installedWidgets(context)
        if (installed.isEmpty()) return@withContext Result.success()
        if (id != AppWidgetManager.INVALID_APPWIDGET_ID && id !in installed) return@withContext Result.success()
        val prefs = WidgetPreferences(context)
        val targets = if (id == AppWidgetManager.INVALID_APPWIDGET_ID) installed.toList() else listOf(id)
        val choices = targets.mapNotNull { prefs.choice(it) }.distinct()
        val failed = mutableSetOf<String>()

        // One refresh per logical location, even when several widgets use it.
        // Serialize widget jobs; WeatherEngine also coalesces app/widget network calls.
        widgetFetchLock.withLock {
            for (choice in choices) {
                if (installedWidgets(context).none { prefs.choice(it) == choice }) continue
                val place = resolveWidgetLocation(LocationStore(context), choice) ?: continue
                val engine = WeatherEngine(context)
                val cached = engine.readCache(place)
                val age = cached?.let { System.currentTimeMillis() - it.fetchedAtMillis }
                val cacheLimit = if (force) WeatherEngine.REFRESH_COOLDOWN_MS else WeatherEngine.FRESH_FOR_MS
                if (age != null && age in 0L until cacheLimit) continue
                val sinceAttempt = System.currentTimeMillis() - prefs.lastAttempt(choice)
                if (sinceAttempt in 0L until WeatherEngine.REFRESH_COOLDOWN_MS) {
                    if (cached == null || age == null || age >= WeatherEngine.FRESH_FOR_MS) failed.add(choice)
                    continue
                }
                prefs.recordAttempt(choice)
                try {
                    Log.d(WIDGET_TAG, "Refreshing widget forecast")
                    engine.fetch(place, force)
                    // A current area may change while a request is in flight.
                    // Never retain or display the now-obsolete area via a widget.
                    val latest = resolveWidgetLocation(LocationStore(context), choice)
                    if (latest?.cacheKey != place.cacheKey) engine.clearCache(place)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    Log.w(WIDGET_TAG, "Forecast refresh failed; using saved data: ${failure.javaClass.simpleName}")
                    failed.add(choice)
                }
            }
        }
        if (id == AppWidgetManager.INVALID_APPWIDGET_ID) WidgetRenderer.renderAll(context, failed)
        else if (choices.isNotEmpty()) WidgetRenderer.renderAll(context, failed, choices.toSet())
        else WidgetRenderer.render(context, id)
        // No automatic rapid retry loop. The periodic job or another user tap
        // will retry; the last valid forecast remains visible in the meantime.
        Result.success()
    }
}

private object WidgetRenderer {
    private val dayFormatter = DateTimeFormatter.ofPattern("EEE d", Locale.UK)

    fun renderAll(context: Context, failedChoices: Set<String> = emptySet(), onlyChoices: Set<String>? = null) {
        val prefs = WidgetPreferences(context)
        var count = 0
        installedWidgets(context).forEach { id ->
            val choice = prefs.choice(id)
            if (onlyChoices != null && (choice == null || choice !in onlyChoices)) return@forEach
            runCatching { render(context, id, failed = choice?.let { it in failedChoices } == true) }
                .onFailure { Log.w(WIDGET_TAG, "Couldn't render widget $id: ${it.javaClass.simpleName}") }
            count++
        }
        if (count > 0) Log.d("AerisPerf", "Widget cache redraw: $count widget(s); targeted=${onlyChoices != null}")
    }

    @Synchronized
    fun render(context: Context, id: Int, message: String? = null, failed: Boolean = false) {
        try {
            renderInternal(context, id, message, failed, allowCustomFont = true)
        } catch (failure: Exception) {
            Log.w(WIDGET_TAG, "Widget rendering failed; retrying with native fonts: ${failure.javaClass.simpleName}")
            renderInternal(context, id, message, failed, allowCustomFont = false)
        }
    }

    private fun renderInternal(context: Context, id: Int, message: String?, failed: Boolean, allowCustomFont: Boolean) {
        if (id !in installedWidgets(context)) return
        val preferences = WeatherPreferencesStore.read(context)
        val typography = WidgetTypography(context, allowCustomFont)
        Log.d(WIDGET_TAG, if (typography.custom) "Widget typography: custom font" else "Widget typography: native fallback")
        val choice = WidgetPreferences(context).choice(id)
        val location = resolveWidgetLocation(LocationStore(context), choice)
        val snapshot = location?.let { WeatherEngine(context).readCache(it) }
        val nowMillis = System.currentTimeMillis()
        val snapshotZone = snapshot?.let(::zone)
        val localNow = snapshotZone?.let { Instant.ofEpochMilli(nowMillis).atZone(it).toLocalDateTime() }
        val appearance = context.getSharedPreferences("aeris_visuals_v1", Context.MODE_PRIVATE)
            .getString("appearance", "SYSTEM")
        val dark = widgetDark(context)
        val widgetAppearance = WidgetAppearanceStore.read(context)
        val lightSurface = widgetSurface(context, snapshot?.condition, snapshot?.isDay, false, widgetAppearance)
        val darkSurface = widgetSurface(context, snapshot?.condition, snapshot?.isDay, true, widgetAppearance)
        val lightInk = lightSurface.ink.toArgb()
        val darkInk = darkSurface.ink.toArgb()
        val lightSecondary = lightSurface.muted.toArgb()
        val darkSecondary = darkSurface.muted.toArgb()

        fun tint(v: RemoteViews, viewId: Int, method: String, light: Int, night: Int) {
            val lightList = ColorStateList.valueOf(light)
            val nightList = ColorStateList.valueOf(night)
            val setter = typography.colourMethod(method)
            if (appearance == "SYSTEM" || appearance == null)
                v.setColorStateList(viewId, setter, lightList, nightList)
            else v.setColorStateList(viewId, setter, if (dark) nightList else lightList)
        }

        fun imageIcon(v: RemoteViews, viewId: Int, light: DrawableIcon, night: DrawableIcon) {
            if (appearance == "SYSTEM" || appearance == null)
                v.setIcon(viewId, "setImageIcon", light, night)
            else v.setImageViewIcon(viewId, if (dark) night else light)
        }

        fun surfaceIcon(surface: WidgetSurface): DrawableIcon =
            DrawableIcon.createWithResource(context, surface.gradientResource ?: R.drawable.aw_background).apply {
                if (surface.gradientResource == null) setTint(surface.colours.first().toArgb())
            }

        fun applySurface(v: RemoteViews) {
            // Preserve the widget's rounded background outline without leaving
            // an opaque fill behind the configurable image layer.
            tint(v, android.R.id.background, "setBackgroundTintList", 0, 0)
            imageIcon(v, R.id.aw_surface, surfaceIcon(lightSurface), surfaceIcon(darkSurface))
            v.setInt(R.id.aw_surface, "setImageAlpha", (widgetAppearance.effectiveOpacity * 255 + 50) / 100)
        }

        // Share the exact dashboard weather vectors, with contrast determined
        // by the actual surface (including dark Atmospheric nights and AMOLED).
        fun glyph(v: RemoteViews, viewId: Int, condition: Condition?) {
            val dayIcon = DrawableIcon.createWithResource(context, weatherGlyphResource(condition, lightSurface.darkGlyphs))
            val nightIcon = DrawableIcon.createWithResource(context, weatherGlyphResource(condition, darkSurface.darkGlyphs))
            imageIcon(v, viewId, dayIcon, nightIcon)
        }

        val status = when {
            choice == null -> "Choose a location"
            location == null && choice == WeatherLocation.CURRENT_AREA_ID -> "Set up in Aeris"
            location == null -> "City removed · Reconfigure"
            message != null -> message
            snapshot == null && failed -> "Offline / unavailable"
            snapshot == null -> "Waiting for weather"
            else -> {
                val zone = snapshotZone ?: zone(snapshot)
                val updated = Instant.ofEpochMilli(snapshot.fetchedAtMillis).atZone(zone)
                val age = nowMillis - snapshot.fetchedAtMillis
                val stale = failed || age !in 0L..(60 * 60 * 1000L)
                val time = updated.format(if (stale || updated.toLocalDate() != localNow?.toLocalDate())
                    preferences.formatter("d MMM ") else preferences.formatter())
                val prefix = when {
                    stale -> "Saved"
                    choice == WeatherLocation.CURRENT_AREA_ID -> "Last area"
                    else -> "Updated"
                }
                "$prefix · $time"
            }
        }

        val city = location?.name ?: when (choice) {
            WeatherLocation.CURRENT_AREA_ID -> "Current location"
            null -> "Aeris"
            else -> "Saved city"
        }
        val open = if (choice == null || (location == null && choice != WeatherLocation.CURRENT_AREA_ID)) {
            Intent(context, AerisWidgetConfigureActivity::class.java)
                .setAction(AppWidgetManager.ACTION_APPWIDGET_CONFIGURE)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
        } else {
            Intent(context, MainActivity::class.java)
                .setAction(OPEN_WIDGET_ACTION)
                .putExtra(EXTRA_WIDGET_LOCATION, choice)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        val openIntent = PendingIntent.getActivity(context, id, open,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val targetProvider = AppWidgetManager.getInstance(context).getAppWidgetInfo(id)?.provider
            ?: ComponentName(context, AerisWidgetProvider::class.java)
        val refreshIntent = PendingIntent.getBroadcast(context, id,
            Intent().setComponent(targetProvider).setAction(REFRESH_ACTION)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

        if (targetProvider == ComponentName(context, AerisDailyWidgetProvider::class.java)) {
            // Use the selected city's local date. A cache from yesterday must
            // not relabel a past forecast as Today.
            val today = localNow?.toLocalDate()
                ?: location?.let { runCatching { LocalDate.now(ZoneId.of(it.timeZone)) }.getOrNull() }
            val byDate = snapshot?.days.orEmpty().associateBy { it.date }
            val dates = (0 until 7).map { today?.plusDays(it.toLong()) }
            val days = dates.map { date -> date?.let { byDate[it] } }
            val validRanges = days.filterNotNull().filter { day ->
                day.low != null && day.high != null && day.low <= day.high
            }
            // Scale the ranges to the seven displayed days.
            val min = validRanges.mapNotNull { it.low }.minOrNull()
            val max = validRanges.mapNotNull { it.high }.maxOrNull()
            // Small static chart strips, shared across the seven-day list variants.
            val current = currentRangeMarker(snapshot, nowMillis)
            val bars = days.mapIndexed { i, day ->
                dailyRangeBitmap(day?.low, day?.high, min, max, if (i == 0) current else null)
            }

            fun dailyLayout(layoutId: Int, listStyle: Boolean): RemoteViews {
                val v = RemoteViews(context.packageName, typography.layoutId(layoutId))
                applySurface(v)
                typography.label(v, layoutId, R.id.aw_city, city)
                typography.label(v, layoutId, R.id.aw_daily_title, "7-day outlook · ${preferences.temperature.symbol}")
                val creditedStatus = if (snapshot == null) status else "$status · Open-Meteo"
                typography.label(v, layoutId, R.id.aw_status, creditedStatus)
                v.setContentDescription(R.id.aw_city,
                    if (choice == WeatherLocation.CURRENT_AREA_ID && location != null)
                        "Last known device area: $city" else city)
                v.setContentDescription(R.id.aw_status, creditedStatus)
                tint(v, R.id.aw_city, "setTextColor", lightInk, darkInk)
                tint(v, R.id.aw_daily_title, "setTextColor", lightSecondary, darkSecondary)
                tint(v, R.id.aw_status, "setTextColor", lightSecondary, darkSecondary)
                tint(v, R.id.aw_refresh, "setImageTintList", lightSurface.accent.toArgb(), darkSurface.accent.toArgb())
                v.setContentDescription(R.id.aw_refresh, "Refresh Aeris weather")
                v.setOnClickPendingIntent(android.R.id.background, openIntent)
                v.setOnClickPendingIntent(R.id.aw_refresh, if (location != null) refreshIntent else openIntent)
                if (listStyle) {
                    for ((headerId, headerText) in listOf(
                        R.id.aw_daily_rain_label to "Precip.",
                        R.id.aw_daily_low_label to "Low",
                        R.id.aw_daily_high_label to "High"
                    )) {
                        typography.label(v, layoutId, headerId, headerText)
                        tint(v, headerId, "setTextColor", lightSecondary, darkSecondary)
                    }
                }
                val dayIds = intArrayOf(R.id.aw_daily_day1, R.id.aw_daily_day2, R.id.aw_daily_day3, R.id.aw_daily_day4, R.id.aw_daily_day5, R.id.aw_daily_day6, R.id.aw_daily_day7)
                val iconIds = intArrayOf(R.id.aw_daily_icon1, R.id.aw_daily_icon2, R.id.aw_daily_icon3, R.id.aw_daily_icon4, R.id.aw_daily_icon5, R.id.aw_daily_icon6, R.id.aw_daily_icon7)
                val rainIds = intArrayOf(R.id.aw_daily_rain1, R.id.aw_daily_rain2, R.id.aw_daily_rain3, R.id.aw_daily_rain4, R.id.aw_daily_rain5, R.id.aw_daily_rain6, R.id.aw_daily_rain7)
                val lowIds = intArrayOf(R.id.aw_daily_low1, R.id.aw_daily_low2, R.id.aw_daily_low3, R.id.aw_daily_low4, R.id.aw_daily_low5, R.id.aw_daily_low6, R.id.aw_daily_low7)
                val highIds = intArrayOf(R.id.aw_daily_high1, R.id.aw_daily_high2, R.id.aw_daily_high3, R.id.aw_daily_high4, R.id.aw_daily_high5, R.id.aw_daily_high6, R.id.aw_daily_high7)
                val rangeIds = intArrayOf(R.id.aw_daily_range1, R.id.aw_daily_range2, R.id.aw_daily_range3, R.id.aw_daily_range4, R.id.aw_daily_range5, R.id.aw_daily_range6, R.id.aw_daily_range7)
                for (i in days.indices) {
                    val date = dates[i]
                    val day = days[i]
                    val label = when {
                        date == null -> "—"
                        date == today -> "Today"
                        else -> date.format(dayFormatter)
                    }
                    typography.label(v, layoutId, dayIds[i], label)
                    glyph(v, iconIds[i], day?.condition)
                    v.setContentDescription(iconIds[i], day?.condition?.description ?: "Forecast unavailable")
                    typography.label(v, layoutId, rainIds[i], percentText(day?.rain))
                    v.setContentDescription(rainIds[i], "Precipitation chance: " + (day?.rain?.let { "$it percent" } ?: "unavailable"))
                    typography.label(v, layoutId, lowIds[i], (if (listStyle) "" else "L ") + preferences.temp(day?.low))
                    typography.label(v, layoutId, highIds[i], (if (listStyle) "" else "H ") + preferences.temp(day?.high))
                    v.setContentDescription(lowIds[i], "Low: " + (day?.low?.let { preferences.temp(it, full = true) } ?: "unavailable"))
                    v.setContentDescription(highIds[i], "High: " + (day?.high?.let { preferences.temp(it, full = true) } ?: "unavailable"))
                    tint(v, dayIds[i], "setTextColor", lightInk, darkInk)
                    tint(v, rainIds[i], "setTextColor", lightSecondary, darkSecondary)
                    tint(v, lowIds[i], "setTextColor", lightSecondary, darkSecondary)
                    tint(v, highIds[i], "setTextColor", lightInk, darkInk)
                    if (listStyle) {
                        v.setImageViewBitmap(rangeIds[i], bars[i])
                        if (i == 0 && current != null && day?.low != null && day.high != null &&
                            current in day.low..day.high) {
                            v.setContentDescription(dayIds[i], "Today, current temperature ${preferences.temp(current, full = true)}")
                        } else v.setContentDescription(dayIds[i], label)
                    }
                }
                return v
            }
            // Fixed 4 x 4 placement; all host size variants always show seven days.
            // A compact row/column layout prevents clipping on shorter rotated hosts.
            val response = RemoteViews(mapOf(
                SizeF(230f, 145f) to dailyLayout(R.layout.aeris_widget_daily_7_short, false),
                SizeF(230f, 230f) to dailyLayout(R.layout.aeris_widget_daily_7_compact, true),
                SizeF(230f, 300f) to dailyLayout(R.layout.aeris_widget_daily_7, true)
            ))
            AppWidgetManager.getInstance(context).updateAppWidget(id, response)
            return
        }

        val nextHours = if (snapshot != null && localNow != null)
            snapshot.hours.asSequence().filter { it.localTime.isAfter(localNow) }.take(5).toList()
        else emptyList()
        fun layout(layoutId: Int, hourCount: Int = 0, showDescription: Boolean = false,
                   hasDivider: Boolean = false): RemoteViews {
            val v = RemoteViews(context.packageName, typography.layoutId(layoutId))
            applySurface(v)
            typography.label(v, layoutId, R.id.aw_city, city)
            typography.label(v, layoutId, R.id.aw_temp, preferences.temp(snapshot?.temperature, full = true))
            typography.label(v, layoutId, R.id.aw_range, "H ${preferences.temp(snapshot?.high)}  L ${preferences.temp(snapshot?.low)}")
            val creditedStatus = if (snapshot != null && hourCount >= 3) "$status · Open-Meteo" else status
            typography.label(v, layoutId, R.id.aw_status, creditedStatus)
            v.setContentDescription(R.id.aw_status, if (snapshot == null) status else "$status · Weather by Open-Meteo")
            v.setContentDescription(R.id.aw_city,
                if (choice == WeatherLocation.CURRENT_AREA_ID && location != null) "Last known device area: $city" else city)
            glyph(v, R.id.aw_condition, snapshot?.condition)
            v.setContentDescription(R.id.aw_condition, snapshot?.condition?.description ?: "Weather unavailable")
            tint(v, R.id.aw_city, "setTextColor", lightInk, darkInk)
            tint(v, R.id.aw_temp, "setTextColor", lightInk, darkInk)
            tint(v, R.id.aw_range, "setTextColor", lightSecondary, darkSecondary)
            tint(v, R.id.aw_status, "setTextColor", lightSecondary, darkSecondary)
            if (showDescription) {
                typography.label(v, layoutId, R.id.aw_description, snapshot?.condition?.description ?: "Weather unavailable")
                tint(v, R.id.aw_description, "setTextColor", lightInk, darkInk)
            }
            tint(v, R.id.aw_refresh, "setImageTintList", lightSurface.accent.toArgb(), darkSurface.accent.toArgb())
            v.setContentDescription(R.id.aw_refresh, "Refresh Aeris weather")
            v.setOnClickPendingIntent(android.R.id.background, openIntent)
            v.setOnClickPendingIntent(R.id.aw_refresh, if (location != null) refreshIntent else openIntent)
            if (hasDivider) {
                tint(v, R.id.aw_divider, "setBackgroundTintList", lightSurface.muted.copy(alpha = 0.17f).toArgb(), darkSurface.muted.copy(alpha = 0.17f).toArgb())
            }
            if (hourCount > 0) {
                // Never label an already-past hour as the next forecast.
                val times = intArrayOf(R.id.aw_time1, R.id.aw_time2, R.id.aw_time3, R.id.aw_time4, R.id.aw_time5)
                val icons = intArrayOf(R.id.aw_icon1, R.id.aw_icon2, R.id.aw_icon3, R.id.aw_icon4, R.id.aw_icon5)
                val temps = intArrayOf(R.id.aw_hour1, R.id.aw_hour2, R.id.aw_hour3, R.id.aw_hour4, R.id.aw_hour5)
                for (i in 0 until hourCount) {
                    val hour = nextHours.getOrNull(i)
                    typography.label(v, layoutId, times[i], preferences.time(hour?.localTime, compact = true))
                    glyph(v, icons[i], hour?.condition)
                    v.setContentDescription(icons[i], hour?.condition?.description ?: "Unavailable")
                    typography.label(v, layoutId, temps[i], preferences.temp(hour?.temp))
                    v.setContentDescription(temps[i], preferences.temp(hour?.temp, full = true))
                    tint(v, times[i], "setTextColor", lightSecondary, darkSecondary)
                    tint(v, temps[i], "setTextColor", lightInk, darkInk)
                }
            }
            return v
        }

        // Responsive widths and heights in dp, not launcher cell counts.
        // Short allocations keep the compact side-by-side fallback; taller wide
        // allocations use a full-width hourly strip (four or five readings).
        val response = RemoteViews(mapOf(
            SizeF(120f, 120f) to layout(R.layout.aeris_widget_compact),
            SizeF(140f, 180f) to layout(R.layout.aeris_widget_compact_tall, showDescription = true),
            SizeF(230f, 120f) to layout(R.layout.aeris_widget_wide, hourCount = 3),
            SizeF(230f, 180f) to layout(R.layout.aeris_widget_wide_tall, 4, true, true),
            SizeF(230f, 205f) to layout(R.layout.aeris_widget_wide_roomy, 4, true, true),
            SizeF(320f, 180f) to layout(R.layout.aeris_widget_full_tall, 5, true, true),
            SizeF(320f, 205f) to layout(R.layout.aeris_widget_full_roomy, 5, true, true)
        ))
        AppWidgetManager.getInstance(context).updateAppWidget(id, response)
    }

    /** Static range chart; same teal-to-amber colours as the app, scaled to the visible days.
     *  A neutral translucent track remains legible in both light and dark mode. */
    private fun dailyRangeBitmap(low: Int?, high: Int?, min: Int?, max: Int?, current: Int?): Bitmap {
        val width = 192
        val height = 14
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = BitmapCanvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val h = height.toFloat()
        val w = width.toFloat()
        paint.color = 0x298799A4
        canvas.drawRoundRect(0f, 0f, w, h, h / 2, h / 2, paint)
        if (low == null || high == null || min == null || max == null || low > high) return bitmap
        val span = (max.toDouble() - min.toDouble()).coerceAtLeast(1.0)
        val start = (((low.toDouble() - min.toDouble()) / span).coerceIn(0.0, 1.0) * w).toFloat()
        val end = (((high.toDouble() - min.toDouble()) / span).coerceIn(0.0, 1.0) * w).toFloat()
        // Preserve a visible marker for equal high/low temperatures.
        val length = (end - start).coerceIn(6f, w)
        val left = start.coerceIn(0f, w - length)
        val right = left + length
        val radius = minOf(h / 2, length / 2)
        paint.color = android.graphics.Color.WHITE
        paint.shader = LinearGradient(left, 0f, right, 0f,
            0xFF73C6C0.toInt(), 0xFFF0BB69.toInt(), Shader.TileMode.CLAMP)
        canvas.drawRoundRect(left, 0f, right, h, radius, radius, paint)
        if (current != null && current in low..high) {
            paint.shader = null
            val x = (((current.toDouble() - min.toDouble()) / span) * w).toFloat().coerceIn(6f, w - 6f)
            paint.color = 0xFF183747.toInt()
            canvas.drawCircle(x, h / 2, 6f, paint)
            paint.color = android.graphics.Color.WHITE
            canvas.drawCircle(x, h / 2, 4f, paint)
        }
        return bitmap
    }

    private fun zone(snapshot: WeatherSnapshot): ZoneId =
        runCatching { ZoneId.of(snapshot.timeZone) }.getOrDefault(ZoneId.of("UTC"))


}

/** Per-widget city selection. The launcher owns the result contract. */
class AerisWidgetConfigureActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val widgetId = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        val resultIntent = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
        setResult(Activity.RESULT_CANCELED, resultIntent)
        val provider = AppWidgetManager.getInstance(this).getAppWidgetInfo(widgetId)?.provider
        if (widgetId == AppWidgetManager.INVALID_APPWIDGET_ID ||
            provider == null || provider !in widgetProviders(this)) {
            finish()
            return
        }
        enableEdgeToEdge()
        val dark = widgetDark(this)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
        val store = LocationStore(this)
        val prefs = WidgetPreferences(this)
        val cities = store.saved()
        val area = store.currentArea()
        val previous = prefs.choice(widgetId)
        val initial = previous?.takeIf { it == WeatherLocation.CURRENT_AREA_ID || cities.any { city -> city.id == it } }
            ?: if (area != null) WeatherLocation.CURRENT_AREA_ID else cities.firstOrNull()?.id ?: WeatherLocation.CURRENT_AREA_ID
        val base = if (dark) darkColorScheme() else lightColorScheme()
        val scheme = atmosphericScheme(base, skyPalette(null, null, dark), dark)
        setContent {
            MaterialTheme(colorScheme = scheme, typography = rememberAerisTypography()) {
                var selected by rememberSaveable { mutableStateOf(initial) }
                var saving by remember { mutableStateOf(false) }
                var error by remember { mutableStateOf<String?>(null) }
                val scope = rememberCoroutineScope()
                Surface(Modifier.fillMaxSize()) {
                    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(20.dp)) {
                        Text("Weather widget", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(8.dp))
                        Text("Choose a location", style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(12.dp))
                        LazyColumn(Modifier.weight(1f).selectableGroup()) {
                            item {
                                ChoiceRow("Current location", area?.let { "Last known area · ${it.name}" }
                                    ?: "Set up your area in Aeris", selected == WeatherLocation.CURRENT_AREA_ID) {
                                    selected = WeatherLocation.CURRENT_AREA_ID
                                }
                                Text("Uses the last area confirmed in Aeris. No background location access.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(start = 12.dp, bottom = 16.dp))
                                HorizontalDivider()
                            }
                            items(cities, key = { it.id }) { city ->
                                ChoiceRow(city.name, city.subtitle, selected == city.id) { selected = city.id }
                                HorizontalDivider()
                            }
                        }
                        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                        Spacer(Modifier.height(12.dp))
                        Button(
                            enabled = !saving,
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                saving = true
                                val choice = selected
                                scope.launch {
                                    try {
                                        withContext(Dispatchers.IO) {
                                            prefs.save(widgetId, choice)
                                            WidgetRenderer.render(applicationContext, widgetId)
                                            WidgetCoordinator.schedulePeriodic(applicationContext)
                                            WidgetCoordinator.requestRefresh(applicationContext, widgetId, force = false, replace = true)
                                        }
                                        setResult(Activity.RESULT_OK, resultIntent)
                                        finish()
                                    } catch (cancelled: CancellationException) {
                                        throw cancelled
                                    } catch (failure: Exception) {
                                        Log.w(WIDGET_TAG, "Widget configuration failed: ${failure.javaClass.simpleName}")
                                        withContext(Dispatchers.IO) {
                                            if (previous == null) prefs.remove(widgetId) else prefs.save(widgetId, previous)
                                            runCatching { WidgetRenderer.render(applicationContext, widgetId) }
                                        }
                                        error = "Couldn't set up the widget. Please try again."
                                        saving = false
                                    }
                                }
                            }
                        ) { Text(if (saving) "Setting up…" else "Use this location") }
                        TextButton(onClick = { finish() }, enabled = !saving, modifier = Modifier.fillMaxWidth()) {
                            Text("Cancel")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChoiceRow(title: String, subtitle: String, selected: Boolean, onSelect: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().selectable(selected = selected, role = Role.RadioButton, onClick = onSelect)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = selected, onClick = null, modifier = Modifier.padding(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleMedium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
