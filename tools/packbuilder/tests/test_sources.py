import unittest
from packbuilder.sources.cedict import pinyin_marks
from packbuilder.sources.kaikki import KaikkiConverter


class CedictTest(unittest.TestCase):
    def test_pinyin(self):
        self.assertEqual(pinyin_marks("fang2 zi5"), "fáng zi")
        self.assertEqual(pinyin_marks("lu:4 se4"), "lǜ sè")
        self.assertEqual(pinyin_marks("gou3"), "gǒu")
        self.assertEqual(pinyin_marks("Bei3 jing1"), "Běi jīng")
        self.assertEqual(pinyin_marks("xiu1"), "xiū")


class KaikkiTest(unittest.TestCase):
    def test_form_of_and_gender(self):
        conv = KaikkiConverter("en", "de")
        rec = {"word": "Haus", "lang_code": "de", "pos": "noun",
               "senses": [{"glosses": ["house"], "tags": ["neuter", "strong"],
                           "examples": [{"text": "Das Haus ist groß.", "translation": "The house is big."}]}],
               "forms": [{"form": "Häuser", "tags": ["plural"]}, {"form": "de-ndecl", "tags": ["inflection-template"]}],
               "sounds": [{"ipa": "[haʊ̯s]"}, {"mp3_url": "https://x/De-Haus.mp3", "tags": ["Germany"]}]}
        entry, extra, trans = conv.convert(rec)
        self.assertEqual(entry["gender"], "n")
        self.assertEqual([f["form"] for f in entry["forms"]], ["Häuser"])
        self.assertEqual(entry["senses"][0]["examples"][0]["translationLang"], "en")
        self.assertEqual(entry["pronunciations"][1]["region"], "Germany")
        self.assertIsNone(conv.convert({**rec, "lang_code": "en"}))

    def test_zh_example_swap_and_translation_filter(self):
        conv = KaikkiConverter("zh", "de", t2s=lambda s: s.replace("們", "们"))
        rec = {"word": "Haus", "lang_code": "de", "pos": "noun",
               "senses": [{"glosses": ["房子"], "examples": [{"text": "我們曾住在這棟房中。",
                                                              "ref": "In dem Haus haben wir gewohnt."}]}]}
        entry, _, _ = conv.convert(rec)
        ex = entry["senses"][0]["examples"][0]
        self.assertEqual(ex["text"], "In dem Haus haben wir gewohnt.")
        self.assertTrue(ex["translation"].startswith("我们"))
        conv2 = KaikkiConverter("en", "en")
        rec2 = {"word": "house", "lang_code": "en", "pos": "noun", "senses": [{"glosses": ["abode"]}],
                "translations": [{"lang": "Chinese", "lang_code": "zh", "tags": ["Hokkien"], "word": "厝"},
                                 {"lang": "Chinese Mandarin", "lang_code": "zh", "word": "房子", "sense": "abode"},
                                 {"lang": "Korean", "lang_code": "ko", "word": "집"},
                                 {"lang": "Abau", "lang_code": "aau", "word": "a"}]}
        _, _, trans = conv2.convert(rec2)
        self.assertEqual(sorted(t["term"] for t in trans), ["房子", "집"])


if __name__ == "__main__":
    unittest.main()
