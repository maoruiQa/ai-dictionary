#include "llama_session.h"

#include <algorithm>
#include <cstdio>

#include "chat.h"
#include "common.h"
#include "sampling.h"
#include "llama.h"
#include "ggml-backend.h"

#ifdef __ANDROID__
#include <android/log.h>
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, "aidict-llama", __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, "aidict-llama", __VA_ARGS__)
#else
#define LOGI(...) (std::fprintf(stderr, "[aidict-llama] " __VA_ARGS__), std::fputc('\n', stderr))
#define LOGE(...) (std::fprintf(stderr, "[aidict-llama][E] " __VA_ARGS__), std::fputc('\n', stderr))
#endif

namespace aidict {

namespace {
constexpr int BATCH = 512;

void log_cb(ggml_log_level level, const char *text, void *) {
    if (level < GGML_LOG_LEVEL_WARN) return;
#ifdef __ANDROID__
    __android_log_print(level == GGML_LOG_LEVEL_ERROR ? ANDROID_LOG_ERROR : ANDROID_LOG_WARN, "aidict-llama", "%s", text);
#else
    std::fputs(text, stderr);
#endif
}

common_chat_templates *tmpl(void *p) { return static_cast<common_chat_templates *>(p); }
}  // namespace

size_t utf8_complete_prefix(const std::string &s) {
    const size_t n = s.size();
    if (n == 0) return 0;
    for (size_t back = 1; back <= 4 && back <= n; ++back) {
        const unsigned char c = static_cast<unsigned char>(s[n - back]);
        if ((c & 0xC0) == 0x80) continue;  // continuation byte
        const size_t need = (c & 0x80) == 0 ? 1 : (c & 0xE0) == 0xC0 ? 2 : (c & 0xF0) == 0xE0 ? 3 : (c & 0xF8) == 0xF0 ? 4 : 1;
        return back >= need ? n : n - back;
    }
    return n;
}

void Session::init_backends(const char *lib_dir) {
    static bool done = false;
    if (done) return;
    llama_log_set(log_cb, nullptr);
    if (lib_dir && *lib_dir) ggml_backend_load_all_from_path(lib_dir);
    else ggml_backend_load_all();
    llama_backend_init();
    done = true;
}

std::string Session::system_info() {
    std::string info = llama_print_system_info();
    for (size_t i = 0; i < ggml_backend_reg_count(); i++) {
        info += " | backend: ";
        info += ggml_backend_reg_name(ggml_backend_reg_get(i));
    }
    return info;
}

Session *Session::load(const std::string &path, int n_ctx, int n_threads) {
    llama_model_params mp = llama_model_default_params();
    mp.load_mode = LLAMA_LOAD_MODE_MMAP;
    llama_model *model = llama_model_load_from_file(path.c_str(), mp);
    if (!model) { LOGE("failed to load %s", path.c_str()); return nullptr; }

    llama_context_params cp = llama_context_default_params();
    const int ctx_len = std::min<int>(n_ctx, llama_model_n_ctx_train(model));
    cp.n_ctx = ctx_len;
    cp.n_batch = BATCH;
    cp.n_ubatch = BATCH;
    cp.n_threads = n_threads;
    cp.n_threads_batch = n_threads;
    llama_context *ctx = llama_init_from_model(model, cp);
    if (!ctx) { LOGE("failed to create context"); llama_model_free(model); return nullptr; }

    auto *s = new Session();
    s->model_ = model;
    s->ctx_ = ctx;
    s->n_ctx_ = ctx_len;
    s->templates_ = common_chat_templates_init(model, "").release();
    LOGI("loaded %s ctx=%d threads=%d", path.c_str(), ctx_len, n_threads);
    return s;
}

Session::~Session() {
    if (templates_) common_chat_templates_free(tmpl(templates_));
    if (ctx_) llama_free(ctx_);
    if (model_) llama_model_free(model_);
}

int Session::generate(const std::vector<Message> &messages, const GenerateParams &params, const TokenSink &sink) {
    cancel_.store(false);

    // 1. chat template (thinking disabled for Qwen3.x-style templates)
    common_chat_templates_inputs in;
    for (const auto &m : messages) {
        common_chat_msg msg;
        msg.role = m.role;
        msg.content = m.content;
        in.messages.push_back(std::move(msg));
    }
    in.add_generation_prompt = true;
    in.use_jinja = true;
    in.enable_thinking = params.enable_thinking;
    if (!params.enable_thinking) in.chat_template_kwargs["enable_thinking"] = "false";

    common_chat_params chat;
    try {
        chat = common_chat_templates_apply(tmpl(templates_), in);
    } catch (const std::exception &e) {
        LOGE("chat template failed: %s", e.what());
        return ST_ERR_TEMPLATE;
    }
    last_prompt_ = chat.prompt.str();

    // 2. tokenize: template text may contain special tokens; user input parts may not
    const llama_vocab *vocab = llama_model_get_vocab(model_);
    std::vector<llama_token> prompt;
    bool first = true;
    for (const auto &part : chat.prompt.parts) {
        auto t = common_tokenize(vocab, part.text, first, !part.is_input());
        prompt.insert(prompt.end(), t.begin(), t.end());
        first = false;
    }
    if ((int) prompt.size() + params.max_tokens >= n_ctx_) {
        LOGE("prompt too long: %zu tokens", prompt.size());
        return ST_ERR_TOO_LONG;
    }

    // 3. sampler with optional GBNF grammar
    common_params_sampling sp;
    sp.temp = params.temperature;
    sp.top_k = 40;
    sp.top_p = 0.9f;
    sp.penalty_repeat = 1.05f;
    if (!params.grammar.empty()) sp.grammar = common_grammar(COMMON_GRAMMAR_TYPE_USER, params.grammar);
    common_sampler *smpl = common_sampler_init(model_, sp);
    if (!smpl) return ST_ERR_GRAMMAR;

    // 4. prompt processing
    llama_memory_clear(llama_get_memory(ctx_), true);
    common_batch batch(ctx_);
    for (size_t i = 0; i < prompt.size(); i += BATCH) {
        const size_t n = std::min(prompt.size() - i, (size_t) BATCH);
        batch.clear();
        for (size_t j = 0; j < n; ++j) batch.add(prompt[i + j], (llama_pos) (i + j), 0, i + j == prompt.size() - 1);
        if (llama_process(ctx_, LLAMA_PROCESS_TYPE_DECODE, batch.get()) != 0) { common_sampler_free(smpl); return ST_ERR_DECODE; }
        if (cancel_.load()) { common_sampler_free(smpl); return ST_CANCELLED; }
    }

    // 5. generation
    llama_pos pos = (llama_pos) prompt.size();
    std::string pending;
    int status = ST_MAX_TOKENS;
    for (int i = 0; i < params.max_tokens; ++i) {
        if (cancel_.load()) { status = ST_CANCELLED; break; }
        const llama_token id = common_sampler_sample(smpl, ctx_, -1);
        common_sampler_accept(smpl, id, true);
        if (llama_vocab_is_eog(vocab, id)) { status = ST_END; break; }

        pending += common_token_to_piece(ctx_, id);
        const size_t ok = utf8_complete_prefix(pending);
        if (ok > 0) {
            const bool keep = sink(pending.substr(0, ok));
            pending.erase(0, ok);
            if (!keep) { status = ST_CANCELLED; break; }
        }
        batch.clear();
        batch.add(id, pos++, 0, true);
        if (llama_process(ctx_, LLAMA_PROCESS_TYPE_DECODE, batch.get()) != 0) { status = ST_ERR_DECODE; break; }
    }
    common_sampler_free(smpl);
    return status;
}

}  // namespace aidict
