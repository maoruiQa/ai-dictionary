"""JMdict (EDRDG, CC BY-SA 4.0) → Entry dicts for one gloss language.

The full JMdict.gz carries glosses in English plus German, French, Spanish, Russian, Dutch and others,
each in its own <sense> with xml:lang on the <gloss>. Part-of-speech entities are expanded by the XML
parser into their descriptions; map_pos() turns those back into our POS codes.
"""
import gzip
import re
import xml.etree.ElementTree as ET

XML_LANG = "{http://www.w3.org/XML/1998/namespace}lang"
GLOSS_LANG = {"en": "eng", "de": "ger", "fr": "fre", "es": "spa", "ru": "rus", "nl": "dut"}
_NF = re.compile(r"nf(\d\d)")


def map_pos(text):
    t = (text or "").lower()
    if not t:
        return None
    if t.startswith("adjectival noun") or t.startswith("pre-noun adjectival") or "adjective" in t:
        return "adj"
    if t.startswith("adverb"):
        return "adv"
    if t.startswith("noun") or t.startswith("proper noun"):
        return "noun"
    if "verb" in t:
        return "verb"
    for key, pos in (("particle", "particle"), ("conjunction", "conj"), ("interjection", "intj"),
                     ("pronoun", "pron"), ("counter", "classifier"), ("prefix", "affix"), ("suffix", "affix"),
                     ("expression", "phrase"), ("numeric", "num"), ("copula", "other"), ("auxiliary", "other")):
        if key in t:
            return pos
    return "other"


_GODAN_ENDING = {"u": "v5u", "ku": "v5k", "gu": "v5g", "su": "v5s", "tsu": "v5t", "nu": "v5n", "bu": "v5b",
                 "mu": "v5m", "ru": "v5r"}


def ja_class(text):
    """JMdict POS description → conjugation class code used by the app's Japanese table generator."""
    t = (text or "").lower()
    if t.startswith("ichidan verb") and "zuru" not in t:
        return "v1-s" if "kureru" in t else "v1"
    if t.startswith("godan verb"):
        if "iku/yuku" in t:
            return "v5k-s"
        if "aru special" in t:
            return "v5aru"
        if "irregular" in t and "'ru'" in t:
            return "v5r-i"
        if "special class" in t and "'u'" in t:
            return "v5u-s"
        m = re.search(r"with '(\w+)' ending", t)
        return _GODAN_ENDING.get(m.group(1)) if m else None
    if t.startswith("kuru verb"):
        return "vk"
    if t.startswith("suru verb - included"):
        return "vs-i"
    if t.startswith("suru verb - special"):
        return "vs-s"
    if t.startswith("noun or participle which takes the aux. verb suru"):
        return "vs"
    if t.startswith("adjective (keiyoushi) - yoi/ii"):
        return "adj-ix"
    if t.startswith("adjective (keiyoushi)"):
        return "adj-i"
    if t.startswith("adjectival nouns or quasi-adjectives"):
        return "adj-na"
    return None


def _pri_rank(pris):
    best = None
    for p in pris:
        m = _NF.fullmatch(p)
        r = int(m.group(1)) * 500 if m else 3000 if p.endswith("1") else 20000 if p.endswith("2") else None
        if r is not None and (best is None or r < best):
            best = r
    return best


def _xref_word(x):
    return (x or "").split("・")[0].strip() or None


def _short(tag):
    tag = (tag or "").strip()
    return tag if len(tag) <= 40 else tag[:39] + "…"


def iter_entries(path, gloss_lang):
    """Yields (entry, extra_headwords, rank_hint) for entries that have glosses in gloss_lang."""
    want = GLOSS_LANG[gloss_lang]
    opener = gzip.open if path.endswith(".gz") else open
    with opener(path, "rb") as f:
        for _, el in ET.iterparse(f, events=("end",)):
            if el.tag != "entry":
                continue
            kebs = [k.findtext("keb") for k in el.findall("k_ele")]
            rebs = [r.findtext("reb") for r in el.findall("r_ele")]
            kebs = [k for k in kebs if k]
            rebs = [r for r in rebs if r]
            pris = [p.text for p in el.iter() if p.tag in ("ke_pri", "re_pri") and p.text]
            senses, related, antonyms = [], [], []
            entry_pos = None
            last_pos = []
            classes = []
            for s in el.findall("sense"):
                pos_here = [p.text for p in s.findall("pos") if p.text]
                if pos_here:
                    last_pos = pos_here
                    for p in pos_here:
                        c = ja_class(p)
                        if c and c not in classes:
                            classes.append(c)
                glosses = [g.text for g in s.findall("gloss") if g.text and g.get(XML_LANG, "eng") == want]
                if want == "eng" and entry_pos is None and last_pos:
                    entry_pos = map_pos(last_pos[0])
                if not glosses:
                    continue
                tags = [_short(t.text) for t in s.findall("misc") + s.findall("field") + s.findall("dial")
                        if t.text][:4]
                for x in s.findall("xref"):
                    w = _xref_word(x.text)
                    if w and w not in related:
                        related.append(w)
                for x in s.findall("ant"):
                    w = _xref_word(x.text)
                    if w and w not in antonyms:
                        antonyms.append(w)
                senses.append({"glosses": glosses, "tags": tags})
            if entry_pos is None:
                first = el.find("sense/pos")
                entry_pos = map_pos(first.text) if first is not None else None
            el.clear()
            if not senses or not (kebs or rebs):
                continue
            headword = kebs[0] if kebs else rebs[0]
            extra = [w for w in kebs[1:] + rebs if w != headword]
            forms = [{"form": k, "tags": ["kanji"]} for k in kebs[1:]] + \
                    [{"form": r, "tags": ["kana"]} for r in rebs if r != headword]
            entry = {
                "headword": headword, "lang": "ja", "glossLang": gloss_lang, "pos": entry_pos,
                "pronunciations": [{"ipa": r, "region": "kana"} for r in rebs[:2] if r != headword],
                "senses": senses, "forms": forms[:20], "antonyms": antonyms[:10], "related": related[:20],
                "tags": ["jaclass:" + c for c in classes[:3]],
            }
            yield entry, list(dict.fromkeys(extra)), _pri_rank(pris)
