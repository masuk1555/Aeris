package com.stillflux.aeris

import android.util.Log
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Full-screen preferences, using the app's existing typography and colour scheme. */
@Composable
internal fun AerisSettings(
    appearance: Appearance,
    onAppearance: (Appearance) -> Unit,
    skyMotion: Boolean,
    onSkyMotion: (Boolean) -> Unit,
    preferences: WeatherPreferences,
    onPreferences: (WeatherPreferences) -> Unit,
    snapshot: WeatherSnapshot?,
    dark: Boolean,
    hasCurrentArea: Boolean,
    onForgetArea: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val cs = MaterialTheme.colorScheme
    var showWidgetAppearance by rememberSaveable { mutableStateOf(false) }
    var showPrivacy by rememberSaveable { mutableStateOf(false) }
    var showForget by rememberSaveable { mutableStateOf(false) }
    var showSources by rememberSaveable { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 8.dp, end = 16.dp, top = 4.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            AerisAction(AerisSymbol.PREVIOUS, "Back to weather", onBack, tonal = true)
            Text("Settings", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
        }
        LazyColumn(
            modifier = Modifier.fillMaxWidth().weight(1f),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Panel {
                    AerisHeading(AerisSymbol.APPEARANCE, "Appearance")
                    Spacer(Modifier.height(13.dp))
                    PreferencesChoices("Theme", listOf("System", "Light", "Dark"), appearance.ordinal) {
                        onAppearance(Appearance.entries[it])
                    }
                    PreferencesDivider()
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 56.dp)
                            .toggleable(skyMotion, role = Role.Switch, onValueChange = onSkyMotion),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        AerisIcon(AerisSymbol.MOTION)
                        Column(Modifier.weight(1f)) {
                            Text("Sky animation", style = MaterialTheme.typography.titleSmall)
                            Text("Respects Android motion settings", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                        }
                        Switch(checked = skyMotion, onCheckedChange = null)
                    }
                }
            }
            item {
                Panel {
                    AerisHeading(AerisSymbol.TEMP, "Weather units")
                    Spacer(Modifier.height(13.dp))
                    PreferencesChoices("Temperature", listOf("°C", "°F"), preferences.temperature.ordinal) {
                        onPreferences(preferences.copy(temperature = TemperatureUnit.entries[it]))
                    }
                    PreferencesDivider()
                    PreferencesChoices("Other measurements", listOf("Metric", "Imperial"), preferences.measurements.ordinal) {
                        onPreferences(preferences.copy(measurements = MeasurementUnit.entries[it]))
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        if (preferences.imperial) "mph · mi · in · inHg" else "km/h · km · mm · hPa",
                        style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant
                    )
                }
            }
            item {
                Panel {
                    AerisHeading(AerisSymbol.CLOCK, "Time format")
                    Spacer(Modifier.height(13.dp))
                    PreferencesChoices("Forecast times", listOf("24-hour", "12-hour"), preferences.clock.ordinal) {
                        onPreferences(preferences.copy(clock = ClockFormat.entries[it]))
                    }
                    Spacer(Modifier.height(8.dp))
                    Text("All forecast times use each city's local time zone.",
                        style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                }
            }
            item {
                Panel {
                    AerisHeading(AerisSymbol.CALENDAR, "Widgets")
                    Spacer(Modifier.height(8.dp))
                    TextButton(
                        onClick = { showWidgetAppearance = true },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        contentPadding = PaddingValues(0.dp)
                    ) {
                        Text("Widget appearance", modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                        AerisIcon(AerisSymbol.NEXT)
                    }
                    Text("Widgets share your weather units and time format.", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                }
            }
            item {
                Panel {
                    AerisHeading(AerisSymbol.INFO, "Privacy & data")
                    Spacer(Modifier.height(8.dp))
                    Text("No accounts, ads or analytics. Location is optional.",
                        style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
                    PrivacySettingsRow("Privacy policy") { showPrivacy = true }
                    HorizontalDivider(color = cs.outlineVariant.copy(alpha = 0.45f))
                    TextButton(
                        onClick = { showForget = true },
                        enabled = hasCurrentArea,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        contentPadding = PaddingValues(0.dp)
                    ) {
                        Text("Forget current area", modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.titleSmall,
                            color = if (hasCurrentArea) cs.error else cs.onSurfaceVariant)
                        AerisIcon(AerisSymbol.TRASH, tint = if (hasCurrentArea) cs.error else cs.onSurfaceVariant)
                    }
                    Text("Stops following and deletes the saved device area and its cached forecasts. Saved cities stay.",
                        style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                }
            }
            item {
                Panel {
                    AerisHeading(AerisSymbol.INFO, "About")
                    Spacer(Modifier.height(14.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        AerisWordmark(height = 22.dp, color = cs.onSurface)
                        Text("by Stillflux", color = cs.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                    }
                    Spacer(Modifier.height(8.dp))
                    Text("Weather: Open-Meteo\nAir quality: CAMS ENSEMBLE via Open-Meteo\nLocation search: GeoNames",
                        style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
                    PrivacySettingsRow("Data sources & licences") { showSources = true }
                }
            }
        }
    }
    if (showPrivacy) AerisPrivacyDialog(onDismiss = { showPrivacy = false })
    if (showSources) AerisSourcesDialog(onDismiss = { showSources = false })
    if (showForget) {
        AlertDialog(
            onDismissRequest = { showForget = false },
            title = { Text("Forget current area?") },
            text = { Text("Aeris will stop following your location and remove the device area's saved forecasts. Current-location widgets will need setup again. Your saved cities and preferences will not change. Android location permission stays as it is.") },
            confirmButton = {
                TextButton(onClick = { onForgetArea(); showForget = false }) {
                    Text("Forget", color = cs.error)
                }
            },
            dismissButton = { TextButton(onClick = { showForget = false }) { Text("Cancel") } }
        )
    }
    if (showWidgetAppearance) {
        val initial = remember { WidgetAppearanceStore.read(context) }
        WidgetAppearanceDialog(initial, snapshot, dark,
            onDismiss = { showWidgetAppearance = false },
            onApply = { choice ->
                WidgetAppearanceStore.save(context, choice)
                showWidgetAppearance = false
                scope.launch(Dispatchers.IO) {
                    runCatching { WidgetCoordinator.renderFromCache(context) }
                        .onFailure { Log.w("AerisWidget", "Appearance redraw failed: ${it.javaClass.simpleName}") }
                }
            })
    }
}

@Composable
private fun PreferencesChoices(label: String, options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    val cs = MaterialTheme.colorScheme
    Text(label, style = MaterialTheme.typography.titleSmall)
    Spacer(Modifier.height(8.dp))
    Surface(shape = RoundedCornerShape(16.dp), color = cs.surfaceVariant) {
        Row(
            Modifier.fillMaxWidth().padding(4.dp).selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            options.forEachIndexed { index, option ->
                val active = selected == index
                Surface(
                    modifier = Modifier.weight(1f),
                    color = if (active) cs.primaryContainer else cs.surfaceVariant,
                    contentColor = if (active) cs.onPrimaryContainer else cs.onSurfaceVariant,
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Box(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            .selectable(active, role = Role.RadioButton, onClick = { onSelect(index) })
                            .padding(horizontal = 5.dp, vertical = 6.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(option, style = MaterialTheme.typography.bodyMedium,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal)
                    }
                }
            }
        }
    }
}

@Composable
private fun PreferencesDivider() {
    Spacer(Modifier.height(14.dp))
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
    Spacer(Modifier.height(14.dp))
}
