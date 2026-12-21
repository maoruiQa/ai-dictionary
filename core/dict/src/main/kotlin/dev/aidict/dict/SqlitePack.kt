package dev.aidict.dict

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteStatement
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.driver.bundled.SQLITE_OPEN_READONLY
import java.io.Closeable
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/** 只读打开的 SQLite 词库文件。连接不是线程安全的，所有访问经过 [query] 串行化。 */
abstract class SqlitePack(val path: String, driver: BundledSQLiteDriver) : Closeable {
    private val lock = ReentrantLock()
    private val conn: SQLiteConnection = driver.open(path, SQLITE_OPEN_READONLY)

    protected val rawMeta: Map<String, String> = buildMap {
        query("SELECT key, value FROM meta WHERE key != 'zdict'") { st ->
            while (st.step()) put(st.getText(0), st.getText(1))
        }
    }

    val meta: PackMeta = PackMeta.fromMap(rawMeta).also {
        require(it.schemaVersion <= PackMeta.SUPPORTED_SCHEMA) {
            "Pack ${it.id} uses schema ${it.schemaVersion}; app supports ${PackMeta.SUPPORTED_SCHEMA}. Update the app."
        }
    }

    protected fun <T> query(sql: String, block: (SQLiteStatement) -> T): T = lock.withLock {
        conn.prepare(sql).use(block)
    }

    override fun close() = lock.withLock { conn.close() }

    companion object {
        /** FTS5 短语查询转义：用双引号包住，内部双引号加倍。 */
        fun ftsPhrase(s: String): String = "\"" + s.replace("\"", "\"\"") + "\""
    }
}

internal fun SQLiteStatement.textOrNull(i: Int): String? = if (isNull(i)) null else getText(i)
internal fun SQLiteStatement.intOrNull(i: Int): Int? = if (isNull(i)) null else getLong(i).toInt()
