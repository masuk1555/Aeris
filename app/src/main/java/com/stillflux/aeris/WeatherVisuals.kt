package com.stillflux.aeris

import android.animation.ValueAnimator
import android.content.BroadcastReceiver
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.lifecycle.Lifecycle
import androidx.compose.foundation.layout.Spacer
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.foundation.Image
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.sin

internal enum class SkyKind { CLEAR, BROKEN, OVERCAST, RAIN, STORM, SNOW, FOG, NEUTRAL }

internal data class SkyPalette(
    val kind: SkyKind,
    val night: Boolean,
    val heroDark: Boolean,
    val hero: List<Color>,
    val screenTop: Color,
    val accent: Color,
    val tint: Color,
    val glow: Color,
    val ink: Color,
    val muted: Color
)

private data class SkyTones(
    val light: List<Color>,
    val dark: List<Color>,
    val night: List<Color>,
    val lightAccent: Color,
    val darkAccent: Color,
    val tint: Color,
    val glow: Color
)

private fun colours(a: Long, b: Long, c: Long) = listOf(Color(a), Color(b), Color(c))

// Deliberately original atmospheric colour families, rather than imitation system assets.
private val skyTones = mapOf(
    SkyKind.CLEAR to SkyTones(
        colours(0xFFB2DDF4, 0xFFDFEEF9, 0xFFFFE7BD),
        colours(0xFF294F68, 0xFF263E52, 0xFF172936),
        colours(0xFF374975, 0xFF233453, 0xFF141E33),
        Color(0xFF245879), Color(0xFFB1DEF4), Color(0xFF78C4EB), Color(0xFFFFD798)),
    SkyKind.BROKEN to SkyTones(
        colours(0xFFB9D3E9, 0xFFD4E9F6, 0xFFEAF1FA),
        colours(0xFF304C64, 0xFF20394D, 0xFF162A38),
        colours(0xFF29394F, 0xFF1C3043, 0xFF142333),
        Color(0xFF244F75), Color(0xFFB4D8F2), Color(0xFF8BBCE0), Color(0xFFE6F3FD)),
    SkyKind.OVERCAST to SkyTones(
        colours(0xFFC0D0DB, 0xFFDCE5EA, 0xFFEBF1F4),
        colours(0xFF35464F, 0xFF293B46, 0xFF1B2B34),
        colours(0xFF303C49, 0xFF24343F, 0xFF17262F),
        Color(0xFF415B6B), Color(0xFFB9CFDB), Color(0xFF9CB3C2), Color(0xFFDDEAF0)),
    SkyKind.RAIN to SkyTones(
        colours(0xFFACC7DD, 0xFFCBDDEB, 0xFFE2ECF5),
        colours(0xFF263E56, 0xFF1C3146, 0xFF142636),
        colours(0xFF23364D, 0xFF19293D, 0xFF121F30),
        Color(0xFF295478), Color(0xFFA9D2F2), Color(0xFF759BBE), Color(0xFFACD6EF)),
    SkyKind.STORM to SkyTones(
        colours(0xFFC4C9DF, 0xFFDCDEEF, 0xFFECECF5),
        colours(0xFF363B56, 0xFF282E45, 0xFF1D2333),
        colours(0xFF30354D, 0xFF242A3E, 0xFF191D2C),
        Color(0xFF4D527D), Color(0xFFC5C7FA), Color(0xFF989AC5), Color(0xFFC5CDED)),
    SkyKind.SNOW to SkyTones(
        colours(0xFFCADEEF, 0xFFE2F0F7, 0xFFF4F9FD),
        colours(0xFF344C61, 0xFF26394A, 0xFF1A2C3B),
        colours(0xFF304457, 0xFF213346, 0xFF172738),
        Color(0xFF365B79), Color(0xFFCAE3FA), Color(0xFFA1C6DF), Color(0xFFF4FAFF)),
    SkyKind.FOG to SkyTones(
        colours(0xFFCBDADB, 0xFFE4ECEB, 0xFFF0F4F2),
        colours(0xFF3B494D, 0xFF2C3A40, 0xFF202C31),
        colours(0xFF35434A, 0xFF283840, 0xFF1C2B31),
        Color(0xFF3F6267), Color(0xFFB6D5D6), Color(0xFF9EBABB), Color(0xFFE4EFEF)),
    SkyKind.NEUTRAL to SkyTones(
        colours(0xFFD5E6F1, 0xFFE5EFF4, 0xFFF0F5F7),
        colours(0xFF253B4C, 0xFF1C303E, 0xFF14232E),
        colours(0xFF26364C, 0xFF1C2B3E, 0xFF142231),
        Color(0xFF214F75), Color(0xFFA8D7F6), Color(0xFF94BBD5), Color(0xFFDEEEF7))
)

private fun skyKind(condition: Condition?): SkyKind = when (condition) {
    Condition.SUN, Condition.MOON -> SkyKind.CLEAR
    Condition.MOSTLY_CLEAR, Condition.PARTLY, Condition.PARTLY_NIGHT -> SkyKind.BROKEN
    Condition.CLOUD -> SkyKind.OVERCAST
    Condition.DRIZZLE, Condition.RAIN, Condition.FREEZING_RAIN -> SkyKind.RAIN
    Condition.THUNDER -> SkyKind.STORM
    Condition.SNOW -> SkyKind.SNOW
    Condition.FOG -> SkyKind.FOG
    Condition.UNKNOWN, null -> SkyKind.NEUTRAL
}

internal fun skyPalette(condition: Condition?, isDay: Boolean?, dark: Boolean): SkyPalette {
    val kind = skyKind(condition)
    val tones = skyTones.getValue(kind)
    val night = isDay == false
    val heroDark = dark || night
    val hero = when {
        night -> tones.night
        dark -> tones.dark
        else -> tones.light
    }
    val tint = if (night && kind == SkyKind.CLEAR) Color(0xFFA0A9DC) else tones.tint
    val accent = when {
        night && kind == SkyKind.CLEAR -> if (dark) Color(0xFFC0CDF7) else Color(0xFF435B88)
        dark -> tones.darkAccent
        else -> tones.lightAccent
    }
    val screenTop = if (dark) lerp(Color(0xFF080E13), hero.first(), 0.62f)
        else lerp(Color(0xFFF3F7FA), tint, 0.50f)
    return SkyPalette(kind, night, heroDark, hero, screenTop, accent, tint,
        if (night && kind == SkyKind.CLEAR) Color(0xFFB5C5FF) else tones.glow,
        if (heroDark) Color(0xFFF2F7FC) else Color(0xFF183747),
        if (heroDark) Color(0xFFE0EAF3) else Color(0xFF3B5362))
}

/** Keep the known on-surface colours and chart contrast; adapt only their surfaces and accents. */
internal fun atmosphericScheme(base: ColorScheme, palette: SkyPalette, dark: Boolean): ColorScheme {
    val tintAmount = if (dark) 0.07f else 0.045f
    val surface = lerp(base.surface, palette.tint, tintAmount)
    val background = lerp(base.background, palette.tint, if (dark) 0.035f else 0.028f)
    val container = lerp(base.primaryContainer, palette.tint, if (dark) 0.12f else 0.21f)
    return base.copy(
        primary = palette.accent,
        onPrimary = if (dark) Color(0xFF102332) else Color.White,
        primaryContainer = container,
        onPrimaryContainer = base.onSurface,
        background = background,
        surface = surface,
        surfaceVariant = lerp(base.surfaceVariant, palette.tint, tintAmount),
        outlineVariant = base.outlineVariant
    )
}

private fun motionAllowed(context: Context): Boolean {
    val power = context.getSystemService(PowerManager::class.java)
    return power?.isPowerSaveMode != true && ValueAnimator.areAnimatorsEnabled()
}

/** Observe system animation preference and Battery Saver only while the activity is foreground. */
@Composable
internal fun rememberSystemMotionAllowed(foreground: Boolean): Boolean {
    val context = LocalContext.current.applicationContext
    var allowed by remember { mutableStateOf(false) }
    DisposableEffect(context, foreground) {
        if (!foreground) {
            allowed = false
            onDispose { }
        } else {
            fun update() { allowed = motionAllowed(context) }
            update()
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(context: Context?, intent: Intent?) { update() }
            }
            val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
                override fun onChange(selfChange: Boolean) { update() }
            }
            val receiverRegistered = runCatching {
                context.registerReceiver(receiver, IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED),
                    Context.RECEIVER_NOT_EXPORTED)
            }.isSuccess
            val observerRegistered = runCatching {
                context.contentResolver.registerContentObserver(
                    Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE), false, observer
                )
            }.isSuccess
            onDispose {
                if (receiverRegistered) runCatching { context.unregisterReceiver(receiver) }
                if (observerRegistered) runCatching { context.contentResolver.unregisterContentObserver(observer) }
            }
        }
    }
    return foreground && allowed
}

private data class SkySpeck(val x: Float, val y: Float, val size: Float)
private val specks = listOf(
    SkySpeck(0.55f,0.12f,0.66f), SkySpeck(0.70f,0.06f,0.44f), SkySpeck(0.87f,0.10f,0.80f),
    SkySpeck(0.94f,0.22f,0.55f), SkySpeck(0.78f,0.26f,0.60f), SkySpeck(0.62f,0.32f,0.48f),
    SkySpeck(0.85f,0.43f,0.72f), SkySpeck(0.97f,0.49f,0.46f), SkySpeck(0.72f,0.55f,0.54f),
    SkySpeck(0.57f,0.67f,0.40f), SkySpeck(0.91f,0.76f,0.68f), SkySpeck(0.80f,0.88f,0.43f)
)

private val stars = specks.take(10)

private const val SKY_CYCLE_MS = 8_000L
private const val SKY_FRAME_DELAY_MS = 50L

/**
 * Repeat a restrained scene only while the hero is substantially visible.
 * The draw and graphics-layer lambdas read the state directly: no per-frame
 * recomposition of the title, weather data, charts, or the surrounding list.
 */
@Composable
internal fun rememberSkyPhase(palette: SkyPalette, animate: Boolean): State<Float> {
    val context = LocalContext.current
    val activity = remember(context) { context.findComponentActivity() }
    val phase = remember(palette.kind, palette.night) { mutableFloatStateOf(0f) }
    LaunchedEffect(palette.kind, palette.night, animate) {
        phase.value = 0f
        if (!animate || palette.kind == SkyKind.NEUTRAL) return@LaunchedEffect
        val start = SystemClock.elapsedRealtime()
        Log.d("AerisPerf", "Sky animation started")
        try {
            while (true) {
                if (activity != null && !activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) break
                val elapsed = SystemClock.elapsedRealtime() - start
                phase.value = (elapsed % SKY_CYCLE_MS).toFloat() / SKY_CYCLE_MS
                delay(SKY_FRAME_DELAY_MS)
            }
        } finally {
            phase.value = 0f
            Log.d("AerisPerf", "Sky animation stopped")
        }
    }
    return phase
}

@Composable
internal fun SkyScene(palette: SkyPalette, phase: State<Float>, modifier: Modifier = Modifier) {
    // Shader geometry and colours are stable for a palette and canvas size.
    // Translate the canvas for each moving shape rather than build a new radial
    // shader every 50 ms. Read phase only during drawing, not cache creation.
    Spacer(modifier.drawWithCache {
        val w = size.width
        val h = size.height
        val bright = palette.glow
        val highAlpha = if (palette.heroDark) 0.23f else 0.56f
        val glowRadius = (minOf(w, h) * 0.48f).coerceAtLeast(1f)
        val glow = Brush.radialGradient(
            listOf(bright.copy(alpha = highAlpha), bright.copy(alpha = highAlpha * 0.29f), Color.Transparent),
            center = Offset.Zero, radius = glowRadius
        )
        val primaryAlpha = when (palette.kind) {
            SkyKind.BROKEN -> if (palette.heroDark) 0.10f else 0.38f
            SkyKind.RAIN, SkyKind.STORM -> if (palette.heroDark) 0.07f else 0.28f
            SkyKind.SNOW -> if (palette.heroDark) 0.08f else 0.30f
            else -> if (palette.heroDark) 0.08f else 0.38f
        }
        val secondaryAlpha = if (palette.kind == SkyKind.FOG) {
            if (palette.heroDark) 0.05f else 0.30f
        } else if (palette.heroDark) 0.05f else 0.25f
        fun veil(opacity: Float) = Brush.radialGradient(
            listOf(bright.copy(alpha = opacity), Color.Transparent),
            center = Offset.Zero, radius = (w * 0.55f).coerceAtLeast(1f)
        )
        val primaryVeil = veil(primaryAlpha)
        val secondaryVeil = veil(secondaryAlpha)
        val cloudColour = if (palette.heroDark) palette.glow else Color.White
        val cloudOpacity = if (palette.heroDark) 0.17f else 0.52f
        val cloud = Brush.radialGradient(
            listOf(cloudColour.copy(alpha = cloudOpacity), cloudColour.copy(alpha = cloudOpacity * 0.4f),
                Color.Transparent), center = Offset.Zero, radius = (w * 0.36f * 0.4f).coerceAtLeast(1f)
        )
        onDrawBehind {
            if (w <= 0f || h <= 0f) return@onDrawBehind
            val progress = phase.value
            val wave = sin(progress * 2.0 * PI).toFloat()
            val lightCentre = Offset(w * (0.83f + wave * 0.09f), h * (0.49f + wave * 0.035f))
            translate(lightCentre.x, lightCentre.y) {
                drawCircle(glow, radius = glowRadius, center = Offset.Zero)
            }
            when (palette.kind) {
                SkyKind.CLEAR -> { if (palette.night) drawStars(palette, progress) }
                SkyKind.BROKEN -> {
                    if (palette.night) drawStars(palette, progress)
                    drawVeil(primaryVeil, 0.40f, 0.40f, wave)
                    drawDriftingCloud(cloud, progress, 0.53f, 0.06f)
                }
                SkyKind.OVERCAST -> {
                    drawVeil(primaryVeil, 0.34f, 0.39f, wave)
                    drawVeil(secondaryVeil, 0.66f, 0.35f, -wave)
                    drawDriftingCloud(cloud, progress, 0.38f, 0.12f)
                    drawDriftingCloud(cloud, progress + 0.5f, 0.66f, 0.08f)
                }
                SkyKind.RAIN, SkyKind.STORM -> {
                    drawVeil(primaryVeil, 0.28f, 0.42f, wave)
                    drawPrecipitation(palette, progress, snow = false)
                }
                SkyKind.SNOW -> {
                    drawVeil(primaryVeil, 0.45f, 0.45f, wave)
                    drawPrecipitation(palette, progress, snow = true)
                }
                SkyKind.FOG -> {
                    drawVeil(primaryVeil, 0.43f, 0.23f, wave)
                    drawVeil(secondaryVeil, 0.73f, 0.27f, -wave)
                }
                SkyKind.NEUTRAL -> Unit
            }
        }
    })
}

private fun Context.findComponentActivity(): ComponentActivity? {
    var current: Context = this
    while (current is ContextWrapper) {
        if (current is ComponentActivity) return current
        val base = current.baseContext
        if (base === current) break
        current = base
    }
    return current as? ComponentActivity
}

private fun DrawScope.drawVeil(brush: Brush, y: Float, height: Float, drift: Float) {
    val w = size.width
    val h = size.height
    val x = w * (0.86f + drift * 0.10f)
    val radius = (w * 0.55f).coerceAtLeast(1f)
    translate(x, h * y) {
        drawOval(brush, topLeft = Offset(-radius, -h * height / 2f),
            size = Size(radius * 2f, h * height))
    }
}

/** Soft cloud bands travel horizontally in the right-hand visual area. */
private fun DrawScope.drawDriftingCloud(brush: Brush, phase: Float, y: Float, shift: Float) {
    val wave = sin(phase * 2.0 * PI).toFloat()
    val w = size.width
    val h = size.height
    val centre = Offset(w * (0.82f + shift + wave * 0.10f), h * y)
    val cloudWidth = w * 0.36f
    val cloudHeight = h * 0.095f
    for (i in 0..2) {
        val c = centre + Offset((i - 1) * cloudWidth * 0.20f, (i % 2) * cloudHeight * -0.24f)
        translate(c.x, c.y) {
            drawOval(brush, topLeft = Offset(-cloudWidth * 0.4f, -cloudHeight * 0.5f),
                size = Size(cloudWidth * 0.8f, cloudHeight))
        }
    }
}

private fun DrawScope.drawStars(palette: SkyPalette, phase: Float) {
    stars.forEachIndexed { i, p ->
        val wave = sin(2.0 * PI * phase + i * 0.8).toFloat()
        val alpha = 0.49f + 0.20f * wave
        val centre = Offset(size.width * (0.58f + (p.x - 0.55f) * 0.85f + wave * 0.014f),
            size.height * (0.29f + p.y * 0.44f))
        val r = (2.0.dp.toPx() * p.size).coerceAtLeast(0.5f)
        drawCircle(palette.glow.copy(alpha = alpha), radius = r, center = centre)
        // A few tiny, softly varying four-point stars make clear nights recognisable.
        if (i % 4 == 0) {
            val ray = r * (1.8f + wave * 0.6f)
            drawLine(palette.glow.copy(alpha = alpha * 0.75f), centre - Offset(ray, 0f),
                centre + Offset(ray, 0f), strokeWidth = 0.8.dp.toPx(), cap = StrokeCap.Round)
            drawLine(palette.glow.copy(alpha = alpha * 0.75f), centre - Offset(0f, ray),
                centre + Offset(0f, ray), strokeWidth = 0.8.dp.toPx(), cap = StrokeCap.Round)
        }
    }
}

private fun DrawScope.drawPrecipitation(palette: SkyPalette, phase: Float, snow: Boolean) {
    val wave = sin(2.0 * PI * phase).toFloat()
    // Specks stay mostly on the right side, never obscuring the main reading.
    specks.forEachIndexed { index, p ->
        val y = (p.y + phase * (if (snow) 1f else 2f)) % 1f
        val x = p.x + (if (snow) wave * 0.028f else -wave * 0.012f)
        val alpha = sin(y * PI).toFloat().coerceAtLeast(0f) *
            (if (palette.heroDark) 0.42f else 0.38f)
        val centre = Offset(size.width * x, size.height * (0.23f + y * 0.50f))
        val ink = if (palette.heroDark) palette.glow else palette.accent
        if (snow) drawCircle(ink.copy(alpha = alpha), radius = (3.dp.toPx() * p.size), center = centre)
        else {
            val length = (14.dp.toPx() + index % 3 * 3.dp.toPx()) * p.size
            drawLine(ink.copy(alpha = alpha), centre, centre + Offset(-length * 0.27f, length),
                strokeWidth = 1.4.dp.toPx(), cap = StrokeCap.Round)
        }
    }
}

/** Same original compact weather symbols, now shared with every home-screen widget. */
@Composable
internal fun WeatherGlyph(
    condition: Condition,
    modifier: Modifier = Modifier,
    labelled: Boolean = true,
    darkBackdrop: Boolean? = null
) {
    val cs = MaterialTheme.colorScheme
    val dark = darkBackdrop ?: (cs.background.luminance() < 0.3f)
    Image(
        painter = painterResource(weatherGlyphResource(condition, dark)),
        contentDescription = if (labelled) condition.description else null,
        modifier = modifier,
        colorFilter = if (condition == Condition.UNKNOWN) ColorFilter.tint(cs.onSurfaceVariant) else null
    )
}
