package dev.aidict.sync

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.RecordedRequest
import java.security.MessageDigest
import java.util.Base64

/** 内存里的迷你 GitHub Git Data API，用来端到端测试同步（含并发推送冲突）。 */
class FakeGitHub(private val owner: String = "me", private val repo: String = "sync") : Dispatcher() {
    val blobs = HashMap<String, String>()
    val trees = HashMap<String, Map<String, String>>()
    val commits = HashMap<String, Pair<String, String?>>() // sha -> (tree, parent)
    var head: String? = null
    var commitCount = 0
    /** 测试用：下一次更新 ref 前，模拟另一台设备抢先推送。 */
    var beforeRefUpdate: (() -> Unit)? = null

    private fun sha1(s: String) = MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    fun putBlob(content: String): String = GitHubSync.gitBlobSha(content).also { blobs[it] = content }

    fun makeTree(files: Map<String, String>): String = sha1("tree" + files.toSortedMap().toString()).also { trees[it] = files }

    fun makeCommit(tree: String, parent: String?): String = sha1("commit$tree$parent${commitCount++}").also { commits[it] = tree to parent }

    fun files(): Map<String, String> = head?.let { h -> trees.getValue(commits.getValue(h).first).mapValues { blobs.getValue(it.value) } } ?: emptyMap()

    @Synchronized
    override fun dispatch(request: RecordedRequest): MockResponse {
        val path = request.url.encodedPath.removePrefix("/repos/$owner/$repo")
        val body = request.body?.utf8().orEmpty()
        fun json(code: Int, o: Any) = MockResponse.Builder().code(code).addHeader("Content-Type", "application/json").body(o.toString()).build()
        return when {
            request.method == "GET" && path == "/git/ref/heads/main" ->
                head?.let { json(200, buildJsonObject { put("object", buildJsonObject { put("sha", it) }) }) }
                    ?: json(409, buildJsonObject { put("message", "Git Repository is empty.") })
            request.method == "PUT" && path.startsWith("/contents/") -> {
                val o = Json.parseToJsonElement(body).jsonObject
                val content = String(Base64.getDecoder().decode(o["content"]!!.jsonPrimitive.content))
                val tree = makeTree(mapOf(path.removePrefix("/contents/") to putBlob(content)))
                head = makeCommit(tree, null)
                json(201, buildJsonObject { put("commit", buildJsonObject { put("sha", head) }) })
            }
            request.method == "GET" && path.startsWith("/git/commits/") -> {
                val c = commits[path.removePrefix("/git/commits/")] ?: return json(404, "{}")
                json(200, buildJsonObject { put("tree", buildJsonObject { put("sha", c.first) }) })
            }
            request.method == "GET" && path.startsWith("/git/trees/") -> {
                val t = trees.getValue(path.removePrefix("/git/trees/"))
                json(200, buildJsonObject {
                    put("tree", buildJsonArray { t.forEach { (p, s) -> add(buildJsonObject { put("path", p); put("type", "blob"); put("sha", s) }) } })
                })
            }
            request.method == "GET" && path.startsWith("/git/blobs/") -> {
                val c = blobs.getValue(path.removePrefix("/git/blobs/"))
                json(200, buildJsonObject { put("content", Base64.getMimeEncoder().encodeToString(c.toByteArray())) })
            }
            request.method == "POST" && path == "/git/trees" -> {
                val o = Json.parseToJsonElement(body).jsonObject
                val base = trees.getValue(o["base_tree"]!!.jsonPrimitive.content).toMutableMap()
                o["tree"]!!.jsonArray.forEach { e ->
                    val eo = e.jsonObject
                    base[eo["path"]!!.jsonPrimitive.content] = putBlob(eo["content"]!!.jsonPrimitive.content)
                }
                json(201, buildJsonObject { put("sha", makeTree(base)) })
            }
            request.method == "POST" && path == "/git/commits" -> {
                val o = Json.parseToJsonElement(body).jsonObject
                val parent = o["parents"]!!.jsonArray.first().jsonPrimitive.content
                json(201, buildJsonObject { put("sha", makeCommit(o["tree"]!!.jsonPrimitive.content, parent)) })
            }
            request.method == "PATCH" && path == "/git/refs/heads/main" -> {
                beforeRefUpdate?.let { beforeRefUpdate = null; it() }
                val sha = Json.parseToJsonElement(body).jsonObject["sha"]!!.jsonPrimitive.content
                if (commits.getValue(sha).second != head) json(422, buildJsonObject { put("message", "Update is not a fast forward") })
                else { head = sha; json(200, buildJsonObject { put("object", buildJsonObject { put("sha", sha) }) }) }
            }
            else -> json(404, buildJsonObject { put("message", "not found: ${request.method} $path") })
        }
    }

    @Suppress("unused") private val keep = JsonPrimitive("")
}
