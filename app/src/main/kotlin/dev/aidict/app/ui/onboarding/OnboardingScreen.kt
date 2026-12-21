package dev.aidict.app.ui.onboarding

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.aidict.app.R
import dev.aidict.app.ai.DeviceProfiler
import dev.aidict.app.container
import dev.aidict.app.ui.common.formatBytes
import dev.aidict.app.ui.common.langName
import dev.aidict.app.ui.settings.reasonText
import dev.aidict.model.Languages
import kotlinx.coroutines.launch
import java.util.Locale

/** 首次启动：① 语言 ② 根据手机配置推荐 AI 模型 ③ 选择词库。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OnboardingScreen(onDone: () -> Unit) {
    val ctx = LocalContext.current
    val c = ctx.container
    val scope = rememberCoroutineScope()
    var step by rememberSaveable { mutableIntStateOf(0) }
    val sysLang = Locale.getDefault().language.let { if (Languages.get(it) != null) it else "en" }
    var native by rememberSaveable { mutableStateOf(sysLang) }
    val learning = remember { mutableStateListOf<String>().apply { addAll(if (sysLang == "en") listOf("de") else listOf("en", "de").filter { it != sysLang }) } }
    var aiChoice by rememberSaveable { mutableStateOf<String?>(null) }
    val pickedPacks = remember { mutableStateListOf<String>() }
    val notif = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }

    Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        LinearProgressIndicator(progress = { (step + 1) / 3f }, modifier = Modifier.fillMaxWidth())
        when (step) {
            0 -> {
                Text(stringResource(R.string.onb_welcome), style = MaterialTheme.typography.headlineSmall)
                Text(stringResource(R.string.onb_welcome_body), style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(R.string.native_lang), style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Languages.all.forEach { l -> FilterChip(native == l.code, onClick = { native = l.code; learning.remove(l.code) }, label = { Text(langName(l.code)) }) }
                }
                Text(stringResource(R.string.learning_langs), style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Languages.CORE.filter { it != native }.forEach { code ->
                        FilterChip(code in learning, onClick = { if (code in learning) learning.remove(code) else learning.add(code) }, label = { Text(langName(code)) })
                    }
                }
                Text(stringResource(R.string.onb_more_langs_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Button(onClick = { step = 1 }, enabled = learning.isNotEmpty()) { Text(stringResource(R.string.next)) }
            }
            1 -> {
                val profile = remember { DeviceProfiler.profile(ctx) }
                val rec = remember(native, learning.toList()) { c.ai.recommender.recommend(profile, (learning + native).distinct()) }
                LaunchedEffect(rec) { if (aiChoice == null) aiChoice = rec.primary?.let { "local:${it.spec.id}" } ?: "none" }
                Text(stringResource(R.string.onb_ai_title), style = MaterialTheme.typography.headlineSmall)
                Text(stringResource(R.string.ai_principle), style = MaterialTheme.typography.bodySmall)
                Card { Column(Modifier.padding(12.dp)) {
                    Text(DeviceProfiler.describe(profile), style = MaterialTheme.typography.titleSmall)
                    rec.deviceReasons.forEach { Text("• " + reasonText(it), style = MaterialTheme.typography.bodySmall) }
                } }
                (listOfNotNull(rec.primary) + rec.alternatives.take(3)).forEach { o ->
                    val key = "local:${o.spec.id}"
                    Card(
                        Modifier.fillMaxWidth().clickable { aiChoice = key },
                        colors = if (o === rec.primary) CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer) else CardDefaults.cardColors(),
                    ) {
                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(aiChoice == key, onClick = { aiChoice = key })
                            Column {
                                Text(o.spec.name + if (o === rec.primary) "  ★ " + stringResource(R.string.recommended) else "", style = MaterialTheme.typography.titleSmall)
                                Text(stringResource(R.string.model_line, formatBytes(o.spec.sizeBytes), o.runtimeMb / 1024.0, o.estTokensPerSec, o.spec.license), style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
                ListItem(
                    headlineContent = { Text(stringResource(R.string.onb_ai_cloud_later)) },
                    leadingContent = { RadioButton(aiChoice == "none", onClick = { aiChoice = "none" }) },
                    modifier = Modifier.clickable { aiChoice = "none" },
                )
                Row {
                    TextButton(onClick = { step = 0 }) { Text(stringResource(R.string.back)) }
                    Spacer(Modifier.weight(1f))
                    Button(onClick = { step = 2 }) { Text(stringResource(R.string.next)) }
                }
            }
            else -> {
                val catalog by c.packs.catalog.collectAsStateWithLifecycle()
                var loading by remember { mutableStateOf(false) }
                LaunchedEffect(Unit) {
                    if (catalog == null && c.settings.current.catalogUrls.isNotEmpty()) { loading = true; c.packs.refreshCatalog(); loading = false }
                }
                val recPacks = remember(catalog) { c.packs.recommended(learning.toList(), native) }
                LaunchedEffect(recPacks) {
                    if (pickedPacks.isEmpty()) pickedPacks.addAll(recPacks.filter { p -> p.glossLang == native || p.kind == "sentences" || p.glossLang == "en" && p.size < 200L * 1024 * 1024 }.map { it.id })
                }
                Text(stringResource(R.string.onb_packs_title), style = MaterialTheme.typography.headlineSmall)
                Text(stringResource(R.string.onb_packs_body), style = MaterialTheme.typography.bodySmall)
                if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (catalog == null && !loading) Text(stringResource(R.string.onb_packs_later), style = MaterialTheme.typography.bodyMedium)
                recPacks.forEach { p ->
                    ListItem(
                        headlineContent = { Text(p.name) },
                        supportingContent = { Text("${langName(p.srcLang)} → ${p.glossLang.split(',').joinToString { langName(it) }} · ${formatBytes(p.size)} · ${p.license}") },
                        leadingContent = { Checkbox(p.id in pickedPacks, onCheckedChange = { if (it) pickedPacks.add(p.id) else pickedPacks.remove(p.id) }) },
                    )
                }
                val total = recPacks.filter { it.id in pickedPacks }.sumOf { it.size }
                if (total > 0) Text(stringResource(R.string.download_total, formatBytes(total)), style = MaterialTheme.typography.bodySmall)
                Row {
                    TextButton(onClick = { step = 1 }) { Text(stringResource(R.string.back)) }
                    Spacer(Modifier.weight(1f))
                    Button(onClick = {
                        if (Build.VERSION.SDK_INT >= 33) notif.launch(Manifest.permission.POST_NOTIFICATIONS)
                        scope.launch {
                            val ai = aiChoice ?: "none"
                            c.settings.update {
                                it.copy(onboarded = true, nativeLang = native, targetLang = native, learningLangs = learning.toList(), aiEngine = ai)
                            }
                            recPacks.filter { it.id in pickedPacks }.forEach { c.packs.download(it) }
                            c.ai.catalog.models.firstOrNull { "local:${it.id}" == ai }?.let { c.ai.download(it) }
                            c.user.ensureDefaultWordbook(ctx.getString(R.string.default_wordbook))
                            onDone()
                        }
                    }) { Text(stringResource(R.string.finish)) }
                }
            }
        }
    }
}
