package dev.aidict.speech

import dev.aidict.ai.DeviceProfile
import dev.aidict.model.Languages
import org.junit.Test
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TtsCatalogTest {
    private val catalog = TtsCatalog.bundled()
    private val rec = TtsRecommender(catalog)

    private fun device(freq: Int, cores: Int, ramGb: Int, features: Set<String> = emptySet(), abis: List<String> = listOf("arm64-v8a")) = DeviceProfile(
        totalRamMb = ramGb * 1024L, availableRamMb = ramGb * 512L, freeStorageMb = 20_000,
        cpuCores = cores, cpuMaxFreqMhz = List(cores) { freq }, supportedAbis = abis, cpuFeatures = features, sdkInt = 35,
    )

    private val flagship = device(3200, 8, 12, setOf("asimddp", "i8mm"))
    private val budget = device(1800, 4, 3)

    @Test fun catalogIsWellFormed() {
        val hex = Regex("[0-9a-f]{64}")
        for (v in catalog.voices) {
            assertTrue(v.url.startsWith("https://github.com/k2-fsa/sherpa-onnx/releases/download/"), v.id)
            assertTrue(hex.matches(v.sha256), v.id)
            assertTrue(v.sizeBytes > 1_000_000, v.id)
            assertTrue(v.files.isNotEmpty(), v.id)
            v.assets.values.forEach { assertNotNull(catalog.asset(it), "${v.id} needs $it") }
            assertTrue(v.langs.all { v.defaultSpeakerFor(it) in 0 until v.numSpeakers }, v.id)
        }
        catalog.assets.forEach { assertTrue(hex.matches(it.sha256)) }
        assertEquals(catalog.voices.size, catalog.voices.map { it.id }.toSet().size)
    }

    @Test fun everyBuiltInAndExtraLanguageHasAnOfflineVoice() {
        for (lang in Languages.CORE + Languages.EXTRA) assertTrue(catalog.voicesFor(lang).isNotEmpty(), lang)
    }

    @Test fun resolvesFilesAndSharedLexicon() {
        fun path(vararg parts: String) = parts.joinToString(File.separator)
        val kokoroEn = catalog.voice("kokoro-int8-en-v0_19")!!
        val p = kokoroEn.resolve(File(path("", "v", "kokoro")), File(path("", "v", "shared")), catalog)
        assertEquals(path("", "v", "kokoro", "kokoro-int8-en-v0_19", "model.int8.onnx"), p["model"])
        assertEquals(path("", "v", "shared", "lexicon-en-us.txt"), p["lexicon"])
        val multi = catalog.voice("kokoro-int8-multi-lang-v1_0")!!.resolve(File(path("", "v", "k")), File(path("", "v", "shared")), catalog)
        val dir = path("", "v", "k", "kokoro-int8-multi-lang-v1_0")
        assertEquals("$dir${File.separator}lexicon-us-en.txt,$dir${File.separator}lexicon-zh.txt", multi["lexicon"])
        assertTrue("kokoro-int8-multi-lang-v1_0/voices.bin" in catalog.voice("kokoro-int8-multi-lang-v1_0")!!.neededEntries())
    }

    @Test fun flagshipGetsHighQualityAndSharesOneModelAcrossLanguages() {
        val r = rec.recommend(flagship, listOf("zh", "en", "de", "ja")).associateBy { it.lang }
        assertTrue(r.getValue("zh").recommended!!.spec.id.startsWith("kokoro"))
        // 英、德、日都用同一个 Supertonic：只下载一次
        assertEquals("supertonic-3-int8", r.getValue("en").recommended!!.spec.id)
        assertEquals("supertonic-3-int8", r.getValue("de").recommended!!.spec.id)
        assertEquals("supertonic-3-int8", r.getValue("ja").recommended!!.spec.id)
    }

    @Test fun budgetPhoneAvoidsSlowModels() {
        val r = rec.recommend(budget, listOf("zh", "en", "th"))
        for (lv in r) {
            val o = lv.recommended ?: continue
            assertTrue(o.rtf <= TtsRecommender.MAX_RTF, "${lv.lang}: ${o.spec.id} rtf=${o.rtf}")
            assertTrue(!o.spec.id.startsWith("kokoro"), "${lv.lang}: ${o.spec.id}")
        }
        assertEquals("piper-zh_CN-xiao_ya-medium-int8", r.first { it.lang == "zh" }.recommended!!.spec.id)
    }

    @Test fun measuredSpeedCorrectsEstimates() {
        // 只看配置以为很慢的机型，实测快 3 倍以上：Kokoro 也可以推荐
        val fast = TtsRecommender(catalog) { 0.3 }
        val zh = fast.recommend(budget, listOf("zh", "en")).first { it.lang == "zh" }.recommended!!
        assertTrue(zh.spec.id.startsWith("kokoro"), zh.spec.id)
        val kokoro = catalog.voice("kokoro-int8-multi-lang-v1_0")!!
        assertEquals(rec.rawRtf(budget, kokoro) * 0.3, fast.estimateRtf(budget, kokoro), 1e-9)
        // 实测更慢时同样生效，系数有上下限
        val slow = TtsRecommender(catalog) { 100.0 }
        assertEquals(rec.rawRtf(flagship, kokoro) * TtsRecommender.MAX_FACTOR, slow.estimateRtf(flagship, kokoro), 1e-9)
    }

    @Test fun installedVoiceIsPreferred() {
        val r = rec.recommend(flagship, listOf("en"), installed = setOf("kitten-nano-en-v0_8-int8"))
        assertEquals("kitten-nano-en-v0_8-int8", r.single().recommended!!.spec.id)
    }

    @Test fun thirtyTwoBitPhonesGetNoOfflineVoice() {
        val old = device(2000, 8, 2, abis = listOf("armeabi-v7a"))
        rec.recommend(old, listOf("en", "zh")).forEach { assertNull(it.recommended, it.lang) }
    }
}
