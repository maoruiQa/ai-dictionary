package dev.aidict.app.speech

import android.content.Context
import android.util.Log
import dev.aidict.app.data.SecretStore
import dev.aidict.app.data.SettingsRepository
import dev.aidict.speech.TtsApiConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** 朗读引擎。 */
enum class TtsEngine { OFFLINE, SYSTEM, API }

/**
 * 发音：词条有真人录音（维基共享资源）时优先播放录音；
 * 否则按设置的顺序尝试 离线音色（sherpa-onnx）/ 系统 TTS / 在线 TTS API，前一个不可用就换下一个。
 */
class Speaker(
    context: Context,
    private val settings: SettingsRepository,
    private val secrets: SecretStore,
    val voices: OfflineVoices,
) {
    val system = SystemTts(context)
    val api = ApiTts(context)
    private val out = AudioOut()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var job: Job? = null

    fun order(pref: String = settings.current.ttsEngine): List<TtsEngine> = when (pref) {
        "system" -> listOf(TtsEngine.SYSTEM, TtsEngine.OFFLINE, TtsEngine.API)
        "api" -> listOf(TtsEngine.API, TtsEngine.OFFLINE, TtsEngine.SYSTEM)
        else -> listOf(TtsEngine.OFFLINE, TtsEngine.SYSTEM, TtsEngine.API)
    }

    fun speak(text: String, lang: String) {
        stop()
        if (text.isBlank()) return
        job = scope.launch {
            for (e in order()) if (attempt(e, text, lang).isSuccess) return@launch
            Log.w(LOG, "no TTS engine could speak $lang")
        }
    }

    /** 用指定引擎读一次（设置页的「试听」），返回失败原因。 */
    suspend fun test(engine: TtsEngine, text: String, lang: String): Result<Unit> {
        stop()
        return attempt(engine, text, lang)
    }

    private suspend fun attempt(e: TtsEngine, text: String, lang: String): Result<Unit> {
        val speed = settings.current.ttsSpeed
        return try {
            when (e) {
                TtsEngine.OFFLINE -> {
                    val pcm = voices.synthesize(lang, text, speed) ?: return Result.failure(IllegalStateException("no offline voice for $lang"))
                    out.playPcm(pcm.samples, pcm.sampleRate)
                }
                TtsEngine.SYSTEM -> if (!system.speak(text, lang, speed)) return Result.failure(IllegalStateException("system TTS has no $lang voice"))
                TtsEngine.API -> {
                    val cfg = settings.current.ttsApi ?: return Result.failure(IllegalStateException("no TTS API configured"))
                    val f = api.fetch(cfg, secrets.get(SecretStore.TTS_API_KEY), text, lang, speed).getOrElse { return Result.failure(it) }
                    out.playMedia(f.path) {}
                }
            }
            Result.success(Unit)
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            // 包括 UnsatisfiedLinkError 等：换下一个引擎
            Log.w(LOG, "$e failed for $lang: $t")
            Result.failure(t)
        }
    }

    /** 试听某个离线音色（还没设为该语言的默认时也能听）。 */
    suspend fun preview(voiceId: String, lang: String, text: String, sid: Int? = null): Result<Unit> = runCatching {
        stop()
        val v = voices.catalog.voice(voiceId) ?: error("unknown voice $voiceId")
        val pcm = voices.synthesize(lang, text, settings.current.ttsSpeed, voice = v, sid = sid) ?: error("not installed")
        out.playPcm(pcm.samples, pcm.sampleRate)
    }

    /** 用还没保存的在线 API 配置试听。 */
    suspend fun testApi(cfg: TtsApiConfig, key: String?, text: String, lang: String): Result<Unit> {
        stop()
        return api.fetch(cfg, key, text, lang, settings.current.ttsSpeed).map { out.playMedia(it.path) {} }
    }

    /** 播放录音地址；失败时改用 TTS。 */
    fun play(url: String, fallbackText: String, lang: String) {
        stop()
        out.playMedia(url) { scope.launch { speak(fallbackText, lang) } }
    }

    fun stop() {
        job?.cancel()
        job = null
        out.stop()
        system.stop()
    }

    private companion object { const val LOG = "aidict-tts" }
}
