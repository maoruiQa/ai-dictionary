package dev.aidict.dict.inflection

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FrenchInflectionTest {
    private fun slotForms(words: List<String>, vararg tags: String): List<Pair<String, List<String>>> =
        words.zip(PERSON_SLOTS).map { (w, s) -> w to (tags.toList() + s.first + s.second) }

    private fun InflectionView.allCells(): List<FormCell> =
        tables.flatMap { t -> t.groups.flatMap { g -> g.rows.flatMap { it.cells } } }

    @Test
    fun regularFirstGroupVerbFromRealData() {
        val v = assertNotNull(Inflections.build(fixture("fr-parler-verb")))
        assertTrue("fr.group1" in v.badges && "fr.aux.avoir" in v.badges, v.badges.toString())
        assertTrue(v.allCells().none { it.irregular }, v.allCells().filter { it.irregular }.toString())
        // 数据里夹带的 IPA（paʁl）不能进表
        assertEquals("parle", v.group("fr.indicatif", "fr.present").cell("je").text)
        assertEquals("parles", v.group("fr.indicatif", "fr.present").cell("tu").text)
        assertEquals("parlons", v.group("fr.indicatif", "fr.present").cell("nous").text)
        assertEquals("parlais", v.group("fr.indicatif", "fr.imparfait").cell("je").text)
        // 元音开头的复合时态：j' + ai parlé
        assertEquals("ai parlé", v.group("fr.indicatif", "fr.passecompose").cell("j'").text)
        assertEquals("avaient parlé", v.group("fr.indicatif", "fr.plusqueparfait").cell("ils, elles").text)
        assertEquals("eus parlé", v.group("fr.indicatif", "fr.passeanterieur").cell("j'").text)
        assertEquals("aurai parlé", v.group("fr.indicatif", "fr.futuranterieur").cell("j'").text)
        assertEquals("parlerais", v.group("fr.conditionnel", "fr.present").cell("je").text)
        assertEquals("aurais parlé", v.group("fr.conditionnel", "fr.passe").cell("j'").text)
        assertEquals("parle", v.group("fr.subjonctif", "fr.present").cell("que je").text)
        assertEquals("aie parlé", v.group("fr.subjonctif", "fr.passe").cell("que j'").text)
        assertEquals("parlât", v.group("fr.subjonctif", "fr.imparfait").cell("qu'il, elle").text)
        assertEquals("eût parlé", v.group("fr.subjonctif", "fr.plusqueparfait").cell("qu'il, elle").text)
        assertEquals("parle", v.group("fr.imperatif", "fr.present").cell("tu").text)
        assertEquals("aie parlé", v.group("fr.imperatif", "fr.passe").cell("tu").text)
        val nf = v.group("fr.nonfini", "fr.nonfini")
        assertEquals("avoir parlé", nf.cell("fr.infinitifpasse").text)
        assertEquals("parlant", nf.cell("fr.participepresent").text)
        assertEquals("parlé", nf.cell("fr.participepasse").text)
        assertEquals("ayant parlé", nf.cell("fr.participecompose").text)
        assertEquals("en parlant", nf.cell("fr.gerondif").text)
        assertEquals("en ayant parlé", nf.cell("fr.gerondifpasse").text)
        assertEquals("parlé", v.summary("sum.participle").value)
        assertEquals("parlant", v.summary("fr.participepresent").value)
        assertEquals("avoir", v.summary("sum.aux").value)
    }

    @Test
    fun allerIsIrregularWithEtre() {
        val v = assertNotNull(Inflections.build(fixture("fr-aller-verb")))
        assertTrue("fr.group3" in v.badges && "fr.aux.être" in v.badges, v.badges.toString())
        val pc = v.group("fr.indicatif", "fr.passecompose")
        assertEquals("suis allé(e)", pc.cell("je").text)
        assertEquals("sommes allé(e)s", pc.cell("nous").text)
        assertEquals("êtes allé(e)(s)", pc.cell("vous").text)
        assertEquals("sont allé(e)s", pc.cell("ils, elles").text)
        val futur = v.group("fr.indicatif", "fr.futursimple")
        assertEquals(FormCell("irai", irregular = true), futur.cell("j'"))
        assertTrue(v.group("fr.indicatif", "fr.present").cell("je").irregular) // vais
        assertFalse(v.group("fr.indicatif", "fr.present").cell("nous").irregular) // allons
        assertFalse(v.group("fr.indicatif", "fr.imparfait").cell("j'").irregular) // allais
        assertEquals("va", v.group("fr.imperatif", "fr.present").cell("tu").text)
        assertTrue(v.group("fr.subjonctif", "fr.present").cell("que j'").irregular) // aille
        assertEquals("aille", v.group("fr.subjonctif", "fr.present").cell("que j'").text)
        assertEquals("allé", v.summary("sum.participle").value)
        assertEquals("allé", v.group("fr.nonfini", "fr.nonfini").cell("fr.participepasse").text)
        assertEquals("être allé(e)(s)", v.group("fr.nonfini", "fr.nonfini").cell("fr.infinitifpasse").text)
    }

    @Test
    fun pronominalVerb() {
        val forms = slotForms(listOf("lave", "laves", "lave", "lavons", "lavez", "lavent"), "indicative", "present") +
            listOf("lavé" to listOf("participle", "past"), "lavant" to listOf("participle", "present"))
        val v = assertNotNull(Inflections.build(entry("se laver", "fr", "verb", forms)))
        assertTrue("fr.pronominal" in v.badges && "fr.aux.être" in v.badges && "fr.group1" in v.badges, v.badges.toString())
        assertEquals("me lave", v.group("fr.indicatif", "fr.present").cell("je").text)
        assertEquals("nous lavons", v.group("fr.indicatif", "fr.present").cell("nous").text)
        assertEquals("me suis lavé(e)", v.group("fr.indicatif", "fr.passecompose").cell("je").text)
        assertEquals("nous sommes lavé(e)s", v.group("fr.indicatif", "fr.passecompose").cell("nous").text)
        assertEquals("se sont lavé(e)s", v.group("fr.indicatif", "fr.passecompose").cell("ils, elles").text)
        assertEquals("m'étais lavé(e)", v.group("fr.indicatif", "fr.plusqueparfait").cell("je").text)
        assertEquals("me lave", v.group("fr.subjonctif", "fr.present").cell("que je").text)
        assertEquals("lave-toi", v.group("fr.imperatif", "fr.present").cell("tu").text)
        assertEquals("lavons-nous", v.group("fr.imperatif", "fr.present").cell("nous").text)
        assertEquals("lavez-vous", v.group("fr.imperatif", "fr.present").cell("vous").text)
        val nf = v.group("fr.nonfini", "fr.nonfini")
        assertEquals("se laver", nf.cell("fr.infinitif").text)
        assertEquals("s'être lavé(e)(s)", nf.cell("fr.infinitifpasse").text)
        assertEquals("se lavant", nf.cell("fr.participepresent").text)
        assertEquals("en se lavant", nf.cell("fr.gerondif").text)
        assertEquals("lavé", nf.cell("fr.participepasse").text)
    }

    @Test
    fun pronominalVerbWithEnAndVowel() {
        val v = assertNotNull(Inflections.build(entry("s'en aller", "fr", "verb", slotForms(
            listOf("vais", "vas", "va", "allons", "allez", "vont"), "indicative", "present") +
            listOf("allé" to listOf("participle", "past")))))
        assertEquals("m'en vais", v.group("fr.indicatif", "fr.present").cell("je").text)
        assertEquals("m'en suis allé(e)", v.group("fr.indicatif", "fr.passecompose").cell("je").text)
        val h = assertNotNull(Inflections.build(entry("s'habiller", "fr", "verb", emptyList())))
        assertEquals("m'habille", h.group("fr.indicatif", "fr.present").cell("je").text)
    }

    @Test
    fun secondGroupVerb() {
        val forms = slotForms(listOf("finis", "finis", "finit", "finissons", "finissez", "finissent"), "indicative", "present") +
            listOf("fini" to listOf("participle", "past"), "finissant" to listOf("participle", "present"))
        val v = assertNotNull(Inflections.build(entry("finir", "fr", "verb", forms, tags = listOf("aux:avoir"))))
        assertTrue("fr.group2" in v.badges, v.badges.toString())
        assertTrue(v.allCells().none { it.irregular })
        assertEquals("finis", v.group("fr.indicatif", "fr.present").cell("je").text)
        assertEquals("finissais", v.group("fr.indicatif", "fr.imparfait").cell("je").text)
        assertEquals("finit", v.group("fr.indicatif", "fr.passesimple").cell("il, elle").text)
        assertEquals("finirai", v.group("fr.indicatif", "fr.futursimple").cell("je").text)
        assertEquals("ai fini", v.group("fr.indicatif", "fr.passecompose").cell("j'").text)
        assertEquals("finisse", v.group("fr.subjonctif", "fr.present").cell("que je").text)
        assertEquals("finis", v.group("fr.imperatif", "fr.present").cell("tu").text)
        assertEquals("finissant", v.summary("fr.participepresent").value)
    }

    @Test
    fun elisionBeforeVowelAndMuteH() {
        val aimer = assertNotNull(Inflections.build(entry("aimer", "fr", "verb", slotForms(
            listOf("aime", "aimes", "aime", "aimons", "aimez", "aiment"), "indicative", "present"))))
        assertEquals("aime", aimer.group("fr.indicatif", "fr.present").cell("j'").text)
        assertEquals("aimais", aimer.group("fr.indicatif", "fr.imparfait").cell("j'").text)
        assertEquals("aimerai", aimer.group("fr.indicatif", "fr.futursimple").cell("j'").text)
        assertEquals("aime", aimer.group("fr.subjonctif", "fr.present").cell("que j'").text)
        assertEquals("qu'il, elle", aimer.group("fr.subjonctif", "fr.present").rows[2].label)
        assertTrue(aimer.group("fr.indicatif", "fr.present").rows.none { it.label == "je" })
        val habiter = assertNotNull(Inflections.build(entry("habiter", "fr", "verb", emptyList())))
        assertEquals("habite", habiter.group("fr.indicatif", "fr.present").cell("j'").text)
        val hurler = assertNotNull(Inflections.build(entry("hurler", "fr", "verb", emptyList())))
        assertEquals("hurle", hurler.group("fr.indicatif", "fr.present").cell("je").text) // h aspiré
        val hair = assertNotNull(Inflections.build(entry("haïr", "fr", "verb", slotForms(
            listOf("hais", "hais", "hait", "haïssons", "haïssez", "haïssent"), "indicative", "present"))))
        assertEquals("hais", hair.group("fr.indicatif", "fr.present").cell("je").text)
    }

    @Test
    fun spellingChangesAreRegular() {
        fun cells(hw: String) = assertNotNull(Inflections.build(entry(hw, "fr", "verb", emptyList())))
        for (hw in listOf("manger", "commencer", "payer", "appeler", "jeter", "lever", "acheter", "céder")) {
            assertTrue(cells(hw).allCells().none { it.irregular }, hw)
        }
        assertEquals("mangeons", cells("manger").group("fr.indicatif", "fr.present").cell("nous").text)
        assertEquals("commençons", cells("commencer").group("fr.indicatif", "fr.present").cell("nous").text)
        assertEquals("appelle", cells("appeler").group("fr.indicatif", "fr.present").cell("j'").text)
        assertEquals("achète", cells("acheter").group("fr.indicatif", "fr.present").cell("j'").text)
        // 数据里的形式和规则变体一致时不标红
        val v = assertNotNull(Inflections.build(entry("appeler", "fr", "verb", slotForms(
            listOf("appelle", "appelles", "appelle", "appelons", "appelez", "appellent"), "indicative", "present") +
            slotForms(listOf("appellerai", "appelleras", "appellera", "appellerons", "appellerez", "appelleront"), "future", "indicative"))))
        assertTrue(v.allCells().none { it.irregular }, v.allCells().filter { it.irregular }.toString())
    }

    @Test
    fun thirdGroupMarksOffPatternForms() {
        val forms = slotForms(listOf("pars", "pars", "part", "partons", "partez", "partent"), "indicative", "present") +
            slotForms(listOf("partirai", "partiras", "partira", "partirons", "partirez", "partiront"), "future", "indicative") +
            listOf("parti" to listOf("participle", "past"), "partant" to listOf("participle", "present"))
        val v = assertNotNull(Inflections.build(entry("partir", "fr", "verb", forms, tags = listOf("aux:être"))))
        assertTrue("fr.group3" in v.badges)
        assertTrue(v.allCells().none { it.irregular }, v.allCells().filter { it.irregular }.toString())
        assertEquals("suis parti(e)", v.group("fr.indicatif", "fr.passecompose").cell("je").text)
    }

    @Test
    fun nounsAndAdjectives() {
        val noun = assertNotNull(Inflections.build(fixture("fr-parler-noun")))
        assertEquals(SummaryItem("sum.plural", "parlers", false), noun.summary("sum.plural"))
        val cheval = assertNotNull(Inflections.build(entry("cheval", "fr", "noun", listOf("chevaux" to listOf("plural")), gender = "m")))
        assertEquals(SummaryItem("sum.plural", "chevaux", true), cheval.summary("sum.plural"))
        val oeil = assertNotNull(Inflections.build(entry("œil", "fr", "noun", listOf("yeux" to listOf("plural")), gender = "m")))
        assertTrue(oeil.summary("sum.plural").irregular)
        val chanteur = assertNotNull(Inflections.build(entry("chanteur", "fr", "noun",
            listOf("chanteuse" to listOf("feminine"), "chanteurs" to listOf("plural")), gender = "m")))
        assertEquals("chanteuse", chanteur.summary("sum.feminine").value)
        assertFalse(chanteur.summary("sum.plural").irregular)
        assertTrue("gender.m" in chanteur.badges)

        val adj = assertNotNull(Inflections.build(entry("grand", "fr", "adj", listOf(
            "grande" to listOf("feminine", "singular"), "grands" to listOf("masculine", "plural"),
            "grandes" to listOf("feminine", "plural")))))
        val g = adj.group("gen.forms", "gen.forms")
        assertEquals(listOf("gender.m", "gender.f"), g.columns)
        assertEquals("grand", g.cell("num.sg", 0).text)
        assertEquals("grande", g.cell("num.sg", 1).text)
        assertEquals("grands", g.cell("num.pl", 0).text)
        assertEquals("grandes", g.cell("num.pl", 1).text)
        assertTrue(adj.tables.flatMap { it.groups }.flatMap { it.rows }.flatMap { it.cells }.none { it.irregular })
        val beau = assertNotNull(Inflections.build(entry("beau", "fr", "adj", listOf(
            "belle" to listOf("feminine", "singular"), "beaux" to listOf("masculine", "plural"),
            "belles" to listOf("feminine", "plural")))))
        assertTrue(beau.group("gen.forms", "gen.forms").cell("num.sg", 1).irregular)
        assertNull(Inflections.build(entry("rouge", "fr", "adj", emptyList())))
    }
}
