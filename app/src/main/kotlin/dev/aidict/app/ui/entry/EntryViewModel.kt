package dev.aidict.app.ui.entry

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.aidict.ai.AiExplainer
import dev.aidict.ai.ExplainState
import dev.aidict.ai.GroundedContext
import dev.aidict.app.AppContainer
import dev.aidict.dict.ExampleSentence
import dev.aidict.model.DictionaryHit
import dev.aidict.model.Entry
import dev.aidict.model.LookupResult
import dev.aidict.online.TatoebaOnline
import dev.aidict.online.WikipediaSummary
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class EntryUi(
    val loading: Boolean = true,
    val result: LookupResult? = null,
    val examples: List<ExampleSentence> = emptyList(),
    val online: List<Entry> = emptyList(),
    val onlineLoading: Boolean = false,
    val onlineExamples: List<TatoebaOnline.Sentence> = emptyList(),
    val wiki: WikipediaSummary.Summary? = null,
    val ai: ExplainState? = null,
    val aiEngineName: String? = null,
    val targetLang: String = "zh",
)

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class EntryViewModel(
    private val c: AppContainer,
    val text: String,
    private val src: String?,
    target: String?,
    private val context: String?,
) : ViewModel() {
    val ui = MutableStateFlow(EntryUi(targetLang = target ?: c.settings.current.targetLang))
    private var aiJob: Job? = null

    /** 主语言：第一个命中的语言，没有命中时取识别出的第一个。 */
    private val mainLang = MutableStateFlow<String?>(null)
    val saved: StateFlow<Boolean> = mainLang.flatMapLatest { l ->
        if (l == null) flowOf(false) else c.user.savedAs(l, headword()).map { it.isNotEmpty() }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    init { load() }

    fun setTarget(lang: String) {
        ui.update { it.copy(targetLang = lang, ai = null) }
        load()
    }

    private fun headword(): String = ui.value.result?.hits?.firstOrNull { it.match != dev.aidict.model.MatchKind.LEMMA }?.entry?.headword
        ?: ui.value.result?.hits?.firstOrNull()?.entry?.headword ?: text

    fun load() = viewModelScope.launch {
        ui.update { it.copy(loading = true) }
        val target = ui.value.targetLang
        val r = c.lookup.lookup(text, src, target, context)
        val lang = r.hits.firstOrNull()?.entry?.lang ?: r.sourceLangs.firstOrNull()
        mainLang.value = lang
        ui.update { it.copy(loading = false, result = r, aiEngineName = c.ai.engine()?.displayName) }
        if (lang != null) {
            c.user.recordLookup(headword(), lang, target)
            val transLangs = setOf(target, c.settings.current.nativeLang, "en")
            ui.update { it.copy(examples = c.lookup.examples(headword(), lang, transLangs)) }
            // 离线没有结果，或没有目标语言/英语释义时，自动查在线来源
            val glossLangs = r.hits.map { it.entry.glossLang }.toSet()
            if (r.hits.isEmpty() || ("en" !in glossLangs && target !in glossLangs)) loadOnline()
        }
        if (c.settings.current.autoAiExplain && r.hits.isNotEmpty()) explain()
    }

    fun loadOnline() = viewModelScope.launch {
        val lang = mainLang.value ?: return@launch
        ui.update { it.copy(onlineLoading = true) }
        val entries = c.lookup.online(headword(), lang, listOf("en"))
        val wiki = c.lookup.encyclopedia(headword(), lang)
        ui.update { it.copy(online = entries, wiki = wiki, onlineLoading = false) }
    }

    fun loadOnlineExamples() = viewModelScope.launch {
        val lang = mainLang.value ?: return@launch
        val ex = c.lookup.onlineExamples(headword(), lang, setOf(ui.value.targetLang, c.settings.current.nativeLang, "en"))
        ui.update { it.copy(onlineExamples = ex) }
    }

    fun explain() {
        val r = ui.value.result ?: return
        val engine = c.ai.engine() ?: return
        aiJob?.cancel()
        aiJob = viewModelScope.launch {
            val lang = mainLang.value ?: return@launch
            val forms = c.lookup.forms(headword(), lang)
            val ctx = GroundedContext.from(r, c.settings.current.nativeLang, forms)
            AiExplainer(engine).explain(ctx, c.settings.current.nativeLang).collect { st -> ui.update { it.copy(ai = st) } }
        }
    }

    fun stopAi() { aiJob?.cancel(); aiJob = null; ui.update { it.copy(ai = null) } }

    /** 加入默认生词本：释义优先取母语/目标语言的译词，其次取第一条释义。 */
    fun toggleSave(defaultBookName: String) = viewModelScope.launch {
        val r = ui.value.result ?: return@launch
        val lang = mainLang.value ?: return@launch
        val hw = headword()
        val existing = c.user.db.words().findAll(lang, hw)
        if (saved.value) {
            // 只取一次快照，避免收集 Flow
            existing.first().forEach { c.user.removeWord(it) }
            return@launch
        }
        val book = c.settings.current.defaultWordbook.takeIf { it.isNotBlank() }
            ?: c.user.ensureDefaultWordbook(defaultBookName).id
        val target = ui.value.targetLang
        val hits = r.hits.filter { it.entry.lang == lang }
        val cands = r.candidates.filter { it.lang == target }.take(4).joinToString("；") { it.term }
        val glosses = hits.firstOrNull { it.entry.glossLang == target }?.entry?.senses?.take(3)?.joinToString("；") { it.glosses.first() }
        val gloss = glosses ?: cands.ifBlank { hits.firstOrNull()?.entry?.senses?.take(3)?.joinToString("; ") { it.glosses.first() } ?: "" }
        val e = hits.firstOrNull()?.entry
        c.user.addWord(book, hw, lang, target, gloss, e?.pos, e?.pronunciations?.firstOrNull { it.ipa != null }?.ipa)
    }

    fun speak(e: Entry) {
        val audio = e.pronunciations.firstOrNull { it.audioUrl != null }?.audioUrl
        if (audio != null && c.settings.current.onlineEnabled) c.speaker.play(audio, e.headword, e.lang)
        else c.speaker.speak(e.headword, e.lang)
    }

    fun speakText(t: String, lang: String) = c.speaker.speak(t, lang)

    override fun onCleared() { c.speaker.stop() }

    companion object {
        fun hitsByLang(r: LookupResult): Map<String, List<DictionaryHit>> = r.hits.groupBy { it.entry.lang }
    }
}
