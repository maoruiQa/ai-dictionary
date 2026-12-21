package dev.aidict.speech

import dev.aidict.ai.DeviceProfile

/** 某种语言的一个离线音色选项。 */
data class VoiceOption(
    val spec: TtsVoiceSpec,
    val lang: String,
    /** 估算的实时率：合成 1 秒语音要几秒（越小越快）。 */
    val rtf: Double,
    val runtimeMb: Long,
    val fits: Boolean,
    /** 这个模型还能读用户的哪些其他语言（一次下载多用）。 */
    val alsoCovers: List<String>,
    val reasons: List<Reason>,
) {
    enum class Reason { TOO_SLOW, NOT_ENOUGH_RAM, NOT_ENOUGH_STORAGE, UNSUPPORTED_CPU, NON_COMMERCIAL, FAST, HIGH_QUALITY, SHARED }
}

data class LangVoices(val lang: String, val recommended: VoiceOption?, val options: List<VoiceOption>)

/**
 * 按手机配置推荐离线音色：
 * - 速度：relCost × 机型算力估出实时率，太慢的不推荐（查词要「点了就响」）；
 * - 内存 / 存储放得下；
 * - 同等条件下优先音质高、一个模型能覆盖用户多种语言、可商用的。
 */
class TtsRecommender(
    private val catalog: TtsCatalog,
    /**
     * 本机实测校正系数（实测实时率 ÷ 按配置估算的实时率），默认 1。
     * 用过任一离线音色后由 App 记录，之后所有音色的估算都乘上它：只看配置估得不准时（读不到 CPU 频率的机型、模拟器）自动修正。
     */
    private val speedFactor: () -> Double = { 1.0 },
) {

    /** 只按配置估算的实时率：算力指数 100（≈ 骁龙 8 Gen 2，2 线程）时 Piper-low 约 0.05。 */
    fun rawRtf(device: DeviceProfile, spec: TtsVoiceSpec): Double =
        spec.relCost * 0.05 * (100.0 / device.cpuScore.coerceAtLeast(5.0))

    /** 经本机实测校正后的实时率。 */
    fun estimateRtf(device: DeviceProfile, spec: TtsVoiceSpec): Double =
        rawRtf(device, spec) * speedFactor().coerceIn(MIN_FACTOR, MAX_FACTOR)

    fun runtimeMb(spec: TtsVoiceSpec): Long = (spec.sizeMb * 1.6 + 60).toLong()

    fun option(device: DeviceProfile, spec: TtsVoiceSpec, lang: String, userLangs: List<String>): VoiceOption {
        val reasons = ArrayList<VoiceOption.Reason>()
        val rtf = estimateRtf(device, spec)
        val mem = runtimeMb(spec)
        val cpuOk = device.is64BitArm || device.isX86_64
        val ramOk = mem <= device.totalRamMb * 0.2
        val diskOk = spec.sizeMb * 2 + 200 <= device.freeStorageMb
        val speedOk = rtf <= MAX_RTF
        if (!cpuOk) reasons += VoiceOption.Reason.UNSUPPORTED_CPU
        if (!ramOk) reasons += VoiceOption.Reason.NOT_ENOUGH_RAM
        if (!diskOk) reasons += VoiceOption.Reason.NOT_ENOUGH_STORAGE
        if (!speedOk) reasons += VoiceOption.Reason.TOO_SLOW
        if (rtf <= FAST_RTF) reasons += VoiceOption.Reason.FAST
        if (spec.qualityFor(lang) >= 5) reasons += VoiceOption.Reason.HIGH_QUALITY
        if (spec.nonCommercial) reasons += VoiceOption.Reason.NON_COMMERCIAL
        val also = userLangs.filter { it != lang && it in spec.langs }
        if (also.isNotEmpty()) reasons += VoiceOption.Reason.SHARED
        return VoiceOption(spec, lang, rtf, mem, cpuOk && ramOk && diskOk && speedOk, also, reasons)
    }

    fun score(o: VoiceOption): Double {
        var s = o.spec.qualityFor(o.lang) * 2.0
        if (o.rtf > FAST_RTF) s -= (o.rtf - FAST_RTF) * 6
        s -= o.spec.sizeMb / 200.0
        s += 0.8 * o.alsoCovers.size
        if (o.spec.nonCommercial) s -= 0.5
        return s
    }

    /**
     * 为 [langs]（母语 + 学习语言 + 目标语言，按重要性排序）各推荐一个音色。
     * [installed] 里已有的音色优先（已经下载了就不必再下一个）。
     */
    fun recommend(device: DeviceProfile, langs: List<String>, installed: Set<String> = emptySet()): List<LangVoices> =
        langs.distinct().map { lang ->
            // 已下载且能流畅运行的音色排在最前：不必为了略好一点的音质再下载一个
            val options = catalog.voicesFor(lang).map { option(device, it, lang, langs) }
                .sortedWith(compareByDescending<VoiceOption> { it.fits && it.spec.id in installed }.thenByDescending { score(it) })
            LangVoices(lang, options.firstOrNull { it.fits }, options)
        }

    companion object {
        const val MAX_RTF = 1.2
        const val FAST_RTF = 0.5
        const val MIN_FACTOR = 0.2
        const val MAX_FACTOR = 4.0
    }
}
