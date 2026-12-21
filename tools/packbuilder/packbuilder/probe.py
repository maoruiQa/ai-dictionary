"""CLI: python -m packbuilder.probe PACK.sqlite WORD [WORD ...]

Looks words up in a built pack the way the app does (headword, then inflected form) and prints a short
summary, to spot-check packs after a build.
"""
import json
import sqlite3
import sys
import zlib

from .normalize import fold, norm


def open_pack(path):
    db = sqlite3.connect(f"file:{path}?mode=ro", uri=True)
    meta = dict(db.execute("SELECT key, value FROM meta"))
    zd = meta.get("zdict")
    if isinstance(zd, str):
        zd = zd.encode("utf-8")
    return db, meta, zd


def entry(db, zd, entry_id):
    blob = db.execute("SELECT data FROM entry WHERE id=?", (entry_id,)).fetchone()[0]
    d = zlib.decompressobj(wbits=-15, zdict=zd) if zd else zlib.decompressobj(wbits=-15)
    return json.loads(d.decompress(blob) + d.flush())


def lookup(db, zd, word):
    ids = [r[0] for r in db.execute("SELECT entry_id FROM headword WHERE norm=? ORDER BY rank IS NULL, rank LIMIT 3",
                                    (norm(word),))]
    how = "headword"
    if not ids:
        ids = [r[0] for r in db.execute("SELECT entry_id FROM headword WHERE fold=? LIMIT 3", (fold(word),))]
        how = "folded"
    if not ids:
        ids = [r[0] for r in db.execute("SELECT entry_id FROM form WHERE form_norm=? LIMIT 3", (norm(word),))]
        how = "form-of"
    return how, [entry(db, zd, i) for i in ids]


def summary(e):
    gl = "; ".join(g for s in e.get("senses", [])[:3] for g in s.get("glosses", [])[:1])
    pr = ", ".join(p.get("ipa", "") for p in e.get("pronunciations", []) if p.get("ipa"))[:40]
    return f"{e['headword']} [{e.get('pos') or '-'}] {pr} → {gl[:120]}"


def main(argv=None):
    argv = argv if argv is not None else sys.argv[1:]
    if len(argv) < 2:
        sys.exit(__doc__)
    db, meta, zd = open_pack(argv[0])
    if meta.get("kind") == "sentences":
        for w in argv[1:]:
            rows = db.execute("SELECT s.text FROM sentence_fts f JOIN sentence s ON s.id=f.rowid "
                              "WHERE sentence_fts MATCH ? LIMIT 2", (f'"{w}"',)).fetchall()
            print(f"{w}: {[r[0] for r in rows]}")
        return
    print(f"{meta.get('id')} entries={meta.get('entry_count')}")
    for w in argv[1:]:
        how, es = lookup(db, zd, w)
        print(f"{w}: {how}: " + (" | ".join(summary(e) for e in es) if es else "NOT FOUND"))


if __name__ == "__main__":
    main()
