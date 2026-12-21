"""CC-CEDICT format (also HanDeDict, CFDICT): `Trad Simp [pin1 yin1] /gloss/gloss/`."""
import gzip
import re

_LINE = re.compile(r"^(\S+)\s+(\S+)\s+\[([^\]]*)\]\s+/(.*)/\s*$")
_TONES = {"a": "āáǎàa", "e": "ēéěèe", "i": "īíǐìi", "o": "ōóǒòo", "u": "ūúǔùu", "ü": "ǖǘǚǜü"}


def _syllable(s):
    m = re.match(r"^([A-Za-züÜ:v]+)([1-5])$", s)
    if not m:
        return s
    base, tone = m.group(1).replace("u:", "ü").replace("v", "ü").replace("U:", "Ü"), int(m.group(2))
    low = base.lower()
    # placement rules: a/e take the mark; in "ou" the o; otherwise the last vowel
    idx = -1
    for v in ("a", "e"):
        if v in low:
            idx = low.index(v)
            break
    if idx < 0 and "ou" in low:
        idx = low.index("o")
    if idx < 0:
        for i in range(len(low) - 1, -1, -1):
            if low[i] in "aeiouü":
                idx = i
                break
    if idx < 0:
        return base
    ch = low[idx]
    marked = _TONES[ch][tone - 1]
    if base[idx].isupper():
        marked = marked.upper()
    return base[:idx] + marked + base[idx + 1:]


def pinyin_marks(numbered: str) -> str:
    return " ".join(_syllable(s) for s in numbered.split())


def iter_entries(path, gloss_lang="en"):
    opener = gzip.open if path.endswith(".gz") else open
    with opener(path, "rt", encoding="utf-8") as f:
        for line in f:
            if line.startswith("#"):
                continue
            m = _LINE.match(line.strip())
            if not m:
                continue
            trad, simp, py, glosses = m.groups()
            senses, tags = [], []
            for g in glosses.split("/"):
                g = g.strip()
                if not g:
                    continue
                if g.startswith("CL:"):
                    tags.append("classifier:" + g[3:].split("[")[0])
                    continue
                sense = {"glosses": [g]}
                fm = re.match(r"^(?:old )?variant of (\S+?)(?:\[|$)", g)
                if fm:
                    sense["formOf"] = [fm.group(1).split("|")[-1]]
                senses.append(sense)
            if not senses:
                continue
            yield {
                "headword": simp, "lang": "zh", "glossLang": gloss_lang,
                "pronunciations": [{"ipa": pinyin_marks(py), "region": "pinyin"}],
                "senses": senses, "tags": tags,
            }, ([trad] if trad != simp else [])
