// Platform-independent inference core shared by the Android JNI bridge and the host test.
#pragma once
#include <atomic>
#include <functional>
#include <string>
#include <vector>

struct llama_model;
struct llama_context;

namespace aidict {

enum Status : int {
    ST_END = 0, ST_MAX_TOKENS = 1, ST_CANCELLED = 2,
    ST_ERR_TEMPLATE = -1, ST_ERR_TOO_LONG = -2, ST_ERR_DECODE = -3, ST_ERR_GRAMMAR = -4,
};

struct Message {
    std::string role;     // "system" | "user" | "assistant"
    std::string content;
};

struct GenerateParams {
    std::string grammar;  // optional GBNF
    int max_tokens = 512;
    float temperature = 0.3f;
    bool enable_thinking = false;
};

// Receives UTF-8 text that always ends on a complete code point; return false to stop.
using TokenSink = std::function<bool(const std::string &)>;

class Session {
public:
    static void init_backends(const char *lib_dir);   // lib_dir may be nullptr on host
    static std::string system_info();

    static Session *load(const std::string &path, int n_ctx, int n_threads);
    ~Session();

    int generate(const std::vector<Message> &messages, const GenerateParams &params, const TokenSink &sink);
    void cancel() { cancel_.store(true); }

    // Exposed for tests: the rendered prompt of the last generate() call.
    const std::string &last_prompt() const { return last_prompt_; }

private:
    Session() = default;
    struct Impl;
    llama_model *model_ = nullptr;
    llama_context *ctx_ = nullptr;
    void *templates_ = nullptr;  // common_chat_templates*
    int n_ctx_ = 4096;
    std::atomic<bool> cancel_{false};
    std::string last_prompt_;
};

// Length of the longest prefix of s that ends on a complete UTF-8 code point.
size_t utf8_complete_prefix(const std::string &s);

}  // namespace aidict
