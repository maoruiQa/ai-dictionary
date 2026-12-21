package dev.aidict.data

import androidx.room.RoomDatabase
import androidx.room.immediateTransaction
import androidx.room.useWriterConnection

/**
 * 写事务。数据库用的是 BundledSQLiteDriver（驱动模式），room-ktx 的 withTransaction 仍走 SupportSQLiteOpenHelper，
 * 在驱动模式下会抛 "no SupportSQLiteOpenHelper.Factory was configured"。块内的 DAO 挂起调用共用同一个写连接。
 */
suspend fun <R> RoomDatabase.writeTransaction(block: suspend () -> R): R =
    useWriterConnection { transactor -> transactor.immediateTransaction { block() } }
