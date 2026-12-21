"""ECDICT (MIT) → English entries with Chinese glosses, exam tags, Collins stars, frequency and inflections."""
import csv
import re

EXCHANGE = {"p": ["past"], "d": ["past", "participle"], "i": ["present", "participle"],
            "3": ["third-person", "singular", "present"], "r": ["comparative"], "t": ["superlative"],
            "s": ["plural"]}
EXAM = {"zk": "zhongkao", "gk": "gaokao", "cet4": "cet4", "cet6": "cet6", "ky": "kaoyan",
        "toefl": "toefl", "ielts": "ielts", "gre": "gre"}
_POS_LINE = re.compile(r"^\s*([a-z]+\.(?:\s*&\s*[a-z]+\.)?)\s*(.*)$")
POS = {"n.": "noun", "v.": "verb", "vt.": "verb", "vi.": "verb", "a.": "adj", "adj.": "adj", "ad.": "adv",
       "adv.": "adv", "prep.": "prep", "pron.": "pron", "conj.": "conj", "int.": "intj", "interj.": "intj",
       "num.": "num", "art.": "det", "abbr.": "abbrev", "pl.": "noun", "aux.": "verb", "modal.": "verb"}


def iter_entries(path):
    with open(path, newline="", encoding="utf-8") as f:
        for row in csv.DictReader(f):
            word = (row.get("word") or "").strip()
            trans = (row.get("translation") or "").replace("\\n", "\n").strip()
            if not word or not trans:
                continue
            senses, poses = [], []
            for line in trans.split("\n"):
                line = line.strip()
                if not line:
                    continue
                tags = []
                if line.startswith("[网络]"):
                    tags.append("web")
                    line = line[4:].strip()
                m = _POS_LINE.match(line)
                if m and m.group(1).split("&")[0].strip() in POS:
                    p = m.group(1).split("&")[0].strip()
                    poses.append(POS[p])
                    tags.insert(0, p)
                    line = m.group(2)
                glosses = [g.strip() for g in re.split(r"[；;]", line) if g.strip()]
                if glosses:
                    senses.append({"glosses": glosses, "tags": tags})
            if not senses:
                continue
            tags = []
            for t in (row.get("tag") or "").split():
                if t in EXAM:
                    tags.append("exam:" + EXAM[t])
            if (row.get("collins") or "0") not in ("", "0"):
                tags.append("collins:" + row["collins"])
            if (row.get("oxford") or "0") == "1":
                tags.append("oxford3000")
            bnc = int(row.get("bnc") or 0)
            frq = int(row.get("frq") or 0)
            if frq:
                tags.append(f"freq:{frq}")
            forms, form_of = [], []
            for part in (row.get("exchange") or "").split("/"):
                if ":" not in part:
                    continue
                k, v = part.split(":", 1)
                if k in EXCHANGE and v:
                    forms.append({"form": v, "tags": EXCHANGE[k]})
                elif k == "0" and v and v != word:
                    form_of.append(v)
            if form_of:
                senses[0]["formOf"] = form_of
            prons = [{"ipa": "/" + row["phonetic"].strip() + "/"}] if (row.get("phonetic") or "").strip() else []
            entry = {
                "headword": word, "lang": "en", "glossLang": "zh", "pos": poses[0] if poses else None,
                "pronunciations": prons, "senses": senses, "forms": forms, "tags": tags,
            }
            rank = frq or bnc or None
            yield entry, rank
