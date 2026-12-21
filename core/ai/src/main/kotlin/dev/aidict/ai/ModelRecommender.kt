package dev.aidict.ai

import kotlin.math.roundToInt

/** 推荐理由/警告，以代码 + 参数表示，由界面层本地化。 */
data class Reason(val code: Code, val args: List<String> = emptyList()) {
    enum class Code {
        RAM_TIER,            // args: totalGb, budgetMb
        FITS_MEMORY,         // args: runtimeMb
        TOO_BIG,             // args: runtimeMb, budgetMb
        GOOD_FOR_LANGUAGES,  // args: comma separated languages
        EST_SPEED,           // args: tokensPerSecond
        FAST_INT8,           // device has i8mm / dotprod
        SLOW_WARNING,        // args: tokensPerSecond
        LOW_STORAGE,         // args: freeMb, neededMb
        NOT_ARM64,           // 32-bit device: local AI unavailable
        LOW_RAM,             // < 3 GB
        PREFER_CLOUD,
    }
}

data class ModelOption(
    val spec: LocalModelSpec,
    val estTokensPerSec: Double,
    val runtimeMb: Long,
    val languageFit: Double,
    val fits: Boolean,
    val reasons: List<Reason>,
)

data class Recommendation(
    /** 推荐模型；null 表示建议不用本地模型（改用云端或仅词典）。 */
    val primary: ModelOption?,
    /** 其余可运行的备选，按推荐度排序。 */
    val alternatives: List<ModelOption>,
    /** 放不下的模型（灰显，说明原因）。 */
    val unsupported: List<ModelOption>,
    val deviceReasons: List<Reason>,
)

/**
 * 根据设备配置和用户语言推荐本地模型。
 *
 * 规则：
 *  - 内存预算 = 总内存 × 比例（≤4GB 机型 30%，≤8GB 38%，更大 42%），运行时估算内存必须 ≤ 预算；
 *  - 存储需留 1GB 余量；
 *  - 预计速度 < 4 tok/s 的不推荐为首选；
 *  - 在放得下且够快的模型中，按「参数量带来的质量 × 用户语言能力」打分取最高。
 */
class ModelRecommender(private val catalog: ModelCatalog) {

    fun memoryBudgetMb(device: DeviceProfile): Long {
        val ratio = when {
            device.totalRamMb <= 4500 -> 0.30
            device.totalRamMb <= 8500 -> 0.38
            else -> 0.42
        }
        return (device.totalRamMb * ratio).toLong()
    }

    /** 预计生成速度（token/s）：与算力成正比，与模型大小成反比；以 8 Gen 2 跑 4B Q4 ≈ 9 tok/s 校准。 */
    fun estimateTokensPerSecond(device: DeviceProfile, spec: LocalModelSpec): Double {
        val gbWeights = spec.sizeBytes / 1e9
        return (device.cpuScore / 100.0) * (9.0 * 2.6 / gbWeights).coerceAtMost(60.0)
    }

    fun recommend(device: DeviceProfile, languages: List<String>): Recommendation {
        val deviceReasons = ArrayList<Reason>()
        val budget = memoryBudgetMb(device)
        deviceReasons += Reason(Reason.Code.RAM_TIER, listOf(fmtGb(device.totalRamMb), budget.toString()))
        if (!device.is64BitArm && !device.isX86_64) {
            deviceReasons += Reason(Reason.Code.NOT_ARM64)
            deviceReasons += Reason(Reason.Code.PREFER_CLOUD)
            return Recommendation(null, emptyList(), catalog.models.map { option(device, it, languages, budget, false) }, deviceReasons)
        }
        if (device.totalRamMb < 3000) deviceReasons += Reason(Reason.Code.LOW_RAM)
        if (device.hasI8mm || device.hasDotProd) deviceReasons += Reason(Reason.Code.FAST_INT8)

        val options = catalog.models.map { spec ->
            val fitsRam = spec.runtimeMb() <= budget
            val fitsDisk = spec.sizeMb + 1024 <= device.freeStorageMb
            option(device, spec, languages, budget, fitsRam && fitsDisk)
        }
        val runnable = options.filter { it.fits }
        val fastEnough = runnable.filter { it.estTokensPerSec >= MIN_TOKENS_PER_SEC }
        val ranked = (fastEnough.ifEmpty { runnable }).sortedByDescending { score(it) }
        val primary = ranked.firstOrNull()
        if (primary == null) deviceReasons += Reason(Reason.Code.PREFER_CLOUD)
        val alternatives = runnable.filter { it !== primary }.sortedByDescending { score(it) }
        return Recommendation(primary, alternatives, options.filter { !it.fits }, deviceReasons)
    }

    private fun score(o: ModelOption): Double {
        // 质量随参数量对数增长；语言适配是乘数；太慢会被扣分
        val quality = kotlin.math.ln(1.0 + o.spec.paramsB * 2.0)
        val speedPenalty = if (o.estTokensPerSec < 8) o.estTokensPerSec / 8.0 else 1.0
        return quality * (o.languageFit / 5.0 + 0.5) * (0.6 + 0.4 * speedPenalty)
    }

    private fun option(device: DeviceProfile, spec: LocalModelSpec, languages: List<String>, budget: Long, fits: Boolean): ModelOption {
        val tps = estimateTokensPerSecond(device, spec)
        val langFit = if (languages.isEmpty()) spec.defaultLanguageScore else languages.map { spec.languageScore(it) }.average()
        val reasons = ArrayList<Reason>()
        val runtime = spec.runtimeMb()
        reasons += if (runtime <= budget) Reason(Reason.Code.FITS_MEMORY, listOf(runtime.toString()))
        else Reason(Reason.Code.TOO_BIG, listOf(runtime.toString(), budget.toString()))
        if (spec.sizeMb + 1024 > device.freeStorageMb) {
            reasons += Reason(Reason.Code.LOW_STORAGE, listOf(device.freeStorageMb.toString(), (spec.sizeMb + 1024).toString()))
        }
        val good = languages.filter { spec.languageScore(it) >= 4.0 }
        if (good.isNotEmpty()) reasons += Reason(Reason.Code.GOOD_FOR_LANGUAGES, listOf(good.joinToString(",")))
        reasons += Reason(Reason.Code.EST_SPEED, listOf(((tps * 10).roundToInt() / 10.0).toString()))
        if (tps < MIN_TOKENS_PER_SEC) reasons += Reason(Reason.Code.SLOW_WARNING, listOf(((tps * 10).roundToInt() / 10.0).toString()))
        return ModelOption(spec, tps, runtime, langFit, fits, reasons)
    }

    private fun fmtGb(mb: Long) = ((mb / 1024.0) * 10).roundToInt().div(10.0).toString()

    companion object {
        const val MIN_TOKENS_PER_SEC = 4.0
    }
}
