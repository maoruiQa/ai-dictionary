package dev.aidict.speech

import dev.aidict.model.AppJson
import kotlinx.serialization.Serializable
import java.io.File

/** 离线语音（sherpa-onnx）模型目录。内置一份，见 resources/dev/aidict/speech/tts-voices.json。 */
@Serializable
data class TtsCatalog(
    val schemaVersion: Int = 1,
    val updated: String = "",
    val sherpaOnnx: String = "",
    val assets: List<TtsAsset> = emptyList(),
    val voices: List<TtsVoiceSpec>,
) {
    fun voice(id: String) = voices.firstOrNull { it.id == id }
    fun asset(id: String) = assets.firstOrNull { it.id == id }
    fun voicesFor(lang: String) = voices.filter { lang in it.langs }
    val languages: Set<String> get() = voices.flatMap { it.langs }.toSet()

    /** 这个音色需要的共享文件（如英语词典 lexicon-en-us.txt，多个音色共用一份）。 */
    fun assetsOf(v: TtsVoiceSpec): List<TtsAsset> = v.assets.values.mapNotNull { asset(it) }

    companion object {
        fun parse(json: String): TtsCatalog = AppJson.decodeFromString(serializer(), json)

        fun bundled(): TtsCatalog {
            val text = TtsCatalog::class.java.getResourceAsStream("/dev/aidict/speech/tts-voices.json")!!
                .bufferedReader().use { it.readText() }
            return parse(text)
        }
    }
}

/** 多个音色共用的单独文件。 */
@Serializable
data class TtsAsset(
    val id: String,
    val file: String,
    val sizeBytes: Long,
    val sha256: String,
    val url: String,
)

@Serializable
data class TtsSpeaker(val sid: Int, val name: String, val lang: String? = null)

@Serializable
data class TtsVoiceSpec(
    val id: String,
    val name: String,
    /** supertonic | kokoro | kitten | vits | matcha */
    val type: String,
    val langs: List<String>,
    /** GitHub Releases 上的 .tar.bz2。 */
    val url: String,
    val sizeBytes: Long,
    val sha256: String,
    /** 压缩包里的顶层目录。 */
    val topDir: String,
    /** 角色 → 文件名（相对 topDir；lexicon / ruleFsts 可以是逗号分隔的多个文件）。 */
    val files: Map<String, String>,
    /** 角色 → 共享文件 id（[TtsCatalog.assets]）。 */
    val assets: Map<String, String> = emptyMap(),
    val sampleRate: Int = 22050,
    val numSpeakers: Int = 1,
    val defaultSpeaker: Map<String, Int> = emptyMap(),
    /** 已知名字的说话人（其余只能按编号选）。 */
    val speakers: List<TtsSpeaker> = emptyList(),
    /** 1–5 的音质估分；[langQuality] 可按语言覆盖。 */
    val quality: Int = 3,
    val langQuality: Map<String, Int> = emptyMap(),
    /** 相对算力开销（Piper low = 1）。用来估算速度，只是粗略值。 */
    val relCost: Double = 1.0,
    val license: String = "",
    /** 训练数据只允许非商业使用。 */
    val nonCommercial: Boolean = false,
    val notes: String = "",
) {
    val sizeMb: Long get() = sizeBytes / (1024 * 1024)

    fun qualityFor(lang: String) = langQuality[lang] ?: quality

    fun defaultSpeakerFor(lang: String) = defaultSpeaker[lang] ?: 0

    fun speakersFor(lang: String) = speakers.filter { it.lang == null || it.lang == lang }

    /** 解压时只保留用得到的文件（压缩包里还有 espeak-ng-data/ 等，sherpa-onnx 2.x 已不再使用）。 */
    fun neededEntries(): Set<String> = files.values.flatMap { it.split(',') }.map { "$topDir/${it.trim()}" }.toSet()

    /** 把文件角色解析成绝对路径；[voiceDir] 是解压目录（含 topDir），[sharedDir] 放共享文件。 */
    fun resolve(voiceDir: File, sharedDir: File, catalog: TtsCatalog): Map<String, String> {
        val root = File(voiceDir, topDir)
        val out = LinkedHashMap<String, String>()
        files.forEach { (role, names) -> out[role] = names.split(',').joinToString(",") { File(root, it.trim()).path } }
        assets.forEach { (role, assetId) ->
            val a = catalog.asset(assetId) ?: return@forEach
            val p = File(sharedDir, a.file).path
            out[role] = out[role]?.let { "$it,$p" } ?: p
        }
        return out
    }
}
