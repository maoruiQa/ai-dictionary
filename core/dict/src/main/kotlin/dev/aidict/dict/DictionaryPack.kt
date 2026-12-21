package dev.aidict.dict

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import dev.aidict.model.AppJson
import dev.aidict.model.Entry
import dev.aidict.model.Translation
import java.io.ByteArrayOutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.Inflater

/** 词头表的一行。 */
data class HeadwordRow(
    val id: Long,
    val text: String,
    val pos: String?,
    val rank: Int?,
    val entryId: Long,
    val preview: String?,
)

/** 一个词典词库包（schema v1，见 tools/packbuilder/packbuilder/pack.py）。 */
class DictionaryPack(path: String, driver: BundledSQLiteDriver) : SqlitePack(path, driver) {

    private val zdict: ByteArray = query("SELECT value FROM meta WHERE key = 'zdict'") { st ->
        if (st.step()) st.getBlob(0) else ByteArray(0)
    }
    private val entryCache = object : LinkedHashMap<Long, Entry>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, Entry>?) = size > 256
    }
    private val senseCache = ConcurrentHashMap<Long, String>()

    init {
        require(meta.kind == PackKind.DICT) { "${meta.id} is not a dictionary pack" }
    }

    private fun rows(sql: String, vararg args: Any): List<HeadwordRow> = query(sql) { st ->
        args.forEachIndexed { i, a ->
            when (a) {
                is String -> st.bindText(i + 1, a)
                is Int -> st.bindLong(i + 1, a.toLong())
                is Long -> st.bindLong(i + 1, a)
                else -> error("unsupported arg $a")
            }
        }
        buildList {
            while (st.step()) add(
                HeadwordRow(
                    id = st.getLong(0), text = st.getText(1), pos = st.textOrNull(2), rank = st.intOrNull(3),
                    entryId = st.getLong(4), preview = st.textOrNull(5),
                ),
            )
        }
    }

    private val cols = "h.id, h.text, h.pos, h.rank, h.entry_id, h.preview"
    private val order = "ORDER BY h.rank IS NULL, h.rank, length(h.text), h.text"

    fun findExact(norm: String, limit: Int = 20): List<HeadwordRow> =
        rows("SELECT $cols FROM headword h WHERE h.norm = ? $order LIMIT ?", norm, limit)

    fun findFolded(fold: String, limit: Int = 20): List<HeadwordRow> =
        rows("SELECT $cols FROM headword h WHERE h.fold = ? $order LIMIT ?", fold, limit)

    /** 屈折形式 → 原形词条 id。 */
    fun entriesForForm(formNorm: String, limit: Int = 10): List<Long> = query(
        "SELECT entry_id FROM form WHERE form_norm = ? LIMIT ?",
    ) { st ->
        st.bindText(1, formNorm); st.bindLong(2, limit.toLong())
        buildList { while (st.step()) add(st.getLong(0)) }
    }

    /** 前缀联想（基于 norm 索引的范围查询）。 */
    fun prefix(normPrefix: String, limit: Int = 20): List<HeadwordRow> {
        if (normPrefix.isEmpty()) return emptyList()
        val upper = normPrefix + "\uFFFF"
        return rows(
            "SELECT $cols FROM headword h WHERE h.norm >= ? AND h.norm < ? $order LIMIT ?",
            normPrefix, upper, limit,
        )
    }

    fun prefixFolded(foldPrefix: String, limit: Int = 20): List<HeadwordRow> {
        if (foldPrefix.isEmpty()) return emptyList()
        return rows(
            "SELECT $cols FROM headword h WHERE h.fold >= ? AND h.fold < ? $order LIMIT ?",
            foldPrefix, foldPrefix + "\uFFFF", limit,
        )
    }

    /** 通配符：* 任意多个字符，? 单个字符。走 trigram 索引的 GLOB。 */
    fun wildcard(pattern: String, limit: Int = 50): List<HeadwordRow> {
        val glob = TextNormalizer.fold(pattern).replace("[", "[[]")
        return rows(
            "SELECT $cols FROM headword_fts f JOIN headword h ON h.id = f.rowid WHERE f.fold GLOB ? $order LIMIT ?",
            glob, limit,
        )
    }

    /** 拼写纠错候选：trigram 召回后按编辑距离排序。 */
    fun fuzzy(input: String, limit: Int = 10): List<Pair<HeadwordRow, Int>> {
        val f = TextNormalizer.fold(input)
        if (f.codePointCount(0, f.length) < 3) return emptyList()
        val grams = LinkedHashSet<String>()
        var i = 0
        val cps = f.codePoints().toArray()
        while (i + 3 <= cps.size) {
            grams += String(cps, i, 3)
            i++
        }
        val match = grams.joinToString(" OR ") { ftsPhrase(it) }
        val candidates = rows(
            "SELECT $cols FROM headword_fts f JOIN headword h ON h.id = f.rowid " +
                "WHERE headword_fts MATCH ? ORDER BY bm25(headword_fts) LIMIT 300",
            match,
        )
        val maxDist = maxOf(1, cps.size / 4)
        return candidates
            .map { it to editDistance(TextNormalizer.fold(it.text), f, maxDist) }
            .filter { it.second <= maxDist }
            .distinctBy { it.first.entryId }
            .sortedWith(compareBy({ it.second }, { it.first.rank ?: Int.MAX_VALUE }, { it.first.text.length }))
            .take(limit)
    }

    /** 释义全文检索（反查）：返回词条 id，按相关度排序。 */
    fun searchGlosses(text: String, limit: Int = 30): List<Long> {
        val q = text.trim()
        if (q.isEmpty()) return emptyList()
        return query(
            "SELECT rowid FROM gloss_fts WHERE gloss_fts MATCH ? ORDER BY bm25(gloss_fts) LIMIT ?",
        ) { st ->
            st.bindText(1, ftsPhrase(q)); st.bindLong(2, limit.toLong())
            buildList { while (st.step()) add(st.getLong(0)) }
        }
    }

    /** 翻译表反查：哪些词条在 [lang] 中被译为 [termNorm]。 */
    fun entriesByTranslation(lang: String, termNorm: String, limit: Int = 20): List<Long> = query(
        "SELECT DISTINCT entry_id FROM translation WHERE lang = ? AND term_norm = ? LIMIT ?",
    ) { st ->
        st.bindText(1, lang); st.bindText(2, termNorm); st.bindLong(3, limit.toLong())
        buildList { while (st.step()) add(st.getLong(0)) }
    }

    /** 词条的翻译表，可按语言过滤。 */
    fun translations(entryId: Long, langs: Set<String>? = null): List<Translation> {
        val raw = query("SELECT lang, term, sense_id, roman FROM translation WHERE entry_id = ?") { st ->
            st.bindLong(1, entryId)
            buildList {
                while (st.step()) {
                    val lang = st.getText(0)
                    if (langs == null || lang in langs) {
                        add(Triple(lang, st.getText(1), (if (st.isNull(2)) null else st.getLong(2)) to st.textOrNull(3)))
                    }
                }
            }
        }
        return raw.map { (lang, term, rest) ->
            Translation(lang = lang, term = term, sense = rest.first?.let(::senseText), roman = rest.second)
        }
    }

    private fun senseText(id: Long): String? = senseCache[id] ?: query("SELECT text FROM tsense WHERE id = ?") { st ->
        st.bindLong(1, id)
        if (st.step()) st.getText(0) else null
    }?.also { senseCache[id] = it }

    fun entry(id: Long): Entry? {
        synchronized(entryCache) { entryCache[id]?.let { return it } }
        val blob = query("SELECT data FROM entry WHERE id = ?") { st ->
            st.bindLong(1, id)
            if (st.step()) st.getBlob(0) else null
        } ?: return null
        val json = inflate(blob)
        val e = AppJson.decodeFromString(Entry.serializer(), json).copy(source = meta.source)
        synchronized(entryCache) { entryCache[id] = e }
        return e
    }

    private fun inflate(data: ByteArray): String {
        val inf = Inflater(true)
        try {
            if (zdict.isNotEmpty()) inf.setDictionary(zdict)
            inf.setInput(data)
            val out = ByteArrayOutputStream(data.size * 4)
            val buf = ByteArray(8192)
            while (!inf.finished()) {
                val n = inf.inflate(buf)
                if (n == 0) {
                    if (inf.needsInput() || inf.needsDictionary()) break
                }
                out.write(buf, 0, n)
            }
            return out.toByteArray().decodeToString() // ByteArrayOutputStream.toString(Charset) 是 API 33，Android 10–12 没有
        } finally {
            inf.end()
        }
    }
}
