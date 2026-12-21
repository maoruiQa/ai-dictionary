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
import com.anthropic.models.beta.messages.MessageCreateParams
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import java.time.Duration
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Claude（用户自带 API Key）。使用官方 anthropic-java SDK 的 beta messages 接口，
 * 以便开启服务端拒答回退（server-side fallbacks）。
 */
class ClaudeEngine(
    apiKey: String,
    val model: String = DEFAULT_MODEL,
    baseUrl: String? = null,
) : LlmEngine {
    override val id = "claude:$model"
    override val displayName = "Claude ($model)"
    override val isLocal = false
    override val supportsGrammar = false

    private val client: AnthropicClient = AnthropicOkHttpClient.builder()
        .apiKey(apiKey)
        .apply { if (!baseUrl.isNullOrBlank()) baseUrl(baseUrl) }
        .timeout(Duration.ofMinutes(5))
        .build()

    override fun generate(request: GenerateRequest): Flow<GenerateEvent> = callbackFlow {
        val cancelled = AtomicBoolean(false)
        val system = request.messages.filter { it.role == Role.SYSTEM }.joinToString("\n\n") { it.content }
        val builder = MessageCreateParams.builder()
            .model(model)
            .maxTokens(maxOf(request.maxTokens, 4000).toLong())
            .outputConfig(BetaOutputConfig.builder().effort(effortOf(request.effort)).build())
            .fallbacksDefault()
            .addBeta(AnthropicBeta.SERVER_SIDE_FALLBACK_2026_07_01)
        if (system.isNotBlank()) builder.system(system)
        for (m in request.messages) when (m.role) {
            Role.USER -> builder.addUserMessage(m.content)
            Role.ASSISTANT -> builder.addAssistantMessage(m.content)
            Role.SYSTEM -> Unit
        }
        val stream = try {
            client.beta().messages().createStreaming(builder.build())
        } catch (e: Exception) {
            trySend(GenerateEvent.Failure(classify(e), e.message ?: e.toString()))
            close()
            return@callbackFlow
        }
        val job = launch(Dispatchers.IO) {
            var stop = StopKind.END
            var outputTokens: Int? = null
            try {
                stream.stream().forEach { event ->
                    if (cancelled.get()) return@forEach
                    event.contentBlockDelta().ifPresent { d ->
                        d.delta().text().ifPresent { t -> trySend(GenerateEvent.Token(t.text())) }
                    }
                    event.messageDelta().ifPresent { md ->
                        md.delta().stopReason().ifPresent { r ->
                            stop = when (r) {
                                BetaStopReason.MAX_TOKENS -> StopKind.MAX_TOKENS
                                BetaStopReason.REFUSAL -> StopKind.REFUSAL
                                else -> StopKind.END
                            }
                        }
                        outputTokens = md.usage().outputTokens().toInt()
                    }
                }
                trySend(GenerateEvent.Done(if (cancelled.get()) StopKind.CANCELLED else stop, outputTokens))
            } catch (e: Exception) {
                if (!cancelled.get()) trySend(GenerateEvent.Failure(classify(e), e.message ?: e.toString()))
            } finally {
                runCatching { stream.close() }
                close()
            }
        }
        awaitClose {
            cancelled.set(true)
            runCatching { stream.close() }
            job.cancel()
        }
    }.flowOn(Dispatchers.IO)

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
    }
}
