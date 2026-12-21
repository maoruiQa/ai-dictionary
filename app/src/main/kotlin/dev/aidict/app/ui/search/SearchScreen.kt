package dev.aidict.app.ui.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dev.aidict.app.AppContainer
import dev.aidict.app.R
import dev.aidict.app.ui.Route
import dev.aidict.app.ui.appViewModel
import dev.aidict.app.ui.common.LanguagePickerDialog
import dev.aidict.app.ui.common.Tag
import dev.aidict.app.ui.common.langName
import dev.aidict.model.Suggestion
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SearchViewModel(private val c: AppContainer) : ViewModel() {
    val suggestions = MutableStateFlow<List<Suggestion>>(emptyList())
    val history = c.user.history.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val installed = c.packs.installed
    val settings = c.settings.flow
    private var job: Job? = null

    fun onInput(text: String) {
        job?.cancel()
        if (text.isBlank()) { suggestions.value = emptyList(); return }
        job = viewModelScope.launch {
            delay(120) // 输入防抖
            suggestions.value = c.lookup.suggest(text)
        }
    }

    fun setSource(lang: String?) = viewModelScope.launch { c.user.kvPut("search_src", lang ?: "") }
    fun setTarget(lang: String) = viewModelScope.launch { c.settings.update { it.copy(targetLang = lang) } }
    fun deleteHistory(e: dev.aidict.data.HistoryEntity) = viewModelScope.launch { c.user.deleteHistory(e) }
}

@Composable
fun SearchScreen(modifier: Modifier, open: (Route) -> Unit) {
    val vm = appViewModel { SearchViewModel(it) }
    var text by rememberSaveable { mutableStateOf("") }
    var src by rememberSaveable { mutableStateOf<String?>(null) }
    var pick by remember { mutableStateOf<String?>(null) }
    val sugg by vm.suggestions.collectAsStateWithLifecycle()
    val history by vm.history.collectAsStateWithLifecycle()
    val installed by vm.installed.collectAsStateWithLifecycle()
    val s by vm.settings.collectAsStateWithLifecycle()
    LaunchedEffect(text) { vm.onInput(text) }

    fun go(t: String, lang: String? = src) {
        if (t.isNotBlank()) open(Route.Entry(t.trim(), lang, s.targetLang))
    }

    Column(modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        OutlinedTextField(
            value = text, onValueChange = { text = it },
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            placeholder = { Text(stringResource(R.string.search_hint)) },
            leadingIcon = { Icon(Icons.Default.Search, null) },
            trailingIcon = { if (text.isNotEmpty()) IconButton(onClick = { text = "" }) { Icon(Icons.Default.Close, stringResource(R.string.clear)) } },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { go(text) }),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            AssistChip(onClick = { pick = "src" }, label = { Text(src?.let { langName(it) } ?: stringResource(R.string.lang_auto)) })
            Icon(Icons.Default.SwapHoriz, null, Modifier.padding(horizontal = 4.dp))
            AssistChip(onClick = { pick = "target" }, label = { Text(langName(s.targetLang)) })
        }
        if (installed.none { it.kind == "dict" }) {
            Card(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                Column(Modifier.padding(16.dp)) {
                    Text(stringResource(R.string.no_packs_title), style = MaterialTheme.typography.titleSmall)
                    Text(stringResource(R.string.no_packs_body), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { open(Route.Packs) }) { Text(stringResource(R.string.go_download)) }
                }
            }
        }
        LazyColumn(Modifier.fillMaxSize()) {
            if (text.isBlank()) {
                items(history, key = { it.id }) { h ->
                    ListItem(
                        headlineContent = { Text(h.text) },
                        supportingContent = { Text(langName(h.lang)) },
                        leadingContent = { Icon(Icons.Default.History, null) },
                        trailingContent = { IconButton(onClick = { vm.deleteHistory(h) }) { Icon(Icons.Default.Close, stringResource(R.string.delete)) } },
                        modifier = Modifier.clickable { go(h.text, h.lang) },
                    )
                }
            } else {
                item {
                    ListItem(
                        headlineContent = { Text(stringResource(R.string.lookup_exact, text.trim())) },
                        leadingContent = { Icon(Icons.Default.Search, null) },
                        modifier = Modifier.clickable { go(text) },
                    )
                }
                items(sugg, key = { it.packId + it.text + it.lang }) { sg ->
                    ListItem(
                        headlineContent = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(sg.text)
                                Spacer(Modifier.width(6.dp))
                                Tag(sg.lang)
                            }
                        },
                        supportingContent = sg.preview?.let { p -> { Text(p, maxLines = 1, overflow = TextOverflow.Ellipsis) } },
                        modifier = Modifier.clickable { go(sg.text, sg.lang) },
                    )
                }
            }
        }
    }
    when (pick) {
        "src" -> LanguagePickerDialog(stringResource(R.string.source_lang), src, allowAuto = true, onDismiss = { pick = null }) { src = it; pick = null }
        "target" -> LanguagePickerDialog(stringResource(R.string.target_lang), s.targetLang, onDismiss = { pick = null }) { it?.let(vm::setTarget); pick = null }
    }
}
