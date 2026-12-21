package dev.aidict.online

import dev.aidict.model.AppJson
import dev.aidict.model.Languages
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

/** Tatoeba 在线例句（API v1）。离线例句包不够时补充。 */
class TatoebaOnline(private val http: OkHttpClient = Http.client) {
    @Serializable data class Sentence(val id: Long, val text: String, val lang: String, val license: String? = null,
                                      val owner: String? = null, val translations: List<Sentence> = emptyList())
    @Serializable private data class Page(val data: List<Sentence> = emptyList())

    suspend fun search(word: String, lang: String, translationLangs: Collection<String>, limit: Int = 10): List<Sentence> {
        val iso = Languages.get(lang)?.iso3 ?: return emptyList()
        val trans = translationLangs.mapNotNull { Languages.get(it)?.iso3 }
        val url = "https://api.tatoeba.org/v1/sentences".toHttpUrl().newBuilder()
            .addQueryParameter("lang", iso)
            .addQueryParameter("q", word)
            .addQueryParameter("sort", "words")
            .addQueryParameter("limit", limit.toString())
            .apply {
                if (trans.isNotEmpty()) {
                    addQueryParameter("trans:lang", trans.joinToString(","))
                    addQueryParameter("showtrans", "matching")
                } else addQueryParameter("showtrans", "none")
            }
            .build()
        val body = http.getText(Request.Builder().url(url).build())
        return AppJson.decodeFromString(Page.serializer(), body).data
    }
}
