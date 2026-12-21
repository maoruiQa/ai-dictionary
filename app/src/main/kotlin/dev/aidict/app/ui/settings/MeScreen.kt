package dev.aidict.app.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.automirrored.filled.LibraryBooks
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.aidict.app.R
import dev.aidict.app.container
import dev.aidict.app.ui.Route
import dev.aidict.app.ui.common.langName
import kotlinx.coroutines.launch

@Composable
fun MeScreen(modifier: Modifier, open: (Route) -> Unit) {
    val c = LocalContext.current.container
    val s by c.settings.flow.collectAsStateWithLifecycle()
    val installed by c.packs.installed.collectAsStateWithLifecycle()
    val voiceCount = c.voices.installed.collectAsStateWithLifecycle().value.size
    val scope = rememberCoroutineScope()
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Item(Icons.Default.Language, R.string.settings_languages, langName(s.nativeLang) + " · " + s.learningLangs.joinToString { langName(it) }) { open(Route.Languages) }
        Item(Icons.AutoMirrored.Filled.LibraryBooks, R.string.settings_packs, stringResource(R.string.packs_installed_count, installed.size)) { open(Route.Packs) }
        Item(Icons.Default.Memory, R.string.settings_ai, aiSummary(s)) { open(Route.Ai) }
        Item(Icons.Default.RecordVoiceOver, R.string.settings_speech, speechSummary(s, voiceCount)) { open(Route.Speech) }
        Item(Icons.Default.Translate, R.string.settings_translators, null) { open(Route.Translators) }
        Item(Icons.Default.Sync, R.string.settings_sync, if (s.syncEnabled) "${s.syncOwner}/${s.syncRepo}" else stringResource(R.string.off)) { open(Route.Sync) }
        ListItem(
            headlineContent = { Text(stringResource(R.string.online_lookup)) },
            supportingContent = { Text(stringResource(R.string.online_lookup_desc)) },
            leadingContent = { Icon(Icons.Default.Cloud, null) },
            trailingContent = { Switch(s.onlineEnabled, onCheckedChange = { v -> scope.launch { c.settings.update { it.copy(onlineEnabled = v) } } }) },
        )
        ListItem(
            headlineContent = { Text(stringResource(R.string.appearance)) },
            leadingContent = { Icon(Icons.Default.Palette, null) },
            supportingContent = {
                Column {
                    Row {
                        listOf("system" to R.string.theme_system, "light" to R.string.theme_light, "dark" to R.string.theme_dark).forEach { (k, l) ->
                            FilterChip(s.theme == k, onClick = { scope.launch { c.settings.update { it.copy(theme = k) } } }, label = { Text(stringResource(l)) }, modifier = Modifier.padding(end = 6.dp))
                        }
                    }
                    Text(stringResource(R.string.font_size) + " ${"%.0f".format(s.fontScale * 100)}%")
                    Slider(s.fontScale, onValueChange = { v -> scope.launch { c.settings.update { it.copy(fontScale = v) } } }, valueRange = 0.85f..1.4f, steps = 10)
                }
            },
        )
        Item(Icons.Default.Info, R.string.settings_about, null) { open(Route.About) }
    }
}

@Composable
private fun speechSummary(s: dev.aidict.app.data.AppSettings, voices: Int) = stringResource(
    when (s.ttsEngine) {
        "system" -> R.string.tts_order_system
        "api" -> R.string.tts_order_api
        else -> R.string.tts_auto_short
    },
) + " · " + stringResource(R.string.tts_voices_installed, voices)

@Composable
private fun aiSummary(s: dev.aidict.app.data.AppSettings) = when {
    s.aiEngine.startsWith("cloud:") -> s.cloudProfiles.firstOrNull { "cloud:${it.id}" == s.aiEngine }?.let { "${it.name} · ${it.model}" } ?: stringResource(R.string.off)
    s.aiEngine.startsWith("local:") -> s.aiEngine.removePrefix("local:")
    else -> stringResource(R.string.off)
}

@Composable
private fun Item(icon: ImageVector, title: Int, summary: String?, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(stringResource(title)) },
        supportingContent = summary?.let { { Text(it) } },
        leadingContent = { Icon(icon, null) },
        modifier = Modifier.clickable(onClick = onClick),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScaffold(title: String, onBack: () -> Unit, content: @Composable (Modifier) -> Unit) {
    Scaffold(topBar = {
        TopAppBar(
            title = { Text(title) },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) } },
        )
    }) { pad -> content(Modifier.padding(pad)) }
}
