package dev.aidict.model

import kotlinx.serialization.Serializable

/**
 * 统一词条模型。所有离线词库包和在线来源都归一成这个结构；
 * 词库包里存的就是它的 JSON（压缩后）。字段名保持简短稳定，改动需同步 tools/packbuilder。
 */
@Serializable
data class Entry(
    /** 词头原文，例如 "Haus"、"gehen"、"房子"。 */
    val headword: String,
    /** 词头所属语言（ISO 639-1，没有则 639-3），见 [Languages]。 */
    val lang: String,
    /** 释义所用语言，例如德英词典是 "en"，德德词典是 "de"。 */
    val glossLang: String,
    /** 归一后的词性：noun/verb/adj/adv/pron/prep/conj/intj/num/det/particle/phrase/name/affix/char/other。 */
    val pos: String? = null,
    /** 名词性别：m/f/n/c 等（德、法、西、俄……）。 */
    val gender: String? = null,
    val pronunciations: List<Pronunciation> = emptyList(),
    val senses: List<Sense> = emptyList(),
    /** 屈折形式（变位、变格、复数……），tags 用 wiktextract 风格，如 ["plural","nominative"]。 */
    val forms: List<Form> = emptyList(),
    val etymology: String? = null,
    val synonyms: List<String> = emptyList(),
    val antonyms: List<String> = emptyList(),
    val derived: List<String> = emptyList(),
    val related: List<String> = emptyList(),
    /** 翻译表：该词（或某义项）在其他语言中的对应词，用于直译和中转。 */
    val translations: List<Translation> = emptyList(),
    /** 附加标签：考试（"exam:cet4"）、柯林斯星级（"collins:3"）、词频排名（"freq:1200"）、"oxford3000" 等。 */
    val tags: List<String> = emptyList(),
    /** 词库包里不存这一项，读取时由包的 meta 填入。 */
    val source: SourceRef = SourceRef.UNKNOWN,
)

@Serializable
data class Sense(
    /** 释义文本，语言为 [Entry.glossLang]。 */
    val glosses: List<String>,
    /** 义项标签：领域、语域、语法信息，如 "colloquial"、"transitive"。 */
    val tags: List<String> = emptyList(),
    val examples: List<Example> = emptyList(),
    val synonyms: List<String> = emptyList(),
    val antonyms: List<String> = emptyList(),
    /** 若此义项是“某词的某种形式”，这里是原形（form-of / alt-of）。 */
    val formOf: List<String> = emptyList(),
)

@Serializable
data class Example(
    val text: String,
    val translation: String? = null,
    val translationLang: String? = null,
    /** 例句出处（作品/语料名），不是数据源。 */
    val ref: String? = null,
)

@Serializable
data class Pronunciation(
    val ipa: String? = null,
    val audioUrl: String? = null,
    /** 地区/口音："US"、"UK"、"Austria"……；拼音、注音等转写也放这里（region = "pinyin"）。 */
    val region: String? = null,
)

@Serializable
data class Form(
    val form: String,
    val tags: List<String> = emptyList(),
)

@Serializable
data class Translation(
    val lang: String,
    val term: String,
    /** 对应的义项提示（来自翻译表的分组标题）。 */
    val sense: String? = null,
    val roman: String? = null,
)

/** 数据来源与许可证。界面必须显示，满足 CC BY-SA / GPL 等署名要求。 */
@Serializable
data class SourceRef(
    val id: String,
    val name: String,
    val license: String,
    val url: String? = null,
) {
    companion object {
        val UNKNOWN = SourceRef(id = "unknown", name = "Unknown", license = "")
        val AI = SourceRef(id = "ai", name = "AI", license = "")
    }
}
