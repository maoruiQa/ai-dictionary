package dev.aidict.sync

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import java.security.MessageDigest

/**
 * 同步的最小单位。每条用户数据（生词本、生词、笔记、卡片、复习记录、历史）都是一条记录，
 * 用 [hlc]（混合逻辑时钟）比较先后，后写者胜（LWW）；删除用墓碑 [deleted] 表示。
 */
@Serializable
data class SyncRecord(
    val id: String,
    val kind: String,
    val hlc: String,
    val deviceId: String,
    val deleted: Boolean = false,
    val data: JsonObject? = null,
)

/**
 * 混合逻辑时钟：物理毫秒 + 计数器 + 设备 id。字符串可直接按字典序比较。
 * 格式：13 位毫秒-5 位计数器-设备 id。
 */
class Hlc(private val deviceId: String, private val clock: () -> Long = System::currentTimeMillis) {
    private var lastMillis = 0L
    private var counter = 0

    @Synchronized
    fun now(): String {
        val t = clock()
        if (t > lastMillis) {
            lastMillis = t
            counter = 0
        } else {
            counter++
        }
        return format(lastMillis, counter, deviceId)
    }

    /** 收到远端时间戳后推进本地时钟，保证之后的本地修改一定比它新。 */
    @Synchronized
    fun receive(remote: String) {
        val (rm, rc) = parse(remote) ?: return
        val t = clock()
        when {
            t > lastMillis && t > rm -> { lastMillis = t; counter = 0 }
            rm > lastMillis -> { lastMillis = rm; counter = rc + 1 }
            rm == lastMillis -> counter = maxOf(counter, rc) + 1
            else -> counter++
        }
    }

    companion object {
        fun format(millis: Long, counter: Int, device: String) = "%013d-%05d-%s".format(millis, counter, device)
        fun parse(s: String): Pair<Long, Int>? {
            val parts = s.split('-', limit = 3)
            if (parts.size < 3) return null
            return (parts[0].toLongOrNull() ?: return null) to (parts[1].toIntOrNull() ?: return null)
        }
    }
}

object SyncMerge {
    /** 每个 id 取 hlc 最大的一条。满足交换律、结合律、幂等，任意顺序合并结果一致。 */
    fun merge(vararg sets: Collection<SyncRecord>): List<SyncRecord> {
        val best = HashMap<String, SyncRecord>()
        for (set in sets) for (r in set) {
            val key = r.kind + "/" + r.id
            val cur = best[key]
            if (cur == null || r.hlc > cur.hlc) best[key] = r
        }
        return best.values.sortedWith(compareBy({ it.kind }, { it.id }))
    }

    /** 记录所在的分片文件路径：按 id 哈希分到 64 个文件，避免单文件过大、减少冲突面。 */
    fun shardPath(root: String, kind: String, id: String): String {
        val h = MessageDigest.getInstance("SHA-1").digest(id.toByteArray())
        val shard = (h[0].toInt() and 0xFF) % SHARDS
        return "$root/$kind/%02d.jsonl".format(shard)
    }

    const val SHARDS = 64
}
