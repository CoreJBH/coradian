// JNI bridge to whisper.cpp for Coradian's on-device transcription.
//
// Audio never leaves the app: the Kotlin side decodes a picked file to 16 kHz
// mono float PCM and hands it here, this file runs whisper, and the text goes
// back to Kotlin. Nothing is logged.

#include <jni.h>

#include <atomic>
#include <cstdint>
#include <string>
#include <vector>
#include <unistd.h>

#include "whisper.h"

namespace {

std::string to_string(JNIEnv * env, jstring value) {
    if (value == nullptr) return {};
    const char * chars = env->GetStringUTFChars(value, nullptr);
    if (chars == nullptr) return {};
    std::string out(chars);
    env->ReleaseStringUTFChars(value, chars);
    return out;
}

struct Session {
    whisper_context * ctx = nullptr;
    std::atomic<bool> busy{false};
};

Session * as_session(jlong handle) {
    return reinterpret_cast<Session *>(static_cast<intptr_t>(handle));
}

}  // namespace

extern "C" {

JNIEXPORT jlong JNICALL
Java_com_corejbh_coradian_ai_WhisperBridge_nativeLoad(JNIEnv * env, jobject, jstring path) {
    const std::string model_path = to_string(env, path);
    if (model_path.empty()) return 0;

    whisper_context_params params = whisper_context_default_params();
    params.use_gpu = false;
    params.flash_attn = false;

    whisper_context * ctx = whisper_init_from_file_with_params(model_path.c_str(), params);
    if (ctx == nullptr) return 0;

    auto * session = new Session();
    session->ctx = ctx;
    return static_cast<jlong>(reinterpret_cast<intptr_t>(session));
}

JNIEXPORT void JNICALL
Java_com_corejbh_coradian_ai_WhisperBridge_nativeFree(JNIEnv *, jobject, jlong handle) {
    Session * session = as_session(handle);
    if (session == nullptr) return;
    for (int i = 0; i < 400 && session->busy.load(); ++i) {
        usleep(5000);
    }
    if (session->ctx != nullptr) whisper_free(session->ctx);
    delete session;
}

/**
 * Transcribes float PCM (16 kHz, mono, [-1, 1]) and returns the joined segments.
 *
 * `language` is a whisper language code ("ko", "ja", "en") or "" to let the
 * model detect it. The detected language is prefixed onto the result as
 * "lang:xx\n" so the caller can show it without a second call.
 */
JNIEXPORT jstring JNICALL
Java_com_corejbh_coradian_ai_WhisperBridge_nativeTranscribe(JNIEnv * env, jobject, jlong handle,
                                                            jfloatArray pcm, jstring language,
                                                            jint threads) {
    Session * session = as_session(handle);
    if (session == nullptr || pcm == nullptr) return env->NewStringUTF("");

    bool expected = false;
    if (!session->busy.compare_exchange_strong(expected, true)) {
        return env->NewStringUTF("");
    }

    const jsize length = env->GetArrayLength(pcm);
    std::vector<float> samples(static_cast<size_t>(length));
    env->GetFloatArrayRegion(pcm, 0, length, samples.data());
    if (env->ExceptionCheck()) {
        session->busy.store(false);
        return env->NewStringUTF("");
    }

    whisper_full_params params = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
    params.print_realtime = false;
    params.print_progress = false;
    params.print_timestamps = false;
    params.print_special = false;
    params.translate = false;
    params.no_context = true;
    params.single_segment = false;
    params.no_timestamps = true;
    params.n_threads = threads > 0 ? threads : 4;

    const std::string lang = to_string(env, language);
    params.language = lang.empty() ? nullptr : lang.c_str();
    params.detect_language = lang.empty();

    if (whisper_full(session->ctx, params, samples.data(), static_cast<int>(samples.size())) != 0) {
        session->busy.store(false);
        return env->NewStringUTF("");
    }

    std::string text;
    const int segments = whisper_full_n_segments(session->ctx);
    for (int i = 0; i < segments; ++i) {
        const char * segment = whisper_full_get_segment_text(session->ctx, i);
        if (segment == nullptr) continue;
        text += segment;
        text += "\n";
    }

    const int lang_id = whisper_full_lang_id(session->ctx);
    std::string prefix = "lang:";
    const char * code = lang_id >= 0 ? whisper_lang_str(lang_id) : nullptr;
    prefix += code != nullptr ? code : "??";
    prefix += "\n";

    session->busy.store(false);
    return env->NewStringUTF((prefix + text).c_str());
}

}  // extern "C"
