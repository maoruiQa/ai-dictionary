package dev.aidict.app.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import dev.aidict.app.data.PackInfo
import dev.aidict.model.Languages
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.aidict.app.R
import dev.aidict.app.container
import dev.aidict.app.ui.common.LocalNetworkPermission
import dev.aidict.app.ui.common.SectionTitle
import dev.aidict.app.ui.common.rememberLocalNetworkRequest
import dev.aidict.app.ui.common.formatBytes
import dev.aidict.app.ui.common.langName
import kotlinx.coroutines.launch

@Composable
fun PacksScreen(onBack: () -> Unit) {
    val c = LocalContext.current.container
    val pm = c.packs
    val installed by pm.installed.collectAsStateWithLifecycle()
    val catalog by pm.catalog.collectAsStateWithLifecycle()
    val progress by pm.progress().collectAsState(initial = emptyMap())
    val s by c.settings.flow.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var error by remember { mutableStateOf<String?>(null) }
    var refreshing by remember { mutableStateOf(false) }
    var editSources by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf<String?>(null) }
    var expanded by remember { mutableStateOf(setOf<String>()) }
    val requestLocal = rememberLocalNetworkRequest()
    val ctx = LocalContext.current

    fun refresh() = scope.launch {
        refreshing = true
        error = pm.refreshCatalog().exceptionOrNull()?.let { it.message ?: it.toString() }
        refreshing = false
    }
    LaunchedEffect(Unit) { if (s.catalogUrls.isNotEmpty()) refresh() }

    SettingsScaffold(stringResource(R.string.settings_packs), onBack) { m ->
        LazyColumn(m.fillMaxSize().padding(horizontal = 8.dp)) {
            item { SectionTitle(stringResource(R.string.packs_installed)) }
            if (pm.registry.failures.isNotEmpty()) item {
                pm.registry.failures.forEach { (f, msg) -> Text("$f: $msg", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
            items(installed, key = { "i-" + it.id }) { p ->
                ListItem(
                    headlineContent = { Text(p.name) },
                    supportingContent = { Text("${langName(p.srcLang)} → ${p.glossLang.split(',').joinToString { langName(it) }} · ${formatBytes(p.sizeBytes)} · ${p.license}") },
                    leadingContent = { Switch(p.enabled, onCheckedChange = { v -> scope.launch { pm.setEnabled(p.id, v) } }) },
                    trailingContent = {
                        Row {
                            IconButton(onClick = { scope.launch { pm.move(p.id, -1) } }) { Icon(Icons.Default.ArrowUpward, stringResource(R.string.move_up)) }
                            IconButton(onClick = { scope.launch { pm.move(p.id, 1) } }) { Icon(Icons.Default.ArrowDownward, stringResource(R.string.move_down)) }
                            IconButton(onClick = { confirmDelete = p.id }) { Icon(Icons.Default.Delete, stringResource(R.string.delete)) }
                        }
                    },
                )
            }
            item {
                SectionTitle(stringResource(R.string.packs_available)) {
                    TextButton(onClick = { editSources = true }) { Text(stringResource(R.string.download_sources)) }
                    IconButton(onClick = { refresh() }) { Icon(Icons.Default.Refresh, stringResource(R.string.refresh)) }
                }
                if (refreshing) LinearProgressIndicator(Modifier.fillMaxWidth())
                error?.let { Text(stringResource(R.string.catalog_error, it), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                if (error != null && LocalNetworkPermission.needed(ctx, s.catalogUrls + s.extraMirrors)) {
                    Text(stringResource(R.string.local_network_needed), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { requestLocal(s.catalogUrls + s.extraMirrors) { refresh() } }) { Text(stringResource(R.string.local_network_allow)) }
                }
                if (catalog == null && s.catalogUrls.isEmpty()) Text(stringResource(R.string.catalog_not_configured), style = MaterialTheme.typography.bodySmall)
            }
            val have = installed.map { it.id }.toSet()
            val (corePacks, extraPacks) = catalog?.packs.orEmpty().filter { it.id !in have }.partition { it.isCore }
            if (corePacks.isNotEmpty()) item(key = "core-title") {
                Text(stringResource(R.string.packs_core_languages), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp, start = 8.dp))
            }
            items(corePacks, key = { "a-" + it.id }) { p -> AvailablePack(p, progress[p.id]) { pm.download(p) } }
            if (extraPacks.isNotEmpty()) {
                item(key = "extra-title") {
                    Column(Modifier.padding(top = 16.dp, start = 8.dp, end = 8.dp)) {
                        Text(stringResource(R.string.packs_more_languages), style = MaterialTheme.typography.titleSmall)
                        Text(stringResource(R.string.packs_more_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                val order = Languages.EXTRA
                extraPacks.groupBy { it.extraLang }.toList()
                    .sortedBy { (lang, _) -> order.indexOf(lang).let { if (it < 0) order.size else it } }
                    .forEach { (lang, packs) ->
                        val open = lang in expanded
                        item(key = "x-$lang") {
                            ListItem(
                                headlineContent = { Text(langName(lang)) },
                                supportingContent = { Text(stringResource(R.string.packs_count, packs.size, formatBytes(packs.sumOf { it.size }))) },
                                trailingContent = {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        TextButton(onClick = { packs.filter { progress[it.id] == null }.forEach(pm::download) }) { Text(stringResource(R.string.install_all)) }
                                        Icon(if (open) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown, null)
                                    }
                                },
                                modifier = Modifier.clickable { expanded = if (open) expanded - lang else expanded + lang },
                            )
                        }
                        if (open) items(packs, key = { "a-" + it.id }) { p -> AvailablePack(p, progress[p.id]) { pm.download(p) } }
                    }
            }
        }
    }
    confirmDelete?.let { id ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text(stringResource(R.string.delete_pack_q)) },
            text = { Text(id) },
            confirmButton = { TextButton(onClick = { pm.delete(id); confirmDelete = null }) { Text(stringResource(R.string.delete)) } },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text(stringResource(android.R.string.cancel)) } },
        )
    }
    if (editSources) {
        var urls by remember { mutableStateOf(s.catalogUrls.joinToString("\n")) }
        var mirrors by remember { mutableStateOf(s.extraMirrors.joinToString("\n")) }
        AlertDialog(
            onDismissRequest = { editSources = false },
            title = { Text(stringResource(R.string.download_sources)) },
            text = {
                Column {
                    OutlinedTextField(urls, { urls = it }, label = { Text(stringResource(R.string.catalog_urls)) }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(mirrors, { mirrors = it }, label = { Text(stringResource(R.string.mirror_templates)) }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
                    Text(stringResource(R.string.mirror_help), style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        val newUrls = urls.lines().map(String::trim).filter(String::isNotBlank)
                        val newMirrors = mirrors.lines().map(String::trim).filter(String::isNotBlank)
                        c.settings.update { it.copy(catalogUrls = newUrls, extraMirrors = newMirrors) }
                        editSources = false
                        // 局域网镜像（NAS、本机服务）在 Android 17+ 需要先授权，授权框关闭后再刷新
                        requestLocal(newUrls + newMirrors) { refresh() }
                    }
                }) { Text(stringResource(R.string.save)) }
            },
            dismissButton = { TextButton(onClick = { editSources = false }) { Text(stringResource(android.R.string.cancel)) } },
        )
    }
}

@Suppress("unused") private val keepAlign = Alignment.Center

/** 目录里一个可下载的词库：名称、语言、条目数、大小、许可证，下载中显示进度。 */
@Composable
private fun AvailablePack(p: PackInfo, pr: Pair<Long, Long>?, onDownload: () -> Unit) {
    ListItem(
        headlineContent = { Text(p.name) },
        supportingContent = {
            Column {
                Text("${langName(p.srcLang)} → ${p.glossLang.split(',').joinToString { langName(it) }} · ${p.entries} · ${formatBytes(p.size)} · ${p.license}")
                if (pr != null) LinearProgressIndicator(
                    progress = { if (pr.second > 0) pr.first.toFloat() / pr.second else 0f },
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                )
            }
        },
        trailingContent = {
            if (pr == null) IconButton(onClick = onDownload) { Icon(Icons.Default.Download, stringResource(R.string.download)) }
        },
    )
}
