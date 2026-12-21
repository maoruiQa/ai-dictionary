package dev.aidict.dict.inflection

import dev.aidict.model.Entry

/**
 * 日语：像日语助手的「活用表」。词库里的日语词形很乱（汉字、假名、罗马字混杂，还夹着文语形式），
 * 所以活用形全部由规则生成，词库数据只用来做两件事：判断活用类（一段/五段）和找假名读音。
 * 每个形式显示为「食べます（たべます）」；词条本身是假名、或词库里没有读音时只显示汉字写法。
 * 动词：一段、五段（含 行く、ある、问う、なさる 类的特殊变化）、来る、する / 名词+する；
 * 形容词：い形容词（含 いい）、な形容词。
 */
internal object JapaneseInflection {
    private enum class Kind { ICHIDAN, GODAN, KURU, SURU, ADJ_I, ADJ_NA }

    /** special: iku（行く）、aru（ある）、aru-hon（なさる 类）、u-s（问う）。 */
    private class Cls(val kind: Kind, val special: String? = null)

    private class G(val a: String, val i: String, val e: String, val o: String, val te: String, val ta: String)

    private val GODAN = mapOf(
        'う' to G("わ", "い", "え", "お", "って", "った"), 'く' to G("か", "き", "け", "こ", "いて", "いた"),
        'ぐ' to G("が", "ぎ", "げ", "ご", "いで", "いだ"), 'す' to G("さ", "し", "せ", "そ", "して", "した"),
        'つ' to G("た", "ち", "て", "と", "って", "った"), 'ぬ' to G("な", "に", "ね", "の", "んで", "んだ"),
        'ぶ' to G("ば", "び", "べ", "ぼ", "んで", "んだ"), 'む' to G("ま", "み", "め", "も", "んで", "んだ"),
        'る' to G("ら", "り", "れ", "ろ", "って", "った"),
    )

    private val KANA = Regex("^[\\u3040-\\u309F\\u30A0-\\u30FFー]+$")
    private const val E_ROW = "えけせてねへべめれげぜでぺ"
    private const val I_ROW = "いきしちにひびみりぎじぢぴ"
    private val GODAN_RU = listOf(
        "帰る", "入る", "走る", "知る", "要る", "切る", "減る", "喋る", "滑る", "蹴る", "握る", "限る", "参る", "混じる", "照る",
        "はしる", "はいる", "しゃべる", "すべる", "にぎる", "かぎる", "まいる", "まじる",
    )
    private const val ICHIDAN_KANJI = "見寝居着煮似出得経射鋳干診観試"
    private val HONORIFIC = listOf("なさる", "くださる", "いらっしゃる", "おっしゃる", "ござる", "為さる", "下さる", "仰る", "御座る")
    private val U_S = listOf("問う", "訪う", "請う", "乞う", "恋う")
    private val NA_ENDING_I = listOf("きれい", "綺麗", "奇麗", "嫌い", "きらい", "ゆかい", "愉快", "せいけつ", "清潔", "ふけつ", "不潔")

    private val BASIC = listOf(
        "ja.dict" to "dict", "ja.renyou" to "renyou", "ja.nai" to "nai", "ja.nakatta" to "nakatta", "ja.ta" to "ta",
        "ja.te" to "te", "ja.ba" to "ba", "ja.tara" to "tara", "ja.volitional" to "vol", "ja.imperative" to "imp",
        "ja.prohibitive" to "proh", "ja.tai" to "tai",
    )
    private val POLITE = listOf(
        "ja.masu" to "masu", "ja.masen" to "masen", "ja.mashita" to "mashita", "ja.masendeshita" to "masendeshita",
        "ja.mashou" to "mashou",
    )
    private val DERIVED = listOf("ja.potential" to "pot", "ja.passive" to "pas", "ja.causative" to "cau", "ja.causpass" to "cp")

    fun build(e: Entry): InflectionView? = when {
        e.pos == "adj" -> adjective(e)
        e.pos == "verb" || e.tagValues("jaclass").any { it.startsWith("v") } -> verb(e)
        else -> null
    }

    // ---------------------------------------------------------------------------------------------- helpers
    private fun isKana(c: Char) = KANA.matches(c.toString())
    private fun isAllKana(s: String) = s.isNotEmpty() && KANA.matches(s)
    private fun isKanji(c: Char) = c in '\u4E00'..'\u9FFF' || c == '々'
    private fun toHira(c: Char): Char = if (c in '\u30A1'..'\u30F6') c - 0x60 else c

    private fun text(k: String, r: String?): String = if (r == null || r == k) k else "$k（$r）"

    /** 读音：词库里的纯假名词形（优先带 terminative/kana/hiragana 标签、且送假名与词条一致的）。 */
    private fun reading(hw: String, ix: FormIndex): String? {
        if (isAllKana(hw)) return null
        val tail = hw.takeLastWhile { isKana(it) }
        val kanaForms = ix.forms().filter { KANA.matches(it.form.trim()) }
        val tagged = setOf("terminative", "kana", "hiragana", "attributive")
        if (tail.isEmpty()) {
            return kanaForms.firstOrNull { f -> f.tags.isEmpty() || f.tags.any { it == "kana" || it == "hiragana" } }?.form?.trim()
        }
        fun ok(f: String) = f.endsWith(tail) && f.length >= tail.length
        return kanaForms.firstOrNull { f -> f.tags.any { it in tagged } && ok(f.form.trim()) }?.form?.trim()
            ?: kanaForms.firstOrNull { ok(it.form.trim()) }?.form?.trim()
    }

    // ---------------------------------------------------------------------------------------------- class inference
    private fun decideRu(hw: String, ix: FormIndex): Cls {
        val stem = hw.dropLast(1)
        val neg = ix.forms().firstOrNull { f ->
            f.tags.toSet() == setOf("negative") && f.form.endsWith("ない") && f.form.startsWith(stem)
        }?.form
        if (neg != null) return if (neg.endsWith("らない")) Cls(Kind.GODAN) else Cls(Kind.ICHIDAN)
        if (GODAN_RU.any { hw.endsWith(it) }) return Cls(Kind.GODAN)
        if (hw.length < 2) return Cls(Kind.GODAN)
        val c = hw[hw.length - 2]
        val h = toHira(c)
        return when {
            h in E_ROW || h in I_ROW -> Cls(Kind.ICHIDAN)
            isKanji(c) -> if (c in ICHIDAN_KANJI) Cls(Kind.ICHIDAN) else Cls(Kind.GODAN)
            else -> Cls(Kind.GODAN)
        }
    }

    /** 返回活用类和词典形（名词 + する 时补上 する）。 */
    private fun verbClass(e: Entry, hw: String, ix: FormIndex): Pair<Cls, String>? {
        val jc = e.tagValues("jaclass").firstOrNull()
        if (jc != null) {
            when {
                jc == "v1" || jc == "v1-s" -> return Cls(Kind.ICHIDAN) to hw
                jc == "vk" -> return Cls(Kind.KURU) to hw
                jc.startsWith("vs") -> return Cls(Kind.SURU) to (if (hw.endsWith("する")) hw else hw + "する")
                jc == "v5k-s" -> return Cls(Kind.GODAN, "iku") to hw
                jc == "v5r-i" -> return Cls(Kind.GODAN, "aru") to hw
                jc == "v5u-s" -> return Cls(Kind.GODAN, "u-s") to hw
                jc == "v5aru" -> return Cls(Kind.GODAN, "aru-hon") to hw
                jc.startsWith("v5") && hw.lastOrNull() in GODAN.keys -> return Cls(Kind.GODAN) to hw
            }
        }
        val last = hw.lastOrNull() ?: return null
        return when {
            hw.endsWith("出来る") -> Cls(Kind.ICHIDAN) to hw
            hw == "くる" || hw.endsWith("来る") || hw.endsWith("來る") || hw.endsWith("てくる") -> Cls(Kind.KURU) to hw
            hw.endsWith("する") -> Cls(Kind.SURU) to hw
            HONORIFIC.any { hw.endsWith(it) } -> Cls(Kind.GODAN, "aru-hon") to hw
            hw == "ある" || hw == "有る" || hw == "在る" -> Cls(Kind.GODAN, "aru") to hw
            hw.endsWith("行く") || hw == "いく" || hw == "ゆく" || hw.endsWith("ていく") || hw.endsWith("てゆく") ->
                Cls(Kind.GODAN, "iku") to hw
            U_S.any { hw.endsWith(it) } -> Cls(Kind.GODAN, "u-s") to hw
            last == 'る' -> decideRu(hw, ix) to hw
            last in GODAN.keys -> Cls(Kind.GODAN) to hw
            else -> null
        }
    }

    // ---------------------------------------------------------------------------------------------- conjugation
    private fun conj(cls: Cls, s: String): Map<String, String?> {
        val renyou: String
        val aNai: String
        val te: String
        val ta: String
        val eStem: String
        val vol: String
        val imp: String
        var pot: String?
        var pas: String?
        var cau: String?
        var cp: String?
        when (cls.kind) {
            Kind.ICHIDAN -> {
                val b = s.dropLast(1)
                renyou = b; aNai = b + "ない"; te = b + "て"; ta = b + "た"; eStem = b + "れ"; vol = b + "よう"; imp = b + "ろ"
                pot = b + "られる"; pas = b + "られる"; cau = b + "させる"; cp = b + "させられる"
            }
            Kind.GODAN -> {
                val b = s.dropLast(1)
                val g = GODAN.getValue(s.last())
                val a = b + g.a
                renyou = b + g.i; eStem = b + g.e; vol = b + g.o + "う"; imp = b + g.e
                var teForm = b + g.te
                var taForm = b + g.ta
                when (cls.special) {
                    "iku" -> { teForm = b + "って"; taForm = b + "った" }
                    "u-s" -> { teForm = b + "うて"; taForm = b + "うた" }
                }
                te = teForm; ta = taForm
                aNai = if (cls.special == "aru") {
                    val cut = if (s.endsWith("ある") || s.endsWith("有る") || s.endsWith("在る")) 2 else 1
                    s.dropLast(cut) + "ない"
                } else a + "ない"
                pot = b + g.e + "る"; pas = a + "れる"; cau = a + "せる"
                cp = if (s.last() == 'す') a + "せられる" else a + "せられる / " + a + "される"
                if (cls.special == "aru") { pot = null; pas = null; cau = null; cp = null }
            }
            Kind.KURU -> {
                val p = s.dropLast(2)
                val kana = s.endsWith("くる")
                val ki = if (kana) "き" else "来"
                val ko = if (kana) "こ" else "来"
                val ku = if (kana) "く" else "来"
                renyou = p + ki; aNai = p + ko + "ない"; te = p + ki + "て"; ta = p + ki + "た"; eStem = p + ku + "れ"
                vol = p + ko + "よう"; imp = p + ko + "い"
                pot = p + ko + "られる"; pas = p + ko + "られる"; cau = p + ko + "させる"; cp = p + ko + "させられる"
            }
            else -> { // SURU
                val p = s.dropLast(2)
                renyou = p + "し"; aNai = p + "しない"; te = p + "して"; ta = p + "した"; eStem = p + "すれ"
                vol = p + "しよう"; imp = p + "しろ"
                pot = p + "できる"; pas = p + "される"; cau = p + "させる"; cp = p + "させられる"
            }
        }
        val renyouForm = if (cls.special == "aru-hon") s.dropLast(1) + "い" else renyou
        val impForm = if (cls.special == "aru-hon") s.dropLast(1) + "い" else imp
        return linkedMapOf(
            "dict" to s, "renyou" to renyouForm, "nai" to aNai, "nakatta" to aNai.dropLast(1) + "かった", "ta" to ta, "te" to te,
            "ba" to eStem + "ば", "tara" to ta + "ら", "vol" to vol, "imp" to impForm, "proh" to s + "な",
            "tai" to renyouForm + "たい", "masu" to renyouForm + "ます", "masen" to renyouForm + "ません",
            "mashita" to renyouForm + "ました", "masendeshita" to renyouForm + "ませんでした", "mashou" to renyouForm + "ましょう",
            "pot" to pot, "pas" to pas, "cau" to cau, "cp" to cp,
        )
    }

    private fun irregularRows(cls: Cls): Set<String> = when {
        cls.kind == Kind.KURU || cls.kind == Kind.SURU ->
            setOf("renyou", "nai", "nakatta", "ta", "te", "ba", "tara", "vol", "imp", "tai", "masu", "masen", "mashita",
                "masendeshita", "mashou", "pot", "pas", "cau", "cp")
        cls.special == "iku" || cls.special == "u-s" -> setOf("te", "ta", "tara")
        cls.special == "aru" -> setOf("nai", "nakatta")
        cls.special == "aru-hon" -> setOf("renyou", "imp", "tai", "masu", "masen", "mashita", "masendeshita", "mashou")
        else -> emptySet()
    }

    // ---------------------------------------------------------------------------------------------- verbs
    private fun verb(e: Entry): InflectionView? {
        val hw = e.headword.trim()
        if (hw.isEmpty() || ' ' in hw) return null
        val ix = FormIndex(e.forms)
        val (cls, dict) = verbClass(e, hw, ix) ?: return null
        val rd = reading(hw, ix)?.let { if (dict != hw && !it.endsWith("する")) it + "する" else it }
        val kanji = conj(cls, dict)
        val kana = rd?.let { r -> runCatching { conj(cls, r) }.getOrNull() }
        val irr = irregularRows(cls)

        fun cell(key: String): FormCell {
            val k = kanji[key] ?: return FormCell.EMPTY
            val variants = k.split(" / ")
            val rs = kana?.get(key)?.split(" / ")
            val texts = variants.mapIndexed { i, v -> text(v, rs?.getOrNull(i)) }
            return FormCell.of(texts, key in irr)
        }
        fun group(title: String, rows: List<Pair<String, String>>) =
            FormGroup(title, rows.map { (label, key) -> FormRow(label, listOf(cell(key))) })

        val table = InflectionTable("ja.verb", listOf(
            group("ja.basic", BASIC), group("ja.polite", POLITE), group("ja.derived", DERIVED),
        ))
        val summary = listOf("sum.masu" to "masu", "sum.te" to "te", "sum.ta" to "ta", "sum.nai" to "nai").map { (label, key) ->
            val c = cell(key)
            SummaryItem(label, c.text, c.irregular)
        }
        val tags = e.tags.map { it.lowercase() }
        val badges = buildList {
            add(when (cls.kind) {
                Kind.ICHIDAN -> "ja.ichidan"
                Kind.GODAN -> "ja.godan"
                Kind.KURU -> "ja.kuru"
                else -> "ja.suru"
            })
            if ("vt" in tags || "transitive" in tags) add("ja.transitive")
            if ("vi" in tags || "intransitive" in tags) add("ja.intransitive")
        }
        return InflectionView(summary, badges, listOf(table))
    }

    // ---------------------------------------------------------------------------------------------- adjectives
    private fun adjective(e: Entry): InflectionView? {
        val hw = e.headword.trim()
        if (hw.length < 2 || ' ' in hw) return null
        val ix = FormIndex(e.forms)
        val jc = e.tagValues("jaclass").firstOrNull()
        val naByList = NA_ENDING_I.any { hw.endsWith(it) }
        val isI = when {
            jc == "adj-na" -> false
            jc == "adj-i" || jc == "adj-ix" -> true
            else -> hw.endsWith("い") && !naByList
        }
        val rd = reading(hw, ix)
        val badges = listOf(if (isI) "ja.adj-i" else "ja.adj-na")
        return if (isI) iAdjective(hw, rd, jc == "adj-ix" || hw.endsWith("いい") || rd?.endsWith("いい") == true, badges)
        else naAdjective(hw, rd, badges)
    }

    private fun iAdjective(hw: String, rd: String?, ii: Boolean, badges: List<String>): InflectionView {
        fun forms(s: String): Map<String, String> {
            val stem = if (s.endsWith("いい")) s.dropLast(2) + "よ" else s.dropLast(1)
            return linkedMapOf(
                "dict" to s, "nai" to stem + "くない", "nakatta" to stem + "くなかった", "ta" to stem + "かった",
                "te" to stem + "くて", "ba" to stem + "ければ", "tara" to stem + "かったら", "adv" to stem + "く",
                "noun" to stem + "さ", "sou" to stem + "そう", "desu" to s + "です", "desunai" to stem + "くないです",
                "desuta" to stem + "かったです", "desunakatta" to stem + "くなかったです",
            )
        }
        val k = forms(hw)
        val r = rd?.takeIf { it.length >= 2 }?.let { forms(it) }
        fun cell(key: String): FormCell =
            FormCell(text(k.getValue(key), r?.get(key)), ii && key != "dict" && key != "desu")
        fun group(title: String, rows: List<Pair<String, String>>) =
            FormGroup(title, rows.map { (label, key) -> FormRow(label, listOf(cell(key))) })
        val table = InflectionTable("ja.adj", listOf(
            group("ja.basic", listOf(
                "ja.dict" to "dict", "ja.nai" to "nai", "ja.nakatta" to "nakatta", "ja.ta" to "ta", "ja.te" to "te",
                "ja.ba" to "ba", "ja.tara" to "tara", "ja.adverbial" to "adv", "ja.noun" to "noun", "ja.sou" to "sou",
            )),
            group("ja.polite", listOf(
                "ja.desu" to "desu", "ja.desu.nai" to "desunai", "ja.desu.ta" to "desuta", "ja.desu.nakatta" to "desunakatta",
            )),
        ))
        val summary = listOf("sum.nai" to "nai", "sum.ta" to "ta", "sum.te" to "te").map { (label, key) ->
            val c = cell(key)
            SummaryItem(label, c.text, c.irregular)
        }
        return InflectionView(summary, badges, listOf(table))
    }

    private fun naAdjective(hw: String, rd: String?, badges: List<String>): InflectionView {
        fun forms(s: String): Map<String, String> = linkedMapOf(
            "da" to s + "だ", "desu" to s + "です", "dewanai" to s + "ではない", "janai" to s + "じゃない",
            "datta" to s + "だった", "dewanakatta" to s + "ではなかった", "de" to s + "で", "nara" to s + "なら",
            "attr" to s + "な", "adv" to s + "に",
        )
        val k = forms(hw)
        val r = rd?.let { forms(it) }
        fun cell(key: String) = FormCell(text(k.getValue(key), r?.get(key)))
        val rows = listOf(
            "ja.da" to "da", "ja.desu" to "desu", "ja.dewanai" to "dewanai", "ja.janai" to "janai", "ja.datta" to "datta",
            "ja.dewanakatta" to "dewanakatta", "ja.de" to "de", "ja.nara" to "nara", "ja.attributive" to "attr",
            "ja.adverbial" to "adv",
        )
        val table = InflectionTable("ja.adj", listOf(
            FormGroup("ja.basic", rows.map { (label, key) -> FormRow(label, listOf(cell(key))) }),
        ))
        val summary = listOf("sum.nai" to "dewanai", "sum.ta" to "datta", "sum.te" to "de").map { (label, key) ->
            SummaryItem(label, cell(key).text)
        }
        return InflectionView(summary, badges, listOf(table))
    }
}
