package dev.aidict.app.ui.entry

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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.aidict.ai.ExplainState
import dev.aidict.ai.Verification
import dev.aidict.app.R
import dev.aidict.dict.inflection.InflectionView
import dev.aidict.app.ui.Route
import dev.aidict.app.ui.appViewModel
import dev.aidict.app.ui.common.EmptyHint
import dev.aidict.app.ui.common.LanguagePickerDialog
import dev.aidict.app.ui.common.SectionTitle
import dev.aidict.app.ui.common.Tag
import dev.aidict.app.ui.common.VerificationMark
import dev.aidict.app.ui.common.langName
import dev.aidict.app.ui.theme.Marks
import dev.aidict.model.DictionaryHit
import dev.aidict.model.Entry
import dev.aidict.model.MatchKind
import dev.aidict.model.TranslationCandidate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EntryScreen(text: String, src: String?, target: String?, context: String?, onBack: () -> Unit, open: (Route) -> Unit) {
    val vm = appViewModel(key = "entry:$text:$src:$target") { EntryViewModel(it, text, src, target, context) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val saved by vm.saved.collectAsStateWithLifecycle()
    var pickTarget by remember { mutableStateOf(false) }
    var chainOf by remember { mutableStateOf<TranslationCandidate?>(null) }
    var inflectionSheet by remember { mutableStateOf<Pair<Entry, InflectionView>?>(null) }
    val defaultBook = stringResource(R.string.default_wordbook)
    val lookup: (String, String?) -> Unit = { t, l -> open(Route.Entry(t, l, ui.targetLang)) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(text) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) } },
                actions = {
                    TextButton(onClick = { pickTarget = true }) { Text("→ " + langName(ui.targetLang)) }
                    IconButton(onClick = { vm.toggleSave(defaultBook) }, enabled = ui.result?.hits?.isNotEmpty() == true) {
                        Icon(if (saved) Icons.Default.Star else Icons.Default.StarBorder, stringResource(R.string.add_to_wordbook))
                    }
                },
            )
        },
    ) { pad ->
        val r = ui.result
        if (ui.loading && r == null) {
            Column(Modifier.padding(pad).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) { CircularProgressIndicator(Modifier.padding(32.dp)) }
            return@Scaffold
        }
        val inflections = remember(r) { r?.let { inflectionsFor(it.hits) }.orEmpty() }
        LazyColumn(Modifier.padding(pad).fillMaxSize().padding(horizontal = 16.dp)) {
            if (r == null || r.hits.isEmpty()) {
                item { EmptyHint(stringResource(R.string.no_offline_result)) }
            }
            if (r != null) {
                val byLang = EntryViewModel.hitsByLang(r)
                byLang.forEach { (lang, hits) ->
                    item(key = "head-$lang") { LangHeader(lang, hits, vm) }
                    val cands = r.candidates.filter { c -> c.lang == ui.targetLang && c.chains.any { it.firstOrNull()?.fromLang == lang } }
                    if (cands.isNotEmpty() && lang != ui.targetLang) item(key = "cand-$lang") {
                        Candidates(cands) { chainOf = it }
                    }
                    items(hits, key = { "${it.packId}:${it.entryId}:${it.match}" }) { h ->
                        val inf = inflections[h.packId to h.entryId]
                        HitCard(h, lookup, inflection = inf?.second, onOpenInflection = { inflectionSheet = inf })
                    }
                }
                // 没有该语言源词条，但有反查/中转得到的候选
                val orphan = r.candidates.filter { c -> c.lang == ui.targetLang && c.chains.none { it.firstOrNull()?.fromLang in byLang.keys } }
                if (orphan.isNotEmpty()) item { Candidates(orphan) { chainOf = it } }
            }
            item(key = "ai") { AiCard(ui, vm, onSetup = { open(Route.Ai) }) }
            if (ui.examples.isNotEmpty() || r?.hits?.isNotEmpty() == true) item(key = "ex") {
                SectionTitle(stringResource(R.string.examples))
                ui.examples.forEach { ex ->
                    Column(Modifier.padding(vertical = 4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            SelectionContainer(Modifier.weight(1f)) { Text(ex.text) }
                            IconButton(onClick = { vm.speakText(ex.text, ex.lang) }) { Icon(Icons.AutoMirrored.Filled.VolumeUp, stringResource(R.string.speak), Modifier.size(18.dp)) }
                        }
                        ex.translations.forEach { (l, t) -> Text("$t  ·  ${langName(l)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                }
                ui.onlineExamples.forEach { s ->
                    Column(Modifier.padding(vertical = 4.dp)) {
                        SelectionContainer { Text(s.text) }
                        s.translations.forEach { t -> Text(t.text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                }
                if (ui.onlineExamples.isEmpty()) TextButton(onClick = vm::loadOnlineExamples) { Text(stringResource(R.string.more_examples_online)) }
                Text(stringResource(R.string.examples_source), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
            }
            item(key = "online") {
                SectionTitle(stringResource(R.string.online_sources)) {
                    if (!ui.onlineLoading && ui.online.isEmpty() && ui.wiki == null) TextButton(onClick = vm::loadOnline) { Text(stringResource(R.string.load)) }
                }
                if (ui.onlineLoading) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            items(ui.online.size) { i -> HitCard(DictionaryHit(ui.online[i], ui.online[i].source.id, MatchKind.EXACT), lookup, online = true) }
            ui.wiki?.let { w ->
                item(key = "wiki") {
                    Card(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                        Column(Modifier.padding(12.dp)) {
                            Text(w.title, style = MaterialTheme.typography.titleSmall)
                            SelectionContainer { Text(w.extract, style = MaterialTheme.typography.bodySmall) }
                            Text("Wikipedia · CC BY-SA 4.0", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                        }
                    }
                }
            }
            item { Spacer(Modifier.size(48.dp)) }
        }
    }
    if (pickTarget) LanguagePickerDialog(stringResource(R.string.target_lang), ui.targetLang, onDismiss = { pickTarget = false }) {
        pickTarget = false; it?.let(vm::setTarget)
    }
    chainOf?.let { c -> ChainDialog(c) { chainOf = null } }
    inflectionSheet?.let { (e, v) ->
        InflectionSheet(e.headword, v, onDismiss = { inflectionSheet = null }, speak = { vm.speakText(it, e.lang) })
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LangHeader(lang: String, hits: List<DictionaryHit>, vm: EntryViewModel) {
    val first = hits.first().entry
    val prons = hits.flatMap { it.entry.pronunciations }.filter { it.ipa != null }.distinctBy { it.ipa }.take(4)
    Column(Modifier.padding(top = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(first.headword, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.width(8.dp))
            Tag(langName(lang))
            IconButton(onClick = { vm.speak(hits.map { it.entry }.firstOrNull { e -> e.pronunciations.any { it.audioUrl != null } } ?: first) }) {
                Icon(Icons.AutoMirrored.Filled.VolumeUp, stringResource(R.string.speak))
            }
        }
        if (prons.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            prons.forEach { p -> Text((p.region?.let { "$it " } ?: "") + p.ipa, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        hits.firstOrNull { it.match == MatchKind.LEMMA }?.let { h ->
            Text(
                stringResource(R.string.inflected_from, h.inflectedFrom ?: "", h.entry.headword, h.inflectionTags.joinToString(" ")),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Candidates(cands: List<TranslationCandidate>, onChain: (TranslationCandidate) -> Unit) {
    SectionTitle(stringResource(R.string.translations_from_dicts))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        cands.take(16).forEach { c ->
            AssistChip(
                onClick = { onChain(c) },
                label = { Text(c.term) },
                leadingIcon = { VerificationMark(Verification.VERIFIED) },
                trailingIcon = { if (!c.isDirect) Text(stringResource(R.string.via_pivot), style = MaterialTheme.typography.labelSmall) },
            )
        }
    }
}

@Composable
private fun ChainDialog(c: TranslationCandidate, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(c.term) },
        text = {
            Column {
                Text(stringResource(R.string.chain_explain), style = MaterialTheme.typography.bodySmall)
                c.chains.take(6).forEach { chain ->
                    HorizontalDivider(Modifier.padding(vertical = 6.dp))
                    chain.forEach { st ->
                        Text("${st.from} (${st.fromLang}) → ${st.to} (${st.toLang})")
                        Text("  ${st.via.name} · ${st.via.license}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                    }
                }
                c.senseHint?.let { Text(stringResource(R.string.sense_hint, it), style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.ok)) } },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HitCard(
    h: DictionaryHit,
    lookup: (String, String?) -> Unit,
    online: Boolean = false,
    inflection: InflectionView? = null,
    onOpenInflection: () -> Unit = {},
) {
    val e = h.entry
    var showEty by rememberSaveable(h.packId + h.entryId + "e") { mutableStateOf(false) }
    Card(Modifier.fillMaxWidth().padding(vertical = 6.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(e.headword, fontWeight = FontWeight.SemiBold)
                e.pos?.let { Tag(it) }
                e.gender?.let { Tag(it, MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.onTertiaryContainer) }
                Spacer(Modifier.weight(1f))
                if (online) Tag(stringResource(R.string.online))
                Text("→ " + langName(e.glossLang), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
            }
            // "aux:sein" 这类是变位表用的内部标签，不显示
            e.tags.filter { ':' !in it }.takeIf { it.isNotEmpty() }?.let { tags ->
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) { tags.take(8).forEach { Tag(it, MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer) } }
            }
            e.senses.take(30).forEachIndexed { i, s ->
                Row(Modifier.padding(top = 6.dp)) {
                    Text("${i + 1}.", modifier = Modifier.width(24.dp), color = MaterialTheme.colorScheme.primary)
                    Column(Modifier.weight(1f)) {
                        if (s.tags.isNotEmpty()) Text(s.tags.joinToString(" · "), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
                        if (s.formOf.isNotEmpty()) {
                            Text(
                                s.glosses.joinToString("; ") + "  → " + s.formOf.joinToString(),
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.clickable { lookup(s.formOf.first(), e.lang) },
                            )
                        } else SelectionContainer { Text(s.glosses.joinToString("; ")) }
                        s.examples.take(2).forEach { ex ->
                            SelectionContainer { Text(ex.text, fontStyle = FontStyle.Italic, style = MaterialTheme.typography.bodySmall) }
                            ex.translation?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        }
                    }
                }
            }
            val links = listOf(R.string.synonyms to e.synonyms, R.string.antonyms to e.antonyms, R.string.derived to e.derived, R.string.related to e.related)
            links.filter { it.second.isNotEmpty() }.forEach { (label, words) ->
                Text(stringResource(label), style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 8.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    words.take(24).forEach { w -> SuggestionChip(onClick = { lookup(w, e.lang) }, label = { Text(w) }) }
                }
            }
            inflection?.let { InflectionSummary(it, onOpenInflection) }
            e.etymology?.let { ety ->
                TextButton(onClick = { showEty = !showEty }) { Text(stringResource(R.string.etymology)) }
                if (showEty) SelectionContainer { Text(ety, style = MaterialTheme.typography.bodySmall) }
            }
            Text("${e.source.name} · ${e.source.license}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline, modifier = Modifier.padding(top = 6.dp))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AiCard(ui: EntryUi, vm: EntryViewModel, onSetup: () -> Unit) {
    Card(Modifier.fillMaxWidth().padding(vertical = 8.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f))) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.AutoAwesome, null, tint = Marks.ai)
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.ai_explain), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                ui.aiEngineName?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline) }
            }
            when (val st = ui.ai) {
                null -> {
                    if (ui.aiEngineName == null) {
                        Text(stringResource(R.string.ai_not_configured), style = MaterialTheme.typography.bodySmall)
                        OutlinedButton(onClick = onSetup) { Text(stringResource(R.string.ai_setup)) }
                    } else Button(onClick = vm::explain, enabled = ui.result?.hits?.isNotEmpty() == true) { Text(stringResource(R.string.ai_explain_button)) }
                }
                is ExplainState.Streaming -> {
                    LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 4.dp))
                    Text(st.partialText.takeLast(600), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                    TextButton(onClick = vm::stopAi) { Icon(Icons.Default.Stop, null); Text(stringResource(R.string.stop)) }
                }
                is ExplainState.Failed -> {
                    Text(stringResource(R.string.ai_failed, st.kind?.name ?: "", st.message), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    if (st.rawText.isNotBlank()) Text(st.rawText.take(800), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                    TextButton(onClick = vm::explain) { Text(stringResource(R.string.retry)) }
                }
                ExplainState.Refused -> Text(stringResource(R.string.ai_refused), style = MaterialTheme.typography.bodySmall)
                is ExplainState.Ready -> {
                    val x = st.explanation
                    if (x.hasUnverified) Text(stringResource(R.string.ai_has_unverified), color = Marks.warning, style = MaterialTheme.typography.labelMedium)
                    if (x.summary.isNotBlank()) SelectionContainer { Text(x.summary, fontWeight = FontWeight.Medium) }
                    x.senses.forEach { s ->
                        Column(Modifier.padding(top = 6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                VerificationMark(s.idStatus)
                                Spacer(Modifier.width(4.dp))
                                Text(s.ids.joinToString(","), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                                Spacer(Modifier.width(6.dp))
                                SelectionContainer { Text(s.meaning) }
                            }
                            // 目标语言和释义语言相同时（德→英、英英释义），译词常与释义重复：重复且已验证的不再列出
                            val shown = s.translations.filterNot { t ->
                                t.status != Verification.UNVERIFIED && t.value.trim().equals(s.meaning.trim(), ignoreCase = true)
                            }
                            if (shown.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                shown.forEach { t ->
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        VerificationMark(t.status)
                                        Text(t.value, color = if (t.status == Verification.UNVERIFIED) Marks.warning else MaterialTheme.colorScheme.onSurface)
                                    }
                                }
                            }
                            if (s.usage.isNotBlank()) Text(s.usage, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    x.notes.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp)) }
                    if (x.examples.isNotEmpty()) Text(stringResource(R.string.ai_examples), style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 8.dp))
                    x.examples.forEach { ex ->
                        Row(Modifier.padding(top = 2.dp)) {
                            VerificationMark(ex.status, Modifier.padding(top = 2.dp))
                            Spacer(Modifier.width(4.dp))
                            Column {
                                SelectionContainer { Text(ex.value.text, fontStyle = FontStyle.Italic) }
                                if (ex.value.translation.isNotBlank()) Text(ex.value.translation, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                    x.confusables.forEach { cf -> Text("≠ ${cf.word}: ${cf.difference}", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp)) }
                    if (x.mnemonic.isNotBlank()) Text("💡 " + x.mnemonic, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
                    Text(stringResource(R.string.ai_legend), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline, modifier = Modifier.padding(top = 8.dp))
                    TextButton(onClick = vm::explain) { Text(stringResource(R.string.regenerate)) }
                }
            }
        }
    }
}
