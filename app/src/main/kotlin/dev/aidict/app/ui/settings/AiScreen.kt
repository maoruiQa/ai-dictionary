package dev.aidict.app.ui.settings

import dev.aidict.app.ui.common.rememberLocalNetworkRequest
import dev.aidict.model.LocalAddress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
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
import dev.aidict.ai.ChatMessage
import dev.aidict.ai.GenerateEvent
import dev.aidict.ai.GenerateRequest
import dev.aidict.ai.ModelOption
import dev.aidict.ai.OpenAiProvider
import dev.aidict.ai.Reason
import dev.aidict.ai.Role
import dev.aidict.app.R
import dev.aidict.app.ai.DeviceProfiler
import dev.aidict.app.container
import dev.aidict.app.data.SecretStore
import dev.aidict.app.ui.common.SectionTitle
import dev.aidict.app.ui.common.formatBytes
import kotlinx.coroutines.launch

/** 推荐理由的本地化文字。 */
@Composable
fun reasonText(r: Reason): String {
    val a = r.args
    return when (r.code) {
        Reason.Code.RAM_TIER -> stringResource(R.string.reason_ram_tier, a[0], a[1])
        Reason.Code.FITS_MEMORY -> stringResource(R.string.reason_fits_memory, a[0])
        Reason.Code.TOO_BIG -> stringResource(R.string.reason_too_big, a[0], a[1])
        Reason.Code.GOOD_FOR_LANGUAGES -> stringResource(R.string.reason_good_langs, a[0].split(',').joinToString { dev.aidict.app.ui.common.langName(it) })
        Reason.Code.EST_SPEED -> stringResource(R.string.reason_est_speed, a[0])
        Reason.Code.FAST_INT8 -> stringResource(R.string.reason_fast_int8)
        Reason.Code.SLOW_WARNING -> stringResource(R.string.reason_slow, a[0])
        Reason.Code.LOW_STORAGE -> stringResource(R.string.reason_low_storage, a[0], a[1])
        Reason.Code.NOT_ARM64 -> stringResource(R.string.reason_not_arm64)
        Reason.Code.LOW_RAM -> stringResource(R.string.reason_low_ram)
        Reason.Code.PREFER_CLOUD -> stringResource(R.string.reason_prefer_cloud)
    }
}

@Composable
fun AiScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val c = ctx.container
    val s by c.settings.flow.collectAsStateWithLifecycle()
    val installed by c.ai.installed.collectAsStateWithLifecycle()
    val progress by c.ai.progress().collectAsState(initial = emptyMap())
    val scope = rememberCoroutineScope()
    val profile = remember { DeviceProfiler.profile(ctx) }
    val rec = remember(s.learningLangs, s.nativeLang) { c.ai.recommender.recommend(profile, (s.learningLangs + s.nativeLang).distinct()) }
    var testOut by remember { mutableStateOf<String?>(null) }
    val requestLocal = rememberLocalNetworkRequest()

    fun use(engine: String) = scope.launch { c.settings.update { it.copy(aiEngine = engine) } }

    SettingsScaffold(stringResource(R.string.settings_ai), onBack) { m ->
        Column(m.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            Text(stringResource(R.string.ai_principle), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
            SectionTitle(stringResource(R.string.your_device))
            Text(DeviceProfiler.describe(profile))
            rec.deviceReasons.forEach { Text("• " + reasonText(it), style = MaterialTheme.typography.bodySmall) }

            SectionTitle(stringResource(R.string.engine))
            EngineRadio(s.aiEngine == "none", stringResource(R.string.ai_off)) { use("none") }

            rec.primary?.let { p ->
                Text(stringResource(R.string.recommended_for_you), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
                ModelCard(p, true, s.aiEngine, installed, progress, onUse = { use("local:${p.spec.id}") }, onDownload = { scope.launch { c.ai.download(p.spec) } }, onDelete = { c.ai.delete(p.spec) })
            }
            if (rec.alternatives.isNotEmpty()) Text(stringResource(R.string.other_models), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
            rec.alternatives.forEach { o ->
                ModelCard(o, false, s.aiEngine, installed, progress, onUse = { use("local:${o.spec.id}") }, onDownload = { scope.launch { c.ai.download(o.spec) } }, onDelete = { c.ai.delete(o.spec) })
            }
            if (rec.unsupported.isNotEmpty()) {
                var show by remember { mutableStateOf(false) }
                TextButton(onClick = { show = !show }) { Text(stringResource(R.string.unsupported_models, rec.unsupported.size)) }
                if (show) rec.unsupported.forEach { o ->
                    Text(o.spec.name + " · " + formatBytes(o.spec.sizeBytes), style = MaterialTheme.typography.bodyMedium)
                    o.reasons.forEach { Text("  • " + reasonText(it), style = MaterialTheme.typography.bodySmall) }
                }
            }

            // ---- 云端
            SectionTitle(stringResource(R.string.cloud_ai))
            Text(stringResource(R.string.cloud_ai_desc), style = MaterialTheme.typography.bodySmall)
            EngineRadio(s.aiEngine == "claude", "Claude (Anthropic)") { use("claude") }
            if (s.aiEngine == "claude") {
                var key by remember { mutableStateOf(c.secrets.get(SecretStore.CLAUDE).orEmpty()) }
                SecretField(stringResource(R.string.api_key), key) { key = it; c.secrets.put(SecretStore.CLAUDE, it) }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("claude-opus-5-5" to "Opus 5.5", "claude-sonnet-5-5" to "Sonnet 5.5", "claude-haiku-5-5" to "Haiku 5.5").forEach { (id, label) ->
                        androidx.compose.material3.FilterChip(s.claudeModel == id, onClick = { scope.launch { c.settings.update { it.copy(claudeModel = id) } } }, label = { Text(label) })
                    }
                }
                Text(stringResource(R.string.claude_fallback_note), style = MaterialTheme.typography.bodySmall)
            }
            EngineRadio(s.aiEngine == "openai", stringResource(R.string.cloud_openai_compat)) { use("openai") }
            if (s.aiEngine == "openai") {
                val provider = runCatching { OpenAiProvider.valueOf(s.openAiProvider) }.getOrDefault(OpenAiProvider.DEEPSEEK)
                var menu by remember { mutableStateOf(false) }
                OutlinedButton(onClick = { menu = true }) { Text(provider.displayName) }
                DropdownMenu(menu, onDismissRequest = { menu = false }) {
                    OpenAiProvider.entries.forEach { p ->
                        DropdownMenuItem(text = { Text(p.displayName) }, onClick = { menu = false; scope.launch { c.settings.update { it.copy(openAiProvider = p.name, openAiBaseUrl = "", openAiModel = "") } } })
                    }
                }
                var key by remember(provider) { mutableStateOf(c.secrets.get(SecretStore.OPENAI_PREFIX + provider.name).orEmpty()) }
                SecretField(stringResource(R.string.api_key), key) { key = it; c.secrets.put(SecretStore.OPENAI_PREFIX + provider.name, it) }
                var base by remember(provider) { mutableStateOf(s.openAiBaseUrl.ifBlank { provider.baseUrl }) }
                var model by remember(provider) { mutableStateOf(s.openAiModel.ifBlank { provider.defaultModel }) }
                OutlinedTextField(base, { base = it }, label = { Text("Base URL") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(model, { model = it }, label = { Text(stringResource(R.string.model_name)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                TextButton(onClick = {
                    scope.launch { c.settings.update { it.copy(openAiBaseUrl = base.trim(), openAiModel = model.trim()) } }
                    requestLocal(listOf(base.trim())) {}  // 局域网 Ollama / LM Studio：Android 17+ 需要本地网络授权
                }) { Text(stringResource(R.string.save)) }
                if (LocalAddress.isLanUrl(base)) Text(stringResource(R.string.local_network_needed), style = MaterialTheme.typography.bodySmall)
            }

            SectionTitle(stringResource(R.string.ai_behaviour))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.auto_ai_explain), modifier = Modifier.weight(1f))
                Switch(s.autoAiExplain, onCheckedChange = { v -> scope.launch { c.settings.update { it.copy(autoAiExplain = v) } } })
            }
            OutlinedButton(onClick = {
                testOut = "…"
                scope.launch {
                    val e = c.ai.engine()
                    if (e == null) { testOut = ctx.getString(R.string.ai_not_configured); return@launch }
                    val sb = StringBuilder()
                    e.generate(GenerateRequest(listOf(ChatMessage(Role.USER, "Reply with one short sentence: what is the German word for 'house'?")), maxTokens = 60)).collect { ev ->
                        when (ev) {
                            is GenerateEvent.Token -> { sb.append(ev.text); testOut = sb.toString() }
                            is GenerateEvent.Failure -> testOut = "${ev.kind}: ${ev.message}"
                            is GenerateEvent.Done -> testOut = sb.toString() + "\n(${ev.stop}, ${ev.outputTokens ?: "?"} tokens)"
                        }
                    }
                }
            }, modifier = Modifier.padding(vertical = 8.dp)) { Text(stringResource(R.string.test_engine)) }
            testOut?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
    }
}

@Composable
private fun EngineRadio(selected: Boolean, label: String, onClick: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected, onClick = onClick)
        Text(label)
    }
}

@Composable
private fun SecretField(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(value, onChange, label = { Text(label) }, singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
}

@Composable
private fun ModelCard(
    o: ModelOption, primary: Boolean, engine: String, installed: Set<String>, progress: Map<String, Pair<Long, Long>>,
    onUse: () -> Unit, onDownload: () -> Unit, onDelete: () -> Unit,
) {
    val id = o.spec.id
    val isInstalled = id in installed
    val pr = progress[id]
    Card(
        Modifier.fillMaxWidth().padding(vertical = 4.dp),
        colors = if (primary) CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer) else CardDefaults.cardColors(),
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                RadioButton(engine == "local:$id", onClick = onUse, enabled = isInstalled)
                Column(Modifier.weight(1f)) {
                    Text(o.spec.name, style = MaterialTheme.typography.titleSmall)
                    Text(
                        stringResource(R.string.model_line, formatBytes(o.spec.sizeBytes), o.runtimeMb / 1024.0, o.estTokensPerSec, o.spec.license),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            o.reasons.forEach { Text("• " + reasonText(it), style = MaterialTheme.typography.bodySmall) }
            if (pr != null) LinearProgressIndicator(progress = { if (pr.second > 0) pr.first.toFloat() / pr.second else 0f }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
            Row {
                if (!isInstalled && pr == null) Button(onClick = onDownload) { Text(stringResource(R.string.download)) }
                if (isInstalled) {
                    if (engine != "local:$id") Button(onClick = onUse) { Text(stringResource(R.string.use_this)) }
                    TextButton(onClick = onDelete) { Text(stringResource(R.string.delete)) }
                }
            }
        }
    }
}
