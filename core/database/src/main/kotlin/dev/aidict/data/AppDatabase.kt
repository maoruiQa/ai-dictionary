package dev.aidict.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import kotlinx.coroutines.Dispatchers

@Database(
    entities = [
        HistoryEntity::class, WordbookEntity::class, WordEntity::class, CardEntity::class,
        ReviewLogEntity::class, NoteEntity::class, KvEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun history(): HistoryDao
    abstract fun wordbooks(): WordbookDao
    abstract fun words(): WordDao
    abstract fun cards(): CardDao
    abstract fun reviewLogs(): ReviewLogDao
    abstract fun notes(): NoteDao
    abstract fun kv(): KvDao

    companion object {
        fun create(context: Context, name: String? = "user.db"): AppDatabase {
            val builder = if (name == null) Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            else Room.databaseBuilder(context, AppDatabase::class.java, name)
            return builder.setDriver(BundledSQLiteDriver()).setQueryCoroutineContext(Dispatchers.IO).build()
        }
    }
}
