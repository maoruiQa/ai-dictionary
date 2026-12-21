package dev.aidict.ai

import kotlinx.coroutines.flow.Flow

enum class Role { SYSTEM, USER, ASSISTANT }

data class ChatMessage(val role: Role, val content: String)

/** 云端推理深度（Claude 的 effort；OpenAI 兼容接口忽略）。 */
enum class Effort { LOW, MEDIUM, HIGH }

data class GenerateRequest(
    val messages: List<ChatMessage>,
    val maxTokens: Int = 1500,
    /** GBNF 语法，仅本地 llama.cpp 支持；云端靠提示词 + 事后校验。 */
    val grammar: String? = null,
    /** 期望 JSON 输出（云端 OpenAI 兼容接口会设置 response_format）。 */
    val expectJson: Boolean = false,
    val effort: Effort = Effort.LOW,
    val temperature: Double? = null,
)

sealed interface GenerateEvent {
    data class Token(val text: String) : GenerateEvent
    data class Done(val stop: StopKind, val outputTokens: Int? = null) : GenerateEvent
    data class Failure(val kind: FailureKind, val message: String) : GenerateEvent
}

enum class StopKind { END, MAX_TOKENS, REFUSAL, CANCELLED }

enum class FailureKind { NO_MODEL, AUTH, RATE_LIMIT, NETWORK, SERVER, OUT_OF_MEMORY, OTHER }

/** 一个可生成文本的引擎：本地 llama.cpp、Claude、OpenAI 兼容接口。 */
interface LlmEngine {
    val id: String
    val displayName: String
    val isLocal: Boolean
    val supportsGrammar: Boolean

    /** 冷流；收集时开始生成，取消收集即中止。 */
    fun generate(request: GenerateRequest): Flow<GenerateEvent>
}

/** 去掉 <think>…</think> 推理段（部分本地模型即使关闭思考也可能输出空标签）。流式处理。 */
class ThinkFilter {
    private var inThink = false
    private val buf = StringBuilder()

    fun feed(chunk: String): String {
        buf.append(chunk)
        val out = StringBuilder()
        while (true) {
            if (inThink) {
                val end = buf.indexOf("</think>")
                if (end < 0) {
                    // 保留可能被截断的结束标签前缀
                    val keep = minOf(buf.length, 7)
                    buf.delete(0, buf.length - keep)
                    return out.toString()
                }
                buf.delete(0, end + 8)
                inThink = false
            } else {
                val start = buf.indexOf("<think>")
                if (start < 0) {
                    val safe = buf.length - partialPrefix(buf, "<think>")
                    out.append(buf, 0, safe)
                    buf.delete(0, safe)
                    return out.toString()
                }
                out.append(buf, 0, start)
                buf.delete(0, start + 7)
                inThink = true
            }
        }
    }

    fun flush(): String = if (inThink) "" else buf.toString().also { buf.clear() }

    private fun partialPrefix(s: CharSequence, tag: String): Int {
        for (len in minOf(tag.length - 1, s.length) downTo 1) {
            if (s.subSequence(s.length - len, s.length) == tag.substring(0, len)) return len
        }
        return 0
    }
}
