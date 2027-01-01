package com.stillflux.aeris

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp

@Composable
internal fun PrivacySettingsRow(title: String, subtitle: String? = null, onClick: () -> Unit) {
    TextButton(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        shape = RoundedCornerShape(12.dp),
        // Keep multi-line text away from rounded clipping edges and reserve space
        // for the trailing arrow, including at larger accessibility font sizes.
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            if (subtitle != null) {
                Text(subtitle, style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.width(10.dp))
        AerisIcon(AerisSymbol.NEXT)
    }
}

/** Readable offline; publishing adds the same policy's public HTTPS link. */
@Composable
internal fun AerisPrivacyDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val uri = LocalUriHandler.current
    val policy = remember(context) {
        runCatching {
            context.assets.open("aeris_privacy.txt").bufferedReader(Charsets.UTF_8).use { it.readText() }
        }.getOrDefault("Privacy information is unavailable. Please reinstall the official version of Aeris.")
    }
    val policyUrl = stringResource(R.string.aeris_privacy_policy_url).trim()
    val contact = stringResource(R.string.aeris_privacy_contact).trim()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Privacy policy") },
        text = {
            Column(
                Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(policy.trim(), style = MaterialTheme.typography.bodyMedium)
                if ((context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0) {
                    Text("Developer build only: a failed approximate fix may offer a precise-location retry. Coordinates are still rounded before storage or requests.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (contact.isNotBlank()) Text("Privacy contact: $contact", style = MaterialTheme.typography.bodyMedium)
                PrivacySettingsRow("Open-Meteo privacy & terms") {
                    uri.openUri("https://open-meteo.com/en/terms")
                }
                if (policyUrl.startsWith("https://")) {
                    PrivacySettingsRow("View public privacy policy") { uri.openUri(policyUrl) }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } }
    )
}

@Composable
internal fun AerisSourcesDialog(onDismiss: () -> Unit) {
    val uri = LocalUriHandler.current
    var openNotices by remember { mutableStateOf(false) }
    if (openNotices) {
        AerisNoticeReader(onDismiss = { openNotices = false })
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Data sources & licences") },
        text = {
            Column(
                Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("Aeris displays model-based weather and air quality data. Units, timestamps and values are formatted, converted or summarised by Aeris. The Moon phase is an astronomical estimate.",
                    style = MaterialTheme.typography.bodyMedium)
                PrivacySettingsRow("Weather · Open-Meteo") { uri.openUri("https://open-meteo.com/") }
                PrivacySettingsRow("Air quality", subtitle = "CAMS ENSEMBLE via Open-Meteo") { uri.openUri("https://open-meteo.com/en/docs/air-quality-api") }
                PrivacySettingsRow("City search · GeoNames") { uri.openUri("https://www.geonames.org/") }
                PrivacySettingsRow("Open-Meteo data licence") { uri.openUri("https://open-meteo.com/en/license") }
                PrivacySettingsRow("CC BY 4.0") { uri.openUri("https://creativecommons.org/licenses/by/4.0/") }
                PrivacySettingsRow("TeX Gyre Heros · font licence") { uri.openUri("https://ctan.org/pkg/tex-gyre-heros") }
                PrivacySettingsRow("Bundled software & font notices") { openNotices = true }
                Text("Forecasts are estimates, not official warnings. For severe weather, consult the relevant national weather service.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } }
    )
}

/** Notices placed by the publisher in assets/notices are readable without internet. */
@Composable
private fun AerisNoticeReader(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val names = remember(context) {
        runCatching {
            context.assets.list("notices").orEmpty()
                .filter { it.endsWith(".txt", ignoreCase = true) }
                .sorted()
        }.getOrDefault(emptyList())
    }
    var selected by remember { mutableStateOf<String?>(null) }
    val name = selected
    val content = remember(context, name) {
        name?.let {
            runCatching {
                context.assets.open("notices/$it").bufferedReader(Charsets.UTF_8).use { reader -> reader.readText() }
            }.getOrDefault("Unable to open this notice.")
        }
    }
    AlertDialog(
        onDismissRequest = { if (name != null) selected = null else onDismiss() },
        title = { Text(if (name == null) "Bundled notices" else name.removeSuffix(".txt").replace('_', ' ')) },
        text = {
            key(name) {
                Column(
                    Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (content != null) {
                        SelectionContainer { Text(content, style = MaterialTheme.typography.bodySmall) }
                    } else {
                        if (names.isEmpty()) Text("No bundled notices are available.")
                        names.forEach { item ->
                            PrivacySettingsRow(item.removeSuffix(".txt").replace('_', ' ')) { selected = item }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { if (name != null) selected = null else onDismiss() }) {
                Text(if (name != null) "Back" else "Done")
            }
        }
    )
}
