"""Tatoeba (CC BY 2.0 FR) → sentence packs: sentences of one language plus their translations."""
import bz2
import csv
import io
import json
import os
import sqlite3
import tarfile

from .. import SCHEMA_VERSION
from ..langs import ISO3, TO_ISO3

SCHEMA = """
CREATE TABLE meta(key TEXT PRIMARY KEY, value BLOB NOT NULL);
CREATE TABLE sentence(id INTEGER PRIMARY KEY, lang TEXT NOT NULL, text TEXT NOT NULL, main INTEGER NOT NULL);
CREATE TABLE link(sid INTEGER NOT NULL, tid INTEGER NOT NULL);
"""


def read_sentences(path):
    """Yields (id, iso3, text) from a per-language sentences.tsv.bz2."""
    with bz2.open(path, "rt", encoding="utf-8") as f:
        for line in f:
            parts = line.rstrip("\n").split("\t")
            if len(parts) >= 3:
                yield int(parts[0]), parts[1], parts[2]


def build(out_path, main_iso3, sentence_files, links_tar, version, max_main=None):
    """sentence_files: {iso3: path}. The pack holds main-language sentences that have at least one
    translation in another provided language, plus those translations."""
    main_lang = ISO3.get(main_iso3, main_iso3)
    main = {}
    for sid, lang, text in read_sentences(sentence_files[main_iso3]):
        main[sid] = text
    others = {}
    for iso3, path in sentence_files.items():
        if iso3 == main_iso3:
            continue
        for sid, lang, text in read_sentences(path):
            others[sid] = (ISO3.get(lang, lang), text)
    links = []
    with tarfile.open(links_tar, "r:bz2") as tar:
        member = next(m for m in tar.getmembers() if m.name.endswith(".csv"))
        f = io.TextIOWrapper(tar.extractfile(member), encoding="utf-8")
        for line in f:
            a, _, b = line.rstrip("\n").partition("\t")
            if not b:
                continue
            a, b = int(a), int(b)
            if a in main and b in others:
                links.append((a, b))
    linked_main = sorted({a for a, _ in links})
    if max_main:
        linked_main = linked_main[:max_main]
    keep_main = set(linked_main)
    links = [(a, b) for a, b in links if a in keep_main]
    keep_other = {b for _, b in links}

    if os.path.exists(out_path):
        os.remove(out_path)
    db = sqlite3.connect(out_path)
    db.executescript("PRAGMA journal_mode=OFF; PRAGMA synchronous=OFF;" + SCHEMA)
    tokenizer = "trigram" if main_lang in ("zh", "ja", "th") else "unicode61 remove_diacritics 2"
    db.execute(f"CREATE VIRTUAL TABLE sentence_fts USING fts5(text, content='', contentless_delete=1, "
               f"tokenize='{tokenizer}')")
    cur = db.cursor()
    cur.executemany("INSERT INTO sentence(id, lang, text, main) VALUES (?,?,?,1)",
                    ((sid, main_lang, main[sid]) for sid in linked_main))
    cur.executemany("INSERT INTO sentence(id, lang, text, main) VALUES (?,?,?,0)",
                    ((sid, others[sid][0], others[sid][1]) for sid in sorted(keep_other)))
    cur.executemany("INSERT INTO sentence_fts(rowid, text) VALUES (?, ?)", ((sid, main[sid]) for sid in linked_main))
    cur.executemany("INSERT INTO link(sid, tid) VALUES (?, ?)", links)
    db.executescript("CREATE INDEX link_sid ON link(sid); INSERT INTO sentence_fts(sentence_fts) VALUES('optimize');")
    trans_langs = sorted({others[b][0] for b in keep_other})
    meta = {
        "schema_version": str(SCHEMA_VERSION), "id": f"sent-{main_lang}.tatoeba", "kind": "sentences",
        "name": f"Tatoeba example sentences ({main_lang})", "src_lang": main_lang, "gloss_lang": ",".join(trans_langs),
        "source_id": "tatoeba", "source_name": "Tatoeba", "license": "CC BY 2.0 FR",
        "url": "https://tatoeba.org", "attribution": "Sentences from Tatoeba (tatoeba.org), CC BY 2.0 FR.",
        "version": version, "entry_count": str(len(linked_main)), "extra": json.dumps({"tokenizer": tokenizer}),
    }
    cur.executemany("INSERT INTO meta(key, value) VALUES (?, ?)", list(meta.items()))
    db.commit()
    db.execute("VACUUM")
    db.close()
    return {"main": len(linked_main), "translations": len(keep_other), "links": len(links)}
