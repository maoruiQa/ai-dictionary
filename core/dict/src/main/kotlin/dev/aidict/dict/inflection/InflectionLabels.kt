package dev.aidict.dict.inflection

/**
 * 变位表标题/标签的中英文文本。键不在表里时：以 "tag." 开头的取标签名本身，其余原样返回（人称代词等）。
 * 用 " · " 连接的多个键逐个翻译。
 */
object InflectionLabels {
    fun text(key: String, uiLang: String): String {
        if (" · " in key) return key.split(" · ").joinToString(" · ") { text(it, uiLang) }
        val zh = uiLang.startsWith("zh")
        (if (zh) ZH[key] else EN[key])?.let { return it }
        if (key.startsWith("tag.")) {
            val tag = key.removePrefix("tag.")
            return (if (zh) TAG_ZH[tag] else null) ?: tag.replace('-', ' ')
        }
        return key
    }

    private val ZH = mapOf(
        // 通用
        "gender.m" to "阳性", "gender.f" to "阴性", "gender.n" to "中性", "gender.c" to "通性",
        "num.sg" to "单数", "num.pl" to "复数",
        "sum.present3" to "现在时三单", "sum.preterite" to "过去时", "sum.perfect" to "现在完成时",
        "sum.genitive" to "单数第二格", "sum.plural" to "复数", "sum.comparative" to "比较级",
        "sum.superlative" to "最高级", "sum.participle" to "过去分词", "sum.gerund" to "副动词",
        "sum.present1" to "现在时第一人称", "sum.masu" to "ます形", "sum.te" to "て形", "sum.ta" to "た形",
        "sum.nai" to "ない形",
        "pn.fsg" to "第一人称单数", "pn.ssg" to "第二人称单数", "pn.tsg" to "第三人称单数",
        "pn.fpl" to "第一人称复数", "pn.spl" to "第二人称复数", "pn.tpl" to "第三人称复数",
        "pn.f" to "第一人称", "pn.s" to "第二人称", "pn.t" to "第三人称",
        "gen.forms" to "词形变化", "gen.decl" to "变格", "gen.form" to "词形",
        // 英语
        "en.plural" to "复数", "en.third" to "第三人称单数", "en.ing" to "现在分词", "en.past" to "过去式",
        "en.pp" to "过去分词",
        // 德语
        "de.indikativ" to "直陈式 Indikativ", "de.konj1" to "第一虚拟式 Konjunktiv I",
        "de.konj2" to "第二虚拟式 Konjunktiv II", "de.imperativ.table" to "命令式与非限定形式",
        "de.imperativ" to "命令式 Imperativ", "de.infinit" to "不定式与分词",
        "de.praesens" to "现在时 Präsens", "de.praeteritum" to "过去时 Präteritum", "de.perfekt" to "现在完成时 Perfekt",
        "de.plusquamperfekt" to "过去完成时 Plusquamperfekt", "de.futur1" to "第一将来时 Futur I",
        "de.futur2" to "第二将来时 Futur II",
        "de.inf1" to "不定式 Infinitiv I", "de.zuinf" to "zu 不定式", "de.inf2" to "完成不定式 Infinitiv II",
        "de.part1" to "第一分词 Partizip I", "de.part2" to "第二分词 Partizip II",
        "de.strong" to "强变化动词", "de.weak" to "弱变化动词", "de.mixed" to "混合变化动词", "de.irregular" to "不规则动词",
        "de.aux.haben" to "助动词 haben", "de.aux.sein" to "助动词 sein", "de.separable" to "可分动词",
        "de.decl" to "名词变格", "de.def" to "定冠词", "de.indef" to "不定冠词",
        "case.nom" to "第一格 Nom.", "case.gen" to "第二格 Gen.", "case.dat" to "第三格 Dat.", "case.akk" to "第四格 Akk.",
        "de.nounweak" to "弱变化名词", "de.noplural" to "无复数",
        "de.adjdecl" to "形容词变格", "de.adj.strong" to "强变化（无冠词）", "de.adj.weak" to "弱变化（定冠词）",
        "de.adj.mixed" to "混合变化（不定冠词）",
        // 法语
        "fr.indicatif" to "直陈式 Indicatif", "fr.subjonctif" to "虚拟式 Subjonctif", "fr.conditionnel" to "条件式 Conditionnel",
        "fr.imperatif" to "命令式 Impératif", "fr.nonfini" to "不定式与分词",
        "fr.present" to "现在时 Présent", "fr.passecompose" to "复合过去时 Passé composé", "fr.imparfait" to "未完成过去时 Imparfait",
        "fr.plusqueparfait" to "愈过去时 Plus-que-parfait", "fr.passesimple" to "简单过去时 Passé simple",
        "fr.passeanterieur" to "先过去时 Passé antérieur", "fr.futursimple" to "简单将来时 Futur simple",
        "fr.futuranterieur" to "先将来时 Futur antérieur", "fr.passe" to "过去时 Passé",
        "fr.infinitif" to "不定式 Infinitif", "fr.infinitifpasse" to "过去不定式", "fr.participepresent" to "现在分词",
        "fr.participepasse" to "过去分词", "fr.participecompose" to "复合过去分词", "fr.gerondif" to "副动词 Gérondif",
        "fr.group1" to "第一组动词", "fr.group2" to "第二组动词", "fr.group3" to "第三组动词",
        "fr.aux.avoir" to "助动词 avoir", "fr.aux.être" to "助动词 être", "fr.pronominal" to "代词式动词",
        // 西班牙语
        "es.indicativo" to "陈述式 Indicativo", "es.subjuntivo" to "虚拟式 Subjuntivo", "es.imperativo" to "命令式 Imperativo",
        "es.nopersonal" to "非人称形式", "es.presente" to "现在时 Presente", "es.preterito" to "简单过去时 Pretérito indefinido",
        "es.imperfecto" to "过去未完成时 Pretérito imperfecto", "es.futuro" to "将来时 Futuro", "es.condicional" to "条件式 Condicional",
        "es.perfecto" to "现在完成时 Pretérito perfecto", "es.pluscuamperfecto" to "过去完成时 Pluscuamperfecto",
        "es.anterior" to "先过去时 Pretérito anterior", "es.futuroperfecto" to "将来完成时 Futuro perfecto",
        "es.condicionalperfecto" to "条件完成时 Condicional perfecto", "es.imperfecto.ra" to "过去未完成时（-ra）",
        "es.imperfecto.se" to "过去未完成时（-se）", "es.pluscuamperfecto.ra" to "过去完成时（-ra）",
        "es.pluscuamperfecto.se" to "过去完成时（-se）", "es.afirmativo" to "肯定命令式", "es.negativo" to "否定命令式",
        "es.infinitivo" to "原形 Infinitivo", "es.gerundio" to "副动词 Gerundio", "es.participio" to "过去分词 Participio",
        "es.regular" to "规则动词", "es.irregular" to "不规则动词", "es.reflexive" to "自复动词",
        // 日语
        "ja.verb" to "动词活用", "ja.adj" to "形容词活用", "ja.basic" to "基本活用", "ja.polite" to "敬体", "ja.derived" to "派生形",
        "ja.dict" to "辞书形", "ja.masu" to "ます形", "ja.masen" to "ません", "ja.mashita" to "ました",
        "ja.masendeshita" to "ませんでした", "ja.nai" to "ない形", "ja.nakatta" to "なかった", "ja.ta" to "た形",
        "ja.te" to "て形", "ja.ba" to "假定形（ば）", "ja.tara" to "たら形", "ja.potential" to "可能形", "ja.passive" to "被动形",
        "ja.causative" to "使役形", "ja.causpass" to "使役被动形", "ja.volitional" to "意志形", "ja.imperative" to "命令形",
        "ja.prohibitive" to "禁止形", "ja.tai" to "たい形", "ja.renyou" to "连用形", "ja.mizen" to "未然形",
        "ja.adverbial" to "副词形", "ja.attributive" to "连体形", "ja.desu" to "です形", "ja.noun" to "名词化",
        "ja.godan" to "五段动词", "ja.ichidan" to "一段动词", "ja.suru" to "サ变动词", "ja.kuru" to "カ变动词",
        "ja.adj-i" to "イ形容词", "ja.adj-na" to "ナ形容词",
        "ja.transitive" to "他动词", "ja.intransitive" to "自动词", "ja.sou" to "そう形（看起来）", "ja.mashou" to "ましょう",
        "ja.desu.nai" to "否定です形", "ja.desu.ta" to "过去です形", "ja.desu.nakatta" to "过去否定です形",
        "ja.da" to "だ（断定）", "ja.dewanai" to "ではない", "ja.janai" to "じゃない", "ja.datta" to "だった",
        "ja.dewanakatta" to "ではなかった", "ja.de" to "で（连用）", "ja.nara" to "なら（假定）",
        // 法语/西语补充
        "fr.gerondifpasse" to "过去副动词 Gérondif passé", "sum.aux" to "助动词", "sum.feminine" to "阴性形式",
        "es.infinitivocompuesto" to "复合原形 Infinitivo compuesto", "es.gerundiocompuesto" to "复合副动词 Gerundio compuesto",
    )

    private val EN = mapOf(
        "gender.m" to "masculine", "gender.f" to "feminine", "gender.n" to "neuter", "gender.c" to "common",
        "num.sg" to "singular", "num.pl" to "plural",
        "sum.present3" to "3rd sg. present", "sum.preterite" to "past", "sum.perfect" to "perfect",
        "sum.genitive" to "genitive sg.", "sum.plural" to "plural", "sum.comparative" to "comparative",
        "sum.superlative" to "superlative", "sum.participle" to "past participle", "sum.gerund" to "gerund",
        "sum.present1" to "1st sg. present", "sum.masu" to "-masu", "sum.te" to "-te", "sum.ta" to "-ta", "sum.nai" to "-nai",
        "pn.fsg" to "1st sg.", "pn.ssg" to "2nd sg.", "pn.tsg" to "3rd sg.", "pn.fpl" to "1st pl.", "pn.spl" to "2nd pl.",
        "pn.tpl" to "3rd pl.", "pn.f" to "1st person", "pn.s" to "2nd person", "pn.t" to "3rd person",
        "gen.forms" to "Forms", "gen.decl" to "Declension", "gen.form" to "form",
        "en.plural" to "plural", "en.third" to "3rd person sg.", "en.ing" to "present participle", "en.past" to "past",
        "en.pp" to "past participle",
        "de.indikativ" to "Indikativ", "de.konj1" to "Konjunktiv I", "de.konj2" to "Konjunktiv II",
        "de.imperativ.table" to "Imperative & non-finite", "de.imperativ" to "Imperativ", "de.infinit" to "Infinitives & participles",
        "de.praesens" to "Präsens", "de.praeteritum" to "Präteritum", "de.perfekt" to "Perfekt",
        "de.plusquamperfekt" to "Plusquamperfekt", "de.futur1" to "Futur I", "de.futur2" to "Futur II",
        "de.inf1" to "Infinitiv I", "de.zuinf" to "zu-Infinitiv", "de.inf2" to "Infinitiv II", "de.part1" to "Partizip I",
        "de.part2" to "Partizip II", "de.strong" to "strong verb", "de.weak" to "weak verb", "de.mixed" to "mixed verb",
        "de.irregular" to "irregular verb", "de.aux.haben" to "aux. haben", "de.aux.sein" to "aux. sein",
        "de.separable" to "separable", "de.decl" to "Declension", "de.def" to "definite article",
        "de.indef" to "indefinite article", "case.nom" to "Nominativ", "case.gen" to "Genitiv", "case.dat" to "Dativ",
        "case.akk" to "Akkusativ", "de.nounweak" to "weak noun", "de.noplural" to "no plural",
        "de.adjdecl" to "Adjective declension", "de.adj.strong" to "strong (no article)",
        "de.adj.weak" to "weak (definite article)", "de.adj.mixed" to "mixed (indefinite article)",
        "fr.indicatif" to "Indicatif", "fr.subjonctif" to "Subjonctif", "fr.conditionnel" to "Conditionnel",
        "fr.imperatif" to "Impératif", "fr.nonfini" to "Infinitive & participles", "fr.present" to "Présent",
        "fr.passecompose" to "Passé composé", "fr.imparfait" to "Imparfait", "fr.plusqueparfait" to "Plus-que-parfait",
        "fr.passesimple" to "Passé simple", "fr.passeanterieur" to "Passé antérieur", "fr.futursimple" to "Futur simple",
        "fr.futuranterieur" to "Futur antérieur", "fr.passe" to "Passé", "fr.infinitif" to "Infinitif",
        "fr.infinitifpasse" to "Infinitif passé", "fr.participepresent" to "Participe présent",
        "fr.participepasse" to "Participe passé", "fr.participecompose" to "Participe passé composé",
        "fr.gerondif" to "Gérondif", "fr.group1" to "1st group", "fr.group2" to "2nd group", "fr.group3" to "3rd group",
        "fr.aux.avoir" to "aux. avoir", "fr.aux.être" to "aux. être", "fr.pronominal" to "pronominal",
        "es.indicativo" to "Indicativo", "es.subjuntivo" to "Subjuntivo", "es.imperativo" to "Imperativo",
        "es.nopersonal" to "Non-personal forms", "es.presente" to "Presente", "es.preterito" to "Pretérito indefinido",
        "es.imperfecto" to "Pretérito imperfecto", "es.futuro" to "Futuro", "es.condicional" to "Condicional",
        "es.perfecto" to "Pretérito perfecto", "es.pluscuamperfecto" to "Pluscuamperfecto", "es.anterior" to "Pretérito anterior",
        "es.futuroperfecto" to "Futuro perfecto", "es.condicionalperfecto" to "Condicional perfecto",
        "es.imperfecto.ra" to "Imperfecto (-ra)", "es.imperfecto.se" to "Imperfecto (-se)",
        "es.pluscuamperfecto.ra" to "Pluscuamperfecto (-ra)", "es.pluscuamperfecto.se" to "Pluscuamperfecto (-se)",
        "es.afirmativo" to "Afirmativo", "es.negativo" to "Negativo", "es.infinitivo" to "Infinitivo",
        "es.gerundio" to "Gerundio", "es.participio" to "Participio", "es.regular" to "regular verb",
        "es.irregular" to "irregular verb", "es.reflexive" to "reflexive",
        "ja.verb" to "Verb conjugation", "ja.adj" to "Adjective conjugation", "ja.basic" to "Basic", "ja.polite" to "Polite",
        "ja.derived" to "Derived", "ja.dict" to "dictionary form", "ja.masu" to "-masu", "ja.masen" to "-masen",
        "ja.mashita" to "-mashita", "ja.masendeshita" to "-masen deshita", "ja.nai" to "-nai", "ja.nakatta" to "-nakatta",
        "ja.ta" to "-ta", "ja.te" to "-te", "ja.ba" to "-ba conditional", "ja.tara" to "-tara", "ja.potential" to "potential",
        "ja.passive" to "passive", "ja.causative" to "causative", "ja.causpass" to "causative-passive",
        "ja.volitional" to "volitional", "ja.imperative" to "imperative", "ja.prohibitive" to "prohibitive",
        "ja.tai" to "-tai", "ja.renyou" to "continuative stem", "ja.mizen" to "irrealis stem", "ja.adverbial" to "adverbial",
        "ja.attributive" to "attributive", "ja.desu" to "-desu", "ja.noun" to "noun (-sa)", "ja.godan" to "godan verb",
        "ja.ichidan" to "ichidan verb", "ja.suru" to "suru verb", "ja.kuru" to "kuru verb", "ja.adj-i" to "i-adjective",
        "ja.adj-na" to "na-adjective",
        "ja.transitive" to "transitive", "ja.intransitive" to "intransitive", "ja.sou" to "-sou (looks)", "ja.mashou" to "-mashou",
        "ja.desu.nai" to "-kunai desu", "ja.desu.ta" to "-katta desu", "ja.desu.nakatta" to "-kunakatta desu",
        "ja.da" to "-da", "ja.dewanai" to "-dewa nai", "ja.janai" to "-ja nai", "ja.datta" to "-datta",
        "ja.dewanakatta" to "-dewa nakatta", "ja.de" to "-de", "ja.nara" to "-nara",
        "fr.gerondifpasse" to "Gérondif passé", "sum.aux" to "auxiliary", "sum.feminine" to "feminine",
        "es.infinitivocompuesto" to "Infinitivo compuesto", "es.gerundiocompuesto" to "Gerundio compuesto",
    )

    /** 维基词典语法标签的中文名（通用分组用）。 */
    private val TAG_ZH = mapOf(
        "present" to "现在时", "past" to "过去时", "preterite" to "过去时", "imperfect" to "未完成过去时",
        "perfect" to "完成时", "pluperfect" to "过去完成时", "future" to "将来时", "conditional" to "条件式",
        "subjunctive" to "虚拟式", "imperative" to "命令式", "indicative" to "直陈式", "participle" to "分词",
        "gerund" to "副动词", "infinitive" to "不定式", "nominative" to "主格", "genitive" to "属格", "dative" to "与格",
        "accusative" to "宾格", "instrumental" to "工具格", "prepositional" to "前置格", "locative" to "位格",
        "vocative" to "呼格", "ablative" to "夺格", "partitive" to "部分格", "plural" to "复数", "singular" to "单数",
        "dual" to "双数", "masculine" to "阳性", "feminine" to "阴性", "neuter" to "中性", "comparative" to "比较级",
        "superlative" to "最高级", "diminutive" to "指小形式", "augmentative" to "指大形式", "perfective" to "完成体",
        "imperfective" to "未完成体", "short-form" to "短尾", "animate" to "有生", "inanimate" to "无生",
        "active" to "主动", "passive" to "被动", "reflexive" to "反身", "negative" to "否定", "polite" to "敬体",
        "formal" to "正式", "informal" to "非正式", "adverbial" to "副词形", "causative" to "使役", "potential" to "可能",
        "volitional" to "意志形", "conjunctive" to "连接形", "attributive" to "连体形", "predicative" to "表语形",
        "stem" to "词干", "definite" to "定指", "indefinite" to "不定指", "possessive" to "领属",
        "first-person" to "第一人称", "second-person" to "第二人称", "third-person" to "第三人称",
        "anterior" to "先过去时", "historic" to "简单过去时", "aorist" to "不定过去时", "continuous" to "进行时",
        "progressive" to "进行时", "habitual" to "习惯体", "optative" to "愿望式", "hortative" to "劝告式",
    )
}
