package dev.aidict.dict.inflection

import dev.aidict.model.Entry
import dev.aidict.model.Form
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 测试数据由 tools/packbuilder/make_inflection_fixtures.py 用真实的 kaikki 词条和词库转换器生成。 */
internal fun fixture(name: String): Entry {
    val text = requireNotNull(InflectionTest::class.java.getResource("/inflection/$name.json")) { "fixture $name" }.readText()
    return Json { ignoreUnknownKeys = true }.decodeFromString(Entry.serializer(), text)
}

internal fun InflectionView.group(table: String, group: String): FormGroup =
    tables.first { it.title == table }.groups.first { it.title == group }

internal fun FormGroup.cell(row: String, col: Int = 0): FormCell = rows.first { it.label == row }.cells[col]

internal fun InflectionView.summary(label: String): SummaryItem = summary.first { it.label == label }

internal fun entry(headword: String, lang: String, pos: String, forms: List<Pair<String, List<String>>>,
                   gender: String? = null, tags: List<String> = emptyList()) =
    Entry(headword = headword, lang = lang, glossLang = "en", pos = pos, gender = gender, tags = tags,
        forms = forms.map { (f, t) -> Form(f, t) })

class InflectionTest {
    @Test
    fun germanStrongVerbFromRealData() {
        val v = assertNotNull(Inflections.build(fixture("de-gehen-verb")))
        assertTrue("de.strong" in v.badges && "de.aux.sein" in v.badges, v.badges.toString())
        assertEquals(SummaryItem("sum.preterite", "ging", irregular = true), v.summary("sum.preterite"))
        assertEquals("ist gegangen", v.summary("sum.perfect").value)
        assertFalse(v.summary("sum.present3").irregular)

        val praes = v.group("de.indikativ", "de.praesens")
        assertEquals(FormCell("gehe"), praes.cell("ich"))
        assertEquals(FormCell("gehst"), praes.cell("du"))
        assertTrue(v.group("de.indikativ", "de.praeteritum").cell("ich").irregular)
        assertEquals("bin gegangen", v.group("de.indikativ", "de.perfekt").cell("ich").text)
        assertEquals("wird gehen", v.group("de.indikativ", "de.futur1").cell("er/sie/es").text)
        assertEquals("ginge", v.group("de.konj2", "de.praeteritum").cell("ich").text)
        assertEquals("sei gegangen", v.group("de.konj1", "de.perfekt").cell("ich").text)
        val nonFinite = v.group("de.imperativ.table", "de.infinit")
        assertEquals("zu gehen", nonFinite.cell("de.zuinf").text)
        assertEquals("gegangen sein", nonFinite.cell("de.inf2").text)
        assertTrue(nonFinite.cell("de.part2").irregular)
        assertEquals("geh / gehe", v.group("de.imperativ.table", "de.imperativ").cell("du").text)
    }

    @Test
    fun germanWeakVerbGeneratesCompoundTensesAndNothingIrregular() {
        val slots = PERSON_SLOTS.zip(listOf("mache", "machst", "macht", "machen", "macht", "machen"))
        val pret = PERSON_SLOTS.zip(listOf("machte", "machtest", "machte", "machten", "machtet", "machten"))
        val forms = slots.map { (s, f) -> f to listOf("indicative", "present", s.first, s.second) } +
            pret.map { (s, f) -> f to listOf("indicative", "preterite", s.first, s.second) } +
            listOf("gemacht" to listOf("participle", "past"))
        val v = assertNotNull(Inflections.build(entry("machen", "de", "verb", forms, tags = listOf("aux:haben"))))
        assertEquals("habe gemacht", v.group("de.indikativ", "de.perfekt").cell("ich").text)
        assertEquals("hatten gemacht", v.group("de.indikativ", "de.plusquamperfekt").cell("wir").text)
        assertEquals("werdet gemacht haben", v.group("de.indikativ", "de.futur2").cell("ihr").text)
        assertEquals("hätte gemacht", v.group("de.konj2", "de.plusquamperfekt").cell("ich").text)
        val cells = v.tables.flatMap { t -> t.groups.flatMap { g -> g.rows.flatMap { it.cells } } }
        assertTrue(cells.none { it.irregular }, cells.filter { it.irregular }.toString())
        assertTrue("de.weak" in v.badges)
    }

    @Test
    fun germanSeparableVerb() {
        val forms = listOf(
            "komme an" to listOf("indicative", "present", "first-person", "singular"),
            "kommt an" to listOf("indicative", "present", "third-person", "singular"),
            "kommen an" to listOf("indicative", "present", "first-person", "plural"),
            "kommen an" to listOf("indicative", "present", "third-person", "plural"),
            "kam an" to listOf("indicative", "preterite", "first-person", "singular"),
            "angekommen" to listOf("participle", "past"),
        )
        val v = assertNotNull(Inflections.build(entry("ankommen", "de", "verb", forms, tags = listOf("aux:sein"))))
        assertTrue("de.separable" in v.badges)
        val nonFinite = v.group("de.imperativ.table", "de.infinit")
        assertEquals("anzukommen", nonFinite.cell("de.zuinf").text)
        assertEquals("kommen Sie an", v.group("de.imperativ.table", "de.imperativ").cell("Sie").text)
        assertEquals("bin angekommen", v.group("de.indikativ", "de.perfekt").cell("ich").text)
        assertFalse(v.group("de.indikativ", "de.praesens").cell("ich").irregular)
        assertTrue(v.group("de.indikativ", "de.praeteritum").cell("ich").irregular)
    }

    @Test
    fun germanNounDeclension() {
        val v = assertNotNull(Inflections.build(fixture("de-Haus-noun")))
        assertTrue("gender.n" in v.badges)
        val def = v.group("de.decl", "de.def")
        assertEquals(listOf("num.sg", "num.pl"), def.columns)
        assertEquals("das Haus", def.cell("case.nom", 0).text)
        assertEquals("des Hauses", def.cell("case.gen", 0).text)
        assertEquals("die Häuser", def.cell("case.nom", 1).text)
        assertEquals("den Häusern", def.cell("case.dat", 1).text)
        assertEquals("ein Haus", v.group("de.decl", "de.indef").cell("case.akk", 0).text)
        assertEquals("die Häuser", v.summary("sum.plural").value)

        val weak = Inflections.build(entry("Mensch", "de", "noun", listOf(
            "Menschen" to listOf("genitive", "singular"), "Menschen" to listOf("plural")), gender = "m"))
        val w = assertNotNull(weak)
        assertTrue("de.nounweak" in w.badges)
        assertEquals("den Menschen", w.group("de.decl", "de.def").cell("case.akk", 0).text)
        assertEquals("den Menschen", w.group("de.decl", "de.def").cell("case.dat", 1).text)
    }

    @Test
    fun germanAdjectiveDeclension() {
        val v = assertNotNull(Inflections.build(fixture("de-schoen-adj")))
        assertEquals(SummaryItem("sum.comparative", "schöner", irregular = false), v.summary("sum.comparative"))
        assertEquals("am schönsten", v.summary("sum.superlative").value)
        assertEquals("schöner", v.group("de.adjdecl", "de.adj.strong").cell("case.nom", 0).text)
        assertEquals("der schöne", v.group("de.adjdecl", "de.adj.weak").cell("case.nom", 0).text)
        assertEquals("ein schöner", v.group("de.adjdecl", "de.adj.mixed").cell("case.nom", 0).text)
        assertEquals("schöner", v.group("de.adjdecl", "de.adj.strong").cell("case.dat", 1).text)
    }

    @Test
    fun englishWordForms() {
        val go = assertNotNull(Inflections.build(fixture("en-go-verb")))
        assertEquals(SummaryItem("en.past", "went", irregular = true), go.summary("en.past"))
        assertEquals("gone", go.summary("en.pp").value)
        assertFalse(go.summary("en.ing").irregular)
        assertFalse(go.summary("en.third").irregular)
        val house = assertNotNull(Inflections.build(fixture("en-house-noun")))
        assertEquals(SummaryItem("en.plural", "houses", irregular = false), house.summary("en.plural"))
        val child = assertNotNull(Inflections.build(entry("child", "en", "noun", listOf("children" to listOf("plural")))))
        assertTrue(child.summary("en.plural").irregular)
        val stop = assertNotNull(Inflections.build(entry("stop", "en", "verb", listOf("stopped" to listOf("past")))))
        assertFalse(stop.summary("en.past").irregular)
    }

    @Test
    fun genericCaseTable() {
        val e = entry("дом", "ru", "noun", listOf(
            "дом" to listOf("nominative", "singular"), "дома" to listOf("nominative", "plural"),
            "дома" to listOf("genitive", "singular"), "домов" to listOf("genitive", "plural"),
            "дому" to listOf("dative", "singular"), "домам" to listOf("dative", "plural"),
        ), gender = "m")
        val v = assertNotNull(Inflections.build(e))
        val g = v.tables.single().groups.single()
        assertEquals(listOf("tag.singular", "tag.plural"), g.columns)
        assertEquals(listOf("tag.nominative", "tag.genitive", "tag.dative"), g.rows.map { it.label })
        assertEquals("домов", g.cell("tag.genitive", 1).text)
    }

    @Test
    fun noFormsNoTable() {
        assertNull(Inflections.build(entry("Tisch", "de", "noun", emptyList())))
        assertNull(Inflections.build(entry("rot", "de", "adj", emptyList())))
        // 词形词条 "ging"（gehen 的过去式）：不生成全是横线的表
        val ging = entry("ging", "de", "verb", emptyList()).copy(
            senses = listOf(dev.aidict.model.Sense(listOf("first/third-person singular preterite of gehen"), formOf = listOf("gehen"))))
        assertNull(Inflections.build(ging))
        assertNull(Inflections.build(entry("gingen", "de", "verb", emptyList())))
    }

    @Test
    fun labels() {
        assertEquals("现在时 Präsens", InflectionLabels.text("de.praesens", "zh"))
        assertEquals("Präsens", InflectionLabels.text("de.praesens", "en"))
        assertEquals("直陈式 · 现在时", InflectionLabels.text("tag.indicative · tag.present", "zh"))
        assertEquals("ich", InflectionLabels.text("ich", "zh"))
    }
}
