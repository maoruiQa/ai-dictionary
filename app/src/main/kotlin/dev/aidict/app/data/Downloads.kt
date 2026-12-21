package dev.aidict.app.data

import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import dev.aidict.app.AiDictApp
import dev.aidict.app.R
import dev.aidict.online.Http
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.zip.GZIPInputStream
import kotlinx.coroutines.currentCoroutineContext

/**
 * 通用大文件下载：多镜像依次尝试、断点续传、sha256 校验、可选 gunzip。
 * 用于词库包和 GGUF 模型。WorkManager 负责重试与进程被杀后的恢复。
 */
class DownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val urls = inputData.getNullableStringArray(KEY_URLS)?.filterNotNull().orEmpty()
        val sha = inputData.getString(KEY_SHA256)
        val dest = File(inputData.getString(KEY_DEST)!!)
        val gunzip = inputData.getBoolean(KEY_GUNZIP, false)
        val finalSha = inputData.getString(KEY_FINAL_SHA256)
        val title = inputData.getString(KEY_TITLE) ?: dest.name
        val total = inputData.getLong(KEY_SIZE, -1)
        runCatching { setForeground(foregroundInfo(title, 0)) }

        val part = File(applicationContext.cacheDir, "dl/" + dest.name + (if (gunzip) ".gz" else "") + ".part")
        part.parentFile!!.mkdirs()
        var lastError = "no download source"
        for (url in urls) {
            try {
                fetchResuming(url, part, total, title)
                if (sha != null && sha256(part) != sha) {
                    part.delete()
                    lastError = "checksum mismatch from $url"
                    continue
                }
                val tmp = File(dest.path + ".tmp")
                dest.parentFile!!.mkdirs()
                if (gunzip) {
                    GZIPInputStream(part.inputStream().buffered(1 shl 16)).use { input ->
                        FileOutputStream(tmp).use { out -> input.copyTo(out, 1 shl 16) }
                    }
                    if (finalSha != null && sha256(tmp) != finalSha) {
                        tmp.delete(); part.delete()
                        lastError = "checksum mismatch after unpack"
                        continue
                    }
                    part.delete()
                } else {
                    if (!part.renameTo(tmp)) { part.copyTo(tmp, overwrite = true); part.delete() }
                }
                if (!tmp.renameTo(dest)) { tmp.copyTo(dest, overwrite = true); tmp.delete() }
                val container = (applicationContext as AiDictApp).container
                try {
                    container.postProcessDownload(inputData.getString(KEY_KIND), dest)
                } catch (e: Exception) {
                    // 校验过的文件解压失败多半是存储空间不足：换镜像重下没有意义
                    Log.w(LOG, "$title: post-processing failed", e)
                    dest.delete()
                    return@withContext Result.failure(workDataOf(KEY_ERROR to "${e.javaClass.simpleName}: ${e.message}"))
                }
                container.onDownloadFinished(inputData.getString(KEY_KIND), dest)
                return@withContext Result.success(workDataOf(KEY_DEST to dest.path))
            } catch (e: IOException) {
                lastError = "${e.javaClass.simpleName}: ${e.message} ($url)"
            }
            Log.w(LOG, "$title: $lastError")
        }
        Log.w(LOG, "$title: attempt ${runAttemptCount + 1} failed: $lastError")
        if (runAttemptCount < 3) Result.retry() else Result.failure(workDataOf(KEY_ERROR to lastError))
    }

    /**
     * 下载到 [part]。连接中途断开（移动网络常见；模拟器网络也会在服务器关连接时丢掉末尾几字节）时，
     * 只要有进展就立即带 Range 续传，不必等 WorkManager 的退避重试。服务器不支持 Range 时 [fetch] 会从头重下。
     */
    private suspend fun fetchResuming(url: String, part: File, total: Long, title: String) {
        var stalls = 0
        repeat(MAX_RESUMES) {
            val before = if (part.exists()) part.length() else 0L
            if (total > 0 && before > total) part.delete()
            if (total > 0 && before == total) return
            val error = try {
                fetch(url, part, total, title)
                if (total <= 0 || part.length() == total) return
                IOException("short read: ${part.length()} of $total bytes")
            } catch (e: IOException) {
                currentCoroutineContext().ensureActive()
                e
            }
            val after = if (part.exists()) part.length() else 0L
            Log.w(LOG, "$title: interrupted at $after/$total: $error")
            if (after > before) stalls = 0 else if (++stalls >= 3) throw error
            delay(1000L * (stalls + 1))
        }
        throw IOException("gave up after $MAX_RESUMES interrupted transfers")
    }

    private suspend fun fetch(url: String, part: File, total: Long, title: String) {
        val have = if (part.exists()) part.length() else 0L
        val req = Request.Builder().url(url)
            .header("Accept-Encoding", "identity") // 续传的字节偏移必须对应原始文件
            .apply { if (have > 0) header("Range", "bytes=$have-") }.build()
        Http.client.newBuilder().readTimeout(java.time.Duration.ofSeconds(60)).build().newCall(req).execute().use { resp ->
            if (resp.code == 416 && have > 0) {
                // 已有部分超出或等于文件长度且服务器拒绝区间：丢掉重来（等于 total 的情况已在调用方返回）
                part.delete()
                throw IOException("HTTP 416 at offset $have")
            }
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
            val append = resp.code == 206
            if (append) {
                val start = resp.header("Content-Range")?.let { CONTENT_RANGE.find(it)?.groupValues?.get(1)?.toLongOrNull() }
                if (start != have) {
                    part.delete()
                    throw IOException("unexpected Content-Range ${resp.header("Content-Range")} for offset $have")
                }
            }
            val size = if (total > 0) total else (resp.body.contentLength().takeIf { it > 0 }?.plus(if (append) have else 0) ?: -1)
            var done = if (append) have else 0L
            var lastReport = 0L
            var lastPct = -2
            FileOutputStream(part, append).use { out ->
                val src = resp.body.byteStream()
                val buf = ByteArray(1 shl 16)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val n = src.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    done += n
                    // 节流：最多每 0.5 秒上报一次；通知只在百分比变化时更新（系统会限流频繁更新的通知）
                    val now = System.nanoTime()
                    if (now - lastReport > 500_000_000L) {
                        lastReport = now
                        val pct = if (size > 0) (done * 100 / size).toInt() else -1
                        setProgress(workDataOf(KEY_DONE to done, KEY_TOTAL to size))
                        if (pct != lastPct) {
                            lastPct = pct
                            runCatching { setForeground(foregroundInfo(title, pct)) }
                        }
                    }
                }
            }
        }
    }

    private fun foregroundInfo(title: String, pct: Int): ForegroundInfo {
        val ctx = applicationContext
        NotificationManagerCompat.from(ctx).createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL, NotificationManagerCompat.IMPORTANCE_LOW)
                .setName(ctx.getString(R.string.notif_channel_downloads)).build(),
        )
        val n = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(100, pct.coerceAtLeast(0), pct < 0)
            .build()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(id.hashCode(), n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else ForegroundInfo(id.hashCode(), n)
    }

    companion object {
        const val KEY_URLS = "urls"
        const val KEY_SHA256 = "sha256"
        const val KEY_FINAL_SHA256 = "final_sha256"
        const val KEY_DEST = "dest"
        const val KEY_GUNZIP = "gunzip"
        const val KEY_TITLE = "title"
        const val KEY_SIZE = "size"
        const val KEY_KIND = "kind"
        const val KEY_DONE = "done"
        const val KEY_TOTAL = "total"
        const val KEY_ERROR = "error"
        private const val CHANNEL = "downloads"
        private const val LOG = "aidict-dl"
        private const val MAX_RESUMES = 8
        private val CONTENT_RANGE = Regex("""bytes (\d+)-""")

        fun enqueue(
            context: Context, name: String, kind: String, title: String, urls: List<String>, dest: File,
            sha256: String?, size: Long, gunzip: Boolean = false, finalSha256: String? = null,
        ) {
            val data = Data.Builder()
                .putStringArray(KEY_URLS, urls.toTypedArray())
                .putString(KEY_DEST, dest.path)
                .putString(KEY_TITLE, title)
                .putString(KEY_KIND, kind)
                .putLong(KEY_SIZE, size)
                .putBoolean(KEY_GUNZIP, gunzip)
                .apply { sha256?.let { putString(KEY_SHA256, it) }; finalSha256?.let { putString(KEY_FINAL_SHA256, it) } }
                .build()
            val req = OneTimeWorkRequestBuilder<DownloadWorker>()
                .setInputData(data)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .addTag(TAG).addTag("$TAG:$kind").addTag(name)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(name, ExistingWorkPolicy.KEEP, req)
        }

        const val TAG = "download"

        fun sha256(f: File): String {
            val md = MessageDigest.getInstance("SHA-256")
            f.inputStream().use { s ->
                val buf = ByteArray(1 shl 16)
                while (true) { val n = s.read(buf); if (n < 0) break; md.update(buf, 0, n) }
            }
            return md.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
