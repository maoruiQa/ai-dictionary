package dev.aidict.dict.inflection

import dev.aidict.model.Entry

/**
 * 德语：动词全部时态（含复合时态与第一/第二虚拟式）、名词四格（定冠词/不定冠词）、形容词强/弱/混合变化。
 * 词库数据有的直接用；缺的复合时态由助动词 + 第二分词生成。不规则形式与弱变化规则比较后标红。
 */
internal object GermanInflection {
    private val PRON = listOf("ich", "du", "er/sie/es", "wir", "ihr", "sie/Sie")
    private val NOT_SIMPLE = setOf("multiword-construction")

    private val AUX_PRESENT = mapOf(
        "haben" to listOf("habe", "hast", "hat", "haben", "habt", "haben"),
        "sein" to listOf("bin", "bist", "ist", "sind", "seid", "sind"),
        "werden" to listOf("werde", "wirst", "wird", "werden", "werdet", "werden"),
    )
    private val AUX_PRETERITE = mapOf(
        "haben" to listOf("hatte", "hattest", "hatte", "hatten", "hattet", "hatten"),
        "sein" to listOf("war", "warst", "war", "waren", "wart", "waren"),
    )
    private val AUX_K1 = mapOf(
        "haben" to listOf("habe", "habest", "habe", "haben", "habet", "haben"),
        "sein" to listOf("sei", "seiest", "sei", "seien", "seiet", "seien"),
        "werden" to listOf("werde", "werdest", "werde", "werden", "werdet", "werden"),
    )
    private val AUX_K2 = mapOf(
        "haben" to listOf("hätte", "hättest", "hätte", "hätten", "hättet", "hätten"),
        "sein" to listOf("wäre", "wärest", "wäre", "wären", "wäret", "wären"),
        "werden" to listOf("würde", "würdest", "würde", "würden", "würdet", "würden"),
    )

    fun build(e: Entry): InflectionView? = when (e.pos) {
        "verb" -> verb(e)
        "noun" -> noun(e)
        "adj" -> adjective(e)
        else -> null
    }

    // ---------------------------------------------------------------------------------------------- verbs
    private fun verb(e: Entry): InflectionView? {
        val ix = FormIndex(e.forms)
        if (ix.isEmpty) return null
        val inf = e.headword
        val auxes = e.tagValues("aux").filter { it == "haben" || it == "sein" }.ifEmpty { listOf("haben") }
        val p2 = ix.all("participle", "past", without = NOT_SIMPLE)
        val p1 = ix.first("participle", "present", without = NOT_SIMPLE) ?: (inf + "d")

        fun simple(vararg tags: String, without: Set<String> = emptySet()) =
            PERSON_SLOTS.map { (p, n) -> ix.all(*tags, p, n, without = without + NOT_SIMPLE) }

        fun compound(vararg tags: String, without: Set<String> = emptySet()) =
            PERSON_SLOTS.map { (p, n) -> ix.all(*tags, p, n, without = without) }.takeIf { s -> s.any { it.isNotEmpty() } }

        var present = simple("indicative", "present", without = setOf("subjunctive"))
        if (present.all { it.isEmpty() }) present = simple("present", without = setOf("subjunctive", "imperative", "participle"))
        val preterite = simple("indicative", "preterite")
        val k1 = simple("subjunctive-i", without = setOf("future", "perfect", "pluperfect"))
        val k2 = simple("subjunctive-ii", without = setOf("future", "perfect", "pluperfect"))

        // 可分动词：现在时第三人称单数是两个词（"kommt an"）
        val sepPrefix = present.getOrNull(2)?.firstOrNull()?.takeIf { ' ' in it }?.substringAfterLast(' ')
        val part2 = p2.firstOrNull()
        val none = PERSON_SLOTS.map { emptyList<String>() }

        // 复合时态：词库有就用，没有就由助动词变位 + 第二分词（或不定式）生成
        fun gen(paradigm: Map<String, List<String>>): List<List<String>> =
            if (part2 == null) none
            else PERSON_SLOTS.indices.map { i -> auxes.mapNotNull { a -> paradigm[a]?.get(i)?.let { "$it $part2" } } }

        fun withWerden(paradigm: Map<String, List<String>>, perfect: Boolean): List<List<String>> {
            val tail = if (perfect) (part2?.let { "$it ${auxes.first()}" } ?: return none) else inf
            return PERSON_SLOTS.indices.map { i -> listOf("${paradigm.getValue("werden")[i]} $tail") }
        }

        val perfekt = compound("indicative", "perfect") ?: gen(AUX_PRESENT)
        val plusquam = compound("indicative", "pluperfect") ?: gen(AUX_PRETERITE)
        val futur1 = compound("indicative", "future-i") ?: withWerden(AUX_PRESENT, false)
        val futur2 = compound("indicative", "future-ii") ?: withWerden(AUX_PRESENT, true)
        val k1Perf = compound("perfect", "subjunctive", without = setOf("subjunctive-ii", "pluperfect")) ?: gen(AUX_K1)
        val k1Fut1 = compound("future-i", "subjunctive-i") ?: withWerden(AUX_K1, false)
        val k1Fut2 = compound("future-ii", "subjunctive-i") ?: withWerden(AUX_K1, true)
        val k2Plusq = compound("pluperfect", "subjunctive") ?: gen(AUX_K2)
        val k2Fut1 = compound("future-i", "subjunctive-ii") ?: withWerden(AUX_K2, false)
        val k2Fut2 = compound("future-ii", "subjunctive-ii") ?: withWerden(AUX_K2, true)

        val reg = GermanRegular(inf, sepPrefix)
        fun group(title: String, slots: List<List<String>>, regular: List<Set<String>>? = null) = FormGroup(
            title,
            PRON.indices.map { i ->
                val v = slots.getOrElse(i) { emptyList() }
                FormRow(PRON[i], listOf(FormCell.of(v, irregular = regular != null && v.any { it !in regular[i] })))
            },
        )

        val impDu = ix.all("imperative", "second-person", "singular", without = NOT_SIMPLE)
        val impIhr = ix.all("imperative", "second-person", "plural", without = NOT_SIMPLE)
        val impWir = present[3].map { insertAfterFirstWord(it, "wir") }
        val impSie = present[5].map { insertAfterFirstWord(it, "Sie") }
        val imperative = FormGroup("de.imperativ", listOf(
            FormRow("du", listOf(FormCell.of(impDu, impDu.any { it !in reg.imperativeDu }))),
            FormRow("ihr", listOf(FormCell.of(impIhr, impIhr.any { it !in reg.present[4] }))),
            FormRow("wir", listOf(FormCell.of(impWir))),
            FormRow("Sie", listOf(FormCell.of(impSie))),
        ))

        val zuInf = if (sepPrefix != null && inf.startsWith(sepPrefix)) sepPrefix + "zu" + inf.removePrefix(sepPrefix) else "zu $inf"
        val nonFinite = FormGroup("de.infinit", listOf(
            FormRow("de.inf1", listOf(FormCell(inf))),
            FormRow("de.zuinf", listOf(FormCell(zuInf))),
            FormRow("de.inf2", listOf(FormCell.of(part2?.let { p -> auxes.map { "$p $it" } }.orEmpty()))),
            FormRow("de.part1", listOf(FormCell(p1))),
            FormRow("de.part2", listOf(FormCell.of(p2, p2.any { it !in reg.participle }))),
        ))

        val tables = listOf(
            InflectionTable("de.indikativ", listOf(
                group("de.praesens", present, reg.present),
                group("de.praeteritum", preterite, reg.preterite),
                group("de.perfekt", perfekt),
                group("de.plusquamperfekt", plusquam),
                group("de.futur1", futur1),
                group("de.futur2", futur2),
            )),
            InflectionTable("de.konj1", listOf(
                group("de.praesens", k1, reg.k1),
                group("de.perfekt", k1Perf),
                group("de.futur1", k1Fut1),
                group("de.futur2", k1Fut2),
            )),
            InflectionTable("de.konj2", listOf(
                group("de.praeteritum", k2, reg.preterite),
                group("de.plusquamperfekt", k2Plusq),
                group("de.futur1", k2Fut1),
                group("de.futur2", k2Fut2),
            )),
            InflectionTable("de.imperativ.table", listOf(imperative, nonFinite)),
        )

        val pret3 = preterite[2]
        val perf3 = perfekt[2]
        val summary = buildList {
            present[2].takeIf { it.isNotEmpty() }?.let { add(SummaryItem("sum.present3", it.joinToString(" / "), it.any { f -> f !in reg.present[2] })) }
            pret3.takeIf { it.isNotEmpty() }?.let { add(SummaryItem("sum.preterite", it.joinToString(" / "), it.any { f -> f !in reg.preterite[2] })) }
            perf3.takeIf { it.isNotEmpty() }?.let { add(SummaryItem("sum.perfect", it.joinToString(" / "), p2.any { f -> f !in reg.participle })) }
        }
        val conj = e.tagValues("conj").firstOrNull()
            ?: if (pret3.isNotEmpty() && pret3.any { it !in reg.preterite[2] }) "strong" else "weak"
        val badges = buildList {
            add("de.$conj")
            auxes.forEach { add("de.aux.$it") }
            if (sepPrefix != null) add("de.separable")
        }
        return InflectionView(summary, badges, tables)
    }

    // ---------------------------------------------------------------------------------------------- nouns
    private val DEF = mapOf(
        "m" to listOf("der", "des", "dem", "den"), "f" to listOf("die", "der", "der", "die"),
        "n" to listOf("das", "des", "dem", "das"), "p" to listOf("die", "der", "den", "die"),
    )
    private val INDEF = mapOf(
        "m" to listOf("ein", "eines", "einem", "einen"), "f" to listOf("eine", "einer", "einer", "eine"),
        "n" to listOf("ein", "eines", "einem", "ein"), "p" to listOf("keine", "keiner", "keinen", "keine"),
    )
    private val CASES = listOf("nominative", "genitive", "dative", "accusative")
    private val CASE_LABELS = listOf("case.nom", "case.gen", "case.dat", "case.akk")
    // kaikki 的名词变格表会给词形带上 "definite"（来自表头），词形本身不含冠词，所以不排除它
    private val ARTICLE_TAGS = setOf("includes-article", "diminutive", "multiword-construction", "alternative", "obsolete")

    private fun noun(e: Entry): InflectionView? {
        val g = e.gender?.takeIf { it in setOf("m", "f", "n") } ?: return null
        val ix = FormIndex(e.forms)
        val hw = e.headword
        fun bare(vararg tags: String) = ix.all(*tags, without = ARTICLE_TAGS).filter { ' ' !in it }

        val gen = bare("genitive", "singular").ifEmpty { bare("genitive").filter { it !in bare("plural") } }
            .ifEmpty { listOf(if (g == "f") hw else if (Regex("(s|ß|x|z|sch)$").containsMatchIn(hw)) hw + "es" else hw + "s") }
        val weak = g == "m" && gen.any { it == hw + "en" || it == hw + "n" }
        val sg = listOf(
            listOf(hw),
            gen,
            bare("dative", "singular").ifEmpty { if (weak) gen else listOf(hw) },
            bare("accusative", "singular").ifEmpty { if (weak) gen else listOf(hw) },
        )
        // 复数第一格：优先带 nominative 标签的；否则取 "plural" 形式中不是（仅）第三格复数的那个
        val plural = bare("nominative", "plural").ifEmpty {
            val dat = bare("dative", "plural").toSet()
            bare("plural").filter { it !in dat }
        }
        val pl: List<List<String>>? = plural.takeIf { it.isNotEmpty() }?.let { p ->
            listOf(
                p,
                bare("genitive", "plural").ifEmpty { p },
                bare("dative", "plural").ifEmpty { p.map { if (it.endsWith("n") || it.endsWith("s")) it else it + "n" } },
                bare("accusative", "plural").ifEmpty { p },
            )
        }

        fun table(title: String, articles: Map<String, List<String>>) = FormGroup(
            title,
            CASES.indices.map { i ->
                FormRow(CASE_LABELS[i], listOf(
                    FormCell.of(sg[i].map { "${articles.getValue(g)[i]} $it" }),
                    pl?.let { FormCell.of(it[i].map { f -> "${articles.getValue("p")[i]} $f" }) } ?: FormCell.EMPTY,
                ))
            },
            columns = listOf("num.sg", "num.pl"),
        )

        val summary = buildList {
            add(SummaryItem("sum.genitive", gen.joinToString(" / ") { "${DEF.getValue(g)[1]} $it" }))
            plural.takeIf { it.isNotEmpty() }?.let { add(SummaryItem("sum.plural", it.joinToString(" / ") { p -> "die $p" })) }
        }
        val badges = buildList {
            add("gender.$g")
            if (weak) add("de.nounweak")
            if (pl == null) add("de.noplural")
        }
        return InflectionView(summary, badges, listOf(
            InflectionTable("de.decl", listOf(table("de.def", DEF), table("de.indef", INDEF))),
        ))
    }

    // ---------------------------------------------------------------------------------------------- adjectives
    private val GENDER_COLS = listOf("masculine", "feminine", "neuter", "plural")
    private val ENDINGS = mapOf(
        "strong" to listOf(listOf("er", "e", "es", "e"), listOf("en", "er", "en", "er"), listOf("em", "er", "em", "en"), listOf("en", "e", "es", "e")),
        "weak" to listOf(listOf("e", "e", "e", "en"), listOf("en", "en", "en", "en"), listOf("en", "en", "en", "en"), listOf("en", "e", "e", "en")),
        "mixed" to listOf(listOf("er", "e", "es", "en"), listOf("en", "en", "en", "en"), listOf("en", "en", "en", "en"), listOf("en", "e", "es", "en")),
    )
    private val ADJ_ARTICLES = mapOf(
        "weak" to listOf(listOf("der", "die", "das", "die"), listOf("des", "der", "des", "der"), listOf("dem", "der", "dem", "den"), listOf("den", "die", "das", "die")),
        "mixed" to listOf(listOf("ein", "eine", "ein", "keine"), listOf("eines", "einer", "eines", "keiner"), listOf("einem", "einer", "einem", "keinen"), listOf("einen", "eine", "ein", "keine")),
    )

    private fun adjective(e: Entry): InflectionView? {
        val ix = FormIndex(e.forms)
        val hw = e.headword
        val comparative = ix.all("comparative", without = setOf("nominative", "genitive", "dative", "accusative", "predicative"))
        val superlative = ix.all("superlative", without = setOf("nominative", "genitive", "dative", "accusative", "predicative"))
        // 没有任何词形数据（如 FreeDict 词条）时不硬套规则：hoch → hohe 这类会生成错
        if (ix.isEmpty) return null
        val strongMascNom = ix.first("masculine", "nominative", "strong", without = setOf("comparative", "superlative"))
        val stem = strongMascNom?.takeIf { it.endsWith("er") }?.dropLast(2) ?: adjStem(hw) ?: return null

        fun cell(kind: String, ci: Int, gi: Int): FormCell {
            val data = ix.all(CASES[ci], GENDER_COLS[gi], kind, without = setOf("comparative", "superlative"))
            val article = ADJ_ARTICLES[kind]?.get(ci)?.get(gi)
            val forms = data.ifEmpty { listOf(stem + ENDINGS.getValue(kind)[ci][gi]) }
                .map { f -> if (article != null && ' ' !in f) "$article $f" else f }
            return FormCell.of(forms)
        }

        fun table(kind: String) = FormGroup(
            "de.adj.$kind",
            CASES.indices.map { ci -> FormRow(CASE_LABELS[ci], GENDER_COLS.indices.map { gi -> cell(kind, ci, gi) }) },
            columns = listOf("gender.m", "gender.f", "gender.n", "num.pl"),
        )

        val regComp = setOf(stem + "er", hw + "er")
        val summary = buildList {
            comparative.takeIf { it.isNotEmpty() }?.let { add(SummaryItem("sum.comparative", it.joinToString(" / "), it.none { c -> c in regComp })) }
            superlative.takeIf { it.isNotEmpty() }?.let { add(SummaryItem("sum.superlative", it.joinToString(" / "), it.none { s -> s.endsWith(stem + "sten") || s.endsWith(stem + "esten") || s.endsWith(hw + "sten") || s.endsWith(hw + "esten") })) }
        }
        return InflectionView(summary, emptyList(), listOf(
            InflectionTable("de.adjdecl", listOf(table("strong"), table("weak"), table("mixed"))),
        ))
    }

    /** 形容词变格词干：dunkel → dunkl、teuer → teur、leise → leis。 */
    private fun adjStem(hw: String): String? = when {
        hw.length < 2 -> null
        hw.endsWith("el") -> hw.dropLast(2) + "l"
        hw.endsWith("euer") || hw.endsWith("auer") -> hw.dropLast(2) + "r"
        hw.endsWith("e") -> hw.dropLast(1)
        else -> hw
    }
}

/**
 * 规则（弱变化）动词的各形式集合，用来判断词库里的实际形式是否不规则。
 * 宽松：-eln/-ern 动词的两种写法、e 插入都算规则。
 */
internal class GermanRegular(inf: String, sepPrefix: String?) {
    private val separated = sepPrefix != null && inf.startsWith(sepPrefix) && inf.length > sepPrefix.length
    private val base = if (separated) inf.removePrefix(sepPrefix!!) else inf
    private val suffix = if (separated) " $sepPrefix" else ""
    private val elEr = base.endsWith("eln") || base.endsWith("ern")
    private val stem = when {
        elEr -> base.dropLast(1)
        base.endsWith("en") -> base.dropLast(2)
        base.endsWith("n") -> base.dropLast(1)
        else -> base
    }
    private val stems = if (elEr) listOf(stem, stem.dropLast(2) + stem.last()) else listOf(stem)
    private val needsE = Regex("([td]|[^aeiouäöülrhmn][mn])$").containsMatchIn(stem)
    private val sibilant = Regex("(s|ß|x|z)$").containsMatchIn(stem)

    private fun fin(forms: Collection<String>) = forms.map { it + suffix }.toSet()

    val present: List<Set<String>> = listOf(
        fin(stems.map { it + "e" }),
        fin(listOf(if (needsE) stem + "est" else if (sibilant) stem + "t" else stem + "st")),
        fin(listOf(if (needsE) stem + "et" else stem + "t")),
        fin(listOf(base)),
        fin(listOf(if (needsE) stem + "et" else stem + "t")),
        fin(listOf(base)),
    )
    private val t = if (needsE) "ete" else "te"
    val preterite: List<Set<String>> = listOf("", "st", "", "n", "t", "n").map { end -> fin(listOf(stem + t + end)) }
    val k1: List<Set<String>> = listOf("e", "est", "e", "en", "et", "en").mapIndexed { i, end ->
        fin(stems.map { it + end } + (if (i == 3 || i == 5) listOf(base) else emptyList()))
    }
    val imperativeDu: Set<String> = fin(stems.flatMap { listOf(it, it + "e") })

    val participle: Set<String> = run {
        val inseparable = Regex("^(be|ge|er|ver|zer|ent|emp|miss)").containsMatchIn(base) || base.endsWith("ieren")
        val core = (if (needsE) stem + "et" else stem + "t")
        val p = if (inseparable) core else "ge$core"
        setOf((if (separated) sepPrefix!! else "") + p)
    }
}
