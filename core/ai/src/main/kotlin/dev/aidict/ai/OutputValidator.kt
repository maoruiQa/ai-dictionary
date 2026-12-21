package dev.aidict.ai

import dev.aidict.model.AppJson
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import java.text.Normalizer
import java.util.Locale

/** 校验结论：界面用它显示 ✓ / 🤖 / ⚠ 标记。 */
enum class Verification {
    /** 与词典数据一致（译词在候选集中、义项引用存在）。 */
    VERIFIED,
    /** AI 生成的内容（例句、讲解），无法也无需对照词典，但通过了基本检查。 */
    AI_GENERATED,
    /** 与词典数据不符或无法核实：引用了不存在的义项、译词不在候选里、例句没用到该词…… */
    UNVERIFIED,
}

@Serializable
data class RawExplanation(
    val summary: String = "",
    val senses: List<RawSense> = emptyList(),
    val notes: List<String> = emptyList(),
    val examples: List<RawExample> = emptyList(),
    val confusables: List<RawConfusable> = emptyList(),
    val mnemonic: String = "",
)

@Serializable data class RawSense(val ids: List<String> = emptyList(), val meaning: String = "", val translations: List<String> = emptyList(), val usage: String = "")
@Serializable data class RawExample(val text: String = "", val translation: String = "")
@Serializable data class RawConfusable(val word: String = "", val difference: String = "")

data class Checked<T>(val value: T, val status: Verification, val problem: String? = null)

data class CheckedSense(
    val ids: List<String>,
    val meaning: String,
    val usage: String,
    val idStatus: Verification,
    val translations: List<Checked<String>>,
)

data class AiExplanation(
    val summary: String,
    val senses: List<CheckedSense>,
    val notes: List<String>,
    val examples: List<Checked<RawExample>>,
    val confusables: List<RawConfusable>,
    val mnemonic: String,
    /** 整体是否有不可信内容（界面顶部提示）。 */
    val hasUnverified: Boolean,
)

data class AiChoice(val candidateId: String?, val senseId: String?, val reason: String, val status: Verification)

/**
 * 对照 [GroundedContext] 校验 AI 输出。原则：AI 声称来自词典的东西必须能在词典里找到。
 */
object OutputValidator {

    fun parseExplanation(text: String): RawExplanation? {
        val json = extractJsonObject(text) ?: return null
        return runCatching { AppJson.decodeFromString(RawExplanation.serializer(), json) }.getOrNull()
    }

    fun validate(raw: RawExplanation, ctx: GroundedContext): AiExplanation {
        val ids = ctx.senseIds
        val candidateNorms = ctx.candidates.associateBy { key(it.term) }
        val senses = raw.senses.map { s ->
            val idOk = s.ids.isNotEmpty() && s.ids.all { it in ids }
            val trans = s.translations.filter { it.isNotBlank() }.map { t ->
                val stripped = t.substringBefore(" (").trim()
                when {
                    key(stripped) in candidateNorms -> Checked(stripped, Verification.VERIFIED)
                    // 也接受与目标语言释义原文一致的（直接双语词典的释义本身就是译文）
                    ctx.senses.any { it.glossLang == ctx.targetLang && key(it.gloss).contains(key(stripped)) } ->
                        Checked(stripped, Verification.VERIFIED)
                    else -> Checked(stripped, Verification.UNVERIFIED, "not in dictionary translations")
                }
            }
            CheckedSense(s.ids, s.meaning, s.usage, if (idOk) Verification.VERIFIED else Verification.UNVERIFIED, trans)
        }
        val examples = raw.examples.filter { it.text.isNotBlank() }.map { ex ->
            if (containsAnyForm(ex.text, ctx.wordForms, ctx.sourceLang)) Checked(ex, Verification.AI_GENERATED)
            else Checked(ex, Verification.UNVERIFIED, "example does not contain the word")
        }
        val unverified = senses.any { it.idStatus == Verification.UNVERIFIED || it.translations.any { t -> t.status == Verification.UNVERIFIED } } ||
            examples.any { it.status == Verification.UNVERIFIED }
        return AiExplanation(raw.summary, senses, raw.notes, examples, raw.confusables, raw.mnemonic, unverified)
    }

    fun parseChoice(text: String, ctx: GroundedContext): AiChoice? {
        val json = extractJsonObject(text) ?: return null
        val obj = runCatching { AppJson.parseToJsonElement(json).jsonObject }.getOrNull() ?: return null
        fun str(k: String) = (obj[k] as? kotlinx.serialization.json.JsonPrimitive)?.content
        val choice = str("choice")
        val sense = str("sense")
        val ok = choice != null && ctx.candidates.any { it.id == choice } && (sense == null || sense in ctx.senseIds || sense == "none")
        return AiChoice(choice, sense, str("reason") ?: "", if (ok) Verification.VERIFIED else Verification.UNVERIFIED)
    }

    /** 从模型输出中取出第一个完整 JSON 对象（容忍 ```json 包裹和前后废话）。 */
    fun extractJsonObject(text: String): String? {
        val start = text.indexOf('{')
        if (start < 0) return null
        var depth = 0
        var inStr = false
        var esc = false
        for (i in start until text.length) {
            val c = text[i]
            if (inStr) {
                when {
                    esc -> esc = false
                    c == '\\' -> esc = true
                    c == '"' -> inStr = false
                }
                continue
            }
            when (c) {
                '"' -> inStr = true
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return text.substring(start, i + 1)
                }
            }
        }
        return null
    }

    private fun key(s: String): String =
        Normalizer.normalize(s, Normalizer.Form.NFKC).lowercase(Locale.ROOT).trim().trimEnd('.', '。', '!', '！')

    /** 例句是否用到了这个词：有空格的语言按词边界匹配，中日泰按子串匹配。 */
    fun containsAnyForm(sentence: String, forms: Set<String>, lang: String): Boolean {
        val s = key(sentence)
        val noSpaces = lang in setOf("zh", "ja", "th")
        return forms.any { f ->
            val k = key(f)
            if (k.isEmpty()) false
            else if (noSpaces) s.contains(k)
            else Regex("(^|[^\\p{L}\\p{N}])" + Regex.escape(k) + "($|[^\\p{L}\\p{N}])").containsMatchIn(s)
        }
    }
}

/** 内部使用：JsonObject 的便捷判断。 */
internal fun JsonObject.has(key: String) = containsKey(key)
