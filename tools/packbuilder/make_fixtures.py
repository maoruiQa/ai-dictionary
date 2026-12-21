"""Builds tiny deterministic packs for the Kotlin unit tests (core/dict/src/test/resources/packs)."""
import os
import sqlite3
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from packbuilder.pack import PackInfo, PackWriter  # noqa: E402

OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "core", "dict", "src", "test",
                   "resources", "packs")


def info(pid, src, gloss, name):
    return PackInfo(id=pid, name=name, src_lang=src, gloss_lang=gloss, kind="dict", source_id=pid.split(".")[1],
                    source_name=name, license="CC BY-SA 4.0", url="https://example.org", attribution="test",
                    version="test")


def S(*glosses, **kw):
    return {"glosses": list(glosses), **kw}


def build():
    os.makedirs(OUT, exist_ok=True)
    with PackWriter(os.path.join(OUT, "de-en.wiktionary.sqlite"), info("de-en.wiktionary", "de", "en", "Wiktionary DE-EN"), zdict_sample_size=5) as w:
        w.add({"headword": "Haus", "lang": "de", "glossLang": "en", "pos": "noun", "gender": "n",
               "pronunciations": [{"ipa": "[haʊ̯s]"}],
               "senses": [S("house, building", examples=[{"text": "Das Haus ist groß.", "translation": "The house is big.", "translationLang": "en"}]),
                          S("household")],
               "forms": [{"form": "Hauses", "tags": ["genitive", "singular"]}, {"form": "Häuser", "tags": ["plural"]},
                         {"form": "Häusern", "tags": ["dative", "plural"]}]}, rank=200)
        w.add({"headword": "gehen", "lang": "de", "glossLang": "en", "pos": "verb",
               "senses": [S("to go, to walk")],
               "forms": [{"form": "geht", "tags": ["third-person", "singular", "present"]},
                         {"form": "ging", "tags": ["preterite"]}, {"form": "gegangen", "tags": ["participle", "past"]}]}, rank=90)
        w.add({"headword": "ging", "lang": "de", "glossLang": "en", "pos": "verb",
               "senses": [S("first/third-person singular preterite of gehen", formOf=["gehen"])]})
        w.add({"headword": "Kind", "lang": "de", "glossLang": "en", "pos": "noun", "gender": "n",
               "senses": [S("child")], "forms": [{"form": "Kinder", "tags": ["plural"]}]}, rank=150)
        w.add({"headword": "Straße", "lang": "de", "glossLang": "en", "pos": "noun", "gender": "f",
               "senses": [S("street, road")]}, rank=400)
        w.add({"headword": "Gift", "lang": "de", "glossLang": "en", "pos": "noun", "gender": "n",
               "senses": [S("poison")]}, rank=3000)
        w.add({"headword": "Hausaufgabe", "lang": "de", "glossLang": "en", "pos": "noun", "senses": [S("homework")]}, rank=5000)
        w.add({"headword": "Hauptstadt", "lang": "de", "glossLang": "en", "pos": "noun", "senses": [S("capital city")]}, rank=2500)

    with PackWriter(os.path.join(OUT, "de-de.wiktionary.sqlite"), info("de-de.wiktionary", "de", "de", "Wiktionary DE"), zdict_sample_size=5) as w:
        w.add({"headword": "Haus", "lang": "de", "glossLang": "de", "pos": "noun", "gender": "n",
               "senses": [S("zu einem bestimmten Zweck erbautes Gebäude")]},
              translations=[{"lang": "ko", "term": "집", "sense": "Gebäude"}, {"lang": "en", "term": "house", "sense": "Gebäude"},
                            {"lang": "fr", "term": "maison", "sense": "Gebäude"}, {"lang": "zh", "term": "房子", "sense": "Gebäude"}])
        w.add({"headword": "gehen", "lang": "de", "glossLang": "de", "pos": "verb",
               "senses": [S("sich zu Fuß fortbewegen")]},
              translations=[{"lang": "en", "term": "go"}, {"lang": "en", "term": "walk"}])

    with PackWriter(os.path.join(OUT, "en-en.wiktionary.sqlite"), info("en-en.wiktionary", "en", "en", "Wiktionary EN"), zdict_sample_size=5) as w:
        w.add({"headword": "house", "lang": "en", "glossLang": "en", "pos": "noun", "senses": [S("A structure serving as an abode")]},
              translations=[{"lang": "ko", "term": "집"}, {"lang": "de", "term": "Haus"}, {"lang": "zh", "term": "房子"}], rank=300)
        w.add({"headword": "child", "lang": "en", "glossLang": "en", "pos": "noun", "senses": [S("A young person")]},
              translations=[{"lang": "ko", "term": "아이"}, {"lang": "ko", "term": "어린이"}, {"lang": "de", "term": "Kind"}], rank=250)
        w.add({"headword": "go", "lang": "en", "glossLang": "en", "pos": "verb", "senses": [S("To move from one place to another")],
               "forms": [{"form": "went", "tags": ["past"]}, {"form": "gone", "tags": ["participle"]}]},
              translations=[{"lang": "ko", "term": "가다"}, {"lang": "de", "term": "gehen"}], rank=40)
        w.add({"headword": "walk", "lang": "en", "glossLang": "en", "pos": "verb", "senses": [S("To move on the feet")]},
              translations=[{"lang": "ko", "term": "걷다"}], rank=600)
        w.add({"headword": "gift", "lang": "en", "glossLang": "en", "pos": "noun", "senses": [S("Something given; a present")]},
              translations=[{"lang": "de", "term": "Geschenk"}], rank=1500)

    with PackWriter(os.path.join(OUT, "zh-de.wiktionary.sqlite"), info("zh-de.wiktionary", "zh", "de", "Wiktionary ZH-DE"), zdict_sample_size=5) as w:
        w.add({"headword": "房子", "lang": "zh", "glossLang": "de", "pos": "noun", "senses": [S("Haus")],
               "pronunciations": [{"ipa": "fángzi", "region": "pinyin"}]}, extra_headwords=["房子"])

    # sentence pack
    path = os.path.join(OUT, "sent-de.tatoeba.sqlite")
    if os.path.exists(path):
        os.remove(path)
    db = sqlite3.connect(path)
    db.executescript("""
    CREATE TABLE meta(key TEXT PRIMARY KEY, value BLOB NOT NULL);
    CREATE TABLE sentence(id INTEGER PRIMARY KEY, lang TEXT NOT NULL, text TEXT NOT NULL, main INTEGER NOT NULL);
    CREATE TABLE link(sid INTEGER NOT NULL, tid INTEGER NOT NULL);
    CREATE VIRTUAL TABLE sentence_fts USING fts5(text, content='', tokenize='unicode61 remove_diacritics 2');
    """)
    sents = [(1, "de", "Das Haus ist sehr alt.", 1), (2, "de", "Ich ging gestern nach Hause.", 1),
             (3, "de", "Die Kinder gehen in die Schule.", 1), (10, "en", "The house is very old.", 0),
             (11, "en", "I went home yesterday.", 0), (12, "zh", "孩子们去上学。", 0)]
    db.executemany("INSERT INTO sentence VALUES (?,?,?,?)", sents)
    db.executemany("INSERT INTO sentence_fts(rowid, text) VALUES (?,?)", [(i, t) for i, _, t, m in sents if m])
    db.executemany("INSERT INTO link VALUES (?,?)", [(1, 10), (2, 11), (3, 12)])
    db.executemany("INSERT INTO meta VALUES (?,?)", [("schema_version", "1"), ("id", "sent-de.tatoeba"),
                    ("kind", "sentences"), ("name", "Tatoeba DE"), ("src_lang", "de"), ("gloss_lang", "en,zh"),
                    ("source_name", "Tatoeba"), ("license", "CC BY 2.0 FR"), ("version", "test"),
                    ("extra", "{\"tokenizer\": \"unicode61\"}")])
    db.commit()
    db.close()
    print("fixtures written to", os.path.normpath(OUT))


if __name__ == "__main__":
    build()
