package dev.aidict.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface HistoryDao {
    @Query("SELECT * FROM history WHERE deleted = 0 ORDER BY lookedUpAt DESC LIMIT :limit")
    fun recent(limit: Int = 200): Flow<List<HistoryEntity>>

    @Query("SELECT * FROM history WHERE lang = :lang AND text = :text LIMIT 1")
    suspend fun find(lang: String, text: String): HistoryEntity?

    @Upsert suspend fun upsert(e: HistoryEntity)

    @Query("SELECT * FROM history WHERE deviceId = :device AND hlc > :since")
    suspend fun changedSince(device: String, since: String): List<HistoryEntity>

    @Query("SELECT * FROM history WHERE id = :id") suspend fun byId(id: String): HistoryEntity?
}

@Dao
interface WordbookDao {
    @Query("SELECT * FROM wordbook WHERE deleted = 0 ORDER BY sortOrder, createdAt")
    fun all(): Flow<List<WordbookEntity>>

    @Query("SELECT * FROM wordbook WHERE deleted = 0 ORDER BY sortOrder, createdAt")
    suspend fun allNow(): List<WordbookEntity>

    @Upsert suspend fun upsert(e: WordbookEntity)

    @Query("SELECT * FROM wordbook WHERE id = :id") suspend fun byId(id: String): WordbookEntity?

    @Query("SELECT * FROM wordbook WHERE deviceId = :device AND hlc > :since")
    suspend fun changedSince(device: String, since: String): List<WordbookEntity>
}

data class WordWithCard(
    @androidx.room.Embedded val word: WordEntity,
    @androidx.room.Relation(parentColumn = "id", entityColumn = "wordId") val card: CardEntity?,
)

@Dao
interface WordDao {
    @androidx.room.Transaction
    @Query("SELECT * FROM word WHERE wordbookId = :book AND deleted = 0 ORDER BY addedAt DESC")
    fun inBook(book: String): Flow<List<WordWithCard>>

    @Query("SELECT * FROM word WHERE lang = :lang AND headword = :headword AND deleted = 0")
    fun findAll(lang: String, headword: String): Flow<List<WordEntity>>

    @Query("SELECT * FROM word WHERE wordbookId = :book AND lang = :lang AND headword = :headword LIMIT 1")
    suspend fun find(book: String, lang: String, headword: String): WordEntity?

    @Query("SELECT COUNT(*) FROM word WHERE wordbookId = :book AND deleted = 0")
    fun count(book: String): Flow<Int>

    @Upsert suspend fun upsert(e: WordEntity)

    @Query("SELECT * FROM word WHERE id = :id") suspend fun byId(id: String): WordEntity?

    @Query("SELECT * FROM word WHERE deviceId = :device AND hlc > :since")
    suspend fun changedSince(device: String, since: String): List<WordEntity>

    @Query("SELECT DISTINCT lower(headword) FROM word WHERE lang = :lang AND deleted = 0")
    suspend fun knownHeadwords(lang: String): List<String>
}

@Dao
interface CardDao {
    @androidx.room.Transaction
    @Query(
        """SELECT w.* FROM word w JOIN card c ON c.wordId = w.id
           WHERE w.deleted = 0 AND c.deleted = 0 AND c.suspended = 0 AND c.due <= :now
             AND (:book IS NULL OR w.wordbookId = :book)
           ORDER BY c.due LIMIT :limit""",
    )
    suspend fun due(now: Long, book: String?, limit: Int): List<WordWithCard>

    @Query(
        """SELECT COUNT(*) FROM word w JOIN card c ON c.wordId = w.id
           WHERE w.deleted = 0 AND c.deleted = 0 AND c.suspended = 0 AND c.due <= :now""",
    )
    fun dueCount(now: Long): Flow<Int>

    @Query("SELECT * FROM card WHERE wordId = :wordId") suspend fun byWord(wordId: String): CardEntity?

    @Upsert suspend fun upsert(e: CardEntity)

    @Query("SELECT * FROM card WHERE deviceId = :device AND hlc > :since")
    suspend fun changedSince(device: String, since: String): List<CardEntity>
}

data class DayCount(val day: Long, val n: Int)

@Dao
interface ReviewLogDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insert(e: ReviewLogEntity)

    @Upsert suspend fun upsert(e: ReviewLogEntity)

    @Query("SELECT * FROM review_log WHERE id = :id") suspend fun byId(id: String): ReviewLogEntity?

    /** 按本地时区偏移分组的每日复习数（打卡日历）。 */
    @Query(
        """SELECT (reviewedAt + :tzOffset) / 86400000 AS day, COUNT(*) AS n FROM review_log
           WHERE deleted = 0 AND reviewedAt >= :since GROUP BY day ORDER BY day""",
    )
    fun perDay(since: Long, tzOffset: Long): Flow<List<DayCount>>

    @Query("SELECT * FROM review_log WHERE deviceId = :device AND hlc > :since")
    suspend fun changedSince(device: String, since: String): List<ReviewLogEntity>
}

@Dao
interface NoteDao {
    @Query("SELECT * FROM note WHERE deleted = 0 ORDER BY updatedAt DESC") fun all(): Flow<List<NoteEntity>>

    @Query("SELECT * FROM note WHERE deleted = 0 AND lang = :lang AND headword = :headword")
    fun forWord(lang: String, headword: String): Flow<List<NoteEntity>>

    @Upsert suspend fun upsert(e: NoteEntity)

    @Query("SELECT * FROM note WHERE id = :id") suspend fun byId(id: String): NoteEntity?

    @Query("SELECT * FROM note WHERE deviceId = :device AND hlc > :since")
    suspend fun changedSince(device: String, since: String): List<NoteEntity>
}

@Dao
interface KvDao {
    @Query("SELECT value FROM kv WHERE `key` = :key") suspend fun get(key: String): String?
    @Upsert suspend fun put(e: KvEntity)
}
