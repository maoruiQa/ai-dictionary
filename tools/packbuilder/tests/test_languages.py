import gzip
import os
import tempfile
import unittest

from packbuilder.langs import CORE, EXTRA, tier_of
from packbuilder.sources import jmdict
from packbuilder.sources.kaikki import KaikkiConverter

JMDICT_SAMPLE = """<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE JMdict [
<!ELEMENT JMdict (entry*)>
<!ENTITY n "noun (common) (futsuumeishi)">
<!ENTITY adj-na "adjectival nouns or quasi-adjectives (keiyodoshi)">
<!ENTITY v5r "Godan verb with 'ru' ending">
<!ENTITY uk "word usually written using kana alone">
]>
<JMdict>
<entry><ent_seq>1</ent_seq>
<k_ele><keb>家</keb><ke_pri>ichi1</ke_pri><ke_pri>nf01</ke_pri></k_ele>
<r_ele><reb>いえ</reb></r_ele><r_ele><reb>うち</reb></r_ele>
<sense><pos>&n;</pos><gloss>house</gloss><gloss>home</gloss></sense>
<sense><gloss xml:lang="ger">Haus</gloss></sense>
</entry>
<entry><ent_seq>2</ent_seq>
<r_ele><reb>わかる</reb></r_ele>
<sense><pos>&v5r;</pos><misc>&uk;</misc><gloss>to understand</gloss></sense>
</entry>
<entry><ent_seq>3</ent_seq>
<k_ele><keb>綺麗</keb></k_ele><r_ele><reb>きれい</reb></r_ele>
<sense><pos>&adj-na;</pos><gloss>pretty</gloss></sense>
</entry>
</JMdict>
"""


class TierTest(unittest.TestCase):
    def test_core_and_extra(self):
        self.assertEqual(CORE, ["zh", "en", "de", "es", "ja", "fr"])
        for lang in ("ko", "it", "ru"):
            self.assertIn(lang, EXTRA)
        self.assertEqual(tier_of("de", "en"), "core")
        self.assertEqual(tier_of("fr", "ja"), "core")
        self.assertEqual(tier_of("ko", "en"), "extra")
        self.assertEqual(tier_of("ja", "ru"), "extra")


class JmdictTest(unittest.TestCase):
    def setUp(self):
        fd, self.path = tempfile.mkstemp(suffix=".gz")
        os.close(fd)
        with gzip.open(self.path, "wt", encoding="utf-8") as f:
            f.write(JMDICT_SAMPLE)

    def tearDown(self):
        os.remove(self.path)

    def test_english(self):
        rows = list(jmdict.iter_entries(self.path, "en"))
        self.assertEqual([e["headword"] for e, _, _ in rows], ["家", "わかる", "綺麗"])
        ie, extra, rank = rows[0]
        self.assertEqual(ie["pos"], "noun")
        self.assertEqual(ie["senses"][0]["glosses"], ["house", "home"])
        self.assertEqual(extra, ["いえ", "うち"])
        self.assertEqual(ie["pronunciations"][0], {"ipa": "いえ", "region": "kana"})
        self.assertEqual(rank, 500)
        self.assertEqual(rows[1][0]["pos"], "verb")
        self.assertEqual(rows[1][0]["senses"][0]["tags"], ["word usually written using kana alone"])
        self.assertEqual(rows[2][0]["pos"], "adj")
        self.assertEqual([e.get("tags") for e, _, _ in rows], [[], ["jaclass:v5r"], ["jaclass:adj-na"]])

    def test_ja_class(self):
        self.assertEqual(jmdict.ja_class("Ichidan verb"), "v1")
        self.assertEqual(jmdict.ja_class("Godan verb with 'tsu' ending"), "v5t")
        self.assertEqual(jmdict.ja_class("Godan verb - Iku/Yuku special class"), "v5k-s")
        self.assertEqual(jmdict.ja_class("Kuru verb - special class"), "vk")
        self.assertEqual(jmdict.ja_class("suru verb - included"), "vs-i")
        self.assertEqual(jmdict.ja_class("adjective (keiyoushi)"), "adj-i")
        self.assertEqual(jmdict.ja_class("adjective (keiyoushi) - yoi/ii class"), "adj-ix")
        self.assertIsNone(jmdict.ja_class("noun (common) (futsuumeishi)"))

    def test_german_only_entries_with_german_glosses(self):
        rows = list(jmdict.iter_entries(self.path, "de"))
        self.assertEqual(len(rows), 1)
        e, _, _ = rows[0]
        self.assertEqual((e["headword"], e["glossLang"], e["pos"]), ("家", "de", "noun"))
        self.assertEqual(e["senses"][0]["glosses"], ["Haus"])


class KaikkiJapaneseTest(unittest.TestCase):
    def test_kana_forms_become_headwords(self):
        conv = KaikkiConverter("en", "ja")
        rec = {"word": "家", "lang_code": "ja", "pos": "noun", "senses": [{"glosses": ["house"]}],
               "forms": [{"form": "いえ", "tags": ["hiragana"]}, {"form": "ie", "tags": ["romanization"]}]}
        _, extra, _ = conv.convert(rec)
        self.assertEqual(extra, ["いえ"])

    def test_romaji_forms_dropped(self):
        conv = KaikkiConverter("en", "ja")
        rec = {"word": "食べる", "lang_code": "ja", "pos": "verb", "senses": [{"glosses": ["to eat"]}],
               "forms": [{"form": "食べた", "tags": ["past"]}, {"form": "たべた", "tags": ["past"]},
                         {"form": "tabeta", "tags": ["past"]}, {"form": "x", "tags": ["error-unrecognized-form"]}]}
        entry, _, _ = conv.convert(rec)
        self.assertEqual([f["form"] for f in entry["forms"]], ["食べた", "たべた"])


class KaikkiInflectionTagsTest(unittest.TestCase):
    def test_german_verb_facts(self):
        conv = KaikkiConverter("en", "de")
        rec = {"word": "gehen", "lang_code": "de", "pos": "verb", "senses": [{"glosses": ["to go"]}],
               "forms": [{"form": "sein", "tags": ["auxiliary"]}, {"form": "strong", "tags": ["table-tags"]},
                         {"form": "7 strong", "tags": ["class"]}, {"form": "sein", "tags": ["auxiliary"]},
                         {"form": "ging", "tags": ["first-person", "indicative", "preterite", "singular"]},
                         {"form": "bin gegangen", "tags": ["first-person", "indicative", "multiword-construction",
                                                           "perfect", "singular"]}]}
        entry, _, _ = conv.convert(rec)
        self.assertEqual(entry["tags"], ["aux:sein", "conj:strong", "class:7 strong"])
        self.assertEqual([f["form"] for f in entry["forms"]], ["ging", "bin gegangen"])

    def test_french_auxiliary_from_construction(self):
        conv = KaikkiConverter("en", "fr")
        rec = {"word": "aller", "lang_code": "fr", "pos": "verb", "senses": [{"glosses": ["to go"]}],
               "forms": [{"form": "être + past participle", "tags": ["infinitive", "multiword-construction"]},
                         {"form": "no-table-tags", "tags": ["table-tags"]}]}
        entry, _, _ = conv.convert(rec)
        self.assertEqual(entry["tags"], ["aux:être"])

    def test_multiword_forms_not_indexed(self):
        import sqlite3
        from packbuilder.pack import PackInfo, PackWriter
        fd, path = tempfile.mkstemp(suffix=".sqlite")
        os.close(fd)
        info = PackInfo(id="t", name="t", src_lang="de", gloss_lang="en", kind="dict", source_id="t",
                        source_name="t", license="x", url="x", attribution="x", version="1")
        with PackWriter(path, info) as w:
            w.add({"headword": "gehen", "lang": "de", "glossLang": "en", "senses": [{"glosses": ["to go"]}],
                   "forms": [{"form": "ging", "tags": ["preterite"]},
                             {"form": "bin gegangen", "tags": ["multiword-construction", "perfect"]}]})
        db = sqlite3.connect(path)
        forms = sorted(r[0] for r in db.execute("SELECT form_norm FROM form"))
        db.close()
        os.remove(path)
        self.assertEqual(forms, ["ging"])


if __name__ == "__main__":
    unittest.main()
