package dev.aidict.llama

import dev.aidict.ai.FailureKind
import dev.aidict.ai.GenerateEvent
import dev.aidict.ai.GenerateRequest
import dev.aidict.ai.LlmEngine
import dev.aidict.ai.Role
import dev.aidict.ai.StopKind
import dev.aidict.ai.ThinkFilter
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.channels.trySendBlocking
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.newSingleThreadContext
import kotlinx.coroutines.launch
import java.io.File

fun interface TokenCallback {
    /** UTF-8 字节（总是完整的码点）；返回 false 停止生成。 */
    fun onToken(bytes: ByteArray): Boolean
}

object LlamaNative {
    @Volatile private var loaded: Throwable? = null
    @Volatile private var ok = false

    /** 加载 so 并初始化后端；ggml 的各 CPU 变体从应用的 nativeLibraryDir 动态加载。 */
    @Synchronized
    fun ensure(nativeLibDir: String): Boolean {
        if (ok) return true
        if (loaded != null) return false
        return try {
            System.loadLibrary("aidict_llama")
            init(nativeLibDir)
            ok = true
            true
        } catch (t: Throwable) {
            loaded = t
            false
        }
    }

    val loadError: Throwable? get() = loaded

    external fun init(libDir: String)
    external fun systemInfo(): String
    external fun load(path: String, nCtx: Int, nThreads: Int): Long
    external fun generate(
        handle: Long, roles: Array<String>, contents: Array<String>, grammar: String?,
        maxTokens: Int, temperature: Float, enableThinking: Boolean, callback: TokenCallback,
    ): Int
    external fun cancel(handle: Long)
    external fun free(handle: Long)

    const val ST_END = 0
    const val ST_MAX_TOKENS = 1
    const val ST_CANCELLED = 2
    const val ST_ERR_TOO_LONG = -2
}

/**
 * 本地 GGUF 模型（llama.cpp）。支持 GBNF 约束输出：AI 只能从词典给的候选里挑。
 * 模型懒加载；所有原生调用在同一个专用线程上串行执行。
 */
@OptIn(ExperimentalCoroutinesApi::class, kotlinx.coroutines.DelicateCoroutinesApi::class)
class LlamaEngine(
    private val modelPath: String,
    name: String,
    /** 模型带思考模式（如 Qwen3.x）：模板里关闭，并过滤残留的 <think> 块。 */
    private val thinkingToggle: Boolean,
    private val threads: Int = 4,
    private val contextLength: Int = 4096,
    private val nativeLibDir: String = defaultLibDir(),
) : LlmEngine, AutoCloseable {
    override val id = "local:" + File(modelPath).name
    override val displayName = name
    override val isLocal = true
    override val supportsGrammar = true

    private val thread = newSingleThreadContext("llama")
    @Volatile private var handle = 0L
    @Volatile private var closed = false

    override fun generate(request: GenerateRequest): Flow<GenerateEvent> = callbackFlow {
        val running = java.util.concurrent.atomic.AtomicBoolean(false)
        val job = launch(thread) {
            if (!LlamaNative.ensure(nativeLibDir)) {
                trySend(GenerateEvent.Failure(FailureKind.NO_MODEL, "native library unavailable: ${LlamaNative.loadError?.message}"))
                return@launch
            }
            if (handle == 0L) {
                if (!File(modelPath).exists()) {
                    trySend(GenerateEvent.Failure(FailureKind.NO_MODEL, "model file missing"))
                    return@launch
                }
                handle = LlamaNative.load(modelPath, contextLength, threads)
                if (handle == 0L) {
                    trySend(GenerateEvent.Failure(FailureKind.OUT_OF_MEMORY, "failed to load model"))
                    return@launch
                }
            }
            val msgs = request.messages
            val roles = msgs.map { when (it.role) { Role.SYSTEM -> "system"; Role.USER -> "user"; Role.ASSISTANT -> "assistant" } }.toTypedArray()
            val contents = msgs.map { it.content }.toTypedArray()
            val filter = ThinkFilter()
            var produced = 0
            running.set(true)
            val st = LlamaNative.generate(
                handle, roles, contents, request.grammar, request.maxTokens,
                (request.temperature ?: 0.3).toFloat(), false,
            ) { bytes ->
                produced++
                val text = filter.feed(String(bytes, Charsets.UTF_8))
                if (text.isEmpty()) true else trySendBlocking(GenerateEvent.Token(text)).isSuccess
            }
            running.set(false)
            filter.flush().takeIf { it.isNotEmpty() }?.let { trySend(GenerateEvent.Token(it)) }
            trySend(
                when (st) {
                    LlamaNative.ST_END -> GenerateEvent.Done(StopKind.END, produced)
                    LlamaNative.ST_MAX_TOKENS -> GenerateEvent.Done(StopKind.MAX_TOKENS, produced)
                    LlamaNative.ST_CANCELLED -> GenerateEvent.Done(StopKind.CANCELLED, produced)
                    LlamaNative.ST_ERR_TOO_LONG -> GenerateEvent.Failure(FailureKind.OTHER, "prompt too long for local context")
                    else -> GenerateEvent.Failure(FailureKind.OTHER, "llama.cpp error $st")
                },
            )
        }
        job.invokeOnCompletion { close() }
        awaitClose {
            // 收集方取消（离开页面等）：通知原生循环尽快停下
            if (running.get() && handle != 0L) LlamaNative.cancel(handle)
        }
    }.flowOn(kotlinx.coroutines.Dispatchers.Default)

    override fun close() {
        if (closed) return
        closed = true
        val h = handle
        handle = 0
        // 在推理线程上释放，保证没有正在进行的生成
        kotlinx.coroutines.GlobalScope.launch(thread) {
            if (h != 0L) LlamaNative.free(h)
            thread.close()
        }
    }

    companion object {
        /** 由 App 在启动时设置为 applicationInfo.nativeLibraryDir。 */
        @Volatile var libDir: String = ""
        private fun defaultLibDir() = libDir
    }
}
