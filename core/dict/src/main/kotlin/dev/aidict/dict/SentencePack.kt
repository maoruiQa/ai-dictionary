package dev.aidict.dict

import androidx.sqlite.driver.bundled.BundledSQLiteDriver

/** 一条例句及其译文。 */
data class ExampleSentence(
    val id: Long,
    val lang: String,
    val text: String,
    val translations: List<Pair<String, String>>,
    val source: String,
)

/** Tatoeba 例句包：某语言的句子 + 它们的译文。 */
class SentencePack(path: String, driver: BundledSQLiteDriver) : SqlitePack(path, driver) {
    private val trigram = rawMeta["extra"]?.contains("trigram") == true

    init {
        require(meta.kind == PackKind.SENTENCES) { "${meta.id} is not a sentence pack" }
    }

    /**
     * 找包含 [forms] 中任意词形的句子。[translationLangs] 为空表示返回全部译文。
     */
    fun search(forms: Collection<String>, translationLangs: Set<String>, limit: Int = 10): List<ExampleSentence> {
        val terms = forms.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (terms.isEmpty()) return emptyList()
        val ids: List<Long> = if (trigram && terms.any { it.codePointCount(0, it.length) < 3 }) {
            // trigram 索引不支持少于 3 个字的查询，退回 LIKE 扫描（中文例句包规模小，可接受）
            val where = terms.joinToString(" OR ") { "text LIKE ?" }
            query("SELECT id FROM sentence WHERE main = 1 AND ($where) ORDER BY length(text) LIMIT ?") { st ->
                terms.forEachIndexed { i, t -> st.bindText(i + 1, "%" + t.replace("%", "") + "%") }
                st.bindLong(terms.size + 1, (limit * 3).toLong())
                buildList { while (st.step()) add(st.getLong(0)) }
            }
        } else {
            val match = terms.joinToString(" OR ") { ftsPhrase(it) }
            query("SELECT rowid FROM sentence_fts WHERE sentence_fts MATCH ? ORDER BY bm25(sentence_fts) LIMIT ?") { st ->
                st.bindText(1, match); st.bindLong(2, (limit * 3).toLong())
                buildList { while (st.step()) add(st.getLong(0)) }
            }
        }
        val out = ArrayList<ExampleSentence>()
        for (id in ids) {
            val s = sentence(id) ?: continue
            val trans = translationsOf(id).filter { translationLangs.isEmpty() || it.first in translationLangs }
            if (translationLangs.isNotEmpty() && trans.isEmpty()) continue
            out += ExampleSentence(id, s.first, s.second, trans, meta.sourceName)
            if (out.size >= limit) break
        }
        // 短句优先，学习者更容易读
        return out.sortedBy { it.text.length }
    }

    private fun sentence(id: Long): Pair<String, String>? = query("SELECT lang, text FROM sentence WHERE id = ?") { st ->
        st.bindLong(1, id)
        if (st.step()) st.getText(0) to st.getText(1) else null
    }

    private fun translationsOf(id: Long): List<Pair<String, String>> = query(
        "SELECT s.lang, s.text FROM link l JOIN sentence s ON s.id = l.tid WHERE l.sid = ?",
    ) { st ->
        st.bindLong(1, id)
        buildList { while (st.step()) add(st.getText(0) to st.getText(1)) }
    }

    /** 随机一句（每日一句）。 */
    fun random(seed: Long, translationLangs: Set<String>): ExampleSentence? {
        val count = query("SELECT max(id) FROM sentence WHERE main = 1") { st -> if (st.step()) st.getLong(0) else 0L }
        if (count <= 0) return null
        val start = Math.floorMod(seed * 2654435761L, count)
        val id = query("SELECT id FROM sentence WHERE main = 1 AND id >= ? AND length(text) BETWEEN 15 AND 90 LIMIT 1") { st ->
            st.bindLong(1, start)
            if (st.step()) st.getLong(0) else null
        } ?: return null
        val s = sentence(id) ?: return null
        val trans = translationsOf(id).filter { translationLangs.isEmpty() || it.first in translationLangs }
        return ExampleSentence(id, s.first, s.second, trans, meta.sourceName)
    }
}
