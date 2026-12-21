package dev.aidict.online

import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * 探测各在线服务/镜像是否可达（国内直连时维基、HuggingFace 等不可用）。
 * 结果缓存 10 分钟；不可达的来源在查词时静默跳过。
 */
class NetworkProbe(
    private val client: OkHttpClient = Http.client.newBuilder().connectTimeout(4, TimeUnit.SECONDS).readTimeout(4, TimeUnit.SECONDS).build(),
    private val ttlMillis: Long = 10 * 60_000,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private data class Result(val ok: Boolean, val latencyMs: Long, val at: Long)

    private val cache = ConcurrentHashMap<String, Result>()

    suspend fun isReachable(url: String): Boolean = probe(url).ok

    /** 按顺序返回可达的地址（最快的在前）。 */
    suspend fun rank(urls: List<String>): List<String> = coroutineScope {
        urls.map { u -> async { u to probe(u) } }.map { it.await() }
            .filter { it.second.ok }.sortedBy { it.second.latencyMs }.map { it.first }
    }

    private suspend fun probe(url: String): Result {
        val host = hostKey(url)
        cache[host]?.let { if (clock() - it.at < ttlMillis) return it }
        val start = clock()
        val ok = withTimeoutOrNull(5000) {
            runCatching {
                client.await(Request.Builder().url(url).head().build()).use { it.code in 200..499 }
            }.getOrDefault(false)
        } ?: false
        return Result(ok, clock() - start, clock()).also { cache[host] = it }
    }

    fun markFailed(url: String) {
        cache[hostKey(url)] = Result(false, Long.MAX_VALUE, clock())
    }

    private fun hostKey(url: String) = url.substringAfter("://").substringBefore('/')

    companion object {
        const val WIKTIONARY = "https://en.wiktionary.org/api/rest_v1/"
        const val TATOEBA = "https://api.tatoeba.org/openapi.json"
        const val HUGGINGFACE = "https://huggingface.co/"
        const val HF_MIRROR = "https://hf-mirror.com/"
        const val MODELSCOPE = "https://modelscope.cn/"
        const val GITHUB = "https://api.github.com/"
    }
}
