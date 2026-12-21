"""FreeDict TEI → Entry dicts (bilingual, GPL data)."""
import xml.etree.ElementTree as ET

TEI = "{http://www.tei-c.org/ns/1.0}"
XML_LANG = "{http://www.w3.org/XML/1998/namespace}lang"
POS = {"n": "noun", "v": "verb", "vi": "verb", "vt": "verb", "adj": "adj", "adv": "adv", "prep": "prep",
       "pron": "pron", "conj": "conj", "int": "intj", "interj": "intj", "num": "num", "art": "det",
       "ptcl": "particle", "pn": "name", "abbr": "abbrev", "phrase": "phrase"}
GEN = {"neut": "n", "masc": "m", "fem": "f", "n": "n", "m": "m", "f": "f"}


def iter_entries(path, src_lang, gloss_lang):
    for _, el in ET.iterparse(path, events=("end",)):
        if el.tag != TEI + "entry":
            continue
        orths = [o.text.strip() for o in el.iter(TEI + "orth") if o.text and o.text.strip()]
        if not orths:
            el.clear()
            continue
        pos = gender = None
        gg = el.find(TEI + "gramGrp")
        if gg is not None:
            p = gg.findtext(TEI + "pos")
            pos = POS.get((p or "").strip(), "other" if p else None)
            g = gg.findtext(TEI + "gen")
            gender = GEN.get((g or "").strip())
        prons = [{"ipa": p.text.strip()} for p in el.iter(TEI + "pron") if p.text and p.text.strip()][:2]
        senses = []
        synonyms = []
        for s in el.findall(TEI + "sense"):
            glosses, examples, tags = [], [], []
            for cit in s.findall(TEI + "cit"):
                typ = cit.get("type")
                if typ == "trans":
                    q = cit.findtext(TEI + "quote")
                    if q and q.strip() and q.strip() not in glosses:
                        glosses.append(q.strip())
                elif typ == "example":
                    q = cit.findtext(TEI + "quote")
                    tr = cit.find(TEI + "cit")
                    trq = tr.findtext(TEI + "quote") if tr is not None else None
                    if q:
                        examples.append({"text": q.strip(), "translation": trq.strip() if trq else None,
                                         "translationLang": gloss_lang if trq else None})
            for u in s.iter(TEI + "usg"):
                if u.text and u.text.strip():
                    tags.append(u.text.strip())
            for xr in s.findall(TEI + "xr"):
                if xr.get("type") == "syn":
                    synonyms += [r.text for r in xr.findall(TEI + "ref") if r.text]
            if glosses:
                senses.append({"glosses": glosses, "tags": tags[:6], "examples": examples[:4]})
        if senses:
            yield {
                "headword": orths[0], "lang": src_lang, "glossLang": gloss_lang, "pos": pos, "gender": gender,
                "pronunciations": prons, "senses": senses, "synonyms": synonyms[:15],
            }, orths[1:]
        el.clear()
