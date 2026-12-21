package dev.aidict.dict

import dev.aidict.model.ChainStep
import dev.aidict.model.DictionaryHit
import dev.aidict.model.Entry
import dev.aidict.model.Languages
import dev.aidict.model.LookupQuery
import dev.aidict.model.LookupResult
import dev.aidict.model.MatchKind
import dev.aidict.model.Script
import dev.aidict.model.Suggestion
import dev.aidict.model.TranslationCandidate

/**
 * 多语言查词引擎（事实层）。所有结果都来自词库，并带来源；不调用 AI。
 *
 * 目标语言候选的来源，按可信度从高到低：
 *  1. 源语言词库里用目标语言写的释义（直接双语词典）
 *  2. 源语言词条的翻译表
 *  3. 目标语言词库里，释义恰好是该词的词条（反查）
 *  4. 目标语言词条的翻译表里出现该词（翻译表反查）
 *  5. 经英语中转：源词 → 英语词 → 目标语言词（两步链路）
 */
class LookupEngine(val registry: PackRegistry) {

    // ------------------------------------------------------------------ 源语言识别

    /** 返回输入可能属于的语言（有词库命中的优先），按 [preferred] 排序。 */
    fun detectSourceLangs(text: String, preferred: List<String> = emptyList()): List<String> {
        val available = registry.sourceLanguages
        if (available.isEmpty()) return emptyList()
        val script = ScriptDetector.detect(text)
        val candidates = if (script == Script.OTHER) available.toList()
        else Languages.candidatesForScript(script).map { it.code }.filter { it in available }
        val withHits = candidates.filter { lang -> hasHeadword(text, lang) }
        val pool = withHits.ifEmpty { candidates }
        return pool.sortedBy { preferred.indexOf(it).let { i -> if (i < 0) Int.MAX_VALUE else i } }
    }

    private fun hasHeadword(text: String, lang: String): Boolean {
        val n = TextNormalizer.norm(text)
        val f = TextNormalizer.fold(text)
        return registry.dictionariesFor(lang).any { p ->
            p.findExact(n, 1).isNotEmpty() || p.findFolded(f, 1).isNotEmpty() || p.entriesForForm(n, 1).isNotEmpty()
        }
    }

    // ------------------------------------------------------------------ 查词

    fun lookup(query: LookupQuery, preferred: List<String> = emptyList()): LookupResult {
        val text = query.text.trim()
        if (text.isEmpty()) return LookupResult(query, emptyList(), emptyList(), emptyList())
        val sources = query.sourceLang?.let { listOf(it) } ?: detectSourceLangs(text, preferred)
        val hits = sources.flatMap { hitsFor(text, it, query.targetLang) }
        val candidates = sources.filter { it != query.targetLang }
            .flatMap { src -> candidatesFor(text, src, query.targetLang, hits.filter { it.entry.lang == src }) }
        return LookupResult(query, sources, hits, mergeCandidates(candidates))
    }

    /** 某语言里该词的全部词条：精确 → 去变音 → 词形还原；按“释义语言越贴近目标越靠前”排序。 */
    fun hitsFor(text: String, lang: String, targetLang: String? = null): List<DictionaryHit> {
        val n = TextNormalizer.norm(text)
        val f = TextNormalizer.fold(text)
        val packs = registry.dictionariesFor(lang).sortedBy { glossPriority(it.meta.glossLang, lang, targetLang) }
        val out = ArrayList<DictionaryHit>()
        val lemmaTargets = LinkedHashSet<String>()
        for (pack in packs) {
            val seen = HashSet<Long>()
            var rows = pack.findExact(n)
            var kind = MatchKind.EXACT
            if (rows.isEmpty()) {
                rows = pack.findFolded(f)
                kind = MatchKind.FOLDED
            }
            for (r in rows) {
                if (!seen.add(r.entryId)) continue
                val e = pack.entry(r.entryId) ?: continue
                out += DictionaryHit(e, pack.meta.id, kind, entryId = r.entryId)
                e.senses.flatMap { it.formOf }.forEach { lemmaTargets += it }
            }
            for (id in pack.entriesForForm(n)) {
                if (!seen.add(id)) continue
                val e = pack.entry(id) ?: continue
                val tags = e.forms.filter { TextNormalizer.norm(it.form) == n }.flatMap { it.tags }.distinct()
                out += DictionaryHit(e, pack.meta.id, MatchKind.LEMMA, inflectedFrom = text, inflectionTags = tags, entryId = id)
            }
        }
        // “ging” 这样的屈折形式词条会指向原形 “gehen”：把原形词条也查出来
        val have = out.map { TextNormalizer.norm(it.entry.headword) }.toSet()
        for (lemma in lemmaTargets) {
            if (TextNormalizer.norm(lemma) in have || TextNormalizer.norm(lemma) == n) continue
            for (pack in packs) {
                for (r in pack.findExact(TextNormalizer.norm(lemma), 5)) {
                    val e = pack.entry(r.entryId) ?: continue
                    out += DictionaryHit(e, pack.meta.id, MatchKind.LEMMA, inflectedFrom = text, entryId = r.entryId)
                }
            }
        }
        val kindOrder = listOf(MatchKind.EXACT, MatchKind.FOLDED, MatchKind.LEMMA)
        return out.sortedWith(
            compareBy<DictionaryHit>(
                { glossPriority(it.entry.glossLang, lang, targetLang) },
                { kindOrder.indexOf(it.match) },
                { if (it.entry.senses.all { s -> s.formOf.isNotEmpty() }) 1 else 0 },
            ),
        ).distinctBy { it.packId to it.entryId }  // 同一词条可能经词形索引和原形回查各命中一次，只留匹配最好的
    }

    private fun glossPriority(gloss: String, src: String, target: String?): Int = when (gloss) {
        target -> 0
        src -> 1
        "en" -> 2
        else -> 3
    }

    /** 屈折形式 → 原形（可能多个，如 "Gift" 名词/动词）。 */
    fun lemmas(word: String, lang: String): List<String> {
        val hits = hitsFor(word, lang)
        val lemmas = LinkedHashSet<String>()
        for (h in hits) {
            when (h.match) {
                MatchKind.LEMMA -> lemmas += h.entry.headword
                else -> if (h.entry.senses.isNotEmpty() && h.entry.senses.all { it.formOf.isNotEmpty() }) {
                    h.entry.senses.flatMap { it.formOf }.forEach { lemmas += it }
                } else {
                    lemmas += h.entry.headword
                }
            }
        }
        return lemmas.toList().ifEmpty { listOf(word) }
    }

    /** 某个原形的所有单词形式（供例句搜索、背单词识别屈折形式）。 */
    fun formsOf(lemma: String, lang: String, max: Int = 40): List<String> {
        val forms = LinkedHashSet<String>()
        forms += lemma
        for (h in hitsFor(lemma, lang)) {
            if (TextNormalizer.norm(h.entry.headword) != TextNormalizer.norm(lemma)) continue
            h.entry.forms.map { it.form }.filter { ' ' !in it && it.length < 40 }.forEach { forms += it }
        }
        return forms.take(max)
    }

    fun examples(word: String, lang: String, translationLangs: Set<String>, limit: Int = 8): List<ExampleSentence> {
        val packs = registry.sentencesFor(lang)
        if (packs.isEmpty()) return emptyList()
        val forms = lemmas(word, lang).flatMap { formsOf(it, lang) }.plus(word).distinct()
        return packs.flatMap { it.search(forms, translationLangs, limit) }.take(limit)
    }

    // ------------------------------------------------------------------ 目标语言候选

    private data class RawCandidate(val term: String, val lang: String, val chain: List<ChainStep>, val sense: String?)

    private fun candidatesFor(text: String, src: String, target: String, hits: List<DictionaryHit>): List<RawCandidate> {
        val lemmaWords = hits.filter { it.entry.senses.any { s -> s.formOf.isEmpty() } }
            .map { it.entry.headword }.distinct().ifEmpty { listOf(text) }
        val direct = lemmaWords.flatMap { word -> oneStep(word, src, target, hitsFor(word, src, target)) }
        if (src == "en" || target == "en") return direct
        // 经英语中转
        val pivots = lemmaWords.flatMap { word -> oneStep(word, src, "en", hitsFor(word, src, "en")) }
        val topPivots = pivots.groupBy { TextNormalizer.norm(it.term) }
            .entries.sortedByDescending { it.value.size }.take(6)
        val viaEnglish = topPivots.flatMap { (_, group) ->
            val first = group.first()
            oneStep(first.term, "en", target, hitsFor(first.term, "en", target)).map { second ->
                RawCandidate(second.term, target, first.chain + second.chain, second.sense ?: first.sense)
            }
        }
        return direct + viaEnglish
    }

    /** 一步候选（不含中转）。[hits] 是 word 在 src 语言中的词条。 */
    private fun oneStep(word: String, src: String, target: String, hits: List<DictionaryHit>): List<RawCandidate> {
        val out = ArrayList<RawCandidate>()
        val packsById = registry.dictionaries.associateBy { it.meta.id }
        // 1. 源语言词库里目标语言写的释义
        for (h in hits) {
            if (h.entry.glossLang != target) continue
            for ((term, sense) in shortGlossTerms(h.entry)) {
                out += RawCandidate(term, target, listOf(step(word, src, term, target, h)), sense)
            }
        }
        // 2. 源语言词条的翻译表
        for (h in hits) {
            val pack = packsById[h.packId] ?: continue
            if (h.entryId < 0) continue
            for (t in pack.translations(h.entryId, setOf(target))) {
                out += RawCandidate(t.term, target, listOf(step(word, src, t.term, target, h)), t.sense)
            }
        }
        // 3. 反查：目标语言词库中释义（源语言写的）恰好是这个词
        val wn = TextNormalizer.norm(word)
        for (pack in registry.dictionariesFor(target, src)) {
            for (id in pack.searchGlosses(word, 40)) {
                val e = pack.entry(id) ?: continue
                if (shortGlossTerms(e).any { TextNormalizer.norm(it.first) == wn }) {
                    out += RawCandidate(e.headword, target, listOf(ChainStep(word, src, e.headword, target, pack.meta.source)), null)
                }
            }
        }
        // 4. 翻译表反查：目标语言词条的翻译表里出现该词
        for (pack in registry.dictionariesFor(target)) {
            for (id in pack.entriesByTranslation(src, wn, 10)) {
                val e = pack.entry(id) ?: continue
                if (e.senses.all { it.formOf.isNotEmpty() }) continue
                out += RawCandidate(e.headword, target, listOf(ChainStep(word, src, e.headword, target, pack.meta.source)), null)
            }
        }
        return out
    }

    private fun step(word: String, src: String, term: String, target: String, hit: DictionaryHit) =
        ChainStep(from = word, fromLang = src, to = term, toLang = target, via = hit.entry.source)

    private fun mergeCandidates(raw: List<RawCandidate>): List<TranslationCandidate> {
        val grouped = LinkedHashMap<Pair<String, String>, MutableList<RawCandidate>>()
        for (c in raw) {
            val key = c.lang to TextNormalizer.norm(c.term)
            grouped.getOrPut(key) { ArrayList() } += c
        }
        return grouped.values.map { group ->
            val chains = group.map { it.chain }.distinctBy { ch -> ch.map { it.via.id to it.to } }
            TranslationCandidate(
                term = group.first().term, lang = group.first().lang, chains = chains,
                senseHint = group.firstNotNullOfOrNull { it.sense },
            )
        }.sortedWith(compareBy<TranslationCandidate>({ if (it.isDirect) 0 else 1 }, { -it.support }))
            .take(MAX_CANDIDATES)
    }

    // ------------------------------------------------------------------ 联想

    fun suggest(input: String, langs: Collection<String>, limit: Int = 30): List<Suggestion> {
        val text = input.trim()
        if (text.isEmpty()) return emptyList()
        val packs = registry.dictionaries.filter { it.meta.srcLang in langs }
        val rows = ArrayList<Pair<DictionaryPack, HeadwordRow>>()
        if (TextNormalizer.isWildcard(text)) {
            packs.forEach { p -> p.wildcard(text, limit).forEach { rows += p to it } }
        } else {
            val n = TextNormalizer.norm(text)
            val f = TextNormalizer.fold(text)
            packs.forEach { p ->
                val r = p.prefix(n, limit).ifEmpty { p.prefixFolded(f, limit) }
                r.forEach { rows += p to it }
            }
        }
        val merged = rows
            .sortedWith(
                compareBy(
                    { if (TextNormalizer.norm(it.second.text) == TextNormalizer.norm(text)) 0 else 1 },
                    { it.second.rank ?: Int.MAX_VALUE },
                    { it.second.text.length },
                ),
            )
            .distinctBy { it.second.text to it.first.meta.srcLang }
            .map { (p, r) -> Suggestion(r.text, p.meta.srcLang, p.meta.id, r.preview) }
            .take(limit)
        if (merged.size >= 5 || TextNormalizer.isWildcard(text)) return merged
        // 拼写纠错
        val fuzzy = packs.flatMap { p -> p.fuzzy(text, 8).map { Triple(p, it.first, it.second) } }
            .sortedWith(compareBy({ it.third }, { it.second.rank ?: Int.MAX_VALUE }))
            .distinctBy { it.second.text to it.first.meta.srcLang }
            .map { (p, r, _) -> Suggestion(r.text, p.meta.srcLang, p.meta.id, r.preview) }
        return (merged + fuzzy).distinctBy { it.text to it.lang }.take(limit)
    }

    companion object {
        const val MAX_CANDIDATES = 40
        private val SPLIT = Regex("\\s*[,;，；、]\\s*")
        private val PARENS = Regex("\\s*[(（\\[][^)）\\]]*[)）\\]]\\s*")

        /** 从释义里抽出可作为“译词”的短词（≤4 个词，去掉括注和 "to "）。 */
        fun shortGlossTerms(entry: Entry): List<Pair<String, String?>> {
            val out = ArrayList<Pair<String, String?>>()
            for (sense in entry.senses) {
                if (sense.formOf.isNotEmpty()) continue
                val hint = sense.glosses.firstOrNull()
                for (g in sense.glosses) {
                    // 先去括注再切分：否则 "take off (aeroplane, train)" 会被切成 "take off (aeroplane" 和 "train)"
                    for (part in g.replace(PARENS, " ").split(SPLIT)) {
                        var t = part.trim().trimEnd('.', '。')
                        if (t.any { it in "()（）[]" }) continue  // 括号不成对（嵌套括注）

                        if (entry.glossLang == "en" && t.startsWith("to ")) t = t.removePrefix("to ").trim()
                        if (t.isEmpty() || t.length > 40) continue
                        val words = if (entry.glossLang in setOf("zh", "ja", "th")) 1 else t.split(' ').size
                        if (words > 4) continue
                        if (t.any { it == ':' || it == '=' }) continue
                        out += t to hint
                    }
                }
            }
            return out.distinctBy { TextNormalizer.norm(it.first) }
        }
    }
}
