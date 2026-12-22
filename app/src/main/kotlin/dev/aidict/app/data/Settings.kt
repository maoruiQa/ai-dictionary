package dev.aidict.app.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dev.aidict.ai.CloudProfile
import dev.aidict.model.AppJson
import dev.aidict.speech.TtsApiConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.Serializable

/** 用户设置（不含密钥；密钥见 [SecretStore]）。整体以 JSON 存在 DataStore 里。 */
@Serializable
data class AppSettings(
    val onboarded: Boolean = false,
    /** 母语：释义优先语言、AI 讲解语言。 */
    val nativeLang: String = "zh",
    /** 正在学的语言，按优先级排序（源语言识别时用）。 */
    val learningLangs: List<String> = listOf("en", "de"),
    /** 查词的目标语言（译词显示成哪种语言）。 */
    val targetLang: String = "zh",
    val onlineEnabled: Boolean = true,
    /** none | local:<modelId> | cloud:<profileId>（旧版的 claude | openai 会被迁移成 cloud:…） */
    val aiEngine: String = "none",
    val autoAiExplain: Boolean = false,
    /** 用户自己配置的云端 API（协议、地址、模型；Key 加密另存）。 */
    val cloudProfiles: List<CloudProfile> = emptyList(),
    // 旧版字段，仅用于迁移
    val claudeModel: String = "",
    val openAiProvider: String = "",
    val openAiBaseUrl: String = "",
    val openAiModel: String = "",
    /** mymemory | deepl | baidu | ai */
    val translator: String = "mymemory",
    val catalogUrls: List<String> = DEFAULT_CATALOG_URLS,
    /** 额外的下载镜像：含 {url} 的为前缀代理模板，否则视为基础地址。 */
    val extraMirrors: List<String> = DEFAULT_MIRRORS,
    val disabledPacks: Set<String> = emptySet(),
    val packOrder: List<String> = emptyList(),
    val syncOwner: String = "",
    val syncRepo: String = "",
    val syncEnabled: Boolean = false,
    val dailyNewWords: Int = 20,
    val desiredRetention: Double = 0.9,
    /** system | light | dark */
    val theme: String = "system",
    val fontScale: Float = 1f,
    val defaultWordbook: String = "",
    /** 朗读引擎的优先顺序：auto（离线音色 → 系统 → 在线 API）| offline | system | api。真人录音始终优先。 */
    val ttsEngine: String = "auto",
    val ttsSpeed: Float = 1f,
    /** 每种语言选用的离线音色：语言 → 音色 id（没选时用已安装的推荐音色）。 */
    val ttsVoices: Map<String, String> = emptyMap(),
    /** 多说话人音色选用的说话人编号："音色 id:语言" → sid。 */
    val ttsSpeakers: Map<String, Int> = emptyMap(),
    /** 外部 TTS 服务（Key 在 SecretStore.TTS_API_KEY）。 */
    val ttsApi: TtsApiConfig? = null,
) {
    companion object {
        /** 词库目录 packs.json 的默认地址（项目仓库的 packs-v1 Release；用户可在设置里改）。包文件从同一目录下载。 */
        val DEFAULT_CATALOG_URLS = listOf("https://github.com/maoruiQa/ai-dictionary/releases/download/packs-v1/packs.json")
        val DEFAULT_MIRRORS = listOf<String>()
    }
}

private val Context.store by preferencesDataStore("settings")
private val KEY = stringPreferencesKey("settings_json")

class SettingsRepository(private val context: Context, scope: CoroutineScope) {
    private fun decode(s: String?) = s?.let { runCatching { AppJson.decodeFromString(AppSettings.serializer(), it) }.getOrNull() } ?: AppSettings()

    val flow: StateFlow<AppSettings> = context.store.data.map { decode(it[KEY]) }
        .stateIn(scope, SharingStarted.Eagerly, runBlocking { decode(context.store.data.first()[KEY]) })

    val current: AppSettings get() = flow.value

    suspend fun update(transform: (AppSettings) -> AppSettings) {
        context.store.edit { prefs ->
            prefs[KEY] = AppJson.encodeToString(AppSettings.serializer(), transform(decode(prefs[KEY])))
        }
    }
}
