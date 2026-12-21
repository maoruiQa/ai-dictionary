package dev.aidict.dict

import dev.aidict.model.LookupQuery
import dev.aidict.model.MatchKind
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LookupEngineTest {
    private lateinit var dir: File
    private lateinit var registry: PackRegistry
    private lateinit var engine: LookupEngine

    @BeforeTest
    fun setUp() {
        dir = Files.createTempDirectory("packs").toFile()
        val src = File(javaClass.getResource("/packs")!!.toURI())
        src.listFiles()!!.forEach { it.copyTo(File(dir, it.name)) }
        registry = PackRegistry(dir)
        engine = LookupEngine(registry)
    }

    @AfterTest
    fun tearDown() {
        registry.close()
        dir.deleteRecursively()
    }

    @Test
    fun packsOpen() {
        assertEquals(emptyMap(), registry.failures)
        assertEquals(4, registry.allDictionaries.size)
        assertEquals(1, registry.sentencePacks.size)
        assertEquals("de", registry.dictionaries.first { it.meta.id == "de-en.wiktionary" }.meta.srcLang)
    }

    @Test
    fun exactHitDecodesEntryWithSource() {
        val r = engine.lookup(LookupQuery("haus", sourceLang = "de", targetLang = "en"))
        val first = r.hits.first()
        assertEquals("Haus", first.entry.headword)
        assertEquals(MatchKind.EXACT, first.match)
        assertEquals("en", first.entry.glossLang, "target-language dictionary first")
        assertEquals("de-en.wiktionary", first.entry.source.id)
        assertEquals("n", first.entry.gender)
        assertEquals("The house is big.", first.entry.senses[0].examples[0].translation)
    }

    @Test
    fun lemmatizesInflectedForms() {
        val r = engine.lookup(LookupQuery("Häusern", sourceLang = "de", targetLang = "en"))
        val hit = r.hits.first { it.entry.headword == "Haus" }
        assertEquals(MatchKind.LEMMA, hit.match)
        assertEquals(listOf("dative", "plural"), hit.inflectionTags)
        assertEquals(listOf("gehen"), engine.lemmas("ging", "de"))
        val ging = engine.lookup(LookupQuery("ging", sourceLang = "de", targetLang = "en"))
        assertTrue(ging.hits.any { it.entry.headword == "gehen" }, "form-of entry leads to the lemma")
    }

    @Test
    fun foldedMatchFindsStrasse() {
        val r = engine.lookup(LookupQuery("strasse", sourceLang = "de", targetLang = "en"))
        assertEquals("Straße", r.hits.first().entry.headword)
        assertEquals(MatchKind.FOLDED, r.hits.first().match)
    }

    @Test
    fun detectsSourceLanguageFromInstalledPacks() {
        assertEquals(listOf("de"), engine.detectSourceLangs("Kinder"))
        // "gift" exists in German and English dictionaries; preferred order decides
        assertEquals(listOf("en", "de"), engine.detectSourceLangs("gift", preferred = listOf("en", "de")))
        assertEquals(listOf("zh"), engine.detectSourceLangs("房子"))
    }

    @Test
    fun directTranslationTableGivesKorean() {
        val r = engine.lookup(LookupQuery("Haus", sourceLang = "de", targetLang = "ko"))
        val jip = r.candidates.first { it.term == "집" }
        assertTrue(jip.isDirect, "de-de translation table is a direct route")
        assertTrue(jip.support >= 2, "also reachable via English pivot: ${jip.chains}")
    }

    @Test
    fun pivotsThroughEnglishWhenNoDirectData() {
        val r = engine.lookup(LookupQuery("Kind", sourceLang = "de", targetLang = "ko"))
        val ai = r.candidates.first { it.term == "아이" }
        val chain = ai.chains.first()
        assertEquals(2, chain.size)
        assertEquals("child", chain[0].to)
        assertEquals("de-en.wiktionary", chain[0].via.id)
        assertEquals("en-en.wiktionary", chain[1].via.id)
        assertTrue(r.candidates.any { it.term == "어린이" })
    }

    @Test
    fun reverseLookupFromChineseToGerman() {
        val r = engine.lookup(LookupQuery("Haus", sourceLang = "de", targetLang = "zh"))
        assertTrue(r.candidates.any { it.term == "房子" && it.isDirect }, r.candidates.toString())
        val back = engine.lookup(LookupQuery("房子", sourceLang = "zh", targetLang = "de"))
        assertEquals("Haus", back.candidates.first().term)
    }

    @Test
    fun suggestionsUsePrefixRankAndFuzzy() {
        val s = engine.suggest("Hau", listOf("de"))
        assertEquals(listOf("Haus", "Hauptstadt", "Hausaufgabe"), s.map { it.text })
        assertEquals("house, building; household", s.first().preview)
        val wild = engine.suggest("H*s", listOf("de"))
        assertEquals(listOf("Haus"), wild.map { it.text })
        val typo = engine.suggest("Strase", listOf("de"))
        assertTrue(typo.any { it.text == "Straße" }, typo.toString())
    }

    @Test
    fun examplesMatchAllFormsAndCarryTranslations() {
        val ex = engine.examples("gehen", "de", setOf("en", "zh"))
        assertEquals(setOf("Ich ging gestern nach Hause.", "Die Kinder gehen in die Schule."), ex.map { it.text }.toSet())
        assertTrue(ex.first { it.text.startsWith("Ich") }.translations.contains("en" to "I went home yesterday."))
    }

    @Test
    fun monolingualQueryHasNoCandidates() {
        val r = engine.lookup(LookupQuery("Haus", sourceLang = "de", targetLang = "de"))
        assertTrue(r.candidates.isEmpty())
        assertEquals("de", r.hits.first().entry.glossLang)
    }
}
