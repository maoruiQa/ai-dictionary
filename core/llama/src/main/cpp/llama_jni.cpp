// JNI glue for dev.aidict.llama.LlamaNative. All inference logic lives in llama_session.cpp,
// which is also compiled and tested on the host (core/llama/hosttest).
#include <jni.h>
#include <string>
#include <vector>

#include "llama_session.h"

using aidict::Session;

namespace {
std::string jstr(JNIEnv *env, jstring s) {
    if (!s) return {};
    const char *c = env->GetStringUTFChars(s, nullptr);
    std::string out(c);
    env->ReleaseStringUTFChars(s, c);
    return out;
}
}  // namespace

extern "C" JNIEXPORT void JNICALL
Java_dev_aidict_llama_LlamaNative_init(JNIEnv *env, jobject, jstring libDir) {
    std::string dir = jstr(env, libDir);
    Session::init_backends(dir.c_str());
}

extern "C" JNIEXPORT jstring JNICALL
Java_dev_aidict_llama_LlamaNative_systemInfo(JNIEnv *env, jobject) {
    return env->NewStringUTF(Session::system_info().c_str());
}

extern "C" JNIEXPORT jlong JNICALL
Java_dev_aidict_llama_LlamaNative_load(JNIEnv *env, jobject, jstring path, jint nCtx, jint nThreads) {
    return reinterpret_cast<jlong>(Session::load(jstr(env, path), nCtx, nThreads));
}

extern "C" JNIEXPORT void JNICALL
Java_dev_aidict_llama_LlamaNative_cancel(JNIEnv *, jobject, jlong handle) {
    if (handle) reinterpret_cast<Session *>(handle)->cancel();
}

extern "C" JNIEXPORT void JNICALL
Java_dev_aidict_llama_LlamaNative_free(JNIEnv *, jobject, jlong handle) {
    delete reinterpret_cast<Session *>(handle);
}

/** The callback receives UTF-8 bytes of complete code points; returning false stops generation. */
extern "C" JNIEXPORT jint JNICALL
Java_dev_aidict_llama_LlamaNative_generate(JNIEnv *env, jobject, jlong handle, jobjectArray roles, jobjectArray contents,
                                           jstring grammar, jint maxTokens, jfloat temperature, jboolean enableThinking,
                                           jobject callback) {
    auto *s = reinterpret_cast<Session *>(handle);
    std::vector<aidict::Message> msgs;
    const jsize n = env->GetArrayLength(roles);
    for (jsize i = 0; i < n; ++i) {
        auto r = (jstring) env->GetObjectArrayElement(roles, i);
        auto c = (jstring) env->GetObjectArrayElement(contents, i);
        msgs.push_back({jstr(env, r), jstr(env, c)});
        env->DeleteLocalRef(r);
        env->DeleteLocalRef(c);
    }
    aidict::GenerateParams p;
    p.grammar = jstr(env, grammar);
    p.max_tokens = maxTokens;
    p.temperature = temperature;
    p.enable_thinking = enableThinking;

    jclass cls = env->GetObjectClass(callback);
    jmethodID onToken = env->GetMethodID(cls, "onToken", "([B)Z");
    return s->generate(msgs, p, [&](const std::string &piece) {
        jbyteArray bytes = env->NewByteArray((jsize) piece.size());
        env->SetByteArrayRegion(bytes, 0, (jsize) piece.size(), reinterpret_cast<const jbyte *>(piece.data()));
        jboolean keep = env->CallBooleanMethod(callback, onToken, bytes);
        env->DeleteLocalRef(bytes);
        return !env->ExceptionCheck() && keep;
    });
}
