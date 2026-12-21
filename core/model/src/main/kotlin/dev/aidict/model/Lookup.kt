package dev.aidict.model

/** 一次查词请求。 */
data class LookupQuery(
    val text: String,
    /** 用户指定的源语言；null 表示自动识别。 */
    val sourceLang: String? = null,
    /** 释义/目标语言。 */
    val targetLang: String,
    /** 可选语境句，供 AI 做义项消歧。 */
    val context: String? = null,
)

enum class MatchKind {
    /** 词头完全匹配（大小写/Unicode 归一后）。 */
    EXACT,
    /** 去掉变音符号后匹配（strasse → Straße）。 */
    FOLDED,
    /** 屈折形式还原到原形（ging → gehen）。 */
    LEMMA,
    /** 通过释义反查（house → Haus）。 */
    REVERSE,
    /** 通过翻译表反查。 */
    TRANSLATION,
}

/** 某个词库里命中的一条词条。 */
data class DictionaryHit(
    val entry: Entry,
    val packId: String,
    val match: MatchKind,
    /** match == LEMMA 时，用户输入的屈折形式及其语法标签。 */
    val inflectedFrom: String? = null,
    val inflectionTags: List<String> = emptyList(),
    /** 词条在词库包内的 id（-1 表示非词库来源，如在线 API）。 */
    val entryId: Long = -1,
)

/** 中转链路上的一步：从 [from]（语言 fromLang）经 [via] 数据源得到 [to]。 */
data class ChainStep(
    val from: String,
    val fromLang: String,
    val to: String,
    val toLang: String,
    val via: SourceRef,
)

/** 没有直接词典时，由翻译表或英语中转得到的目标语言候选词。 */
data class TranslationCandidate(
    val term: String,
    val lang: String,
    /** 支持这个候选的链路（可能多条）。 */
    val chains: List<List<ChainStep>>,
    /** 对应源词的哪个义项（若可知）。 */
    val senseHint: String? = null,
) {
    /** 支持度：独立链路越多越可信。 */
    val support: Int get() = chains.size
    val isDirect: Boolean get() = chains.any { it.size == 1 }
}

data class LookupResult(
    val query: LookupQuery,
    /** 识别出的词头语言（可能多个，例如 "gift" 同时是德语和英语）。 */
    val sourceLangs: List<String>,
    /** 直接显示的词典释义（事实层）。 */
    val hits: List<DictionaryHit>,
    /** 目标语言候选词（直译/翻译表/中转），供显示和 AI 受约束挑选。 */
    val candidates: List<TranslationCandidate>,
) {
    val isEmpty: Boolean get() = hits.isEmpty() && candidates.isEmpty()
}

/** 联想列表中的一项。 */
data class Suggestion(
    val text: String,
    val lang: String,
    val packId: String,
    val preview: String? = null,
)
