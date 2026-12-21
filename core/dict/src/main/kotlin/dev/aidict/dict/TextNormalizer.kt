package dev.aidict.dict

import java.text.Normalizer
import java.util.Locale

/**
 * 查询键归一化。必须与 tools/packbuilder/packbuilder/normalize.py 完全一致，
 * 共享测试向量见 tools/packbuilder/testdata/normalize_vectors.json。
 */
object TextNormalizer {
    private val foldMap = mapOf(
        'ß' to "ss", 'ẞ' to "ss", 'æ' to "ae", 'œ' to "oe", 'ø' to "o", 'ł' to "l", 'đ' to "d", 'ð' to "d",
        'þ' to "th", 'ı' to "i", '’' to "'", '‘' to "'", 'ʼ' to "'",
    )
    private val whitespace = Regex("\\s+")

    /** NFKC + 小写 + 去首尾空白 + 合并空白；保留变音符号。 */
    fun norm(text: String): String =
        Normalizer.normalize(text, Normalizer.Form.NFKC).lowercase(Locale.ROOT).trim().replace(whitespace, " ")

    /** 在 [norm] 基础上去掉拉丁/希腊/西里尔字母上的变音符号，并做 ß→ss 等映射。 */
    fun fold(text: String): String {
        val decomposed = Normalizer.normalize(norm(text), Normalizer.Form.NFD)
        val sb = StringBuilder(decomposed.length)
        var strip = false
        var i = 0
        while (i < decomposed.length) {
            val cp = decomposed.codePointAt(i)
            val n = Character.charCount(cp)
            if (Character.getType(cp) == Character.NON_SPACING_MARK.toInt()) {
                if (!strip) sb.appendCodePoint(cp)
            } else {
                strip = strippableBase(cp)
                val mapped = if (n == 1) foldMap[cp.toChar()] else null
                if (mapped != null) sb.append(mapped) else sb.appendCodePoint(cp)
            }
            i += n
        }
        return Normalizer.normalize(sb, Normalizer.Form.NFC)
    }

    private fun strippableBase(cp: Int): Boolean =
        cp <= 0x024F || cp in 0x1E00..0x1EFF ||   // Latin
            cp in 0x0370..0x03FF || cp in 0x1F00..0x1FFF || // Greek
            cp in 0x0400..0x052F                             // Cyrillic

    /** 用户输入里含 * 或 ? 时视为通配符查询。 */
    fun isWildcard(text: String): Boolean = text.any { it == '*' || it == '?' }
}
