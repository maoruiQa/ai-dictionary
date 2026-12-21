package dev.aidict.ai

import dev.aidict.model.AppJson
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.sse.EventSource
import okhttp3.sse.EventSourceListener
import okhttp3.sse.EventSources
import java.util.concurrent.TimeUnit

/** 预置的 OpenAI 兼容服务（用户只需填 Key；也可自定义 base URL）。 */
enum class OpenAiProvider(val displayName: String, val baseUrl: String, val defaultModel: String) {
    DEEPSEEK("DeepSeek", "https://api.deepseek.com/v1", "deepseek-chat"),
    QWEN("通义千问 (DashScope)", "https://dashscope.aliyuncs.com/compatible-mode/v1", "qwen-plus"),
    KIMI("Kimi (Moonshot)", "https://api.moonshot.cn/v1", "kimi-latest"),
    ZHIPU("智谱 GLM", "https://open.bigmodel.cn/api/paas/v4", "glm-4-flash"),
    OPENAI("OpenAI", "https://api.openai.com/v1", "gpt-4o-mini"),
    OPENROUTER("OpenRouter", "https://openrouter.ai/api/v1", "openrouter/auto"),
    OLLAMA("Ollama / LM Studio (局域网)", "http://192.168.1.2:11434/v1", "qwen3"),
    CUSTOM("自定义", "", ""),
}

/** 任意 OpenAI Chat Completions 兼容接口，SSE 流式。 */
class OpenAiCompatEngine(
    private val baseUrl: String,
    private val apiKey: String?,
    val model: String,
    private val name: String = "OpenAI-compatible",
    private val http: OkHttpClient = defaultClient,
) : LlmEngine {
    override val id = "openai:$baseUrl#$model"
    override val displayName = "$name ($model)"
    override val isLocal = false
    override val supportsGrammar = false

    override fun generate(request: GenerateRequest): Flow<GenerateEvent> = callbackFlow {
        val body = buildJsonObject {
            put("model", model)
            put("stream", true)
            put("max_tokens", request.maxTokens)
            request.temperature?.let { put("temperature", it) }
            if (request.expectJson) putJsonObject("response_format") { put("type", "json_object") }
            putJsonArray("messages") {
                for (m in request.messages) addJsonObject {
                    put("role", m.role.name.lowercase())
                    put("content", m.content)
                }
            }
        }
        val req = Request.Builder()
            .url(baseUrl.trimEnd('/') + "/chat/completions")
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .header("Accept", "text/event-stream")
            .apply { if (!apiKey.isNullOrBlank()) header("Authorization", "Bearer $apiKey") }
            .build()
        val filter = ThinkFilter()
        var finished = false
        val listener = object : EventSourceListener() {
            override fun onEvent(eventSource: EventSource, id: String?, type: String?, data: String) {
                if (data.trim() == "[DONE]") {
                    finish(StopKind.END, null)
                    return
                }
                val obj = runCatching { AppJson.parseToJsonElement(data).jsonObject }.getOrNull() ?: return
                val choice = obj["choices"]?.jsonArray?.firstOrNull()?.jsonObject
                val delta = choice?.get("delta") as? JsonObject
                val text = delta?.get("content")?.jsonPrimitive?.contentOrNull
                if (!text.isNullOrEmpty()) filter.feed(text).takeIf { it.isNotEmpty() }?.let { trySend(GenerateEvent.Token(it)) }
                val reason = choice?.get("finish_reason")?.jsonPrimitive?.contentOrNull
                if (reason != null) {
                    val usage = (obj["usage"] as? JsonObject)?.get("completion_tokens")?.jsonPrimitive?.int
                    finish(
                        when (reason) {
                            "length" -> StopKind.MAX_TOKENS
                            "content_filter" -> StopKind.REFUSAL
                            else -> StopKind.END
                        },
                        usage,
                    )
                }
            }

            override fun onClosed(eventSource: EventSource) = finish(StopKind.END, null)

            override fun onFailure(eventSource: EventSource, t: Throwable?, response: Response?) {
                if (finished) return
                finished = true
                val code = response?.code
                val kind = when {
                    code == 401 || code == 403 -> FailureKind.AUTH
                    code == 429 -> FailureKind.RATE_LIMIT
                    code != null && code >= 500 -> FailureKind.SERVER
                    t is java.io.IOException -> FailureKind.NETWORK
                    else -> FailureKind.OTHER
                }
                val msg = runCatching { response?.body?.string() }.getOrNull()?.take(300) ?: t?.message ?: "HTTP $code"
                trySend(GenerateEvent.Failure(kind, msg))
                close()
            }

            private fun finish(stop: StopKind, tokens: Int?) {
                if (finished) return
                finished = true
                filter.flush().takeIf { it.isNotEmpty() }?.let { trySend(GenerateEvent.Token(it)) }
                trySend(GenerateEvent.Done(stop, tokens))
                close()
            }
        }
        val source = EventSources.createFactory(http).newEventSource(req, listener)
        awaitClose { source.cancel() }
    }

    companion object {
        val defaultClient: OkHttpClient = OkHttpClient.Builder()
            // API Key 不能明文发到公网：http 只允许局域网（Ollama / LM Studio）
            .addInterceptor { chain ->
                val url = chain.request().url
                if (!url.isHttps && !dev.aidict.model.LocalAddress.isLocalOrLoopback(url.host)) {
                    throw java.io.IOException("Plain http is only allowed on the local network; use https for ${url.host}")
                }
                chain.proceed(chain.request())
            }
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .build()
    }
}
