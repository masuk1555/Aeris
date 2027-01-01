package com.stillflux.aeris

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.ZoneId

internal enum class WidgetStyle(val title: String, val detail: String) {
    ATMOSPHERIC("Atmospheric", "Colour follows the sky"),
    MINIMAL("Minimal", "Neutral, solid surfaces"),
    MATERIAL("Material You", "Android wallpaper colours"),
    AMOLED("AMOLED", "Pure black"),
    TRANSPARENT("Transparent", "Tinted wallpaper overlay")
}

internal data class WidgetAppearance(val style: WidgetStyle, val opacity: Int) {
    val effectiveOpacity: Int get() = if (style == WidgetStyle.AMOLED) 100 else opacity.coerceIn(75, 100)
}

internal object WidgetAppearanceStore {
    private fun prefs(context: Context) =
        context.getSharedPreferences("aeris_visuals_v1", Context.MODE_PRIVATE)

    fun read(context: Context): WidgetAppearance {
        val p = prefs(context)
        val style = runCatching { WidgetStyle.valueOf(p.getString("widget_style", "ATMOSPHERIC") ?: "ATMOSPHERIC") }
            .getOrDefault(WidgetStyle.ATMOSPHERIC)
        return WidgetAppearance(style, p.getInt("widget_opacity", 100).coerceIn(75, 100))
    }

    fun save(context: Context, appearance: WidgetAppearance) {
        prefs(context).edit().putString("widget_style", appearance.style.name)
            .putInt("widget_opacity", appearance.effectiveOpacity).apply()
    }
}

internal data class WidgetSurface(
    val colours: List<Color>,
    val gradientResource: Int?,
    val darkGlyphs: Boolean,
    val ink: Color,
    val muted: Color,
    val accent: Color,
    val highlight: Color
)

// The shape drawables are native launcher resources and share the app's sky gradients.
// No background bitmaps or continuously running animation are necessary.
private fun atmosphericResource(p: SkyPalette): Int {
    return when (p.kind) {
        SkyKind.CLEAR -> if (p.night) R.drawable.aw_atmo_clear_night
            else if (p.heroDark) R.drawable.aw_atmo_clear_dark else R.drawable.aw_atmo_clear_light
        SkyKind.BROKEN -> if (p.night) R.drawable.aw_atmo_broken_night
            else if (p.heroDark) R.drawable.aw_atmo_broken_dark else R.drawable.aw_atmo_broken_light
        SkyKind.OVERCAST -> if (p.night) R.drawable.aw_atmo_overcast_night
            else if (p.heroDark) R.drawable.aw_atmo_overcast_dark else R.drawable.aw_atmo_overcast_light
        SkyKind.RAIN -> if (p.night) R.drawable.aw_atmo_rain_night
            else if (p.heroDark) R.drawable.aw_atmo_rain_dark else R.drawable.aw_atmo_rain_light
        SkyKind.STORM -> if (p.night) R.drawable.aw_atmo_storm_night
            else if (p.heroDark) R.drawable.aw_atmo_storm_dark else R.drawable.aw_atmo_storm_light
        SkyKind.SNOW -> if (p.night) R.drawable.aw_atmo_snow_night
            else if (p.heroDark) R.drawable.aw_atmo_snow_dark else R.drawable.aw_atmo_snow_light
        SkyKind.FOG -> if (p.night) R.drawable.aw_atmo_fog_night
            else if (p.heroDark) R.drawable.aw_atmo_fog_dark else R.drawable.aw_atmo_fog_light
        SkyKind.NEUTRAL -> if (p.night) R.drawable.aw_atmo_neutral_night
            else if (p.heroDark) R.drawable.aw_atmo_neutral_dark else R.drawable.aw_atmo_neutral_light
    }
}

internal fun widgetSurface(
    context: Context, condition: Condition?, isDay: Boolean?, dark: Boolean, appearance: WidgetAppearance
): WidgetSurface {
    val palette = skyPalette(condition, isDay, dark)
    val colours = when (appearance.style) {
        WidgetStyle.ATMOSPHERIC -> palette.hero
        WidgetStyle.MINIMAL -> listOf(if (dark) Color(0xFF202D36) else Color(0xFFF1F6F9))
        WidgetStyle.MATERIAL -> listOf(
            if (dark) dynamicDarkColorScheme(context).primaryContainer
            else dynamicLightColorScheme(context).primaryContainer
        )
        WidgetStyle.AMOLED -> listOf(Color.Black)
        WidgetStyle.TRANSPARENT -> listOf(if (dark) Color(0xFF202D36) else Color(0xFFE6EFF5))
    }
    // Select glyph and foreground contrast from the actual widget surface, not
    // the app mode. A nighttime Atmospheric widget is dark in either mode.
    val darkSurface = if (appearance.style == WidgetStyle.ATMOSPHERIC) palette.heroDark
        else colours.first().luminance() < 0.35f
    val ink = if (darkSurface) Color(0xFFF4F8FC) else Color(0xFF102C3B)
    val muted = if (darkSurface) Color(0xFFF0F5FA) else Color(0xFF233A48)
    val accent = if (darkSurface) Color(0xFFDAECFA) else Color(0xFF214E66)
    val highlight = if (darkSurface) Color(0x20FFFFFF) else Color(0x120C354A)
    return WidgetSurface(
        colours, if (appearance.style == WidgetStyle.ATMOSPHERIC) atmosphericResource(palette) else null,
        darkSurface, ink, muted, accent, highlight
    )
}

/** Do not present an old or out-of-range temperature as today's current reading. */
internal fun currentRangeMarker(snapshot: WeatherSnapshot?, nowMillis: Long = System.currentTimeMillis()): Int? {
    snapshot ?: return null
    val zone = runCatching { ZoneId.of(snapshot.timeZone) }.getOrNull() ?: return null
    if (snapshot.currentTime.toLocalDate() != LocalDate.now(zone)) return null
    if (nowMillis - snapshot.fetchedAtMillis !in 0L..WeatherEngine.FRESH_FOR_MS) return null
    return snapshot.temperature
}

@Composable
internal fun WidgetAppearanceDialog(
    initial: WidgetAppearance,
    snapshot: WeatherSnapshot?,
    dark: Boolean,
    onDismiss: () -> Unit,
    onApply: (WidgetAppearance) -> Unit
) {
    val context = LocalContext.current
    val preferences = LocalWeatherPreferences.current
    var styleName by rememberSaveable { mutableStateOf(initial.style.name) }
    var opacity by rememberSaveable { mutableIntStateOf(initial.opacity) }
    val style = WidgetStyle.valueOf(styleName)
    val selected = WidgetAppearance(style, opacity)
    val surface = remember(context, snapshot?.condition, snapshot?.isDay, dark, selected) {
        widgetSurface(context, snapshot?.condition ?: Condition.SUN, snapshot?.isDay ?: true, dark, selected)
    }
    val cs = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Widget appearance") },
        text = {
            Column(Modifier.fillMaxWidth().heightIn(max = 480.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Preview", style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
                // Preview over a backdrop so opacity changes are visible.
                val shape = RoundedCornerShape(24.dp)
                val previewColours = surface.colours.map { it.copy(alpha = selected.effectiveOpacity / 100f) }
                val gradient = if (previewColours.size == 1) List(2) { previewColours.first() } else previewColours
                Box(Modifier.fillMaxWidth().clip(shape)
                    .background(Brush.linearGradient(listOf(Color(0xFF708C9F), Color(0xFF253849))))) {
                    Column(Modifier.fillMaxWidth().background(Brush.linearGradient(gradient)).padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(snapshot?.city ?: "Dhaka", Modifier.weight(1f),
                                style = MaterialTheme.typography.titleMedium, color = surface.ink,
                                maxLines = 1, fontWeight = FontWeight.SemiBold)
                            AerisIcon(AerisSymbol.REFRESH, Modifier.size(22.dp), tint = surface.accent)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(preferences.temp(snapshot?.temperature ?: 24, full = true), Modifier.weight(1f),
                                fontSize = 36.sp, color = surface.ink)
                            WeatherGlyph(snapshot?.condition ?: Condition.SUN, Modifier.size(48.dp),
                                labelled = false, darkBackdrop = surface.darkGlyphs)
                        }
                        Text("H ${preferences.temp(if (snapshot == null) 24 else snapshot.high)}  L ${preferences.temp(if (snapshot == null) 16 else snapshot.low)}",
                            color = surface.muted, style = MaterialTheme.typography.labelMedium)
                    }
                }
                Column(Modifier.selectableGroup()) {
                    WidgetStyle.entries.forEach { option ->
                        Row(Modifier.fillMaxWidth().selectable(
                            selected = style == option, role = Role.RadioButton,
                            onClick = {
                                if (style != option) {
                                    styleName = option.name
                                    opacity = if (option == WidgetStyle.TRANSPARENT) 75 else 100
                                }
                            }).padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            RadioButton(selected = style == option, onClick = null)
                            Column(Modifier.weight(1f)) {
                                Text(option.title, style = MaterialTheme.typography.bodyLarge)
                                Text(option.detail, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                            }
                        }
                    }
                }
                Text("Opacity · ${selected.effectiveOpacity}%", style = MaterialTheme.typography.titleSmall)
                Slider(value = selected.effectiveOpacity.toFloat(),
                    onValueChange = { opacity = it.toInt().coerceIn(75, 100) },
                    valueRange = 75f..100f, steps = 4,
                    enabled = style != WidgetStyle.AMOLED)
                Text("Applies to all Aeris widgets. AMOLED stays fully opaque.",
                    style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
            }
        },
        confirmButton = { TextButton(onClick = { onApply(selected) }) { Text("Apply") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
