package dev.aidict.dict

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import java.io.Closeable
import java.io.File

/** 已安装词库包的集合。词库文件放在一个目录里，文件名 = 包 id + ".sqlite"。 */
class PackRegistry(private val dir: File) : Closeable {
    private val driver = BundledSQLiteDriver()

    @Volatile private var dicts: List<DictionaryPack> = emptyList()
    @Volatile private var sentences: List<SentencePack> = emptyList()

    /** 打开失败的包（损坏、版本过新），供界面提示。 */
    @Volatile var failures: Map<String, String> = emptyMap()
        private set

    /** 用户禁用的包 id；排序靠 [order]（包 id 列表，靠前优先）。 */
    @Volatile var disabled: Set<String> = emptySet()
    @Volatile var order: List<String> = emptyList()

    init {
        reload()
    }

    @Synchronized
    fun reload() {
        close()
        val d = ArrayList<DictionaryPack>()
        val s = ArrayList<SentencePack>()
        val fails = HashMap<String, String>()
        dir.mkdirs()
        dir.listFiles { f -> f.isFile && f.name.endsWith(".sqlite") }?.sortedBy { it.name }?.forEach { f ->
            runCatching {
                val probe = DictionaryProbe.kind(f, driver)
                if (probe == PackKind.SENTENCES) s += SentencePack(f.path, driver) else d += DictionaryPack(f.path, driver)
            }.onFailure { fails[f.name] = it.message ?: it.toString() }
        }
        dicts = d
        sentences = s
        failures = fails
    }

    private fun rankOf(id: String): Int = order.indexOf(id).let { if (it < 0) Int.MAX_VALUE else it }

    val allDictionaries: List<DictionaryPack> get() = dicts
    val dictionaries: List<DictionaryPack> get() = dicts.filter { it.meta.id !in disabled }.sortedBy { rankOf(it.meta.id) }
    val sentencePacks: List<SentencePack> get() = sentences.filter { it.meta.id !in disabled }
    val allSentencePacks: List<SentencePack> get() = sentences

    fun dictionariesFor(srcLang: String): List<DictionaryPack> = dictionaries.filter { it.meta.srcLang == srcLang }
    fun dictionariesFor(srcLang: String, glossLang: String): List<DictionaryPack> =
        dictionaries.filter { it.meta.srcLang == srcLang && it.meta.glossLang == glossLang }
    fun sentencesFor(lang: String): List<SentencePack> = sentencePacks.filter { it.meta.srcLang == lang }

    /** 有词典的源语言集合。 */
    val sourceLanguages: Set<String> get() = dictionaries.map { it.meta.srcLang }.toSet()

    fun file(packId: String): File = File(dir, "$packId.sqlite")

    @Synchronized
    override fun close() {
        dicts.forEach { runCatching { it.close() } }
        sentences.forEach { runCatching { it.close() } }
        dicts = emptyList()
        sentences = emptyList()
    }
}

internal object DictionaryProbe {
    fun kind(file: File, driver: BundledSQLiteDriver): PackKind {
        val conn = driver.open(file.path, androidx.sqlite.driver.bundled.SQLITE_OPEN_READONLY)
        try {
            conn.prepare("SELECT value FROM meta WHERE key = 'kind'").use { st ->
                return if (st.step() && st.getText(0) == "sentences") PackKind.SENTENCES else PackKind.DICT
            }
        } finally {
            conn.close()
        }
    }
}
