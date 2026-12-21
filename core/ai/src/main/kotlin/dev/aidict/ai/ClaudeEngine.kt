package dev.aidict.ai

import com.anthropic.client.AnthropicClient
import com.anthropic.client.okhttp.AnthropicOkHttpClient
import com.anthropic.errors.AnthropicServiceException
import com.anthropic.errors.PermissionDeniedException
import com.anthropic.errors.RateLimitException
import com.anthropic.errors.UnauthorizedException
import com.anthropic.models.beta.AnthropicBeta
import com.anthropic.models.beta.messages.BetaOutputConfig
import com.anthropic.models.beta.messages.BetaStopReason
import com.anthropic.models.messages.MessageCreateParams
import com.anthropic.models.messages.StopReason
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.time.Duration
import java.util.concurrent.atomic.AtomicBoolean
import com.anthropic.models.beta.messages.MessageCreateParams as BetaMessageCreateParams

/**
 * Anthropic Messages 协议（官方 anthropic-java SDK）。
 *
 * - 官方地址（api.anthropic.com）：走 beta messages 接口，按模型开启 effort 和服务端拒答回退（server-side fallbacks）。
 * - 其他地址（DeepSeek / Kimi / 智谱等的 Anthropic 兼容接口、自建代理）：走标准 messages 接口，
 *   不发送这些官方专有参数，否则兼容服务可能直接拒绝请求。
 */
class ClaudeEngine(
    apiKey: String,
    val model: String = DEFAULT_MODEL,
    baseUrl: String? = null,
    name: String? = null,
    authHeader: String = "x-api-key",
    extraHeaders: Map<String, String> = emptyMap(),
) : LlmEngine {
    private val official = CloudHttp.isOfficialAnthropic(baseUrl.orEmpty())
    private val insecure = insecureReason(baseUrl)
    override val id = "anthropic:${baseUrl.orEmpty()}#$model"
    override val displayName = if (name.isNullOrBlank()) "Claude ($model)" else "$name ($model)"
    override val isLocal = false
    override val supportsGrammar = false

    private val client: AnthropicClient = buildClient(apiKey, baseUrl, authHeader, extraHeaders)

    override fun generate(request: GenerateRequest): Flow<GenerateEvent> = callbackFlow {
        val cancelled = AtomicBoolean(false)
        if (insecure != null) {
            trySend(GenerateEvent.Failure(FailureKind.OTHER, insecure))
            close()
            return@callbackFlow
        }
        val system = request.messages.filter { it.role == Role.SYSTEM }.joinToString("\n\n") { it.content }
        var stop = StopKind.END
        var outputTokens: Int? = null
        // 发起请求（同步，失败直接报错），返回「逐个事件处理」和「关闭流」两个动作
        val (iterate, closeStream) = try {
            if (official) {
                val stream = client.beta().messages().createStreaming(betaParams(request, system))
                val run: () -> Unit = {
                    for (event in stream) {
                        if (cancelled.get()) break
                        event.contentBlockDelta().ifPresent { d -> d.delta().text().ifPresent { t -> trySend(GenerateEvent.Token(t.text())) } }
                        event.messageDelta().ifPresent { md ->
                            md.delta().stopReason().ifPresent { r ->
                                stop = when (r) {
                                    BetaStopReason.MAX_TOKENS, BetaStopReason.MODEL_CONTEXT_WINDOW_EXCEEDED -> StopKind.MAX_TOKENS
                                    BetaStopReason.REFUSAL -> StopKind.REFUSAL
                                    else -> StopKind.END
                                }
                            }
                            outputTokens = md.usage().outputTokens().toInt()
                        }
                    }
                }
                run to { runCatching { stream.close() }; Unit }
            } else {
                val stream = client.messages().createStreaming(params(request, system))
                val filter = ThinkFilter()
                val run: () -> Unit = {
                    for (event in stream) {
                        if (cancelled.get()) break
                        event.contentBlockDelta().ifPresent { d ->
                            d.delta().text().ifPresent { t -> filter.feed(t.text()).takeIf { it.isNotEmpty() }?.let { trySend(GenerateEvent.Token(it)) } }
                        }
                        event.messageDelta().ifPresent { md ->
                            md.delta().stopReason().ifPresent { r ->
                                stop = when (r) {
                                    StopReason.MAX_TOKENS, StopReason.MODEL_CONTEXT_WINDOW_EXCEEDED -> StopKind.MAX_TOKENS
                                    StopReason.REFUSAL -> StopKind.REFUSAL
                                    else -> StopKind.END
                                }
                            }
                            outputTokens = md.usage().outputTokens().toInt()
                        }
                    }
                    filter.flush().takeIf { it.isNotEmpty() }?.let { trySend(GenerateEvent.Token(it)) }
                }
                run to { runCatching { stream.close() }; Unit }
            }
        } catch (e: Exception) {
            trySend(GenerateEvent.Failure(classify(e), e.message ?: e.toString()))
            close()
            return@callbackFlow
        }
        val job = launch(Dispatchers.IO) {
            try {
                iterate()
                trySend(GenerateEvent.Done(if (cancelled.get()) StopKind.CANCELLED else stop, outputTokens))
            } catch (e: Exception) {
                if (!cancelled.get()) trySend(GenerateEvent.Failure(classify(e), e.message ?: e.toString()))
            } finally {
                closeStream()
                close()
            }
        }
        awaitClose {
            cancelled.set(true)
            closeStream()
            job.cancel()
        }
    }.flowOn(Dispatchers.IO)

    private fun betaParams(request: GenerateRequest, system: String): BetaMessageCreateParams {
        val b = BetaMessageCreateParams.builder()
            .model(model)
            // 新模型默认开启思考，思考也计入 max_tokens，所以给足余量
            .maxTokens(maxOf(request.maxTokens, 4000).toLong())
        if (supportsEffort(model)) b.outputConfig(BetaOutputConfig.builder().effort(effortOf(request.effort)).build())
        if (supportsFallbacks(model)) b.fallbacksDefault().addBeta(AnthropicBeta.SERVER_SIDE_FALLBACK_2026_07_01)
        if (system.isNotBlank()) b.system(system)
        for (m in request.messages) when (m.role) {
            Role.USER -> b.addUserMessage(m.content)
            Role.ASSISTANT -> b.addAssistantMessage(m.content)
            Role.SYSTEM -> Unit
        }
        return b.build()
    }

    private fun params(request: GenerateRequest, system: String): MessageCreateParams {
        val b = MessageCreateParams.builder()
            .model(model)
            .maxTokens(maxOf(request.maxTokens, 4000).toLong())
        if (system.isNotBlank()) b.system(system)
        for (m in request.messages) when (m.role) {
            Role.USER -> b.addUserMessage(m.content)
            Role.ASSISTANT -> b.addAssistantMessage(m.content)
            Role.SYSTEM -> Unit
        }
        return b.build()
    }

    private fun effortOf(e: Effort) = when (e) {
        Effort.LOW -> BetaOutputConfig.Effort.LOW
        Effort.MEDIUM -> BetaOutputConfig.Effort.MEDIUM
        Effort.HIGH -> BetaOutputConfig.Effort.HIGH
    }

    private fun classify(e: Throwable): FailureKind = when (e) {
        is UnauthorizedException, is PermissionDeniedException -> FailureKind.AUTH
        is RateLimitException -> FailureKind.RATE_LIMIT
        is AnthropicServiceException -> FailureKind.SERVER
        is java.io.IOException -> FailureKind.NETWORK
        else -> if (e.cause is java.io.IOException) FailureKind.NETWORK else FailureKind.OTHER
    }

    companion object {
        const val DEFAULT_MODEL = "claude-opus-5-5"
        val MODELS = listOf("claude-opus-5-5", "claude-sonnet-5-5", "claude-haiku-5-5")

        /** effort 参数：Opus 4.5 起、Sonnet 4.6 起、Haiku 5.5 起支持；更早的模型会报 400。 */
        private val EFFORT_PREFIXES = listOf(
            "claude-opus-4-5", "claude-opus-4-6", "claude-opus-4-7", "claude-opus-4-8", "claude-sonnet-4-6",
            "claude-opus-5", "claude-sonnet-5", "claude-haiku-5", "claude-fable-5", "claude-mythos-5",
        )

        /** 支持服务端拒答回退（fallbacks: "default"）的模型。 */
        private val FALLBACK_MODELS = setOf("claude-fable-5-2", "claude-fable-5-1", "claude-opus-5-5", "claude-opus-5", "claude-sonnet-5-5")

        fun supportsEffort(model: String) = EFFORT_PREFIXES.any { model.startsWith(it) }
        fun supportsFallbacks(model: String) = model in FALLBACK_MODELS

        private fun buildClient(apiKey: String, baseUrl: String?, authHeader: String, extraHeaders: Map<String, String>): AnthropicClient =
            AnthropicOkHttpClient.builder()
                .apply {
                    val key = apiKey.ifBlank { "none" }
                    // SDK 3.x 在请求里既没有 X-Api-Key 也没有 Authorization 时，会把凭据当作 "Authorization: Bearer" 发出；
                    // 非官方地址上 apiKey() 不会自动变成 X-Api-Key，所以这里显式写上请求头。
                    when {
                        authHeader.equals("Authorization", ignoreCase = true) -> authToken(key)
                        authHeader.equals("x-api-key", ignoreCase = true) -> { apiKey(key); putHeader("X-Api-Key", key) }
                        else -> { apiKey(key); putHeader("X-Api-Key", key); putHeader(authHeader, key) }
                    }
                    if (!baseUrl.isNullOrBlank()) baseUrl(baseUrl.trim().trimEnd('/'))
                    extraHeaders.forEach { (k, v) -> if (k.isNotBlank()) putHeader(k.trim(), v.trim()) }
                }
                .timeout(Duration.ofMinutes(5))
                .build()

        /** SDK 用自己的 HTTP 客户端，这里补上和其他协议相同的规则：公网只能 https，http 仅限局域网。 */
        private fun insecureReason(baseUrl: String?): String? {
            val url = baseUrl?.trim()?.takeIf { it.startsWith("http://", ignoreCase = true) } ?: return null
            val host = runCatching { url.toHttpUrl().host }.getOrNull() ?: return "Invalid URL: $url"
            return if (dev.aidict.model.LocalAddress.isLocalOrLoopback(host)) null
            else "Plain http is only allowed on the local network; use https for $host"
        }

        fun listModels(apiKey: String, baseUrl: String?, authHeader: String, extraHeaders: Map<String, String>): List<String> {
            insecureReason(baseUrl)?.let { throw java.io.IOException(it) }
            val client = buildClient(apiKey, baseUrl, authHeader, extraHeaders)
            return client.models().list().autoPager().map { it.id() }
        }
    }
}
