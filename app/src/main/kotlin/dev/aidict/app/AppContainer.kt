package dev.aidict.app

import android.content.Context
import dev.aidict.app.ai.AiManager
import dev.aidict.app.data.PackManager
import dev.aidict.app.data.SecretStore
import dev.aidict.app.data.SettingsRepository
import dev.aidict.app.data.SyncStoreImpl
import dev.aidict.app.data.UserData
import dev.aidict.app.speech.OfflineVoices
import dev.aidict.app.speech.Speaker
import dev.aidict.data.AppDatabase
import dev.aidict.dict.LookupEngine
import dev.aidict.dict.PackRegistry
import dev.aidict.online.NetworkProbe
import dev.aidict.sync.GitHubRepoConfig
import dev.aidict.sync.GitHubSync
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.io.File
import java.util.UUID

/** 手动依赖注入：整个应用共享的单例。 */
class AppContainer(val context: Context) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val settings = SettingsRepository(context, scope)
    val secrets = SecretStore(context)
    val probe = NetworkProbe()

    val packDir = File(context.filesDir, "packs")
    val registry = PackRegistry(packDir)
    val packs = PackManager(context, settings, registry, packDir).also { it.applySettings() }
    val lookup = LookupService(LookupEngine(registry), settings)

    val db = AppDatabase.create(context)
    val user: UserData = UserData(db, runBlocking { deviceId() })

    val ai = AiManager(context, settings, secrets, probe)
    val voices = OfflineVoices(context, settings, probe)
    val speaker = Speaker(context, settings, secrets, voices)

    init {
        scope.launch { ai.migrateLegacyCloudSettings() }
    }

    private suspend fun deviceId(): String {
        val kv = db.kv()
        kv.get("device_id")?.let { return it }
        val id = UUID.randomUUID().toString().take(8)
        kv.put(dev.aidict.data.KvEntity("device_id", id))
        return id
    }

    fun syncClient(): GitHubSync? {
        val s = settings.current
        val token = secrets.get(SecretStore.GITHUB_TOKEN) ?: return null
        if (s.syncOwner.isBlank() || s.syncRepo.isBlank()) return null
        return GitHubSync(GitHubRepoConfig(s.syncOwner, s.syncRepo, token), SyncStoreImpl(user), user.hlc)
    }

    /** 在下载任务里同步执行的后处理（如解压语音模型）；抛异常算这次下载失败。 */
    fun postProcessDownload(kind: String?, file: File) {
        if (kind == OfflineVoices.KIND) voices.postProcess(file)
    }

    /** DownloadWorker 完成后回调：刷新词库或模型列表。 */
    fun onDownloadFinished(kind: String?, file: File) {
        scope.launch {
            when (kind) {
                PackManager.KIND -> packs.reload()
                OfflineVoices.KIND, OfflineVoices.KIND_ASSET -> voices.refresh()
                AiManager.KIND -> {
                    ai.refresh()
                    // 还没选 AI 引擎时，下载好的本地模型直接启用
                    val id = ai.catalog.models.firstOrNull { ai.fileOf(it).path == file.path }?.id
                    if (id != null && settings.current.aiEngine == "none") settings.update { it.copy(aiEngine = "local:$id") }
                }
            }
        }
    }
}

val Context.container: AppContainer get() = (applicationContext as AiDictApp).container
