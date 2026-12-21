# AI 词典 · AI Dictionary

一个 Android 多语词典：**任意语言对互译**（德↔英、德↔中、法↔日……），释义来自**公开、免费、权威的开放词典**，AI 只负责讲解和挑选，并且对它补充的每一项内容都做来源校验。

An Android multilingual dictionary: look up words between **any pair of languages**, with definitions from **open, authoritative dictionaries**. AI only explains and chooses, and everything it adds is checked against the dictionaries.

## 核心原则 · Core principle

- **事实层**：查词页显示的每一条都直接来自词典数据（维基词典、FreeDict、ECDICT、CC-CEDICT、Tatoeba…），并标注来源和许可证。
- **AI 层**（按需）：AI 拿到带编号的词条（S1…Sn）和候选译词（T1…Tn），只能引用这些编号。本地模型用 llama.cpp 的 **GBNF 语法**把输出限制在候选集合内；云端模型的输出逐项校验：与词典一致的标 ✓，AI 造的例句标 ✦（并检查确实用到了这个词的某个词形），词典里找不到的译词标 ⚠。

## 多语言互译 · Any-to-any translation

查询 (词, 源语言, 目标语言) 时依次聚合：词形还原 → 直接双语词典 → 反查 → 维基词典翻译表 → **经英语中转**（如 `Kind → child → 아이`），每个候选都带完整的来源链路，界面上可以点开查看。

## AI 模型 · AI models

- **本地**（llama.cpp，离线）：根据手机内存、CPU（dotprod / i8mm）、存储自动推荐 Qwen3.5 0.8B–9B 或 Gemma 4 E2B/E4B（均为 Apache-2.0），国内自动走 hf-mirror / ModelScope 下载，sha256 校验。
- **云端**（自带 Key，可添加任意多个）：每个配置自由选择 **API 协议**（OpenAI Chat Completions 兼容 / Anthropic Messages / Google Gemini）、**API 地址**、**Key**、**模型**（可从接口获取模型列表），以及自定义鉴权头和额外请求头（如 Azure OpenAI）。内置 OpenAI、Anthropic、Gemini、DeepSeek、通义千问、Kimi、智谱、硅基流动、OpenRouter、Mistral、Ollama、LM Studio 等模板，模板只用来预填字段。Anthropic 官方接口上的 Claude 模型自动启用 effort 和服务端回退，兼容接口只发标准 Messages 请求。Key 用 Android Keystore 加密保存在本机，明文 http 只允许发往局域网 / 本机。

## 发音与朗读 · Speech

- **真人录音**优先（维基共享资源）。
- **离线 TTS**（[sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx)，Apache-2.0）：按手机内存、CPU 算力和学习语言推荐并下载音色模型——Supertonic 3（31 种语言，一个模型覆盖英德法西意俄葡荷波土日韩阿越等）、Kokoro（中文 + 英语）、KittenTTS / Piper（小体积英语）、Piper 中文、MMS 泰语。每种语言可选音色和说话人，下载经 sha256 校验，支持镜像前缀。
- **系统 TTS**，以及**在线 TTS API**（自带 Key）：OpenAI `/audio/speech` 及兼容服务（如硅基流动）、Azure AI Speech、Google Cloud TTS、ElevenLabs，或任意返回音频的自定义 URL 模板（局域网自建服务也可）；结果缓存在本机。
- 朗读顺序可选：自动（离线 → 系统 → API）/ 优先系统 / 优先 API，某个引擎读不了时自动换下一个。

## 功能 · Features

查词（联想、模糊纠错、通配符、全文反查、词形还原）、词形变化表、例句、发音（真人录音 / 离线 TTS / 系统 TTS / 在线 TTS API）、整句翻译（MyMemory / DeepL / 百度 / AI）+ 逐词查词典、系统划词菜单与分享入口、生词本（星级、导出 CSV）、FSRS-6 背单词（卡片 / 拼写）、复习统计、GitHub 私有仓库同步（HLC + LWW 合并、Git Data API 原子提交）、深色模式、中英文界面。支持 **Android 10–17**（API 29–37），原生库按 16KB 页对齐。

开发进度与计划见下文「状态」。

## 构建 · Build

```bash
git clone --recurse-submodules <repo>
# JDK 21+, Android SDK platform 37.2, NDK 28.2.13676358, CMake 3.31.6
# sherpa-onnx 的 AAR 从 GitHub Releases 下载；网络慢时可先手动放到 third_party/sherpa-onnx/v2.0.4/
./gradlew :app:assembleDebug
scripts/check_16kb.sh app/build/outputs/apk/debug/app-debug.apk
```

词库包构建（需要原始数据，见 `tools/packbuilder/packbuilder/build.py`）：

```bash
cd tools/packbuilder && python3 -m venv .venv && .venv/bin/pip install -r requirements.txt
.venv/bin/python -m packbuilder.build --out out          # 核心语言 + 扩展语言包
.venv/bin/python -m packbuilder.build --index --mirror https://github.com/<you>/<repo>/releases/download/packs-v1/
```

## 模块 · Modules

| 模块 | 说明 |
|---|---|
| `core:model` | 统一数据模型（Entry、Sense、Translation、语言表） |
| `core:dict` | 词库包读取（SQLite + FTS5 trigram）、查词引擎、中转译词 |
| `core:ai` | 模型目录、设备推荐、云端 API 配置（OpenAI 兼容 / Anthropic / Gemini 引擎）、Grounding、GBNF、输出校验 |
| `core:speech` | 离线语音模型目录与推荐、模型包解压、在线 TTS API 客户端 |
| `core:llama` | llama.cpp（子模块）+ JNI 桥接 |
| `core:online` | 在线词典、例句、翻译、LanguageTool、网络探测 |
| `core:srs` | FSRS-6 调度 |
| `core:sync` | GitHub 同步 |
| `core:database` | Room：历史、生词本、卡片、复习记录、笔记 |
| `app` | Jetpack Compose 界面 |
| `tools/packbuilder` | Python：把开放数据构建成词库包 |

## 许可证 · Licence

代码：GPL-3.0（见 `LICENSE`）。数据各自的许可证见 [`docs/DATA_SOURCES.md`](docs/DATA_SOURCES.md)。
