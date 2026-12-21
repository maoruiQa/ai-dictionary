"""Language codes supported by the app (mirror of dev.aidict.model.Languages)."""
SUPPORTED = {
    "zh", "en", "de", "fr", "es", "it", "pt", "nl", "pl", "cs", "sv", "tr", "vi", "id",
    "ja", "ko", "ru", "uk", "el", "ar", "he", "hi", "th", "la",
}
# 默认自带（推荐安装）的核心语言；其余为「更多语言」，由用户在词库页手动选择安装。
CORE = ["zh", "en", "de", "es", "ja", "fr"]
EXTRA = ["ko", "it", "ru", "pt", "nl", "pl", "tr", "ar", "vi", "th"]

ISO3 = {
    "cmn": "zh", "eng": "en", "deu": "de", "fra": "fr", "spa": "es", "ita": "it", "por": "pt", "nld": "nl",
    "pol": "pl", "ces": "cs", "swe": "sv", "tur": "tr", "vie": "vi", "ind": "id", "jpn": "ja", "kor": "ko",
    "rus": "ru", "ukr": "uk", "ell": "el", "ara": "ar", "heb": "he", "hin": "hi", "tha": "th", "lat": "la",
}
TO_ISO3 = {v: k for k, v in ISO3.items()}

# English language names as used by kaikki.org for the per-language English Wiktionary dumps.
ENGLISH_NAME = {
    "zh": "Chinese", "en": "English", "de": "German", "fr": "French", "es": "Spanish", "ja": "Japanese",
    "ko": "Korean", "it": "Italian", "ru": "Russian", "pt": "Portuguese", "nl": "Dutch", "pl": "Polish",
    "tr": "Turkish", "ar": "Arabic", "vi": "Vietnamese", "th": "Thai",
}
CHINESE_NAME = {
    "zh": "中文", "en": "英语", "de": "德语", "fr": "法语", "es": "西班牙语", "ja": "日语", "ko": "韩语",
    "it": "意大利语", "ru": "俄语", "pt": "葡萄牙语", "nl": "荷兰语", "pl": "波兰语", "tr": "土耳其语",
    "ar": "阿拉伯语", "vi": "越南语", "th": "泰语",
}
# Wiktionary editions that kaikki.org extracts (checked 2026-12-21; there is no Arabic edition).
KAIKKI_EDITIONS = {"en", "de", "zh", "fr", "es", "ja", "ko", "ru", "it", "pt", "pl", "nl", "tr", "th", "vi"}


def tier_of(*langs) -> str:
    """A pack is "core" only if every language it covers is a core language."""
    return "core" if all(l in CORE for l in langs) else "extra"


def normalize_code(code: str) -> str:
    code = (code or "").lower()
    if code in ("cmn", "zh-cn", "zh-tw", "zh-hans", "zh-hant"):
        return "zh"
    return ISO3.get(code, code)
