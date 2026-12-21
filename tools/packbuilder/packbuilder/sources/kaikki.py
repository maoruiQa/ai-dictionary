"""Convert wiktextract (kaikki.org) JSONL records of any Wiktionary edition into Entry dicts."""
import gzip
import json
import re

from ..langs import SUPPORTED, normalize_code

POS_MAP = {
    "noun": "noun", "verb": "verb", "adj": "adj", "adv": "adv", "pron": "pron", "prep": "prep",
    "postp": "prep", "conj": "conj", "intj": "intj", "num": "num", "det": "det", "article": "det",
    "particle": "particle", "phrase": "phrase", "prep_phrase": "phrase", "proverb": "phrase",
    "idiom": "phrase", "name": "name", "proper noun": "name", "suffix": "affix", "prefix": "affix",
    "affix": "affix", "infix": "affix", "interfix": "affix", "circumfix": "affix", "character": "char",
    "abbrev": "abbrev", "contraction": "abbrev", "symbol": "symbol", "classifier": "classifier",
    "counter": "classifier", "romanization": "other", "soft-redirect": None, "unknown": "other",
}
GENDER_TAGS = {"masculine": "m", "feminine": "f", "neuter": "n", "common": "c"}
JUNK_FORM_TAGS = {"table-tags", "inflection-template", "class", "romanization", "auxiliary",
                  "error-unrecognized-form", "combined-form"}
MAX_FORMS = 300
_KANA_RE = re.compile(r"[\u3040-\u30ff]")
_AUX_PATTERN = re.compile(r"^(avoir|être|haber|essere|avere|ser|estar|haben|sein)\s*\+")
CHINESE_DIALECT_TAGS = {
    "Cantonese", "Hokkien", "Dungan", "Wu", "Hakka", "Teochew", "Min", "Jin", "Gan", "Xiang", "Taishanese",
    "Hainanese", "Puxian-Min", "Eastern-Min", "Northern-Min", "Southern-Min", "Classical", "Literary",
}
KANA_TAGS = {"hiragana", "katakana", "kana", "ひらがな", "カタカナ"}
_HAN_RE = re.compile(r"[\u3400-\u9fff\uf900-\ufaff]")
_LATIN_RE = re.compile(r"[A-Za-zÀ-ɏ]")


def iter_jsonl(path):
    opener = gzip.open if path.endswith(".gz") else open
    with opener(path, "rt", encoding="utf-8") as f:
        for line in f:
            if line.strip():
                yield json.loads(line)


def _words(items):
    out = []
    for it in items or []:
        w = it.get("word") if isinstance(it, dict) else it
        if w and w not in out:
            out.append(w)
    return out


def _han_ratio(s):
    if not s:
        return 0.0
    return len(_HAN_RE.findall(s)) / max(1, len(s))


class KaikkiConverter:
    """edition: Wiktionary edition code ("en", "de", "zh"…); gloss language of produced entries.

    t2s: optional callable converting Traditional → Simplified Chinese (applied to Chinese text we emit).
    """

    def __init__(self, edition: str, lang: str, t2s=None, keep_translations=True):
        self.edition = edition
        self.lang = lang
        self.t2s = t2s or (lambda s: s)
        self.keep_translations = keep_translations

    def _zh(self, s):
        return self.t2s(s) if s and (self.edition == "zh") else s

    # ------------------------------------------------------------------------------------------
    def convert(self, o):
        """Returns (entry, extra_headwords, translations) or None if the record should be skipped."""
        if normalize_code(o.get("lang_code", "")) != self.lang:
            return None
        raw_pos = o.get("pos")
        pos = POS_MAP.get(raw_pos, "other") if raw_pos else None
        if raw_pos == "soft-redirect":
            return None
        word = o.get("word")
        if not word:
            return None

        senses = []
        gender = None
        for s in o.get("senses", []):
            glosses = s.get("glosses") or s.get("raw_glosses") or []
            glosses = [self._zh(g) for g in glosses if g]
            if not glosses:
                continue
            tags = [t for t in s.get("tags", []) if t not in ("form-of", "alt-of")]
            for t in s.get("tags", []):
                if t in GENDER_TAGS and gender is None:
                    gender = GENDER_TAGS[t]
            form_of = _words(s.get("form_of")) + _words(s.get("alt_of"))
            examples = []
            for ex in s.get("examples", [])[:4]:
                text = ex.get("text")
                if not text:
                    continue
                tr = ex.get("translation") or ex.get("english")
                ref = ex.get("ref")
                # zh.wiktionary sometimes stores the Chinese translation in "text" and the original in "ref".
                if self.edition == "zh" and self.lang not in ("zh", "ja") and not tr and ref \
                        and _han_ratio(text) > 0.3 and _LATIN_RE.search(ref) and _han_ratio(ref) < 0.1:
                    text, tr, ref = ref, text, None
                examples.append({
                    "text": text,
                    "translation": self._zh(tr) if tr else None,
                    "translationLang": self.edition if tr else None,
                    "ref": ref if ref and len(ref) < 160 else None,
                })
            senses.append({
                "glosses": glosses, "tags": tags[:8], "examples": examples,
                "synonyms": _words(s.get("synonyms"))[:10], "antonyms": _words(s.get("antonyms"))[:10],
                "formOf": form_of,
            })
        if not senses:
            return None
        for t in o.get("tags", []):
            if t in GENDER_TAGS and gender is None:
                gender = GENDER_TAGS[t]

        prons = self._pronunciations(o.get("sounds", []))
        forms = []
        seen = set()
        entry_tags = self._inflection_tags(o.get("forms", []))
        for f in o.get("forms", []):
            form = f.get("form")
            tags = f.get("tags", [])
            if not form or form in ("-", "—") or JUNK_FORM_TAGS.intersection(tags):
                continue
            # 日语词形在维基词典里有汉字、假名、罗马字三份，罗马字对变位表没有用
            if self.lang == "ja" and not (_KANA_RE.search(form) or _HAN_RE.search(form)):
                continue
            key = (form, tuple(tags))
            if key in seen:
                continue
            seen.add(key)
            forms.append({"form": self._zh(form) if self.lang == "zh" else form, "tags": tags})
            if len(forms) >= MAX_FORMS:
                break

        ety = o.get("etymology_text")
        if not ety and o.get("etymology_texts"):
            ety = "\n".join(o["etymology_texts"])
        if ety and len(ety) > 1200:
            ety = ety[:1199] + "…"

        entry = {
            "headword": word, "lang": self.lang, "glossLang": self.edition, "pos": pos, "gender": gender,
            "pronunciations": prons, "senses": senses, "forms": forms, "etymology": self._zh(ety),
            "synonyms": _words(o.get("synonyms"))[:20], "antonyms": _words(o.get("antonyms"))[:20],
            "derived": _words(o.get("derived"))[:40], "related": _words(o.get("related"))[:20],
            "tags": entry_tags,
        }
        extra = []
        if self.lang == "zh":
            simp = self.t2s(word)
            if simp != word:
                extra.append(simp)
            for f in o.get("forms", []):
                if "Simplified-Chinese" in f.get("tags", []) or "simplified" in f.get("tags", []):
                    extra.append(f["form"])
        elif self.lang == "ja":
            # 让假名读音也能查到汉字词条（例：いえ → 家）
            for f in o.get("forms", []):
                form = f.get("form")
                if form and form != word and KANA_TAGS.intersection(f.get("tags", []) + f.get("raw_tags", [])):
                    extra.append(form)
            extra = list(dict.fromkeys(extra))
        translations = self._translations(o.get("translations", [])) if self.keep_translations else []
        return entry, extra, translations

    # ------------------------------------------------------------------------------------------
    @staticmethod
    def _inflection_tags(raw_forms):
        """Entry-level inflection facts the conjugation tables need, as "key:value" tags:
        aux:sein / aux:avoir (perfect auxiliary), class:7 strong (verb class), conj:strong|weak|mixed."""
        out = []
        for f in raw_forms:
            form = (f.get("form") or "").strip()
            tags = f.get("tags", [])
            if not form:
                continue
            if "auxiliary" in tags:
                out.append("aux:" + form)
            elif "class" in tags:
                out.append("class:" + form)
            elif "table-tags" in tags and form in ("strong", "weak", "mixed", "irregular"):
                out.append("conj:" + form)
            elif "multiword-construction" in tags and "infinitive" in tags:
                m = _AUX_PATTERN.match(form)
                if m:
                    out.append("aux:" + m.group(1))
        return list(dict.fromkeys(out))[:6]

    def _pronunciations(self, sounds):
        out = []
        n_audio = 0
        for snd in sounds:
            tags = snd.get("tags", []) + snd.get("raw_tags", [])
            if "zh_pron" in snd:
                if "Pinyin" in tags and ("Standard" in tags or "Standard-Chinese" in tags) and \
                        not any(p.get("region") == "pinyin" for p in out):
                    out.append({"ipa": snd["zh_pron"], "region": "pinyin"})
                elif "Jyutping" in tags and not any(p.get("region") == "jyutping" for p in out):
                    out.append({"ipa": snd["zh_pron"], "region": "jyutping"})
                continue
            if self.lang == "zh" and "ipa" in snd and "Sinological-IPA" in tags:
                continue
            region = next((t for t in tags if t in ("US", "UK", "General-American", "Received-Pronunciation",
                                                    "Germany", "Austria", "Switzerland", "France", "Canada",
                                                    "Australia", "Spain", "Latin-America", "Brazil", "Portugal")),
                          None)
            if "ipa" in snd and snd["ipa"]:
                if len([p for p in out if p.get("ipa") and p.get("region") not in ("pinyin", "jyutping")]) < 4:
                    out.append({"ipa": snd["ipa"], "region": region})
            url = snd.get("mp3_url") or snd.get("ogg_url")
            if url and n_audio < 3:
                out.append({"audioUrl": url, "region": region})
                n_audio += 1
        return out

    def _translations(self, trs):
        out = []
        seen = set()
        for t in trs:
            code = normalize_code(t.get("lang_code") or t.get("code") or "")
            if code not in SUPPORTED or code == self.lang:
                continue
            term = t.get("word")
            if not term:
                continue
            if code == "zh":
                lang_name = t.get("lang", "")
                if CHINESE_DIALECT_TAGS.intersection(t.get("tags", [])) or any(
                        d in lang_name for d in ("Cantonese", "Kantonesisch", "Hokkien", "Min ", "Wu", "Hakka",
                                                 "粵", "粤", "閩", "闽", "吳", "吴", "客家", "Dungan")):
                    continue
                term = self.t2s(term)
            key = (code, term, t.get("sense"))
            if key in seen:
                continue
            seen.add(key)
            sense = t.get("sense")
            out.append({"lang": code, "term": term, "sense": self._zh(sense) if sense else None,
                        "roman": t.get("roman")})
        return out
