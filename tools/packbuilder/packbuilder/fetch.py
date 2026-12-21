"""CLI: python -m packbuilder.fetch [--tier core|extra|all] [--dry-run]

Downloads the raw data the packs are built from into work/raw (resumable), and unpacks FreeDict
TEI sources into work/ext/freedict. Files that are already complete are skipped.
"""
import argparse
import json
import os
import sys
import tarfile
import time
import urllib.error
import urllib.request

from .langs import CORE, ENGLISH_NAME, EXTRA, KAIKKI_EDITIONS, TO_ISO3

HERE = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
RAW = os.path.join(HERE, "work", "raw")
EXT = os.path.join(HERE, "work", "ext")
UA = "AIDictionary-packbuilder/0.1 (open-source dictionary data builder; +https://github.com/topics/ai-dictionary)"

# FreeDict dictionaries used directly (the rest of FreeDict is derived from Wiktionary, which we use as is).
FREEDICT = ["deu-eng", "jpn-deu", "spa-deu"]


def kaikki_lang_url(lang):
    name = ENGLISH_NAME[lang]
    return f"https://kaikki.org/dictionary/{name}/kaikki.org-dictionary-{name.replace(' ', '')}.jsonl.gz"


def kaikki_edition_url(ed):
    return f"https://kaikki.org/dictionary/downloads/{ed}/{ed}-extract.jsonl.gz"


def tatoeba_url(iso3):
    return f"https://downloads.tatoeba.org/exports/per_language/{iso3}/{iso3}_sentences.tsv.bz2"


def plan(tier):
    """Returns [(filename, [urls])] for the requested tier."""
    langs = CORE if tier == "core" else EXTRA if tier == "extra" else CORE + EXTRA
    files = [
        ("ecdict.csv", ["https://raw.githubusercontent.com/skywind3000/ECDICT/master/ecdict.csv"]),
        ("cedict.txt.gz", ["https://www.mdbg.net/chinese/export/cedict/cedict_1_0_ts_utf-8_mdbg.txt.gz"]),
        ("JMdict.gz", ["http://ftp.edrdg.org/pub/Nihongo/JMdict.gz", "https://www.edrdg.org/pub/Nihongo/JMdict.gz"]),
        ("tatoeba-links.tar.bz2", ["https://downloads.tatoeba.org/exports/links.tar.bz2"]),
        ("freedict-database.json", ["https://freedict.org/freedict-database.json"]),
    ]
    # Cross packs always need the core editions; extra-language packs also read the zh edition.
    editions = [e for e in CORE if e != "en"]
    if tier in ("extra", "all"):
        editions += [e for e in EXTRA if e in KAIKKI_EDITIONS]
    for ed in dict.fromkeys(editions):
        files.append((f"kaikki-{ed}-extract.jsonl.gz", [kaikki_edition_url(ed)]))
    for lang in langs:
        files.append((f"kaikki-en-{ENGLISH_NAME[lang]}.jsonl.gz", [kaikki_lang_url(lang)]))
    # Sentence packs hold translations into every core language, so the core sentence files are always needed.
    for lang in dict.fromkeys(CORE + list(langs)):
        iso3 = TO_ISO3[lang]
        files.append((f"tatoeba-{iso3}.tsv.bz2", [tatoeba_url(iso3)]))
    return files


def _remote_size(url):
    req = urllib.request.Request(url, method="HEAD", headers={"User-Agent": UA})
    try:
        with urllib.request.urlopen(req, timeout=60) as r:
            n = r.headers.get("Content-Length")
            return int(n) if n else None
    except Exception:
        return None


def download(url, dest, retries=5):
    """Resumable download to dest (via dest.part). Returns True on success."""
    part = dest + ".part"
    total = _remote_size(url)
    if os.path.exists(dest) and (total is None or os.path.getsize(dest) == total):
        return True
    for attempt in range(1, retries + 1):
        have = os.path.getsize(part) if os.path.exists(part) else 0
        headers = {"User-Agent": UA}
        if have:
            headers["Range"] = f"bytes={have}-"
        try:
            with urllib.request.urlopen(urllib.request.Request(url, headers=headers), timeout=120) as r:
                if have and r.status != 206:  # server ignored the range: start over
                    have = 0
                mode = "ab" if have else "wb"
                t0, done = time.time(), have
                with open(part, mode) as f:
                    while True:
                        chunk = r.read(1 << 20)
                        if not chunk:
                            break
                        f.write(chunk)
                        done += len(chunk)
                        if time.time() - t0 > 30:
                            pct = f"{100 * done / total:.0f}%" if total else f"{done / 1e6:.0f} MB"
                            print(f"  {os.path.basename(dest)}: {pct}", flush=True)
                            t0 = time.time()
            if total and os.path.getsize(part) != total:
                raise IOError(f"size {os.path.getsize(part)} != {total}")
            os.replace(part, dest)
            return True
        except urllib.error.HTTPError as e:
            if e.code == 416:  # already complete
                os.replace(part, dest)
                return True
            print(f"  {url}: HTTP {e.code} (attempt {attempt})", file=sys.stderr)
            if e.code == 404:
                return False
        except Exception as e:
            print(f"  {url}: {e} (attempt {attempt})", file=sys.stderr)
        time.sleep(min(60, 5 * attempt))
    return False


def fetch_freedict():
    db_path = os.path.join(RAW, "freedict-database.json")
    with open(db_path, encoding="utf-8") as f:
        db = json.load(f)
    ok = True
    for name in FREEDICT:
        tei = os.path.join(EXT, "freedict", name, f"{name}.tei")
        if os.path.exists(tei):
            continue
        d = next((x for x in db if isinstance(x, dict) and x.get("name") == name), None)
        rel = next((r for r in (d or {}).get("releases", []) if r.get("platform") == "src"), None)
        if not rel:
            print(f"freedict {name}: no src release", file=sys.stderr)
            ok = False
            continue
        tar_path = os.path.join(RAW, f"freedict-{name}.src.tar.xz")
        if not download(rel["URL"], tar_path):
            ok = False
            continue
        os.makedirs(os.path.join(EXT, "freedict"), exist_ok=True)
        with tarfile.open(tar_path, "r:xz") as tar:
            tar.extractall(os.path.join(EXT, "freedict"), filter="data")
        if not os.path.exists(tei):
            found = [os.path.join(r, fn) for r, _, fs in os.walk(os.path.join(EXT, "freedict")) for fn in fs
                     if fn == f"{name}.tei"]
            if found:
                os.makedirs(os.path.dirname(tei), exist_ok=True)
                os.replace(found[0], tei)
            else:
                print(f"freedict {name}: {name}.tei not found in archive", file=sys.stderr)
                ok = False
    return ok


def main(argv=None):
    ap = argparse.ArgumentParser()
    ap.add_argument("--tier", choices=["core", "extra", "all"], default="all")
    ap.add_argument("--dry-run", action="store_true")
    args = ap.parse_args(argv)
    os.makedirs(RAW, exist_ok=True)
    failed = []
    for fn, urls in plan(args.tier):
        dest = os.path.join(RAW, fn)
        if args.dry_run:
            print(fn, urls[0])
            continue
        print(f"[{fn}]", flush=True)
        if not any(download(u, dest) for u in urls):
            failed.append(fn)
    if not args.dry_run and not fetch_freedict():
        failed.append("freedict")
    if failed:
        sys.exit("failed: " + ", ".join(failed))
    print("all downloads complete")


if __name__ == "__main__":
    main()
