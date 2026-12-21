package dev.aidict.dict.inflection

import dev.aidict.model.Entry

/**
 * 西班牙语：动词全部时态（陈述式含复合时态、虚拟式 -ra/-se、命令式肯定/否定、非人称形式）、自复动词（-se）。
 * 词库数据有的直接用；缺的复合时态由 haber + 过去分词生成，缺的简单时态按规则变位生成。
 * 不规则形式与规则 -ar/-er/-ir 模型比较后标红；c→qu、g→gu、z→c、g→j、-iar 重音变化等拼写变化算规则，
 * 词根变化（e→ie、o→ue、e→i）和不规则简单过去时算不规则。
 */
internal object SpanishInflection {
    private val LABELS = listOf("yo", "tú", "él/ella/usted", "nosotros", "vosotros", "ellos/ellas/ustedes")
    private val REFL = listOf("me", "te", "se", "nos", "os", "se")
    private val PERSON_TAGS = setOf("first-person", "second-person", "third-person", "singular", "plural")

    private val HABER = mapOf(
        "pres" to listOf("he", "has", "ha", "hemos", "habéis", "han"),
        "imp" to listOf("había", "habías", "había", "habíamos", "habíais", "habían"),
        "pret" to listOf("hube", "hubiste", "hubo", "hubimos", "hubisteis", "hubieron"),
        "fut" to listOf("habré", "habrás", "habrá", "habremos", "habréis", "habrán"),
        "cond" to listOf("habría", "habrías", "habría", "habríamos", "habríais", "habrían"),
        "sp" to listOf("haya", "hayas", "haya", "hayamos", "hayáis", "hayan"),
        "sra" to listOf("hubiera", "hubieras", "hubiera", "hubiéramos", "hubierais", "hubieran"),
        "sse" to listOf("hubiese", "hubieses", "hubiese", "hubiésemos", "hubieseis", "hubiesen"),
        "sf" to listOf("hubiere", "hubieres", "hubiere", "hubiéremos", "hubiereis", "hubieren"),
    )

    fun build(e: Entry): InflectionView? = if (e.pos == "verb") verb(e) else null

    // ---------------------------------------------------------------------------------------------- orthography helpers
    private fun isStrong(c: Char) = c in "aeoáéóíú"

    private fun isVowelAt(w: String, i: Int): Boolean {
        val c = w[i]
        if (c !in "aeiouáéíóúü") return false
        if (c == 'u') {
            val p = w.getOrNull(i - 1)
            val n = w.getOrNull(i + 1)
            if (p == 'q') return false
            if (p == 'g' && n != null && n in "eiéí") return false
        }
        return true
    }

    /** 每个音节的核心元音位置。 */
    private fun nuclei(w: String): List<Int> {
        val out = ArrayList<Int>()
        var prevVowel = false
        for (i in w.indices) {
            if (isVowelAt(w, i)) {
                if (prevVowel) {
                    val a = w[i - 1]
                    val b = w[i]
                    if (isStrong(a) && isStrong(b)) out.add(i)
                    else if (isStrong(b) || !isStrong(a)) out[out.size - 1] = i
                } else out.add(i)
                prevVowel = true
            } else prevVowel = false
        }
        return out
    }

    private fun stressSyll(w: String): Int {
        val n = nuclei(w)
        if (n.size <= 1) return 0
        val acc = n.indexOfFirst { w[it] in "áéíóú" }
        if (acc >= 0) return acc
        return if (w.last() in "aeiouns") n.size - 2 else n.size - 1
    }

    private fun unaccent(w: String): String = w.map {
        when (it) { 'á' -> 'a'; 'é' -> 'e'; 'í' -> 'i'; 'ó' -> 'o'; 'ú' -> 'u'; else -> it }
    }.joinToString("")

    private fun accented(c: Char): Char = when (c) { 'a' -> 'á'; 'e' -> 'é'; 'i' -> 'í'; 'o' -> 'ó'; 'u' -> 'ú'; else -> c }

    /** 动词形式后接代词（háblate、hablándose、hablémonos）：必要时补重音符号。 */
    private fun attach(form: String, clitic: String, drop: Int = 0): String {
        val p = stressSyll(form)
        val base = unaccent(form.dropLast(drop)) + clitic
        val n = nuclei(base)
        if (p >= n.size) return base
        if (n.size - p >= 3) {
            val idx = n[p]
            return base.substring(0, idx) + accented(base[idx]) + base.substring(idx + 1)
        }
        return base
    }

    /** stem + ending 的规则变体（第一个是首选形式）。 */
    private fun join(kind: Char, stem: String, end: String): List<String> {
        val out = LinkedHashSet<String>()
        val first = end.first()
        val front = first in "eéií"
        val back = first in "aáoó"
        var s = stem
        if (front && kind == 'a') {
            s = when {
                s.endsWith("c") -> s.dropLast(1) + "qu"
                s.endsWith("gu") -> s.dropLast(2) + "gü"
                s.endsWith("g") -> s + "u"
                s.endsWith("z") -> s.dropLast(1) + "c"
                else -> s
            }
        }
        if (back && kind != 'a') {
            s = when {
                s.endsWith("gu") -> s.dropLast(2) + "g"
                s.endsWith("qu") -> s.dropLast(2) + "c"
                s.endsWith("g") -> s.dropLast(1) + "j"
                s.endsWith("c") && s.length > 1 && s[s.length - 2] !in "aeiouáéíóú" -> s.dropLast(1) + "z"
                else -> s
            }
        }
        out.add(s + end)
        if (kind != 'a' && stem.isNotEmpty() && end.startsWith("i")) {
            val vowelStem = stem.last() in "aeo"
            val hiatusFollows = end.length > 1 && end[1] in "aeoáéó"
            if (vowelStem && hiatusFollows) out.add(stem + "y" + end.drop(1))          // leyó、leyendo
            if (vowelStem && !hiatusFollows) out.add(stem + "í" + end.drop(1))         // leíste、leído
            if ((stem.endsWith("ñ") || stem.endsWith("ll")) && hiatusFollows) out.add(stem + end.drop(1)) // tañó、bulló
        }
        if (kind == 'a' && stem.isNotEmpty() && stem.last() in "iu" && end in ACCENT_ENDS) {
            val silentU = stem.last() == 'u' && stem.length >= 2 && stem[stem.length - 2] in "gq"
            if (!silentU) out.add(stem.dropLast(1) + accented(stem.last()) + end)      // envío、actúo
        }
        return out.toList()
    }

    private val ACCENT_ENDS = setOf("o", "as", "a", "an", "e", "es", "en")

    // ---------------------------------------------------------------------------------------------- regular model
    private class Reg(val inf: String, val kind: Char) {
        private val stem = inf.dropLast(2)
        private fun c(end: String): Set<String> = join(kind, stem, end).toSet()
        private fun all(vararg ends: String): List<Set<String>> = ends.map { c(it) }
        private fun fromInf(vararg ends: String): List<Set<String>> = ends.map { setOf(inf + it) }
        private val ar = kind == 'a'

        val present = if (ar) all("o", "as", "a", "amos", "áis", "an")
        else if (kind == 'e') all("o", "es", "e", "emos", "éis", "en") else all("o", "es", "e", "imos", "ís", "en")
        val presentVos: Set<String> = c(if (ar) "ás" else if (kind == 'e') "és" else "ís")
        val imperfect = if (ar) all("aba", "abas", "aba", "ábamos", "abais", "aban")
        else all("ía", "ías", "ía", "íamos", "íais", "ían")
        val preterite = if (ar) all("é", "aste", "ó", "amos", "asteis", "aron")
        else all("í", "iste", "ió", "imos", "isteis", "ieron")
        val future = fromInf("é", "ás", "á", "emos", "éis", "án")
        val conditional = fromInf("ía", "ías", "ía", "íamos", "íais", "ían")
        val subjPresent = if (ar) all("e", "es", "e", "emos", "éis", "en") else all("a", "as", "a", "amos", "áis", "an")
        val subjVos: Set<String> = c(if (ar) "és" else "ás")
        val subjRa = if (ar) all("ara", "aras", "ara", "áramos", "arais", "aran")
        else all("iera", "ieras", "iera", "iéramos", "ierais", "ieran")
        val subjSe = if (ar) all("ase", "ases", "ase", "ásemos", "aseis", "asen")
        else all("iese", "ieses", "iese", "iésemos", "ieseis", "iesen")
        val subjFuture = if (ar) all("are", "ares", "are", "áremos", "areis", "aren")
        else all("iere", "ieres", "iere", "iéremos", "iereis", "ieren")
        val impVos: Set<String> = c(if (ar) "á" else if (kind == 'e') "é" else "í")
        val impVosotros: Set<String> = setOf(inf.dropLast(1) + "d")
        val participle: Set<String> = c(if (ar) "ado" else "ido")
        val gerund: Set<String> = c(if (ar) "ando" else "iendo")
    }

    // ---------------------------------------------------------------------------------------------- verbs
    private fun verb(e: Entry): InflectionView? {
        val hw = e.headword.trim()
        if (' ' in hw || hw.length < 2) return null
        val reflexive = hw.length > 4 && hw.endsWith("se") &&
            hw.dropLast(2).let { it.endsWith("ar") || it.endsWith("er") || it.endsWith("ir") || it.endsWith("ír") }
        val inf = if (reflexive) hw.dropLast(2) else hw
        val kind = when {
            inf.endsWith("ar") -> 'a'
            inf.endsWith("er") -> 'e'
            inf.endsWith("ir") || inf.endsWith("ír") -> 'i'
            else -> return null
        }
        // 词库把自复形式（hablarse、me hablo…）接在普通形式后面：先截掉，自复形式由我们生成
        val marker = e.forms.indexOfFirst { it.form.trim() == inf + "se" && "infinitive" in it.tags }
        var source = if (marker > 0) e.forms.subList(0, marker) else e.forms
        if (reflexive && source.none { "indicative" in it.tags }) source = e.forms
        val ix = FormIndex(source)
        if (ix.isEmpty) return null

        fun clean(f: String): String? {
            var s = f.trim()
            if (reflexive) s = s.replace(Regex("^(me|te|se|nos|os) "), "")
            return s.takeIf { it.isNotEmpty() && ' ' !in it }
        }
        fun q(vararg tags: String, without: Set<String> = emptySet()): List<String> =
            ix.all(*tags, without = without).mapNotNull { clean(it) }.distinct()
        fun slots(vararg tags: String, without: Set<String> = emptySet()): List<List<String>> =
            PERSON_SLOTS.map { (p, n) ->
                q(*tags, p, n, without = if (p == "second-person" && n == "singular") without + "vos-form" else without)
            }
        fun vos(vararg tags: String, without: Set<String> = emptySet()): List<String> =
            q(*tags, "second-person", "singular", "vos-form", without = without)

        val reg = Reg(inf, kind)
        var anyIrr = false

        fun pron(i: Int, v: String) = if (reflexive) "${REFL[i]} $v" else v
        fun row(label: String, i: Int, forms: List<String>, irr: Boolean): FormRow {
            if (irr) anyIrr = true
            return FormRow(label, listOf(FormCell.of(forms.map { pron(i, it) }, irr)))
        }

        /** 一组简单时态：6 个人称（可选 vos 行）；数据优先，缺的用规则形式。 */
        fun simple(
            title: String, data: List<List<String>>, sets: List<Set<String>>,
            vosData: List<String> = emptyList(), vosSet: Set<String> = emptySet(),
        ): Pair<FormGroup, List<List<String>>> {
            val rows = ArrayList<FormRow>()
            val shown = (0..5).map { i -> data[i].ifEmpty { listOfNotNull(sets[i].firstOrNull()) } }
            for (i in 0..5) {
                rows.add(row(LABELS[i], i, shown[i], data[i].any { it !in sets[i] }))
                if (i == 1 && vosData.isNotEmpty()) {
                    rows.add(row("vos", 1, vosData, vosData.any { it !in vosSet && it !in sets[1] }))
                }
            }
            return FormGroup(title, rows) to shown
        }

        val presentData = slots("indicative", "present")
        val imperfectData = slots("imperfect", "indicative")
        val preteriteData = slots("indicative", "preterite")
        val futureData = slots("future", "indicative")
        val conditionalData = slots("conditional")
        val subjPresentData = slots("subjunctive", "present")
        val subjRaData = slots("subjunctive", "imperfect", without = setOf("imperfect-se"))
        val subjSeData = slots("subjunctive", "imperfect", "imperfect-se")
        val subjFutureData = slots("future", "subjunctive")

        val (gPresent, presentShown) = simple("es.presente", presentData, reg.present, vos("indicative", "present"), reg.presentVos)
        val (gImperfect, _) = simple("es.imperfecto", imperfectData, reg.imperfect)
        val (gPreterite, _) = simple("es.preterito", preteriteData, reg.preterite)
        val (gFuture, _) = simple("es.futuro", futureData, reg.future)
        val (gConditional, _) = simple("es.condicional", conditionalData, reg.conditional)
        val (gSubjPresent, subjPresentShown) = simple(
            "es.presente", subjPresentData, reg.subjPresent, vos("subjunctive", "present"), reg.subjVos,
        )
        val (gSubjRa, _) = simple("es.imperfecto.ra", subjRaData, reg.subjRa)
        val (gSubjSe, _) = simple("es.imperfecto.se", subjSeData, reg.subjSe)
        val (gSubjFuture, _) = simple("es.futuro", subjFutureData, reg.subjFuture)

        // 非人称形式
        val gerundData = ix.all("gerund", without = PERSON_TAGS).mapNotNull { clean(it) }
            .let { l -> l.filter { it.endsWith("ando") || it.endsWith("iendo") || it.endsWith("yendo") }.ifEmpty { l } }
        val participleData = q("participle", "past", without = setOf("masculine", "feminine", "singular", "plural"))
        val gerundShown = gerundData.ifEmpty { listOfNotNull(reg.gerund.firstOrNull()) }
        val participleShown = participleData.ifEmpty { listOfNotNull(reg.participle.firstOrNull()) }
        val gerundIrr = gerundData.any { it !in reg.gerund }
        val participleIrr = participleData.any { it !in reg.participle }
        if (gerundIrr || participleIrr) anyIrr = true
        val pp = participleShown.firstOrNull()

        fun compound(title: String, key: String): FormGroup = FormGroup(title, (0..5).map { i ->
            val aux = HABER.getValue(key)[i]
            if (pp == null) FormRow(LABELS[i], listOf(FormCell.EMPTY))
            else FormRow(LABELS[i], listOf(FormCell(pron(i, "$aux $pp"))))
        })

        val nonPersonal = FormGroup("es.nopersonal", listOf(
            FormRow("es.infinitivo", listOf(FormCell(hw))),
            FormRow("es.gerundio", listOf(FormCell.of(gerundShown.map { if (reflexive) attach(it, "se") else it }, gerundIrr))),
            FormRow("es.participio", listOf(FormCell.of(participleShown, participleIrr))),
            FormRow("es.infinitivocompuesto", listOf(
                if (pp == null) FormCell.EMPTY else FormCell(if (reflexive) "haberse $pp" else "haber $pp"),
            )),
            FormRow("es.gerundiocompuesto", listOf(
                if (pp == null) FormCell.EMPTY else FormCell(if (reflexive) "habiéndose $pp" else "habiendo $pp"),
            )),
        ))

        // 命令式
        val neg = setOf("negative")
        val affTu = q("imperative", "second-person", "singular", without = neg + "vos-form")
        val affVos = q("imperative", "vos-form", without = neg)
        val affUsted = q("imperative", "third-person", "singular", without = neg)
        val affNos = q("imperative", "first-person", "plural", without = neg)
        val affVosotros = q("imperative", "second-person", "plural", without = neg)
        val affUstedes = q("imperative", "third-person", "plural", without = neg)
        val negTu = q("imperative", "negative", "second-person", "singular")
        val negUsted = q("imperative", "negative", "third-person", "singular")
        val negNos = q("imperative", "negative", "first-person", "plural")
        val negVosotros = q("imperative", "negative", "second-person", "plural")
        val negUstedes = q("imperative", "negative", "third-person", "plural")

        fun gen(l: List<String>, sets: Set<String>) = l.ifEmpty { listOfNotNull(sets.firstOrNull()) }
        val tuSet = reg.present[2]
        val affirmative = listOf(
            Triple("tú", gen(affTu, tuSet), affTu.any { it !in tuSet }),
            Triple("vos", affVos, affVos.any { it !in reg.impVos }),
            Triple("usted", gen(affUsted, reg.subjPresent[2]), affUsted.any { it !in reg.subjPresent[2] }),
            Triple("nosotros", gen(affNos, reg.subjPresent[3]), affNos.any { it !in reg.subjPresent[3] }),
            Triple("vosotros", gen(affVosotros, reg.impVosotros), affVosotros.any { it !in reg.impVosotros }),
            Triple("ustedes", gen(affUstedes, reg.subjPresent[5]), affUstedes.any { it !in reg.subjPresent[5] }),
        ).filter { (label, forms, _) -> forms.isNotEmpty() && (label != "vos" || forms.isNotEmpty()) }
        fun affText(label: String, f: String): String = if (!reflexive) f else when (label) {
            "tú", "vos" -> attach(f, "te")
            "usted", "ustedes" -> attach(f, "se")
            "nosotros" -> attach(f, "nos", drop = 1)
            else -> if (f == "id") "idos" else attach(f, "os", drop = 1)
        }
        val gAff = FormGroup("es.afirmativo", affirmative.map { (label, forms, irr) ->
            if (irr) anyIrr = true
            FormRow(label, listOf(FormCell.of(forms.map { affText(label, it) }, irr)))
        })
        val negTuShown = gen(negTu, subjPresentShown[1].take(1).toSet().ifEmpty { reg.subjPresent[1] })
        val negative = listOf(
            Triple("tú", negTuShown, negTu.any { it !in reg.subjPresent[1] }),
            Triple("vos", if (affVos.isNotEmpty()) negTuShown else emptyList(), false),
            Triple("usted", gen(negUsted, reg.subjPresent[2]), negUsted.any { it !in reg.subjPresent[2] }),
            Triple("nosotros", gen(negNos, reg.subjPresent[3]), negNos.any { it !in reg.subjPresent[3] }),
            Triple("vosotros", gen(negVosotros, reg.subjPresent[4]), negVosotros.any { it !in reg.subjPresent[4] }),
            Triple("ustedes", gen(negUstedes, reg.subjPresent[5]), negUstedes.any { it !in reg.subjPresent[5] }),
        ).filter { it.second.isNotEmpty() }
        val negPron = mapOf("tú" to "te", "vos" to "te", "usted" to "se", "nosotros" to "nos", "vosotros" to "os", "ustedes" to "se")
        val gNeg = FormGroup("es.negativo", negative.map { (label, forms, irr) ->
            if (irr) anyIrr = true
            FormRow(label, listOf(FormCell.of(forms.map { "no " + (if (reflexive) negPron.getValue(label) + " " else "") + it }, irr)))
        })

        val tables = listOf(
            InflectionTable("es.indicativo", listOf(
                gPresent, compound("es.perfecto", "pres"), gImperfect, compound("es.pluscuamperfecto", "imp"),
                gPreterite, compound("es.anterior", "pret"), gFuture, compound("es.futuroperfecto", "fut"),
                gConditional, compound("es.condicionalperfecto", "cond"),
            )),
            InflectionTable("es.subjuntivo", listOf(
                gSubjPresent, compound("es.perfecto", "sp"), gSubjRa, gSubjSe,
                compound("es.pluscuamperfecto.ra", "sra"), compound("es.pluscuamperfecto.se", "sse"),
                gSubjFuture, compound("es.futuroperfecto", "sf"),
            )),
            InflectionTable("es.imperativo", listOf(gAff, gNeg)),
            InflectionTable("es.nopersonal", listOf(nonPersonal)),
        )

        val summary = buildList {
            if (gerundShown.isNotEmpty()) add(SummaryItem("sum.gerund", gerundShown.joinToString(" / "), gerundIrr))
            if (participleShown.isNotEmpty()) add(SummaryItem("sum.participle", participleShown.joinToString(" / "), participleIrr))
        }
        val irregular = anyIrr || "irregular" in e.tagValues("conj")
        val badges = buildList {
            add(if (irregular) "es.irregular" else "es.regular")
            if (reflexive) add("es.reflexive")
        }
        return InflectionView(summary, badges, tables)
    }
}
