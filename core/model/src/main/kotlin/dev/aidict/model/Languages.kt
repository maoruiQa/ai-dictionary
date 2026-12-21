package dev.aidict.model

/** 支持的语言及其在各数据源中的代码/名称。 */
data class Language(
    /** App 内部代码（ISO 639-1，没有则 639-3）。 */
    val code: String,
    /** Tatoeba 使用的 ISO 639-3 代码。 */
    val iso3: String,
    /** 英语维基词典中的语言名，kaikki 文件名也用它。 */
    val englishName: String,
    val nativeName: String,
    val chineseName: String,
    val scripts: Set<Script>,
)

enum class Script { LATIN, HAN, HIRAGANA_KATAKANA, HANGUL, CYRILLIC, GREEK, ARABIC, HEBREW, DEVANAGARI, THAI, OTHER }

object Languages {
    val all: List<Language> = listOf(
        Language("zh", "cmn", "Chinese", "中文", "中文", setOf(Script.HAN)),
        Language("en", "eng", "English", "English", "英语", setOf(Script.LATIN)),
        Language("de", "deu", "German", "Deutsch", "德语", setOf(Script.LATIN)),
        Language("fr", "fra", "French", "Français", "法语", setOf(Script.LATIN)),
        Language("es", "spa", "Spanish", "Español", "西班牙语", setOf(Script.LATIN)),
        Language("it", "ita", "Italian", "Italiano", "意大利语", setOf(Script.LATIN)),
        Language("pt", "por", "Portuguese", "Português", "葡萄牙语", setOf(Script.LATIN)),
        Language("nl", "nld", "Dutch", "Nederlands", "荷兰语", setOf(Script.LATIN)),
        Language("pl", "pol", "Polish", "Polski", "波兰语", setOf(Script.LATIN)),
        Language("cs", "ces", "Czech", "Čeština", "捷克语", setOf(Script.LATIN)),
        Language("sv", "swe", "Swedish", "Svenska", "瑞典语", setOf(Script.LATIN)),
        Language("tr", "tur", "Turkish", "Türkçe", "土耳其语", setOf(Script.LATIN)),
        Language("vi", "vie", "Vietnamese", "Tiếng Việt", "越南语", setOf(Script.LATIN)),
        Language("id", "ind", "Indonesian", "Bahasa Indonesia", "印尼语", setOf(Script.LATIN)),
        Language("ja", "jpn", "Japanese", "日本語", "日语", setOf(Script.HAN, Script.HIRAGANA_KATAKANA)),
        Language("ko", "kor", "Korean", "한국어", "韩语", setOf(Script.HANGUL, Script.HAN)),
        Language("ru", "rus", "Russian", "Русский", "俄语", setOf(Script.CYRILLIC)),
        Language("uk", "ukr", "Ukrainian", "Українська", "乌克兰语", setOf(Script.CYRILLIC)),
        Language("el", "ell", "Greek", "Ελληνικά", "希腊语", setOf(Script.GREEK)),
        Language("ar", "ara", "Arabic", "العربية", "阿拉伯语", setOf(Script.ARABIC)),
        Language("he", "heb", "Hebrew", "עברית", "希伯来语", setOf(Script.HEBREW)),
        Language("hi", "hin", "Hindi", "हिन्दी", "印地语", setOf(Script.DEVANAGARI)),
        Language("th", "tha", "Thai", "ไทย", "泰语", setOf(Script.THAI)),
        Language("la", "lat", "Latin", "Latina", "拉丁语", setOf(Script.LATIN)),
    )

    private val byCode = all.associateBy { it.code }
    private val byIso3 = all.associateBy { it.iso3 }
    private val byEnglishName = all.associateBy { it.englishName.lowercase() }

    fun get(code: String): Language? = byCode[code]
    fun fromIso3(iso3: String): Language? = byIso3[iso3]
    fun fromEnglishName(name: String): Language? = byEnglishName[name.lowercase()]

    /** 维基词典/kaikki 用的语言代码到 App 代码（大多相同，个别如 cmn→zh）。 */
    fun normalizeCode(code: String): String = when (code) {
        "cmn", "zh-cn", "zh-tw", "zh-hans", "zh-hant", "yue-hans" -> "zh"
        else -> fromIso3(code)?.code ?: code
    }

    fun candidatesForScript(script: Script): List<Language> = all.filter { script in it.scripts }

    /** 默认自带（首次引导推荐安装）的核心语言。 */
    val CORE: List<String> = listOf("zh", "en", "de", "es", "ja", "fr")

    /** 「更多语言」：有词库包，但由用户在词库页手动选择安装。 */
    val EXTRA: List<String> = listOf("ko", "it", "ru", "pt", "nl", "pl", "tr", "ar", "vi", "th")

    fun isCore(code: String): Boolean = code in CORE
}
