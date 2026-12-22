# AI Dictionary

**English** | [简体中文](README.zh-CN.md)

An Android multilingual dictionary. Look up words between **any pair of languages** (German↔English, German↔Chinese, French↔Japanese, …). Definitions come from **open, authoritative dictionaries**; AI only explains and chooses, and everything it adds is checked against those sources.

## Download

Get the APK from [Releases](https://github.com/maoruiQa/ai-dictionary/releases/latest) (Android 10 or newer). Dictionaries, AI models and voices are downloaded inside the app.

## Core principle

- **Facts**: everything on the lookup page comes straight from dictionary data (Wiktionary, FreeDict, ECDICT, CC-CEDICT, Tatoeba, …), with source and licence shown.
- **AI** (on demand): the model receives numbered entries (S1…Sn) and candidate translations (T1…Tn) and may only cite those numbers. Local models are constrained to the candidate set with llama.cpp **GBNF grammars**. Cloud output is checked item by item: ✓ matches the dictionaries, ✦ AI-written example (verified to use a form of the word), ⚠ translation not found in any dictionary.

## Any-to-any translation

A query (word, source language, target language) is answered in this order: lemmatisation → direct bilingual dictionary → reverse lookup → Wiktionary translation tables → **pivot through English** (e.g. `Kind → child → 아이`). Every candidate carries its full provenance chain, which you can open in the UI.

## AI models

- **Local** (llama.cpp, offline): Qwen3.5 0.8B–9B or Gemma 4 E2B/E4B (all Apache-2.0), recommended from your phone's RAM, CPU features (dotprod / i8mm) and storage. Downloads are SHA-256 verified, with mirrors for mainland China.
- **Cloud** (your own key, any number of profiles): choose the **protocol** (OpenAI Chat Completions compatible, Anthropic Messages, Google Gemini), **base URL**, **key** and **model**, plus optional auth and extra headers. Templates are included for OpenAI, Anthropic, Gemini, DeepSeek, Qwen, Kimi, Zhipu, SiliconFlow, OpenRouter, Mistral, Ollama and LM Studio. Keys are encrypted with the Android Keystore; plain HTTP is allowed only to local addresses.

## Pronunciation and read-aloud

- **Human recordings** first (Wikimedia Commons).
- **Offline TTS** ([sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx)): voices are recommended for your phone and languages. Supertonic 3 (31 languages), Kokoro (Chinese + English), KittenTTS / Piper (small English voices), Piper Chinese, MMS Thai. Some voices are non-commercial only and are flagged in the app.
- **System TTS** and **online TTS APIs** (your own key): OpenAI-compatible `/audio/speech`, Azure AI Speech, Google Cloud TTS, ElevenLabs, or any URL template that returns audio.
- Engine order is selectable; if one engine cannot read a language, the next is used.

## Features

Lookup with suggestions, fuzzy matching, wildcards, full-text reverse search and lemmatisation; conjugation and declension tables; examples; sentence translation (MyMemory / DeepL / Baidu / AI) with word-by-word lookup; text-selection menu and share target; word books with stars and CSV export; FSRS-6 spaced repetition (cards / spelling) and statistics; sync to your private GitHub repository; dark mode; English and Chinese UI. **Android 10–17** (API 29–37), 16 KB page aligned.

## Build

```bash
git clone --recurse-submodules https://github.com/maoruiQa/ai-dictionary
# JDK 21+, Android SDK platform 37.2, NDK 28.2.13676358, CMake 3.31.6
# The sherpa-onnx AAR is downloaded from GitHub Releases; on a slow network
# put it in third_party/sherpa-onnx/v2.0.4/ first.
./gradlew :app:assembleDebug
scripts/check_16kb.sh app/build/outputs/apk/debug/app-debug.apk
```

Building dictionary packs (needs the raw data, see `tools/packbuilder/packbuilder/build.py`):

```bash
cd tools/packbuilder && python3 -m venv .venv && .venv/bin/pip install -r requirements.txt
.venv/bin/python -m packbuilder.build --out out
.venv/bin/python -m packbuilder.build --index --mirror https://github.com/<you>/<repo>/releases/download/packs-v1/
```

## Modules

| Module | Contents |
|---|---|
| `core:model` | Shared data model (Entry, Sense, Translation, languages) |
| `core:dict` | Pack reader (SQLite + FTS5 trigram), lookup engine, pivot translation |
| `core:ai` | Model catalog, device recommendation, cloud engines, grounding, GBNF, output validation |
| `core:speech` | Offline voice catalog and recommendation, extraction, online TTS client |
| `core:llama` | llama.cpp (submodule) + JNI bridge |
| `core:online` | Online dictionaries, examples, translation, LanguageTool, network probing |
| `core:srs` | FSRS-6 scheduling |
| `core:sync` | GitHub sync |
| `core:database` | Room: history, word books, cards, reviews, notes |
| `app` | Jetpack Compose UI |
| `tools/packbuilder` | Python: builds dictionary packs from open data |

## Licence

Code: GPL-3.0 (see `LICENSE`). Data and model licences: [`docs/DATA_SOURCES.md`](docs/DATA_SOURCES.md).
