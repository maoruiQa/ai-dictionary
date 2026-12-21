package dev.aidict.speech

import dev.aidict.ai.CloudHttp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.URLEncoder
import java.util.Base64
import java.util.Locale

/** 外部（在线）TTS 服务的协议。 */
@Serializable
enum class TtsApiProtocol {
    /** POST {base}/audio/speech：OpenAI 及兼容服务（硅基流动等）。 */
    OPENAI,
    /** Azure AI Speech：SSML。 */
    AZURE,
    /** Google Cloud Text-to-Speech v1。 */
    GOOGLE,
    /** ElevenLabs v1。 */
    ELEVENLABS,
    /** 自定义 GET 地址模板：{text} {lang} {locale} {voice} {speed}，返回音频数据（自建服务、局域网 TTS 等）。 */
    CUSTOM,
}

/** 用户配置的外部 TTS。Key 不在这里，单独加密保存。 */
@Serializable
data class TtsApiConfig(
    val protocol: TtsApiProtocol = TtsApiProtocol.OPENAI,
    /** OPENAI/GOOGLE/ELEVENLABS：API 地址；AZURE：区域（如 eastasia）或完整地址；CUSTOM：URL 模板。 */
    val baseUrl: String = "",
    /** OPENAI：模型；ELEVENLABS：model_id。 */
    val model: String = "",
    /** 默认音色；空则按语言自动选择（AZURE/GOOGLE）或用服务端默认。 */
    val voice: String = "",
    /** 按语言覆盖音色，如 de → de-DE-ConradNeural。 */
    val voices: Map<String, String> = emptyMap(),
    /** CUSTOM：携带 Key 的请求头（默认 Authorization: Bearer）。 */
    val authHeader: String = "",
    val presetId: String? = null,
) {
    fun voiceFor(lang: String): String = voices[lang]?.takeIf { it.isNotBlank() } ?: voice
}

data class TtsApiPreset(
    val id: String,
    val name: String,
    val protocol: TtsApiProtocol,
    val baseUrl: String,
    val model: String = "",
    val voice: String = "",
    val keyPage: String? = null,
    val needsKey: Boolean = true,
)

object TtsApiPresets {
    val all = listOf(
        TtsApiPreset("openai", "OpenAI", TtsApiProtocol.OPENAI, "https://api.openai.com/v1", "gpt-4o-mini-tts", "alloy", "https://platform.openai.com/api-keys"),
        TtsApiPreset("siliconflow", "SiliconFlow 硅基流动", TtsApiProtocol.OPENAI, "https://api.siliconflow.cn/v1",
            "FunAudioLLM/CosyVoice2-0.5B", "FunAudioLLM/CosyVoice2-0.5B:alex", "https://cloud.siliconflow.cn/account/ak"),
        TtsApiPreset("azure", "Azure AI Speech", TtsApiProtocol.AZURE, "eastasia", keyPage = "https://portal.azure.com/#create/Microsoft.CognitiveServicesSpeechServices"),
        TtsApiPreset("google", "Google Cloud TTS", TtsApiProtocol.GOOGLE, "https://texttospeech.googleapis.com/v1", keyPage = "https://console.cloud.google.com/apis/credentials"),
        TtsApiPreset("elevenlabs", "ElevenLabs", TtsApiProtocol.ELEVENLABS, "https://api.elevenlabs.io/v1", "eleven_multilingual_v2", "21m00Tcm4TlvDq8ikWAM",
            "https://elevenlabs.io/app/settings/api-keys"),
        TtsApiPreset("custom", "Custom", TtsApiProtocol.CUSTOM, "http://192.168.1.2:5002/api/tts?text={text}&lang={lang}", needsKey = false),
    )

    fun byId(id: String?) = all.firstOrNull { it.id == id }
}

/** 合成结果：音频字节和 MIME（MediaPlayer 能直接播放的格式）。 */
class TtsAudio(val bytes: ByteArray, val mime: String)

/** 语言代码 → 各家 TTS 用的地区代码与默认音色。 */
object TtsLocales {
    private val locales = mapOf(
        "zh" to "zh-CN", "en" to "en-US", "de" to "de-DE", "fr" to "fr-FR", "es" to "es-ES", "it" to "it-IT",
        "pt" to "pt-BR", "nl" to "nl-NL", "pl" to "pl-PL", "cs" to "cs-CZ", "sv" to "sv-SE", "tr" to "tr-TR",
        "vi" to "vi-VN", "id" to "id-ID", "ja" to "ja-JP", "ko" to "ko-KR", "ru" to "ru-RU", "uk" to "uk-UA",
        "el" to "el-GR", "ar" to "ar-SA", "he" to "he-IL", "hi" to "hi-IN", "th" to "th-TH",
    )

    fun bcp47(lang: String): String = locales[lang] ?: lang

    /** Google 的普通话是 cmn-CN，阿拉伯语是 ar-XA。 */
    fun google(lang: String): String = when (lang) {
        "zh" -> "cmn-CN"
        "ar" -> "ar-XA"
        else -> bcp47(lang)
    }

    /** Azure 各语言的默认神经网络音色。 */
    val azureVoices = mapOf(
        "zh" to "zh-CN-XiaoxiaoNeural", "en" to "en-US-JennyNeural", "de" to "de-DE-KatjaNeural", "fr" to "fr-FR-DeniseNeural",
        "es" to "es-ES-ElviraNeural", "it" to "it-IT-ElsaNeural", "pt" to "pt-BR-FranciscaNeural", "nl" to "nl-NL-ColetteNeural",
        "pl" to "pl-PL-AgnieszkaNeural", "cs" to "cs-CZ-VlastaNeural", "sv" to "sv-SE-SofieNeural", "tr" to "tr-TR-EmelNeural",
        "vi" to "vi-VN-HoaiMyNeural", "id" to "id-ID-GadisNeural", "ja" to "ja-JP-NanamiNeural", "ko" to "ko-KR-SunHiNeural",
        "ru" to "ru-RU-SvetlanaNeural", "uk" to "uk-UA-PolinaNeural", "el" to "el-GR-AthinaNeural", "ar" to "ar-SA-ZariyahNeural",
        "he" to "he-IL-HilaNeural", "hi" to "hi-IN-SwaraNeural", "th" to "th-TH-PremwadeeNeural",
    )
}

/** 调用外部 TTS 服务。 */
class TtsApiClient(private val http: OkHttpClient = CloudHttp.client) {

    suspend fun synthesize(cfg: TtsApiConfig, key: String?, text: String, lang: String, speed: Float = 1f): Result<TtsAudio> =
        withContext(Dispatchers.IO) {
            runCatching {
                val req = buildRequest(cfg, key?.trim().orEmpty(), text, lang, speed)
                http.newCall(req).execute().use { r ->
                    val body = r.body.bytes()
                    if (!r.isSuccessful) throw IOException("HTTP ${r.code}: " + String(body, Charsets.UTF_8).take(300))
                    val type = r.header("Content-Type").orEmpty().lowercase(Locale.ROOT)
                    when {
                        cfg.protocol == TtsApiProtocol.GOOGLE -> {
                            val b64 = Json.parseToJsonElement(String(body, Charsets.UTF_8)).jsonObject["audioContent"]?.jsonPrimitive?.content
                                ?: throw IOException("No audioContent in response")
                            TtsAudio(Base64.getDecoder().decode(b64), "audio/mpeg")
                        }
                        type.startsWith("application/json") || type.startsWith("text/") ->
                            throw IOException("Expected audio, got $type: " + String(body, Charsets.UTF_8).take(300))
                        body.isEmpty() -> throw IOException("Empty audio")
                        else -> TtsAudio(body, type.substringBefore(';').ifBlank { "audio/mpeg" })
                    }
                }
            }
        }

    fun buildRequest(cfg: TtsApiConfig, key: String, text: String, lang: String, speed: Float): Request {
        val json = "application/json".toMediaType()
        val voice = cfg.voiceFor(lang)
        return when (cfg.protocol) {
            TtsApiProtocol.OPENAI -> {
                val body = buildJsonObject {
                    put("model", cfg.model)
                    put("input", text)
                    put("voice", voice.ifBlank { "alloy" })
                    put("response_format", "mp3")
                    if (speed != 1f) put("speed", speed)
                }
                Request.Builder().url(CloudHttp.join(cfg.baseUrl, "audio/speech"))
                    .apply { if (key.isNotEmpty()) header("Authorization", "Bearer $key") }
                    .post(body.toString().toRequestBody(json)).build()
            }
            TtsApiProtocol.AZURE -> {
                val base = cfg.baseUrl.trim().let { if ("://" in it) it else "https://$it.tts.speech.microsoft.com" }
                val locale = TtsLocales.bcp47(lang)
                val name = voice.ifBlank { TtsLocales.azureVoices[lang] ?: "en-US-JennyNeural" }
                val rate = ((speed - 1f) * 100).toInt().let { if (it >= 0) "+$it%" else "$it%" }
                val ssml = "<speak version='1.0' xml:lang='$locale'><voice name='${xml(name)}'><prosody rate='$rate'>${xml(text)}</prosody></voice></speak>"
                Request.Builder().url(CloudHttp.join(base, "cognitiveservices/v1"))
                    .header("Ocp-Apim-Subscription-Key", key)
                    .header("X-Microsoft-OutputFormat", "audio-24khz-48kbitrate-mono-mp3")
                    .post(ssml.toRequestBody("application/ssml+xml".toMediaType())).build()
            }
            TtsApiProtocol.GOOGLE -> {
                val body = buildJsonObject {
                    putJsonObject("input") { put("text", text) }
                    putJsonObject("voice") {
                        put("languageCode", TtsLocales.google(lang))
                        if (voice.isNotBlank()) put("name", voice)
                    }
                    putJsonObject("audioConfig") {
                        put("audioEncoding", "MP3")
                        if (speed != 1f) put("speakingRate", speed)
                    }
                }
                Request.Builder().url(CloudHttp.join(cfg.baseUrl, "text:synthesize"))
                    .header("X-Goog-Api-Key", key)
                    .post(body.toString().toRequestBody(json)).build()
            }
            TtsApiProtocol.ELEVENLABS -> {
                val body = buildJsonObject {
                    put("text", text)
                    if (cfg.model.isNotBlank()) put("model_id", cfg.model)
                    if (speed != 1f) putJsonObject("voice_settings") { put("speed", speed.coerceIn(0.7f, 1.2f)) }
                }
                val url = CloudHttp.join(cfg.baseUrl, "text-to-speech/${voice.ifBlank { "21m00Tcm4TlvDq8ikWAM" }}")
                    .toHttpUrl().newBuilder().addQueryParameter("output_format", "mp3_44100_128").build()
                Request.Builder().url(url).header("xi-api-key", key).header("Accept", "audio/mpeg")
                    .post(body.toString().toRequestBody(json)).build()
            }
            TtsApiProtocol.CUSTOM -> {
                fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")
                val url = cfg.baseUrl.trim()
                    .replace("{text}", enc(text))
                    .replace("{lang}", enc(lang))
                    .replace("{locale}", enc(TtsLocales.bcp47(lang)))
                    .replace("{voice}", enc(voice))
                    .replace("{speed}", enc(speed.toString()))
                    .replace("{key}", enc(key))
                val b = Request.Builder().url(url).get()
                if (key.isNotEmpty() && "{key}" !in cfg.baseUrl) {
                    val h = cfg.authHeader.ifBlank { "Authorization" }
                    if (h.equals("Authorization", ignoreCase = true)) b.header(h, "Bearer $key") else b.header(h, key)
                }
                b.build()
            }
        }
    }

    private fun xml(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("'", "&apos;").replace("\"", "&quot;")
}
