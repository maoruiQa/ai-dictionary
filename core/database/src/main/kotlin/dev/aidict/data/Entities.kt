package dev.aidict.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

/*
 * 所有可同步的实体都有：字符串 id（UUID）、hlc（混合逻辑时钟）、deviceId（最后修改的设备）、deleted（墓碑）。
 * 删除只打墓碑，界面查询过滤 deleted = 0；墓碑参与同步，保证多设备删除一致。
 */

@Serializable
@Entity(tableName = "history", indices = [Index("lookedUpAt"), Index(value = ["lang", "text"])])
data class HistoryEntity(
    @PrimaryKey val id: String,
    val text: String,
    val lang: String,
    val targetLang: String,
    val lookedUpAt: Long,
    val count: Int = 1,
    val hlc: String,
    val deviceId: String,
    val deleted: Boolean = false,
)

@Serializable
@Entity(tableName = "wordbook")
data class WordbookEntity(
    @PrimaryKey val id: String,
    val name: String,
    val description: String = "",
    val sortOrder: Int = 0,
    val createdAt: Long,
    val hlc: String,
    val deviceId: String,
    val deleted: Boolean = false,
)

@Serializable
@Entity(
    tableName = "word",
    indices = [Index(value = ["wordbookId", "lang", "headword"], unique = true), Index("addedAt")],
)
data class WordEntity(
    @PrimaryKey val id: String,
    val wordbookId: String,
    val headword: String,
    val lang: String,
    /** 收藏时的释义语言与简短释义快照（离线词库变动也不影响复习）。 */
    val glossLang: String,
    val gloss: String,
    val pos: String? = null,
    val phonetic: String? = null,
    val note: String = "",
    val tags: String = "",
    /** 0–5 星（欧路“星级”）。 */
    val stars: Int = 0,
    val addedAt: Long,
    val hlc: String,
    val deviceId: String,
    val deleted: Boolean = false,
)

/** 单词的 FSRS 记忆状态（与 WordEntity 一对一）。 */
@Serializable
@Entity(tableName = "card", indices = [Index("due")])
data class CardEntity(
    @PrimaryKey val wordId: String,
    val state: String,
    val step: Int?,
    val stability: Double?,
    val difficulty: Double?,
    val due: Long,
    val lastReview: Long?,
    val reps: Int,
    val lapses: Int,
    /** 暂停复习（已掌握/不想背）。 */
    val suspended: Boolean = false,
    val hlc: String,
    val deviceId: String,
    val deleted: Boolean = false,
)

/** 复习记录：只增不改，用于统计和打卡日历。 */
@Serializable
@Entity(tableName = "review_log", indices = [Index("reviewedAt"), Index("wordId")])
data class ReviewLogEntity(
    @PrimaryKey val id: String,
    val wordId: String,
    val rating: Int,
    val reviewedAt: Long,
    val elapsedDays: Double,
    val scheduledMillis: Long,
    val mode: String,
    val hlc: String,
    val deviceId: String,
    val deleted: Boolean = false,
)

/** 学习笔记（可挂在单词上，也可独立）。 */
@Serializable
@Entity(tableName = "note", indices = [Index(value = ["lang", "headword"])])
data class NoteEntity(
    @PrimaryKey val id: String,
    val headword: String?,
    val lang: String?,
    val content: String,
    val updatedAt: Long,
    val hlc: String,
    val deviceId: String,
    val deleted: Boolean = false,
)

/** 键值存储：设备 id、同步状态等不需要同步的本机数据。 */
@Entity(tableName = "kv")
data class KvEntity(@PrimaryKey val key: String, val value: String)
