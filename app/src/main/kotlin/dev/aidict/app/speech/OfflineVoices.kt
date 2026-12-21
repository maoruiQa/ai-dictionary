package dev.aidict.app.speech

import android.content.Context
import android.util.Log
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.k2fsa.sherpa.onnx.GenerationConfig
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsKittenModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsKokoroModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsMatchaModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsSupertonicModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import dev.aidict.app.ai.DeviceProfiler
import dev.aidict.app.data.DownloadWorker
import dev.aidict.app.data.SettingsRepository
import dev.aidict.online.NetworkProbe
import dev.aidict.speech.Archives
import dev.aidict.speech.TtsAsset
import dev.aidict.speech.TtsCatalog
import dev.aidict.speech.TtsRecommender
import dev.aidict.speech.TtsVoiceSpec
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.concurrent.Executors

/** 一段合成好的语音（单声道 float PCM）。 */
class Pcm(val samples: FloatArray, val sampleRate: Int)

/**
 * 离线语音模型（sherpa-onnx）：下载、解压、加载与合成。
 * 文件布局：filesDir/tts/<voiceId>/<topDir>/…（解压完成后写 .ok），共享文件在 filesDir/tts/shared/。
 */
class OfflineVoices(
    private val context: Context,
    private val settings: SettingsRepository,
    private val probe: NetworkProbe,
) {
    val catalog: TtsCatalog = TtsCatalog.bundled()
    private val profile by lazy { DeviceProfiler.profile(context) }
    /** 每个音色的「实测 ÷ 估算」实时率之比（指数平均），用来校正推荐里的速度估算。 */
    private val speedPrefs = context.getSharedPreferences("tts-speed", Context.MODE_PRIVATE)
    private val _speedFactor = MutableStateFlow(storedSpeedFactor())
    /** 本机实测校正系数：1 = 与按配置估算的一致，<1 = 比估算快。 */
    val speedFactor: StateFlow<Double> = _speedFactor
    val recommender = TtsRecommender(catalog) { _speedFactor.value }
    private val root = File(context.filesDir, "tts").apply { mkdirs() }
    private val sharedDir = File(root, "shared").apply { mkdirs() }

    private val _installed = MutableStateFlow(scan())
    val installed: StateFlow<Set<String>> = _installed

    fun voiceDir(v: TtsVoiceSpec) = File(root, v.id)
    private fun archiveFile(v: TtsVoiceSpec) = File(root, "${v.id}.tar.bz2")
    private fun assetFile(a: TtsAsset) = File(sharedDir, a.file)
    private fun assetReady(a: TtsAsset) = assetFile(a).let { it.isFile && it.length() == a.sizeBytes }
    private fun extracted(v: TtsVoiceSpec) = File(voiceDir(v), ".ok").readTextOrNull() == v.sha256

    private fun scan(): Set<String> = catalog.voices.filter { v -> extracted(v) && catalog.assetsOf(v).all(::assetReady) }.map { it.id }.toSet()

    fun refresh() { _installed.value = scan() }

    /** 可用（已安装）且支持 [lang] 的音色：优先用户选定的，否则按推荐顺序。 */
    fun voiceFor(lang: String): TtsVoiceSpec? {
        val inst = _installed.value
        settings.current.ttsVoices[lang]?.let { id -> catalog.voice(id)?.takeIf { it.id in inst && lang in it.langs }?.let { return it } }
        return catalog.voicesFor(lang).filter { it.id in inst }.maxByOrNull { it.qualityFor(lang) * 10 - it.relCost }
    }

    fun hasVoice(lang: String) = voiceFor(lang) != null

    // ---------------------------------------------------------------- 下载

    private fun withMirrors(url: String): List<String> =
        listOf(url) + settings.current.extraMirrors.filter { "{url}" in it }.map { it.replace("{url}", url) }

    suspend fun download(v: TtsVoiceSpec) {
        for (a in catalog.assetsOf(v)) {
            if (assetReady(a)) continue
            DownloadWorker.enqueue(context, "tts-asset:${a.id}", KIND_ASSET, a.file, ranked(a.url), assetFile(a), a.sha256, a.sizeBytes)
        }
        if (!extracted(v)) {
            DownloadWorker.enqueue(context, "tts:${v.id}", KIND, v.name, ranked(v.url), archiveFile(v), v.sha256, v.sizeBytes)
        }
    }

    private suspend fun ranked(url: String): List<String> {
        val all = withMirrors(url)
        val ok = probe.rank(all)
        return ok + all.filter { it !in ok }
    }

    /** 在下载任务内同步执行：解压模型包（只取用得到的文件），成功后删掉压缩包。 */
    fun postProcess(file: File) {
        val v = catalog.voices.firstOrNull { archiveFile(it).path == file.path } ?: return
        if (loadedId == v.id) release()
        val dir = voiceDir(v)
        Archives.extractTarBz2(file, dir, v.neededEntries())
        File(dir, ".ok").writeText(v.sha256)
        file.delete()
    }

    /** 进度：音色 id → (已下载, 总量)。共享文件（如英语词典）的进度算到需要它的音色上。 */
    fun progress(): Flow<Map<String, Pair<Long, Long>>> =
        WorkManager.getInstance(context).getWorkInfosByTagFlow(DownloadWorker.TAG).map { infos ->
            val out = HashMap<String, Pair<Long, Long>>()
            for (w in infos) {
                if (w.state != WorkInfo.State.RUNNING && w.state != WorkInfo.State.ENQUEUED) continue
                val p = w.progress.getLong(DownloadWorker.KEY_DONE, 0) to w.progress.getLong(DownloadWorker.KEY_TOTAL, -1)
                for (v in catalog.voices) {
                    val mine = w.tags.contains("tts:${v.id}") || catalog.assetsOf(v).any { w.tags.contains("tts-asset:${it.id}") }
                    if (mine && out[v.id] == null) out[v.id] = p
                }
            }
            out
        }

    fun cancel(v: TtsVoiceSpec) {
        val wm = WorkManager.getInstance(context)
        wm.cancelUniqueWork("tts:${v.id}")
        archiveFile(v).delete()
    }

    fun delete(v: TtsVoiceSpec) {
        if (loadedId == v.id) release()
        voiceDir(v).deleteRecursively()
        archiveFile(v).delete()
        refresh()
        // 共享文件没有别的已安装音色用时一并删除
        val stillNeeded = catalog.voices.filter { it.id in _installed.value }.flatMap { catalog.assetsOf(it) }.map { it.id }.toSet()
        catalog.assets.filter { it.id !in stillNeeded }.forEach { assetFile(it).delete() }
        refresh()
    }

    fun diskUsage(): Long = root.walkBottomUp().filter { it.isFile }.sumOf { it.length() }

    // ---------------------------------------------------------------- 合成

    /** sherpa-onnx 的对象不是线程安全的：加载和合成都放在同一条线程上。 */
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "aidict-tts").apply { priority = Thread.NORM_PRIORITY } }
        .asCoroutineDispatcher()
    @Volatile private var loadedId: String? = null
    private var loaded: OfflineTts? = null
    private val cache = object : LinkedHashMap<String, Pcm>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pcm>?) = size > 40
    }

    /** 合成 [text]；没有可用音色返回 null，模型出错抛异常。 */
    suspend fun synthesize(lang: String, text: String, speed: Float, voice: TtsVoiceSpec? = null, sid: Int? = null): Pcm? {
        val v = voice ?: voiceFor(lang) ?: return null
        val speaker = sid ?: speakerFor(v, lang)
        val key = "${v.id}|$speaker|$speed|$lang|$text"
        synchronized(cache) { cache[key] }?.let { return it }
        return withContext(worker) {
            val tts = load(v)
            val t0 = System.currentTimeMillis()
            val audio = if (v.type == "supertonic") {
                tts.generateWithConfig(text, GenerationConfig(sid = speaker, speed = speed, numSteps = 5, extra = mapOf("lang" to lang)))
            } else {
                tts.generate(text, speaker, speed)
            }
            val ms = System.currentTimeMillis() - t0
            val secs = audio.samples.size.toDouble() / audio.sampleRate.coerceAtLeast(1)
            Log.i(LOG, "synth ${v.id}/$lang sid=$speaker: %.2fs audio in $ms ms (rtf %.2f)".format(secs, if (secs > 0) ms / 1000.0 / secs else 0.0))
            recordSpeed(v, secs, ms)
            Pcm(audio.samples, audio.sampleRate).also { synchronized(cache) { cache[key] = it } }
        }
    }

    /** 太短的句子固定开销占比大，不计入。 */
    private fun recordSpeed(v: TtsVoiceSpec, audioSecs: Double, ms: Long) {
        if (audioSecs < 1.0 || ms <= 0) return
        val estimate = recommender.rawRtf(profile, v).takeIf { it > 0 } ?: return
        val ratio = ms / 1000.0 / audioSecs / estimate
        val old = speedPrefs.getFloat(v.id, Float.NaN)
        val next = if (old.isNaN()) ratio else old * 0.5 + ratio * 0.5
        speedPrefs.edit().putFloat(v.id, next.toFloat()).apply()
        _speedFactor.value = storedSpeedFactor()
    }

    private fun storedSpeedFactor(): Double {
        val ratios = speedPrefs.all.values.filterIsInstance<Float>().map { it.toDouble() }.filter { it.isFinite() && it > 0 }.sorted()
        if (ratios.isEmpty()) return 1.0
        val median = if (ratios.size % 2 == 1) ratios[ratios.size / 2] else (ratios[ratios.size / 2 - 1] + ratios[ratios.size / 2]) / 2
        return median.coerceIn(TtsRecommender.MIN_FACTOR, TtsRecommender.MAX_FACTOR)
    }

    fun speakerFor(v: TtsVoiceSpec, lang: String): Int =
        settings.current.ttsSpeakers["${v.id}:$lang"]?.takeIf { it in 0 until v.numSpeakers } ?: v.defaultSpeakerFor(lang)

    private fun load(v: TtsVoiceSpec): OfflineTts {
        if (loadedId == v.id) loaded?.let { return it }
        releaseNow()
        if (!sherpaAvailable) throw IOException("Offline TTS is not available on this CPU (${android.os.Build.SUPPORTED_ABIS.firstOrNull()})")
        val p = v.resolve(voiceDir(v), sharedDir, catalog)
        fun f(role: String) = p[role].orEmpty()
        val threads = if (Runtime.getRuntime().availableProcessors() >= 8) 4 else 2
        val model = when (v.type) {
            "supertonic" -> OfflineTtsModelConfig(
                supertonic = OfflineTtsSupertonicModelConfig(
                    durationPredictor = f("durationPredictor"), textEncoder = f("textEncoder"), vectorEstimator = f("vectorEstimator"),
                    vocoder = f("vocoder"), ttsJson = f("ttsJson"), unicodeIndexer = f("unicodeIndexer"), voiceStyle = f("voiceStyle"),
                ),
                numThreads = threads,
            )
            "kokoro" -> OfflineTtsModelConfig(
                kokoro = OfflineTtsKokoroModelConfig(model = f("model"), voices = f("voices"), tokens = f("tokens"), lexicon = f("lexicon")),
                numThreads = threads,
            )
            "kitten" -> OfflineTtsModelConfig(
                kitten = OfflineTtsKittenModelConfig(model = f("model"), voices = f("voices"), tokens = f("tokens"), lexicon = f("lexicon")),
                numThreads = threads,
            )
            "matcha" -> OfflineTtsModelConfig(
                matcha = OfflineTtsMatchaModelConfig(acousticModel = f("model"), vocoder = f("vocoder"), lexicon = f("lexicon"), tokens = f("tokens")),
                numThreads = threads,
            )
            else -> OfflineTtsModelConfig(
                vits = OfflineTtsVitsModelConfig(model = f("model"), lexicon = f("lexicon"), tokens = f("tokens")),
                numThreads = threads,
            )
        }
        val t0 = System.currentTimeMillis()
        val tts = OfflineTts(null, OfflineTtsConfig(model = model, ruleFsts = f("ruleFsts")))
        Log.i(LOG, "loaded ${v.id} in ${System.currentTimeMillis() - t0} ms, sr=${tts.sampleRate()}, speakers=${tts.numSpeakers()}")
        loaded = tts
        loadedId = v.id
        return tts
    }

    private fun releaseNow() {
        loaded?.runCatching { release() }
        loaded = null
        loadedId = null
    }

    /** 释放模型内存（onTrimMemory、删除或更新模型时）。 */
    fun release() { worker.executor.execute { releaseNow() } }

    private fun File.readTextOrNull() = runCatching { readText() }.getOrNull()

    companion object {
        const val KIND = "tts"
        const val KIND_ASSET = "tts-asset"
        private const val LOG = "aidict-tts"

        /** 32 位 ARM 没有打包 sherpa-onnx 的 so（见 app/build.gradle.kts）。 */
        val sherpaAvailable: Boolean by lazy {
            runCatching { System.loadLibrary("sherpa-onnx-jni"); true }.getOrElse { Log.w(LOG, "sherpa-onnx unavailable: $it"); false }
        }
    }
}
