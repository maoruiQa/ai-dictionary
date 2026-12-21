package dev.aidict.online

import dev.aidict.model.AppJson
import dev.aidict.model.Languages
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.security.MessageDigest

/** 整句/段落翻译引擎（机器翻译）。词义仍以词典为准，界面会对照显示。 */
interface Translator {
    val id: String
    val displayName: String
    val needsKey: Boolean
    suspend fun translate(text: String, from: String, to: String): String
}

/** MyMemory：免 Key，每日额度有限。 */
class MyMemoryTranslator(private val http: OkHttpClient = Http.client) : Translator {
    override val id = "mymemory"
    override val displayName = "MyMemory"
    override val needsKey = false

    override suspend fun translate(text: String, from: String, to: String): String {
        val url = "https://api.mymemory.translated.net/get".toHttpUrl().newBuilder()
            .addQueryParameter("q", text.take(500))
            .addQueryParameter("langpair", "${code(from)}|${code(to)}")
            .build()
        val o = AppJson.parseToJsonElement(http.getText(Request.Builder().url(url).build())).jsonObject
        return o["responseData"]?.jsonObject?.get("translatedText")?.jsonPrimitive?.contentOrNull
            ?: error(o["responseDetails"]?.jsonPrimitive?.contentOrNull ?: "MyMemory error")
    }

    private fun code(l: String) = if (l == "zh") "zh-CN" else l
}

/** DeepL（用户自填 Key；Free Key 以 ":fx" 结尾走 api-free 域名）。 */
class DeepLTranslator(private val key: String, private val http: OkHttpClient = Http.client) : Translator {
    override val id = "deepl"
    override val displayName = "DeepL"
    override val needsKey = true

    override suspend fun translate(text: String, from: String, to: String): String {
        val host = if (key.endsWith(":fx")) "https://api-free.deepl.com" else "https://api.deepl.com"
        val body = FormBody.Builder()
            .add("text", text)
            .add("source_lang", from.uppercase())
            .add("target_lang", target(to))
            .build()
        val req = Request.Builder().url("$host/v2/translate").post(body).header("Authorization", "DeepL-Auth-Key $key").build()
        val o = AppJson.parseToJsonElement(http.getText(req)).jsonObject
        return o["translations"]!!.jsonArray.joinToString("\n") { it.jsonObject["text"]!!.jsonPrimitive.content }
    }

    private fun target(l: String) = when (l) {
        "en" -> "EN-US"; "pt" -> "PT-BR"; "zh" -> "ZH-HANS"; else -> l.uppercase()
    }
}

/** 百度翻译开放平台（国内直连可用；用户自填 appid 和密钥）。 */
class BaiduTranslator(private val appId: String, private val secret: String, private val http: OkHttpClient = Http.client) : Translator {
    override val id = "baidu"
    override val displayName = "百度翻译"
    override val needsKey = true

    override suspend fun translate(text: String, from: String, to: String): String {
        val salt = System.currentTimeMillis().toString()
        val sign = md5(appId + text + salt + secret)
        val body = FormBody.Builder()
            .add("q", text).add("from", code(from)).add("to", code(to))
            .add("appid", appId).add("salt", salt).add("sign", sign)
            .build()
        val req = Request.Builder().url("https://fanyi-api.baidu.com/api/trans/vip/translate").post(body).build()
        val o = AppJson.parseToJsonElement(http.getText(req)).jsonObject
        o["error_code"]?.let { error("Baidu error ${it.jsonPrimitive.content}: ${o["error_msg"]?.jsonPrimitive?.contentOrNull}") }
        return o["trans_result"]!!.jsonArray.joinToString("\n") { it.jsonObject["dst"]!!.jsonPrimitive.content }
    }

    private fun code(l: String) = when (l) {
        "ja" -> "jp"; "ko" -> "kor"; "fr" -> "fra"; "es" -> "spa"; "vi" -> "vie"; "ar" -> "ara"; else -> l
    }

    private fun md5(s: String) = MessageDigest.getInstance("MD5").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
}

/** LanguageTool 公共 API：写作批改的“事实层”。 */
class LanguageToolClient(private val http: OkHttpClient = Http.client, private val baseUrl: String = "https://api.languagetool.org") {
    data class Issue(val offset: Int, val length: Int, val message: String, val replacements: List<String>, val rule: String, val category: String)

    suspend fun check(text: String, lang: String): List<Issue> {
        val ltLang = when (lang) {
            "de" -> "de-DE"; "en" -> "en-US"; "pt" -> "pt-PT"; "zh" -> "zh-CN"; else -> lang
        }
        val body = FormBody.Builder().add("text", text).add("language", ltLang).build()
        val o = AppJson.parseToJsonElement(http.getText(Request.Builder().url("$baseUrl/v2/check").post(body).build())).jsonObject
        return o["matches"]?.jsonArray.orEmpty().map { m ->
            val mo = m.jsonObject
            Issue(
                offset = mo["offset"]!!.jsonPrimitive.content.toInt(),
                length = mo["length"]!!.jsonPrimitive.content.toInt(),
                message = mo["message"]?.jsonPrimitive?.contentOrNull ?: "",
                replacements = mo["replacements"]?.jsonArray.orEmpty().take(5).mapNotNull { it.jsonObject["value"]?.jsonPrimitive?.contentOrNull },
                rule = mo["rule"]?.jsonObject?.get("id")?.jsonPrimitive?.contentOrNull ?: "",
                category = mo["rule"]?.jsonObject?.get("category")?.jsonObject?.get("name")?.jsonPrimitive?.contentOrNull ?: "",
            )
        }
    }

    companion object {
        val SUPPORTED = setOf("de", "en", "fr", "es", "pt", "it", "nl", "pl", "ru", "uk", "sv", "ja", "zh", "el", "ca")
        fun supports(lang: String) = lang in SUPPORTED && Languages.get(lang) != null
    }
}

private fun kotlinx.serialization.json.JsonArray?.orEmpty() = this ?: kotlinx.serialization.json.JsonArray(emptyList())
