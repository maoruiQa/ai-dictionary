package dev.aidict.online

import dev.aidict.model.AppJson
import dev.aidict.model.Entry
import dev.aidict.model.Example
import dev.aidict.model.Languages
import dev.aidict.model.Pronunciation
import dev.aidict.model.Sense
import dev.aidict.model.SourceRef
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder

/** 在线词典来源：离线词库没有结果或用户开启“在线补充”时调用。 */
interface OnlineDictionary {
    val source: SourceRef
    val probeUrl: String
    /** 支持的源语言；null 表示任意。 */
    val languages: Set<String>?
    suspend fun lookup(word: String, lang: String, glossLang: String): List<Entry>
}

private val POS = mapOf(
    "noun" to "noun", "verb" to "verb", "adjective" to "adj", "adverb" to "adv", "pronoun" to "pron",
    "preposition" to "prep", "conjunction" to "conj", "interjection" to "intj", "numeral" to "num",
    "article" to "det", "determiner" to "det", "particle" to "particle", "proper noun" to "name", "phrase" to "phrase",
)

/** 英语维基词典 REST 定义接口：覆盖所有语言的词，释义为英语。 */
class WiktionaryRestDictionary(private val http: OkHttpClient = Http.client) : OnlineDictionary {
    override val source = SourceRef("online.wiktionary", "Wiktionary (online)", "CC BY-SA 4.0", "https://en.wiktionary.org")
    override val probeUrl = NetworkProbe.WIKTIONARY
    override val languages: Set<String>? = null

    override suspend fun lookup(word: String, lang: String, glossLang: String): List<Entry> {
        if (glossLang != "en") return emptyList()
        val url = "https://en.wiktionary.org/api/rest_v1/page/definition/" + URLEncoder.encode(word, "UTF-8").replace("+", "%20")
        val body = runCatching { http.getText(Request.Builder().url(url).build()) }.getOrElse {
            if (it is HttpException && it.code == 404) return emptyList() else throw it
        }
        val root = AppJson.parseToJsonElement(body).jsonObject
        val langName = Languages.get(lang)?.englishName
        val out = ArrayList<Entry>()
        for ((_, arr) in root) {
            for (item in (arr as? JsonArray) ?: continue) {
                val o = item.jsonObject
                if (o["language"]?.jsonPrimitive?.contentOrNull != langName) continue
                val senses = o["definitions"]?.jsonArray.orEmpty().mapNotNull { d ->
                    val def = stripHtml(d.jsonObject["definition"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null)
                    if (def.isBlank()) return@mapNotNull null
                    val examples = (d.jsonObject["parsedExamples"] as? JsonArray).orEmpty().mapNotNull { ex ->
                        val eo = ex.jsonObject
                        val t = eo["example"]?.jsonPrimitive?.contentOrNull?.let(::stripHtml) ?: return@mapNotNull null
                        Example(t, eo["translation"]?.jsonPrimitive?.contentOrNull?.let(::stripHtml), "en")
                    }.take(3)
                    Sense(listOf(def), examples = examples)
                }
                if (senses.isEmpty()) continue
                val pos = o["partOfSpeech"]?.jsonPrimitive?.contentOrNull?.lowercase()
                out += Entry(word, lang, "en", POS[pos] ?: "other", senses = senses, source = source)
            }
        }
        return out
    }
}

/** dictionaryapi.dev：英语单语（含真人录音）。 */
class FreeDictionaryApi(private val http: OkHttpClient = Http.client) : OnlineDictionary {
    override val source = SourceRef("online.freedictionaryapi", "Free Dictionary API", "CC BY-SA 3.0", "https://dictionaryapi.dev")
    override val probeUrl = "https://api.dictionaryapi.dev/"
    override val languages: Set<String> = setOf("en")

    @Serializable private data class Item(val word: String, val phonetics: List<Ph> = emptyList(), val meanings: List<Meaning> = emptyList())
    @Serializable private data class Ph(val text: String? = null, val audio: String? = null)
    @Serializable private data class Meaning(val partOfSpeech: String = "", val definitions: List<Def> = emptyList(), val synonyms: List<String> = emptyList(), val antonyms: List<String> = emptyList())
    @Serializable private data class Def(val definition: String, val example: String? = null, val synonyms: List<String> = emptyList())

    override suspend fun lookup(word: String, lang: String, glossLang: String): List<Entry> {
        if (lang != "en" || glossLang != "en") return emptyList()
        val body = runCatching {
            http.getText(Request.Builder().url("https://api.dictionaryapi.dev/api/v2/entries/en/" + URLEncoder.encode(word, "UTF-8")).build())
        }.getOrElse { if (it is HttpException && it.code == 404) return emptyList() else throw it }
        val items = AppJson.decodeFromString(kotlinx.serialization.builtins.ListSerializer(Item.serializer()), body)
        return items.flatMap { item ->
            val prons = item.phonetics.mapNotNull { p ->
                if (p.text.isNullOrBlank() && p.audio.isNullOrBlank()) null
                else Pronunciation(ipa = p.text, audioUrl = p.audio?.takeIf { it.isNotBlank() },
                    region = p.audio?.let { a -> when { a.contains("-us") -> "US"; a.contains("-uk") -> "UK"; a.contains("-au") -> "AU"; else -> null } })
            }
            item.meanings.map { m ->
                Entry(
                    headword = item.word, lang = "en", glossLang = "en", pos = POS[m.partOfSpeech] ?: m.partOfSpeech,
                    pronunciations = prons,
                    senses = m.definitions.map { d -> Sense(listOf(d.definition), examples = listOfNotNull(d.example?.let { Example(it) }), synonyms = d.synonyms) },
                    synonyms = m.synonyms, antonyms = m.antonyms, source = source,
                )
            }
        }
    }
}

/** OpenThesaurus：德语同义词（CC BY-SA 4.0）。 */
class OpenThesaurus(private val http: OkHttpClient = Http.client) {
    val source = SourceRef("online.openthesaurus", "OpenThesaurus", "CC BY-SA 4.0", "https://www.openthesaurus.de")

    suspend fun synonyms(word: String): List<List<String>> {
        val url = "https://www.openthesaurus.de/synonyme/search".toHttpUrl().newBuilder()
            .addQueryParameter("q", word).addQueryParameter("format", "application/json").build()
        val root = AppJson.parseToJsonElement(http.getText(Request.Builder().url(url).build())).jsonObject
        return root["synsets"]?.jsonArray.orEmpty().map { s ->
            s.jsonObject["terms"]?.jsonArray.orEmpty().mapNotNull { it.jsonObject["term"]?.jsonPrimitive?.contentOrNull }
                .filter { !it.equals(word, ignoreCase = true) }
        }.filter { it.isNotEmpty() }
    }
}

/** 维基百科摘要（“百科”卡片）。 */
class WikipediaSummary(private val http: OkHttpClient = Http.client) {
    data class Summary(val title: String, val extract: String, val url: String, val thumbnail: String?)

    suspend fun summary(title: String, lang: String): Summary? {
        val url = "https://$lang.wikipedia.org/api/rest_v1/page/summary/" + URLEncoder.encode(title, "UTF-8").replace("+", "%20")
        val body = runCatching { http.getText(Request.Builder().url(url).build()) }.getOrElse {
            if (it is HttpException && it.code == 404) return null else throw it
        }
        val o = AppJson.parseToJsonElement(body).jsonObject
        if (o["type"]?.jsonPrimitive?.contentOrNull == "disambiguation") return null
        val extract = o["extract"]?.jsonPrimitive?.contentOrNull ?: return null
        val page = (o["content_urls"] as? JsonObject)?.get("mobile")?.jsonObject?.get("page")?.jsonPrimitive?.contentOrNull
            ?: "https://$lang.wikipedia.org/wiki/$title"
        val thumb = (o["thumbnail"] as? JsonObject)?.get("source")?.jsonPrimitive?.contentOrNull
        return Summary(o["title"]?.jsonPrimitive?.contentOrNull ?: title, extract, page, thumb)
    }
}

private fun JsonArray?.orEmpty(): JsonArray = this ?: JsonArray(emptyList())
