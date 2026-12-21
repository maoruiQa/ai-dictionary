// Runs the shared inference core against a real GGUF with the prompts/grammars exported by
// core/ai HostTestExportTest. Exit code 0 = all checks passed.
#include <chrono>
#include <cstdio>
#include <fstream>
#include <set>
#include <sstream>
#include <string>
#include <thread>

#include "llama_session.h"
#include "nlohmann/json.hpp"

using aidict::GenerateParams;
using aidict::Message;
using aidict::Session;

static std::string slurp(const std::string &p) {
    std::ifstream f(p);
    std::stringstream ss;
    ss << f.rdbuf();
    return ss.str();
}

static int failures = 0;
#define CHECK(cond, msg) do { if (cond) std::printf("  ok   %s\n", msg); else { std::printf("  FAIL %s\n", msg); ++failures; } } while (0)

static std::string run(Session *s, const std::string &sys, const std::string &user, const std::string &grammar, int max_tokens, double *tps) {
    GenerateParams p;
    p.grammar = grammar;
    p.max_tokens = max_tokens;
    p.temperature = 0.2f;
    std::string out;
    int n = 0;
    auto t0 = std::chrono::steady_clock::now();
    int st = s->generate({{"system", sys}, {"user", user}}, p, [&](const std::string &piece) { out += piece; ++n; return true; });
    double secs = std::chrono::duration<double>(std::chrono::steady_clock::now() - t0).count();
    if (tps) *tps = n / secs;
    std::printf("  status=%d tokens=%d %.1fs\n", st, n, secs);
    return out;
}

int main(int argc, char **argv) {
    if (argc < 3) { std::fprintf(stderr, "usage: %s model.gguf exportDir\n", argv[0]); return 2; }
    const std::string dir = argv[2];

    std::printf("[utf8]\n");
    CHECK(aidict::utf8_complete_prefix("ab") == 2, "ascii complete");
    CHECK(aidict::utf8_complete_prefix(std::string("a\xe6\x88", 3)) == 1, "cut 3-byte char held back");
    CHECK(aidict::utf8_complete_prefix("a\xe6\x88\xbf") == 4, "complete 3-byte char");
    CHECK(aidict::utf8_complete_prefix(std::string("\xf0\x9f\x98", 3)) == 0, "cut emoji held back");

    Session::init_backends(nullptr);
    std::printf("[system] %s\n", Session::system_info().c_str());
    const int threads = std::max(2u, std::thread::hardware_concurrency());
    Session *s = Session::load(argv[1], 4096, threads);
    if (!s) { std::printf("FAIL load\n"); return 1; }

    std::printf("[plain chat, thinking disabled]\n");
    double tps = 0;
    std::string plain = run(s, "Answer with a single German word.", "What is the German word for 'house'?", "", 32, &tps);
    std::printf("  output: %s\n", plain.c_str());
    CHECK(plain.find("<think>") == std::string::npos, "no <think> block");
    CHECK(plain.find("Haus") != std::string::npos, "answer contains Haus");
    CHECK(s->last_prompt().find("<|im_start|>") != std::string::npos || s->last_prompt().find("<start_of_turn>") != std::string::npos, "GGUF chat template applied");

    std::printf("[grammar: choose among dictionary candidates]\n");
    std::string choice = run(s, slurp(dir + "/choose.system.txt"), slurp(dir + "/choose.user.txt"), slurp(dir + "/choose.gbnf"), 120, nullptr);
    std::printf("  output: %s\n", choice.c_str());
    try {
        auto j = nlohmann::json::parse(choice);
        std::string c = j.at("choice");
        CHECK(c == "T1" || c == "T2", "choice is a candidate id");
        std::printf("  model picked %s (expected T2 = 银行 for the money sentence)\n", c.c_str());
    } catch (const std::exception &e) {
        std::printf("  parse error: %s\n", e.what());
        CHECK(false, "choice output is valid JSON");
    }

    std::printf("[grammar: structured explanation]\n");
    std::string ex = run(s, slurp(dir + "/explain.system.txt"), slurp(dir + "/explain.user.txt"), slurp(dir + "/explain.gbnf"), 700, &tps);
    std::printf("  output: %s\n", ex.c_str());
    try {
        auto j = nlohmann::json::parse(ex);
        const std::set<std::string> ids = {"S1", "S2", "S3"}, terms = {"房子", "房屋", "家"};
        bool ids_ok = true, terms_ok = true;
        for (auto &sense : j.at("senses")) {
            for (auto &id : sense.at("ids")) ids_ok &= ids.count(id.get<std::string>()) > 0;
            for (auto &t : sense.at("translations")) terms_ok &= terms.count(t.get<std::string>()) > 0;
        }
        CHECK(true, "explanation is valid JSON");
        CHECK(ids_ok, "every cited sense id exists");
        CHECK(terms_ok, "every translation is a dictionary candidate");
    } catch (const std::exception &e) {
        std::printf("  parse error: %s\n", e.what());
        CHECK(false, "explanation is valid JSON");
    }
    std::printf("[speed] %.1f tokens/s on %d threads\n", tps, threads);

    std::printf("[cancel]\n");
    GenerateParams p;
    p.max_tokens = 200;
    int got = 0;
    int st = s->generate({{"user", "Count from 1 to 100."}}, p, [&](const std::string &) { return ++got < 5; });
    CHECK(st == aidict::ST_CANCELLED && got == 5, "sink returning false stops generation");

    delete s;
    std::printf(failures ? "\n%d FAILED\n" : "\nALL PASSED\n", failures);
    return failures ? 1 : 0;
}
