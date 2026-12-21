package dev.aidict.ai

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ModelRecommenderTest {
    private val catalog = ModelCatalog.bundled()
    private val rec = ModelRecommender(catalog)

    private fun device(ramGb: Double, freqs: List<Int> = listOf(3300, 3150, 3150, 2960), feats: Set<String> = setOf("asimddp", "i8mm"), storageGb: Int = 64, abi: String = "arm64-v8a") =
        DeviceProfile(
            totalRamMb = (ramGb * 1024).toLong(), availableRamMb = (ramGb * 400).toLong(), freeStorageMb = storageGb * 1024L,
            cpuCores = 8, cpuMaxFreqMhz = freqs, supportedAbis = listOf(abi), cpuFeatures = feats, sdkInt = 35,
        )

    @Test
    fun catalogIsValid() {
        assertTrue(catalog.models.size >= 5)
        catalog.models.forEach {
            assertEquals(64, it.sha256.length, it.id)
            assertTrue(it.sources.any { s -> s.cnFriendly }, "${it.id} needs a China-friendly mirror")
            assertTrue(it.sources.first().url.endsWith(it.file))
        }
    }

    @Test
    fun budgetScalesWithRam() {
        val low = rec.recommend(device(4.0), listOf("zh", "de"))
        assertEquals("qwen3.5-0.8b-q4_0", low.primary?.spec?.id, "4GB phone gets the smallest model")
        val mid = rec.recommend(device(8.0), listOf("zh", "de"))
        assertTrue(mid.primary!!.spec.paramsB in 2.0..4.0, "8GB → 2–4B, got ${mid.primary!!.spec.id}")
        val high = rec.recommend(device(16.0), listOf("zh", "de"))
        assertTrue(high.primary!!.spec.paramsB >= 4.0, "16GB flagship → ≥4B, got ${high.primary!!.spec.id}")
        assertTrue(high.alternatives.isNotEmpty())
    }

    @Test
    fun slowCpuPrefersSmallerModel() {
        val slow = rec.recommend(device(12.0, freqs = listOf(2000, 2000, 1800, 1800), feats = emptySet()), listOf("en"))
        val fast = rec.recommend(device(12.0), listOf("en"))
        assertTrue(slow.primary!!.spec.sizeBytes < fast.primary!!.spec.sizeBytes, "${slow.primary!!.spec.id} vs ${fast.primary!!.spec.id}")
        assertTrue(slow.primary!!.estTokensPerSec >= ModelRecommender.MIN_TOKENS_PER_SEC)
    }

    @Test
    fun thirtyTwoBitAndTinyDevicesGetNoLocalModel() {
        val armv7 = rec.recommend(device(3.0, abi = "armeabi-v7a"), listOf("zh"))
        assertNull(armv7.primary)
        assertTrue(armv7.deviceReasons.any { it.code == Reason.Code.NOT_ARM64 })
        val full = rec.recommend(device(8.0, storageGb = 1), listOf("zh"))
        assertNull(full.primary, "no storage → nothing fits")
        assertTrue(full.unsupported.all { o -> o.reasons.any { it.code == Reason.Code.LOW_STORAGE } })
    }

    @Test
    fun languageFitBreaksTies() {
        val r = rec.recommend(device(8.0), listOf("de", "fr", "es"))
        assertNotNull(r.primary)
        val zh = rec.recommend(device(8.0), listOf("zh"))
        assertNotNull(zh.primary)
        assertEquals("Qwen3.5", zh.primary!!.spec.family, "Chinese users get Qwen")
    }
}
