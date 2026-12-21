package dev.aidict.app.ui.settings

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.aidict.app.R
import dev.aidict.app.SyncWorker
import dev.aidict.app.container
import dev.aidict.app.data.SecretStore
import dev.aidict.app.ui.common.LanguagePickerDialog
import dev.aidict.app.ui.common.SectionTitle
import dev.aidict.app.ui.common.langName
import dev.aidict.model.Languages
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LanguagesScreen(onBack: () -> Unit) {
    val c = LocalContext.current.container
    val s by c.settings.flow.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var pick by remember { mutableStateOf<String?>(null) }
    SettingsScaffold(stringResource(R.string.settings_languages), onBack) { m ->
        Column(m.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
            ListItem(headlineContent = { Text(stringResource(R.string.native_lang)) }, supportingContent = { Text(langName(s.nativeLang)) }, modifier = Modifier.clickable { pick = "native" })
            ListItem(headlineContent = { Text(stringResource(R.string.default_target_lang)) }, supportingContent = { Text(langName(s.targetLang)) }, modifier = Modifier.clickable { pick = "target" })
            SectionTitle(stringResource(R.string.learning_langs))
            Text(stringResource(R.string.learning_langs_desc), style = MaterialTheme.typography.bodySmall)
            s.learningLangs.forEachIndexed { i, l ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${i + 1}. ${langName(l)}", modifier = Modifier.weight(1f))
                    if (i > 0) IconButton(onClick = {
                        scope.launch { c.settings.update { st -> st.copy(learningLangs = st.learningLangs.toMutableList().apply { add(i - 1, removeAt(i)) }) } }
                    }) { Icon(Icons.Default.ArrowUpward, stringResource(R.string.move_up)) }
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Languages.all.filter { it.code != s.nativeLang }.forEach { l ->
                    FilterChip(l.code in s.learningLangs, onClick = {
                        scope.launch {
                            c.settings.update { st ->
                                st.copy(learningLangs = if (l.code in st.learningLangs) st.learningLangs - l.code else st.learningLangs + l.code)
                            }
                        }
                    }, label = { Text(langName(l.code)) })
                }
            }
        }
    }
    when (pick) {
        "native" -> LanguagePickerDialog(stringResource(R.string.native_lang), s.nativeLang, onDismiss = { pick = null }) { l ->
            pick = null; if (l != null) scope.launch { c.settings.update { it.copy(nativeLang = l, learningLangs = it.learningLangs - l) } }
        }
        "target" -> LanguagePickerDialog(stringResource(R.string.default_target_lang), s.targetLang, onDismiss = { pick = null }) { l ->
            pick = null; if (l != null) scope.launch { c.settings.update { it.copy(targetLang = l) } }
        }
    }
}

@Composable
fun TranslatorsScreen(onBack: () -> Unit) {
    val c = LocalContext.current.container
    val s by c.settings.flow.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    SettingsScaffold(stringResource(R.string.settings_translators), onBack) { m ->
        Column(m.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
            Text(stringResource(R.string.translators_desc), style = MaterialTheme.typography.bodySmall)
            listOf("mymemory" to "MyMemory", "deepl" to "DeepL", "baidu" to stringResource(R.string.engine_baidu), "ai" to stringResource(R.string.engine_ai)).forEach { (k, l) ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(s.translator == k, onClick = { scope.launch { c.settings.update { it.copy(translator = k) } } })
                    Text(l)
                }
            }
            SectionTitle("DeepL")
            var deepl by remember { mutableStateOf(c.secrets.get(SecretStore.DEEPL).orEmpty()) }
            OutlinedTextField(deepl, { deepl = it; c.secrets.put(SecretStore.DEEPL, it) }, label = { Text(stringResource(R.string.api_key)) }, singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
            SectionTitle(stringResource(R.string.engine_baidu))
            var appid by remember { mutableStateOf(c.secrets.get(SecretStore.BAIDU_APPID).orEmpty()) }
            var secret by remember { mutableStateOf(c.secrets.get(SecretStore.BAIDU_SECRET).orEmpty()) }
            OutlinedTextField(appid, { appid = it; c.secrets.put(SecretStore.BAIDU_APPID, it) }, label = { Text("APP ID") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(secret, { secret = it; c.secrets.put(SecretStore.BAIDU_SECRET, it) }, label = { Text(stringResource(R.string.secret_key)) }, singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
            Text(stringResource(R.string.keys_stored_locally), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 12.dp))
        }
    }
}

@Composable
fun SyncScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val c = ctx.container
    val s by c.settings.flow.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var owner by remember { mutableStateOf(s.syncOwner) }
    var repo by remember { mutableStateOf(s.syncRepo) }
    var token by remember { mutableStateOf(c.secrets.get(SecretStore.GITHUB_TOKEN).orEmpty()) }
    var running by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { status = c.user.kvGet("sync_last") }

    SettingsScaffold(stringResource(R.string.settings_sync), onBack) { m ->
        Column(m.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
            Text(stringResource(R.string.sync_desc), style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = {
                ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/settings/personal-access-tokens/new")))
            }) { Text(stringResource(R.string.create_token)) }
            OutlinedTextField(owner, { owner = it.trim() }, label = { Text(stringResource(R.string.github_owner)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(repo, { repo = it.trim() }, label = { Text(stringResource(R.string.github_repo)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(token, { token = it.trim() }, label = { Text("Token") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                Text(stringResource(R.string.sync_enabled), modifier = Modifier.weight(1f))
                Switch(s.syncEnabled, onCheckedChange = { v ->
                    scope.launch {
                        c.secrets.put(SecretStore.GITHUB_TOKEN, token)
                        c.settings.update { it.copy(syncEnabled = v, syncOwner = owner, syncRepo = repo) }
                        SyncWorker.schedule(ctx, v)
                    }
                })
            }
            Button(onClick = {
                scope.launch {
                    c.secrets.put(SecretStore.GITHUB_TOKEN, token)
                    c.settings.update { it.copy(syncOwner = owner, syncRepo = repo) }
                    running = true
                    status = try {
                        val r = c.syncClient()?.sync() ?: error(ctx.getString(R.string.sync_incomplete))
                        ctx.getString(R.string.sync_ok, r.pulled, r.pushed)
                    } catch (e: Exception) {
                        ctx.getString(R.string.sync_failed, e.message ?: e.toString())
                    }
                    running = false
                }
            }, enabled = !running && owner.isNotBlank() && repo.isNotBlank() && token.isNotBlank()) { Text(stringResource(R.string.sync_now)) }
            if (running) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
            status?.let { st ->
                val parts = st.split('|')
                val text = if (parts.size >= 2 && parts[0].toLongOrNull() != null)
                    DateFormat.getDateTimeInstance().format(Date(parts[0].toLong())) + " · " + parts.drop(1).joinToString(" ")
                else st
                Text(text, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
            }
        }
    }
}

@Composable
fun AboutScreen(onBack: () -> Unit) {
    val c = LocalContext.current.container
    val installed by c.packs.installed.collectAsStateWithLifecycle()
    SettingsScaffold(stringResource(R.string.settings_about), onBack) { m ->
        Column(m.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleLarge)
            Text("v" + dev.aidict.app.BuildConfig.VERSION_NAME + " · GPL-3.0")
            Text(stringResource(R.string.about_desc), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 8.dp))
            SectionTitle(stringResource(R.string.installed_data_sources))
            installed.forEach { p -> Text("• ${p.name} — ${p.source} (${p.license})", style = MaterialTheme.typography.bodySmall) }
            SectionTitle(stringResource(R.string.online_data_sources))
            listOf(
                "Wiktionary / Wikipedia — CC BY-SA 4.0 (Wikimedia Foundation)",
                "Tatoeba — CC BY 2.0 FR",
                "Free Dictionary API (dictionaryapi.dev) — CC BY-SA 3.0",
                "OpenThesaurus — CC BY-SA 4.0",
                "LanguageTool — LGPL 2.1",
                "MyMemory — translated.net",
            ).forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
            SectionTitle(stringResource(R.string.software))
            listOf(
                "llama.cpp — MIT", "Jetpack Compose, Room, WorkManager — Apache-2.0", "SQLite — public domain",
                "OkHttp — Apache-2.0", "Anthropic Java SDK — MIT", "Tink — Apache-2.0",
                "Qwen3.5 / Gemma 4 model weights — Apache-2.0",
            ).forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
        }
    }
}

@Suppress("unused") private val keepChip: @Composable () -> Unit = { AssistChip(onClick = {}, label = {}) }
