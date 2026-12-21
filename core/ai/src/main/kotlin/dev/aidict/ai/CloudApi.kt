package dev.aidict.ai

import dev.aidict.model.AppJson
import dev.aidict.model.LocalAddress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

/** 云端接口协议。几乎所有服务都兼容其中之一。 */
@Serializable
enum class ApiProtocol(val defaultAuthHeader: String) {
    /** POST {base}/chat/completions：OpenAI、DeepSeek、通义、Kimi、智谱、硅基流动、OpenRouter、Ollama、LM Studio、vLLM… */
    OPENAI_CHAT("Authorization"),
    /** POST {base}/v1/messages：Anthropic 官方，以及 DeepSeek / Kimi / 智谱等提供的 Anthropic 兼容接口。 */
    ANTHROPIC("x-api-key"),
    /** POST {base}/models/{model}:streamGenerateContent：Google Gemini。 */
    GEMINI("x-goog-api-key"),
}

/**
 * 用户自己配置的一个云端 API。Key 不在这里（加密存在设备上，按 [id] 取）。
 * [authHeader] 为空时用协议默认的鉴权头；填 "Authorization" 时发送 "Bearer <key>"，其他头名原样发送 key
 * （例如 Azure OpenAI 的 "api-key"）。[extraHeaders] 原样附加到每个请求。
 */
@Serializable
data class CloudProfile(
    val id: String,
    val name: String,
    val protocol: ApiProtocol,
    val baseUrl: String,
    val model: String,
    val authHeader: String = "",
    val extraHeaders: Map<String, String> = emptyMap(),
    val presetId: String? = null,
) {
    val effectiveAuthHeader: String get() = authHeader.trim().ifBlank { protocol.defaultAuthHeader }
}

/** 常用服务的模板：只用来预填字段，所有字段都可以改。模型名会过时，界面上可以联网获取模型列表。 */
data class CloudPreset(
    val id: String,
    val name: String,
    val protocol: ApiProtocol,
    val baseUrl: String,
    val defaultModel: String,
    /** 在哪里申请 Key（展示给用户）。 */
    val keyPage: String? = null,
    val needsKey: Boolean = true,
)

object CloudPresets {
    val all = listOf(
        CloudPreset("openai", "OpenAI", ApiProtocol.OPENAI_CHAT, "https://api.openai.com/v1", "gpt-5-mini", "https://platform.openai.com/api-keys"),
        CloudPreset("anthropic", "Anthropic (Claude)", ApiProtocol.ANTHROPIC, "https://api.anthropic.com", ClaudeEngine.DEFAULT_MODEL, "https://platform.claude.com/settings/keys"),
        CloudPreset("gemini", "Google Gemini", ApiProtocol.GEMINI, "https://generativelanguage.googleapis.com/v1beta", "gemini-2.5-flash", "https://aistudio.google.com/apikey"),
        CloudPreset("deepseek", "DeepSeek", ApiProtocol.OPENAI_CHAT, "https://api.deepseek.com/v1", "deepseek-chat", "https://platform.deepseek.com/api_keys"),
        CloudPreset("qwen", "通义千问 (DashScope)", ApiProtocol.OPENAI_CHAT, "https://dashscope.aliyuncs.com/compatible-mode/v1", "qwen-plus", "https://bailian.console.aliyun.com/"),
        CloudPreset("kimi", "Kimi (Moonshot)", ApiProtocol.OPENAI_CHAT, "https://api.moonshot.cn/v1", "kimi-latest", "https://platform.moonshot.cn/console/api-keys"),
        CloudPreset("zhipu", "智谱 GLM", ApiProtocol.OPENAI_CHAT, "https://open.bigmodel.cn/api/paas/v4", "glm-4-flash", "https://open.bigmodel.cn/usercenter/apikeys"),
        CloudPreset("siliconflow", "硅基流动 SiliconFlow", ApiProtocol.OPENAI_CHAT, "https://api.siliconflow.cn/v1", "Qwen/Qwen3-8B", "https://cloud.siliconflow.cn/account/ak"),
        CloudPreset("openrouter", "OpenRouter", ApiProtocol.OPENAI_CHAT, "https://openrouter.ai/api/v1", "openrouter/auto", "https://openrouter.ai/keys"),
        CloudPreset("mistral", "Mistral", ApiProtocol.OPENAI_CHAT, "https://api.mistral.ai/v1", "mistral-small-latest", "https://console.mistral.ai/api-keys"),
        CloudPreset("ollama", "Ollama (LAN)", ApiProtocol.OPENAI_CHAT, "http://192.168.1.2:11434/v1", "qwen3", needsKey = false),
        CloudPreset("lmstudio", "LM Studio (LAN)", ApiProtocol.OPENAI_CHAT, "http://192.168.1.2:1234/v1", "", needsKey = false),
        CloudPreset("custom", "Custom", ApiProtocol.OPENAI_CHAT, "", "", needsKey = false),
    )

    fun byId(id: String?) = all.firstOrNull { it.id == id }
}

/** 云端请求共用的 HTTP 客户端与小工具。 */
object CloudHttp {
    val client: OkHttpClient = OkHttpClient.Builder()
        // API Key 不能明文发到公网：http 只允许局域网 / 本机（Ollama、LM Studio）
        .addInterceptor { chain ->
            val url = chain.request().url
            if (!url.isHttps && !LocalAddress.isLocalOrLoopback(url.host)) {
                throw IOException("Plain http is only allowed on the local network; use https for ${url.host}")
            }
            chain.proceed(chain.request())
        }
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .build()

    /** 在 base URL 后拼接路径，保留 base 里已有的查询参数（如 Azure 的 ?api-version=）。 */
    fun join(base: String, path: String): String {
        val b = base.trim()
        val q = b.indexOf('?')
        val (p, query) = if (q >= 0) b.substring(0, q) to b.substring(q) else b to ""
        return p.trimEnd('/') + "/" + path.trimStart('/') + query
    }

    /** 按配置添加鉴权头和额外请求头。 */
    fun Request.Builder.applyAuth(authHeader: String, key: String?, extra: Map<String, String>): Request.Builder {
        if (!key.isNullOrBlank()) {
            if (authHeader.equals("Authorization", ignoreCase = true)) header("Authorization", "Bearer $key")
            else header(authHeader, key)
        }
        extra.forEach { (k, v) -> if (k.isNotBlank()) header(k.trim(), v.trim()) }
        return this
    }

    /** 解析 "Name: value" 每行一个的额外请求头。 */
    fun parseHeaders(text: String): Map<String, String> = text.lines().mapNotNull { line ->
        val i = line.indexOf(':')
        if (i <= 0) null else line.substring(0, i).trim() to line.substring(i + 1).trim()
    }.filter { it.first.isNotEmpty() }.toMap()

    fun formatHeaders(h: Map<String, String>) = h.entries.joinToString("\n") { "${it.key}: ${it.value}" }

    fun isOfficialAnthropic(baseUrl: String): Boolean =
        baseUrl.isBlank() || runCatching { baseUrl.trim().toHttpUrl().host == "api.anthropic.com" }.getOrDefault(false)
}

/** 按配置创建引擎、获取模型列表。 */
object CloudEngines {
    fun create(p: CloudProfile, key: String?): LlmEngine = when (p.protocol) {
        ApiProtocol.OPENAI_CHAT -> OpenAiCompatEngine(p.baseUrl, key, p.model, p.name, authHeader = p.effectiveAuthHeader, extraHeaders = p.extraHeaders)
        ApiProtocol.ANTHROPIC -> ClaudeEngine(key.orEmpty(), p.model, p.baseUrl, name = p.name, authHeader = p.effectiveAuthHeader, extraHeaders = p.extraHeaders)
        ApiProtocol.GEMINI -> GeminiEngine(p.baseUrl, key, p.model, p.name, authHeader = p.effectiveAuthHeader, extraHeaders = p.extraHeaders)
    }

    /** 服务端可用的模型 id（排好序）。失败时返回带原因的 Result。 */
    suspend fun listModels(p: CloudProfile, key: String?): Result<List<String>> = withContext(Dispatchers.IO) {
        runCatching {
            when (p.protocol) {
                ApiProtocol.ANTHROPIC -> ClaudeEngine.listModels(key.orEmpty(), p.baseUrl, p.effectiveAuthHeader, p.extraHeaders)
                ApiProtocol.OPENAI_CHAT -> {
                    val obj = getJson(CloudHttp.join(p.baseUrl, "models"), p, key)
                    obj["data"]?.jsonArray?.mapNotNull { it.jsonObject["id"]?.jsonPrimitive?.contentOrNull }.orEmpty()
                }
                ApiProtocol.GEMINI -> {
                    val out = mutableListOf<String>()
                    var token: String? = null
                    do {
                        val url = CloudHttp.join(p.baseUrl, "models") + (if ('?' in p.baseUrl) "&" else "?") + "pageSize=1000" + (token?.let { "&pageToken=$it" } ?: "")
                        val obj = getJson(url, p, key)
                        obj["models"]?.jsonArray?.forEach { m ->
                            val o = m.jsonObject
                            val methods = o["supportedGenerationMethods"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty()
                            val name = o["name"]?.jsonPrimitive?.contentOrNull?.removePrefix("models/")
                            if (name != null && (methods.isEmpty() || "generateContent" in methods)) out += name
                        }
                        token = obj["nextPageToken"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                    } while (token != null && out.size < 2000)
                    out
                }
            }.distinct().sorted()
        }
    }

    private fun getJson(url: String, p: CloudProfile, key: String?): JsonObject {
        val req = with(CloudHttp) { Request.Builder().url(url).get().applyAuth(p.effectiveAuthHeader, key, p.extraHeaders).build() }
        CloudHttp.client.newCall(req).execute().use { r ->
            val body = r.body.string()
            if (!r.isSuccessful) throw IOException("HTTP ${r.code}: ${body.take(200)}")
            return AppJson.parseToJsonElement(body).jsonObject
        }
    }
}
