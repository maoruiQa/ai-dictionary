package dev.aidict.app.ai

import android.content.Context
import androidx.work.WorkInfo
import androidx.work.WorkManager
import dev.aidict.ai.ClaudeEngine
import dev.aidict.ai.LlmEngine
import dev.aidict.ai.LocalModelSpec
import dev.aidict.ai.ModelCatalog
import dev.aidict.ai.ModelRecommender
import dev.aidict.ai.OpenAiCompatEngine
import dev.aidict.ai.OpenAiProvider
import dev.aidict.app.data.DownloadWorker
import dev.aidict.app.data.SecretStore
import dev.aidict.app.data.SettingsRepository
import dev.aidict.llama.LlamaEngine
import dev.aidict.online.NetworkProbe
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import java.io.File

/** 模型目录、本地模型下载、当前 AI 引擎的创建与缓存。 */
class AiManager(
    private val context: Context,
    private val settings: SettingsRepository,
    private val secrets: SecretStore,
    private val probe: NetworkProbe,
) {
    val catalog: ModelCatalog = runCatching {
        File(context.filesDir, "models.json").takeIf { it.exists() }?.let { ModelCatalog.parse(it.readText()) }
    }.getOrNull() ?: ModelCatalog.bundled()

    val recommender = ModelRecommender(catalog)
    val modelDir = File(context.filesDir, "models").apply { mkdirs() }

    private val _installed = MutableStateFlow(scanInstalled())
    val installed: StateFlow<Set<String>> = _installed

    private fun scanInstalled(): Set<String> = catalog.models.filter { File(modelDir, it.file).let { f -> f.exists() && f.length() == it.sizeBytes } }.map { it.id }.toSet()

    fun refresh() { _installed.value = scanInstalled() }

    fun fileOf(spec: LocalModelSpec) = File(modelDir, spec.file)

    /** 下载源按可达性/速度排序：国内直连时 HuggingFace 不通，自动走 hf-mirror / ModelScope。 */
    suspend fun download(spec: LocalModelSpec) {
        val ranked = probe.rank(spec.sources.map { it.url })
        val urls = ranked + spec.sources.map { it.url }.filter { it !in ranked }
        DownloadWorker.enqueue(
            context, "model:${spec.id}", KIND, spec.name, urls, fileOf(spec), spec.sha256, spec.sizeBytes,
        )
    }

    fun progress(): Flow<Map<String, Pair<Long, Long>>> =
        WorkManager.getInstance(context).getWorkInfosByTagFlow("${DownloadWorker.TAG}:$KIND").map { infos ->
            infos.filter { it.state == WorkInfo.State.RUNNING || it.state == WorkInfo.State.ENQUEUED }.associate { w ->
                val dest = w.progress.getString(DownloadWorker.KEY_DEST)
                (catalog.models.firstOrNull { m -> w.tags.contains("model:${m.id}") }?.id ?: dest ?: w.id.toString()) to
                    (w.progress.getLong(DownloadWorker.KEY_DONE, 0) to w.progress.getLong(DownloadWorker.KEY_TOTAL, -1))
            }
        }

    fun cancelDownload(spec: LocalModelSpec) = WorkManager.getInstance(context).cancelUniqueWork("model:${spec.id}")

    fun delete(spec: LocalModelSpec) {
        if (cached?.first == "local:${spec.id}") release()
        fileOf(spec).delete()
        refresh()
    }

    // ---------------------------------------------------------------- 引擎
    private var cached: Pair<String, LlmEngine>? = null

    /** 当前设置对应的引擎；未配置或缺少 Key/模型时返回 null。 */
    @Synchronized
    fun engine(): LlmEngine? {
        val s = settings.current
        val key = engineKey()
        cached?.let { (k, e) -> if (k == key) return e }
        release()
        val e: LlmEngine? = when {
            s.aiEngine == "claude" -> secrets.get(SecretStore.CLAUDE)?.let { ClaudeEngine(it, s.claudeModel) }
            s.aiEngine == "openai" -> {
                val p = runCatching { OpenAiProvider.valueOf(s.openAiProvider) }.getOrDefault(OpenAiProvider.CUSTOM)
                val base = s.openAiBaseUrl.ifBlank { p.baseUrl }
                val model = s.openAiModel.ifBlank { p.defaultModel }
                if (base.isBlank() || model.isBlank()) null
                else OpenAiCompatEngine(base, secrets.get(SecretStore.OPENAI_PREFIX + p.name), model, p.displayName)
            }
            s.aiEngine.startsWith("local:") -> {
                val spec = catalog.models.firstOrNull { it.id == s.aiEngine.removePrefix("local:") }
                if (spec == null || spec.id !in _installed.value) null
                else LlamaEngine(fileOf(spec).path, spec.name, spec.thinkingToggle, threads = recommendedThreads())
            }
            else -> null
        }
        if (e != null) cached = key to e
        return e
    }

    private fun engineKey(): String {
        val s = settings.current
        return listOf(s.aiEngine, s.claudeModel, s.openAiProvider, s.openAiBaseUrl, s.openAiModel,
            secrets.get(SecretStore.CLAUDE)?.hashCode(), secrets.get(SecretStore.OPENAI_PREFIX + s.openAiProvider)?.hashCode()).joinToString("|")
    }

    /** 释放本地模型占用的内存（onTrimMemory 时调用）。 */
    @Synchronized
    fun release() {
        (cached?.second as? AutoCloseable)?.close()
        cached = null
    }

    private fun recommendedThreads(): Int {
        // 大核数量：频率最高的那一档核心
        val freqs = (0 until 16).mapNotNull { i ->
            runCatching { File("/sys/devices/system/cpu/cpu$i/cpufreq/cpuinfo_max_freq").readText().trim().toInt() }.getOrNull()
        }
        if (freqs.isEmpty()) return 4
        val sorted = freqs.sortedDescending()
        val cutoff = sorted.first() * 0.8
        return sorted.count { it >= cutoff }.coerceIn(2, 6).let { if (it < 4 && freqs.size >= 8) 4 else it }
    }

    companion object { const val KIND = "model" }
}
