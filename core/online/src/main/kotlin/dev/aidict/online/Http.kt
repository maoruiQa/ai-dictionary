package dev.aidict.online

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import dev.aidict.model.LocalAddress
import okhttp3.Callback
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** 在线请求的统一配置。User-Agent 只写项目信息，不带任何个人信息（维基要求有 UA）。 */
object Http {
    const val USER_AGENT = "AIDictionary/0.1 (open-source Android dictionary; +https://github.com/topics/ai-dictionary)"

    val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .addInterceptor(CleartextGuard)
        .addInterceptor { chain ->
            chain.proceed(chain.request().newBuilder().header("User-Agent", USER_AGENT).build())
        }
        .build()
}

/** 明文 http 只允许发往本机/局域网（自建镜像、Ollama）；公网地址必须 https。 */
object CleartextGuard : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val url = chain.request().url
        if (!url.isHttps && !LocalAddress.isLocalOrLoopback(url.host)) {
            throw IOException("Plain http is only allowed on the local network; use https for ${url.host}")
        }
        return chain.proceed(chain.request())
    }
}

class HttpException(val code: Int, message: String) : IOException("HTTP $code: $message")

/** 可取消的挂起式请求。 */
suspend fun OkHttpClient.await(request: Request): Response = suspendCancellableCoroutine { cont ->
    val call = newCall(request)
    cont.invokeOnCancellation { call.cancel() }
    call.enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) {
            if (!cont.isCancelled) cont.resumeWithException(e)
        }
        override fun onResponse(call: Call, response: Response) = cont.resume(response)
    })
}

suspend fun OkHttpClient.getText(request: Request): String = withContext(Dispatchers.IO) {
    await(request).use { r ->
        val body = r.body.string()
        if (!r.isSuccessful) throw HttpException(r.code, body.take(200))
        body
    }
}

/** 去掉 HTML 标签与实体（维基 REST 释义是 HTML）。 */
fun stripHtml(html: String): String = html
    .replace(Regex("<link[^>]*>"), "")
    .replace(Regex("<[^>]+>"), "")
    .replace("&nbsp;", " ").replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
    .replace("&quot;", "\"").replace("&#39;", "'")
    .replace(Regex("\\s+"), " ")
    .trim()
