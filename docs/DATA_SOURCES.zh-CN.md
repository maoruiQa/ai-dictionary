# 数据来源与许可证

[English](DATA_SOURCES.md) | **简体中文**

AI 词典的释义全部来自下列公开数据。每个词库包的 `meta` 表里都记录了来源、许可证和署名，应用内「关于与数据来源」页面会列出已安装的包。

## 离线词库包

| 包 | 数据 | 许可证 | 署名 |
|---|---|---|---|
| `<src>-<gloss>.wiktionary` (65) | Wiktionary (多语言版本), extracted by [wiktextract](https://github.com/tatuylonen/wiktextract) / [kaikki.org](https://kaikki.org) | CC BY-SA 4.0 & GFDL | Wiktionary contributors; Tatu Ylonen, *Wiktextract: Wiktionary as Machine-Readable Structured Data*, LREC 2022 |
| `de-en.freedict` | [FreeDict](https://freedict.org) deu-eng | GPL-3.0-or-later | FreeDict; Einhard Leichtfuß |
| `es-de.freedict` | FreeDict spa-deu | CC BY-SA 1.2 | FreeDict; Sebastian Humenda |
| `ja-de.freedict` | FreeDict jpn-deu | CC BY-SA 3.0 | FreeDict; Denis Arnaud |
| `en-zh.ecdict` | [ECDICT](https://github.com/skywind3000/ECDICT) | MIT | skywind3000 and contributors |
| `zh-en.cedict` | [CC-CEDICT](https://www.mdbg.net/chinese/dictionary?page=cc-cedict) | CC BY-SA 4.0 | MDBG and CC-CEDICT contributors |
| `ja-{de,en,es,fr,nl,ru}.jmdict` | [JMdict](https://www.edrdg.org/jmdict/j_jmdict.html) | CC BY-SA 4.0 | Electronic Dictionary Research and Development Group (EDRDG) |
| `sent-<lang>.tatoeba` (16) | [Tatoeba](https://tatoeba.org) sentences and links | CC BY 2.0 FR | Tatoeba contributors |

词频排名: [wordfreq](https://github.com/rspeer/wordfreq) (data CC BY-SA 4.0).

包由 `tools/packbuilder` 从原始数据可重复构建：`python -m packbuilder.build --out out`。

## 在线来源（仅在可达且启用时使用）

| 服务 | 用途 | 许可证 / 条款 |
|---|---|---|
| Wiktionary REST API, Wikipedia REST API | 在线释义、百科摘要 | CC BY-SA 4.0; Wikimedia API etiquette (descriptive User-Agent, no personal data) |
| Tatoeba API v1 | 在线例句 | CC BY 2.0 FR |
| Free Dictionary API (dictionaryapi.dev) | 英语释义与录音 | CC BY-SA 3.0 |
| OpenThesaurus | 德语同义词 | CC BY-SA 4.0 |
| LanguageTool public API | 写作语法检查 | service terms of languagetool.org |
| MyMemory | 免 Key 机器翻译 | service terms of translated.net |
| DeepL, 百度翻译 / Baidu Translate | 机器翻译（用户自带 Key） | 各服务条款 |

## 本地 AI 模型 (`catalog/models.json`)

| 模型 | 许可证 | 来源 |
|---|---|---|
| Qwen3.5 0.8B / 2B / 4B / 9B (GGUF Q4_0) | Apache-2.0 | Qwen team; GGUF by ggml-org / unsloth |
| Gemma 4 E2B / E4B (GGUF Q4_0) | Apache-2.0 | Google DeepMind; GGUF by ggml-org / unsloth |

## 离线语音模型 (`core/speech/.../tts-voices.json`)

运行时: [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) 2.0.4 (Apache-2.0). 模型下载自 sherpa-onnx 的 `tts-models` Release。

| 模型 | 语言 | 许可证 |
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

每个文件都有 sha256，下载后校验，任何镜像都无法替换内容。
