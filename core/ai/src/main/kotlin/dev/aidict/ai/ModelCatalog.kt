package dev.aidict.ai

import dev.aidict.model.AppJson
import kotlinx.serialization.Serializable

/** 本地模型目录（catalog/models.json；App 内置一份，联网时拉取远程新版）。 */
@Serializable
data class ModelCatalog(
    val schemaVersion: Int = 1,
    val updated: String = "",
    val models: List<LocalModelSpec>,
) {
    companion object {
        fun parse(json: String): ModelCatalog = AppJson.decodeFromString(serializer(), json)

        /** 打包在 core:ai 资源里的目录。 */
        fun bundled(): ModelCatalog {
            val text = ModelCatalog::class.java.getResourceAsStream("/dev/aidict/ai/models.json")!!
                .bufferedReader().use { it.readText() }
            return parse(text)
        }
    }
}

@Serializable
data class LocalModelSpec(
    val id: String,
    val family: String,
    val name: String,
    /** 参数量（十亿）。 */
    val paramsB: Double,
    val quant: String,
    val file: String,
    val sizeBytes: Long,
    val sha256: String,
    val license: String,
    val contextLength: Int = 4096,
    /** 4k 上下文时 KV cache 的估算内存（MB）。 */
    val kvCacheMbPer4k: Int = 128,
    /** 0–5 的语言能力估分；未列出的语言用 [defaultLanguageScore]。 */
    val languageScores: Map<String, Double> = emptyMap(),
    val defaultLanguageScore: Double = 2.5,
    /** 是否默认带思考模式，需要在 chat template 里关闭（如 Qwen3.x）。 */
    val thinkingToggle: Boolean = false,
    val sources: List<ModelSource>,
    val notes: String = "",
) {
    val sizeMb: Long get() = sizeBytes / (1024 * 1024)

    /** 运行时估算内存：权重（mmap 后仍会常驻大部分）+ KV cache + 计算缓冲。 */
    fun runtimeMb(ctx: Int = 4096): Long = (sizeMb * 1.05 + kvCacheMbPer4k * (ctx / 4096.0) + 180).toLong()

    fun languageScore(lang: String): Double = languageScores[lang] ?: defaultLanguageScore
}

@Serializable
data class ModelSource(
    val name: String,
    val url: String,
    /** 中国大陆直连通常可用。 */
    val cnFriendly: Boolean = false,
)
