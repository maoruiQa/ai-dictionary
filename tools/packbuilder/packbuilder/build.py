"""CLI: python -m packbuilder.build [--tier core|extra|all] [--only ID ...] [--jobs N] [--limit N] [--index]

Builds SQLite packs from the raw downloads in work/raw (see fetch.py) and writes out/packs.json.
Packs whose raw input is missing are skipped with a warning.
"""
import argparse
import concurrent.futures
import datetime
import gzip
import hashlib
import json
import os
import re
import shutil
import sys
import time
import xml.etree.ElementTree as ET

from .langs import CHINESE_NAME, CORE, ENGLISH_NAME, EXTRA, KAIKKI_EDITIONS, TO_ISO3, tier_of
from .pack import PackInfo, PackWriter
from .sources import cedict, ecdict, freedict, jmdict, tatoeba
from .sources.kaikki import KaikkiConverter, iter_jsonl

HERE = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
RAW = os.path.join(HERE, "work", "raw")
EXT = os.path.join(HERE, "work", "ext")
VERSION = datetime.date.today().strftime("%Y.%m.%d")

WIKT = dict(source_id="wiktionary", license="CC BY-SA 4.0",
            attribution="Wiktionary contributors, extracted by Wiktextract (kaikki.org). CC BY-SA 4.0 / GFDL.")
EDITION_NAME = {
    "en": "English Wiktionary", "de": "Deutsches Wiktionary", "zh": "中文维基词典", "fr": "Wiktionnaire",
    "es": "Wikcionario", "ja": "ウィクショナリー日本語版", "ko": "한국어 위키낱말사전", "ru": "Викисловарь",
    "it": "Wikizionario", "pt": "Wikcionário", "pl": "Wikisłownik", "nl": "WikiWoordenboek",
    "tr": "Vikisözlük", "th": "วิกิพจนานุกรม", "vi": "Wiktionary tiếng Việt",
}


def _t2s():
    try:
        import opencc
        conv = opencc.OpenCC("t2s")
        return conv.convert
    except ImportError:
        print("warning: opencc not installed; Chinese text stays as-is", file=sys.stderr)
        return lambda s: s


_RANKS = {}


def rank_table(lang):
    if lang not in _RANKS:
        try:
            import wordfreq
            _RANKS[lang] = {w: i + 1 for i, w in enumerate(wordfreq.top_n_list(lang, 300000))}
        except Exception:
            _RANKS[lang] = {}
    return _RANKS[lang]


class Pack:
    """A buildable pack: id, the raw files it needs, and a build(out, limit) callable."""

    def __init__(self, pid, inputs, build):
        self.id, self.inputs, self.build = pid, inputs, build

    def missing(self):
        return [p for p in self.inputs if not os.path.exists(p)]


def kaikki_file(edition, lang):
    if edition == "en":
        return os.path.join(RAW, f"kaikki-en-{ENGLISH_NAME[lang]}.jsonl.gz")
    return os.path.join(RAW, f"kaikki-{edition}-extract.jsonl.gz")


def kaikki_pack(edition, lang, keep_translations):
    pid = f"{lang}-{edition}.wiktionary"
    path = kaikki_file(edition, lang)

    def build(out, limit):
        info = PackInfo(
            id=pid, name=EDITION_NAME[edition], src_lang=lang,
            gloss_lang=edition, kind="dict", source_name=f"Wiktionary ({edition})",
            url=f"https://{edition}.wiktionary.org", version=VERSION, **WIKT)
        conv = KaikkiConverter(edition, lang, t2s=_t2s() if "zh" in (edition, lang) else None,
                               keep_translations=keep_translations)
        ranks = rank_table(lang)
        with PackWriter(out, info) as w:
            n = 0
            for o in iter_jsonl(path):
                r = conv.convert(o)
                if not r:
                    continue
                entry, extra, trans = r
                w.add(entry, extra_headwords=extra, translations=trans,
                      rank=ranks.get(entry["headword"].lower()) or ranks.get(entry["headword"]))
                n += 1
                if limit and n >= limit:
                    break
        return w.stats
    return Pack(pid, [path], build)


def tei_license(path):
    """Reads the licence statement from a FreeDict TEI header."""
    text = ""
    for _, el in ET.iterparse(path, events=("end",)):
        tag = el.tag.split("}")[-1]
        if tag == "availability":
            text = " ".join(t.strip() for t in el.itertext() if t.strip())
            for child in el.iter():
                target = child.get("target") or ""
                if target:
                    text += " " + target
        if tag == "teiHeader":
            break
    low = text.lower()
    m = re.search(r"(\d\.\d)", text)
    if "share" in low and ("creative" in low or "cc" in low or "by-sa" in low):
        return f"CC BY-SA {m.group(1) if m else '3.0'}"
    if "gnu general public" in low or "gpl" in low:
        return "GPL-3.0-or-later" if re.search(r"version 3|gpl-3|gpl3", low) else "GPL-2.0-or-later"
    if "creative commons" in low:
        return f"CC BY {m.group(1) if m else '4.0'}"
    return "see FreeDict TEI header"


def freedict_pack(src, gloss, name):
    pid = f"{src}-{gloss}.freedict"
    path = os.path.join(EXT, "freedict", name, f"{name}.tei")

    def build(out, limit):
        maint = ""
        try:
            with open(os.path.join(RAW, "freedict-database.json"), encoding="utf-8") as f:
                d = next((x for x in json.load(f) if isinstance(x, dict) and x.get("name") == name), {})
                maint = d.get("maintainerName") or ""
        except OSError:
            pass
        lic = tei_license(path)
        info = PackInfo(id=pid, name=f"FreeDict {name}", src_lang=src, gloss_lang=gloss, kind="dict",
                        source_id="freedict", source_name="FreeDict", license=lic, url="https://freedict.org",
                        attribution=f"FreeDict {name}" + (f" ({maint})" if maint and "no maintainer" not in maint
                                                          else "") + f", freedict.org. {lic}.",
                        version=VERSION)
        ranks = rank_table(src)
        with PackWriter(out, info) as w:
            for i, (entry, extra) in enumerate(freedict.iter_entries(path, src, gloss)):
                w.add(entry, extra_headwords=extra, rank=ranks.get(entry["headword"].lower()))
                if limit and i + 1 >= limit:
                    break
        return w.stats
    return Pack(pid, [path], build)


def jmdict_pack(gloss):
    pid = f"ja-{gloss}.jmdict"
    path = os.path.join(RAW, "JMdict.gz")

    def build(out, limit):
        info = PackInfo(id=pid, name="JMdict", src_lang="ja", gloss_lang=gloss,
                        kind="dict", source_id="jmdict", source_name="JMdict", license="CC BY-SA 4.0",
                        url="https://www.edrdg.org/jmdict/j_jmdict.html",
                        attribution="JMdict, Electronic Dictionary Research and Development Group (EDRDG). "
                                    "CC BY-SA 4.0.", version=VERSION)
        ranks = rank_table("ja")
        with PackWriter(out, info) as w:
            for i, (entry, extra, pri) in enumerate(jmdict.iter_entries(path, gloss)):
                w.add(entry, extra_headwords=extra, rank=ranks.get(entry["headword"]) or pri)
                if limit and i + 1 >= limit:
                    break
        return w.stats
    return Pack(pid, [path], build)


def _ecdict(out, limit):
    info = PackInfo(id="en-zh.ecdict", name="ECDICT", src_lang="en", gloss_lang="zh", kind="dict",
                    source_id="ecdict", source_name="ECDICT", license="MIT",
                    url="https://github.com/skywind3000/ECDICT",
                    attribution="ECDICT by skywind3000 (MIT). Collins stars, exam tags, BNC/COCA frequency.",
                    version=VERSION)
    with PackWriter(out, info) as w:
        for i, (entry, rank) in enumerate(ecdict.iter_entries(os.path.join(RAW, "ecdict.csv"))):
            w.add(entry, rank=rank)
            if limit and i + 1 >= limit:
                break
    return w.stats


def _cedict(out, limit):
    info = PackInfo(id="zh-en.cedict", name="CC-CEDICT", src_lang="zh", gloss_lang="en", kind="dict",
                    source_id="cedict", source_name="CC-CEDICT", license="CC BY-SA 4.0",
                    url="https://www.mdbg.net/chinese/dictionary?page=cedict",
                    attribution="CC-CEDICT, MDBG. CC BY-SA 4.0.", version=VERSION)
    ranks = rank_table("zh")
    with PackWriter(out, info) as w:
        for i, (entry, extra) in enumerate(cedict.iter_entries(os.path.join(RAW, "cedict.txt.gz"))):
            w.add(entry, extra_headwords=extra, rank=ranks.get(entry["headword"]))
            if limit and i + 1 >= limit:
                break
    return w.stats


def sentence_pack(lang):
    """Sentences of `lang` with their translations into every core language."""
    iso3 = TO_ISO3[lang]
    langs = list(dict.fromkeys([lang] + CORE))
    files = {TO_ISO3[l]: os.path.join(RAW, f"tatoeba-{TO_ISO3[l]}.tsv.bz2") for l in langs}
    links = os.path.join(RAW, "tatoeba-links.tar.bz2")

    def build(out, limit):
        return tatoeba.build(out, iso3, files, links, VERSION, max_main=limit)
    return Pack(f"sent-{lang}.tatoeba", list(files.values()) + [links], build)


def all_packs():
    packs = []
    for lang in CORE + EXTRA:
        packs.append(kaikki_pack("en", lang, keep_translations=(lang == "en")))
        if lang != "en" and lang in KAIKKI_EDITIONS:
            packs.append(kaikki_pack(lang, lang, keep_translations=True))
    # Core × core cross packs from the non-English core editions (words of one language explained in another).
    for edition in CORE:
        if edition == "en":
            continue
        for lang in CORE:
            if lang != edition:
                packs.append(kaikki_pack(edition, lang, keep_translations=False))
    for lang in EXTRA:
        packs.append(kaikki_pack("zh", lang, keep_translations=False))
    packs += [
        Pack("en-zh.ecdict", [os.path.join(RAW, "ecdict.csv")], _ecdict),
        Pack("zh-en.cedict", [os.path.join(RAW, "cedict.txt.gz")], _cedict),
        freedict_pack("de", "en", "deu-eng"),
        freedict_pack("ja", "de", "jpn-deu"),
        freedict_pack("es", "de", "spa-deu"),
    ]
    packs += [jmdict_pack(g) for g in ("en", "de", "fr", "es", "ru", "nl")]
    packs += [sentence_pack(lang) for lang in CORE + EXTRA]
    return {p.id: p for p in packs}


PACKS = all_packs()


def pack_tier(pid, src, gloss, kind):
    if kind == "sentences":
        return tier_of(src)
    return tier_of(src, gloss)


def sha256(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def read_meta(path):
    import sqlite3
    db = sqlite3.connect(path)
    meta = {k: (v.decode("utf-8", "replace") if isinstance(v, bytes) else v)
            for k, v in db.execute("SELECT key, value FROM meta WHERE key != 'zdict'")}
    db.close()
    return meta


def write_index(out_dir, mirrors):
    packs = []
    for fn in sorted(os.listdir(out_dir)):
        if not fn.endswith(".sqlite"):
            continue
        path = os.path.join(out_dir, fn)
        gz = path + ".gz"
        if not os.path.exists(gz) or os.path.getmtime(gz) < os.path.getmtime(path):
            with open(path, "rb") as src, gzip.open(gz, "wb", compresslevel=9) as dst:
                shutil.copyfileobj(src, dst, 1 << 20)
        m = read_meta(path)
        packs.append({
            "id": m["id"], "name": m["name"], "kind": m["kind"], "srcLang": m["src_lang"],
            "glossLang": m["gloss_lang"], "tier": pack_tier(m["id"], m["src_lang"], m["gloss_lang"], m["kind"]),
            "source": m["source_name"], "license": m["license"],
            "attribution": m["attribution"], "version": m["version"], "entries": int(m.get("entry_count", 0)),
            "file": fn + ".gz", "size": os.path.getsize(gz), "sha256": sha256(gz),
            "installedSize": os.path.getsize(path), "installedSha256": sha256(path),
        })
    index = {"schemaVersion": 1, "generated": VERSION, "mirrors": mirrors, "packs": packs}
    with open(os.path.join(out_dir, "packs.json"), "w", encoding="utf-8") as f:
        json.dump(index, f, ensure_ascii=False, indent=1)
    return index


def _build_one(pid, out_dir, limit):
    t = time.time()
    out = os.path.join(out_dir, pid + ".sqlite")
    stats = PACKS[pid].build(out + ".tmp", limit)
    os.replace(out + ".tmp", out)
    n = stats.get("entries", stats.get("main", 0)) if isinstance(stats, dict) else 0
    return pid, f"{dict(stats)} {os.path.getsize(out) / 1e6:.1f} MB in {time.time() - t:.0f}s", n


def selected(args):
    if args.only is not None:
        unknown = [p for p in args.only if p not in PACKS]
        if unknown:
            sys.exit(f"unknown pack(s) {unknown}; see --list")
        return args.only
    if args.index:
        return []
    ids = []
    for pid, p in PACKS.items():
        src, _, rest = pid.partition("-")
        if pid.startswith("sent-"):
            t = tier_of(rest.split(".")[0])
        else:
            t = tier_of(src, rest.split(".")[0])
        if args.tier in ("all", t):
            ids.append(pid)
    return ids


def main(argv=None):
    ap = argparse.ArgumentParser()
    ap.add_argument("--tier", choices=["core", "extra", "all"], default="all")
    ap.add_argument("--only", nargs="*", help="pack ids to build (default: all packs of --tier)")
    ap.add_argument("--jobs", type=int, default=1, help="packs built in parallel (each uses one CPU core)")
    ap.add_argument("--limit", type=int, default=0, help="max entries per pack (for quick test builds)")
    ap.add_argument("--out", default=os.path.join(HERE, "out"))
    ap.add_argument("--index", action="store_true", help="(re)write packs.json from built packs")
    ap.add_argument("--list", action="store_true", help="list known packs and whether their inputs exist")
    ap.add_argument("--skip-existing", action="store_true", help="skip packs whose .sqlite already exists")
    ap.add_argument("--mirror", action="append", default=[], help="download base URL(s), tried in order")
    args = ap.parse_args(argv)
    if args.list:
        for pid, p in PACKS.items():
            miss = p.missing()
            print(f"{pid:28} {'ok' if not miss else 'missing ' + ', '.join(os.path.basename(m) for m in miss)}")
        return
    os.makedirs(args.out, exist_ok=True)
    ids = []
    for pid in selected(args):
        miss = PACKS[pid].missing()
        if miss:
            print(f"[{pid}] skipped: missing {', '.join(os.path.basename(m) for m in miss)}", file=sys.stderr)
        elif args.skip_existing and os.path.exists(os.path.join(args.out, pid + ".sqlite")):
            print(f"[{pid}] exists, skipped")
        else:
            ids.append(pid)
    failed = []
    if args.jobs <= 1:
        for pid in ids:
            print(f"[{pid}] building …", flush=True)
            try:
                _, msg, _ = _build_one(pid, args.out, args.limit)
                print(f"[{pid}] {msg}", flush=True)
            except Exception as e:
                failed.append(pid)
                print(f"[{pid}] FAILED: {e!r}", file=sys.stderr, flush=True)
    else:
        with concurrent.futures.ProcessPoolExecutor(max_workers=args.jobs) as ex:
            futs = {ex.submit(_build_one, pid, args.out, args.limit): pid for pid in ids}
            print(f"building {len(ids)} packs with {args.jobs} workers …", flush=True)
            for fut in concurrent.futures.as_completed(futs):
                pid = futs[fut]
                try:
                    _, msg, _ = fut.result()
                    print(f"[{pid}] {msg}", flush=True)
                except Exception as e:
                    failed.append(pid)
                    print(f"[{pid}] FAILED: {e!r}", file=sys.stderr, flush=True)
    if args.index or ids:
        idx = write_index(args.out, args.mirror)
        print(f"packs.json: {len(idx['packs'])} packs")
    if failed:
        sys.exit(f"failed: {', '.join(failed)}")


if __name__ == "__main__":
    main()
