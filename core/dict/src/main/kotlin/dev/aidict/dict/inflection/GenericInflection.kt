package dev.aidict.dict.inflection

import dev.aidict.model.Entry
import dev.aidict.model.Form

/**
 * 没有专门生成器的语言（俄、意、葡、韩等）：按维基词典标签分组。
 * 名词/形容词：行 = 格，列 = 数（及性）；动词：组 = 语气 + 时态，行 = 人称。
 */
internal object GenericInflection {
    private val PERSONS = setOf("first-person", "second-person", "third-person")
    private val NUMBERS = listOf("singular", "plural", "dual")
    private val GENDERS = listOf("masculine", "feminine", "neuter")
    private val CASES = listOf("nominative", "genitive", "dative", "accusative", "instrumental", "prepositional",
        "locative", "vocative", "ablative", "partitive", "essive", "translative", "illative", "inessive",
        "elative", "allative", "adessive", "comitative", "oblique")
    private val SKIP = setOf("multiword-construction", "alternative", "archaic", "obsolete", "rare", "dialectal",
        "nonstandard", "colloquial", "romanization", "includes-article")

    fun build(e: Entry): InflectionView? {
        val forms = FormIndex(e.forms).forms().filter { f -> f.tags.none { it in SKIP } }
        if (forms.isEmpty()) return null
        val nominal = forms.filter { f -> f.tags.any { it in CASES } }
        val tables = mutableListOf<InflectionTable>()
        if (nominal.size >= 4) tables += caseTable(nominal)
        val verbal = forms.filter { f -> f.tags.none { it in CASES } }
        val groups = verbal.groupBy { f -> groupKey(f) }.filterKeys { it.isNotEmpty() }
        if (groups.isNotEmpty()) {
            tables += InflectionTable("gen.forms", groups.map { (key, fs) ->
                FormGroup(
                    key.joinToString(" · ") { "tag.$it" },
                    fs.groupBy { personLabel(it) }.map { (label, xs) -> FormRow(label, listOf(FormCell.of(xs.map { it.form }.distinct()))) },
                )
            }.take(40))
        }
        val loose = verbal.filter { groupKey(it).isEmpty() }.map { it.form }.distinct()
        val summary = loose.take(4).map { SummaryItem("gen.form", it) }
        return InflectionView(summary, emptyList(), tables)
    }

    private fun caseTable(nominal: List<Form>): InflectionTable {
        val cols = buildList {
            val genders = GENDERS.filter { g -> nominal.any { g in it.tags } }
            if (genders.size >= 2) {
                addAll(genders); if (nominal.any { "plural" in it.tags }) add("plural")
            } else {
                addAll(NUMBERS.filter { n -> nominal.any { n in it.tags } })
            }
        }.ifEmpty { listOf("") }
        val cases = CASES.filter { c -> nominal.any { c in it.tags } }
        val rows = cases.map { c ->
            FormRow("tag.$c", cols.map { col ->
                val xs = nominal.filter { c in it.tags && (col.isEmpty() || col in it.tags) }
                FormCell.of(xs.map { it.form }.distinct())
            })
        }
        return InflectionTable("gen.decl", listOf(FormGroup("gen.decl", rows, cols.filter { it.isNotEmpty() }.map { "tag.$it" })))
    }

    /** 组键：去掉人称、数、性之后剩下的语法标签（如 indicative, present）。 */
    private fun groupKey(f: Form): List<String> =
        f.tags.filter { it !in PERSONS && it !in NUMBERS && it !in GENDERS }.sorted()

    private fun personLabel(f: Form): String {
        val p = f.tags.firstOrNull { it in PERSONS }
        val n = f.tags.firstOrNull { it in NUMBERS }
        return when {
            p != null && n != null -> "pn.${p.first()}${if (n == "singular") "sg" else "pl"}"
            p != null -> "pn.${p.first()}"
            n != null -> "tag.$n"
            else -> "gen.form"
        }
    }
}
