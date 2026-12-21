"""SQLite pack writer. Schema v1 is read by dev.aidict.dict.DictionaryPack (Kotlin)."""
import json
import os
import sqlite3
import zlib
from collections import Counter
from dataclasses import dataclass, field

from . import SCHEMA_VERSION
from .normalize import fold, norm

SCHEMA = """
CREATE TABLE meta(key TEXT PRIMARY KEY, value BLOB NOT NULL);
CREATE TABLE entry(id INTEGER PRIMARY KEY, data BLOB NOT NULL);
CREATE TABLE headword(
    id INTEGER PRIMARY KEY,
    text TEXT NOT NULL,
    norm TEXT NOT NULL,
    fold TEXT NOT NULL,
    pos TEXT,
    rank INTEGER,
    entry_id INTEGER NOT NULL,
    preview TEXT
);
CREATE TABLE form(form_norm TEXT NOT NULL, entry_id INTEGER NOT NULL, PRIMARY KEY(form_norm, entry_id)) WITHOUT ROWID;
CREATE TABLE tsense(id INTEGER PRIMARY KEY, text TEXT NOT NULL);
CREATE TABLE translation(
    lang TEXT NOT NULL, term_norm TEXT NOT NULL, entry_id INTEGER NOT NULL, term TEXT NOT NULL,
    sense_id INTEGER, roman TEXT,
    PRIMARY KEY(lang, term_norm, entry_id, term)
) WITHOUT ROWID;
CREATE VIRTUAL TABLE headword_fts USING fts5(fold, content='headword', content_rowid='id', tokenize='trigram');
-- contentless: rowid = entry.id
CREATE VIRTUAL TABLE gloss_fts USING fts5(text, content='', tokenize='unicode61 remove_diacritics 2');
"""

INDEXES = """
CREATE INDEX headword_norm ON headword(norm);
CREATE INDEX headword_fold ON headword(fold);
CREATE INDEX headword_entry ON headword(entry_id);
CREATE INDEX translation_entry ON translation(entry_id, lang);
"""

BASE_ZDICT_SNIPPETS = [
    '{"headword":"', '","lang":"', '","glossLang":"', '","pos":"noun"', '","pos":"verb"', '","pos":"adj"',
    ',"pronunciations":[{"ipa":"', '"},{"audioUrl":"https://upload.wikimedia.org/wikipedia/commons/',
    ',"senses":[{"glosses":["', '"],"tags":["', '"],"examples":[{"text":"', '","translation":"',
    ',"forms":[{"form":"', '","tags":["plural"]}', '","tags":["genitive","singular"]}', ',"etymology":"',
    ',"synonyms":["', ',"antonyms":["', ',"derived":["', ',"related":["', ',"formOf":["', '"region":"',
]


@dataclass
class PackInfo:
    id: str
    name: str
    src_lang: str
    gloss_lang: str
    kind: str  # "dict" | "sentences"
    source_id: str
    source_name: str
    license: str
    url: str
    attribution: str
    version: str
    description: str = ""
    extra: dict = field(default_factory=dict)


def _clean(obj):
    """Drop empty lists/strings/None recursively so JSON stays small (Kotlin defaults fill them)."""
    if isinstance(obj, dict):
        out = {}
        for k, v in obj.items():
            v = _clean(v)
            if v in (None, "", [], {}):
                continue
            out[k] = v
        return out
    if isinstance(obj, list):
        return [x for x in (_clean(v) for v in obj) if x not in (None, "", [], {})]
    return obj


def preview_of(entry: dict, max_len: int = 80) -> str:
    """Short one-line gloss preview for suggestion lists."""
    parts = []
    for s in entry.get("senses", []):
        if s.get("formOf"):
            continue
        for g in s.get("glosses", [])[:1]:
            parts.append(g)
        if sum(len(p) for p in parts) > max_len:
            break
    if not parts:
        for s in entry.get("senses", [])[:2]:
            parts.extend(s.get("glosses", [])[:1])
    text = "; ".join(parts)
    return text[: max_len - 1] + "…" if len(text) > max_len else text


class PackWriter:
    """Usage: with PackWriter(path, info) as w: w.add(entry_dict, extra_headwords=[...], translations=[...])"""

    def __init__(self, path: str, info: PackInfo, zdict_sample_size: int = 3000):
        self.path = path
        self.info = info
        if os.path.exists(path):
            os.remove(path)
        self.db = sqlite3.connect(path)
        self.db.executescript("PRAGMA journal_mode=OFF; PRAGMA synchronous=OFF; PRAGMA page_size=4096;")
        self.db.executescript(SCHEMA)
        self._pending = []  # buffered until the compression dictionary is built
        self._zdict = None
        self._compress_sample = zdict_sample_size
        self._next_entry = 1
        self._count = 0
        self.stats = Counter()
        self._senses = {}

    def __enter__(self):
        return self

    def __exit__(self, exc_type, exc, tb):
        if exc_type is None:
            self.close()
        else:
            self.db.close()

    # ---- compression -------------------------------------------------------------------------
    def _build_zdict(self):
        sample = "".join(json.dumps(e, ensure_ascii=False, separators=(",", ":")) for e, *_ in self._pending[:400])
        text = "".join(BASE_ZDICT_SNIPPETS) + sample
        self._zdict = text.encode("utf-8")[-32768:]

    def _compress(self, data: bytes) -> bytes:
        c = zlib.compressobj(level=9, wbits=-15, zdict=self._zdict)
        return c.compress(data) + c.flush()

    # ---- adding ------------------------------------------------------------------------------
    def add(self, entry: dict, extra_headwords=(), translations=(), forms=None, rank=None, gloss_text=None):
        """entry: dict matching Kotlin Entry (without "source"). translations: [{lang, term, sense?, roman?}]."""
        entry = _clean(entry)
        if not entry.get("headword"):
            return
        self._pending.append((entry, list(extra_headwords), list(translations), forms, rank, gloss_text))
        if self._zdict is None and len(self._pending) >= self._compress_sample:
            self._build_zdict()
        if self._zdict is not None and len(self._pending) >= 2000:
            self._flush()

    def _flush(self):
        if self._zdict is None:
            self._build_zdict()
        cur = self.db.cursor()
        for entry, extra_hw, translations, forms, rank, gloss_text in self._pending:
            eid = self._next_entry
            self._next_entry += 1
            data = json.dumps(entry, ensure_ascii=False, separators=(",", ":")).encode("utf-8")
            cur.execute("INSERT INTO entry(id, data) VALUES (?, ?)", (eid, self._compress(data)))
            pv = preview_of(entry)
            seen = set()
            for hw in [entry["headword"], *extra_hw]:
                if not hw or hw in seen:
                    continue
                seen.add(hw)
                cur.execute(
                    "INSERT INTO headword(text, norm, fold, pos, rank, entry_id, preview) VALUES (?,?,?,?,?,?,?)",
                    (hw, norm(hw), fold(hw), entry.get("pos"), rank, eid, pv),
                )
            form_list = forms if forms is not None else entry.get("forms", [])
            fseen = set()
            for f in form_list:
                # 复合时态（"bin gegangen"、"avoir + past participle"）只用于变位表，不进反查索引
                if "multiword-construction" in f.get("tags", ()) or " + " in f["form"]:
                    continue
                fn = norm(f["form"])
                if not fn or fn in fseen or fn == norm(entry["headword"]):
                    continue
                fseen.add(fn)
                cur.execute("INSERT OR IGNORE INTO form(form_norm, entry_id) VALUES (?,?)", (fn, eid))
            for t in translations:
                term = (t.get("term") or "").strip()
                if not term:
                    continue
                sense = t.get("sense")
                sid = None
                if sense:
                    sid = self._senses.get(sense)
                    if sid is None:
                        sid = len(self._senses) + 1
                        self._senses[sense] = sid
                        cur.execute("INSERT INTO tsense(id, text) VALUES (?, ?)", (sid, sense))
                cur.execute(
                    "INSERT OR IGNORE INTO translation(lang, term_norm, entry_id, term, sense_id, roman) "
                    "VALUES (?,?,?,?,?,?)",
                    (t["lang"], norm(term), eid, term, sid, t.get("roman")),
                )
                self.stats["translations"] += 1
            gt = gloss_text if gloss_text is not None else " ; ".join(
                g for s in entry.get("senses", []) if not s.get("formOf") for g in s.get("glosses", []))
            if gt:
                cur.execute("INSERT INTO gloss_fts(rowid, text) VALUES (?, ?)", (eid, gt))
            self._count += 1
        self._pending.clear()

    # ---- finish ------------------------------------------------------------------------------
    def close(self):
        self._flush()
        cur = self.db.cursor()
        cur.executescript(INDEXES)
        cur.execute("INSERT INTO headword_fts(headword_fts) VALUES ('rebuild')")
        cur.execute("INSERT INTO gloss_fts(gloss_fts) VALUES ('optimize')")
        i = self.info
        meta = {
            "schema_version": str(SCHEMA_VERSION), "id": i.id, "name": i.name, "kind": i.kind,
            "src_lang": i.src_lang, "gloss_lang": i.gloss_lang, "source_id": i.source_id,
            "source_name": i.source_name, "license": i.license, "url": i.url, "attribution": i.attribution,
            "version": i.version, "description": i.description, "entry_count": str(self._count),
            "extra": json.dumps(i.extra, ensure_ascii=False),
        }
        cur.executemany("INSERT INTO meta(key, value) VALUES (?, ?)", list(meta.items()))
        cur.execute("INSERT INTO meta(key, value) VALUES ('zdict', ?)", (self._zdict or b"",))
        self.db.commit()
        self.db.execute("VACUUM")
        self.db.close()
        self.stats["entries"] = self._count
        return self.stats
