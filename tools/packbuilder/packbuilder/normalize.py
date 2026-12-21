"""Search-key normalization. MUST stay identical to dev.aidict.dict.TextNormalizer (Kotlin).

Shared test vectors live in testdata/normalize_vectors.json and are checked by both test suites.
"""
import unicodedata

_FOLD_MAP = {
    "ß": "ss", "ẞ": "ss", "æ": "ae", "œ": "oe", "ø": "o", "ł": "l", "đ": "d", "ð": "d", "þ": "th", "ı": "i",
    "’": "'", "‘": "'", "ʼ": "'",
}


def _strippable_base(cp: int) -> bool:
    """Combining marks are only stripped after Latin, Greek or Cyrillic letters (never kana, Indic, Thai…)."""
    return (cp <= 0x024F or 0x1E00 <= cp <= 0x1EFF      # Latin
            or 0x0370 <= cp <= 0x03FF or 0x1F00 <= cp <= 0x1FFF  # Greek
            or 0x0400 <= cp <= 0x052F)                    # Cyrillic


def norm(text: str) -> str:
    """NFKC + lowercase + trimmed, whitespace collapsed. Keeps diacritics."""
    s = unicodedata.normalize("NFKC", text).lower()
    return " ".join(s.split())


def fold(text: str) -> str:
    """norm() then strip Latin/Greek/Cyrillic diacritics and map special letters (ß→ss…)."""
    s = unicodedata.normalize("NFD", norm(text))
    out = []
    strip = False
    for c in s:
        if unicodedata.category(c) == "Mn":
            if strip:
                continue
        else:
            strip = _strippable_base(ord(c))
        out.append(_FOLD_MAP.get(c, c))
    return unicodedata.normalize("NFC", "".join(out))
