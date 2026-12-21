package dev.aidict.app.ai

import android.app.ActivityManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.StatFs
import dev.aidict.ai.DeviceProfile
import java.io.File

/** 读取手机配置，供模型推荐使用。兼容 Android 10（API 29）起的所有版本。 */
object DeviceProfiler {
    fun profile(context: Context): DeviceProfile {
        val am = context.getSystemService(ActivityManager::class.java)
        val mi = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        val stat = StatFs(context.filesDir.path)
        val (socModel, socMaker) = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Build.SOC_MODEL.takeIf { it.isNotBlank() && it != Build.UNKNOWN } to Build.SOC_MANUFACTURER.takeIf { it.isNotBlank() && it != Build.UNKNOWN }
        } else {
            // Android 10–11 没有 SOC_MODEL，退回 Build.HARDWARE / cpuinfo 的 Hardware 行
            (cpuinfoField("Hardware") ?: Build.HARDWARE) to null
        }
        val vulkan = context.packageManager.hasSystemFeature(PackageManager.FEATURE_VULKAN_HARDWARE_VERSION, 0x401000)
        return DeviceProfile(
            totalRamMb = mi.totalMem / (1024 * 1024),
            availableRamMb = mi.availMem / (1024 * 1024),
            freeStorageMb = stat.availableBytes / (1024 * 1024),
            socModel = socModel,
            socManufacturer = socMaker,
            cpuCores = Runtime.getRuntime().availableProcessors(),
            cpuMaxFreqMhz = cpuFreqs(),
            supportedAbis = Build.SUPPORTED_ABIS.toList(),
            cpuFeatures = cpuinfoField("Features")?.split(' ')?.filter { it.isNotBlank() }?.toSet().orEmpty(),
            vulkanSupported = vulkan,
            sdkInt = Build.VERSION.SDK_INT,
            lowRamDevice = am.isLowRamDevice,
        )
    }

    private fun cpuFreqs(): List<Int> = (0 until 16).mapNotNull { i ->
        runCatching { File("/sys/devices/system/cpu/cpu$i/cpufreq/cpuinfo_max_freq").readText().trim().toInt() / 1000 }.getOrNull()
    }

    private fun cpuinfoField(name: String): String? = runCatching {
        File("/proc/cpuinfo").readLines().firstOrNull { it.startsWith(name) }?.substringAfter(':')?.trim()
    }.getOrNull()

    fun describe(p: DeviceProfile): String = buildString {
        append(p.socModel ?: Build.MODEL)
        append(" · ").append("%.0f".format(p.totalRamMb / 1024.0)).append("GB RAM")
        append(" · ").append(p.cpuCores).append(" cores")
        if (p.hasI8mm) append(" · i8mm") else if (p.hasDotProd) append(" · dotprod")
        append(" · Android ").append(Build.VERSION.RELEASE)
    }
}
