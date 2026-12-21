package dev.aidict.ai

import dev.aidict.model.Entry
import dev.aidict.model.Languages
import dev.aidict.model.LookupResult
import dev.aidict.model.TranslationCandidate

/**
 * 把词典查询结果整理成 AI 的“唯一事实来源”上下文，并生成提示词。
 *
 * 约定：每个义项编号 S1、S2……；每个候选译词编号 T1、T2……。
 * AI 输出必须引用这些编号，[OutputValidator] 会逐条核对。
 */
class GroundedContext private constructor(
    val headword: String,
    val sourceLang: String,
    val targetLang: String,
    val senses: List<SenseRef>,
    val candidates: List<CandidateRef>,
    /** 该词的所有已知形式（原形 + 屈折形式），用于校验 AI 例句。 */
    val wordForms: Set<String>,
    val contextSentence: String?,
) {
    data class SenseRef(val id: String, val pos: String?, val glossLang: String, val gloss: String, val source: String)
    data class CandidateRef(val id: String, val term: String, val via: String, val senseHint: String?)

    val senseIds: Set<String> get() = senses.map { it.id }.toSet()

    /** 紧凑的纯文本上下文（比 JSON 省 token，小模型也读得懂）。 */
    fun render(): String = buildString {
        appendLine("WORD: $headword (${langName(sourceLang)})")
        contextSentence?.let { appendLine("CONTEXT SENTENCE: $it") }
        appendLine("DICTIONARY SENSES:")
        for (s in senses) {
            append(s.id).append(" [").append(s.pos ?: "-").append("] (").append(langName(s.glossLang)).append(") ")
            append(s.gloss).append("  — ").appendLine(s.source)
        }
        if (candidates.isNotEmpty()) {
            appendLine("DICTIONARY TRANSLATIONS INTO ${langName(targetLang).uppercase()}:")
            for (c in candidates) {
                append(c.id).append(' ').append(c.term)
                c.senseHint?.let { append(" (sense: ").append(it.take(60)).append(')') }
                append("  — ").appendLine(c.via)
            }
        }
        if (wordForms.size > 1) appendLine("KNOWN FORMS: " + wordForms.take(30).joinToString(", "))
    }

    companion object {
        private const val MAX_SENSES = 24
        private const val MAX_CANDIDATES = 20

        fun langName(code: String) = Languages.get(code)?.englishName ?: code

        fun from(result: LookupResult, uiLang: String, forms: Collection<String> = emptyList()): GroundedContext {
            val src = result.sourceLangs.firstOrNull() ?: result.query.sourceLang ?: "und"
            val hits = result.hits.filter { it.entry.lang == src }
            val head = hits.firstOrNull { it.entry.senses.any { s -> s.formOf.isEmpty() } }?.entry?.headword
                ?: result.query.text
            val senses = ArrayList<SenseRef>()
            for (h in hits) {
                for (s in h.entry.senses) {
                    if (s.formOf.isNotEmpty() && h.entry.senses.size > 1) continue
                    val gloss = s.glosses.joinToString("; ").take(220)
                    senses += SenseRef("S${senses.size + 1}", h.entry.pos, h.entry.glossLang, gloss, h.entry.source.name)
                    if (senses.size >= MAX_SENSES) break
                }
                if (senses.size >= MAX_SENSES) break
            }
            val cands = result.candidates.take(MAX_CANDIDATES).mapIndexed { i, c -> CandidateRef("T${i + 1}", c.term, via(c), c.senseHint) }
            val allForms = LinkedHashSet<String>()
            allForms += head
            hits.flatMap { it.entry.forms }.map { it.form }.filter { ' ' !in it }.forEach { allForms += it }
            allForms += forms
            return GroundedContext(head, src, result.query.targetLang, senses, cands, allForms, result.query.context)
        }

        private fun via(c: TranslationCandidate): String = c.chains.first().joinToString(" → ") { "${it.via.name}" } +
            if (c.support > 1) " (+${c.support - 1})" else ""

        /** 供测试：直接构造。 */
        fun of(
            headword: String, sourceLang: String, targetLang: String, senses: List<SenseRef>,
            candidates: List<CandidateRef>, forms: Set<String>, context: String? = null,
        ) = GroundedContext(headword, sourceLang, targetLang, senses, candidates, forms + headword, context)

        @Suppress("unused")
        private fun Entry.mainSenses() = senses.filter { it.formOf.isEmpty() }
    }
}

/** 提示词模板。输出统一为 JSON，便于校验；本地模型还会加 GBNF 约束。 */
object Prompts {
    fun explainSystem(uiLang: String) = """
You are the explanation layer of a dictionary app. The dictionary data below is the ONLY source of facts.
Rules:
- Write explanations in ${GroundedContext.langName(uiLang)}.
- Every sense you describe must cite the sense id(s) it is based on (e.g. "S2"). Do not invent senses.
- Translations you mention must be copied exactly from the DICTIONARY TRANSLATIONS list (cite T ids). If the list is empty, give no translations.
- Examples you write must use the word (any of its KNOWN FORMS). Mark them as your own; keep them short and natural.
- If the dictionary data is insufficient for something, say so instead of guessing.
- Output ONLY one JSON object, no markdown, matching:
{"summary": string, "senses": [{"ids": [string], "meaning": string, "translations": [string], "usage": string}], "notes": [string], "examples": [{"text": string, "translation": string}], "confusables": [{"word": string, "difference": string}], "mnemonic": string}
""".trimIndent()

    fun explainUser(ctx: GroundedContext) = ctx.render() + "\nExplain this word for a learner. JSON only."

    fun chooseSystem(uiLang: String) = """
You pick the best dictionary translation for a word as used in a context sentence.
Only choose from the numbered DICTIONARY TRANSLATIONS. Answer in ${GroundedContext.langName(uiLang)} for the reason.
Output ONLY JSON: {"choice": "<T id>", "sense": "<S id>", "reason": string}
""".trimIndent()

    fun chooseUser(ctx: GroundedContext) = ctx.render() + "\nWhich translation fits the CONTEXT SENTENCE best? JSON only."

    fun translateSystem(from: String, to: String) = """
Translate the user's text from ${GroundedContext.langName(from)} to ${GroundedContext.langName(to)}.
Keep meaning and register. Output only the translation, nothing else.
""".trimIndent()

    fun analyzeSentenceSystem(uiLang: String) = """
You are a grammar tutor. Analyse the sentence for a learner, in ${GroundedContext.langName(uiLang)}:
structure (subject, verb, objects, clauses), tense/mood/case where relevant, and any idioms.
Use the provided dictionary glosses for word meanings; do not invent meanings. Be concise.
""".trimIndent()

    fun correctionSystem(uiLang: String, lang: String) = """
You are a writing tutor for ${GroundedContext.langName(lang)}. You receive the learner's text and a list of issues
found by the LanguageTool grammar checker (authoritative). Explain each issue in ${GroundedContext.langName(uiLang)},
then give a corrected version. Do not change correct parts. Output ONLY JSON:
{"corrected": string, "issues": [{"original": string, "suggestion": string, "explanation": string, "source": "languagetool"|"ai"}], "overall": string}
Mark issues you found yourself (not in the LanguageTool list) with "source": "ai".
""".trimIndent()
}

/** GBNF 语法生成（llama.cpp），用于把小模型的输出限死在候选集合里。 */
object Gbnf {
    private fun lit(s: String): String = "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\""

    /** {"choice": "T1"|"T2"…, "sense": "S1"|…, "reason": "..."} */
    fun choice(ctx: GroundedContext): String {
        val ts = ctx.candidates.joinToString(" | ") { lit("\"" + it.id + "\"") }.ifEmpty { lit("\"none\"") }
        val ss = ctx.senses.joinToString(" | ") { lit("\"" + it.id + "\"") }.ifEmpty { lit("\"none\"") }
        return """
root ::= "{" ws "\"choice\":" ws tid "," ws "\"sense\":" ws sid "," ws "\"reason\":" ws str ws "}"
tid ::= $ts
sid ::= $ss
str ::= "\"" ( [^"\\\n] | "\\" ["\\/bfnrt] )* "\""
ws ::= [ \t\n]?
""".trimIndent()
    }

    /** 讲解输出的 JSON 结构；ids 只能是上下文里存在的 S 编号，translations 只能是候选词。 */
    fun explanation(ctx: GroundedContext): String {
        val sid = ctx.senses.joinToString(" | ") { lit("\"" + it.id + "\"") }.ifEmpty { lit("\"S0\"") }
        val term = ctx.candidates.joinToString(" | ") { lit("\"" + it.term.replace("\"", "") + "\"") }
        val trans = if (term.isEmpty()) "\"[\" ws \"]\"" else "\"[\" ws ( term ( \",\" ws term )* )? ws \"]\""
        return """
root ::= "{" ws "\"summary\":" ws str "," ws "\"senses\":" ws senses "," ws "\"notes\":" ws strs "," ws "\"examples\":" ws examples "," ws "\"confusables\":" ws confs "," ws "\"mnemonic\":" ws str ws "}"
senses ::= "[" ws sense ( "," ws sense )* ws "]"
sense ::= "{" ws "\"ids\":" ws "[" ws sid ( "," ws sid )* ws "]" "," ws "\"meaning\":" ws str "," ws "\"translations\":" ws trans "," ws "\"usage\":" ws str ws "}"
sid ::= $sid
trans ::= $trans
${if (term.isEmpty()) "" else "term ::= $term"}
examples ::= "[" ws ( example ( "," ws example )* )? ws "]"
example ::= "{" ws "\"text\":" ws str "," ws "\"translation\":" ws str ws "}"
confs ::= "[" ws ( conf ( "," ws conf )* )? ws "]"
conf ::= "{" ws "\"word\":" ws str "," ws "\"difference\":" ws str ws "}"
strs ::= "[" ws ( str ( "," ws str )* )? ws "]"
str ::= "\"" ( [^"\\\n] | "\\" ["\\/bfnrt] )* "\""
ws ::= [ \t\n]?
""".trimIndent()
    }
}
