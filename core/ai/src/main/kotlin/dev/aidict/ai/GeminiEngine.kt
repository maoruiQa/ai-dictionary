package dev.aidict.ai

import dev.aidict.ai.CloudHttp.applyAuth
import dev.aidict.model.AppJson
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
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

/** Google Gemini（generateContent 接口，SSE 流式）。base 默认 https://generativelanguage.googleapis.com/v1beta。 */
class GeminiEngine(
    private val baseUrl: String,
    private val apiKey: String?,
    model: String,
    private val name: String = "Gemini",
    private val http: OkHttpClient = CloudHttp.client,
    private val authHeader: String = ApiProtocol.GEMINI.defaultAuthHeader,
    private val extraHeaders: Map<String, String> = emptyMap(),
) : LlmEngine {
    val model = model.removePrefix("models/")
    override val id = "gemini:$baseUrl#${this.model}"
    override val displayName = "$name (${this.model})"
    override val isLocal = false
    override val supportsGrammar = false

    override fun generate(request: GenerateRequest): Flow<GenerateEvent> = callbackFlow {
        val system = request.messages.filter { it.role == Role.SYSTEM }.joinToString("\n\n") { it.content }
        val body = buildJsonObject {
            putJsonArray("contents") {
                for (m in request.messages) if (m.role != Role.SYSTEM) addJsonObject {
                    put("role", if (m.role == Role.ASSISTANT) "model" else "user")
                    putJsonArray("parts") { addJsonObject { put("text", m.content) } }
                }
            }
            if (system.isNotBlank()) putJsonObject("systemInstruction") { putJsonArray("parts") { addJsonObject { put("text", system) } } }
            putJsonObject("generationConfig") {
                // 2.5 及以后的模型会先思考，思考也占输出额度
                put("maxOutputTokens", maxOf(request.maxTokens, 4096))
                request.temperature?.let { put("temperature", it) }
                if (request.expectJson) put("responseMimeType", "application/json")
            }
        }
        val url = CloudHttp.join(baseUrl, "models/$model:streamGenerateContent").let { it + (if ('?' in it) "&" else "?") + "alt=sse" }
        val req = Request.Builder()
            .url(url)
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .header("Accept", "text/event-stream")
            .applyAuth(authHeader, apiKey, extraHeaders)
            .build()
        var finished = false
        var stop = StopKind.END
        var tokens: Int? = null
        val listener = object : EventSourceListener() {
            override fun onEvent(eventSource: EventSource, id: String?, type: String?, data: String) {
                val obj = runCatching { AppJson.parseToJsonElement(data).jsonObject }.getOrNull() ?: return
                (obj["promptFeedback"] as? JsonObject)?.get("blockReason")?.jsonPrimitive?.contentOrNull?.let { stop = StopKind.REFUSAL }
                val cand = obj["candidates"]?.jsonArray?.firstOrNull()?.jsonObject
                (cand?.get("content") as? JsonObject)?.get("parts")?.jsonArray?.forEach { part ->
                    val p = part.jsonObject
                    if (p["thought"]?.jsonPrimitive?.booleanOrNull == true) return@forEach
                    p["text"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotEmpty() }?.let { trySend(GenerateEvent.Token(it)) }
                }
                cand?.get("finishReason")?.jsonPrimitive?.contentOrNull?.let { r ->
                    stop = when (r) {
                        "MAX_TOKENS" -> StopKind.MAX_TOKENS
                        "SAFETY", "RECITATION", "BLOCKLIST", "PROHIBITED_CONTENT", "SPII", "IMAGE_SAFETY" -> StopKind.REFUSAL
                        else -> StopKind.END
                    }
                }
                (obj["usageMetadata"] as? JsonObject)?.get("candidatesTokenCount")?.jsonPrimitive?.intOrNull?.let { tokens = it }
            }

            override fun onClosed(eventSource: EventSource) {
                if (finished) return
                finished = true
                trySend(GenerateEvent.Done(stop, tokens))
                close()
            }

            override fun onFailure(eventSource: EventSource, t: Throwable?, response: Response?) {
                if (finished) return
                finished = true
                val code = response?.code
                val kind = when {
                    code == 401 || code == 403 -> FailureKind.AUTH
                    code == 400 && runCatching { response?.peekBody(2048)?.string() }.getOrNull()?.contains("API_KEY_INVALID") == true -> FailureKind.AUTH
                    code == 429 -> FailureKind.RATE_LIMIT
                    code != null && code >= 500 -> FailureKind.SERVER
                    t is java.io.IOException -> FailureKind.NETWORK
                    else -> FailureKind.OTHER
                }
                val msg = runCatching { response?.body?.string() }.getOrNull()?.take(300) ?: t?.message ?: "HTTP $code"
                trySend(GenerateEvent.Failure(kind, msg))
                close()
            }
        }
        val source = EventSources.createFactory(http).newEventSource(req, listener)
        awaitClose { source.cancel() }
    }
}
