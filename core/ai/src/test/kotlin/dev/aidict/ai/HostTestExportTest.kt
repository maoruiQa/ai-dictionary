package dev.aidict.ai

import java.io.File
import kotlin.test.Test

/**
 * 把真实的提示词和 GBNF 语法导出到 build/llama-hosttest/，供 core/llama/hosttest 用本地小模型
 * 跑一遍原生推理（同一份 C++ 推理代码），验证聊天模板、关闭思考模式和语法约束。
 */
class HostTestExportTest {
    @Test
    fun exportPromptsAndGrammars() {
        val dir = File(System.getProperty("user.dir"), "build/llama-hosttest").apply { mkdirs() }
        val choose = GroundedContext.of(
            headword = "Bank", sourceLang = "de", targetLang = "zh",
            senses = listOf(
                GroundedContext.SenseRef("S1", "noun", "en", "bench (long seat)", "Wiktionary"),
                GroundedContext.SenseRef("S2", "noun", "en", "bank (financial institution)", "Wiktionary"),
            ),
            candidates = listOf(
                GroundedContext.CandidateRef("T1", "长椅", "Wiktionary", "bench"),
                GroundedContext.CandidateRef("T2", "银行", "Wiktionary", "financial institution"),
            ),
            forms = setOf("Banken", "Bänke"),
            context = "Ich habe Geld von der Bank abgehoben.",
        )
        File(dir, "choose.system.txt").writeText(Prompts.chooseSystem("zh"))
        File(dir, "choose.user.txt").writeText(Prompts.chooseUser(choose))
        File(dir, "choose.gbnf").writeText(Gbnf.choice(choose))

        val explain = GroundedContext.of(
            headword = "Haus", sourceLang = "de", targetLang = "zh",
            senses = listOf(
                GroundedContext.SenseRef("S1", "noun", "en", "house, building", "Wiktionary"),
                GroundedContext.SenseRef("S2", "noun", "en", "home (in various phrases)", "Wiktionary"),
                GroundedContext.SenseRef("S3", "noun", "zh", "房子、住房", "中文维基词典"),
            ),
            candidates = listOf(
                GroundedContext.CandidateRef("T1", "房子", "zh.wiktionary", null),
                GroundedContext.CandidateRef("T2", "房屋", "en.wiktionary", null),
                GroundedContext.CandidateRef("T3", "家", "en.wiktionary", "home"),
            ),
            forms = setOf("Hauses", "Häuser", "Häusern"),
        )
        File(dir, "explain.system.txt").writeText(Prompts.explainSystem("zh"))
        File(dir, "explain.user.txt").writeText(Prompts.explainUser(explain))
        File(dir, "explain.gbnf").writeText(Gbnf.explanation(explain))
    }
}
