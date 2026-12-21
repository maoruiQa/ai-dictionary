package dev.aidict.app.ai

import android.content.Context
import androidx.work.WorkInfo
import androidx.work.WorkManager
import dev.aidict.ai.ApiProtocol
import dev.aidict.ai.ClaudeEngine
import dev.aidict.ai.CloudEngines
import dev.aidict.ai.CloudPresets
import dev.aidict.ai.CloudProfile
import dev.aidict.ai.LlmEngine
import dev.aidict.ai.LocalModelSpec
import dev.aidict.ai.ModelCatalog
import dev.aidict.ai.ModelRecommender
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
            s.aiEngine.startsWith("cloud:") -> {
                val p = s.cloudProfiles.firstOrNull { it.id == s.aiEngine.removePrefix("cloud:") }
                if (p == null || p.baseUrl.isBlank() || p.model.isBlank()) null
                else CloudEngines.create(p, secrets.get(SecretStore.cloudKey(p.id)))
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
        val p = s.cloudProfiles.firstOrNull { "cloud:${it.id}" == s.aiEngine }
        return listOf(s.aiEngine, p?.hashCode(), p?.let { secrets.get(SecretStore.cloudKey(it.id))?.hashCode() }).joinToString("|")
    }

    /** 保存（新增或修改）一个云端配置；key 为 null 表示不改动已保存的 Key。 */
    suspend fun saveProfile(p: CloudProfile, key: String?) {
        if (key != null) secrets.put(SecretStore.cloudKey(p.id), key)
        settings.update { s -> s.copy(cloudProfiles = s.cloudProfiles.filterNot { it.id == p.id } + p) }
    }

    suspend fun deleteProfile(id: String) {
        secrets.put(SecretStore.cloudKey(id), null)
        settings.update { s ->
            s.copy(cloudProfiles = s.cloudProfiles.filterNot { it.id == id }, aiEngine = if (s.aiEngine == "cloud:$id") "none" else s.aiEngine)
        }
    }

    /** 旧版只有「Claude」「OpenAI 兼容」两个固定选项：转换成可编辑的云端配置（只做一次）。 */
    suspend fun migrateLegacyCloudSettings() {
        val s = settings.current
        if (s.aiEngine != "claude" && s.aiEngine != "openai") return
        val p = if (s.aiEngine == "claude") {
            val preset = CloudPresets.byId("anthropic")!!
            CloudProfile("legacy-claude", preset.name, ApiProtocol.ANTHROPIC, preset.baseUrl, s.claudeModel.ifBlank { ClaudeEngine.DEFAULT_MODEL }, presetId = preset.id)
                .also { secrets.get(SecretStore.CLAUDE)?.let { k -> secrets.put(SecretStore.cloudKey(it.id), k) } }
        } else {
            val legacyProvider = s.openAiProvider.ifBlank { "DEEPSEEK" }  // 旧版默认值不会写进存储
            val preset = CloudPresets.byId(legacyProvider.lowercase()) ?: CloudPresets.byId("custom")!!
            CloudProfile("legacy-openai", preset.name, ApiProtocol.OPENAI_CHAT, s.openAiBaseUrl.ifBlank { preset.baseUrl }, s.openAiModel.ifBlank { preset.defaultModel }, presetId = preset.id)
                .also { secrets.get(SecretStore.OPENAI_PREFIX + legacyProvider)?.let { k -> secrets.put(SecretStore.cloudKey(it.id), k) } }
        }
        settings.update { it.copy(cloudProfiles = it.cloudProfiles.filterNot { x -> x.id == p.id } + p, aiEngine = "cloud:${p.id}") }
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
