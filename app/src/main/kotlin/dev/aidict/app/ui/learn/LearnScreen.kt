package dev.aidict.app.ui.learn

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dev.aidict.app.AppContainer
import dev.aidict.app.R
import dev.aidict.app.ui.Route
import dev.aidict.app.ui.appViewModel
import dev.aidict.app.ui.common.EmptyHint
import dev.aidict.app.ui.common.langName
import dev.aidict.data.WordEntity
import dev.aidict.data.WordbookEntity
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.TimeZone

class LearnViewModel(private val c: AppContainer) : ViewModel() {
    val books = c.user.wordbooks.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val due = c.user.dueCount().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)
    private val day = 86_400_000L
    val perDay = c.user.reviewsPerDay(System.currentTimeMillis() - 14 * day, TimeZone.getDefault().rawOffset.toLong())
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun create(name: String) = viewModelScope.launch { c.user.createWordbook(name) }
    fun delete(b: WordbookEntity) = viewModelScope.launch { c.user.deleteWordbook(b) }
    fun setDefault(b: WordbookEntity) = viewModelScope.launch { c.settings.update { it.copy(defaultWordbook = b.id) } }
    val settings = c.settings.flow
}

@Composable
fun LearnScreen(modifier: Modifier, open: (Route) -> Unit) {
    val vm = appViewModel { LearnViewModel(it) }
    val books by vm.books.collectAsStateWithLifecycle()
    val due by vm.due.collectAsStateWithLifecycle()
    val perDay by vm.perDay.collectAsStateWithLifecycle()
    val s by vm.settings.collectAsStateWithLifecycle()
    var creating by remember { mutableStateOf(false) }

    LazyColumn(modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        item {
            Card(Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
                Column(Modifier.padding(16.dp)) {
                    Text(stringResource(R.string.due_today), style = MaterialTheme.typography.titleMedium)
                    Text("$due", style = MaterialTheme.typography.displaySmall)
                    Button(onClick = { open(Route.Review(null)) }, enabled = due > 0) { Text(stringResource(R.string.start_review)) }
                }
            }
        }
        item {
            Text(stringResource(R.string.last_14_days), style = MaterialTheme.typography.titleSmall)
            val max = (perDay.maxOfOrNull { it.n } ?: 1).coerceAtLeast(1)
            val today = (System.currentTimeMillis() + TimeZone.getDefault().rawOffset) / 86_400_000L
            Row(Modifier.fillMaxWidth().height(64.dp).padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.Bottom) {
                for (d in today - 13..today) {
                    val n = perDay.firstOrNull { it.day == d }?.n ?: 0
                    Box(
                        Modifier.weight(1f).height((52 * n / max).coerceAtLeast(2).dp)
                            .background(if (n > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(2.dp)),
                    )
                }
            }
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.wordbooks), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                IconButton(onClick = { creating = true }) { Icon(Icons.Default.Add, stringResource(R.string.new_wordbook)) }
            }
        }
        if (books.isEmpty()) item { EmptyHint(stringResource(R.string.no_wordbooks)) }
        items(books, key = { it.id }) { b ->
            ListItem(
                headlineContent = { Text(b.name) },
                supportingContent = { if (b.id == s.defaultWordbook) Text(stringResource(R.string.default_label)) },
                leadingContent = { Icon(Icons.Default.Bookmarks, null) },
                trailingContent = {
                    Row {
                        TextButton(onClick = { vm.setDefault(b) }) { Text(stringResource(R.string.set_default)) }
                        IconButton(onClick = { open(Route.Review(b.id)) }) { Icon(Icons.Default.Star, stringResource(R.string.start_review)) }
                    }
                },
                modifier = Modifier.clickable { open(Route.Wordbook(b.id, b.name)) },
            )
        }
    }
    if (creating) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { creating = false },
            title = { Text(stringResource(R.string.new_wordbook)) },
            text = { OutlinedTextField(name, { name = it }, singleLine = true) },
            confirmButton = { TextButton(onClick = { if (name.isNotBlank()) vm.create(name.trim()); creating = false }) { Text(stringResource(android.R.string.ok)) } },
            dismissButton = { TextButton(onClick = { creating = false }) { Text(stringResource(android.R.string.cancel)) } },
        )
    }
}

class WordbookViewModel(private val c: AppContainer, val id: String) : ViewModel() {
    val words = c.user.wordsIn(id).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    fun remove(w: WordEntity) = viewModelScope.launch { c.user.removeWord(w) }
    fun star(w: WordEntity) = viewModelScope.launch { c.user.updateWord(w.copy(stars = (w.stars + 1) % 6)) }

    /** 导出 CSV（可导入 Anki / 欧路等）：词, 语言, 释义, 词性, 音标, 星级, 笔记 */
    suspend fun csv(): String {
        fun q(s: String?) = "\"" + (s ?: "").replace("\"", "\"\"") + "\""
        return "headword,lang,gloss,pos,phonetic,stars,note\n" + words.first().joinToString("\n") { (w, _) ->
            listOf(q(w.headword), q(w.lang), q(w.gloss), q(w.pos), q(w.phonetic), w.stars.toString(), q(w.note)).joinToString(",")
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WordbookScreen(id: String, name: String, onBack: () -> Unit, open: (Route) -> Unit) {
    val vm = appViewModel(key = "wb:$id") { WordbookViewModel(it, id) }
    val words by vm.words.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    Scaffold(topBar = {
        TopAppBar(
            title = { Text("$name (${words.size})") },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) } },
            actions = {
                IconButton(onClick = {
                    scope.launch {
                        val send = Intent(Intent.ACTION_SEND).setType("text/csv").putExtra(Intent.EXTRA_TEXT, vm.csv()).putExtra(Intent.EXTRA_SUBJECT, "$name.csv")
                        ctx.startActivity(Intent.createChooser(send, ctx.getString(R.string.export_csv)))
                    }
                }) { Icon(Icons.Default.Share, stringResource(R.string.export_csv)) }
            },
        )
    }) { pad ->
        LazyColumn(Modifier.padding(pad).fillMaxSize()) {
            if (words.isEmpty()) item { EmptyHint(stringResource(R.string.wordbook_empty)) }
            items(words, key = { it.word.id }) { (w, card) ->
                ListItem(
                    headlineContent = { Text(w.headword) },
                    supportingContent = { Text(w.gloss, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                    overlineContent = { Text(langName(w.lang) + (w.phonetic?.let { "  $it" } ?: "") + (card?.let { c -> "  ·  " + c.state.lowercase() } ?: "")) },
                    leadingContent = {
                        IconButton(onClick = { vm.star(w) }) {
                            if (w.stars > 0) Text("★${w.stars}", color = MaterialTheme.colorScheme.primary) else Icon(Icons.Default.StarBorder, null)
                        }
                    },
                    trailingContent = { IconButton(onClick = { vm.remove(w) }) { Icon(Icons.Default.Delete, stringResource(R.string.delete)) } },
                    modifier = Modifier.clickable { open(Route.Entry(w.headword, w.lang, w.glossLang)) },
                )
            }
        }
    }
}

@Composable
internal fun Gap(h: Int = 8) = Spacer(Modifier.size(h.dp).width(h.dp))
