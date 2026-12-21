package dev.aidict.ai

import kotlinx.serialization.Serializable

/** 手机硬件概况，由 App 端的 DeviceProfiler 采集；这里保持纯数据，便于测试推荐逻辑。 */
@Serializable
data class DeviceProfile(
    val totalRamMb: Long,
    val availableRamMb: Long,
    val freeStorageMb: Long,
    /** 例如 "SM8650"、"Tensor G4"、"mt6989"；未知为空。 */
    val socModel: String? = null,
    val socManufacturer: String? = null,
    val cpuCores: Int,
    /** 各核心最高频率（MHz），大核在前。 */
    val cpuMaxFreqMhz: List<Int> = emptyList(),
    val supportedAbis: List<String>,
    /** /proc/cpuinfo 的 Features：asimddp（dotprod）、i8mm、sve…… */
    val cpuFeatures: Set<String> = emptySet(),
    val vulkanSupported: Boolean = false,
    val sdkInt: Int,
    val lowRamDevice: Boolean = false,
) {
    val is64BitArm: Boolean get() = "arm64-v8a" in supportedAbis
    val isX86_64: Boolean get() = supportedAbis.firstOrNull() == "x86_64"
    val hasDotProd: Boolean get() = "asimddp" in cpuFeatures || "dotprod" in cpuFeatures
    val hasI8mm: Boolean get() = "i8mm" in cpuFeatures

    /**
     * 粗略的 CPU 推理算力指数（≈ 骁龙 8 Gen 2 为 100）。
     * 依据：大核频率、核心数、int8 点积/矩阵指令。只用于排序和估算速度，不追求精确。
     */
    val cpuScore: Double
        get() {
            // 模拟器和部分机型读不到 cpufreq（全是 0），这时按 2 GHz 估算，避免显示「0 字/秒」
            val top = cpuMaxFreqMhz.filter { it > 0 }.sortedDescending()
            val big = top.take(4).ifEmpty { listOf(2000) }
            val freq = big.average()
            var score = freq / 3200.0 * 100.0 * (minOf(cpuCores, 8) / 8.0).coerceAtLeast(0.5)
            if (hasDotProd) score *= 1.25
            if (hasI8mm) score *= 1.35
            if (!is64BitArm && !isX86_64) score *= 0.3
            return score
        }
}
