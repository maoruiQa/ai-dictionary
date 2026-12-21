package dev.aidict.sync

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.Base64
import java.util.concurrent.TimeUnit

/** 用户的同步仓库配置。token 为细粒度 PAT（仅该仓库 Contents 读写）。 */
data class GitHubRepoConfig(
    val owner: String,
    val repo: String,
    val token: String,
    val branch: String = "main",
    val root: String = "aidict-sync/v1",
    val apiBase: String = "https://api.github.com",
)

/** 本地数据存取接口，由 App 的数据库层实现。 */
interface SyncStore {
    /** hlc 大于 [sinceHlc] 的本地记录（[sinceHlc] 为 null 表示全部）。 */
    suspend fun localChanges(sinceHlc: String?): List<SyncRecord>
    /** 写入远端记录：仅当比本地新时覆盖（实现方需按 hlc 比较）。 */
    suspend fun applyRemote(records: List<SyncRecord>)
    suspend fun loadState(): SyncState
    suspend fun saveState(state: SyncState)
}

@Serializable
data class SyncState(
    val lastCommit: String? = null,
    /** 上次同步时各分片文件的 blob sha，用于只下载变化的文件。 */
    val blobShas: Map<String, String> = emptyMap(),
    /** 已推送的最大本地 hlc。 */
    val pushedHlc: String? = null,
)

data class SyncReport(val pulled: Int, val pushed: Int, val commit: String?, val attempts: Int)

class SyncException(message: String, val code: Int? = null) : Exception(message)

/**
 * GitHub 私有仓库同步：Git Data API 一次提交多文件，冲突（非快进）时重新拉取合并后重试。
 */
class GitHubSync(
    private val config: GitHubRepoConfig,
    private val store: SyncStore,
    private val hlc: Hlc,
    private val http: OkHttpClient = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build(),
) {
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }
    private val api = "${config.apiBase}/repos/${config.owner}/${config.repo}"

    suspend fun sync(maxAttempts: Int = 4): SyncReport = withContext(Dispatchers.IO) {
        var attempt = 1
        var result: SyncReport? = null
        while (result == null) {
            try {
                result = syncOnce(attempt)
            } catch (e: SyncException) {
                // 422 = 非快进（别的设备刚推送）；重试会重新拉取并合并
                if (e.code != 422 || attempt >= maxAttempts) throw e
                attempt++
            }
        }
        result
    }

    private suspend fun syncOnce(attempt: Int): SyncReport {
        val state = store.loadState()
        val head = headCommit() ?: initRepo()
        val tree = if (head == state.lastCommit) null else treeOf(head)
        // ---- 拉取变化的分片
        val remoteShas = tree ?: state.blobShas
        val changedPaths = remoteShas.filter { (p, sha) -> p.startsWith(config.root + "/") && p.endsWith(".jsonl") && state.blobShas[p] != sha }.keys
        val remoteByPath = HashMap<String, List<SyncRecord>>()
        var pulled = 0
        for (p in changedPaths) {
            val recs = parseShard(blob(remoteShas.getValue(p)))
            remoteByPath[p] = recs
            pulled += recs.size
        }
        if (remoteByPath.isNotEmpty()) {
            val all = remoteByPath.values.flatten()
            all.maxByOrNull { it.hlc }?.let { hlc.receive(it.hlc) }
            store.applyRemote(all)
        }
        // ---- 推送本地变化
        val local = store.localChanges(state.pushedHlc)
        if (local.isEmpty()) {
            store.saveState(SyncState(head, remoteShas, state.pushedHlc))
            return SyncReport(pulled, 0, head, attempt)
        }
        val byPath = local.groupBy { SyncMerge.shardPath(config.root, it.kind, it.id) }
        val newFiles = HashMap<String, String>()
        for ((path, changes) in byPath) {
            val existing = remoteByPath[path] ?: remoteShas[path]?.let { parseShard(blob(it)) } ?: emptyList()
            val merged = SyncMerge.merge(existing, changes)
            newFiles[path] = merged.joinToString("\n") { json.encodeToString(SyncRecord.serializer(), it) } + "\n"
        }
        val baseTree = commitTree(head)
        val treeSha = createTree(baseTree, newFiles)
        val maxHlc = local.maxOf { it.hlc }
        val commit = createCommit("sync: ${local.size} change(s) from ${local.first().deviceId}", treeSha, head)
        updateRef(commit)
        val newShas = remoteShas.toMutableMap()
        newFiles.forEach { (p, content) -> newShas[p] = gitBlobSha(content) }
        store.saveState(SyncState(commit, newShas, maxHlc))
        return SyncReport(pulled, local.size, commit, attempt)
    }

    // ------------------------------------------------------------------ GitHub REST

    private fun req(path: String) = Request.Builder().url(if (path.startsWith("http")) path else "$api$path")
        .header("Authorization", "Bearer ${config.token}")
        .header("Accept", "application/vnd.github+json")
        .header("X-GitHub-Api-Version", "2022-11-28")

    private fun call(builder: Request.Builder): Pair<Int, String> = http.newCall(builder.build()).execute().use { r ->
        r.code to r.body.string()
    }

    private fun ok(res: Pair<Int, String>, what: String): JsonObject {
        val (code, body) = res
        if (code !in 200..299) throw SyncException("$what failed: HTTP $code ${body.take(200)}", code)
        return json.parseToJsonElement(body).jsonObject
    }

    private fun headCommit(): String? {
        val res = call(req("/git/ref/heads/${config.branch}"))
        if (res.first == 404 || res.first == 409) return null // 409: 空仓库
        return ok(res, "get ref")["object"]!!.jsonObject["sha"]!!.jsonPrimitive.content
    }

    /** 空仓库无法用 Git Data API，先用 Contents API 建一个说明文件。 */
    private fun initRepo(): String {
        val readme = "AI Dictionary sync data. Do not edit by hand.\n"
        val body = buildJsonObject {
            put("message", "init sync repository")
            put("content", Base64.getEncoder().encodeToString(readme.toByteArray()))
            put("branch", config.branch)
        }
        ok(call(req("/contents/${config.root}/README.md").put(body.toString().toRequestBody(JSON))), "init repo")
        return headCommit() ?: throw SyncException("repository initialisation failed")
    }

    private fun commitTree(commit: String): String =
        ok(call(req("/git/commits/$commit")), "get commit")["tree"]!!.jsonObject["sha"]!!.jsonPrimitive.content

    private fun treeOf(commit: String): Map<String, String> {
        val tree = commitTree(commit)
        val o = ok(call(req("/git/trees/$tree?recursive=1")), "get tree")
        return o["tree"]!!.jsonArray.map { it.jsonObject }
            .filter { it["type"]?.jsonPrimitive?.contentOrNull == "blob" }
            .associate { it["path"]!!.jsonPrimitive.content to it["sha"]!!.jsonPrimitive.content }
    }

    private fun blob(sha: String): String {
        val o = ok(call(req("/git/blobs/$sha")), "get blob")
        // GitHub 返回按行折断的 base64；MIME 解码器会忽略换行符
        return String(Base64.getMimeDecoder().decode(o["content"]!!.jsonPrimitive.content), Charsets.UTF_8)
    }

    private fun createTree(baseTree: String, files: Map<String, String>): String {
        val body = buildJsonObject {
            put("base_tree", baseTree)
            put("tree", buildJsonArray {
                for ((path, content) in files) add(buildJsonObject {
                    put("path", path); put("mode", "100644"); put("type", "blob"); put("content", content)
                })
            })
        }
        return ok(call(req("/git/trees").post(body.toString().toRequestBody(JSON))), "create tree")["sha"]!!.jsonPrimitive.content
    }

    private fun createCommit(message: String, tree: String, parent: String): String {
        val body = buildJsonObject {
            put("message", message); put("tree", tree)
            put("parents", buildJsonArray { add(kotlinx.serialization.json.JsonPrimitive(parent)) })
        }
        return ok(call(req("/git/commits").post(body.toString().toRequestBody(JSON))), "create commit")["sha"]!!.jsonPrimitive.content
    }

    private fun updateRef(commit: String) {
        val body = buildJsonObject { put("sha", commit); put("force", false) }
        ok(call(req("/git/refs/heads/${config.branch}").patch(body.toString().toRequestBody(JSON))), "update ref")
    }

    private fun parseShard(text: String): List<SyncRecord> = text.lineSequence().filter { it.isNotBlank() }
        .mapNotNull { runCatching { json.decodeFromString(SyncRecord.serializer(), it) }.getOrNull() }.toList()

    companion object {
        private val JSON = "application/json".toMediaType()

        /** git 的 blob 哈希：sha1("blob <len>\0" + content)。 */
        fun gitBlobSha(content: String): String {
            val bytes = content.toByteArray(Charsets.UTF_8)
            val md = java.security.MessageDigest.getInstance("SHA-1")
            md.update("blob ${bytes.size}\u0000".toByteArray())
            md.update(bytes)
            return md.digest().joinToString("") { "%02x".format(it) }
        }

    }
}
