package dev.aidict.app.ui.translate

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dev.aidict.ai.ChatMessage
import dev.aidict.ai.GenerateEvent
import dev.aidict.ai.GenerateRequest
import dev.aidict.ai.Prompts
import dev.aidict.ai.Role
import dev.aidict.app.AppContainer
import dev.aidict.app.R
import dev.aidict.app.data.SecretStore
import dev.aidict.app.ui.Route
import dev.aidict.app.ui.appViewModel
import dev.aidict.app.ui.common.LanguagePickerDialog
import dev.aidict.app.ui.common.langName
import dev.aidict.dict.ScriptDetector
import dev.aidict.model.Languages
import dev.aidict.online.BaiduTranslator
import dev.aidict.online.DeepLTranslator
import dev.aidict.online.MyMemoryTranslator
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class TranslateUi(val running: Boolean = false, val output: String = "", val error: String? = null, val engine: String = "")

class TranslateViewModel(private val c: AppContainer) : ViewModel() {
    val ui = MutableStateFlow(TranslateUi())
    val settings = c.settings.flow
    private var job: Job? = null

    fun engines(): List<String> = buildList {
        add("mymemory")
        if (c.secrets.has(SecretStore.DEEPL)) add("deepl")
        if (c.secrets.has(SecretStore.BAIDU_APPID)) add("baidu")
        if (c.settings.current.aiEngine != "none") add("ai")
    }

    fun detect(text: String): String {
        val s = c.settings.current
        return c.lookup.engine.detectSourceLangs(text.split(Regex("\\s+")).firstOrNull { it.length > 1 } ?: text, s.learningLangs + s.nativeLang).firstOrNull()
            ?: Languages.candidatesForScript(ScriptDetector.detect(text)).firstOrNull()?.code ?: "en"
    }

    fun translate(text: String, from: String?, to: String, engine: String) {
        job?.cancel()
        if (text.isBlank()) return
        val src = from ?: detect(text)
        job = viewModelScope.launch {
            ui.value = TranslateUi(running = true, engine = engine)
            try {
                if (engine == "ai") {
                    val e = c.ai.engine() ?: error("AI not configured")
                    val sb = StringBuilder()
                    e.generate(
                        GenerateRequest(listOf(ChatMessage(Role.SYSTEM, Prompts.translateSystem(src, to)), ChatMessage(Role.USER, text)), maxTokens = 2000, temperature = 0.2),
                    ).collect { ev ->
                        when (ev) {
                            is GenerateEvent.Token -> { sb.append(ev.text); ui.update { it.copy(output = sb.toString()) } }
                            is GenerateEvent.Failure -> ui.update { it.copy(error = ev.message) }
                            is GenerateEvent.Done -> Unit
                        }
                    }
                } else {
                    val t = when (engine) {
                        "deepl" -> DeepLTranslator(c.secrets.get(SecretStore.DEEPL)!!)
                        "baidu" -> BaiduTranslator(c.secrets.get(SecretStore.BAIDU_APPID)!!, c.secrets.get(SecretStore.BAIDU_SECRET).orEmpty())
                        else -> MyMemoryTranslator()
                    }
                    ui.update { it.copy(output = t.translate(text, src, to)) }
                }
            } catch (e: Exception) {
                ui.update { it.copy(error = e.message ?: e.toString()) }
            } finally {
                ui.update { it.copy(running = false) }
            }
        }
    }
}

/** 中日泰不按空格分词，逐词对照只对用空格分词的语言开放。 */
private fun words(text: String): List<String> =
    Regex("[\\p{L}\\p{M}'’-]+").findAll(text).map { it.value.trim('\'', '’', '-') }.filter { it.length > 1 }.distinct().take(40).toList()

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TranslateScreen(modifier: Modifier, open: (Route) -> Unit) {
    val vm = appViewModel { TranslateViewModel(it) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val s by vm.settings.collectAsStateWithLifecycle()
    var input by rememberSaveable { mutableStateOf("") }
    var from by rememberSaveable { mutableStateOf<String?>(null) }
    var to by rememberSaveable { mutableStateOf(s.targetLang) }
    var engine by rememberSaveable { mutableStateOf(s.translator) }
    var pick by remember { mutableStateOf<String?>(null) }
    var engineMenu by remember { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current

    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AssistChip(onClick = { pick = "from" }, label = { Text(from?.let { langName(it) } ?: stringResource(R.string.lang_auto)) })
            IconButton(onClick = { val f = from; if (f != null) { from = to; to = f } }) { Icon(Icons.Default.SwapHoriz, stringResource(R.string.swap)) }
            AssistChip(onClick = { pick = "to" }, label = { Text(langName(to)) })
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { engineMenu = true }) { Text(engineLabel(engine)) }
                DropdownMenu(engineMenu, onDismissRequest = { engineMenu = false }) {
                    vm.engines().forEach { e -> DropdownMenuItem(text = { Text(engineLabel(e)) }, onClick = { engine = e; engineMenu = false }) }
                }
            }
        }
        OutlinedTextField(
            value = input, onValueChange = { input = it }, modifier = Modifier.fillMaxWidth().heightIn(min = 140.dp),
            placeholder = { Text(stringResource(R.string.translate_hint)) },
        )
        Button(onClick = { vm.translate(input, from, to, engine) }, modifier = Modifier.padding(vertical = 8.dp), enabled = input.isNotBlank() && !ui.running) {
            Text(stringResource(R.string.translate))
        }
        if (ui.running) LinearProgressIndicator(Modifier.fillMaxWidth())
        ui.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (ui.output.isNotBlank()) Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp)) {
                SelectionContainer { Text(ui.output, style = MaterialTheme.typography.bodyLarge) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(engineLabel(ui.engine) + if (ui.engine == "ai") " · " + stringResource(R.string.mark_ai) else "", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline, modifier = Modifier.weight(1f))
                    IconButton(onClick = { clipboard.setText(AnnotatedString(ui.output)) }) { Icon(Icons.Default.ContentCopy, stringResource(R.string.copy)) }
                }
            }
        }
        val ws = words(input)
        if (ui.output.isNotBlank() && ws.isNotEmpty()) {
            Text(stringResource(R.string.word_by_word), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 12.dp))
            Text(stringResource(R.string.word_by_word_hint), style = MaterialTheme.typography.bodySmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ws.forEach { w -> SuggestionChip(onClick = { open(Route.Entry(w, from, to, input.take(300))) }, label = { Text(w) }) }
            }
        }
    }
    when (pick) {
        "from" -> LanguagePickerDialog(stringResource(R.string.source_lang), from, allowAuto = true, onDismiss = { pick = null }) { from = it; pick = null }
        "to" -> LanguagePickerDialog(stringResource(R.string.target_lang), to, onDismiss = { pick = null }) { if (it != null) to = it; pick = null }
    }
}

@Composable
private fun engineLabel(e: String) = when (e) {
    "deepl" -> "DeepL"
    "baidu" -> stringResource(R.string.engine_baidu)
    "ai" -> stringResource(R.string.engine_ai)
    else -> "MyMemory"
}
