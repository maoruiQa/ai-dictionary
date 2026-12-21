"""Regenerates the inflection test fixtures for the app (core/dict/src/test/resources/inflection/).

Input: per-word kaikki.org JSONL samples in testdata/kaikki-samples/<Language>-<word>.jsonl
(downloaded from https://kaikki.org/dictionary/<Language>/meaning/...). Each fixture is the Entry JSON the
packs would contain (converted with the real KaikkiConverter), limited to the fields the tables use.
Usage: python make_inflection_fixtures.py
"""
import glob
import json
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
from packbuilder.langs import ENGLISH_NAME  # noqa: E402
from packbuilder.sources.kaikki import KaikkiConverter  # noqa: E402

CODE = {v: k for k, v in ENGLISH_NAME.items()}
OUT = os.path.join(HERE, "..", "..", "core", "dict", "src", "test", "resources", "inflection")


def main():
    os.makedirs(OUT, exist_ok=True)
    n = 0
    for path in sorted(glob.glob(os.path.join(HERE, "testdata", "kaikki-samples", "*.jsonl"))):
        name = os.path.basename(path)[:-6]
        language, word = name.split("-", 1)
        lang = CODE[language]
        conv = KaikkiConverter("en", lang)
        seen_pos = set()
        with open(path, encoding="utf-8") as f:
            for line in f:
                r = conv.convert(json.loads(line))
                if not r:
                    continue
                entry = r[0]
                if not entry.get("forms") or entry.get("pos") in seen_pos:
                    continue
                seen_pos.add(entry["pos"])
                keep = {k: entry[k] for k in ("headword", "lang", "glossLang", "pos", "gender", "tags", "forms")
                        if entry.get(k)}
                fn = os.path.join(OUT, f"{lang}-{word}-{entry['pos']}.json")
                with open(fn, "w", encoding="utf-8") as o:
                    json.dump(keep, o, ensure_ascii=False, indent=1)
                n += 1
    print(f"{n} fixtures written to {os.path.normpath(OUT)}")


if __name__ == "__main__":
    main()
