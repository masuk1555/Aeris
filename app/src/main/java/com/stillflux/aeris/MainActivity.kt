package com.stillflux.aeris

import android.os.Bundle
import android.content.Intent
import android.os.SystemClock
import android.os.PowerManager
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.BackHandler
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class MainActivity : ComponentActivity() {
    private var foreground by mutableStateOf(false)
    private var widgetLocation by mutableStateOf<String?>(null)

    private fun acceptWidgetIntent(intent: Intent) {
        if (intent.action == OPEN_WIDGET_ACTION) {
            widgetLocation = intent.getStringExtra(EXTRA_WIDGET_LOCATION)
            intent.removeExtra(EXTRA_WIDGET_LOCATION)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        acceptWidgetIntent(intent)
        setIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        foreground = true
    }

    override fun onPause() {
        foreground = false
        super.onPause()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        acceptWidgetIntent(intent)
        enableEdgeToEdge()
        setContent {
            AerisApp(
                foreground = foreground,
                widgetLocationId = widgetLocation,
                onWidgetLocationOpened = { widgetLocation = null }
            ) { lightStatusBar, lightNavigationBar ->
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    // The system bars are transparent over Compose's own
                    // inset backgrounds. Choose icon contrast from those colours.
                    isAppearanceLightStatusBars = lightStatusBar
                    isAppearanceLightNavigationBars = lightNavigationBar
                }
            }
        }
    }
}

/*
 * Aeris / Stillflux — Phase 7 worldwide weather dashboard.
 * Weather data is model-based; Open-Meteo and CAMS attribution below.
 * The existing visual identity and native Material 3 components are retained.
 */

internal enum class Appearance { SYSTEM, LIGHT, DARK }

private val LightScheme = lightColorScheme(
    primary = Color(0xFF214F75),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD5E8F8),
    onPrimaryContainer = Color(0xFF12354E),
    secondary = Color(0xFF486477),
    secondaryContainer = Color(0xFFDFEAF0),
    onSecondaryContainer = Color(0xFF203C4C),
    background = Color(0xFFF2F6F8),
    onBackground = Color(0xFF172C37),
    surface = Color(0xFFF8FAFC),
    onSurface = Color(0xFF172C37),
    surfaceVariant = Color(0xFFE4EDF2),
    onSurfaceVariant = Color(0xFF4A606C),
    outline = Color(0xFF78909D),
    outlineVariant = Color(0xFFCFDDE4)
)

private val DarkScheme = darkColorScheme(
    primary = Color(0xFFA8D7F6),
    onPrimary = Color(0xFF12374C),
    primaryContainer = Color(0xFF213C50),
    onPrimaryContainer = Color(0xFFD7EBF8),
    secondary = Color(0xFFB4CBD9),
    secondaryContainer = Color(0xFF223742),
    onSecondaryContainer = Color(0xFFD6E7ED),
    background = Color(0xFF080E13),
    onBackground = Color(0xFFEBF3F8),
    surface = Color(0xFF131F28),
    onSurface = Color(0xFFEBF3F8),
    surfaceVariant = Color(0xFF21313D),
    onSurfaceVariant = Color(0xFFB3C6D1),
    outline = Color(0xFF758F9E),
    outlineVariant = Color(0xFF344653)
)

/** Session-local state, one forecast per coordinates/ID. No city can inherit another's data. */
private class PageWeatherState {
    var snapshot by mutableStateOf<WeatherSnapshot?>(null)
    var cacheLoaded by mutableStateOf(false)
    var isRefreshing by mutableStateOf(false)
    var isCached by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    var notice by mutableStateOf<String?>(null)
    var refreshRequest by mutableIntStateOf(0)
    var handledRefresh = 0
    var lastAttempt = -1L
}

private const val AREA_CHECK_INTERVAL_MS = 60_000L
private const val AREA_STATIONARY_INTERVAL_MS = 120_000L
private const val AREA_MAX_INTERVAL_MS = 300_000L

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AerisApp(
    foreground: Boolean,
    widgetLocationId: String?,
    onWidgetLocationOpened: () -> Unit,
    onSystemBarAppearance: (Boolean, Boolean) -> Unit
) {
    val context = LocalContext.current.applicationContext
    val visualPrefs = remember(context) {
        context.getSharedPreferences("aeris_visuals_v1", android.content.Context.MODE_PRIVATE)
    }
    var appearanceName by rememberSaveable {
        mutableStateOf(visualPrefs.getString("appearance", Appearance.SYSTEM.name) ?: Appearance.SYSTEM.name)
    }
    var skyMotion by rememberSaveable { mutableStateOf(visualPrefs.getBoolean("sky_motion", true)) }
    val appearance = runCatching { Appearance.valueOf(appearanceName) }.getOrDefault(Appearance.SYSTEM)
    val dark = when (appearance) {
        Appearance.SYSTEM -> isSystemInDarkTheme()
        Appearance.LIGHT -> false
        Appearance.DARK -> true
    }

    val systemMotionAllowed = rememberSystemMotionAllowed(foreground)
    val baseScheme = if (dark) DarkScheme else LightScheme
    val engine = remember(context) { WeatherEngine(context) }
    val store = remember(context) { LocationStore(context) }
    val scope = rememberCoroutineScope()
    var currentArea by remember(store) { mutableStateOf(store.currentArea()) }
    var savedLocations by remember(store) { mutableStateOf(store.saved()) }
    var following by remember(store) { mutableStateOf(store.followsLocation()) }
    var showLocations by rememberSaveable { mutableStateOf(false) }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var preferences by remember(context) { mutableStateOf(WeatherPreferencesStore.read(context)) }
    BackHandler(enabled = showSettings) { showSettings = false }
    // Stable independent page identity; page zero exists even without permission.
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { savedLocations.size + 1 })
    val settled = pagerState.settledPage.coerceIn(0, savedLocations.size)
    val currentPage = settled == 0
    val activeLocation = if (currentPage) currentArea else savedLocations.getOrNull(settled - 1)
    val pageReady = foreground && !showLocations && !showSettings && !pagerState.isScrollInProgress
    val pageStates = remember { LinkedHashMap<String, PageWeatherState>(12, 0.75f, true) }
    val mountedPageStates = remember { mutableSetOf<PageWeatherState>() }
    val listStates = remember { mutableMapOf<String, LazyListState>() }

    // Chrome follows the visible city, not the device's base theme.
    // Use currentPage for the colour/indicator and settledPage for fetching.
    val visiblePage = pagerState.currentPage.coerceIn(0, savedLocations.size)
    val visibleLocation = if (visiblePage == 0) currentArea else savedLocations.getOrNull(visiblePage - 1)
    val visibleState = visibleLocation?.let { pageStates.getOrPut(it.cacheKey) { PageWeatherState() } }
    val visibleWeather = visibleState?.snapshot
    // Keep the visible and actually composed pages alive. Only inactive
    // page snapshots may be evicted; disk cache and scroll positions stay.
    val protectedVisibleState by rememberUpdatedState(visibleState)
    fun trimPageStates() {
        var retained = pageStates.values.count { it.cacheLoaded }
        if (retained <= 8) return
        // Keep each lightweight PageWeatherState identity so reused pager
        // content and root chrome cannot end up referencing different objects.
        for (state in pageStates.values) {
            if (retained <= 8) break
            if (state.cacheLoaded && state !in mountedPageStates && state !== protectedVisibleState) {
                state.snapshot = null
                state.cacheLoaded = false
                state.error = null
                state.notice = null
                retained--
            }
        }
        Log.d("AerisPerf", "Retained page forecasts=$retained")
    }
    val chromePalette = remember(visibleWeather?.condition, visibleWeather?.isDay, dark) {
        skyPalette(visibleWeather?.condition, visibleWeather?.isDay, dark)
    }
    val chromeScheme = remember(baseScheme, chromePalette, dark) {
        atmosphericScheme(baseScheme, chromePalette, dark)
    }
    SideEffect {
        onSystemBarAppearance(
            (if (showSettings) chromeScheme.background else chromePalette.screenTop).luminance() > 0.32f,
            chromeScheme.background.luminance() > 0.32f
        )
    }
    var lastAreaAttempt by remember { mutableLongStateOf(-1L) }
    var areaInterval by remember { mutableLongStateOf(AREA_CHECK_INTERVAL_MS) }
    var areaFailures by remember { mutableIntStateOf(0) }
    var areaError by remember { mutableStateOf<String?>(null) }

    // A widget tap goes directly to its selected location, while preserving
    // the current-location-first page ordering.
    LaunchedEffect(widgetLocationId) {
        val requested = widgetLocationId ?: return@LaunchedEffect
        showSettings = false
        val index = if (requested == WeatherLocation.CURRENT_AREA_ID) 0
            else savedLocations.indexOfFirst { it.id == requested }.let { if (it < 0) -1 else it + 1 }
        if (index >= 0) {
            showLocations = false
            pagerState.scrollToPage(index)
        } else {
            showLocations = true
        }
        onWidgetLocationOpened()
    }

    // Only redraw installed widgets from the cache when visual/location
    // preferences change. This never starts background location acquisition.
    LaunchedEffect(currentArea?.cacheKey, currentArea?.name, savedLocations, dark, appearanceName, preferences) {
        // Coalesce rapid settings changes; the final preference is already saved.
        delay(250L)
        withContext(Dispatchers.IO) {
            runCatching { WidgetCoordinator.renderFromCache(context) }
                .onFailure { Log.w("AerisWidget", "Cache redraw failed: ${it.javaClass.simpleName}") }
        }
    }

    fun updateArea(area: WeatherLocation) {
        val old = currentArea
        store.setCurrentArea(area)
        currentArea = area
        if (old != null && old.cacheKey != area.cacheKey) {
            pageStates.remove(old.cacheKey)
            scope.launch(Dispatchers.IO) { engine.clearCache(old) }
        } else {
            // A repeated manual detection can improve an area name without
            // changing its weather-grid identity.
            pageStates[area.cacheKey]?.let { state ->
                state.snapshot = state.snapshot?.copy(city = area.name, country = area.subtitle)
            }
        }
    }

    fun forgetCurrentArea() {
        // Settings is open, so automatic acquisition and the current-page fetch are paused.
        store.clearCurrentArea()
        following = false
        currentArea = null
        areaError = null
        lastAreaAttempt = -1L
        areaInterval = AREA_CHECK_INTERVAL_MS
        areaFailures = 0
        pageStates.keys.removeAll { it.startsWith("${WeatherLocation.CURRENT_AREA_ID}_") }
        listStates.remove(WeatherLocation.CURRENT_AREA_ID)
        // Invalidate cached data and write tickets immediately. The existing
        // area-change effect refreshes widgets from the now-empty local state.
        engine.clearDeviceAreaCache()
    }

    fun changeFollowing(enable: Boolean) {
        following = enable
        store.setFollowing(enable)
        areaError = null
        if (enable) {
            lastAreaAttempt = -1L
            areaInterval = AREA_CHECK_INTERVAL_MS
            areaFailures = 0
        }
    }

    fun jumpToPage(index: Int, closeDialog: Boolean = false) {
        scope.launch {
            val target = index.coerceIn(0, savedLocations.size)
            // Direct selection from the Locations dialogue stays available.
            pagerState.scrollToPage(target)
            if (closeDialog) showLocations = false
        }
    }

    // User explicitly opts in through Locations. A periodic, bounded acquisition
    // runs only while the current-area page is settled and the activity resumed.
    // Automatic updates use balanced accuracy, rounded coordinates and a distance
    // threshold. No location listeners or network polling run in the background.
    LaunchedEffect(following, pageReady, currentPage) {
        if (!following || !pageReady || !currentPage) return@LaunchedEffect
        while (currentCoroutineContext().isActive) {
            if (!hasCoarseLocation(context)) {
                areaError = if (currentArea != null) "Location access is off. Showing the last known area."
                    else "Location access is off. Open Locations to enable it."
                return@LaunchedEffect
            }
            val powerSaver = context.getSystemService(PowerManager::class.java)?.isPowerSaveMode == true
            val interval = if (powerSaver) AREA_MAX_INTERVAL_MS else areaInterval
            val elapsed = SystemClock.elapsedRealtime() - lastAreaAttempt
            if (lastAreaAttempt >= 0L && elapsed < interval) delay(interval - elapsed)
            lastAreaAttempt = SystemClock.elapsedRealtime()
            try {
                val moved = locateMovedArea(context, currentArea)
                if (moved != null) updateArea(moved)
                areaFailures = 0
                areaInterval = if (moved != null) AREA_CHECK_INTERVAL_MS else AREA_STATIONARY_INTERVAL_MS
                areaError = null
                Log.d("AerisPerf", "Automatic area check complete; next interval=${areaInterval / 1000}s")
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: SecurityException) {
                areaError = if (currentArea != null) "Location access is off. Showing the last known area."
                    else "Location access is off. Open Locations to enable it."
                return@LaunchedEffect
            } catch (failure: Exception) {
                areaFailures = (areaFailures + 1).coerceAtMost(3)
                areaInterval = (AREA_CHECK_INTERVAL_MS * (1L shl areaFailures)).coerceAtMost(AREA_MAX_INTERVAL_MS)
                Log.d("AerisPerf", "Automatic area check backoff=${areaInterval / 1000}s")
                Log.d("AerisLocation", "Foreground follow check unavailable: ${failure.javaClass.simpleName}")
                areaError = if (currentArea != null) "Couldn't get a fresh area. Showing the last known location."
                    else "Current area unavailable. Tap Locations to try again."
            }
            // Loop throttles by elapsed monotonic time, including acquisition duration.
        }
    }

    val typography = rememberAerisTypography()
    MaterialTheme(colorScheme = chromeScheme, typography = typography) {
        CompositionLocalProvider(LocalWeatherPreferences provides preferences) {
            Surface(modifier = Modifier.fillMaxSize(), color = chromeScheme.background) {
                if (showSettings) {
                    AerisSettings(
                        appearance = appearance,
                        onAppearance = {
                            appearanceName = it.name
                            visualPrefs.edit().putString("appearance", it.name).apply()
                        },
                        skyMotion = skyMotion,
                        onSkyMotion = {
                            skyMotion = it
                            visualPrefs.edit().putBoolean("sky_motion", it).apply()
                        },
                        preferences = preferences,
                        onPreferences = {
                            WeatherPreferencesStore.save(context, it)
                            preferences = it
                        },
                        snapshot = visibleWeather,
                        dark = dark,
                        hasCurrentArea = currentArea != null || following,
                        onForgetArea = ::forgetCurrentArea,
                        onBack = { showSettings = false }
                    )
                } else {
                    Column(
                        Modifier.fillMaxSize().windowInsetsPadding(
                            WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)
                        )
                    ) {
                        // Fill the complete status-bar/cutout inset with exactly the
                        // same sky colour used at the top of the weather dashboard.
                        Spacer(
                            Modifier.fillMaxWidth()
                                .background(chromePalette.screenTop)
                                .windowInsetsTopHeight(WindowInsets.safeDrawing)
                        )
                        HorizontalPager(
                            state = pagerState,
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            key = { index ->
                                if (index == 0) WeatherLocation.CURRENT_AREA_ID
                                else savedLocations.getOrNull(index - 1)?.id ?: "removed_$index"
                            }
                        ) { page ->
                            val isCurrent = page == 0
                            val location = if (isCurrent) currentArea else savedLocations.getOrNull(page - 1)
                            val pageId = if (isCurrent) WeatherLocation.CURRENT_AREA_ID
                                else location?.id ?: "unavailable_$page"
                            val listState = remember(pageId) { listStates.getOrPut(pageId) { LazyListState() } }
                            val state = remember(location?.cacheKey) {
                                location?.let { pageStates.getOrPut(it.cacheKey) { PageWeatherState() } }
                            }
                            DisposableEffect(state) {
                                if (state != null) mountedPageStates.add(state)
                                onDispose {
                                    if (state != null) mountedPageStates.remove(state)
                                    trimPageStates()
                                }
                            }
                            val active = pageReady && page == settled
                            val currentStatus = if (isCurrent) when {
                                !following && location != null -> "Last known area · Follow location is off."
                                following -> areaError
                                else -> null
                            } else null
                            LocationWeatherPage(
                                location = location,
                                currentPage = isCurrent,
                                state = state,
                                listState = listState,
                                engine = engine,
                                onWeatherUpdated = { id ->
                                    scope.launch(Dispatchers.IO) {
                                        runCatching { WidgetCoordinator.renderFromCache(context, id) }
                                            .onFailure { Log.w("AerisWidget", "Cache redraw failed: ${it.javaClass.simpleName}") }
                                    }
                                },
                                active = active,
                                dark = dark,
                                baseScheme = baseScheme,
                                onSettings = { showSettings = true },
                                animateSky = active && skyMotion && systemMotionAllowed,
                                currentStatus = currentStatus,
                                onLocations = { showLocations = true }
                            )
                        }
                        PageIndicators(
                            selected = visiblePage,
                            count = savedLocations.size + 1,
                            modifier = Modifier.fillMaxWidth()
                                .background(chromeScheme.background)
                                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))
                        )
                    }
                    if (showLocations) {
                        LocationsDialog(
                            active = activeLocation,
                            saved = savedLocations,
                            currentArea = currentArea,
                            currentPage = currentPage,
                            following = following,
                            foreground = foreground,
                            onSelect = { place ->
                                savedLocations = store.saveCity(place)
                                val index = savedLocations.indexOfFirst { it.id == place.id }
                                jumpToPage(index + 1, closeDialog = true)
                            },
                            onUseArea = { area ->
                                updateArea(area)
                                changeFollowing(true)
                                lastAreaAttempt = SystemClock.elapsedRealtime()
                                jumpToPage(0, closeDialog = true)
                            },
                            onCurrentPage = { jumpToPage(0, closeDialog = true) },
                            onFollowChanged = ::changeFollowing,
                            onRemove = { place ->
                                // Selected cities cannot be removed from this list; current
                                // location is never a removable saved-city row.
                                if (activeLocation?.id != place.id) {
                                    savedLocations = store.removeCity(place)
                                    pageStates.remove(place.cacheKey)
                                    listStates.remove(place.id)
                                    scope.launch(Dispatchers.IO) { engine.clearCache(place) }
                                }
                            },
                            onClose = { showLocations = false }
                        )
                    }
                }
            }
        }
    }
}

/**
 * Display-only navigation position. No touch targets or page-jump controls.
 * Keep a centred window for unusually long saved-location lists.
 */
@Composable
private fun PageIndicators(selected: Int, count: Int, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    BoxWithConstraints(
        modifier = modifier.height(28.dp).clearAndSetSemantics {
            contentDescription = if (selected == 0) "Current location, page 1 of $count"
                else "Saved city, page ${selected + 1} of $count"
        },
        contentAlignment = Alignment.Center
    ) {
        val capacity = ((maxWidth - 24.dp) / 16.dp).toInt().coerceIn(3, 15)
        val visibleCount = minOf(count, capacity)
        val start = (selected - visibleCount / 2).coerceIn(0, count - visibleCount)
        Row(
            horizontalArrangement = Arrangement.spacedBy(7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            repeat(visibleCount) { slot ->
                val index = start + slot
                val active = index == selected
                val overflow = (slot == 0 && start > 0) ||
                    (slot == visibleCount - 1 && index < count - 1)
                // Constant slot sizes keep the other dots from shifting.
                Box(Modifier.size(9.dp), contentAlignment = Alignment.Center) {
                    Box(
                        Modifier.size(if (active) 9.dp else if (overflow) 4.dp else 6.dp)
                            .background(
                                if (active) cs.primary else cs.onSurfaceVariant.copy(alpha = 0.38f),
                                CircleShape
                            )
                    )
                }
            }
        }
    }
}

/**
 * A boundary for cards with their own horizontal gestures.
 *
 * The child gets its normal Main-pass pointer events first. For a horizontal
 * drag starting inside this card, consume any movement left over before the
 * outer HorizontalPager receives it. Never consume taps or vertical drags.
 * The nested-scroll connection also stops unused horizontal deltas and fling
 * velocity at the card, including at either end of the hourly LazyRow.
 */
private object CardHorizontalBoundary : NestedScrollConnection {
    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset =
        Offset(available.x, 0f)

    override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity =
        Velocity(available.x, 0f)
}

private fun Modifier.excludeCitySwipe(): Modifier =
    nestedScroll(CardHorizontalBoundary).pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Main)
            var total = Offset.Zero
            var axis = 0 // 0 undecided, 1 horizontal, 2 vertical
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Main)
                val pointer = event.changes.firstOrNull { it.id == down.id }
                if (pointer != null && pointer.pressed) {
                    total += pointer.position - pointer.previousPosition
                    if (axis == 0 && maxOf(abs(total.x), abs(total.y)) >= viewConfiguration.touchSlop) {
                        axis = if (abs(total.x) >= abs(total.y)) 1 else 2
                    }
                }
                if (axis == 1) {
                    // Leaf handlers have already received the change; stop
                    // the outer pager, not the chart or hourly row.
                    event.changes.forEach { change ->
                        if (change.pressed && change.position != change.previousPosition) change.consume()
                    }
                }
                if (event.changes.none { it.pressed }) break
            }
        }
    }

/** Read cached forecasts for lazily composed pages; fetch only the settled page. */
@Composable
private fun LocationWeatherPage(
    location: WeatherLocation?,
    currentPage: Boolean,
    state: PageWeatherState?,
    listState: LazyListState,
    engine: WeatherEngine,
    onWeatherUpdated: (String) -> Unit,
    active: Boolean,
    dark: Boolean,
    baseScheme: ColorScheme,
    onSettings: () -> Unit,
    animateSky: Boolean,
    currentStatus: String?,
    onLocations: () -> Unit
) {
    LaunchedEffect(location?.cacheKey, state) {
        if (location == null || state == null || state.cacheLoaded) return@LaunchedEffect
        state.snapshot = withContext(Dispatchers.IO) { engine.readCache(location) }
        state.isCached = state.snapshot != null
        state.cacheLoaded = true
    }
    LaunchedEffect(location?.cacheKey, active, state?.cacheLoaded, state?.refreshRequest) {
        if (!active || location == null || state == null || !state.cacheLoaded) return@LaunchedEffect
        // The widget could have refreshed this city's disk cache while the app
        // was away. Pick up that newer data before deciding to use the network.
        val shared = withContext(Dispatchers.IO) { engine.readCache(location) }
        if (shared != null && shared.fetchedAtMillis > (state.snapshot?.fetchedAtMillis ?: 0L)) {
            state.snapshot = shared
            state.isCached = true
            state.error = null
        }
        val force = state.handledRefresh != state.refreshRequest
        val age = state.snapshot?.let { System.currentTimeMillis() - it.fetchedAtMillis }
        if (!force && age != null && age in 0L..WeatherEngine.FRESH_FOR_MS) return@LaunchedEffect
        val elapsed = SystemClock.elapsedRealtime() - state.lastAttempt
        if (state.lastAttempt >= 0L && elapsed < WeatherEngine.REFRESH_COOLDOWN_MS) {
            if (force) {
                state.handledRefresh = state.refreshRequest
                state.notice = "Try again in ${(WeatherEngine.REFRESH_COOLDOWN_MS - elapsed + 999L) / 1000L} seconds."
                return@LaunchedEffect
            }
            // A cancelled fetch on a rapid swipe is allowed to retry after cooldown.
            delay(WeatherEngine.REFRESH_COOLDOWN_MS - elapsed)
        }
        state.handledRefresh = state.refreshRequest
        state.lastAttempt = SystemClock.elapsedRealtime()
        state.error = null
        state.notice = null
        state.isRefreshing = true
        try {
            val previousFetch = state.snapshot?.fetchedAtMillis ?: 0L
            val result = withContext(Dispatchers.IO) { engine.fetch(location, force) }
            state.snapshot = result
            state.isCached = false
            // The weather screen no longer waits for widget bitmap generation.
            if (result.fetchedAtMillis > previousFetch) onWeatherUpdated(location.id)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            Log.w("AerisWeather", "Forecast update failed: ${failure.javaClass.simpleName}")
            state.isCached = state.snapshot != null
            state.error = if (state.snapshot == null) "Weather unavailable. Check your connection and try again."
                else "Couldn't refresh. Showing the last saved forecast."
        } finally {
            state.isRefreshing = false
        }
    }

    val snapshot = state?.snapshot
    val palette = remember(snapshot?.condition, snapshot?.isDay, dark) {
        skyPalette(snapshot?.condition, snapshot?.isDay, dark)
    }
    val scheme = remember(palette, dark, baseScheme) { atmosphericScheme(baseScheme, palette, dark) }
    // Inherit the single Stillflux typography from the app-wide theme.
    MaterialTheme(colorScheme = scheme) {
        WeatherDashboard(
            palette = palette, onSettings = onSettings,
            animateSky = animateSky, active = active,
            location = location, currentPage = currentPage, listState = listState,
            onLocations = onLocations, snapshot = snapshot,
            isRefreshing = state != null && (!state.cacheLoaded || state.isRefreshing),
            isCached = state?.isCached == true,
            error = state?.error,
            notice = listOfNotNull(currentStatus, state?.notice).joinToString("\n").takeIf { it.isNotBlank() },
            onRefresh = {
                if (state == null) onLocations()
                else if (active && state.cacheLoaded && !state.isRefreshing) state.refreshRequest++
            }
        )
    }
}

@Composable
private fun WeatherDashboard(
    palette: SkyPalette,
    onSettings: () -> Unit,
    animateSky: Boolean,
    active: Boolean,
    location: WeatherLocation?,
    currentPage: Boolean,
    listState: LazyListState,
    onLocations: () -> Unit,
    snapshot: WeatherSnapshot?,
    isRefreshing: Boolean,
    isCached: Boolean,
    error: String?,
    notice: String?,
    onRefresh: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val backdrop = remember(palette.screenTop, cs.background) {
        Brush.verticalGradient(listOf(palette.screenTop,
            lerp(cs.background, palette.screenTop, 0.35f), cs.background))
    }
    val uri = LocalUriHandler.current
    val heroVisible by remember(listState) {
        derivedStateOf {
            val info = listState.layoutInfo
            info.visibleItemsInfo.any { item ->
                item.key == "current_weather" &&
                    minOf(item.offset + item.size, info.viewportEndOffset) -
                    maxOf(item.offset, info.viewportStartOffset) > item.size * 0.35f
            }
        }
    }
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize()
            .background(backdrop),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Header(onSettings, snapshot, isRefreshing, isCached, onRefresh, onLocations, active)
        }
        if (error != null || notice != null) {
            item {
                Surface(shape = RoundedCornerShape(16.dp), color = cs.secondaryContainer) {
                    Text(listOfNotNull(error, notice).joinToString("\n"), modifier = Modifier.padding(12.dp),
                        color = cs.onSecondaryContainer, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        if (snapshot != null) {
            item(key = "current_weather") {
                CurrentWeather(palette, snapshot, animateSky && heroVisible)
            }
            item(key = "hourly_forecast") {
                Box(Modifier.fillMaxWidth().excludeCitySwipe()) {
                    HourlyForecast(snapshot.hours, isCached)
                }
            }
            item(key = "forecast_trends") {
                Box(Modifier.fillMaxWidth().excludeCitySwipe()) {
                    key(location?.cacheKey) { ForecastTrends(snapshot, isCached) }
                }
            }
            item {
                val today = runCatching { java.time.LocalDate.now(java.time.ZoneId.of(snapshot.timeZone)) }.getOrNull()
                DailyForecast(snapshot.days, today, currentRangeMarker(snapshot))
            }
            item {
                Text("Conditions", style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 4.dp))
            }
            atmosphericItems(snapshot)
        } else {
            item {
                Panel {
                    if (location != null) {
                        Text(location.name, style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold)
                        Text(location.subtitle, color = cs.onSurfaceVariant)
                        Spacer(Modifier.height(8.dp))
                        Text(if (isRefreshing) "Downloading weather…" else "No forecast is available yet.",
                            color = cs.onSurfaceVariant)
                    } else if (currentPage) {
                        AerisHeading(AerisSymbol.TARGET, "Current location")
                        Spacer(Modifier.height(10.dp))
                        Text("Set up your area to follow local weather while this page is open.",
                            color = cs.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.height(10.dp))
                        Button(onClick = onLocations) {
                            AerisIcon(AerisSymbol.TARGET, Modifier.size(20.dp), tint = cs.onPrimary)
                            Spacer(Modifier.width(8.dp))
                            Text("Set up location")
                        }
                    } else {
                        Text("Location unavailable", style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        }
        item {
            Column(Modifier.fillMaxWidth().padding(vertical = 9.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier.clearAndSetSemantics { contentDescription = "Aeris by Stillflux" }
                ) {
                    AerisWordmark(height = 15.dp, color = cs.onSurfaceVariant, description = null)
                    Text("by Stillflux", color = cs.onSurfaceVariant,
                        style = MaterialTheme.typography.labelMedium)
                }
                TextButton(onClick = { uri.openUri("https://open-meteo.com/") }) {
                    Text("Weather: Open-Meteo • Air quality: CAMS ENSEMBLE via Open-Meteo",
                        textAlign = TextAlign.Center, style = MaterialTheme.typography.labelSmall)
                }
                TextButton(onClick = { uri.openUri("https://www.geonames.org/") }) {
                    Text("Location search: GeoNames", style = MaterialTheme.typography.labelSmall)
                }
                TextButton(onClick = { uri.openUri("https://open-meteo.com/en/license") }) {
                    Text("CC BY 4.0 · Values formatted and converted",
                        textAlign = TextAlign.Center, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

@Composable
private fun Header(
    onSettings: () -> Unit,
    snapshot: WeatherSnapshot?, isRefreshing: Boolean, isCached: Boolean, onRefresh: () -> Unit,
    onLocations: () -> Unit,
    active: Boolean
) {
    val preferences = LocalWeatherPreferences.current
    var clock by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(active, snapshot?.fetchedAtMillis) {
        clock = System.currentTimeMillis()
        if (active && snapshot != null) {
            while (currentCoroutineContext().isActive) {
                val age = clock - snapshot.fetchedAtMillis
                // Just-now and minute labels change only on a minute boundary,
                // hour labels only on an hour boundary, absolute times not at all.
                val interval = when {
                    age < 0L -> 60_000L
                    age < 3_600_000L -> 60_000L
                    age < 86_400_000L -> 3_600_000L
                    else -> break
                }
                val wait = if (age < 0L) interval else interval - age % interval
                delay(wait.coerceAtLeast(250L))
                clock = System.currentTimeMillis()
            }
        }
    }
    var showTimes by remember(snapshot?.city, snapshot?.timeZone) { mutableStateOf(false) }
    val uri = LocalUriHandler.current
    val cs = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                AerisWordmark(height = 30.dp, color = cs.onBackground)
            }
            AerisAction(AerisSymbol.LOCATIONS, "Locations", onLocations, tonal = true)
            if (isRefreshing) {
                Box(Modifier.size(48.dp).semantics { contentDescription = "Updating weather" },
                    contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                }
            } else {
                AerisAction(AerisSymbol.REFRESH, "Refresh weather", onRefresh, tonal = true)
            }
            AerisAction(AerisSymbol.SETTINGS, "Settings", onSettings, tonal = true)
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f)
            .clip(RoundedCornerShape(12.dp))
            .then(if (snapshot != null) Modifier.clickable(
                role = Role.Button,
                onClickLabel = "Forecast time details",
                onClick = { showTimes = true }
            ) else Modifier)
            .padding(start = 2.dp, end = 4.dp, top = 5.dp, bottom = 5.dp)
            .heightIn(min = 32.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            AerisIcon(if (isCached) AerisSymbol.SAVED else AerisSymbol.CLOCK,
                Modifier.size(17.dp), tint = cs.onSurfaceVariant)
            Text(
                when {
                    snapshot == null && isRefreshing -> "Getting forecast…"
                    snapshot == null -> "No saved forecast"
                    isRefreshing -> "Updating…"
                    isCached -> "Saved · ${relativeUpdate(snapshot, clock, preferences)}"
                    else -> "Updated · ${relativeUpdate(snapshot, clock, preferences)}"
                },
                modifier = Modifier.weight(1f, fill = false), style = MaterialTheme.typography.labelMedium,
                color = cs.onSurfaceVariant
            )
            if (snapshot != null) AerisIcon(AerisSymbol.INFO,
                Modifier.size(16.dp), tint = cs.onSurfaceVariant)
        }
        if (snapshot != null) {
            TextButton(
                onClick = { uri.openUri("https://open-meteo.com/") },
                contentPadding = PaddingValues(horizontal = 4.dp)
            ) {
                Text("Open-Meteo", style = MaterialTheme.typography.labelMedium,
                    color = cs.onSurfaceVariant)
            }
        }
        }
    }
    if (showTimes && snapshot != null) {
        AlertDialog(
            onDismissRequest = { showTimes = false },
            title = { Text("Forecast times") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Times in ${snapshot.city} (${snapshot.timeZone}).",
                        style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(if (isCached) "Saved at" else "Updated at",
                            style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
                        Text(preferences.updated(snapshot, details = true), style = MaterialTheme.typography.titleMedium)
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text("Weather valid at", style = MaterialTheme.typography.labelMedium,
                            color = cs.onSurfaceVariant)
                        Text(preferences.modelTime(snapshot), style = MaterialTheme.typography.titleMedium)
                    }
                    Text("The update time is when Aeris received the forecast. The valid time is the time represented by the current weather data.",
                        style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                }
            },
            confirmButton = { TextButton(onClick = { showTimes = false }) { Text("Done") } }
        )
    }
}

private fun relativeUpdate(snapshot: WeatherSnapshot, now: Long, preferences: WeatherPreferences): String {
    val age = now - snapshot.fetchedAtMillis
    if (age < 0 || age >= 86_400_000L) return preferences.updated(snapshot)
    val minutes = age / 60_000L
    return when {
        minutes < 1 -> "just now"
        minutes < 60 -> "$minutes min ago"
        else -> "${minutes / 60} h ago"
    }
}

@Composable
private fun CurrentWeather(palette: SkyPalette, snapshot: WeatherSnapshot, animate: Boolean) {
    val preferences = LocalWeatherPreferences.current
    val phase = rememberSkyPhase(palette, animate)
    val heroInk = palette.ink
    val heroMuted = palette.muted
    val shape = RoundedCornerShape(32.dp)
    val heroBrush = remember(palette.hero) { Brush.linearGradient(palette.hero) }
    Box(
        Modifier.fillMaxWidth().clip(shape)
            .background(heroBrush)
    ) {
        SkyScene(palette, phase, Modifier.matchParentSize())
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(13.dp)) {
            Column {
                Text(snapshot.city, color = heroInk, fontSize = 27.sp, fontWeight = FontWeight.SemiBold)
                Text(snapshot.country, color = heroMuted, style = MaterialTheme.typography.bodyMedium)
            }
            val fontScale = LocalDensity.current.fontScale
            val tempSize = when {
                fontScale > 1.60f -> 56.sp
                fontScale > 1.30f -> 70.sp
                else -> 86.sp
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    val displayedTemperature = preferences.degrees(snapshot.temperature)
                    val numberSize = if (displayedTemperature.toString().length > 2) tempSize * 0.72f else tempSize
                    Text(buildAnnotatedString {
                        append("$displayedTemperature°")
                        withStyle(SpanStyle(fontSize = 22.sp, letterSpacing = 0.sp)) {
                            append(preferences.temperature.symbol.last().toString())
                        }
                    }, color = heroInk, fontSize = numberSize,
                        lineHeight = when {
                            fontScale > 1.60f -> 62.sp
                            fontScale > 1.30f -> 76.sp
                            else -> 94.sp
                        },
                        fontWeight = FontWeight.Light, letterSpacing = (-5).sp)
                    Text(snapshot.condition.description, color = heroInk, fontSize = 19.sp, fontWeight = FontWeight.Medium)
                }
                WeatherGlyph(snapshot.condition, Modifier.size(if (fontScale > 1.6f) 56.dp else if (fontScale > 1.3f) 72.dp else 104.dp)
                    .graphicsLayer {
                        // Only the icon layer and sky Canvas update per frame.
                        val wave = sin(phase.value * 2.0 * PI).toFloat()
                        translationY = wave * 5.dp.toPx()
                        rotationZ = if (snapshot.condition == Condition.SUN) wave * 7f else 0f
                    }, labelled = false, darkBackdrop = palette.heroDark)
            }
            HorizontalDivider(color = heroMuted.copy(alpha = 0.20f))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                HeroDetail(AerisSymbol.HIGH, "High", preferences.temp(snapshot.high), heroInk, heroMuted, Modifier.weight(1f))
                HeroDetail(AerisSymbol.LOW, "Low", preferences.temp(snapshot.low), heroInk, heroMuted, Modifier.weight(1f))
                HeroDetail(AerisSymbol.TEMP, "Feels like", preferences.temp(snapshot.feelsLike), heroInk, heroMuted, Modifier.weight(1.25f))
            }
        }
    }
}

@Composable
private fun HeroDetail(symbol: AerisSymbol, label: String, value: String, ink: Color,
    muted: Color, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        AerisDetail(symbol, label, muted)
        Text(value, color = ink, style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.SemiBold)
    }
}

@Composable
internal fun Panel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val cs = MaterialTheme.colorScheme
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        color = cs.surface,
        contentColor = cs.onSurface,
        border = BorderStroke(1.dp, cs.outlineVariant.copy(alpha = 0.30f))
    ) {
        Column(Modifier.padding(18.dp), content = content)
    }
}

/** A droplet marks precipitation probability, not measured rainfall amount. */
@Composable
private fun RainChance(value: Int?, modifier: Modifier = Modifier, icon: Boolean = true) {
    val cs = MaterialTheme.colorScheme
    Row(modifier.clearAndSetSemantics {
        contentDescription = value?.let { "Precipitation chance $it percent" } ?: "Precipitation chance unavailable"
    }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        if (icon) AerisIcon(AerisSymbol.WATER, Modifier.size(13.dp), tint = cs.primary)
        Text(percentText(value), style = MaterialTheme.typography.labelSmall, color = cs.primary)
    }
}

@Composable
private fun HourlyForecast(hours: List<Hour>, isCached: Boolean) {
    val preferences = LocalWeatherPreferences.current
    val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    Panel {
        AerisHeading(AerisSymbol.CLOCK, "Hourly forecast")
        Spacer(Modifier.height(12.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(hours) { hour ->
                val now = hour.time == "Now"
                Column(
                    Modifier.width((71f * fontScale).dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(if (now) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                        .padding(vertical = 11.dp, horizontal = 3.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(if (now) { if (isCached) "Saved" else "Now" } else preferences.time(hour.localTime, compact = true),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    WeatherGlyph(hour.condition, Modifier.size(32.dp))
                    Text(preferences.temp(hour.temp), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    RainChance(hour.rain)
                }
            }
        }
    }
}

@Composable
private fun DailyForecast(days: List<Day>, todayDate: java.time.LocalDate?, current: Int?) {
    val preferences = LocalWeatherPreferences.current
    val fontScale = LocalDensity.current.fontScale
    val cs = MaterialTheme.colorScheme
    Panel {
        AerisHeading(AerisSymbol.CALENDAR, "10-day outlook")
        Spacer(Modifier.height(10.dp))
        val min = days.mapNotNull { it.low }.minOrNull() ?: 0
        val max = days.mapNotNull { it.high }.maxOrNull() ?: (min + 1)
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            // Keep the range readable at narrower widths or increased system fonts.
            val stacked = fontScale > 1.25f || maxWidth < (254f * fontScale.coerceAtLeast(1f)).dp
            Column {
                days.forEachIndexed { index, day ->
                    val today = day.date == todayDate
                    val dayLabel = if (today) "Today" else day.date.format(java.time.format.DateTimeFormatter.ofPattern("EEE", java.util.Locale.UK))
                    val dayWeight = if (today) FontWeight.SemiBold else FontWeight.Normal
                    val rowPadding = Modifier.padding(horizontal = 4.dp)
                    val marker = if (today) current else null
                    if (stacked) {
                        Column(Modifier.fillMaxWidth().then(rowPadding).padding(vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(dayLabel, modifier = Modifier.weight(1f),
                                    style = MaterialTheme.typography.bodyMedium, fontWeight = dayWeight)
                                WeatherGlyph(day.condition, Modifier.size(29.dp))
                                RainChance(day.rain)
                            }
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(preferences.temp(day.low), style = MaterialTheme.typography.bodyMedium,
                                    color = cs.onSurfaceVariant)
                                if (day.low != null && day.high != null) {
                                    TemperatureRange(day.low, day.high, min, max, Modifier.weight(1f), marker)
                                } else Spacer(Modifier.weight(1f))
                                Text(preferences.temp(day.high), style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold)
                            }
                        }
                    } else {
                        Row(Modifier.fillMaxWidth().then(rowPadding).heightIn(min = 58.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(dayLabel, modifier = Modifier.width((52f * fontScale.coerceAtLeast(1f)).dp),
                                style = MaterialTheme.typography.bodyMedium, fontWeight = dayWeight)
                            Column(Modifier.width((45f * fontScale.coerceAtLeast(1f)).dp),
                                horizontalAlignment = Alignment.CenterHorizontally) {
                                WeatherGlyph(day.condition, Modifier.size(27.dp))
                                RainChance(day.rain, icon = false)
                            }
                            Text(preferences.temp(day.low), modifier = Modifier.width(((if (preferences.temperature == TemperatureUnit.FAHRENHEIT) 44f else 36f) * fontScale.coerceAtLeast(1f)).dp),
                                style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.End,
                                color = cs.onSurfaceVariant)
                            if (day.low != null && day.high != null) {
                                TemperatureRange(day.low, day.high, min, max, Modifier.weight(1f), marker)
                            } else Spacer(Modifier.weight(1f))
                            Text(preferences.temp(day.high), modifier = Modifier.width(((if (preferences.temperature == TemperatureUnit.FAHRENHEIT) 44f else 36f) * fontScale.coerceAtLeast(1f)).dp),
                                style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.End,
                                fontWeight = FontWeight.SemiBold)
                        }
                    }
                    if (index < days.lastIndex) HorizontalDivider(color = cs.outlineVariant.copy(alpha = 0.24f))
                }
            }
        }
    }
}

@Composable
private fun TemperatureRange(low: Int, high: Int, min: Int, max: Int, modifier: Modifier, current: Int? = null) {
    val preferences = LocalWeatherPreferences.current
    val span = (max - min).coerceAtLeast(1).toFloat()
    val start = ((low - min) / span).coerceIn(0f, 1f)
    val end = ((high - min) / span).coerceIn(start, 1f)
    BoxWithConstraints(modifier.height(7.dp).clip(CircleShape)
        .background(MaterialTheme.colorScheme.surfaceVariant)) {
        Box(Modifier.offset(x = maxWidth * start)
            .width(maxWidth * (end - start))
            .fillMaxHeight().clip(CircleShape)
            .background(Brush.horizontalGradient(listOf(Color(0xFF73C6C0), Color(0xFFF0BB69)))))
        if (current != null && current in low..high) {
            val position = ((current - min) / span).coerceIn(0f, 1f)
            val diameter = minOf(7.dp, maxWidth)
            Box(Modifier.offset(x = (maxWidth * position - diameter / 2).coerceIn(0.dp, maxWidth - diameter))
                .size(diameter).clip(CircleShape).background(Color.White)
                .border(1.dp, Color(0xFF183747), CircleShape)
                .semantics { contentDescription = "Current temperature ${preferences.temp(current, full = true)}" })
        }
    }
}

