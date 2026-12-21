package dev.aidict.dict.inflection

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SpanishInflectionTest {
    private fun slotForms(words: List<String>, vararg tags: String): List<Pair<String, List<String>>> =
        words.zip(PERSON_SLOTS).map { (w, s) -> w to (tags.toList() + s.first + s.second) }

    private fun InflectionView.allCells(): List<FormCell> =
        tables.flatMap { t -> t.groups.flatMap { g -> g.rows.flatMap { it.cells } } }

    @Test
    fun regularVerbFromRealData() {
        val v = assertNotNull(Inflections.build(fixture("es-hablar-verb")))
        assertTrue("es.regular" in v.badges && "es.reflexive" !in v.badges, v.badges.toString())
        assertTrue(v.allCells().none { it.irregular }, v.allCells().filter { it.irregular }.toString())
        val pres = v.group("es.indicativo", "es.presente")
        assertEquals("hablo", pres.cell("yo").text)
        assertEquals("hablas", pres.cell("tú").text)
        assertEquals("hablás", pres.cell("vos").text) // 数据里有 vos 形式
        assertEquals("habláis", pres.cell("vosotros").text)
        // 数据里夹带的自复形式（me hablo / hablarse）不能混进普通动词
        assertEquals(listOf("yo", "tú", "vos", "él/ella/usted", "nosotros", "vosotros", "ellos/ellas/ustedes"), pres.rows.map { it.label })
        assertEquals("he hablado", v.group("es.indicativo", "es.perfecto").cell("yo").text)
        assertEquals("habíamos hablado", v.group("es.indicativo", "es.pluscuamperfecto").cell("nosotros").text)
        assertEquals("hube hablado", v.group("es.indicativo", "es.anterior").cell("yo").text)
        assertEquals("habré hablado", v.group("es.indicativo", "es.futuroperfecto").cell("yo").text)
        assertEquals("habría hablado", v.group("es.indicativo", "es.condicionalperfecto").cell("yo").text)
        assertEquals("hablé", v.group("es.indicativo", "es.preterito").cell("yo").text)
        assertEquals("hablaré", v.group("es.indicativo", "es.futuro").cell("yo").text)
        assertEquals("hablaría", v.group("es.indicativo", "es.condicional").cell("yo").text)
        assertEquals("hable", v.group("es.subjuntivo", "es.presente").cell("yo").text)
        assertEquals("haya hablado", v.group("es.subjuntivo", "es.perfecto").cell("yo").text)
        assertEquals("hablara", v.group("es.subjuntivo", "es.imperfecto.ra").cell("yo").text)
        assertEquals("hablase", v.group("es.subjuntivo", "es.imperfecto.se").cell("yo").text)
        assertEquals("hubiera hablado", v.group("es.subjuntivo", "es.pluscuamperfecto.ra").cell("yo").text)
        assertEquals("hubiese hablado", v.group("es.subjuntivo", "es.pluscuamperfecto.se").cell("yo").text)
        assertEquals("hablare", v.group("es.subjuntivo", "es.futuro").cell("yo").text)
        assertEquals("hubiere hablado", v.group("es.subjuntivo", "es.futuroperfecto").cell("yo").text)
        val aff = v.group("es.imperativo", "es.afirmativo")
        assertEquals("habla", aff.cell("tú").text)
        assertEquals("hablá", aff.cell("vos").text)
        assertEquals("hable", aff.cell("usted").text)
        assertEquals("hablemos", aff.cell("nosotros").text)
        assertEquals("hablad", aff.cell("vosotros").text)
        assertEquals("hablen", aff.cell("ustedes").text)
        val neg = v.group("es.imperativo", "es.negativo")
        assertEquals("no hables", neg.cell("tú").text)
        assertEquals("no habléis", neg.cell("vosotros").text)
        val np = v.group("es.nopersonal", "es.nopersonal")
        assertEquals("hablar", np.cell("es.infinitivo").text)
        assertEquals("hablando", np.cell("es.gerundio").text)
        assertEquals("hablado", np.cell("es.participio").text)
        assertEquals("haber hablado", np.cell("es.infinitivocompuesto").text)
        assertEquals("habiendo hablado", np.cell("es.gerundiocompuesto").text)
        assertEquals(SummaryItem("sum.gerund", "hablando"), v.summary("sum.gerund"))
        assertEquals(SummaryItem("sum.participle", "hablado"), v.summary("sum.participle"))
    }

    @Test
    fun irVerbIsIrregular() {
        val v = assertNotNull(Inflections.build(fixture("es-ir-verb")))
        assertTrue("es.irregular" in v.badges, v.badges.toString())
        assertEquals(FormCell("fui", irregular = true), v.group("es.indicativo", "es.preterito").cell("yo"))
        assertTrue(v.group("es.indicativo", "es.presente").cell("yo").irregular) // voy
        assertTrue(v.group("es.indicativo", "es.imperfecto").cell("tú").irregular) // ibas（规则 -ir 是 -ías）
        assertEquals("vaya", v.group("es.subjuntivo", "es.presente").cell("yo").text)
        assertTrue(v.group("es.subjuntivo", "es.presente").cell("yo").irregular)
        assertEquals("he ido", v.group("es.indicativo", "es.perfecto").cell("yo").text)
        assertEquals("ve", v.group("es.imperativo", "es.afirmativo").cell("tú").text)
        assertEquals("andá", v.group("es.imperativo", "es.afirmativo").cell("vos").text)
        assertEquals("vamos / vayamos", v.group("es.imperativo", "es.afirmativo").cell("nosotros").text)
        assertEquals("yendo", v.summary("sum.gerund").value)
        assertTrue(v.summary("sum.gerund").irregular)
        assertEquals("ido", v.summary("sum.participle").value)
        assertFalse(v.summary("sum.participle").irregular)
        // 自复形式（irse / me voy）不混进来
        assertEquals("ir", v.group("es.nopersonal", "es.nopersonal").cell("es.infinitivo").text)
        assertEquals("voy", v.group("es.indicativo", "es.presente").cell("yo").text)
    }

    @Test
    fun stemChangingVerbIsIrregular() {
        val forms = slotForms(listOf("pienso", "piensas", "piensa", "pensamos", "pensáis", "piensan"), "indicative", "present") +
            slotForms(listOf("pensé", "pensaste", "pensó", "pensamos", "pensasteis", "pensaron"), "indicative", "preterite")
        val v = assertNotNull(Inflections.build(entry("pensar", "es", "verb", forms)))
        val pres = v.group("es.indicativo", "es.presente")
        assertEquals(FormCell("pienso", irregular = true), pres.cell("yo"))
        assertTrue(pres.cell("tú").irregular)
        assertFalse(pres.cell("nosotros").irregular)
        assertFalse(v.group("es.indicativo", "es.preterito").cell("yo").irregular)
        assertTrue("es.irregular" in v.badges)
        assertEquals("he pensado", v.group("es.indicativo", "es.perfecto").cell("yo").text)
    }

    @Test
    fun orthographicChangesAreRegular() {
        val forms = listOf(
            "busqué" to listOf("indicative", "preterite", "first-person", "singular"),
            "busque" to listOf("present", "subjunctive", "first-person", "singular"),
            "busco" to listOf("indicative", "present", "first-person", "singular"),
        )
        val v = assertNotNull(Inflections.build(entry("buscar", "es", "verb", forms)))
        assertEquals(FormCell("busqué"), v.group("es.indicativo", "es.preterito").cell("yo"))
        assertEquals(FormCell("busque"), v.group("es.subjuntivo", "es.presente").cell("yo"))
        assertTrue("es.regular" in v.badges, v.badges.toString())
        assertTrue(v.allCells().none { it.irregular }, v.allCells().filter { it.irregular }.toString())
        // 生成：pagué、empecé、cojo、venzo、averigüé、envío
        fun gen(hw: String) = assertNotNull(Inflections.build(entry(hw, "es", "verb", listOf(
            "x" to listOf("participle")))))
        assertEquals("pagué", gen("pagar").group("es.indicativo", "es.preterito").cell("yo").text)
        assertEquals("empecé", gen("empezar").group("es.indicativo", "es.preterito").cell("yo").text)
        assertEquals("cojo", gen("coger").group("es.indicativo", "es.presente").cell("yo").text)
        assertEquals("venzo", gen("vencer").group("es.indicativo", "es.presente").cell("yo").text)
        assertEquals("averigüé", gen("averiguar").group("es.indicativo", "es.preterito").cell("yo").text)
        assertEquals("busquemos", gen("buscar").group("es.subjuntivo", "es.presente").cell("nosotros").text)
        // -iar：enviar → envío 是规则变化
        val enviar = assertNotNull(Inflections.build(entry("enviar", "es", "verb", listOf(
            "envío" to listOf("indicative", "present", "first-person", "singular"),
            "envías" to listOf("indicative", "present", "second-person", "singular", "informal")))))
        assertFalse(enviar.group("es.indicativo", "es.presente").cell("yo").irregular)
        assertFalse(enviar.group("es.indicativo", "es.presente").cell("tú").irregular)
        // leer → leyó 是规则的拼写变化
        val leer = assertNotNull(Inflections.build(entry("leer", "es", "verb", listOf(
            "leyó" to listOf("indicative", "preterite", "third-person", "singular"),
            "leído" to listOf("participle", "past"),
            "leyendo" to listOf("gerund")))))
        assertFalse(leer.group("es.indicativo", "es.preterito").cell("él/ella/usted").irregular)
        assertTrue(leer.allCells().none { it.irregular })
    }

    @Test
    fun reflexiveVerb() {
        val forms = slotForms(listOf("lavo", "lavas", "lava", "lavamos", "laváis", "lavan"), "indicative", "present")
        val v = assertNotNull(Inflections.build(entry("lavarse", "es", "verb", forms)))
        assertTrue("es.reflexive" in v.badges && "es.regular" in v.badges, v.badges.toString())
        val pres = v.group("es.indicativo", "es.presente")
        assertEquals("me lavo", pres.cell("yo").text)
        assertEquals("te lavas", pres.cell("tú").text)
        assertEquals("se lava", pres.cell("él/ella/usted").text)
        assertEquals("nos lavamos", pres.cell("nosotros").text)
        assertEquals("os laváis", pres.cell("vosotros").text)
        assertEquals("me he lavado", v.group("es.indicativo", "es.perfecto").cell("yo").text)
        assertEquals("se habían lavado", v.group("es.indicativo", "es.pluscuamperfecto").cell("ellos/ellas/ustedes").text)
        assertEquals("me lave", v.group("es.subjuntivo", "es.presente").cell("yo").text)
        val aff = v.group("es.imperativo", "es.afirmativo")
        assertEquals("lávate", aff.cell("tú").text)
        assertEquals("lávese", aff.cell("usted").text)
        assertEquals("lavémonos", aff.cell("nosotros").text)
        assertEquals("lavaos", aff.cell("vosotros").text)
        assertEquals("lávense", aff.cell("ustedes").text)
        assertEquals("no te laves", v.group("es.imperativo", "es.negativo").cell("tú").text)
        assertEquals("no nos lavemos", v.group("es.imperativo", "es.negativo").cell("nosotros").text)
        val np = v.group("es.nopersonal", "es.nopersonal")
        assertEquals("lavarse", np.cell("es.infinitivo").text)
        assertEquals("lavándose", np.cell("es.gerundio").text)
        assertEquals("haberse lavado", np.cell("es.infinitivocompuesto").text)
        assertEquals("habiéndose lavado", np.cell("es.gerundiocompuesto").text)
    }

    @Test
    fun nonVerbsAndEmptyData() {
        assertNull(SpanishInflection.build(entry("casa", "es", "noun", emptyList(), gender = "f")))
        assertNull(SpanishInflection.build(entry("hablar", "es", "verb", emptyList())))
    }
}
