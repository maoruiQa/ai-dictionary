package dev.aidict.dict.inflection

import dev.aidict.model.Entry

/** 英语：和欧路一样只列词形变化（复数、三单、现在分词、过去式、过去分词、比较级、最高级），不规则的标红。 */
internal object EnglishInflection {
    // 欧路只列标准形式：方言、戏谑、古旧、俚语等变体不进摘要
    private val NOISE = setOf("archaic", "obsolete", "nonstandard", "dialectal", "rare", "alternative", "Northumbria",
        "subjunctive", "imperative", "multiword-construction", "humorous", "slang", "poetic", "dated", "uncommon",
        "proscribed", "misspelling", "pronunciation-spelling", "informal", "colloquial", "nonce-word")

    fun build(e: Entry): InflectionView? {
        val ix = FormIndex(e.forms)
        if (ix.isEmpty) return null
        val w = e.headword
        val pos = e.pos
        fun item(label: String, forms: List<String>, regular: Set<String>) =
            forms.takeIf { it.isNotEmpty() }?.let { SummaryItem(label, it.joinToString(" / "), it.any { f -> f !in regular }) }

        val items = buildList {
            if (pos == null || pos == "noun") item("en.plural", ix.all("plural", without = NOISE), EnglishRegular.s(w))?.let(::add)
            if (pos == null || pos == "verb") {
                item("en.third", ix.all("third-person", "singular", "present", without = NOISE), EnglishRegular.s(w))?.let(::add)
                item("en.ing", ix.all("participle", "present", without = NOISE), EnglishRegular.ing(w))?.let(::add)
                item("en.past", ix.all("past", without = NOISE + "participle"), EnglishRegular.ed(w))?.let(::add)
                item("en.pp", ix.all("participle", "past", without = NOISE), EnglishRegular.ed(w))?.let(::add)
            }
            if (pos == null || pos == "adj" || pos == "adv") {
                item("sum.comparative", ix.all("comparative", without = NOISE), EnglishRegular.er(w))?.let(::add)
                item("sum.superlative", ix.all("superlative", without = NOISE), EnglishRegular.est(w))?.let(::add)
            }
        }
        return InflectionView(summary = items)
    }
}

/** 英语规则变化（宽松：词尾 e、辅音 + y、辅音双写都算规则）。 */
internal object EnglishRegular {
    private const val VOWELS = "aeiou"
    private fun consonantY(w: String) = w.length > 1 && w.endsWith("y") && w[w.length - 2] !in VOWELS
    private fun doubled(w: String) = if (w.isNotEmpty() && w.last() !in VOWELS && w.last() !in "wxy") w + w.last() else w

    fun s(w: String): Set<String> = buildSet {
        add(w + "s"); add(w + "es")
        if (consonantY(w)) add(w.dropLast(1) + "ies")
    }

    fun ed(w: String): Set<String> = buildSet {
        add(w + "ed"); add(doubled(w) + "ed")
        if (w.endsWith("e")) add(w + "d")
        if (consonantY(w)) add(w.dropLast(1) + "ied")
        if (w.endsWith("c")) add(w + "ked")
    }

    fun ing(w: String): Set<String> = buildSet {
        add(w + "ing"); add(doubled(w) + "ing")
        if (w.endsWith("e")) add(w.dropLast(1) + "ing")
        if (w.endsWith("ie")) add(w.dropLast(2) + "ying")
        if (w.endsWith("c")) add(w + "king")
    }

    fun er(w: String): Set<String> = buildSet {
        add(w + "er"); add(doubled(w) + "er"); add("more $w")
        if (w.endsWith("e")) add(w + "r")
        if (w.endsWith("y")) add(w.dropLast(1) + "ier")
    }

    fun est(w: String): Set<String> = buildSet {
        add(w + "est"); add(doubled(w) + "est"); add("most $w")
        if (w.endsWith("e")) add(w + "st")
        if (w.endsWith("y")) add(w.dropLast(1) + "iest")
    }
}
