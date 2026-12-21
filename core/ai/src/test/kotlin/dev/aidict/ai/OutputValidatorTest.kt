package dev.aidict.ai

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class OutputValidatorTest {
    private val ctx = GroundedContext.of(
        headword = "Haus", sourceLang = "de", targetLang = "zh",
        senses = listOf(
            GroundedContext.SenseRef("S1", "noun", "en", "house, building", "Wiktionary"),
            GroundedContext.SenseRef("S2", "noun", "zh", "房子、住房", "中文维基词典"),
        ),
        candidates = listOf(
            GroundedContext.CandidateRef("T1", "房子", "zh.wiktionary", null),
            GroundedContext.CandidateRef("T2", "房屋", "en.wiktionary", null),
        ),
        forms = setOf("Häuser", "Hauses", "Häusern"),
    )

    @Test
    fun fabricatedTranslationIsFlagged() {
        val text = """
            Here you go:
            ```json
            {"summary":"房子","senses":[{"ids":["S1"],"meaning":"房子","translations":["房子","大厦"],"usage":""},
             {"ids":["S9"],"meaning":"议会","translations":[],"usage":""}],
             "notes":[],"examples":[{"text":"Die Häuser sind alt.","translation":"这些房子很旧。"},
             {"text":"Ich wohne hier.","translation":"我住在这里。"}],"confusables":[],"mnemonic":""}
            ```
        """.trimIndent()
        val raw = assertNotNull(OutputValidator.parseExplanation(text))
        val out = OutputValidator.validate(raw, ctx)
        assertTrue(out.hasUnverified)
        val s1 = out.senses[0]
        assertEquals(Verification.VERIFIED, s1.idStatus)
        assertEquals(Verification.VERIFIED, s1.translations.first { it.value == "房子" }.status)
        assertEquals(Verification.UNVERIFIED, s1.translations.first { it.value == "大厦" }.status, "大厦 is not in the dictionary data")
        assertEquals(Verification.UNVERIFIED, out.senses[1].idStatus, "S9 does not exist")
        assertEquals(Verification.AI_GENERATED, out.examples[0].status, "uses the plural form")
        assertEquals(Verification.UNVERIFIED, out.examples[1].status, "doesn't use the word at all")
    }

    @Test
    fun cleanOutputPasses() {
        val raw = OutputValidator.parseExplanation(
            """{"summary":"房子","senses":[{"ids":["S1","S2"],"meaning":"房子","translations":["房屋"],"usage":"中性名词"}],"notes":["复数 Häuser"],"examples":[{"text":"Das Haus ist neu.","translation":"房子是新的。"}],"confusables":[],"mnemonic":""}""",
        )!!
        assertFalse(OutputValidator.validate(raw, ctx).hasUnverified)
    }

    @Test
    fun choiceMustBeACandidate() {
        assertEquals(Verification.VERIFIED, OutputValidator.parseChoice("""{"choice":"T2","sense":"S1","reason":"建筑物"}""", ctx)!!.status)
        assertEquals(Verification.UNVERIFIED, OutputValidator.parseChoice("""{"choice":"T7","sense":"S1","reason":"?"}""", ctx)!!.status)
    }

    @Test
    fun wordBoundaryAndCjkMatching() {
        assertFalse(OutputValidator.containsAnyForm("Das Haustier schläft.", setOf("Haus"), "de"))
        assertTrue(OutputValidator.containsAnyForm("我买了房子。", setOf("房子"), "zh"))
    }

    @Test
    fun grammarsListOnlyContextIds() {
        val g = Gbnf.choice(ctx)
        assertTrue("\"\\\"T1\\\"\" | \"\\\"T2\\\"\"" in g, g)
        val e = Gbnf.explanation(ctx)
        assertTrue("\"\\\"房子\\\"\"" in e && "\"\\\"S2\\\"\"" in e)
    }
}
