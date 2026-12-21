package dev.aidict.app.data

import dev.aidict.data.AppDatabase
import dev.aidict.data.CardEntity
import dev.aidict.data.HistoryEntity
import dev.aidict.data.KvEntity
import dev.aidict.data.NoteEntity
import dev.aidict.data.ReviewLogEntity
import dev.aidict.data.WordEntity
import dev.aidict.data.WordWithCard
import dev.aidict.data.WordbookEntity
import dev.aidict.srs.CardState
import dev.aidict.srs.FsrsScheduler
import dev.aidict.srs.Rating
import dev.aidict.srs.SrsCard
import dev.aidict.sync.Hlc
import dev.aidict.data.writeTransaction
import java.util.UUID

/** 生词本、历史、笔记、复习：所有写操作都打 HLC 时间戳，供同步使用。 */
class UserData(val db: AppDatabase, val deviceId: String) {
    val hlc = Hlc(deviceId)

    private fun uuid() = UUID.randomUUID().toString()

    // ---------------------------------------------------------------- 历史
    val history = db.history().recent()

    suspend fun recordLookup(text: String, lang: String, target: String) {
        val now = System.currentTimeMillis()
        val cur = db.history().find(lang, text)
        db.history().upsert(
            cur?.copy(lookedUpAt = now, count = cur.count + 1, targetLang = target, hlc = hlc.now(), deviceId = deviceId, deleted = false)
                ?: HistoryEntity(uuid(), text, lang, target, now, 1, hlc.now(), deviceId),
        )
    }

    suspend fun deleteHistory(e: HistoryEntity) = db.history().upsert(e.copy(deleted = true, hlc = hlc.now(), deviceId = deviceId))

    // ---------------------------------------------------------------- 生词本
    val wordbooks = db.wordbooks().all()

    suspend fun ensureDefaultWordbook(name: String): WordbookEntity {
        db.wordbooks().allNow().firstOrNull()?.let { return it }
        val wb = WordbookEntity(uuid(), name, createdAt = System.currentTimeMillis(), hlc = hlc.now(), deviceId = deviceId)
        db.wordbooks().upsert(wb)
        return wb
    }

    suspend fun createWordbook(name: String) =
        WordbookEntity(uuid(), name, createdAt = System.currentTimeMillis(), hlc = hlc.now(), deviceId = deviceId).also { db.wordbooks().upsert(it) }

    suspend fun renameWordbook(wb: WordbookEntity, name: String) = db.wordbooks().upsert(wb.copy(name = name, hlc = hlc.now(), deviceId = deviceId))

    suspend fun deleteWordbook(wb: WordbookEntity) = db.wordbooks().upsert(wb.copy(deleted = true, hlc = hlc.now(), deviceId = deviceId))

    fun wordsIn(book: String) = db.words().inBook(book)

    fun savedAs(lang: String, headword: String) = db.words().findAll(lang, headword)

    /** 加入生词本（已存在则恢复/更新释义），同时建一张新卡片。 */
    suspend fun addWord(book: String, headword: String, lang: String, glossLang: String, gloss: String, pos: String?, phonetic: String?): WordEntity =
        db.writeTransaction {
            val now = System.currentTimeMillis()
            val existing = db.words().find(book, lang, headword)
            val w = existing?.copy(gloss = gloss, glossLang = glossLang, pos = pos, phonetic = phonetic, deleted = false, hlc = hlc.now(), deviceId = deviceId)
                ?: WordEntity(uuid(), book, headword, lang, glossLang, gloss, pos, phonetic, addedAt = now, hlc = hlc.now(), deviceId = deviceId)
            db.words().upsert(w)
            if (db.cards().byWord(w.id) == null) {
                db.cards().upsert(CardEntity(w.id, CardState.LEARNING.name, 0, null, null, now, null, 0, 0, hlc = hlc.now(), deviceId = deviceId))
            }
            w
        }

    suspend fun updateWord(w: WordEntity) = db.words().upsert(w.copy(hlc = hlc.now(), deviceId = deviceId))

    suspend fun removeWord(w: WordEntity) = db.writeTransaction {
        db.words().upsert(w.copy(deleted = true, hlc = hlc.now(), deviceId = deviceId))
        db.cards().byWord(w.id)?.let { db.cards().upsert(it.copy(deleted = true, hlc = hlc.now(), deviceId = deviceId)) }
    }

    // ---------------------------------------------------------------- 复习
    fun dueCount() = db.cards().dueCount(System.currentTimeMillis())

    suspend fun dueCards(book: String?, limit: Int = 200) = db.cards().due(System.currentTimeMillis(), book, limit)

    suspend fun review(item: WordWithCard, rating: Rating, scheduler: FsrsScheduler, mode: String): CardEntity = db.writeTransaction {
        val now = System.currentTimeMillis()
        val c = item.card ?: CardEntity(item.word.id, CardState.LEARNING.name, 0, null, null, now, null, 0, 0, hlc = hlc.now(), deviceId = deviceId)
        val (next, log) = scheduler.review(c.toSrs(), rating, now)
        val updated = c.copy(
            state = next.state.name, step = next.step, stability = next.stability, difficulty = next.difficulty,
            due = next.due, lastReview = next.lastReview, reps = next.reps, lapses = next.lapses, hlc = hlc.now(), deviceId = deviceId,
        )
        db.cards().upsert(updated)
        db.reviewLogs().insert(
            ReviewLogEntity(uuid(), item.word.id, rating.value, now, log.elapsedDays, log.scheduledMillis, mode, hlc.now(), deviceId),
        )
        updated
    }

    suspend fun setSuspended(card: CardEntity, suspended: Boolean) = db.cards().upsert(card.copy(suspended = suspended, hlc = hlc.now(), deviceId = deviceId))

    fun reviewsPerDay(since: Long, tzOffset: Long) = db.reviewLogs().perDay(since, tzOffset)

    // ---------------------------------------------------------------- 笔记
    fun notesFor(lang: String, headword: String) = db.notes().forWord(lang, headword)

    suspend fun saveNote(id: String?, headword: String?, lang: String?, content: String) {
        val n = NoteEntity(id ?: uuid(), headword, lang, content, System.currentTimeMillis(), hlc.now(), deviceId)
        db.notes().upsert(if (content.isBlank()) n.copy(deleted = true) else n)
    }

    suspend fun kvGet(key: String) = db.kv().get(key)
    suspend fun kvPut(key: String, value: String) = db.kv().put(KvEntity(key, value))
}

fun CardEntity.toSrs() = SrsCard(
    state = CardState.valueOf(state), step = step, stability = stability, difficulty = difficulty,
    due = due, lastReview = lastReview, reps = reps, lapses = lapses,
)
