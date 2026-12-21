package dev.aidict.app.data

import android.content.Context
import androidx.work.WorkInfo
import androidx.work.WorkManager
import dev.aidict.dict.PackRegistry
import dev.aidict.model.AppJson
import dev.aidict.online.Http
import dev.aidict.online.getText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import dev.aidict.model.Languages
import kotlinx.serialization.Serializable
import okhttp3.Request
import java.io.File

@Serializable
data class PackInfo(
    val id: String,
    val name: String,
    val kind: String,
    val srcLang: String,
    val glossLang: String,
    val source: String,
    val license: String,
    val attribution: String = "",
    val version: String = "",
    val entries: Int = 0,
    val file: String,
    val size: Long,
    val sha256: String,
    val installedSize: Long = 0,
    val installedSha256: String? = null,
    /** "core"（核心语言，引导时推荐）或 "extra"（更多语言，手动安装）；旧目录没有该字段时按语言推断。 */
    val tier: String? = null,
) {
    val isCore: Boolean
        get() = (tier ?: if (Languages.isCore(srcLang) && glossLang.split(',').all { Languages.isCore(it) }) "core" else "extra") == "core"

    /** 「更多语言」分组用：包里第一个非核心语言。 */
    val extraLang: String
        get() = (listOf(srcLang) + glossLang.split(',')).firstOrNull { !Languages.isCore(it) } ?: srcLang
}

@Serializable
data class PackCatalog(val schemaVersion: Int = 1, val generated: String = "", val mirrors: List<String> = emptyList(), val packs: List<PackInfo> = emptyList())

data class InstalledPack(val id: String, val name: String, val kind: String, val srcLang: String, val glossLang: String, val sizeBytes: Long, val enabled: Boolean, val source: String, val license: String)

/** 词库目录、下载、启用/排序。 */
class PackManager(
    private val context: Context,
    private val settings: SettingsRepository,
    val registry: PackRegistry,
    val dir: File,
) {
    private val cacheFile = File(context.filesDir, "packs.json")
    private val _catalog = MutableStateFlow(loadCachedCatalog())
    val catalog: StateFlow<PackCatalog?> = _catalog

    private val _installed = MutableStateFlow(listInstalled())
    val installed: StateFlow<List<InstalledPack>> = _installed

    private fun loadCachedCatalog(): PackCatalog? {
        val text = when {
            cacheFile.exists() -> cacheFile.readText()
            else -> runCatching { context.assets.open("packs.json").bufferedReader().use { it.readText() } }.getOrNull()
        } ?: return null
        return runCatching { AppJson.decodeFromString(PackCatalog.serializer(), text) }.getOrNull()
    }

    /** 依次尝试各目录地址（含镜像）；全部失败时保留缓存。 */
    suspend fun refreshCatalog(): Result<PackCatalog> = withContext(Dispatchers.IO) {
        val s = settings.current
        val urls = s.catalogUrls.flatMap { expand(it, s.extraMirrors) }.distinct()
        var last: Throwable = IllegalStateException("no catalog URL configured")
        for (u in urls) {
            try {
                val text = Http.client.getText(Request.Builder().url(u).build())
                val cat = AppJson.decodeFromString(PackCatalog.serializer(), text)
                // 目录里没写镜像时，用目录自身所在目录作为下载基础地址
                val fixed = if (cat.mirrors.isEmpty()) cat.copy(mirrors = listOf(u.substringBeforeLast('/') + "/")) else cat
                cacheFile.writeText(AppJson.encodeToString(PackCatalog.serializer(), fixed))
                _catalog.value = fixed
                return@withContext Result.success(fixed)
            } catch (e: Exception) {
                last = e
            }
        }
        Result.failure(last)
    }

    /** 一个文件的所有候选下载地址：目录镜像 × 用户镜像模板。 */
    fun urlsFor(info: PackInfo): List<String> {
        val cat = _catalog.value ?: return emptyList()
        val s = settings.current
        return cat.mirrors.flatMap { base -> expand(base.trimEnd('/') + "/" + info.file, s.extraMirrors) }.distinct()
    }

    private fun expand(url: String, mirrors: List<String>): List<String> {
        val proxied = mirrors.filter { "{url}" in it }.map { it.replace("{url}", url) }
        return listOf(url) + proxied
    }

    fun download(info: PackInfo) {
        DownloadWorker.enqueue(
            context, name = "pack:${info.id}", kind = KIND, title = info.name, urls = urlsFor(info),
            dest = File(dir, info.id + ".sqlite"), sha256 = info.sha256, size = info.size,
            gunzip = info.file.endsWith(".gz"), finalSha256 = info.installedSha256,
        )
    }

    fun progress(): Flow<Map<String, Pair<Long, Long>>> =
        WorkManager.getInstance(context).getWorkInfosByTagFlow("${DownloadWorker.TAG}:$KIND").map { infos ->
            infos.filter { it.state == WorkInfo.State.RUNNING || it.state == WorkInfo.State.ENQUEUED }.associate { w ->
                val id = w.tags.firstOrNull { it.startsWith("pack:") }?.removePrefix("pack:") ?: w.id.toString()
                id to (w.progress.getLong(DownloadWorker.KEY_DONE, 0) to w.progress.getLong(DownloadWorker.KEY_TOTAL, -1))
            }
        }

    fun delete(id: String) {
        File(dir, "$id.sqlite").delete()
        reload()
    }

    suspend fun setEnabled(id: String, enabled: Boolean) {
        settings.update { s -> s.copy(disabledPacks = if (enabled) s.disabledPacks - id else s.disabledPacks + id) }
        applySettings()
    }

    suspend fun move(id: String, delta: Int) {
        val ids = _installed.value.map { it.id }
        val order = (settings.current.packOrder.filter { it in ids } + ids.filter { it !in settings.current.packOrder }).toMutableList()
        val i = order.indexOf(id)
        val j = (i + delta).coerceIn(0, order.lastIndex)
        if (i < 0 || i == j) return
        order.add(j, order.removeAt(i))
        settings.update { it.copy(packOrder = order) }
        applySettings()
    }

    fun applySettings() {
        registry.disabled = settings.current.disabledPacks
        registry.order = settings.current.packOrder
        _installed.value = listInstalled()
    }

    fun reload() {
        registry.reload()
        applySettings()
    }

    private fun listInstalled(): List<InstalledPack> {
        val disabled = settings.current.disabledPacks
        val order = settings.current.packOrder
        val d = registry.allDictionaries.map { it.meta } + registry.allSentencePacks.map { it.meta }
        return d.map { m ->
            InstalledPack(m.id, m.name, m.kind.name.lowercase(), m.srcLang, m.glossLang, File(dir, m.id + ".sqlite").length(), m.id !in disabled, m.sourceName, m.license)
        }.sortedBy { p -> order.indexOf(p.id).let { if (it < 0) Int.MAX_VALUE else it } }
    }

    /** 为语言组合推荐要下载的包：源语言的单语/英语/母语释义 + 例句。 */
    fun recommended(learning: List<String>, native: String): List<PackInfo> {
        val cat = _catalog.value ?: return emptyList()
        // 只推荐核心语言的包；韩语、意大利语等「更多语言」由用户在词库页手动安装
        return cat.packs.filter { p ->
            p.isCore && (
                (p.srcLang in learning && (p.glossLang == native || p.glossLang == "en" || p.glossLang == p.srcLang)) ||
                    (p.srcLang == native && p.glossLang in learning) ||
                    (p.kind == "sentences" && (p.srcLang in learning || p.srcLang == native))
                )
        }
    }

    companion object { const val KIND = "pack" }
}
