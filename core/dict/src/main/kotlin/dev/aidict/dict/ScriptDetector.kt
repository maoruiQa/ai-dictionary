package dev.aidict.dict

import dev.aidict.model.Script

/** 按 Unicode 文字系统粗分语言候选，再由“哪些词库里有这个词”精确判断。 */
object ScriptDetector {
    fun detect(text: String): Script {
        val counts = HashMap<Script, Int>()
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            i += Character.charCount(cp)
            if (!Character.isLetter(cp)) continue
            val s = scriptOf(cp)
            counts[s] = (counts[s] ?: 0) + 1
        }
        if (counts.isEmpty()) return Script.OTHER
        // 有假名就是日语（即使夹杂汉字）
        if ((counts[Script.HIRAGANA_KATAKANA] ?: 0) > 0) return Script.HIRAGANA_KATAKANA
        if ((counts[Script.HANGUL] ?: 0) > 0) return Script.HANGUL
        return counts.maxBy { it.value }.key
    }

    private fun scriptOf(cp: Int): Script = when (Character.UnicodeScript.of(cp)) {
        Character.UnicodeScript.LATIN -> Script.LATIN
        Character.UnicodeScript.HAN -> Script.HAN
        Character.UnicodeScript.HIRAGANA, Character.UnicodeScript.KATAKANA -> Script.HIRAGANA_KATAKANA
        Character.UnicodeScript.HANGUL -> Script.HANGUL
        Character.UnicodeScript.CYRILLIC -> Script.CYRILLIC
        Character.UnicodeScript.GREEK -> Script.GREEK
        Character.UnicodeScript.ARABIC -> Script.ARABIC
        Character.UnicodeScript.HEBREW -> Script.HEBREW
        Character.UnicodeScript.DEVANAGARI -> Script.DEVANAGARI
        Character.UnicodeScript.THAI -> Script.THAI
        else -> Script.OTHER
    }
}
