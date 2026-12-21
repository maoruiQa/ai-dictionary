package dev.aidict.app.data

import dev.aidict.data.CardEntity
import dev.aidict.data.HistoryEntity
import dev.aidict.data.NoteEntity
import dev.aidict.data.ReviewLogEntity
import dev.aidict.data.WordEntity
import dev.aidict.data.WordbookEntity
import dev.aidict.model.AppJson
import dev.aidict.sync.SyncRecord
import dev.aidict.sync.SyncState
import dev.aidict.sync.SyncStore
import dev.aidict.data.writeTransaction
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.jsonObject

/** 把 Room 实体映射成同步记录（实体本身就是 @Serializable，整体放进 data）。 */
class SyncStoreImpl(private val user: UserData) : SyncStore {
    private val db = user.db
    private val device = user.deviceId

    private fun <T> rec(kind: String, id: String, hlc: String, deleted: Boolean, ser: KSerializer<T>, v: T) =
        SyncRecord(id, kind, hlc, device, deleted, AppJson.encodeToJsonElement(ser, v).jsonObject)

    override suspend fun localChanges(sinceHlc: String?): List<SyncRecord> {
        val since = sinceHlc ?: ""
        return buildList {
            db.wordbooks().changedSince(device, since).forEach { add(rec("wordbook", it.id, it.hlc, it.deleted, WordbookEntity.serializer(), it)) }
            db.words().changedSince(device, since).forEach { add(rec("word", it.id, it.hlc, it.deleted, WordEntity.serializer(), it)) }
            db.cards().changedSince(device, since).forEach { add(rec("card", it.wordId, it.hlc, it.deleted, CardEntity.serializer(), it)) }
            db.reviewLogs().changedSince(device, since).forEach { add(rec("reviewlog", it.id, it.hlc, it.deleted, ReviewLogEntity.serializer(), it)) }
            db.notes().changedSince(device, since).forEach { add(rec("note", it.id, it.hlc, it.deleted, NoteEntity.serializer(), it)) }
            db.history().changedSince(device, since).forEach { add(rec("history", it.id, it.hlc, it.deleted, HistoryEntity.serializer(), it)) }
        }
    }

    override suspend fun applyRemote(records: List<SyncRecord>) = db.writeTransaction {
        for (r in records) {
            val data = r.data ?: continue
            fun <T> dec(ser: KSerializer<T>) = AppJson.decodeFromJsonElement(ser, data)
            when (r.kind) {
                "wordbook" -> { val v = dec(WordbookEntity.serializer()); if (newer(r.hlc, db.wordbooks().byId(v.id)?.hlc)) db.wordbooks().upsert(v) }
                "word" -> { val v = dec(WordEntity.serializer()); if (newer(r.hlc, db.words().byId(v.id)?.hlc)) db.words().upsert(v) }
                "card" -> { val v = dec(CardEntity.serializer()); if (newer(r.hlc, db.cards().byWord(v.wordId)?.hlc)) db.cards().upsert(v) }
                "reviewlog" -> { val v = dec(ReviewLogEntity.serializer()); if (newer(r.hlc, db.reviewLogs().byId(v.id)?.hlc)) db.reviewLogs().upsert(v) }
                "note" -> { val v = dec(NoteEntity.serializer()); if (newer(r.hlc, db.notes().byId(v.id)?.hlc)) db.notes().upsert(v) }
                "history" -> { val v = dec(HistoryEntity.serializer()); if (newer(r.hlc, db.history().byId(v.id)?.hlc)) db.history().upsert(v) }
            }
        }
    }

    private fun newer(remote: String, local: String?) = local == null || remote > local

    override suspend fun loadState(): SyncState =
        user.kvGet(KEY)?.let { runCatching { AppJson.decodeFromString(SyncState.serializer(), it) }.getOrNull() } ?: SyncState()

    override suspend fun saveState(state: SyncState) = user.kvPut(KEY, AppJson.encodeToString(SyncState.serializer(), state))

    companion object { private const val KEY = "sync_state" }
}
