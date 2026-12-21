package dev.aidict.dict.inflection

import dev.aidict.model.Entry
import dev.aidict.model.Form

/**
 * 一个词的变位/变格展示，对标欧路家族（德语助手、法语助手、西语助手、日语助手）：
 * 摘要行（主要形式，如 "ging · ist gegangen"）、标记（强变化、助动词 sein、可分动词…）和按时态/格排好的表格。
 *
 * 所有标题/标签都是 [InflectionLabels] 里的键（如 "de.praesens"），界面按语言翻译；不在表里的字符串
 * （人称代词 "ich"、"je"）原样显示。
 */
data class InflectionView(
    val summary: List<SummaryItem> = emptyList(),
    val badges: List<String> = emptyList(),
    val tables: List<InflectionTable> = emptyList(),
) {
    val isEmpty: Boolean get() = summary.isEmpty() && tables.isEmpty()
}

/** 摘要中的一项，如 label = "sum.preterite"、value = "ging"；irregular 时界面标红。 */
data class SummaryItem(val label: String, val value: String, val irregular: Boolean = false)

/** 一张表（如「直陈式」），下分若干组（如「现在时」「过去时」）。 */
data class InflectionTable(val title: String, val groups: List<FormGroup>)

/** 一组：可带列标题（如「单数」「复数」）；每行一个标签（人称或格）加若干单元格。 */
data class FormGroup(val title: String, val rows: List<FormRow>, val columns: List<String> = emptyList())

data class FormRow(val label: String, val cells: List<FormCell>)

/** irregular：与规则变化不同（界面标红，和欧路一样）。text 可能含多个变体，用 " / " 分隔。 */
data class FormCell(val text: String, val irregular: Boolean = false) {
    companion object {
        val EMPTY = FormCell("—")
        fun of(variants: List<String>, irregular: Boolean = false) =
            if (variants.isEmpty()) EMPTY else FormCell(variants.joinToString(" / "), irregular)
    }
}

/** 变位表入口：按语言选专门的生成器，没有的语言按标签通用分组。 */
object Inflections {
    fun build(entry: Entry): InflectionView? {
        // "ging" 这类词形词条（释义全是「某词的某种形式」）不出表：变位表挂在原形 gehen 上
        if (entry.senses.isNotEmpty() && entry.senses.all { it.formOf.isNotEmpty() }) return null
        val specific = when (entry.lang) {
            "de" -> GermanInflection.build(entry)
            "en" -> EnglishInflection.build(entry)
            "fr" -> FrenchInflection.build(entry)
            "es" -> SpanishInflection.build(entry)
            "ja" -> JapaneseInflection.build(entry)
            else -> null
        }
        return (specific ?: GenericInflection.build(entry))?.let(::prune)?.takeUnless { it.isEmpty }
    }

    /** 去掉整组都是空格子（—）的组和没有组的表：数据不全时不显示一堆横线。 */
    internal fun prune(view: InflectionView): InflectionView = view.copy(
        tables = view.tables.mapNotNull { t ->
            t.copy(groups = t.groups.filter { g -> g.rows.any { r -> r.cells.any { it != FormCell.EMPTY } } })
                .takeIf { it.groups.isNotEmpty() }
        },
    ).let { v -> if (v.tables.isEmpty() && v.summary.isEmpty()) v.copy(badges = emptyList()) else v }

    /** 同一个词在多个词库里都有时，选词形数据最全的那条来生成变位表。 */
    fun bestSource(candidates: List<Entry>): Entry? =
        candidates.maxByOrNull { it.forms.size * 4 + it.tags.size }
}

/** 按标签查词形。忽略模板/说明类伪词形（"avoir + past participle"、"no-table-tags"）。 */
internal class FormIndex(forms: List<Form>) {
    private val list: List<Form> = forms.filter { f ->
        val t = f.form.trim()
        t.isNotEmpty() && " + " !in t && t != "—" && t != "-" && f.tags.none { it in PSEUDO }
    }

    val isEmpty: Boolean get() = list.isEmpty()

    /** 同时带有全部 [tags]、且不带 [without] 中任何标签的词形（去重、保持原顺序）。 */
    fun all(vararg tags: String, without: Set<String> = emptySet()): List<String> =
        list.asSequence()
            .filter { f -> tags.all { it in f.tags } && f.tags.none { it in without } }
            .map { it.form.trim() }
            .distinct()
            .toList()

    fun first(vararg tags: String, without: Set<String> = emptySet()): String? = all(*tags, without = without).firstOrNull()

    fun forms(): List<Form> = list

    companion object {
        val PSEUDO = setOf("table-tags", "inflection-template", "class", "auxiliary", "romanization",
            "error-unrecognized-form", "combined-form", "canonical")
    }
}

/** 六个人称槽位（第一/二/三人称 × 单/复数），各语言的变位表共用。 */
internal val PERSON_SLOTS: List<Pair<String, String>> = listOf(
    "first-person" to "singular", "second-person" to "singular", "third-person" to "singular",
    "first-person" to "plural", "second-person" to "plural", "third-person" to "plural",
)

internal fun Entry.tagValues(prefix: String): List<String> =
    tags.filter { it.startsWith("$prefix:") }.map { it.substringAfter(':') }

/** "kommen an" + "Sie" → "kommen Sie an"：在第一个词后插入。 */
internal fun insertAfterFirstWord(form: String, word: String): String {
    val i = form.indexOf(' ')
    return if (i < 0) "$form $word" else form.substring(0, i) + " " + word + form.substring(i)
}
