package dev.aidict.app

import dev.aidict.app.data.SettingsRepository
import dev.aidict.dict.ExampleSentence
import dev.aidict.dict.LookupEngine
import dev.aidict.model.Entry
import dev.aidict.model.LookupQuery
import dev.aidict.model.LookupResult
import dev.aidict.model.Suggestion
import dev.aidict.online.FreeDictionaryApi
import dev.aidict.online.OpenThesaurus
import dev.aidict.online.TatoebaOnline
import dev.aidict.online.WikipediaSummary
import dev.aidict.online.WiktionaryRestDictionary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.util.Collections

/** 离线查词 + 在线补充（维基词典、Free Dictionary、维基百科、Tatoeba、OpenThesaurus）。 */
class LookupService(val engine: LookupEngine, private val settings: SettingsRepository) {
    private val wiktionary = WiktionaryRestDictionary()
    private val freeDict = FreeDictionaryApi()
    private val tatoeba = TatoebaOnline()
    private val wikipedia = WikipediaSummary()
    private val thesaurus = OpenThesaurus()

    /** 在线结果的会话内缓存（键：来源|语言|词）。 */
    private val cache = Collections.synchronizedMap(object : LinkedHashMap<String, Any>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Any>?) = size > 200
    })

    suspend fun lookup(text: String, sourceLang: String?, targetLang: String, context: String? = null): LookupResult =
        withContext(Dispatchers.IO) {
            val s = settings.current
            engine.lookup(LookupQuery(text, sourceLang, targetLang, context), preferred = s.learningLangs + s.nativeLang)
        }

    suspend fun suggest(input: String): List<Suggestion> = withContext(Dispatchers.IO) {
        val s = settings.current
        val langs = (s.learningLangs + s.nativeLang).distinct().filter { it in engine.registry.sourceLanguages }
        engine.suggest(input, langs.ifEmpty { engine.registry.sourceLanguages.toList() })
    }

    suspend fun examples(word: String, lang: String, transLangs: Set<String>): List<ExampleSentence> = withContext(Dispatchers.IO) {
        engine.examples(word, lang, transLangs)
    }

    suspend fun forms(word: String, lang: String): Set<String> = withContext(Dispatchers.IO) {
        (engine.lemmas(word, lang).flatMap { engine.formsOf(it, lang) } + word).toSet()
    }

    @Suppress("UNCHECKED_CAST")
    private suspend fun <T> cached(key: String, block: suspend () -> T): T {
        cache[key]?.let { return it as T }
        return block().also { if (it != null) cache[key] = it }
    }

    /** 在线词典补充：离线词库没有该语言/释义语言时使用。失败静默返回空。 */
    suspend fun online(word: String, lang: String, glossLangs: List<String>): List<Entry> {
        if (!settings.current.onlineEnabled) return emptyList()
        return coroutineScope {
            val jobs = buildList {
                if ("en" in glossLangs) add(async { runCatching { cached("wkt|$lang|$word") { wiktionary.lookup(word, lang, "en") } }.getOrDefault(emptyList()) })
                if (lang == "en") add(async { runCatching { cached("fd|$word") { freeDict.lookup(word, "en", "en") } }.getOrDefault(emptyList()) })
            }
            jobs.flatMap { it.await() }
        }
    }

    suspend fun onlineExamples(word: String, lang: String, transLangs: Collection<String>) =
        if (!settings.current.onlineEnabled) emptyList()
        else runCatching { cached("tat|$lang|$word|$transLangs") { tatoeba.search(word, lang, transLangs) } }.getOrDefault(emptyList())

    suspend fun encyclopedia(word: String, lang: String) =
        if (!settings.current.onlineEnabled) null
        else runCatching { cached("wp|$lang|$word") { wikipedia.summary(word, lang) } }.getOrNull()

    suspend fun synonymsDe(word: String) =
        if (!settings.current.onlineEnabled) emptyList()
        else runCatching { cached("ot|$word") { thesaurus.synonyms(word) } }.getOrDefault(emptyList())
}
