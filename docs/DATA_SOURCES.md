# 数据来源与许可证 / Data sources and licences

AI 词典的释义全部来自下列公开数据。每个词库包的 `meta` 表里都记录了来源、许可证和署名，应用内「关于与数据来源」页面会列出已安装的包。

All definitions come from the open datasets below. Every pack records its source, licence and attribution in its `meta` table, and the app lists installed packs under *About & data sources*.

## 离线词库包 / Offline packs

| 包 Pack | 数据 Data | 许可证 Licence | 署名 Attribution |
|---|---|---|---|
| `de-en.wiktionary`, `de-de.wiktionary`, `de-zh.wiktionary`, `en-en.wiktionary`, `en-de.wiktionary`, `en-zh.wiktionary`, `zh-en.wiktionary`, `zh-zh.wiktionary`, `zh-de.wiktionary` | Wiktionary (English, German and Chinese editions), extracted by [wiktextract](https://github.com/tatuylonen/wiktextract) / [kaikki.org](https://kaikki.org) | CC BY-SA 4.0 & GFDL | Wiktionary contributors; Tatu Ylonen, *Wiktextract: Wiktionary as Machine-Readable Structured Data*, LREC 2022 |
| `de-en.freedict` | [FreeDict](https://freedict.org) deu-eng | GPL-2.0-or-later | FreeDict project and contributors |
| `en-zh.ecdict` | [ECDICT](https://github.com/skywind3000/ECDICT) | MIT | skywind3000 and contributors |
| `zh-en.cedict` | [CC-CEDICT](https://www.mdbg.net/chinese/dictionary?page=cc-cedict) | CC BY-SA 4.0 | MDBG and CC-CEDICT contributors |
| `sent-de.tatoeba`, `sent-en.tatoeba`, `sent-zh.tatoeba` | [Tatoeba](https://tatoeba.org) sentences and links | CC BY 2.0 FR | Tatoeba contributors |

词频排名 / frequency ranks: [wordfreq](https://github.com/rspeer/wordfreq) (data CC BY-SA 4.0).

包由 `tools/packbuilder` 从原始数据可重复构建：`python -m packbuilder.build --out out`。

Packs are reproducibly built from the raw data by `tools/packbuilder`: `python -m packbuilder.build --out out`.

## 在线来源 / Online sources (used only when reachable and enabled)

| 服务 Service | 用途 Use | 许可证 / 条款 Licence / terms |
|---|---|---|
| Wiktionary REST API, Wikipedia REST API | 在线释义、百科摘要 | CC BY-SA 4.0; Wikimedia API etiquette (descriptive User-Agent, no personal data) |
| Tatoeba API v1 | 在线例句 | CC BY 2.0 FR |
| Free Dictionary API (dictionaryapi.dev) | 英语释义与录音 | CC BY-SA 3.0 |
| OpenThesaurus | 德语同义词 | CC BY-SA 4.0 |
| LanguageTool public API | 写作语法检查 | service terms of languagetool.org |
| MyMemory | 免 Key 机器翻译 | service terms of translated.net |
| DeepL, 百度翻译 / Baidu Translate | 机器翻译（用户自带 Key） | 各服务条款 / provider terms |

## 本地 AI 模型 / Local AI models (`catalog/models.json`)

| 模型 Model | 许可证 Licence | 来源 Source |
|---|---|---|
| Qwen3.5 0.8B / 2B / 4B / 9B (GGUF Q4_0) | Apache-2.0 | Qwen team; GGUF by ggml-org / unsloth |
| Gemma 4 E2B / E4B (GGUF Q4_0) | Apache-2.0 | Google DeepMind; GGUF by ggml-org / unsloth |

## 离线语音模型 / Offline TTS voices (`core/speech/.../tts-voices.json`)

运行时 / runtime: [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) 2.0.4 (Apache-2.0). 模型下载自 sherpa-onnx 的 `tts-models` Release。

| 模型 Model | 语言 Languages | 许可证 Licence |
|---|---|---|
| Supertonic 3 (int8) | 31 languages (en de fr es it ru pt nl pl tr ja ko ar vi …) | OpenRAIL-M (model, use-based restrictions) / MIT (code) — Supertone |
| Kokoro 1.0 / 1.1 multi-lang, Kokoro 0.19 English (int8) | zh, en | Apache-2.0 (hexgrad/Kokoro-82M) |
| KittenTTS nano 0.8 (int8) | en | Apache-2.0 |
| Piper en_US lessac | en | **non-commercial** (Blizzard 2013 Lessac dataset licence) |
| Piper en_US amy | en | **non-commercial** assumed (mimic3-voices dataset, licence not stated upstream) |
| Piper zh_CN xiao_ya | zh | **non-commercial** (Data-Baker corpus) |
| MMS-TTS Thai | th | **CC-BY-NC-4.0** (facebook/mms-tts) |
| `lexicon-en-us.txt` | en | from sherpa-onnx `tts-models` |

界面上每个音色都显示许可证，仅限非商业使用的会单独标注。

The licence of each voice is shown in the app; voices whose data is non-commercial only are flagged.

每个文件都有 sha256，下载后校验，任何镜像都无法替换内容。

Every file has a SHA-256 that is checked after download, so no mirror can substitute content.
