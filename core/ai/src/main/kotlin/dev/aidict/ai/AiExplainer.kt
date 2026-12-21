package dev.aidict.ai

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/** 讲解过程中的状态：先流式显示原文，结束后给出校验过的结构化结果。 */
sealed interface ExplainState {
    data class Streaming(val partialText: String) : ExplainState
    data class Ready(val explanation: AiExplanation, val rawText: String, val engine: String) : ExplainState
    data class Failed(val kind: FailureKind?, val message: String, val rawText: String = "") : ExplainState
    data object Refused : ExplainState
}

/** 把词典上下文交给引擎生成讲解，并做校验。 */
class AiExplainer(private val engine: LlmEngine) {

    fun explain(ctx: GroundedContext, uiLang: String): Flow<ExplainState> = flow {
        val req = GenerateRequest(
            messages = listOf(
                ChatMessage(Role.SYSTEM, Prompts.explainSystem(uiLang)),
                ChatMessage(Role.USER, Prompts.explainUser(ctx)),
            ),
            maxTokens = 1200,
            grammar = if (engine.supportsGrammar) Gbnf.explanation(ctx) else null,
            expectJson = true,
            effort = Effort.LOW,
            temperature = 0.3,
        )
        val sb = StringBuilder()
        engine.generate(req).collect { ev ->
            when (ev) {
                is GenerateEvent.Token -> {
                    sb.append(ev.text)
                    emit(ExplainState.Streaming(sb.toString()))
                }
                is GenerateEvent.Failure -> {
                    emit(ExplainState.Failed(ev.kind, ev.message, sb.toString()))
                    return@collect
                }
                is GenerateEvent.Done -> when (ev.stop) {
                    StopKind.REFUSAL -> emit(ExplainState.Refused)
                    else -> {
                        val raw = OutputValidator.parseExplanation(sb.toString())
                        if (raw == null) emit(ExplainState.Failed(null, "unparseable", sb.toString()))
                        else emit(ExplainState.Ready(OutputValidator.validate(raw, ctx), sb.toString(), engine.displayName))
                    }
                }
            }
        }
    }

    /** 语境消歧：AI 只能从候选里挑。 */
    suspend fun choose(ctx: GroundedContext, uiLang: String): AiChoice? {
        if (ctx.candidates.isEmpty()) return null
        val req = GenerateRequest(
            messages = listOf(ChatMessage(Role.SYSTEM, Prompts.chooseSystem(uiLang)), ChatMessage(Role.USER, Prompts.chooseUser(ctx))),
            maxTokens = 300,
            grammar = if (engine.supportsGrammar) Gbnf.choice(ctx) else null,
            expectJson = true,
            temperature = 0.0,
        )
        val sb = StringBuilder()
        engine.generate(req).collect { if (it is GenerateEvent.Token) sb.append(it.text) }
        return OutputValidator.parseChoice(sb.toString(), ctx)
    }
}
