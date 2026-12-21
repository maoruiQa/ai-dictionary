package dev.aidict.app.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.aidict.app.R
import dev.aidict.app.container
import dev.aidict.app.data.SecretStore
import dev.aidict.app.ui.common.rememberLocalNetworkRequest
import dev.aidict.model.LocalAddress
import dev.aidict.speech.TtsApiConfig
import dev.aidict.speech.TtsApiPresets
import dev.aidict.speech.TtsApiProtocol
import dev.aidict.speech.TtsSamples
import kotlinx.coroutines.launch

/** 已保存配置的标题和一行摘要：模板名只在协议一致时用（用户可能选了模板后又换了协议）。 */
@Composable
fun ttsApiSummary(api: TtsApiConfig): Pair<String, String> {
    val preset = TtsApiPresets.byId(api.presetId)?.takeIf { it.protocol == api.protocol && it.id != "custom" }
    val title = preset?.name ?: ttsProtocolLabel(api.protocol)
    val host = runCatching { java.net.URI(api.baseUrl.substringBefore('{')).host }.getOrNull()
    val line = when (api.protocol) {
        TtsApiProtocol.CUSTOM -> host ?: api.baseUrl
        TtsApiProtocol.AZURE -> listOf(api.baseUrl, api.voice).filter { it.isNotBlank() }.joinToString(" · ")
        TtsApiProtocol.GOOGLE -> listOf(host.orEmpty(), api.voice).filter { it.isNotBlank() }.joinToString(" · ")
        else -> listOf(api.model, api.voice).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { host ?: api.baseUrl }
    }
    return title to line
}

@Composable
private fun ttsProtocolLabel(p: TtsApiProtocol) = stringResource(
    when (p) {
        TtsApiProtocol.OPENAI -> R.string.tts_proto_openai
        TtsApiProtocol.AZURE -> R.string.tts_proto_azure
        TtsApiProtocol.GOOGLE -> R.string.tts_proto_google
        TtsApiProtocol.ELEVENLABS -> R.string.tts_proto_elevenlabs
        TtsApiProtocol.CUSTOM -> R.string.tts_proto_custom
    },
)

/** 在线 TTS API 的设置对话框。 */
@Composable
fun TtsApiDialog(initial: TtsApiConfig?, sampleLang: String, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val c = ctx.container
    val scope = rememberCoroutineScope()
    val uri = LocalUriHandler.current
    val requestLocal = rememberLocalNetworkRequest()

    var presetId by remember { mutableStateOf(initial?.presetId ?: "openai") }
    var protocol by remember { mutableStateOf(initial?.protocol ?: TtsApiProtocol.OPENAI) }
    var base by remember { mutableStateOf(initial?.baseUrl ?: TtsApiPresets.byId("openai")!!.baseUrl) }
    var model by remember { mutableStateOf(initial?.model ?: TtsApiPresets.byId("openai")!!.model) }
    var voice by remember { mutableStateOf(initial?.voice ?: TtsApiPresets.byId("openai")!!.voice) }
    var perLang by remember { mutableStateOf(initial?.voices?.entries?.joinToString("\n") { "${it.key}=${it.value}" }.orEmpty()) }
    var authHeader by remember { mutableStateOf(initial?.authHeader.orEmpty()) }
    var key by remember { mutableStateOf(c.secrets.get(SecretStore.TTS_API_KEY).orEmpty()) }
    var status by remember { mutableStateOf<String?>(null) }

    fun current() = TtsApiConfig(
        protocol = protocol, baseUrl = base.trim(), model = model.trim(), voice = voice.trim(),
        voices = perLang.lines().mapNotNull { l -> l.split('=', limit = 2).takeIf { it.size == 2 }?.let { it[0].trim() to it[1].trim() } }
            .filter { it.first.isNotEmpty() && it.second.isNotEmpty() }.toMap(),
        authHeader = authHeader.trim(), presetId = presetId,
    )

    fun lanUrls(): List<String> = listOf(base.trim().replace(Regex("\\{[a-z]+\\}"), "x")).filter { it.contains("://") }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxWidth().padding(16.dp), shape = MaterialTheme.shapes.large) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.tts_api), style = MaterialTheme.typography.titleLarge)

                Text(stringResource(R.string.cloud_preset), style = MaterialTheme.typography.labelLarge)
                Box {
                    var menu by remember { mutableStateOf(false) }
                    OutlinedButton(onClick = { menu = true }) {
                        Text(TtsApiPresets.byId(presetId)?.let { if (it.id == "custom") stringResource(R.string.cloud_custom) else it.name } ?: presetId)
                    }
                    DropdownMenu(menu, onDismissRequest = { menu = false }) {
                        TtsApiPresets.all.forEach { p ->
                            DropdownMenuItem(text = { Text(if (p.id == "custom") stringResource(R.string.cloud_custom) else p.name) }, onClick = {
                                menu = false
                                presetId = p.id; protocol = p.protocol; base = p.baseUrl; model = p.model; voice = p.voice; authHeader = ""
                            })
                        }
                    }
                }
                TtsApiPresets.byId(presetId)?.keyPage?.let { page ->
                    Text(stringResource(R.string.cloud_get_key, page), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.clickable { runCatching { uri.openUri(page) } })
                }

                Text(stringResource(R.string.cloud_protocol), style = MaterialTheme.typography.labelLarge)
                // 换协议时，若各字段还是某个模板的默认值（用户没改过），换成新协议模板的默认值，免得留下别家的地址
                fun switchTo(p: TtsApiProtocol) {
                    if (p == protocol) return
                    val untouched = TtsApiPresets.all.any { it.protocol == protocol && it.baseUrl == base.trim() } || base.isBlank()
                    protocol = p
                    if (untouched) TtsApiPresets.all.firstOrNull { it.protocol == p }?.let { d ->
                        presetId = d.id; base = d.baseUrl; model = d.model; voice = d.voice
                    }
                }
                TtsApiProtocol.entries.forEach { p ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { switchTo(p) }) {
                        RadioButton(protocol == p, onClick = { switchTo(p) })
                        Text(ttsProtocolLabel(p))
                    }
                }

                OutlinedTextField(base, { base = it }, singleLine = protocol != TtsApiProtocol.CUSTOM, modifier = Modifier.fillMaxWidth(), label = {
                    Text(stringResource(when (protocol) {
                        TtsApiProtocol.AZURE -> R.string.tts_api_region
                        TtsApiProtocol.CUSTOM -> R.string.tts_api_template
                        else -> R.string.cloud_base_url
                    }))
                })
                if (protocol == TtsApiProtocol.CUSTOM) Text(stringResource(R.string.tts_api_template_hint), style = MaterialTheme.typography.bodySmall)
                if (LocalAddress.isLanUrl(base)) Text(stringResource(R.string.local_network_needed), style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(key, { key = it }, singleLine = true, visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.api_key)) })
                if (protocol == TtsApiProtocol.OPENAI || protocol == TtsApiProtocol.ELEVENLABS) {
                    OutlinedTextField(model, { model = it }, singleLine = true, modifier = Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.model_name)) })
                }
                OutlinedTextField(voice, { voice = it }, singleLine = true, modifier = Modifier.fillMaxWidth(), label = {
                    Text(stringResource(if (protocol == TtsApiProtocol.AZURE || protocol == TtsApiProtocol.GOOGLE) R.string.tts_api_voice_auto else R.string.tts_api_voice))
                })
                OutlinedTextField(perLang, { perLang = it }, minLines = 2, modifier = Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.tts_api_voices)) })
                if (protocol == TtsApiProtocol.CUSTOM) {
                    OutlinedTextField(authHeader, { authHeader = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.cloud_auth_header, "Authorization")) })
                }

                status?.let { Text(it, style = MaterialTheme.typography.bodySmall) }

                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (initial != null) TextButton(onClick = {
                        scope.launch {
                            c.secrets.put(SecretStore.TTS_API_KEY, null)
                            c.settings.update { it.copy(ttsApi = null, ttsEngine = if (it.ttsEngine == "api") "auto" else it.ttsEngine) }
                            onDismiss()
                        }
                    }) { Text(stringResource(R.string.delete)) }
                    Box(Modifier.weight(1f))
                    TextButton(onClick = {
                        if (base.isBlank()) { status = ctx.getString(R.string.cloud_required); return@TextButton }
                        status = "…"
                        requestLocal(lanUrls()) {
                            scope.launch {
                                status = c.speaker.testApi(current(), key.trim(), TtsSamples.of(sampleLang), sampleLang)
                                    .fold({ ctx.getString(R.string.tts_api_ok) }, { it.message ?: it.toString() })
                            }
                        }
                    }) { Text(stringResource(R.string.cloud_test)) }
                    Button(onClick = {
                        if (base.isBlank()) { status = ctx.getString(R.string.cloud_required); return@Button }
                        scope.launch {
                            c.secrets.put(SecretStore.TTS_API_KEY, key.trim())
                            c.settings.update { it.copy(ttsApi = current()) }
                            requestLocal(lanUrls()) {}
                            onDismiss()
                        }
                    }) { Text(stringResource(R.string.save)) }
                }
            }
        }
    }
}
