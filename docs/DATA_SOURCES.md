# Data sources and licences

**English** | [简体中文](DATA_SOURCES.zh-CN.md)

All definitions come from the open datasets below. Every pack records its source, licence and attribution in its `meta` table, and the app lists installed packs under *About & data sources*.

## Offline packs

| Pack | Data | Licence | Attribution |
|---|---|---|---|
| `<src>-<gloss>.wiktionary` (65) | Wiktionary (several language editions), extracted by [wiktextract](https://github.com/tatuylonen/wiktextract) / [kaikki.org](https://kaikki.org) | CC BY-SA 4.0 & GFDL | Wiktionary contributors; Tatu Ylonen, *Wiktextract: Wiktionary as Machine-Readable Structured Data*, LREC 2022 |
| `de-en.freedict` | [FreeDict](https://freedict.org) deu-eng | GPL-3.0-or-later | FreeDict; Einhard Leichtfuß |
| `es-de.freedict` | FreeDict spa-deu | CC BY-SA 1.2 | FreeDict; Sebastian Humenda |
| `ja-de.freedict` | FreeDict jpn-deu | CC BY-SA 3.0 | FreeDict; Denis Arnaud |
| `en-zh.ecdict` | [ECDICT](https://github.com/skywind3000/ECDICT) | MIT | skywind3000 and contributors |
| `zh-en.cedict` | [CC-CEDICT](https://www.mdbg.net/chinese/dictionary?page=cc-cedict) | CC BY-SA 4.0 | MDBG and CC-CEDICT contributors |
| `ja-{de,en,es,fr,nl,ru}.jmdict` | [JMdict](https://www.edrdg.org/jmdict/j_jmdict.html) | CC BY-SA 4.0 | Electronic Dictionary Research and Development Group (EDRDG) |
| `sent-<lang>.tatoeba` (16) | [Tatoeba](https://tatoeba.org) sentences and links | CC BY 2.0 FR | Tatoeba contributors |

Frequency ranks: [wordfreq](https://github.com/rspeer/wordfreq) (data CC BY-SA 4.0).

Packs are reproducibly built from the raw data by `tools/packbuilder`: `python -m packbuilder.build --out out`.

## Online sources (used only when reachable and enabled)

| Service | Use | Licence / terms |
|---|---|---|
| Wiktionary REST API, Wikipedia REST API | Online definitions, encyclopedia summaries | CC BY-SA 4.0; Wikimedia API etiquette (descriptive User-Agent, no personal data) |
| Tatoeba API v1 | Online examples | CC BY 2.0 FR |
| Free Dictionary API (dictionaryapi.dev) | English definitions and audio | CC BY-SA 3.0 |
| OpenThesaurus | German synonyms | CC BY-SA 4.0 |
| LanguageTool public API | Grammar checking | service terms of languagetool.org |
| MyMemory | Keyless machine translation | service terms of translated.net |
| DeepL, Baidu Translate | Machine translation (your own key) | provider terms |

## Local AI models (`catalog/models.json`)

| Model | Licence | Source |
|---|---|---|
| Qwen3.5 0.8B / 2B / 4B / 9B (GGUF Q4_0) | Apache-2.0 | Qwen team; GGUF by ggml-org / unsloth |
| Gemma 4 E2B / E4B (GGUF Q4_0) | Apache-2.0 | Google DeepMind; GGUF by ggml-org / unsloth |

## Offline TTS voices (`core/speech/.../tts-voices.json`)

Runtime: [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) 2.0.4 (Apache-2.0). Models are downloaded from the sherpa-onnx `tts-models` release.

| Model | Languages | Licence |
|---|---|---|
| Supertonic 3 (int8) | 31 languages (en de fr es it ru pt nl pl tr ja ko ar vi …) | OpenRAIL-M (model, use-based restrictions) / MIT (code) — Supertone |
| Kokoro 1.0 / 1.1 multi-lang, Kokoro 0.19 English (int8) | zh, en | Apache-2.0 (hexgrad/Kokoro-82M) |
| KittenTTS nano 0.8 (int8) | en | Apache-2.0 |
| Piper en_US lessac | en | **non-commercial** (Blizzard 2013 Lessac dataset licence) |
| Piper en_US amy | en | **non-commercial** assumed (mimic3-voices dataset, licence not stated upstream) |
| Piper zh_CN xiao_ya | zh | **non-commercial** (Data-Baker corpus) |
| MMS-TTS Thai | th | **CC-BY-NC-4.0** (facebook/mms-tts) |
| `lexicon-en-us.txt` | en | from sherpa-onnx `tts-models` |

The licence of each voice is shown in the app; voices whose data is non-commercial only are flagged.

Every file has a SHA-256 that is checked after download, so no mirror can substitute content.
