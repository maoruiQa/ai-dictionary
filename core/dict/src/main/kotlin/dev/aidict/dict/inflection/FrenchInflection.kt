package dev.aidict.dict.inflection

import dev.aidict.model.Entry

/**
 * 法语：动词全部时态（直陈式/条件式/虚拟式/命令式/非限定形式，含复合时态）、代词式动词、名词与形容词的阴性/复数。
 * 词库数据有的直接用；缺的复合时态由助动词（avoir/être）+ 过去分词生成，规则的一、二组动词缺的简单时态也按规则生成。
 * 不规则形式与规则模型比较后标红（-cer/-ger/-yer/-eler/-eter/e→è 的拼写变化算规则）。
 */
internal object FrenchInflection {
    private val IPA = Regex("[\\u0250-\\u02FF\\u1D00-\\u1DBF]")
    private val NOT_SIMPLE = setOf("multiword-construction")
    private const val VOWELS = "aeiouyàâäéèêëîïôöùûüœæ"
    private val H_ASPIRE = setOf(
        "haïr", "hurler", "heurter", "hacher", "hausser", "hisser", "hanter", "harceler", "hâter",
        "honnir", "hennir", "harponner", "hasarder", "hérisser", "hocher", "hâler", "hululer",
    )
    private val GRAVE_VERBS = setOf(
        "acheter", "geler", "peler", "harceler", "modeler", "ciseler", "démanteler", "écarteler", "marteler",
        "congeler", "déceler", "receler", "haleter", "crocheter", "fureter", "racheter", "dégeler", "surgeler", "celer",
    )
    private val REFL = listOf("me", "te", "se", "nous", "vous", "se")
    private val MUTE = Regex("^(.*)([eé])([^aeiouyéèêàâîïôûùœ])$")
    private val PRON_PREFIX = Regex("^(me |m'|te |t'|se |s'|nous |vous )(en )?")
    private val PRON_SUFFIX = Regex("-(toi|nous|vous|moi|t'en|nous-en|vous-en)$")

    private val AUX = mapOf(
        "avoir" to mapOf(
            "pres" to listOf("ai", "as", "a", "avons", "avez", "ont"),
            "imp" to listOf("avais", "avais", "avait", "avions", "aviez", "avaient"),
            "ps" to listOf("eus", "eus", "eut", "eûmes", "eûtes", "eurent"),
            "fut" to listOf("aurai", "auras", "aura", "aurons", "aurez", "auront"),
            "cond" to listOf("aurais", "aurais", "aurait", "aurions", "auriez", "auraient"),
            "sp" to listOf("aie", "aies", "ait", "ayons", "ayez", "aient"),
            "si" to listOf("eusse", "eusses", "eût", "eussions", "eussiez", "eussent"),
        ),
        "être" to mapOf(
            "pres" to listOf("suis", "es", "est", "sommes", "êtes", "sont"),
            "imp" to listOf("étais", "étais", "était", "étions", "étiez", "étaient"),
            "ps" to listOf("fus", "fus", "fut", "fûmes", "fûtes", "furent"),
            "fut" to listOf("serai", "seras", "sera", "serons", "serez", "seront"),
            "cond" to listOf("serais", "serais", "serait", "serions", "seriez", "seraient"),
            "sp" to listOf("sois", "sois", "soit", "soyons", "soyez", "soient"),
            "si" to listOf("fusse", "fusses", "fût", "fussions", "fussiez", "fussent"),
        ),
    )
    private val AUX_IMP = mapOf("avoir" to listOf("aie", "ayons", "ayez"), "être" to listOf("sois", "soyons", "soyez"))
    private val AUX_PPRES = mapOf("avoir" to "ayant", "être" to "étant")

    fun build(e: Entry): InflectionView? = when (e.pos) {
        "verb" -> verb(e)
        "noun" -> noun(e)
        "adj" -> adjective(e)
        else -> null
    }

    private fun elides(s: String, aspirate: Boolean): Boolean {
        val c = s.firstOrNull()?.lowercaseChar() ?: return false
        return c in VOWELS || (c == 'h' && !aspirate)
    }

    private fun subjLabel(i: Int, cell: String, sub: Boolean, asp: Boolean): String = when (i) {
        0 -> if (elides(cell, asp)) (if (sub) "que j'" else "j'") else (if (sub) "que je" else "je")
        1 -> if (sub) "que tu" else "tu"
        2 -> if (sub) "qu'il, elle" else "il, elle"
        3 -> if (sub) "que nous" else "nous"
        4 -> if (sub) "que vous" else "vous"
        else -> if (sub) "qu'ils, elles" else "ils, elles"
    }

    // ---------------------------------------------------------------------------------------------- regular models
    private class Reg(
        val present: List<Set<String>>, val imparfait: List<Set<String>>, val passeSimple: List<Set<String>>,
        val futur: List<Set<String>>, val cond: List<Set<String>>, val subjPres: List<Set<String>>,
        val subjImp: List<Set<String>>, val pp: Set<String>, val ppres: Set<String>,
    )

    private val EMPTY6: List<Set<String>> = List(6) { emptySet() }

    /** -cer/-ger 在 a/o 前的拼写变化：commençons、mangeons。 */
    private fun join(inf: String, stem: String, end: String): String {
        val c = end.first()
        return when {
            inf.endsWith("cer") && c in "aâo" -> stem.dropLast(1) + "ç" + end
            inf.endsWith("ger") && c in "aâo" -> stem + "e" + end
            else -> stem + end
        }
    }

    /** 词尾为哑音 e 之前的词干变体：lèv-e、appell-e/appèl-e、pai-e/pay-e。第一个是首选形式。 */
    private fun muteStems(inf: String): List<String> {
        val stem = inf.dropLast(2)
        val out = LinkedHashSet<String>()
        if (inf.endsWith("yer")) {
            out.add(stem.dropLast(1) + "i")
        } else {
            val m = MUTE.find(stem)
            if (m != null) {
                val pre = m.groupValues[1]
                val v = m.groupValues[2]
                val c = m.groupValues[3]
                val grave = pre + "è" + c
                val doubled = if (v == "e" && (c == "l" || c == "t")) pre + "e" + c + c else null
                if (doubled != null && inf !in GRAVE_VERBS) { out.add(doubled); out.add(grave) }
                else { out.add(grave); if (doubled != null) out.add(doubled) }
            }
        }
        out.add(stem)
        return out.toList()
    }

    private fun reg1(inf: String): Reg {
        val s = inf.dropLast(2)
        val m = muteStems(inf)
        fun mute(end: String): Set<String> = m.map { it + end }.toSet()
        fun plain(end: String): Set<String> = setOf(join(inf, s, end))
        fun futs(ends: List<String>): List<Set<String>> = ends.map { end -> m.map { it + "er" + end }.toSet() }
        return Reg(
            present = listOf(mute("e"), mute("es"), mute("e"), plain("ons"), plain("ez"), mute("ent")),
            imparfait = listOf("ais", "ais", "ait", "ions", "iez", "aient").map { plain(it) },
            passeSimple = listOf("ai", "as", "a", "âmes", "âtes", "èrent").map { plain(it) },
            futur = futs(listOf("ai", "as", "a", "ons", "ez", "ont")),
            cond = futs(listOf("ais", "ais", "ait", "ions", "iez", "aient")),
            subjPres = listOf(mute("e"), mute("es"), mute("e"), plain("ions"), plain("iez"), mute("ent")),
            subjImp = listOf("asse", "asses", "ât", "assions", "assiez", "assent").map { plain(it) },
            pp = setOf(s + "é"), ppres = plain("ant"),
        )
    }

    private fun reg2(inf: String): Reg {
        val s = inf.dropLast(2)
        fun f(vararg ends: String): List<Set<String>> = ends.map { setOf(s + it) }
        return Reg(
            present = f("is", "is", "it", "issons", "issez", "issent"),
            imparfait = f("issais", "issais", "issait", "issions", "issiez", "issaient"),
            passeSimple = f("is", "is", "it", "îmes", "îtes", "irent"),
            futur = listOf("ai", "as", "a", "ons", "ez", "ont").map { setOf(inf + it) },
            cond = listOf("ais", "ais", "ait", "ions", "iez", "aient").map { setOf(inf + it) },
            subjPres = f("isse", "isses", "isse", "issions", "issiez", "issent"),
            subjImp = f("isse", "isses", "ît", "issions", "issiez", "issent"),
            pp = setOf(s + "i"), ppres = setOf(s + "issant"),
        )
    }

    private fun circ(b: String): String {
        val i = b.indexOfLast { it in "aiueo" }
        if (i < 0) return b
        val m = mapOf('a' to 'â', 'i' to 'î', 'u' to 'û', 'e' to 'ê', 'o' to 'ô')
        return b.substring(0, i) + m.getValue(b[i]) + b.substring(i + 1)
    }

    /** 第三组：从词库已有的词形里取词干，再看每个词形是否符合词干模式（不符合 → 不规则）。 */
    private fun reg3(inf: String, present: List<List<String>>, ps: List<List<String>>): Reg {
        val s1 = present[3].firstOrNull()?.takeIf { it.endsWith("ons") }?.dropLast(3)
        val s3 = present[5].firstOrNull()?.takeIf { it.endsWith("ent") }?.dropLast(3)
        val infStem = when {
            inf.endsWith("oir") -> inf.dropLast(3)
            inf.length > 2 -> inf.dropLast(2)
            else -> inf
        }
        val inf3 = if (inf.endsWith("re")) inf.dropLast(1) else inf
        val pres: List<Set<String>> = if (s1 == null) EMPTY6 else listOf(
            setOf(s1 + "s", s1 + "e", s1.dropLast(1) + "s"),
            setOf(s1 + "s", s1 + "es", s1.dropLast(1) + "s"),
            setOf(s1 + "t", s1 + "e", s1.dropLast(1) + "t") + (if (s1.endsWith("d")) setOf(s1) else emptySet()),
            setOf(s1 + "ons"), setOf(s1 + "ez"),
            setOf(s1 + "ent") + (s3?.let { setOf(it + "ent") } ?: emptySet()),
        )
        val imp: List<Set<String>> = if (s1 == null) EMPTY6
        else listOf("ais", "ais", "ait", "ions", "iez", "aient").map { setOf(s1 + it) }
        val stems = listOfNotNull(infStem, s1).distinct()
        val types = listOf(
            listOf("ai", "as", "a", "âmes", "âtes", "èrent"), listOf("is", "is", "it", "îmes", "îtes", "irent"),
            listOf("us", "us", "ut", "ûmes", "ûtes", "urent"), listOf("ins", "ins", "int", "înmes", "întes", "inrent"),
        )
        val psSets = (0..5).map { i -> stems.flatMap { st -> types.map { st + it[i] } }.toSet() }
        val sp: List<Set<String>> = if (s3 == null) EMPTY6 else listOf(
            setOf(s3 + "e"), setOf(s3 + "es"), setOf(s3 + "e"),
            setOfNotNull(s1?.let { it + "ions" }, s3 + "ions"), setOfNotNull(s1?.let { it + "iez" }, s3 + "iez"),
            setOf(s3 + "ent"),
        )
        val ps2 = ps[1].firstOrNull()
        val si: List<Set<String>> = if (ps2 == null || !ps2.endsWith("s")) EMPTY6 else {
            val b = ps2.dropLast(1)
            listOf(b + "sse", b + "sses", circ(b) + "t", b + "ssions", b + "ssiez", b + "ssent").map { setOf(it) }
        }
        val pp = when {
            inf.endsWith("oir") -> setOf(inf.dropLast(3) + "u")
            inf.endsWith("ir") -> setOf(inf.dropLast(1))
            inf.endsWith("re") -> setOf(inf.dropLast(2) + "u")
            else -> emptySet()
        }
        return Reg(
            present = pres, imparfait = imp, passeSimple = psSets,
            futur = listOf("ai", "as", "a", "ons", "ez", "ont").map { setOf(inf3 + it) },
            cond = listOf("ais", "ais", "ait", "ions", "iez", "aient").map { setOf(inf3 + it) },
            subjPres = sp, subjImp = si, pp = pp, ppres = s1?.let { setOf(it + "ant") } ?: emptySet(),
        )
    }

    // ---------------------------------------------------------------------------------------------- verbs
    private fun verb(e: Entry): InflectionView? {
        val hw = e.headword.trim()
        var pronominal = false
        var hasEn = false
        var inf = hw
        when {
            hw.startsWith("se ") -> { pronominal = true; inf = hw.drop(3) }
            hw.startsWith("s'") -> { pronominal = true; inf = hw.drop(2) }
        }
        if (pronominal && inf.startsWith("en ")) { hasEn = true; inf = inf.drop(3) }
        if (inf.isEmpty() || ' ' in inf || inf.length < 3) return null
        val asp = inf in H_ASPIRE

        val ix = FormIndex(e.forms)
        fun clean(f: String): String? {
            var s = f.trim()
            if (IPA.containsMatchIn(s)) return null
            if (pronominal) s = s.replace(PRON_PREFIX, "").replace(PRON_SUFFIX, "")
            return s.takeIf { it.isNotEmpty() && ' ' !in it }
        }
        fun q(vararg tags: String, without: Set<String> = emptySet()): List<String> =
            ix.all(*tags, without = without + NOT_SIMPLE).mapNotNull { clean(it) }.distinct()
        fun simple(vararg tags: String, without: Set<String> = emptySet()): List<List<String>> =
            PERSON_SLOTS.map { (p, n) -> q(*tags, p, n, without = without) }

        val presentData = simple("indicative", "present", without = setOf("subjunctive"))
        val group = when {
            inf.endsWith("er") && inf != "aller" -> 1
            inf.endsWith("ir") && presentData[3].any { it.endsWith("issons") } -> 2
            else -> 3
        }
        if (ix.isEmpty && group == 3) return null
        val imparfaitData = simple("indicative", "imperfect")
        val psData = simple("historic", "indicative")
        val futurData = simple("future", "indicative")
        val condData = simple("conditional")
        val subjPresData = simple("subjunctive", "present")
        val subjImpData = simple("subjunctive", "imperfect")
        val reg = when (group) { 1 -> reg1(inf); 2 -> reg2(inf); else -> reg3(inf, presentData, psData) }
        val canGen = group <= 2

        val auxName = if (pronominal) "être"
        else e.tagValues("aux").firstOrNull { it == "avoir" || it == "être" } ?: "avoir"
        val etre = auxName == "être"
        val auxP = AUX.getValue(auxName)

        fun prefixPron(i: Int, next: String): String {
            if (!pronominal) return next
            val pr = REFL[i]
            val target = if (hasEn) "en $next" else next
            return if (pr.length == 2 && elides(target, asp)) pr.dropLast(1) + "'" + target else "$pr $target"
        }
        fun pronInf(next: String): String {
            if (!pronominal) return next
            val target = if (hasEn) "en $next" else next
            return if (elides(target, asp)) "s'$target" else "se $target"
        }
        fun agr(pp: String, i: Int): String = if (!etre) pp else pp + when (i) { 0, 1, 2 -> "(e)"; 4 -> "(e)(s)"; else -> "(e)s" }

        val ppData = q("participle", "past", without = setOf("feminine", "plural", "masculine"))
        val ppresData = q("participle", "present")
        val ppShown = ppData.ifEmpty { if (canGen) listOfNotNull(reg.pp.firstOrNull()) else emptyList() }
        val ppresShown = ppresData.ifEmpty { if (canGen) listOfNotNull(reg.ppres.firstOrNull()) else emptyList() }
        val pp = ppShown.firstOrNull()

        fun shown(data: List<List<String>>, sets: List<Set<String>>, generate: Boolean): List<List<String>> =
            data.indices.map { i -> data[i].ifEmpty { if (generate) listOfNotNull(sets[i].firstOrNull()) else emptyList() } }

        fun finite(title: String, data: List<List<String>>, sets: List<Set<String>>, generate: Boolean, sub: Boolean): Pair<FormGroup, List<List<String>>> {
            val sh = shown(data, sets, generate)
            val rows = (0..5).map { i ->
                val texts = sh[i].map { prefixPron(i, it) }
                val irr = data[i].isNotEmpty() && data[i].any { it !in sets[i] }
                FormRow(subjLabel(i, texts.firstOrNull() ?: "", sub, asp), listOf(FormCell.of(texts, irr)))
            }
            return FormGroup(title, rows) to sh
        }

        fun compound(title: String, key: String, sub: Boolean): FormGroup {
            val rows = (0..5).map { i ->
                val text = pp?.let { prefixPron(i, "${auxP.getValue(key)[i]} ${agr(it, i)}") }
                FormRow(subjLabel(i, text ?: "", sub, asp), listOf(if (text == null) FormCell.EMPTY else FormCell(text)))
            }
            return FormGroup(title, rows)
        }

        val (gPresent, presentShown) = finite("fr.present", presentData, reg.present, canGen, false)
        val (gImparfait, _) = finite("fr.imparfait", imparfaitData, reg.imparfait, canGen, false)
        val (gPs, _) = finite("fr.passesimple", psData, reg.passeSimple, canGen, false)
        val (gFutur, _) = finite("fr.futursimple", futurData, reg.futur, true, false)
        val (gCond, _) = finite("fr.present", condData, reg.cond, true, false)
        val (gSubjP, _) = finite("fr.present", subjPresData, reg.subjPres, canGen, true)
        val (gSubjI, _) = finite("fr.imparfait", subjImpData, reg.subjImp, canGen, true)

        // 命令式：第二人称单数、第一/二人称复数
        val impTuData = q("imperative", "second-person", "singular")
        val impNousData = q("imperative", "first-person", "plural")
        val impVousData = q("imperative", "plural", "second-person")
        val p1 = presentShown[0].firstOrNull()
        val p2 = presentShown[1]
        val tuSet = p2.toSet() + (if (group == 1 || p1?.endsWith("e") == true) p2.map { it.removeSuffix("s") } else emptyList())
        val tuGen = p2.firstOrNull()?.let { if (group == 1 || (p1?.endsWith("e") == true && it.endsWith("s"))) it.removeSuffix("s") else it }
        val impRaw = listOf(
            Triple(impTuData.ifEmpty { listOfNotNull(tuGen) }, impTuData, tuSet),
            Triple(impNousData.ifEmpty { presentShown[3] }, impNousData, presentShown[3].toSet()),
            Triple(impVousData.ifEmpty { presentShown[4] }, impVousData, presentShown[4].toSet()),
        )
        val impLabels = listOf("tu", "nous", "vous")
        fun impText(k: Int, f: String): String {
            if (!pronominal) return f
            val tail = when (k) {
                0 -> if (hasEn) "-t'en" else "-toi"
                1 -> if (hasEn) "-nous-en" else "-nous"
                else -> if (hasEn) "-vous-en" else "-vous"
            }
            return f + tail
        }
        val gImp = FormGroup("fr.present", impRaw.mapIndexed { k, (sh, data, set) ->
            FormRow(impLabels[k], listOf(FormCell.of(sh.map { impText(k, it) }, data.isNotEmpty() && data.any { it !in set })))
        })
        val impPassed = FormGroup("fr.passe", impLabels.indices.map { k ->
            val pi = intArrayOf(1, 3, 4)[k]
            FormRow(impLabels[k], listOf(if (pp == null) FormCell.EMPTY else FormCell("${AUX_IMP.getValue(auxName)[k]} ${agr(pp, pi)}")))
        })

        // 非限定形式
        val infPassed = pp?.let { pronInf("$auxName $it${if (etre) "(e)(s)" else ""}") }
        val partCompose = pp?.let { pronInf("${AUX_PPRES.getValue(auxName)} ${it}${if (etre) "(e)(s)" else ""}") }
        val ppIrr = ppData.isNotEmpty() && ppData.any { it !in reg.pp }
        val ppresIrr = ppresData.isNotEmpty() && ppresData.any { it !in reg.ppres }
        fun cellOf(v: String?): FormCell = if (v == null) FormCell.EMPTY else FormCell(v)
        val nonFinite = FormGroup("fr.nonfini", listOf(
            FormRow("fr.infinitif", listOf(FormCell(hw))),
            FormRow("fr.infinitifpasse", listOf(cellOf(infPassed))),
            FormRow("fr.participepresent", listOf(FormCell.of(ppresShown.map { pronInf(it) }, ppresIrr))),
            FormRow("fr.participepasse", listOf(FormCell.of(ppShown, ppIrr))),
            FormRow("fr.participecompose", listOf(cellOf(partCompose))),
            FormRow("fr.gerondif", listOf(FormCell.of(ppresShown.map { "en " + pronInf(it) }, ppresIrr))),
            FormRow("fr.gerondifpasse", listOf(cellOf(partCompose?.let { "en $it" }))),
        ))

        val tables = listOf(
            InflectionTable("fr.indicatif", listOf(
                gPresent, compound("fr.passecompose", "pres", false), gImparfait, compound("fr.plusqueparfait", "imp", false),
                gPs, compound("fr.passeanterieur", "ps", false), gFutur, compound("fr.futuranterieur", "fut", false),
            )),
            InflectionTable("fr.conditionnel", listOf(gCond, compound("fr.passe", "cond", false))),
            InflectionTable("fr.subjonctif", listOf(
                gSubjP, compound("fr.passe", "sp", true), gSubjI, compound("fr.plusqueparfait", "si", true),
            )),
            InflectionTable("fr.imperatif", listOf(gImp, impPassed)),
            InflectionTable("fr.nonfini", listOf(nonFinite)),
        )

        val summary = buildList {
            if (ppShown.isNotEmpty()) add(SummaryItem("sum.participle", ppShown.joinToString(" / "), ppIrr))
            if (ppresShown.isNotEmpty()) add(SummaryItem("fr.participepresent", ppresShown.joinToString(" / "), ppresIrr))
            add(SummaryItem("sum.aux", auxName))
        }
        val badges = buildList {
            add("fr.group$group")
            add("fr.aux.$auxName")
            if (pronominal) add("fr.pronominal")
        }
        return InflectionView(summary, badges, tables)
    }

    // ---------------------------------------------------------------------------------------------- nouns & adjectives
    private fun regularPlural(hw: String): Set<String> = buildSet {
        add(if (hw.endsWith("s") || hw.endsWith("x") || hw.endsWith("z")) hw else hw + "s")
        if (hw.endsWith("au") || hw.endsWith("eu")) add(hw + "x")
    }

    private fun noun(e: Entry): InflectionView? {
        val ix = FormIndex(e.forms)
        val hw = e.headword
        val skip = setOf("alternative", "diminutive", "multiword-construction", "obsolete", "rare")
        fun bare(vararg tags: String, without: Set<String> = emptySet()): List<String> =
            ix.all(*tags, without = without + skip).filter { ' ' !in it && !IPA.containsMatchIn(it) }
        val plural = bare("plural", without = setOf("feminine"))
        val feminine = bare("feminine", without = setOf("plural"))
        val summary = buildList {
            if (feminine.isNotEmpty()) add(SummaryItem("sum.feminine", feminine.joinToString(" / ")))
            if (plural.isNotEmpty()) add(SummaryItem("sum.plural", plural.joinToString(" / "), plural.any { it !in regularPlural(hw) }))
        }
        if (summary.isEmpty()) return null
        val badges = listOfNotNull(e.gender?.takeIf { it == "m" || it == "f" }?.let { "gender.$it" })
        return InflectionView(summary, badges, emptyList())
    }

    private fun adjective(e: Entry): InflectionView? {
        val ix = FormIndex(e.forms)
        val hw = e.headword
        val skip = setOf("alternative", "diminutive", "multiword-construction", "obsolete", "rare", "comparative", "superlative")
        fun bare(vararg tags: String, without: Set<String> = emptySet()): List<String> =
            ix.all(*tags, without = without + skip).filter { ' ' !in it && !IPA.containsMatchIn(it) }
        val fsg = bare("feminine", "singular").ifEmpty { bare("feminine", without = setOf("plural")) }
        val mpl = bare("masculine", "plural").ifEmpty { bare("plural", without = setOf("feminine")) }
        val fpl = bare("feminine", "plural")
        if (fsg.isEmpty() && mpl.isEmpty() && fpl.isEmpty()) return null
        val regF = setOf(if (hw.endsWith("e")) hw else hw + "e")
        val regMpl = regularPlural(hw)
        val regFpl = (fsg.ifEmpty { regF.toList() }).map { it + "s" }.toSet()
        fun cell(v: List<String>, reg: Set<String>) = FormCell.of(v, v.any { it !in reg })
        val table = FormGroup("gen.forms", listOf(
            FormRow("num.sg", listOf(FormCell(hw), cell(fsg, regF))),
            FormRow("num.pl", listOf(cell(mpl, regMpl), cell(fpl, regFpl))),
        ), columns = listOf("gender.m", "gender.f"))
        val summary = buildList {
            if (fsg.isNotEmpty()) add(SummaryItem("sum.feminine", fsg.joinToString(" / "), fsg.any { it !in regF }))
            if (mpl.isNotEmpty()) add(SummaryItem("sum.plural", mpl.joinToString(" / "), mpl.any { it !in regMpl }))
        }
        return InflectionView(summary, emptyList(), listOf(InflectionTable("gen.forms", listOf(table))))
    }
}
