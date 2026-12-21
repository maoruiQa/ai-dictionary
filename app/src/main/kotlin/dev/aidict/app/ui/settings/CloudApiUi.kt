package dev.aidict.app.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import dev.aidict.ai.ApiProtocol
import dev.aidict.ai.ChatMessage
import dev.aidict.ai.CloudEngines
import dev.aidict.ai.CloudHttp
import dev.aidict.ai.CloudPresets
import dev.aidict.ai.CloudProfile
import dev.aidict.ai.GenerateEvent
import dev.aidict.ai.GenerateRequest
import dev.aidict.ai.Role
import dev.aidict.app.R
import dev.aidict.app.container
import dev.aidict.app.data.AppSettings
import dev.aidict.app.data.SecretStore
import dev.aidict.app.ui.common.SectionTitle
import dev.aidict.app.ui.common.rememberLocalNetworkRequest
import dev.aidict.model.LocalAddress
import kotlinx.coroutines.launch
import java.util.UUID

@Composable
fun protocolLabel(p: ApiProtocol) = stringResource(
    when (p) {
        ApiProtocol.OPENAI_CHAT -> R.string.protocol_openai
        ApiProtocol.ANTHROPIC -> R.string.protocol_anthropic
        ApiProtocol.GEMINI -> R.string.protocol_gemini
    },
)

/** AI 设置页里的「云端 AI」部分：用户自建的 API 配置列表。 */
@Composable
fun CloudSection(s: AppSettings, use: (String) -> Unit) {
    var editing by remember { mutableStateOf<CloudProfile?>(null) }
    var creating by remember { mutableStateOf(false) }
    SectionTitle(stringResource(R.string.cloud_ai))
    Text(stringResource(R.string.cloud_ai_desc), style = MaterialTheme.typography.bodySmall)
    s.cloudProfiles.forEach { p ->
        Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
            Row(Modifier.padding(start = 4.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                RadioButton(s.aiEngine == "cloud:${p.id}", onClick = { use("cloud:${p.id}") })
                Column(Modifier.weight(1f).clickable { use("cloud:${p.id}") }.padding(vertical = 8.dp)) {
                    Text(p.name, style = MaterialTheme.typography.titleSmall)
                    Text(protocolLabel(p.protocol) + " · " + p.model, style = MaterialTheme.typography.bodySmall)
                }
                IconButton(onClick = { editing = p }) { Icon(Icons.Default.Edit, stringResource(R.string.cloud_edit)) }
            }
        }
    }
    OutlinedButton(onClick = { creating = true }, modifier = Modifier.padding(top = 4.dp)) { Text(stringResource(R.string.cloud_add)) }
    if (creating || editing != null) {
        CloudProfileDialog(
            initial = editing,
            onDismiss = { creating = false; editing = null },
            onSaved = { p ->
                val isNew = creating
                creating = false; editing = null
                if (isNew || s.aiEngine == "none") use("cloud:${p.id}")
            },
        )
    }
}

@Composable
fun CloudProfileDialog(initial: CloudProfile?, onDismiss: () -> Unit, onSaved: (CloudProfile) -> Unit) {
    val ctx = LocalContext.current
    val c = ctx.container
    val scope = rememberCoroutineScope()
    val uri = LocalUriHandler.current
    val requestLocal = rememberLocalNetworkRequest()
    val id = remember { initial?.id ?: UUID.randomUUID().toString().take(8) }

    var presetId by remember { mutableStateOf(initial?.presetId ?: "custom") }
    var name by remember { mutableStateOf(initial?.name.orEmpty()) }
    var protocol by remember { mutableStateOf(initial?.protocol ?: ApiProtocol.OPENAI_CHAT) }
    var base by remember { mutableStateOf(initial?.baseUrl.orEmpty()) }
    var model by remember { mutableStateOf(initial?.model.orEmpty()) }
    var key by remember { mutableStateOf(initial?.let { c.secrets.get(SecretStore.cloudKey(it.id)) }.orEmpty()) }
    var authHeader by remember { mutableStateOf(initial?.authHeader.orEmpty()) }
    var headers by remember { mutableStateOf(initial?.extraHeaders?.let(CloudHttp::formatHeaders).orEmpty()) }
    var advanced by remember { mutableStateOf(initial?.let { it.authHeader.isNotBlank() || it.extraHeaders.isNotEmpty() } ?: false) }
    var models by remember { mutableStateOf<List<String>?>(null) }
    var modelsMenu by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }

    fun current() = CloudProfile(
        id = id,
        name = name.trim().ifBlank { CloudPresets.byId(presetId)?.takeIf { it.id != "custom" }?.name ?: base.trim().removePrefix("https://").removePrefix("http://").substringBefore('/') },
        protocol = protocol,
        baseUrl = base.trim(),
        model = model.trim(),
        authHeader = authHeader.trim(),
        extraHeaders = CloudHttp.parseHeaders(headers),
        presetId = presetId,
    )

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxWidth().padding(16.dp), shape = MaterialTheme.shapes.large) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.cloud_edit), style = MaterialTheme.typography.titleLarge)

                // 模板：只预填字段
                Text(stringResource(R.string.cloud_preset), style = MaterialTheme.typography.labelLarge)
                Box {
                    var menu by remember { mutableStateOf(false) }
                    OutlinedButton(onClick = { menu = true }) { Text(CloudPresets.byId(presetId)?.let { if (it.id == "custom") stringResource(R.string.cloud_custom) else it.name } ?: presetId) }
                    DropdownMenu(menu, onDismissRequest = { menu = false }) {
                        CloudPresets.all.forEach { p ->
                            DropdownMenuItem(
                                text = { Text(if (p.id == "custom") stringResource(R.string.cloud_custom) else p.name) },
                                onClick = {
                                    menu = false
                                    presetId = p.id
                                    if (p.id != "custom") {
                                        name = p.name; protocol = p.protocol; base = p.baseUrl; model = p.defaultModel
                                        authHeader = ""; models = null
                                    }
                                },
                            )
                        }
                    }
                }
                CloudPresets.byId(presetId)?.keyPage?.let { page ->
                    Text(stringResource(R.string.cloud_get_key, page), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.clickable { runCatching { uri.openUri(page) } })
                }

                OutlinedTextField(name, { name = it }, label = { Text(stringResource(R.string.cloud_name)) }, singleLine = true, modifier = Modifier.fillMaxWidth())

                Text(stringResource(R.string.cloud_protocol), style = MaterialTheme.typography.labelLarge)
                ApiProtocol.entries.forEach { p ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { protocol = p; models = null }) {
                        RadioButton(protocol == p, onClick = { protocol = p; models = null })
                        Text(protocolLabel(p))
                    }
                }

                OutlinedTextField(base, { base = it; models = null }, label = { Text(stringResource(R.string.cloud_base_url)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                if (LocalAddress.isLanUrl(base)) Text(stringResource(R.string.local_network_needed), style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(key, { key = it }, label = { Text(stringResource(R.string.api_key)) }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())

                Box {
                    OutlinedTextField(
                        model, { model = it; if (models != null) modelsMenu = true },
                        label = { Text(stringResource(R.string.model_name)) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                        trailingIcon = {
                            if (busy) CircularProgressIndicator(Modifier.padding(8.dp))
                            else IconButton(onClick = {
                                busy = true; status = null
                                requestLocal(listOf(base.trim())) {
                                    scope.launch {
                                        val r = CloudEngines.listModels(current(), key.trim())
                                        busy = false
                                        r.onSuccess { models = it; modelsMenu = it.isNotEmpty(); status = ctx.getString(R.string.cloud_models_found, it.size) }
                                            .onFailure { status = it.message ?: it.toString() }
                                    }
                                }
                            }) { Icon(Icons.Default.Refresh, stringResource(R.string.cloud_fetch_models)) }
                        },
                    )
                    val q = model.trim()
                    val shown = models.orEmpty().let { all -> if (q.isEmpty() || q in all) all else all.filter { it.contains(q, ignoreCase = true) } }.take(200)
                    DropdownMenu(modelsMenu && shown.isNotEmpty(), onDismissRequest = { modelsMenu = false }, modifier = Modifier.heightIn(max = 360.dp)) {
                        shown.forEach { m -> DropdownMenuItem(text = { Text(m) }, onClick = { model = m; modelsMenu = false }) }
                    }
                }
                Text(stringResource(R.string.cloud_fetch_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (protocol == ApiProtocol.ANTHROPIC && CloudHttp.isOfficialAnthropic(base)) {
                    Text(stringResource(R.string.claude_fallback_note), style = MaterialTheme.typography.bodySmall)
                }

                TextButton(onClick = { advanced = !advanced }) { Text(stringResource(R.string.cloud_advanced)) }
                if (advanced) {
                    OutlinedTextField(authHeader, { authHeader = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.cloud_auth_header, protocol.defaultAuthHeader)) })
                    OutlinedTextField(headers, { headers = it }, minLines = 2, modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.cloud_extra_headers)) })
                }

                status?.let { Text(it, style = MaterialTheme.typography.bodySmall) }

                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (initial != null) TextButton(onClick = { scope.launch { c.ai.deleteProfile(initial.id); onDismiss() } }) { Text(stringResource(R.string.delete)) }
                    Box(Modifier.weight(1f))
                    TextButton(onClick = {
                        val p = current()
                        if (p.baseUrl.isBlank() || p.model.isBlank()) { status = ctx.getString(R.string.cloud_required); return@TextButton }
                        status = "…"
                        requestLocal(listOf(p.baseUrl)) {
                            scope.launch {
                                val sb = StringBuilder()
                                CloudEngines.create(p, key.trim()).generate(
                                    GenerateRequest(listOf(ChatMessage(Role.USER, "Reply with one short sentence: what is the German word for 'house'?")), maxTokens = 60),
                                ).collect { ev ->
                                    when (ev) {
                                        is GenerateEvent.Token -> { sb.append(ev.text); status = sb.toString() }
                                        is GenerateEvent.Failure -> status = "${ev.kind}: ${ev.message}"
                                        is GenerateEvent.Done -> status = sb.toString() + "\n(${ev.stop}, ${ev.outputTokens ?: "?"} tokens)"
                                    }
                                }
                            }
                        }
                    }) { Text(stringResource(R.string.cloud_test)) }
                    Button(onClick = {
                        val p = current()
                        if (p.baseUrl.isBlank() || p.model.isBlank()) { status = ctx.getString(R.string.cloud_required); return@Button }
                        scope.launch {
                            c.ai.saveProfile(p, key.trim())
                            requestLocal(listOf(p.baseUrl)) {}  // 局域网地址：Android 17+ 需要本地网络授权
                            onSaved(p)
                        }
                    }) { Text(stringResource(R.string.save)) }
                }
            }
        }
    }
}
