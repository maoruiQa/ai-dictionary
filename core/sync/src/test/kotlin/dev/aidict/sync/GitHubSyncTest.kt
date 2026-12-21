package dev.aidict.sync

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import mockwebserver3.MockWebServer
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 内存版本地数据库，按 hlc 的 LWW 语义实现 [SyncStore]。 */
class MemoryStore(val device: String, val hlc: Hlc) : SyncStore {
    val records = HashMap<String, SyncRecord>()
    var state = SyncState()

    fun put(kind: String, id: String, value: String) {
        records["$kind/$id"] = SyncRecord(id, kind, hlc.now(), device, data = buildJsonObject { put("v", value) })
    }

    fun delete(kind: String, id: String) {
        records["$kind/$id"] = SyncRecord(id, kind, hlc.now(), device, deleted = true)
    }

    fun visible(): Map<String, String> = records.filterValues { !it.deleted }.mapValues { it.value.data!!["v"]!!.jsonPrimitive.content }

    override suspend fun localChanges(sinceHlc: String?) = records.values.filter { it.deviceId == device && (sinceHlc == null || it.hlc > sinceHlc) }
    override suspend fun applyRemote(records: List<SyncRecord>) {
        for (r in records) {
            val k = "${r.kind}/${r.id}"
            val cur = this.records[k]
            if (cur == null || r.hlc > cur.hlc) this.records[k] = r
        }
    }
    override suspend fun loadState() = state
    override suspend fun saveState(state: SyncState) { this.state = state }
}

class GitHubSyncTest {
    private lateinit var server: MockWebServer
    private lateinit var github: FakeGitHub
    private var now = 1_800_000_000_000L

    @BeforeTest
    fun setUp() {
        github = FakeGitHub()
        server = MockWebServer()
        server.dispatcher = github
        server.start()
    }

    @AfterTest
    fun tearDown() = server.close()

    private fun device(name: String): Pair<MemoryStore, GitHubSync> {
        val hlc = Hlc(name) { now }
        val store = MemoryStore(name, hlc)
        val cfg = GitHubRepoConfig("me", "sync", "token", apiBase = server.url("/").toString().trimEnd('/'))
        return store to GitHubSync(cfg, store, hlc)
    }

    @Test
    fun twoDevicesConvergeIncludingDeletes() = runBlocking {
        val (a, syncA) = device("A")
        val (b, syncB) = device("B")
        a.put("word", "w1", "Haus"); now += 10
        a.put("word", "w2", "gehen"); now += 10
        val r1 = syncA.sync()
        assertEquals(2, r1.pushed)
        assertTrue(github.files().keys.any { it.startsWith("aidict-sync/v1/word/") })

        syncB.sync()
        assertEquals(mapOf("word/w1" to "Haus", "word/w2" to "gehen"), b.visible())

        // 两边同时改：B 后改 w1，A 删除 w2
        now += 10; a.delete("word", "w2")
        now += 10; b.put("word", "w1", "Haus (n.)")
        syncA.sync(); syncB.sync(); syncA.sync()
        assertEquals(mapOf("word/w1" to "Haus (n.)"), a.visible())
        assertEquals(a.visible(), b.visible())
    }

    @Test
    fun nonFastForwardIsRetriedAfterMerging() = runBlocking {
        val (a, syncA) = device("A")
        val (b, syncB) = device("B")
        a.put("note", "n1", "from A"); syncA.sync()
        b.put("note", "n2", "from B")
        // B 更新 ref 前，第三台设备 C 抢先推送了一个提交（直接写进假仓库）
        github.beforeRefUpdate = {
            val rec = SyncRecord("n3", "note", Hlc.format(now + 1, 0, "C"), "C", data = buildJsonObject { put("v", "from C") })
            val path = SyncMerge.shardPath("aidict-sync/v1", "note", "n3")
            val files = github.trees.getValue(github.commits.getValue(github.head!!).first).toMutableMap()
            val existing = files[path]?.let { github.blobs.getValue(it) }.orEmpty()
            files[path] = github.putBlob(existing + kotlinx.serialization.json.Json.encodeToString(SyncRecord.serializer(), rec) + "\n")
            github.head = github.makeCommit(github.makeTree(files), github.head)
        }
        val report = syncB.sync()
        assertEquals(2, report.attempts, "first push rejected as non-fast-forward, second succeeds")
        syncA.sync()
        val expected = mapOf("note/n1" to "from A", "note/n2" to "from B", "note/n3" to "from C")
        assertEquals(expected, a.visible())
        assertEquals(expected, b.visible())
        assertTrue(github.files().values.joinToString().contains("from C"), "C's commit was not overwritten")
    }

    @Test
    fun localClockAdvancesPastRemote() {
        var t = 100L
        val hlc = Hlc("X") { t }
        hlc.receive(Hlc.format(5_000, 3, "Y"))
        val next = hlc.now()
        assertTrue(next > Hlc.format(5_000, 3, "Y"), next)
    }

    @Test
    fun mergeIsOrderIndependent() {
        val rnd = Random(42)
        repeat(200) {
            val recs = List(30) {
                SyncRecord("id${rnd.nextInt(8)}", "k", Hlc.format(rnd.nextLong(1000), rnd.nextInt(3), "d${rnd.nextInt(3)}"), "d",
                    deleted = rnd.nextBoolean(), data = buildJsonObject { put("x", JsonPrimitive(rnd.nextInt())) })
            }
            val a = recs.take(10); val b = recs.slice(10 until 20); val c = recs.drop(20)
            val m1 = SyncMerge.merge(SyncMerge.merge(a, b), c)
            val m2 = SyncMerge.merge(c, SyncMerge.merge(b, a))
            val m3 = SyncMerge.merge(m1, m1)
            assertEquals(m1, m2)
            assertEquals(m1, m3)
        }
    }
}
