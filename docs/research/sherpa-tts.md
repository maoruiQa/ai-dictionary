# sherpa-onnx offline TTS on Android - research notes

Researched 2026-12-21 against live sources (GitHub REST API, raw repo files at tag `v2.0.4`, k2-fsa docs source, HuggingFace API).
Anything marked **unverified** could not be confirmed from this machine.

## 0. Things that change the plan (read first)

1. **espeak-ng and piper-phonemize were removed from sherpa-onnx in v2.0.0** (2026-10-23, PR #4055). `dataDir`/`dictDir` in all Kotlin configs are now *deprecated/ignored*; `OfflineTtsVitsModelConfig.dataDir` only logs a warning. Every model archive in `tts-models` still ships an `espeak-ng-data/` folder - **do not extract/keep it** (saves ~7-9 MB per model).
   Text front-ends that remain in sherpa-onnx 2.0.4:
   - **none**: Supertonic 3 (raw text), MMS (character tokens);
   - **lexicon**: set `lexicon = "lexicon-xx.txt"` - English (`lexicon-en-us.txt`, separate 6.3 MB asset) for Piper-en / Kitten / Kokoro-en, `lexicon-vi.txt` for Piper-vi, bundled lexicons for zh models and Kokoro multi-lang;
   - **external phonemizer**: every other Piper voice (de, es, fr, it, ru, pt, nl, pl, tr, ar ...) needs text -> phoneme codepoints computed *outside* sherpa and passed through `GenerationConfig.phonemeCodepoints` (text = ""). Upstream's phonemizer is `csukuangfj/piper-phonemize` (GPL-3.0, so licence-compatible with this app) and has an Android AAR, see section 1.4. It adds ~12.7 MB (mostly espeak-ng-data) and one more JNI lib.
2. **Recommended minimal setup**: `sherpa-onnx-2.0.4.aar` + **Supertonic 3 int8 (128.8 MB, 31 languages)** covers en, de, es, fr, it, ru, pt, nl, pl, tr, ja, ko, ar, vi with **no phonemizer**. Add **Kokoro multi-lang (zh+en)** for Chinese (Apache-2.0) and **MMS-tha** for Thai (non-commercial). Piper voices (21 MB each) are an optional "small download" tier and need piper-phonemize for most languages.
3. **Japanese has exactly one offline model: Supertonic 3.** Korean: Supertonic 3 (a mimic3 `ko_KO-kss_low` exists in the release but is KSS = non-commercial and was not checked for a front-end; not recommended).
4. **Chinese**: the Baker-trained models (matcha-icefall-zh-baker, piper zh_CN xiao_ya/chaowen) are **non-commercial**; Kokoro zh voices are Apache-2.0.
5. Licence flags in this catalog: **non-commercial** = matcha-zh-baker, piper-zh xiao_ya, MMS (th), piper tr_TR dfki. Supertonic model = OpenRAIL-M (use-based restrictions, not NC).
6. The release is 652 assets; ModelScope mirrors could **not** be checked (modelscope.cn is unreachable/timing out from this VPS) - see section 2.4.

## 1. Android integration

### 1.1 Release
- Latest stable: **v2.0.4**, published **2026-12-09T09:38:11Z** (`prerelease=false`), https://github.com/k2-fsa/sherpa-onnx/releases/tag/v2.0.4

### 1.2 Ways to consume it (all verified via API / byte-range reads)

| What | URL | Size (bytes) | sha256 (GitHub digest) |
|---|---|---|---|
| **`sherpa-onnx-2.0.4.aar`** (recommended; Kotlin classes + 4 ABIs) | https://github.com/k2-fsa/sherpa-onnx/releases/download/v2.0.4/sherpa-onnx-2.0.4.aar | 58117176 | `1a0408dd0b315e20c2f7a340476c56e5581e923f44e0dc38e9f7750640905efc` |
| `sherpa-onnx-static-link-onnxruntime-2.0.4.aar` (onnxruntime linked statically: one `libsherpa-onnx-jni.so` per ABI, arm64 26.5 MB uncompressed) | https://github.com/k2-fsa/sherpa-onnx/releases/download/v2.0.4/sherpa-onnx-static-link-onnxruntime-2.0.4.aar | 42076452 | `0a8a733aeec4da28f0a22375606ee1c7d8b9c7125babd707a9a0d4e3a3975087` |
| `sherpa-onnx-v2.0.4-android.tar.bz2` (raw `jniLibs/{arm64-v8a,armeabi-v7a,x86,x86_64}/`) | https://github.com/k2-fsa/sherpa-onnx/releases/download/v2.0.4/sherpa-onnx-v2.0.4-android.tar.bz2 | 53205675 | `f173fd0253aba5a2258816a72dc2789e34f9a7ac27d29994e347adb9bdfe7305` |
| `sherpa-onnx-v2.0.4-android-static-link-onnxruntime.tar.bz2` | https://github.com/k2-fsa/sherpa-onnx/releases/download/v2.0.4/sherpa-onnx-v2.0.4-android-static-link-onnxruntime.tar.bz2 | 38007270 | `f2959b88ede92654116c19da10b0acc25022bbe399c289c257e080be3b15d77b` |

Not usable for this app: `*-rknn.aar`, `*-termux-*` tarballs.

- **Maven Central: none.** Searched `search.maven.org` (g:com.k2fsa*, a:sherpa*, "sherpa-onnx"); only a third-party `com.bihe0832.android:lib-sherpa-onnx` (6.25.21, 2025) exists - not official. `repo1.maven.org/maven2/com/k2fsa` and `.../com/github/k2-fsa` are 404.
- **JitPack: exists but is useless for Android.** `com.github.k2-fsa:sherpa-onnx:v2.0.4` resolves to the *desktop JVM* jar (`sherpa-onnx-jvm` + `native-lib-linux-aarch64`), no Android AAR. Use the release AAR (drop in `app/libs/` or a `flatDir`/file repository; `implementation(files("libs/sherpa-onnx-2.0.4.aar"))`).
- The repo's `android/SherpaOnnxAar/` module (minSdk 21, namespace `com.k2fsa.sherpa.onnx`) builds that AAR from the jniLibs tarball - no extra build is needed to use the published AAR. Its `proguard.txt`/consumer rules are **empty** -> add `-keep class com.k2fsa.sherpa.onnx.** { *; }` yourself, because the JNI reads/writes the Kotlin fields/classes by name (my recommendation; not tested).

### 1.3 Contents of `sherpa-onnx-2.0.4.aar` (zip central directory read via HTTP Range)
- `classes.jar` (263 KB) **already contains the whole Kotlin API** incl. `com/k2fsa/sherpa/onnx/{OfflineTts, OfflineTtsConfig, OfflineTtsModelConfig, OfflineTtsVitsModelConfig, OfflineTtsMatchaModelConfig, OfflineTtsKokoroModelConfig, OfflineTtsKittenModelConfig, OfflineTtsZipVoiceModelConfig, OfflineTtsPocketModelConfig, OfflineTtsSupertonicModelConfig, GenerationConfig, GeneratedAudio, TtsKt}` (140 classes total) -> **no .kt file needs to be copied into the app.** (Source of truth if you want to read/vendor it: `android/SherpaOnnxAar/sherpa_onnx/src/main/java/com/k2fsa/sherpa/onnx/Tts.kt` or `sherpa-onnx/kotlin-api/Tts.kt`, identical API.)
- ABIs: `arm64-v8a`, `armeabi-v7a`, `x86`, `x86_64`. Per ABI: `libonnxruntime.so` (arm64 22.2 MB / x86_64 25.6 MB uncompressed), `libsherpa-onnx-jni.so` (7.0 / 7.5 MB), `libsherpa-onnx-c-api.so`, `libsherpa-onnx-cxx-api.so`. You only need `arm64-v8a` + `x86_64`: use `ndk { abiFilters += listOf("arm64-v8a","x86_64") }` (or `packaging.jniLibs` excludes) to drop the other two.
- **16 KB page alignment: verified.** I read the ELF program headers of all 8 `.so` files for arm64-v8a and x86_64 in both AARs (regular and static-link): every `PT_LOAD` has `p_align = 0x4000`. Source confirms: root `CMakeLists.txt` adds `-Wl,-z,max-page-size=16384` to `CMAKE_SHARED_LINKER_FLAGS`. (Issue #3291 "Update bundled ONNX Runtime ... 16KB page alignment" is closed.) Remaining caveat for the APK: the .so files must also be *stored uncompressed + 16 KB zip-aligned* in the APK, i.e. AGP >= 8.5.1 with `useLegacyPackaging = false` (default for minSdk >= 23, but your minSdk is 29, so default is fine). Runtime check on a 16 KB emulator image still needs to be done.
- JNI library name: `System.loadLibrary("sherpa-onnx-jni")` (done in `OfflineTts.Companion`; it pulls in `libonnxruntime.so` as a dependency automatically).
- **Package that must be kept: `com.k2fsa.sherpa.onnx`** (JNI symbols are `Java_com_k2fsa_sherpa_onnx_OfflineTts_*`). If you vendor Tts.kt instead of the AAR classes, keep that package.
- AAR minSdk 21; built with compileSdk 34, `jvmTarget 1.8`. Version of APIs relevant to us: `OfflineTts.lang()` and `GenerationConfig` are new in 2.x.

### 1.4 Optional phonemizer (needed only for Piper voices other than en/zh/vi)
`csukuangfj/piper-phonemize` release **v1.6.1** (2026-11-21), GPL-3.0:
- `piper-phonemize-1.6.1.aar` 12741829 bytes, sha256 `e8cf1b31c85a199f3258144bc5c4c23b1ce942c3e5ed7fea7dd0d4227980e285`, https://github.com/csukuangfj/piper-phonemize/releases/download/v1.6.1/piper-phonemize-1.6.1.aar
- ABIs: arm64-v8a + x86_64 only; both `libpiper-phonemize-jni.so` verified 16 KB aligned (`0x4000`). Contains `assets/espeak-ng-data/` (392 entries).
- Kotlin package `com.github.csukuangfj.piper.phonemize`; JNI lib `piper-phonemize-jni`. Android API (from `kotlin-api/PiperPhonemize.kt`): `piperPhonemizeInitialize(context: Context): Int` (extracts assets to internal storage), `piperPhonemizeText(text: String, voice: String = "en-us"): PiperPhonemizeResult?` with `numSentences`, `getPhonemes(i): IntArray`, `close()`. The espeak voice name comes from `OfflineTts.lang()` (model metadata). Note: the sherpa JVM examples call `PiperPhonemize.text(...)`, the Android AAR exposes the top-level functions above instead.
- Not verified: end-to-end Piper-de/fr/... synthesis on a device.

### 1.5 Kotlin TTS API (verbatim from `sherpa-onnx/kotlin-api/Tts.kt` @ v2.0.4, 500 lines)
Notes: `dataDir`/`dictDir` are inert. `OfflineTts` has **no** `sampleRate` property: it is the *method* `sampleRate()`. `release()` calls `finalize()`; `free()` frees early and `allocate()` re-creates. The model files must be real file paths (`assetManager = null` -> `newFromFile`), or pass an `AssetManager` to read from APK assets.

```kotlin
// Copyright (c)  2023  Xiaomi Corporation
package com.k2fsa.sherpa.onnx

import android.content.res.AssetManager

data class OfflineTtsVitsModelConfig(
    var model: String = "",
    var lexicon: String = "",
    var tokens: String = "",
    var dataDir: String = "",  // deprecated, ignored; use lexicon or phonemeCodepoints
    var dictDir: String = "", // unused
    var noiseScale: Float = 0.667f,
    var noiseScaleW: Float = 0.8f,
    var lengthScale: Float = 1.0f,
)

data class OfflineTtsMatchaModelConfig(
    var acousticModel: String = "",
    var vocoder: String = "",
    var lexicon: String = "",
    var tokens: String = "",
    var dataDir: String = "",  // deprecated, ignored; use lexicon or phonemeCodepoints
    var dictDir: String = "", // unused
    var noiseScale: Float = 1.0f,
    var lengthScale: Float = 1.0f,
)

data class OfflineTtsKokoroModelConfig(
    var model: String = "",
    var voices: String = "",
    var tokens: String = "",
    var dataDir: String = "",  // deprecated, ignored; use lexicon or phonemeCodepoints
    var lexicon: String = "",
    var lang: String = "",
    var dictDir: String = "", // unused
    var lengthScale: Float = 1.0f,
)

data class OfflineTtsZipVoiceModelConfig(
    var tokens: String = "",
    var encoder: String = "",
    var decoder: String = "",
    var vocoder: String = "",
    var dataDir: String = "",  // deprecated, ignored; use lexicon or phonemeCodepoints
    var lexicon: String = "",
    var featScale: Float = 0.1f,
    var tShift: Float = 0.5f,
    var targetRms: Float = 0.1f,
    var guidanceScale: Float = 1.0f,
)

data class OfflineTtsKittenModelConfig(
    var model: String = "",
    var voices: String = "",
    var tokens: String = "",
    var dataDir: String = "",  // deprecated, ignored; use lexicon or phonemeCodepoints
    var lengthScale: Float = 1.0f,
    var lexicon: String = "",
)

/**
 * Configuration for Pocket TTS models.
 *
 * See https://k2-fsa.github.io/sherpa/onnx/tts/pocket/index.html for details.
 *
 * @property lmFlow Path to the LM flow model (.onnx)
 * @property lmMain Path to the LM main model (.onnx)
 * @property encoder Path to the encoder model (.onnx)
 * @property decoder Path to the decoder model (.onnx)
 * @property textConditioner Path to the text conditioner model (.onnx)
 * @property vocabJson Path to vocabulary JSON file
 * @property tokenScoresJson Path to token scores JSON file
 */
data class OfflineTtsPocketModelConfig(
  var lmFlow: String = "",
  var lmMain: String = "",
  var encoder: String = "",
  var decoder: String = "",
  var textConditioner: String = "",
  var vocabJson: String = "",
  var tokenScoresJson: String = "",
  var voiceEmbeddingCacheCapacity: Int = 50,
)

data class OfflineTtsSupertonicModelConfig(
  var durationPredictor: String = "",
  var textEncoder: String = "",
  var vectorEstimator: String = "",
  var vocoder: String = "",
  var ttsJson: String = "",
  var unicodeIndexer: String = "",
  var voiceStyle: String = "",
)

data class OfflineTtsModelConfig(
    var vits: OfflineTtsVitsModelConfig = OfflineTtsVitsModelConfig(),
    var matcha: OfflineTtsMatchaModelConfig = OfflineTtsMatchaModelConfig(),
    var kokoro: OfflineTtsKokoroModelConfig = OfflineTtsKokoroModelConfig(),
    var zipvoice: OfflineTtsZipVoiceModelConfig = OfflineTtsZipVoiceModelConfig(),
    var kitten: OfflineTtsKittenModelConfig = OfflineTtsKittenModelConfig(),
    var pocket: OfflineTtsPocketModelConfig = OfflineTtsPocketModelConfig(),
    var supertonic: OfflineTtsSupertonicModelConfig = OfflineTtsSupertonicModelConfig(),

    var numThreads: Int = 1,
    var debug: Boolean = false,
    var provider: String = "cpu",
)

data class OfflineTtsConfig(
    var model: OfflineTtsModelConfig = OfflineTtsModelConfig(),
    var ruleFsts: String = "",
    var ruleFars: String = "",
    var maxNumSentences: Int = 1,
    var silenceScale: Float = 0.2f,
)

class GeneratedAudio(
    val samples: FloatArray,
    val sampleRate: Int,
) {
    fun save(filename: String) =
        saveImpl(filename = filename, samples = samples, sampleRate = sampleRate)

    private external fun saveImpl(
        filename: String,
        samples: FloatArray,
        sampleRate: Int
    ): Boolean
}

data class GenerationConfig(
    var silenceScale: Float = 0.2f,
    var speed: Float = 1.0f,
    var sid: Int = 0,
    var referenceAudio: FloatArray? = null,
    var referenceSampleRate: Int = 0,
    var referenceText: String? = null,
    var numSteps: Int = 5,
    var extra: Map<String, String>? = null,
    // Pre-phonemized input as Unicode codepoints. One inner array per
    // sentence. When set, it is used in place of the text argument.
    // Mutually exclusive with tokens.
    var phonemeCodepoints: Array<IntArray>? = null,
    // Pre-tokenized input, e.g. Chinese pinyin like "zhong1". One inner array
    // per sentence. Mutually exclusive with phonemeCodepoints.
    var tokens: Array<Array<String>>? = null
)

class OfflineTts(
    assetManager: AssetManager? = null,
    var config: OfflineTtsConfig,
) {
    fun sampleRate(): Int
    fun numSpeakers(): Int
    fun lang(): String                       // e.g. "en-us"; "" if model has no language metadata
    fun generate(text: String, sid: Int = 0, speed: Float = 1.0f): GeneratedAudio
    fun generateWithCallback(text: String, sid: Int = 0, speed: Float = 1.0f,
                             callback: (samples: FloatArray) -> Int): GeneratedAudio   // return 1 = continue, 0 = stop
    fun generateWithConfig(text: String, config: GenerationConfig): GeneratedAudio
    fun generateWithConfigAndCallback(text: String, config: GenerationConfig,
                             callback: (samples: FloatArray) -> Int): GeneratedAudio
    fun allocate(assetManager: AssetManager? = null)
    fun free()
    fun release()                            // == finalize(); frees native object
    companion object { init { System.loadLibrary("sherpa-onnx-jni") } }
}

// helper in the same file (builds OfflineTtsConfig for vits/matcha/kokoro/kitten/supertonic/zipvoice/pocket;
// prefixes "$modelDir/" to model/tokens/voices/lexicon (bare names)):
fun getOfflineTtsConfig(modelDir: String, modelName: String = "", acousticModelName: String = "",
    vocoder: String = "", voices: String = "", lexicon: String = "", dataDir: String = "", dictDir: String = "",
    ruleFsts: String = "", ruleFars: String = "", numThreads: Int? = null, isKitten: Boolean = false,
    isSupertonic: Boolean = false, durationPredictor: String = "", textEncoder: String = "",
    vectorEstimator: String = "", supertonicVocoder: String = "", ttsJson: String = "",
    unicodeIndexer: String = "", voiceStyle: String = "", /* + zipvoice / pocket params */): OfflineTtsConfig
```
(`GeneratedAudio.samples` are mono float PCM in [-1, 1] at `.sampleRate`.) Per-model usage in Kotlin, as in the official examples:
- Supertonic: `OfflineTtsConfig(model = OfflineTtsModelConfig(supertonic = OfflineTtsSupertonicModelConfig(...7 paths...), numThreads = 2))`, then `generateWithConfig(text, GenerationConfig(sid = 0, speed = 1.0f, numSteps = 5..8, extra = mapOf("lang" to "de")))` (`kotlin-api-examples/test_supertonic_tts.kt`). `lang` is one of: en ko ja ar bg cs da de el es et fi fr hi hr hu id it lt lv nl pl pt ro ru sk sl sv tr uk vi, plus `na` (language agnostic) - from `offline-tts-supertonic-impl.cc`.
- Kokoro zh+en: `kokoro = OfflineTtsKokoroModelConfig(model, voices, tokens, lexicon = "<dir>/lexicon-us-en.txt,<dir>/lexicon-zh.txt")`; the `lang` field is deprecated/ignored.
- Matcha: `matcha = OfflineTtsMatchaModelConfig(acousticModel, vocoder, tokens, lexicon)`, `ruleFsts = "phone.fst,date.fst,number.fst"` (comma separated absolute paths).
- Piper with lexicon: `vits = OfflineTtsVitsModelConfig(model, tokens, lexicon)`. Piper with phonemizer: no lexicon, `GenerationConfig(phonemeCodepoints = Array(r.numSentences) { r.getPhonemes(it) })`, `generateWithConfig("", cfg)`.

## 2. Model catalog (release `tts-models`, 652 assets, last updated 2026-12-21)

All URLs: `https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/<file>`. sizes/digests below come from the GitHub API unless noted. **Tarballs are `.tar.bz2` - the app needs a bz2+tar extractor** (e.g. Apache commons-compress `BZip2CompressorInputStream`), extract only the files listed in `files`, skip `espeak-ng-data/`, `dict/`, `*.json`, `LICENSE`/`README`.

### 2.1 Recommended picks per language

| Lang | Small / fast | Higher quality | Notes |
|---|---|---|---|
| zh | `piper-zh_CN-xiao_ya-medium-int8` 14 MB (**NC**) | `kokoro-int8-multi-lang-v1_1` 147 MB (Apache-2.0; sid 3 f / 58 m), `kokoro-int8-multi-lang-v1_0` 132 MB (sid 47 xiaoxiao) | `matcha-icefall-zh-baker` (+54 MB vocoder, **NC**) is a middle option |
| en | `piper-en_US-amy-low-int8` 21 MB (16 kHz), `kitten-nano-en-v0_8-int8` 31 MB | `kokoro-int8-en-v0_19` 103 MB (sid 1 af_bella), `kokoro-int8-multi-lang-v1_0` (sid 3 af_heart), `supertonic-3-int8` | all lexicon-based except Supertonic |
| de | `piper-de_DE-thorsten-medium-int8` 21 MB (CC0, phonemizer) | `supertonic-3-int8` (no phonemizer) | |
| es | `piper-es_ES-davefx-medium-int8` 21 MB (CC0, phonemizer) | `supertonic-3-int8` | |
| fr | `piper-fr_FR-siwis-medium-int8` 21 MB (CC-BY, phonemizer) | `supertonic-3-int8` | |
| ja | - | `supertonic-3-int8` (**only option**) | kokoro `jf_*` voices not supported (docs: zh+en only) |
| ko | - | `supertonic-3-int8` | mimic3 `ko_KO-kss_low` = NC, not evaluated |
| it ru pt nl pl tr ar vi | Piper medium 21 MB each (see JSON; it/ru/pt/pl/nl/ar need phonemizer, vi works with lexicon; tr is NC) | `supertonic-3-int8` | `nabra-82m-arabic-int8` (Apache-2.0) is unverified without phonemizer |
| th | `mms-tha` 107 MB (**NC**, 16 kHz) | - | **only** offline Thai model; Supertonic does not support th |

No language in the requested list lacks an offline model. Nl: Piper nl_NL-pim/alex/ronnie/miro/dii + nl_BE-nathalie exist; `pim` is in the JSON (no HF mirror found for it, licence unverified, archive listing not taken - file name follows the verified `<voice>.onnx` pattern).

### 2.2 Performance hints (all from sherpa docs `rtf` page; Raspberry Pi 4 Model B, 1 thread, fp32 originals; lower = faster)
piper en_US-lessac-medium **0.774**; piper glados 0.812; libritts_r 0.790; matcha-icefall-zh-baker **0.892**; matcha-icefall-en_US-ljspeech 0.941; vits-icefall-zh-aishell3 0.365; vits-zh-ll 4.28; **melo-tts-zh_en 6.73**; kokoro-en-v0_19 **6.63**; kokoro-multi-lang-v1_0 **7.64** (fp32 310 MB). With 4 threads these are 0.357 / 0.391 / 2.5 / 2.8 / 3.2. A modern arm64 phone is several times faster than a Pi 4 (not measured here). Int8 Kokoro and Supertonic have **no published RTF** in the docs; `relCost` values in the JSON are *my estimates* anchored on the Pi numbers (Piper-low = 1, medium ~= 2) and must be re-measured on the AVDs/devices. Parameter counts: Kokoro 82M, Nabra 82M (docs/cards); others not stated.

### 2.3 Required extra assets (not inside model archives)
| Asset | URL | Size | sha256 |
|---|---|---|---|
| `lexicon-en-us.txt` (English Piper/Kitten/Kokoro-en) | .../tts-models/lexicon-en-us.txt | 6305773 | `8b67ae549a465eee78f92ecb74644ad90c3c58ce65f19c68baf85878a10ef73a` |
| `lexicon-vi.txt` (Piper vi) | .../tts-models/lexicon-vi.txt | 403469 | `c9ba2697952d3bc68d3edb4faa83e6ba93d1d7ec799ee18db1c7b89d4163cddb` |
| `vietnamese-tn.tar.bz2` (-> `vietnamese-tn/vietnamese_tn.fst`, 2.97 MB, ruleFsts for vi) | .../tts-models/vietnamese-tn.tar.bz2 | 67428 | `64c95ca7fe1f1f2800bc0c03aac0c70e268f53f314ea00bc9bf6e74cf8361737` |
| `vocos-22khz-univ.onnx` (Matcha vocoder) | https://github.com/k2-fsa/sherpa-onnx/releases/download/vocoder-models/vocos-22khz-univ.onnx | 53884024 | `0574a135aa1db2de6e181050db2ec528496cacd4a4701fc5d7faf9f9804c0081` (computed by streaming; API has no digest) |
| `hifigan_v2.onnx` (alt. small vocoder, quality unverified) | .../vocoder-models/hifigan_v2.onnx | 3749714 | `a41d404cce7924493540238da5b30a4bc14b6ddaf1a37f3c79fa4f59548c19f0` (release checksum.txt, matches my stream hash method) |

Digest provenance: All but 81 of the `tts-models` assets (older uploads) carry an API `digest`; every asset in the JSON has one except where stated; `vits-mms-tha.tar.bz2` did not, so its sha256 was computed by streaming the download through `sha256sum` (nothing written to disk). Archive file lists were obtained by streaming each tarball through `tar tj` (also nothing stored) for: kokoro-int8-multi-lang v1_0/v1_1, kokoro-int8-en-v0_19, kitten-nano-en-v0_8-int8, supertonic-3, matcha-icefall-zh-baker, piper amy/lessac/thorsten/davefx/siwis/vais1000/paola/irina (int8), piper zh xiao_ya (int8), nabra, mms-tha, vits-melo-tts-zh_en. Other Piper voices follow the same `<voice>.onnx` + `tokens.txt` pattern.

Observed quirks: in `vits-melo-tts-zh_en.tar.bz2` the `model.int8.onnx` is a **133-byte stub** (use the 170 MB `model.onnx`); Melo is also very slow (RTF 6.7 on Pi) -> not recommended, not in the JSON. `vits-piper-*-int8` archives keep the plain `<voice>.onnx` name.

### 2.4 Mirrors
- **HuggingFace**: `csukuangfj/<archive-name>` or `csukuangfj2/<name>`; verified existing (HTTP 200 on the HF API): `csukuangfj2/sherpa-onnx-supertonic-3-tts-int8-2026-05-11` (flat files, no archive; upstream model `Supertone/supertonic-3`), `csukuangfj/kokoro-int8-multi-lang-v1_0`, `csukuangfj/kokoro-int8-multi-lang-v1_1`, `csukuangfj/kokoro-multi-lang-v1_0`, `csukuangfj/kokoro-multi-lang-v1_1`, `csukuangfj/kokoro-en-v0_19` (fp32; no int8-en repo found), `csukuangfj2/kitten-nano-en-v0_8-int8`, `csukuangfj/matcha-icefall-zh-baker`, `csukuangfj/vits-mms-tha`, `csukuangfj/nabra-82m-arabic-int8`, `csukuangfj2/vits-piper-zh_CN-xiao_ya-medium-int8`, `csukuangfj/vits-piper-{en_US-amy-low,en_US-lessac-medium,de_DE-thorsten-medium,es_ES-davefx-medium,fr_FR-siwis-medium,it_IT-paola-medium,ru_RU-irina-medium,pt_BR-faber-medium,pl_PL-gosia-medium,vi_VN-vais1000-medium,ar_JO-kareem-medium}` (fp32 originals, **not** the int8 archives; there the files are individual, e.g. `resolve/main/en_US-amy-low.onnx`), `csukuangfj/sherpa-onnx-vocoders`. HF returns 401 (= missing) for `vits-piper-nl_NL-pim-medium`/`alex-medium`. Files are plain HF repos: files are fetched individually (`https://huggingface.co/<repo>/resolve/main/<file>`), which also avoids the bz2 extraction, but you lose the GitHub sha256 (HF LFS gives its own sha256; not collected).
- **ModelScope**: README of piper-phonemize mentions `modelscope.cn/studios/csukuangfj/piper-phonemize`, and sherpa-onnx has historically mirrored models under `modelscope.cn/models/csukuangfj/<name>`, but **I could not verify any ModelScope model URL** - all modelscope.cn/.ai requests from this VPS time out. Test from the Windows machine (`curl -I https://modelscope.cn/models/csukuangfj/vits-piper-en_US-amy-low`) before relying on it. For China users a configurable mirror prefix (e.g. a GitHub proxy) is the safer design.

### 2.5 Licences summary
Kokoro: Apache-2.0. Kitten: Apache-2.0. Nabra: Apache-2.0. Supertonic 3: OpenRAIL-M (model) / MIT (code) - read use restrictions (Supertone/supertonic-3 LICENSE) and ship the notice. sherpa-onnx: Apache-2.0. piper-phonemize: GPL-3.0 (OK for a GPL-3.0 app, since espeak-ng is GPL-3 too). MMS: CC-BY-NC-4.0. Piper voices: per dataset (see JSON `license`); CC-BY ones (siwis, vais1000) need attribution; **tr_TR dfki is CC-BY-NC-SA**. Baker/BZNSYP-based zh models: non-commercial. If the app is GPL-3.0 and non-commercial/free, NC voices are legally possible but should be flagged in the UI; keep them out of the default set.

## 3. Catalog JSON
Extra (non-requested) fields: `frontend` (`none` | `lexicon` | `piper-phonemize`), `lexiconAsset`, `vocoderAsset`, `textNormAsset` (separate downloads, with url/size/sha256), `hfMirror`. `files` values are relative to `topDir` unless they say `EXTERNAL`. `defaultSpeaker` is keyed by language. `relCost`: estimated, Piper-low = 1.

```json
[
 {
  "id": "supertonic-3-int8",
  "name": "Supertonic 3 (int8, 31 languages)",
  "type": "supertonic",
  "langs": [
   "en",
   "ko",
   "ja",
   "ar",
   "bg",
   "cs",
   "da",
   "de",
   "el",
   "es",
   "et",
   "fi",
   "fr",
   "hi",
   "hr",
   "hu",
   "id",
   "it",
   "lt",
   "lv",
   "nl",
   "pl",
   "pt",
   "ro",
   "ru",
   "sk",
   "sl",
   "sv",
   "tr",
   "uk",
   "vi"
  ],
  "file": "sherpa-onnx-supertonic-3-tts-int8-2026-05-11.tar.bz2",
  "url": "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/sherpa-onnx-supertonic-3-tts-int8-2026-05-11.tar.bz2",
  "sizeBytes": 128774318,
  "sha256": "82fa96f91c4ef8abaae3a14a3f4153facf88bed821d1f7331cec2700f432c427",
  "sampleRate": 44100,
  "numSpeakers": 10,
  "defaultSpeaker": {
   "en": 0,
   "ko": 0,
   "ja": 0,
   "ar": 0,
   "bg": 0,
   "cs": 0,
   "da": 0,
   "de": 0,
   "el": 0,
   "es": 0,
   "et": 0,
   "fi": 0,
   "fr": 0,
   "hi": 0,
   "hr": 0,
   "hu": 0,
   "id": 0,
   "it": 0,
   "lt": 0,
   "lv": 0,
   "nl": 0,
   "pl": 0,
   "pt": 0,
   "ro": 0,
   "ru": 0,
   "sk": 0,
   "sl": 0,
   "sv": 0,
   "tr": 0,
   "uk": 0,
   "vi": 0
  },
  "files": {
   "durationPredictor": "duration_predictor.int8.onnx",
   "textEncoder": "text_encoder.int8.onnx",
   "vectorEstimator": "vector_estimator.int8.onnx",
   "vocoder": "vocoder.int8.onnx",
   "ttsJson": "tts.json",
   "unicodeIndexer": "unicode_indexer.bin",
   "voiceStyle": "voice.bin"
  },
  "topDir": "sherpa-onnx-supertonic-3-tts-int8-2026-05-11",
  "license": "Model: OpenRAIL-M (use restrictions, commercial use allowed); sample code MIT",
  "quality": "high",
  "relCost": 4,
  "frontend": "none",
  "hfMirror": "csukuangfj2/sherpa-onnx-supertonic-3-tts-int8-2026-05-11",
  "notes": "No phonemizer/lexicon needed (raw text via unicode_indexer). Language is chosen per call: GenerationConfig(extra=mapOf(\"lang\" to \"de\"), sid=0..9, numSteps=5..8, speed). No zh and no th. sampleRate 44100 comes from tts.json (ae.sample_rate); the docs page table says 24000 - always trust tts.sampleRate() at runtime. Speaker gender mapping of sid 0-9 NOT verified (upstream voices are M1-M5/F1-F5). relCost is a guess; no RTF published in sherpa docs."
 },
 {
  "id": "kokoro-int8-multi-lang-v1_1",
  "name": "Kokoro 1.1 zh+en (int8)",
  "type": "kokoro",
  "langs": [
   "zh",
   "en"
  ],
  "file": "kokoro-int8-multi-lang-v1_1.tar.bz2",
  "url": "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/kokoro-int8-multi-lang-v1_1.tar.bz2",
  "sizeBytes": 147052523,
  "sha256": "259c9c8bc906d6078e4e0570421885dabb68b539c2f970fcbb890a58eeaf3e9c",
  "sampleRate": 24000,
  "numSpeakers": 103,
  "defaultSpeaker": {
   "zh": 3,
   "en": 0
  },
  "files": {
   "model": "model.int8.onnx",
   "tokens": "tokens.txt",
   "voices": "voices.bin",
   "lexicon": "lexicon-us-en.txt,lexicon-zh.txt",
   "ruleFsts": "date-zh.fst,number-zh.fst,phone-zh.fst"
  },
  "topDir": "kokoro-int8-multi-lang-v1_1",
  "license": "Apache-2.0 (hexgrad/Kokoro-82M-v1.1-zh)",
  "quality": "high",
  "relCost": 18,
  "frontend": "lexicon",
  "hfMirror": "csukuangfj/kokoro-int8-multi-lang-v1_1",
  "notes": "sid 0=af_maple, 1=af_sol, 2=bf_vale (only 3 English voices), 3-57=zf_001..zf_100 (Chinese female), 58-102=zm_* (Chinese male). Lexicon list is comma separated and is passed in OfflineTtsKokoroModelConfig.lexicon. ruleFsts are optional zh text normalisation (number/date/phone); the official Kotlin/Python examples do not set them for kokoro. The archive also contains dict/ (jieba), espeak-ng-data/ (both ignored by sherpa-onnx >= 2.0.0) and lexicon-gb-en.txt (British lexicon). Doc RTF (Pi 4, 1 thread) only exists for the fp32 v1_0: 7.6."
 },
 {
  "id": "kokoro-int8-multi-lang-v1_0",
  "name": "Kokoro 1.0 zh+en (int8)",
  "type": "kokoro",
  "langs": [
   "zh",
   "en"
  ],
  "file": "kokoro-int8-multi-lang-v1_0.tar.bz2",
  "url": "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/kokoro-int8-multi-lang-v1_0.tar.bz2",
  "sizeBytes": 132353410,
  "sha256": "72c347230107ef8a31098ec4d468a605244beef5f1ed00db97efa13518800653",
  "sampleRate": 24000,
  "numSpeakers": 53,
  "defaultSpeaker": {
   "zh": 47,
   "en": 3
  },
  "files": {
   "model": "model.int8.onnx",
   "tokens": "tokens.txt",
   "voices": "voices.bin",
   "lexicon": "lexicon-us-en.txt,lexicon-zh.txt",
   "ruleFsts": "date-zh.fst,number-zh.fst,phone-zh.fst"
  },
  "topDir": "kokoro-int8-multi-lang-v1_0",
  "license": "Apache-2.0 (hexgrad/Kokoro-82M)",
  "quality": "high",
  "relCost": 18,
  "frontend": "lexicon",
  "hfMirror": "csukuangfj/kokoro-int8-multi-lang-v1_0",
  "notes": "Better English voices than v1_1 (11 en-US/en-GB voices). sid: 3=af_heart (en female default), 2=af_bella, 11=am_adam, 20=bf_alice, 45-48=zf_xiaobei/xiaoni/xiaoxiao/xiaoyi (zh female; default 47 xiaoxiao), 49-52=zm_yunjian/yunxi/yunxia/yunyang. Docs disagree on count (heading says 53 speakers, text says 54 incl. 53=em_santa) - trust tts.numSpeakers(). Other-language voices in the file (ja jf_*, es ef_/em_, fr ff_siwis, hi, it, pt) are NOT usable: docs state only zh+en are supported."
 },
 {
  "id": "kokoro-int8-en-v0_19",
  "name": "Kokoro 0.19 English (int8)",
  "type": "kokoro",
  "langs": [
   "en"
  ],
  "file": "kokoro-int8-en-v0_19.tar.bz2",
  "url": "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/kokoro-int8-en-v0_19.tar.bz2",
  "sizeBytes": 103248205,
  "sha256": "c9f0dd393615805b0bab050c340834d5e684e732aec91c0e860cd30e982c08bd",
  "sampleRate": 24000,
  "numSpeakers": 11,
  "defaultSpeaker": {
   "en": 1
  },
  "files": {
   "model": "model.int8.onnx",
   "tokens": "tokens.txt",
   "voices": "voices.bin"
  },
  "topDir": "kokoro-int8-en-v0_19",
  "license": "Apache-2.0",
  "quality": "high",
  "relCost": 18,
  "frontend": "lexicon",
  "lexiconAsset": {
   "file": "lexicon-en-us.txt",
   "url": "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/lexicon-en-us.txt",
   "sizeBytes": 6305773,
   "sha256": "8b67ae549a465eee78f92ecb74644ad90c3c58ce65f19c68baf85878a10ef73a"
  },
  "notes": "Needs lexicon-en-us.txt (separate asset, see lexiconAsset) set as OfflineTtsKokoroModelConfig.lexicon. sid 0=af,1=af_bella,2=af_nicole,3=af_sarah,4=af_sky,5=am_adam,6=am_michael,7=bf_emma,8=bf_isabella,9=bm_george,10=bm_lewis (standard kokoro 0.19 order; docs table partially read). fp32 version RTF on Pi4/1 thread: 6.6."
 },
 {
  "id": "kitten-nano-en-v0_8-int8",
  "name": "KittenTTS nano 0.8 (int8)",
  "type": "kitten",
  "langs": [
   "en"
  ],
  "file": "kitten-nano-en-v0_8-int8.tar.bz2",
  "url": "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/kitten-nano-en-v0_8-int8.tar.bz2",
  "sizeBytes": 31220690,
  "sha256": "6fa5be852612ce761094ba74ee6123b4fc4acfefa79bf64dc63acae4a83af2fd",
  "sampleRate": 24000,
  "numSpeakers": 8,
  "defaultSpeaker": {
   "en": 0
  },
  "files": {
   "model": "model.int8.onnx",
   "tokens": "tokens.txt",
   "voices": "voices.bin"
  },
  "topDir": "kitten-nano-en-v0_8-int8",
  "license": "Apache-2.0 (LICENSE in archive; upstream KittenML cards say apache-2.0)",
  "quality": "medium",
  "relCost": 3,
  "frontend": "lexicon",
  "lexiconAsset": {
   "file": "lexicon-en-us.txt",
   "url": "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/lexicon-en-us.txt",
   "sizeBytes": 6305773,
   "sha256": "8b67ae549a465eee78f92ecb74644ad90c3c58ce65f19c68baf85878a10ef73a"
  },
  "hfMirror": "csukuangfj2/kitten-nano-en-v0_8-int8",
  "notes": "Smallest \"modern\" English voice. Needs lexicon-en-us.txt (lexiconAsset) as OfflineTtsKittenModelConfig.lexicon. 4 male + 4 female; sid->gender mapping not verified (official kotlin example uses sid 7). HF mirror csukuangfj2/kitten-nano-en-v0_8-int8. relCost is a guess."
 },
 {
  "id": "piper-en_US-amy-low-int8",
  "name": "Piper en_US amy low (int8)",
  "type": "vits",
  "langs": [
   "en"
  ],
  "file": "vits-piper-en_US-amy-low-int8.tar.bz2",
  "url": "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/vits-piper-en_US-amy-low-int8.tar.bz2",
  "sizeBytes": 21099246,
  "sha256": "93070ac9fadf512e56c46bdd0c5d2ce96b424fdc4e683d560167410bd2c4df7d",
  "sampleRate": 16000,
  "numSpeakers": 1,
  "files": {
   "model": "en_US-amy-low.onnx",
   "tokens": "tokens.txt"
  },
  "topDir": "vits-piper-en_US-amy-low-int8",
  "license": "See https://github.com/MycroftAI/mimic3-voices (MODEL_CARD says \"See URL\"; unverified)",
  "quality": "low",
  "relCost": 1,
  "frontend": "lexicon",
  "lexiconAsset": {
   "file": "lexicon-en-us.txt",
   "url": "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/lexicon-en-us.txt",
   "sizeBytes": 6305773,
   "sha256": "8b67ae549a465eee78f92ecb74644ad90c3c58ce65f19c68baf85878a10ef73a"
  },
  "notes": "Cheapest English option. Needs lexicon-en-us.txt (lexiconAsset) as OfflineTtsVitsModelConfig.lexicon. 16 kHz, robotic. Archive still contains en_US-amy-low.onnx.json and an espeak-ng-data/ dir that are ignored."
 },
 {
  "id": "piper-en_US-lessac-medium-int8",
  "name": "Piper en_US lessac medium (int8)",
  "type": "vits",
  "langs": [
   "en"
  ],
  "file": "vits-piper-en_US-lessac-medium-int8.tar.bz2",
  "url": "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/vits-piper-en_US-lessac-medium-int8.tar.bz2",
  "sizeBytes": 20969179,
  "sha256": "f1c6d0295cf16087b05f80fdca5b44daca5cd78e2c425d419a42ba34929805f9",
  "sampleRate": 22050,
  "numSpeakers": 1,
  "files": {
   "model": "en_US-lessac-medium.onnx",
   "tokens": "tokens.txt"
  },
  "topDir": "vits-piper-en_US-lessac-medium-int8",
  "license": "Blizzard 2013 Lessac licence (https://www.cstr.ed.ac.uk/projects/blizzard/2013/lessac_blizzard2013/license.html) - read it before shipping",
  "quality": "medium",
  "relCost": 2,
  "frontend": "lexicon",
  "lexiconAsset": {
   "file": "lexicon-en-us.txt",
   "url": "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/lexicon-en-us.txt",
   "sizeBytes": 6305773,
   "sha256": "8b67ae549a465eee78f92ecb74644ad90c3c58ce65f19c68baf85878a10ef73a"
  },
  "notes": "Needs lexicon-en-us.txt (lexiconAsset). Pi 4 / 1 thread RTF 0.774 (fp32 original, docs rtf page)."
 },
 {
  "id": "piper-zh_CN-xiao_ya-medium-int8",
  "name": "Piper zh_CN xiao_ya medium (int8)",
  "type": "vits",
  "langs": [
   "zh"
  ],
  "file": "vits-piper-zh_CN-xiao_ya-medium-int8.tar.bz2",
  "url": "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/vits-piper-zh_CN-xiao_ya-medium-int8.tar.bz2",
  "sizeBytes": 14016124,
  "sha256": "eab027e194e70289233cf12308373611fa4e2e96ef2d97354ef433ab663d831f",
  "sampleRate": 22050,
  "numSpeakers": 1,
  "files": {
   "model": "zh_CN-xiao_ya-medium.onnx",
   "tokens": "tokens.txt",
   "lexicon": "lexicon.txt",
   "ruleFsts": "phone.fst,date.fst,number.fst"
  },
  "topDir": "vits-piper-zh_CN-xiao_ya-medium-int8",
  "license": "NON-COMMERCIAL (BZNSYP / Data-Baker corpus)",
  "quality": "medium",
  "relCost": 2,
  "frontend": "lexicon",
  "hfMirror": "csukuangfj2/vits-piper-zh_CN-xiao_ya-medium-int8",
  "notes": "Smallest zh model (14 MB), works with lexicon + rule FSTs, no phonemizer. Training data is Data-Baker (non-commercial) - same for matcha-icefall-zh-baker. Safe-for-commercial zh = Kokoro."
 },
 {
  "id": "matcha-icefall-zh-baker",
  "name": "Matcha icefall zh baker",
  "type": "matcha",
  "langs": [
   "zh"
  ],
  "file": "matcha-icefall-zh-baker.tar.bz2",
  "url": "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/matcha-icefall-zh-baker.tar.bz2",
  "sizeBytes": 75447964,
  "sha256": "5708a0b818481bc1b3c00c5a6af60b59f37729ae21465aeeb10384a534414ef3",
  "sampleRate": 22050,
  "numSpeakers": 1,
  "files": {
   "model": "model-steps-3.onnx",
   "tokens": "tokens.txt",
   "lexicon": "lexicon.txt",
   "ruleFsts": "phone.fst,date.fst,number.fst",
   "vocoder": "EXTERNAL: vocoderAsset (not in archive)"
  },
  "topDir": "matcha-icefall-zh-baker",
  "license": "NON-COMMERCIAL (Data-Baker dataset, stated in model README)",
  "quality": "medium",
  "relCost": 2.5,
  "frontend": "lexicon",
  "vocoderAsset": {
   "file": "vocos-22khz-univ.onnx",
   "url": "https://github.com/k2-fsa/sherpa-onnx/releases/download/vocoder-models/vocos-22khz-univ.onnx",
   "sizeBytes": 53884024,
   "sha256": "0574a135aa1db2de6e181050db2ec528496cacd4a4701fc5d7faf9f9804c0081"
  },
  "hfMirror": "csukuangfj/matcha-icefall-zh-baker; vocoders: csukuangfj/sherpa-onnx-vocoders",
  "notes": "Matcha acousticModel=model-steps-3.onnx + separate vocoder (vocos-22khz-univ.onnx 54 MB used by official example; hifigan_v2.onnx is only 3.7 MB but quality/latency not verified). Docs RTF Pi4/1 thread 0.892. OfflineTtsMatchaModelConfig.vocoder takes the absolute path of the downloaded vocoder."
 },
 {
  "id": "nabra-82m-arabic-int8",
  "name": "Nabra 82M Arabic (kokoro arch, int8)",
  "type": "kokoro",
  "langs": [
   "ar"
  ],
  "file": "nabra-82m-arabic-int8.tar.bz2",
  "url": "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/nabra-82m-arabic-int8.tar.bz2",
  "sizeBytes": 82810819,
  "sha256": "a8608a504b1db4dd538b821409fe50b2d5cf37650c0a8753fa215bd6445e9964",
  "sampleRate": 24000,
  "numSpeakers": 1,
  "defaultSpeaker": {
   "ar": 0
  },
  "files": {
   "model": "model.int8.onnx",
   "tokens": "tokens.txt",
   "voices": "voices.bin"
  },
  "topDir": "nabra-82m-arabic-int8",
  "license": "Apache-2.0",
  "quality": "medium",
  "relCost": 18,
  "frontend": "piper-phonemize (unverified)",
  "hfMirror": "csukuangfj/nabra-82m-arabic-int8",
  "notes": "tokens are espeak phonemes with no lexicon in the archive: with sherpa-onnx >= 2.0 (espeak removed) it needs an external phonemizer (piper-phonemize voice \"ar\") -> not verified end-to-end. Prefer supertonic-3 for Arabic."
 },
 {
  "id": "mms-tha",
  "name": "MMS-TTS Thai",
  "type": "vits",
  "langs": [
   "th"
  ],
  "file": "vits-mms-tha.tar.bz2",
  "url": "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/vits-mms-tha.tar.bz2",
  "sizeBytes": 107763751,
  "sha256": "e774f69a873806d5be445f107e72c9b3bd828188e1d5002f8ece8886d5528fa5",
  "sampleRate": 16000,
  "numSpeakers": 1,
  "files": {
   "model": "model.onnx",
   "tokens": "tokens.txt"
  },
  "topDir": "vits-mms-tha",
  "license": "CC-BY-NC-4.0 (facebook/mms-tts) - NON-COMMERCIAL",
  "quality": "low",
  "relCost": 4,
  "frontend": "none",
  "hfMirror": "csukuangfj/vits-mms-tha",
  "notes": "Only offline Thai model in the release. Character tokens, no lexicon/phonemizer. 114 MB fp32 model.onnx (107 MB archive). sha256 computed by streaming the download (API has no digest for this asset). Quality of MMS is mediocre; RTF not published."
 },
 {
  "id": "piper-de_DE-thorsten-medium",
  "name": "Piper de_DE thorsten medium (int8)",
  "type": "vits",
  "langs": [
   "de"
  ],
  "file": "vits-piper-de_DE-thorsten-medium-int8.tar.bz2",
  "url": "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/vits-piper-de_DE-thorsten-medium-int8.tar.bz2",
  "sizeBytes": 20949833,
  "sha256": "07e240b7b9c1fc9211d5a69512f8cbe11b3286c2ed79c15c076ac6ed427fdf13",
  "sampleRate": 22050,
  "numSpeakers": 1,
  "files": {
   "model": "de_DE-thorsten-medium.onnx",
   "tokens": "tokens.txt"
  },
  "topDir": "vits-piper-de_DE-thorsten-medium-int8",
  "license": "CC0 (Thorsten-Voice)",
  "quality": "medium",
  "relCost": 2,
  "frontend": "piper-phonemize",
  "notes": "Needs an external phonemizer: PiperPhonemize.text(text, tts.lang()) -> GenerationConfig.phonemeCodepoints, text=\"\" (see piper-phonemize AAR).  HF only has the fp32 original (csukuangfj/vits-piper-de_DE-thorsten-medium); no HF repo for the int8 variant was found."
 },
 {
  "id": "piper-es_ES-davefx-medium",
  "name": "Piper es_ES davefx medium (int8)",
  "type": "vits",
  "langs": [
   "es"
  ],
  "file": "vits-piper-es_ES-davefx-medium-int8.tar.bz2",
  "url": "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/vits-piper-es_ES-davefx-medium-int8.tar.bz2",
  "sizeBytes": 21171632,
  "sha256": "8bb8ac1cefb727caec9bd9c6c3185c673c8b42c53bd29bb25d5a7715dac37125",
  "sampleRate": 22050,
  "numSpeakers": 1,
  "files": {
   "model": "es_ES-davefx-medium.onnx",
   "tokens": "tokens.txt"
  },
  "topDir": "vits-piper-es_ES-davefx-medium-int8",
  "license": "CC0 (NabuCasa voice-datasets)",
  "quality": "medium",
  "relCost": 2,
  "frontend": "piper-phonemize",
  "notes": "Needs an external phonemizer: PiperPhonemize.text(text, tts.lang()) -> GenerationConfig.phonemeCodepoints, text=\"\" (see piper-phonemize AAR).  HF only has the fp32 original (csukuangfj/vits-piper-es_ES-davefx-medium); no HF repo for the int8 variant was found."
 },
 {
  "id": "piper-fr_FR-siwis-medium",
  "name": "Piper fr_FR siwis medium (int8)",
  "type": "vits",
  "langs": [
   "fr"
  ],
  "file": "vits-piper-fr_FR-siwis-medium-int8.tar.bz2",
  "url": "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/vits-piper-fr_FR-siwis-medium-int8.tar.bz2",
  "sizeBytes": 20914888,
  "sha256": "3909cff9b3cfd4820c66aa13bf554315c82e34899c161f0b446ece372bc4b5ec",
  "sampleRate": 22050,
  "numSpeakers": 1,
  "files": {
   "model": "fr_FR-siwis-medium.onnx",
   "tokens": "tokens.txt"
  },
  "topDir": "vits-piper-fr_FR-siwis-medium-int8",
  "license": "CC-BY 4.0 (SIWIS) - attribution required",
  "quality": "medium",
  "relCost": 2,
  "frontend": "piper-phonemize",
  "notes": "Needs an external phonemizer: PiperPhonemize.text(text, tts.lang()) -> GenerationConfig.phonemeCodepoints, text=\"\" (see piper-phonemize AAR).  HF only has the fp32 original (csukuangfj/vits-piper-fr_FR-siwis-medium); no HF repo for the int8 variant was found."
 },
 {
  "id": "piper-it_IT-paola-medium",
  "name": "Piper it_IT paola medium (int8)",
  "type": "vits",
  "langs": [
   "it"
  ],
  "file": "vits-piper-it_IT-paola-medium-int8.tar.bz2",
  "url": "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/vits-piper-it_IT-paola-medium-int8.tar.bz2",
  "sizeBytes": 21143212,
  "sha256": "2b975ed305391c056944a4dde67ee754dd824099503a860295bb4c1d724662d8",
  "sampleRate": 22050,
  "numSpeakers": 1,
  "files": {
   "model": "it_IT-paola-medium.onnx",
   "tokens": "tokens.txt"
  },
  "topDir": "vits-piper-it_IT-paola-medium-int8",
  "license": "See https://huggingface.co/datasets/paolapersico1/Voice-Dataset-Italian (not verified)",
  "quality": "medium",
  "relCost": 2,
  "frontend": "piper-phonemize",
  "notes": "Needs an external phonemizer: PiperPhonemize.text(text, tts.lang()) -> GenerationConfig.phonemeCodepoints, text=\"\" (see piper-phonemize AAR).  HF only has the fp32 original (csukuangfj/vits-piper-it_IT-paola-medium); no HF repo for the int8 variant was found."
 },
 {
  "id": "piper-ru_RU-irina-medium",
  "name": "Piper ru_RU irina medium (int8)",
  "type": "vits",
  "langs": [
   "ru"
  ],
  "file": "vits-piper-ru_RU-irina-medium-int8.tar.bz2",
  "url": "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/vits-piper-ru_RU-irina-medium-int8.tar.bz2",
  "sizeBytes": 21149417,
  "sha256": "b0000a509f7551a80742eed5c43b8eb03f469cb9f0a42f6feee96ce0da0ebab8",
  "sampleRate": 22050,
  "numSpeakers": 1,
  "files": {
   "model": "ru_RU-irina-medium.onnx",
   "tokens": "tokens.txt"
  },
  "topDir": "vits-piper-ru_RU-irina-medium-int8",
  "license": "Unknown (RHVoice dataset; MODEL_CARD says Unknown)",
  "quality": "medium",
  "relCost": 2,
  "frontend": "piper-phonemize",
  "notes": "Needs an external phonemizer: PiperPhonemize.text(text, tts.lang()) -> GenerationConfig.phonemeCodepoints, text=\"\" (see piper-phonemize AAR).  HF only has the fp32 original (csukuangfj/vits-piper-ru_RU-irina-medium); no HF repo for the int8 variant was found."
 },
 {
  "id": "piper-pt_BR-faber-medium",
  "name": "Piper pt_BR faber medium (int8)",
  "type": "vits",
  "langs": [
   "pt"
  ],
  "file": "vits-piper-pt_BR-faber-medium-int8.tar.bz2",
  "url": "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/vits-piper-pt_BR-faber-medium-int8.tar.bz2",
  "sizeBytes": 21336772,
  "sha256": "dbc8b1d7d729fd417ea78a350ed35696c928770ac93513d3f507bd4e88eee3fd",
  "sampleRate": 22050,
  "numSpeakers": 1,
  "files": {
   "model": "pt_BR-faber-medium.onnx",
   "tokens": "tokens.txt"
  },
  "topDir": "vits-piper-pt_BR-faber-medium-int8",
  "license": "CC0 (NabuCasa voice-datasets)",
  "quality": "medium",
  "relCost": 2,
  "frontend": "piper-phonemize",
  "notes": "Needs an external phonemizer: PiperPhonemize.text(text, tts.lang()) -> GenerationConfig.phonemeCodepoints, text=\"\" (see piper-phonemize AAR).  HF only has the fp32 original (csukuangfj/vits-piper-pt_BR-faber-medium); no HF repo for the int8 variant was found."
 },
 {
  "id": "piper-nl_NL-pim-medium",
  "name": "Piper nl_NL pim medium (int8)",
  "type": "vits",
  "langs": [
   "nl"
  ],
  "file": "vits-piper-nl_NL-pim-medium-int8.tar.bz2",
  "url": "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/vits-piper-nl_NL-pim-medium-int8.tar.bz2",
  "sizeBytes": 21127183,
  "sha256": "10433635e34020dced7067b84880c2c7b91c1b9b861e9be8b1a832ead891880e",
  "sampleRate": 22050,
  "numSpeakers": 1,
  "files": {
   "model": "nl_NL-pim-medium.onnx",
   "tokens": "tokens.txt"
  },
  "topDir": "vits-piper-nl_NL-pim-medium-int8",
  "license": "Unknown - MODEL_CARD could not be fetched (HF repo missing)",
  "quality": "medium",
  "relCost": 2,
  "frontend": "piper-phonemize",
  "notes": "Needs an external phonemizer: PiperPhonemize.text(text, tts.lang()) -> GenerationConfig.phonemeCodepoints, text=\"\" (see piper-phonemize AAR).  HF only has the fp32 original (csukuangfj/vits-piper-nl_NL-pim-medium); no HF repo for the int8 variant was found."
 },
 {
  "id": "piper-pl_PL-gosia-medium",
  "name": "Piper pl_PL gosia medium (int8)",
  "type": "vits",
  "langs": [
   "pl"
  ],
  "file": "vits-piper-pl_PL-gosia-medium-int8.tar.bz2",
  "url": "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/vits-piper-pl_PL-gosia-medium-int8.tar.bz2",
  "sizeBytes": 21109262,
  "sha256": "72acac4c4b031725c41a61b3af0314a3d30e1ec2cd83ee410ea5f9e6d2d9d4fb",
  "sampleRate": 22050,
  "numSpeakers": 1,
  "files": {
   "model": "pl_PL-gosia-medium.onnx",
   "tokens": "tokens.txt"
  },
  "topDir": "vits-piper-pl_PL-gosia-medium-int8",
  "license": "CC0 (NabuCasa voice-datasets)",
  "quality": "medium",
  "relCost": 2,
  "frontend": "piper-phonemize",
  "notes": "Needs an external phonemizer: PiperPhonemize.text(text, tts.lang()) -> GenerationConfig.phonemeCodepoints, text=\"\" (see piper-phonemize AAR).  HF only has the fp32 original (csukuangfj/vits-piper-pl_PL-gosia-medium); no HF repo for the int8 variant was found."
 },
 {
  "id": "piper-tr_TR-dfki-medium",
  "name": "Piper tr_TR dfki medium (int8)",
  "type": "vits",
  "langs": [
   "tr"
  ],
  "file": "vits-piper-tr_TR-dfki-medium-int8.tar.bz2",
  "url": "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/vits-piper-tr_TR-dfki-medium-int8.tar.bz2",
  "sizeBytes": 21135582,
  "sha256": "6cda7bc029b7d5549a80439c51beb4c40c42df4b4614f01a8c61deb2fc859aa2",
  "sampleRate": 22050,
  "numSpeakers": 1,
  "files": {
   "model": "tr_TR-dfki-medium.onnx",
   "tokens": "tokens.txt"
  },
  "topDir": "vits-piper-tr_TR-dfki-medium-int8",
  "license": "CC-BY-NC-SA 4.0 - NON-COMMERCIAL",
  "quality": "medium",
  "relCost": 2,
  "frontend": "piper-phonemize",
  "notes": "Needs an external phonemizer: PiperPhonemize.text(text, tts.lang()) -> GenerationConfig.phonemeCodepoints, text=\"\" (see piper-phonemize AAR).  HF only has the fp32 original (csukuangfj/vits-piper-tr_TR-dfki-medium); no HF repo for the int8 variant was found."
 },
 {
  "id": "piper-ar_JO-kareem-medium",
  "name": "Piper ar_JO kareem medium (int8)",
  "type": "vits",
  "langs": [
   "ar"
  ],
  "file": "vits-piper-ar_JO-kareem-medium-int8.tar.bz2",
  "url": "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/vits-piper-ar_JO-kareem-medium-int8.tar.bz2",
  "sizeBytes": 20968771,
  "sha256": "215910431bbe8236b77242b19d869a4eda6073e9cd424bec45b6d4a59a790d82",
  "sampleRate": 22050,
  "numSpeakers": 1,
  "files": {
   "model": "ar_JO-kareem-medium.onnx",
   "tokens": "tokens.txt"
  },
  "topDir": "vits-piper-ar_JO-kareem-medium-int8",
  "license": "See https://github.com/AliMokhammad/arabicttstrain/ (not verified)",
  "quality": "medium",
  "relCost": 2,
  "frontend": "piper-phonemize",
  "notes": "Needs an external phonemizer: PiperPhonemize.text(text, tts.lang()) -> GenerationConfig.phonemeCodepoints, text=\"\" (see piper-phonemize AAR). Arabic is undiacritized - quality unverified. HF only has the fp32 original (csukuangfj/vits-piper-ar_JO-kareem-medium); no HF repo for the int8 variant was found."
 },
 {
  "id": "piper-vi_VN-vais1000-medium",
  "name": "Piper vi_VN vais1000 medium (int8)",
  "type": "vits",
  "langs": [
   "vi"
  ],
  "file": "vits-piper-vi_VN-vais1000-medium-int8.tar.bz2",
  "url": "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/vits-piper-vi_VN-vais1000-medium-int8.tar.bz2",
  "sizeBytes": 21574925,
  "sha256": "60e8b82a27cfb9bfa527f5789f0879d02ec73a7397659973b937c823c326d5dd",
  "sampleRate": 22050,
  "numSpeakers": 1,
  "files": {
   "model": "vi_VN-vais1000-medium.onnx",
   "tokens": "tokens.txt",
   "lexicon": "EXTERNAL: lexiconAsset",
   "ruleFsts": "EXTERNAL: textNormAsset -> vietnamese-tn/vietnamese_tn.fst"
  },
  "topDir": "vits-piper-vi_VN-vais1000-medium-int8",
  "license": "CC-BY 4.0 (VAIS-1000) - attribution required",
  "quality": "medium",
  "relCost": 2,
  "frontend": "lexicon",
  "lexiconAsset": {
   "file": "lexicon-vi.txt",
   "url": "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/lexicon-vi.txt",
   "sizeBytes": 403469,
   "sha256": "c9ba2697952d3bc68d3edb4faa83e6ba93d1d7ec799ee18db1c7b89d4163cddb"
  },
  "textNormAsset": {
   "file": "vietnamese-tn.tar.bz2",
   "url": "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/vietnamese-tn.tar.bz2",
   "sizeBytes": 67428,
   "sha256": "64c95ca7fe1f1f2800bc0c03aac0c70e268f53f314ea00bc9bf6e74cf8361737"
  },
  "notes": "Lexicon-based: no phonemizer needed (official test_tts_piper_vi_lexicon.kt). HF only has the fp32 original (csukuangfj/vits-piper-vi_VN-vais1000-medium); no HF repo for the int8 variant was found."
 }
]
```

## 4. Not verified / open items
- Runtime behaviour on device (JNI load on 16 KB image, each model's real RTF, memory) - nothing was run here.
- Supertonic sample rate: `tts.json` says 44100 but the docs page table says 24000; speaker gender mapping of sid 0-9; real RTF.
- Kitten sid->gender mapping; kokoro-en-v0_19 speaker list was only partly read from the docs table (standard order assumed).
- Piper-phonemize + Piper voices (de/es/fr/...) end-to-end in sherpa-onnx 2.0.4; Nabra Arabic without espeak.
- ModelScope mirrors; HF checksums; licences marked "See URL"/"Unknown" (it paola, ru irina, ar kareem, en amy).
- `kokoro-int8-multi-lang-v1_1`: quality of English voices (only af_maple/af_sol/bf_vale) not assessed.
