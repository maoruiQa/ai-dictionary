package dev.aidict.app.ui.settings

import android.content.ActivityNotFoundException
import android.content.Intent
import android.speech.tts.TextToSpeech
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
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
import dev.aidict.app.ai.DeviceProfiler
import dev.aidict.app.container
import dev.aidict.app.speech.OfflineVoices
import dev.aidict.app.speech.TtsEngine
import dev.aidict.app.ui.common.SectionTitle
import dev.aidict.app.ui.common.formatBytes
import dev.aidict.app.ui.common.langName
import dev.aidict.speech.TtsSamples
import dev.aidict.speech.TtsVoiceSpec
import dev.aidict.speech.VoiceOption
import kotlinx.coroutines.launch

@Composable
private fun voiceReason(o: VoiceOption, r: VoiceOption.Reason): String = when (r) {
    VoiceOption.Reason.TOO_SLOW -> stringResource(R.string.tts_reason_slow, o.rtf)
    VoiceOption.Reason.NOT_ENOUGH_RAM -> stringResource(R.string.tts_reason_ram, o.runtimeMb)
    VoiceOption.Reason.NOT_ENOUGH_STORAGE -> stringResource(R.string.tts_reason_storage)
    VoiceOption.Reason.UNSUPPORTED_CPU -> stringResource(R.string.tts_reason_cpu)
    VoiceOption.Reason.NON_COMMERCIAL -> stringResource(R.string.tts_reason_nc)
    VoiceOption.Reason.FAST -> stringResource(R.string.tts_reason_fast, o.rtf)
    VoiceOption.Reason.HIGH_QUALITY -> stringResource(R.string.tts_reason_quality)
    VoiceOption.Reason.SHARED -> stringResource(R.string.tts_reason_shared, o.alsoCovers.joinToString { langName(it) })
}

@Composable
fun SpeechScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val c = ctx.container
    val voices = c.voices
    val s by c.settings.flow.collectAsStateWithLifecycle()
    val installed by voices.installed.collectAsStateWithLifecycle()
    val progress by voices.progress().collectAsState(initial = emptyMap())
    val scope = rememberCoroutineScope()
    val profile = remember { DeviceProfiler.profile(ctx) }
    val langs = remember(s.nativeLang, s.learningLangs, s.targetLang) { (listOf(s.nativeLang) + s.learningLangs + s.targetLang).distinct() }
    val speedFactor by voices.speedFactor.collectAsStateWithLifecycle()
    val rec = remember(langs, installed, speedFactor) { voices.recommender.recommend(profile, langs, installed) }
    var status by remember { mutableStateOf<String?>(null) }
    var showAll by remember { mutableStateOf(false) }
    var editApi by remember { mutableStateOf(false) }
    val systemLangs = remember { mutableStateMapOf<String, Boolean>() }
    LaunchedEffect(langs) { langs.forEach { systemLangs[it] = c.speaker.system.supports(it) } }

    fun test(engine: TtsEngine, lang: String) = scope.launch {
        status = null
        c.speaker.test(engine, TtsSamples.of(lang), lang).onFailure { status = it.message ?: it.toString() }
    }

    SettingsScaffold(stringResource(R.string.settings_speech), onBack) { m ->
        Column(m.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            // ---- 朗读方式
            SectionTitle(stringResource(R.string.tts_order))
            Text(stringResource(R.string.tts_order_desc), style = MaterialTheme.typography.bodySmall)
            listOf("auto" to R.string.tts_order_auto, "system" to R.string.tts_order_system, "api" to R.string.tts_order_api).forEach { (k, label) ->
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable {
                    scope.launch { c.settings.update { it.copy(ttsEngine = k) } }
                }) {
                    RadioButton(s.ttsEngine == k || (k == "auto" && s.ttsEngine == "offline"), onClick = { scope.launch { c.settings.update { it.copy(ttsEngine = k) } } })
                    Text(stringResource(label))
                }
            }
            var speed by remember(s.ttsSpeed) { mutableFloatStateOf(s.ttsSpeed) }
            Text(stringResource(R.string.tts_speed, speed), modifier = Modifier.padding(top = 8.dp))
            Slider(speed, { speed = (it * 10).toInt() / 10f }, valueRange = 0.5f..2f, steps = 14,
                onValueChangeFinished = { scope.launch { c.settings.update { it.copy(ttsSpeed = speed) } } })
            status?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }

            // ---- 离线语音：每种语言
            SectionTitle(stringResource(R.string.tts_offline))
            Text(stringResource(R.string.tts_offline_desc, DeviceProfiler.describe(profile)), style = MaterialTheme.typography.bodySmall)
            if (!OfflineVoices.sherpaAvailable) Text(stringResource(R.string.tts_reason_cpu), color = MaterialTheme.colorScheme.error)
            rec.forEach { lv ->
                val current = voices.voiceFor(lv.lang)
                Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Column(Modifier.padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(langName(lv.lang), style = MaterialTheme.typography.titleSmall)
                                Text(
                                    current?.name ?: stringResource(R.string.tts_no_offline_voice),
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                            if (current != null) IconButton(onClick = { test(TtsEngine.OFFLINE, lv.lang) }) {
                                Icon(Icons.AutoMirrored.Filled.VolumeUp, stringResource(R.string.tts_preview))
                            }
                        }
                        // 已安装、支持这种语言的音色可切换
                        val usable = voices.catalog.voicesFor(lv.lang).filter { it.id in installed }
                        if (usable.size > 1) usable.forEach { v ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                RadioButton(current?.id == v.id, onClick = { scope.launch { c.settings.update { it.copy(ttsVoices = it.ttsVoices + (lv.lang to v.id)) } } })
                                Text(v.name, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                        if (current != null) SpeakerPicker(current, lv.lang, voices.speakerFor(current, lv.lang)) { sid ->
                            scope.launch {
                                c.settings.update { it.copy(ttsSpeakers = it.ttsSpeakers + ("${current.id}:${lv.lang}" to sid)) }
                                c.speaker.preview(current.id, lv.lang, TtsSamples.of(lv.lang), sid).onFailure { status = it.message }
                            }
                        }
                        val r = lv.recommended
                        if (r != null && r.spec.id !in installed) {
                            Text(stringResource(R.string.tts_recommended, r.spec.name, formatBytes(r.spec.sizeBytes)),
                                style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
                            r.reasons.forEach { Text("• " + voiceReason(r, it), style = MaterialTheme.typography.bodySmall) }
                            DownloadControls(r.spec, installed, progress[r.spec.id], onDownload = { scope.launch { voices.download(r.spec) } },
                                onCancel = { voices.cancel(r.spec) }, onDelete = {})
                        } else if (r == null && current == null) {
                            Text(stringResource(R.string.tts_none_fits), style = MaterialTheme.typography.bodySmall)
                        }
                        if (current == null) Text(
                            stringResource(if (systemLangs[lv.lang] == true) R.string.tts_system_has else R.string.tts_system_missing),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }

            // ---- 全部离线模型
            TextButton(onClick = { showAll = !showAll }) { Text(stringResource(R.string.tts_all_voices, voices.catalog.voices.size)) }
            if (showAll) {
                val ranked = voices.catalog.voices.sortedWith(compareByDescending<TtsVoiceSpec> { it.id in installed }.thenBy { it.sizeBytes })
                ranked.forEach { v ->
                    val lang = langs.firstOrNull { it in v.langs } ?: v.langs.first()
                    val o = voices.recommender.option(profile, v, lang, langs)
                    Card(Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        colors = if (v.id in installed) CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer) else CardDefaults.cardColors()) {
                        Column(Modifier.padding(12.dp)) {
                            Text(v.name, style = MaterialTheme.typography.titleSmall)
                            Text(
                                stringResource(R.string.tts_voice_line, formatBytes(v.sizeBytes + voices.catalog.assetsOf(v).sumOf { it.sizeBytes }),
                                    v.langs.take(8).joinToString { langName(it) } + if (v.langs.size > 8) " +${v.langs.size - 8}" else "", o.rtf),
                                style = MaterialTheme.typography.bodySmall,
                            )
                            Text(v.license, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            o.reasons.filter { it != VoiceOption.Reason.SHARED }.forEach { Text("• " + voiceReason(o, it), style = MaterialTheme.typography.bodySmall) }
                            DownloadControls(v, installed, progress[v.id], onDownload = { scope.launch { voices.download(v) } },
                                onCancel = { voices.cancel(v) }, onDelete = { voices.delete(v) },
                                onPreview = { scope.launch { c.speaker.preview(v.id, lang, TtsSamples.of(lang)).onFailure { status = it.message } } })
                        }
                    }
                }
                Text(stringResource(R.string.tts_disk_usage, formatBytes(remember(installed) { voices.diskUsage() })), style = MaterialTheme.typography.bodySmall)
            }

            // ---- 系统 TTS
            SectionTitle(stringResource(R.string.tts_system))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                langs.forEach { l ->
                    AssistChip(onClick = { test(TtsEngine.SYSTEM, l) }, label = { Text(langName(l) + if (systemLangs[l] == true) " ✓" else " ✗") })
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    try { ctx.startActivity(Intent("com.android.settings.TTS_SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: ActivityNotFoundException) {}
                }) { Text(stringResource(R.string.tts_system_settings)) }
                OutlinedButton(onClick = {
                    try { ctx.startActivity(Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: ActivityNotFoundException) {}
                }) { Text(stringResource(R.string.tts_system_install)) }
            }

            // ---- 在线 TTS API
            SectionTitle(stringResource(R.string.tts_api))
            Text(stringResource(R.string.tts_api_desc), style = MaterialTheme.typography.bodySmall)
            val api = s.ttsApi
            if (api != null) {
                Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        val (title, line) = ttsApiSummary(api)
                        Column(Modifier.weight(1f)) {
                            Text(title, style = MaterialTheme.typography.titleSmall)
                            Text(line, style = MaterialTheme.typography.bodySmall)
                        }
                        IconButton(onClick = { test(TtsEngine.API, langs.first()) }) { Icon(Icons.AutoMirrored.Filled.VolumeUp, stringResource(R.string.tts_preview)) }
                        TextButton(onClick = { editApi = true }) { Text(stringResource(R.string.tts_api_edit)) }
                    }
                }
            } else {
                OutlinedButton(onClick = { editApi = true }) { Text(stringResource(R.string.tts_api_add)) }
            }
            var cacheSize by remember { mutableStateOf(c.speaker.api.sizeBytes()) }
            if (cacheSize > 0) TextButton(onClick = { c.speaker.api.clear(); cacheSize = 0 }) {
                Text(stringResource(R.string.tts_api_clear_cache, formatBytes(cacheSize)))
            }
            Box(Modifier.padding(bottom = 24.dp))
        }
    }
    if (editApi) TtsApiDialog(s.ttsApi, langs.first(), onDismiss = { editApi = false })
}

@Composable
private fun DownloadControls(
    v: TtsVoiceSpec, installed: Set<String>, pr: Pair<Long, Long>?,
    onDownload: () -> Unit, onCancel: () -> Unit, onDelete: () -> Unit, onPreview: (() -> Unit)? = null,
) {
    if (pr != null) {
        LinearProgressIndicator(progress = { if (pr.second > 0) pr.first.toFloat() / pr.second else 0f }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
        TextButton(onClick = onCancel) { Text(stringResource(android.R.string.cancel)) }
        return
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (v.id !in installed) Button(onClick = onDownload) { Text(stringResource(R.string.download)) }
        else {
            onPreview?.let { TextButton(onClick = it) { Text(stringResource(R.string.tts_preview)) } }
            TextButton(onClick = onDelete) { Text(stringResource(R.string.delete)) }
        }
    }
}

/** 多说话人模型：按名字（已知的）或编号选择说话人。 */
@Composable
private fun SpeakerPicker(v: TtsVoiceSpec, lang: String, current: Int, onPick: (Int) -> Unit) {
    if (v.numSpeakers <= 1) return
    val named = v.speakersFor(lang)
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }) {
            Text(stringResource(R.string.tts_speaker, named.firstOrNull { it.sid == current }?.name ?: "#$current"))
        }
        DropdownMenu(open, onDismissRequest = { open = false }) {
            val ids = (named.map { it.sid } + (0 until minOf(v.numSpeakers, 120))).distinct()
            ids.forEach { sid ->
                DropdownMenuItem(text = { Text(named.firstOrNull { it.sid == sid }?.name ?: "#$sid") }, onClick = { open = false; onPick(sid) })
            }
        }
    }
}
