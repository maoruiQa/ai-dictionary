package dev.aidict.app.speech

import android.content.Context
import dev.aidict.speech.TtsApiClient
import dev.aidict.speech.TtsApiConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

/** 外部 TTS 服务：合成结果缓存在 cache 目录（同一个词不重复计费），总量超过上限时删最旧的。 */
class ApiTts(context: Context, private val client: TtsApiClient = TtsApiClient()) {
    private val dir = File(context.cacheDir, "tts-api").apply { mkdirs() }

    /** 返回可播放的本地文件。 */
    suspend fun fetch(cfg: TtsApiConfig, key: String?, text: String, lang: String, speed: Float): Result<File> = withContext(Dispatchers.IO) {
        val name = sha1("${cfg.protocol}|${cfg.baseUrl}|${cfg.model}|${cfg.voiceFor(lang)}|$lang|$speed|$text")
        val cached = dir.listFiles { f -> f.name.startsWith(name) }?.firstOrNull()
        if (cached != null && cached.length() > 0) {
            cached.setLastModified(System.currentTimeMillis())
            return@withContext Result.success(cached)
        }
        client.synthesize(cfg, key, text, lang, speed).map { audio ->
            val ext = when {
                "wav" in audio.mime -> "wav"
                "ogg" in audio.mime || "opus" in audio.mime -> "ogg"
                "aac" in audio.mime || "mp4" in audio.mime -> "m4a"
                else -> "mp3"
            }
            val f = File(dir, "$name.$ext")
            val tmp = File(dir, "$name.tmp")
            tmp.writeBytes(audio.bytes)
            tmp.renameTo(f)
            trim()
            f
        }
    }

    fun clear() { dir.listFiles()?.forEach { it.delete() } }

    fun sizeBytes(): Long = dir.listFiles()?.sumOf { it.length() } ?: 0

    private fun trim(maxBytes: Long = 50L * 1024 * 1024) {
        val files = dir.listFiles()?.sortedBy { it.lastModified() } ?: return
        var total = files.sumOf { it.length() }
        for (f in files) {
            if (total <= maxBytes) break
            total -= f.length()
            f.delete()
        }
    }

    private fun sha1(s: String) = MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
}
