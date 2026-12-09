// JNI bridge to llama.cpp for Coradian's on-device agent.
//
// The Kotlin side owns all policy — which model is loaded, what the prompt
// looks like, which tools exist, when to unload. This file does exactly five
// things: read a GGUF header, load a GGUF, apply the model's own chat template,
// run a token loop that streams pieces back to Kotlin, and free everything. No
// prompt text and no generated text is ever written to a file or a log here.
//
// v1.1.1 replaced llama.cpp b6300, which could not read the Qwen3.5 family: its
// GGUF declares `general.architecture = qwen35`, an architecture b6300 had never
// heard of, so llama_model_load_from_file() returned NULL for a file that was
// downloaded perfectly. The bundled tree is now llama.cpp v1.1.1 (qwen35,
// qwen35moe and qwen3next included), and a failed load now returns the engine's
// own reason — bad magic, unknown architecture, or out of memory — instead of a
// single opaque NULL.

#include <jni.h>

#include <algorithm>
#include <atomic>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <mutex>
#include <string>
#include <vector>
#include <unistd.h>

#include "llama.h"
#include "ggml-backend.h"
#include "utf8.h"

namespace {

/** A Java string as UTF-8. `GetStringUTFChars` returns modified UTF-8 (CESU-8),
 * which breaks an emoji or any other supplementary character into surrogate
 * halves; the UTF-16 units are converted here instead. */
std::string to_string(JNIEnv * env, jstring value) {
    if (value == nullptr) return {};
    const jsize length = env->GetStringLength(value);
    if (length <= 0) return {};
    const jchar * units = env->GetStringChars(value, nullptr);
    if (units == nullptr) return {};
    std::string out = coradian::utf8::from_utf16(
        reinterpret_cast<const char16_t *>(units), static_cast<size_t>(length));
    env->ReleaseStringChars(value, units);
    return out;
}

/** UTF-8 as a Java string, decoded codepoint by codepoint (never `NewStringUTF`,
 * which would reject a 4-byte sequence and turn Korean split bytes into '?'). */
jstring to_jstring(JNIEnv * env, const std::string & text) {
    const std::u16string units = coradian::utf8::to_utf16(text);
    if (units.empty()) {
        // An empty jchar array is still an array: pass a real address, not null.
        static const char16_t none = 0;
        return env->NewString(reinterpret_cast<const jchar *>(&none), 0);
    }
    return env->NewString(reinterpret_cast<const jchar *>(units.data()),
                          static_cast<jsize>(units.size()));
}

// ---------------------------------------------------------------- diagnostics
//
// llama.cpp writes load problems through ggml's log callback. We capture the
// last warning/error line so the app can say *why* a model did not load, and
// we print nothing: a model path or a chat template is not something to leak
// into logcat.
std::mutex g_problem_mutex;
std::string g_last_problem;

void log_callback(ggml_log_level level, const char * text, void *) {
    if (text == nullptr) return;
    if (level != GGML_LOG_LEVEL_ERROR && level != GGML_LOG_LEVEL_WARN) return;
    std::string line(text);
    while (!line.empty() && (line.back() == '\n' || line.back() == '\r' || line.back() == ' ')) {
        line.pop_back();
    }
    if (line.empty()) return;
    std::lock_guard<std::mutex> lock(g_problem_mutex);
    g_last_problem = line.size() > 400 ? line.substr(0, 400) : line;
}

void clear_problem() {
    std::lock_guard<std::mutex> lock(g_problem_mutex);
    g_last_problem.clear();
}

std::string take_problem() {
    std::lock_guard<std::mutex> lock(g_problem_mutex);
    return g_last_problem;
}

/** Records a short reason for the last failure.
 *
 * The log callback only sees what ggml prints; a C++ exception thrown out of
 * the Vulkan backend never reaches it, so the catch blocks below put the
 * exception's own words here instead. Kotlin reads this with nativeLastError().
 */
void note_problem(const std::string & text) {
    std::lock_guard<std::mutex> lock(g_problem_mutex);
    g_last_problem = text.size() > 400 ? text.substr(0, 400) : text;
}

/** Frees whatever a failed load already allocated.
 *
 * Never throws: this runs inside a catch block, and an exception escaping it
 * would reach std::terminate() — the exact crash these catch blocks exist to
 * prevent. A driver that refused a pipeline a moment ago can fail again while
 * the buffers are torn down.
 */
void free_partial(llama_context * ctx, llama_model * model) {
    try {
        if (ctx != nullptr) llama_free(ctx);
    } catch (...) {
    }
    try {
        if (model != nullptr) llama_model_free(model);
    } catch (...) {
    }
}

// --------------------------------------------------------------- GGUF header
//
// Enough of the format to answer two questions without loading a gigabyte:
// is this a GGUF at all (the four magic bytes), and which architecture does it
// declare (`general.architecture`). A Hugging Face error page saved as a model
// file fails the first; a newer architecture than the engine knows passes the
// first and is named by the second.
constexpr size_t HEADER_WINDOW = 1u << 18;  // 256 KiB: the metadata block always starts here

class HeaderReader {
public:
    HeaderReader(const uint8_t * data, size_t size) : data_(data), size_(size) {}

    bool u32(uint32_t & out) {
        if (pos_ + 4 > size_) return false;
        std::memcpy(&out, data_ + pos_, 4);
        pos_ += 4;
        return true;
    }

    bool u64(uint64_t & out) {
        if (pos_ + 8 > size_) return false;
        std::memcpy(&out, data_ + pos_, 8);
        pos_ += 8;
        return true;
    }

    bool str(std::string & out) {
        uint64_t len = 0;
        if (!u64(len)) return false;
        if (len > size_ || pos_ + len > size_) return false;
        out.assign(reinterpret_cast<const char *>(data_ + pos_), static_cast<size_t>(len));
        pos_ += static_cast<size_t>(len);
        return true;
    }

    /** Walks past one value of GGUF type `type`. */
    bool skip(uint32_t type) {
        uint64_t len = 0;
        uint32_t inner = 0;
        switch (type) {
            case 0: case 1: case 7: return advance(1);   // u8, i8, bool
            case 2: case 3: return advance(2);           // u16, i16
            case 4: case 5: case 6: return advance(4);   // u32, i32, f32
            case 10: case 11: case 12: return advance(8); // u64, i64, f64
            case 8: {                                     // string
                std::string ignored;
                return str(ignored);
            }
            case 9: {                                     // array
                if (!u32(inner)) return false;
                if (!u64(len)) return false;
                for (uint64_t i = 0; i < len; ++i) if (!skip(inner)) return false;
                return true;
            }
            default: return false;
        }
    }

    bool magic() {
        if (size_ < 4) return false;
        return std::memcmp(data_, "GGUF", 4) == 0;
    }

    bool version(uint32_t & out) {
        pos_ = 4;
        return u32(out);
    }

private:
    bool advance(size_t count) {
        if (pos_ + count > size_) return false;
        pos_ += count;
        return true;
    }

    const uint8_t * data_;
    size_t size_;
    size_t pos_ = 0;
};

struct Header {
    bool gguf = false;
    uint32_t version = 0;
    std::string architecture;
    std::string error;
};

Header read_header(const std::string & path) {
    Header header;
    FILE * file = std::fopen(path.c_str(), "rb");
    if (file == nullptr) {
        header.error = "FILE_MISSING";
        return header;
    }
    std::vector<uint8_t> window(HEADER_WINDOW);
    const size_t read = std::fread(window.data(), 1, window.size(), file);
    std::fclose(file);
    if (read < 8) {
        header.error = "FILE_EMPTY";
        return header;
    }
    HeaderReader reader(window.data(), read);
    if (!reader.magic()) {
        header.error = "NOT_GGUF";
        return header;
    }
    header.gguf = true;
    if (!reader.version(header.version) || header.version < 2 || header.version > 3) {
        header.error = "UNSUPPORTED_VERSION";
        return header;
    }
    uint64_t tensor_count = 0;
    uint64_t kv_count = 0;
    if (!reader.u64(tensor_count) || !reader.u64(kv_count)) {
        header.error = "TRUNCATED";
        return header;
    }
    for (uint64_t i = 0; i < kv_count; ++i) {
        std::string key;
        if (!reader.str(key)) {
            header.error = "TRUNCATED";
            return header;
        }
        uint32_t type = 0;
        if (!reader.u32(type)) {
            header.error = "TRUNCATED";
            return header;
        }
        if (key == "general.architecture" && type == 8) {
            std::string arch;
            if (reader.str(arch)) header.architecture = arch;
            return header;
        }
        if (!reader.skip(type)) {
            // The key we want was not in the window we read; let the engine
            // answer instead of guessing.
            header.error = "TRUNCATED";
            return header;
        }
    }
    return header;
}

// ------------------------------------------------------------------- session

struct Session {
    llama_model * model = nullptr;
    llama_context * ctx = nullptr;
    const llama_vocab * vocab = nullptr;
    std::atomic<bool> cancel{false};
    std::atomic<bool> busy{false};
    int32_t n_ctx = 0;
};

Session * as_session(jlong handle) {
    return reinterpret_cast<Session *>(static_cast<intptr_t>(handle));
}

void install_log_callback() {
    llama_log_set(log_callback, nullptr);
}

/**
 * Keeps the Vulkan backend out of the answer's arithmetic.
 *
 * Three features of ggml-vulkan are wrong on mobile drivers — Adreno and Mali —
 * in a way that shows up as broken tokens rather than as a crash:
 *
 * - **FP16 storage and compute.** The backend promotes its buffers to 16-bit
 *   floats when it can, and a small model's logits (Qwen3.5 among them) overrun
 *   half precision: the answer comes out as `12-12-12-12-…` instead of words.
 * - **The 4×8 integer dot product**, whose layout some drivers execute wrongly.
 * - **Cooperative matrices**, which these drivers support partially.
 *
 * ggml-vulkan already reads a variable for each of them and falls back to the
 * plain path, but only while it registers its devices, which happens inside
 * llama_backend_init(). So all three are set once, before any call to it. They
 * are process-wide and cheaper than a wrong answer: the engine is the only user
 * of Vulkan in this app.
 *
 * v1.1.8 adds a fourth: **operator fusion** (ggml-vulkan.cpp:5916, read into
 * `device->disable_fusion` at the same moment). A fused op is a pipeline built
 * from the shapes of two tensors; Adreno drivers rejected some of those
 * pipelines with VK_ERROR_UNKNOWN on a Galaxy device, and the resulting
 * `vk::SystemError` was what killed the app. The unfused path is the one ggml
 * ships for everyone whose driver cannot build those pipelines, so it costs a
 * little speed on the layers that were offloaded and nothing on the CPU.
 */
void ensure_vulkan_safe_math() {
    static std::once_flag once;
    std::call_once(once, []() {
        setenv("GGML_VK_DISABLE_F16", "1", 1);
        setenv("GGML_VK_DISABLE_INTEGER_DOT_PRODUCT", "1", 1);
        setenv("GGML_VK_DISABLE_COOPMAT", "1", 1);
        setenv("GGML_VK_DISABLE_FUSION", "1", 1);
    });
}

// Tokenizes into `out`; returns false when the prompt does not fit.
bool tokenize(const llama_vocab * vocab, const std::string & text, std::vector<llama_token> & out) {
    int32_t needed = llama_tokenize(vocab, text.c_str(), static_cast<int32_t>(text.size()),
                                    nullptr, 0, true, true);
    if (needed == INT32_MIN) return false;
    if (needed < 0) needed = -needed;
    if (needed <= 0) return true;
    out.resize(static_cast<size_t>(needed) + 8);
    int32_t written = llama_tokenize(vocab, text.c_str(), static_cast<int32_t>(text.size()),
                                     out.data(), static_cast<int32_t>(out.size()), true, true);
    if (written < 0) return false;
    out.resize(static_cast<size_t>(written));
    return true;
}

const char * piece_of(const llama_vocab * vocab, llama_token token, std::string & scratch) {
    scratch.resize(64);
    int32_t written = llama_token_to_piece(vocab, token, scratch.data(),
                                          static_cast<int32_t>(scratch.size()), 0, false);
    if (written < 0) {
        // The piece needs more room than the scratch buffer: ask again with the
        // reported size (-written bytes).
        scratch.resize(static_cast<size_t>(-written) + 8);
        written = llama_token_to_piece(vocab, token, scratch.data(),
                                       static_cast<int32_t>(scratch.size()), 0, false);
        if (written < 0) {
            scratch.clear();
            return nullptr;
        }
    }
    scratch.resize(static_cast<size_t>(written));
    return scratch.data();
}

}  // namespace

extern "C" {

JNIEXPORT void JNICALL
Java_com_corejbh_coradian_ai_LlamaBridge_nativeBackendInit(JNIEnv *, jobject) {
    install_log_callback();
    ensure_vulkan_safe_math();
    llama_backend_init();
}

/**
 * The GPU the engine can offload to, by name, or an empty string.
 *
 * The answer comes from the backends llama.cpp registered, not from a package
 * name: a build without the Vulkan backend registers none, and a phone whose
 * driver exposes no Vulkan device registers no GPU either. Both cases are the
 * same to the app — it loads on the CPU and says so.
 *
 * A phone's GPU is an integrated one. ggml-vulkan reports `Adreno`/`Mali`/
 * `Xclipse` as GGML_BACKEND_DEVICE_TYPE_IGPU (ggml-vulkan.cpp,
 * ggml_backend_vk_device_get_type), and only a discrete card as TYPE_GPU, so
 * checking TYPE_GPU alone found nothing on the hardware this app ships to and
 * the settings screen said "No Vulkan GPU" on a phone that has one. Both types
 * are a GPU here.
 *
 * The name shown is the Vulkan device description — `Adreno (TM) 730`, the
 * model the phone's driver reports — because "Vulkan0" tells the user nothing;
 * the backend's own device name is the fallback when a driver offers no
 * description.
 */
JNIEXPORT jstring JNICALL
Java_com_corejbh_coradian_ai_LlamaBridge_nativeGpuDevice(JNIEnv * env, jobject) {
    // Registering the Vulkan backend enumerates the driver and can throw out of
    // vulkan.hpp on a broken one. "No GPU" is the safe answer: the app then
    // loads the model on the CPU instead of ending the process here.
    try {
        install_log_callback();
        ensure_vulkan_safe_math();
        llama_backend_init();
        const size_t count = ggml_backend_dev_count();
        for (size_t i = 0; i < count; ++i) {
            ggml_backend_dev_t device = ggml_backend_dev_get(i);
            if (device == nullptr) continue;
            const enum ggml_backend_dev_type type = ggml_backend_dev_type(device);
            if (type != GGML_BACKEND_DEVICE_TYPE_GPU && type != GGML_BACKEND_DEVICE_TYPE_IGPU) continue;
            const char * description = ggml_backend_dev_description(device);
            if (description != nullptr && description[0] != '\0') return to_jstring(env, description);
            const char * name = ggml_backend_dev_name(device);
            if (name != nullptr && name[0] != '\0') return to_jstring(env, name);
        }
        return to_jstring(env, "");
    } catch (const std::exception & e) {
        note_problem(std::string("Vulkan device query failed: ") + e.what());
        return to_jstring(env, "");
    } catch (...) {
        note_problem("Vulkan device query failed: unknown native error");
        return to_jstring(env, "");
    }
}

/** The engine's own words for the last load failure, or an empty string. */
JNIEXPORT jstring JNICALL
Java_com_corejbh_coradian_ai_LlamaBridge_nativeLastError(JNIEnv * env, jobject) {
    const std::string problem = take_problem();
    return to_jstring(env, problem);
}

/**
 * Reads a GGUF's declared architecture (`qwen35`, `llama`, ...) without loading
 * it, or a short reason when the file is not a GGUF at all.
 */
JNIEXPORT jstring JNICALL
Java_com_corejbh_coradian_ai_LlamaBridge_nativeInspectModel(JNIEnv * env, jobject, jstring path) {
    const std::string model_path = to_string(env, path);
    if (model_path.empty()) return to_jstring(env, "FILE_MISSING");
    const Header header = read_header(model_path);
    if (!header.gguf) return to_jstring(env, header.error);
    if (header.architecture.empty()) return to_jstring(env, header.error.empty() ? "GGUF" : header.error);
    return to_jstring(env, header.architecture);
}

JNIEXPORT jlong JNICALL
Java_com_corejbh_coradian_ai_LlamaBridge_nativeLoad(JNIEnv * env, jobject, jstring path,
                                                    jint n_ctx, jint n_threads, jint n_batch,
                                                    jint n_gpu_layers) {
    const std::string model_path = to_string(env, path);
    if (model_path.empty()) return 0;

    // Nothing below may throw across the JNI boundary.
    //
    // ggml-vulkan is written against vulkan.hpp's throwing API: a pipeline the
    // driver refuses (VK_ERROR_UNKNOWN on Adreno) or a device that runs out of
    // memory surfaces as `vk::SystemError` from
    // `createComputePipeline(...).value` (ggml-vulkan.cpp:829). A C++ exception
    // leaving a JNI method calls std::terminate() — the app dies with SIGABRT
    // before Kotlin sees anything, which is exactly how v1.1.7 "just closed"
    // when a question was asked with the GPU on. Every path out of this
    // function is therefore inside a catch: a failed load is 0, with the
    // exception's words kept in g_last_problem for AiEngine, which then retries
    // the same file on the CPU and the user still gets an answer.
    llama_model * model = nullptr;
    llama_context * ctx = nullptr;
    try {
        install_log_callback();
        ensure_vulkan_safe_math();
        llama_backend_init();
        clear_problem();

        llama_model_params mparams = llama_model_default_params();
        // A positive count is how many layers go to the GPU; llama.cpp clamps it to
        // the model's own layer count, and with no GPU backend registered it simply
        // keeps the weights where they are instead of failing.
        mparams.n_gpu_layers = n_gpu_layers > 0 ? n_gpu_layers : 0;
        // With `devices == nullptr` llama.cpp picks every registered backend by
        // itself, and it keeps the Vulkan device in the model's device list even at
        // n_gpu_layers = 0 — the host buffers and the graph still run through the
        // phone's Vulkan driver. That is how a turn with the GPU switched off still
        // produced `the-the-the`: the driver was doing the maths either way. An
        // empty, null-terminated list names no device, so the model is built and run
        // on the CPU backend alone.
        static ggml_backend_dev_t cpu_only_devices[] = { nullptr };
        if (mparams.n_gpu_layers <= 0) {
            mparams.devices = cpu_only_devices;
        }
        mparams.load_mode = LLAMA_LOAD_MODE_MMAP;
        mparams.check_tensors = false;

        model = llama_model_load_from_file(model_path.c_str(), mparams);
        if (model == nullptr) return 0;

        llama_context_params cparams = llama_context_default_params();
        cparams.n_ctx = static_cast<uint32_t>(n_ctx > 0 ? n_ctx : 4096);
        cparams.n_batch = static_cast<uint32_t>(n_batch > 0 ? n_batch : 512);
        cparams.n_ubatch = static_cast<uint32_t>(n_batch > 0 ? n_batch : 512);
        cparams.n_threads = n_threads > 0 ? n_threads : 4;
        cparams.n_threads_batch = n_threads > 0 ? n_threads : 4;
        cparams.embeddings = false;
        // The KV cache stays in system memory even when weights are offloaded.
        // A phone's GPU shares the host's RAM — offloading KQV there buys no
        // memory, and on Adreno it is one more buffer the driver can fail to
        // allocate while the model is already several gigabytes deep in the
        // same heap. v1.1.8 keeps it on the CPU side; the layers that do run on
        // the GPU still read it.
        cparams.offload_kqv = false;
        cparams.flash_attn_type = LLAMA_FLASH_ATTN_TYPE_DISABLED;
        cparams.no_perf = true;

        ctx = llama_init_from_model(model, cparams);
        if (ctx == nullptr) {
            llama_model_free(model);
            return 0;
        }

        auto * session = new Session();
        session->model = model;
        session->ctx = ctx;
        session->vocab = llama_model_get_vocab(model);
        session->n_ctx = static_cast<int32_t>(llama_n_ctx(ctx));
        return static_cast<jlong>(reinterpret_cast<intptr_t>(session));
    } catch (const std::exception & e) {
        note_problem(std::string("Vulkan load failed: ") + e.what());
        free_partial(ctx, model);
        return 0;
    } catch (...) {
        note_problem("Vulkan load failed: unknown native error");
        free_partial(ctx, model);
        return 0;
    }
}

JNIEXPORT void JNICALL
Java_com_corejbh_coradian_ai_LlamaBridge_nativeFree(JNIEnv *, jobject, jlong handle) {
    Session * session = as_session(handle);
    if (session == nullptr) return;
    // A generation running on another thread owns the context; wait for it to
    // notice the cancel flag before tearing the context down under it.
    session->cancel.store(true);
    for (int i = 0; i < 400 && session->busy.load(); ++i) {
        usleep(5000);
    }
    // Teardown talks to the same driver that may have just thrown, so it is
    // caught too: this session is being discarded either way.
    try {
        if (session->ctx != nullptr) llama_free(session->ctx);
        if (session->model != nullptr) llama_model_free(session->model);
    } catch (const std::exception & e) {
        note_problem(std::string("native free failed: ") + e.what());
    } catch (...) {
        note_problem("native free failed: unknown native error");
    }
    delete session;
}

JNIEXPORT void JNICALL
Java_com_corejbh_coradian_ai_LlamaBridge_nativeCancel(JNIEnv *, jobject, jlong handle) {
    Session * session = as_session(handle);
    if (session != nullptr) session->cancel.store(true);
}

JNIEXPORT jint JNICALL
Java_com_corejbh_coradian_ai_LlamaBridge_nativeContextSize(JNIEnv *, jobject, jlong handle) {
    Session * session = as_session(handle);
    return session != nullptr ? session->n_ctx : 0;
}

JNIEXPORT jint JNICALL
Java_com_corejbh_coradian_ai_LlamaBridge_nativeCountTokens(JNIEnv * env, jobject, jlong handle,
                                                           jstring text) {
    Session * session = as_session(handle);
    if (session == nullptr) return -1;
    std::vector<llama_token> tokens;
    if (!tokenize(session->vocab, to_string(env, text), tokens)) return -1;
    return static_cast<jint>(tokens.size());
}

/**
 * Applies the model's built-in chat template to the given messages.
 *
 * Kotlin sends the conversation as two parallel arrays, so nothing here has to
 * guess at delimiters. When the GGUF carries no template, a neutral fallback is
 * used so a model that only understands raw text still gets a usable prompt.
 */
JNIEXPORT jstring JNICALL
Java_com_corejbh_coradian_ai_LlamaBridge_nativeFormatChat(JNIEnv * env, jobject, jlong handle,
                                                          jobjectArray roles,
                                                          jobjectArray contents,
                                                          jboolean add_assistant) {
    Session * session = as_session(handle);
    if (session == nullptr) return to_jstring(env, "");

    const jsize count = env->GetArrayLength(roles);
    std::vector<std::string> role_strings;
    std::vector<std::string> content_strings;
    role_strings.reserve(static_cast<size_t>(count));
    content_strings.reserve(static_cast<size_t>(count));
    size_t total_chars = 0;
    for (jsize i = 0; i < count; ++i) {
        auto role = static_cast<jstring>(env->GetObjectArrayElement(roles, i));
        auto content = static_cast<jstring>(env->GetObjectArrayElement(contents, i));
        role_strings.push_back(to_string(env, role));
        content_strings.push_back(to_string(env, content));
        total_chars += content_strings.back().size();
        env->DeleteLocalRef(role);
        env->DeleteLocalRef(content);
    }

    std::vector<llama_chat_message> messages;
    messages.reserve(static_cast<size_t>(count));
    for (jsize i = 0; i < count; ++i) {
        messages.push_back(llama_chat_message{role_strings[i].c_str(), content_strings[i].c_str()});
    }

    const char * tmpl = llama_model_chat_template(session->model, nullptr);
    if (tmpl == nullptr) {
        // No template in the GGUF: a plain transcript still works for the small
        // instruct models this app targets.
        std::string plain;
        for (jsize i = 0; i < count; ++i) {
            plain += role_strings[i];
            plain += ": ";
            plain += content_strings[i];
            plain += "\n";
        }
        if (add_assistant) plain += "assistant: ";
        return to_jstring(env, plain);
    }

    std::vector<char> buffer(total_chars * 2 + 4096 + static_cast<size_t>(count) * 256);
    int32_t needed = llama_chat_apply_template(tmpl, messages.data(), messages.size(),
                                               add_assistant == JNI_TRUE,
                                               buffer.data(), static_cast<int32_t>(buffer.size()));
    if (needed < 0) {
        return to_jstring(env, "");
    }
    if (static_cast<size_t>(needed) > buffer.size()) {
        buffer.resize(static_cast<size_t>(needed) + 1024);
        needed = llama_chat_apply_template(tmpl, messages.data(), messages.size(),
                                           add_assistant == JNI_TRUE,
                                           buffer.data(), static_cast<int32_t>(buffer.size()));
        if (needed < 0) return to_jstring(env, "");
    }
    return to_jstring(env, std::string(buffer.data(), static_cast<size_t>(needed)));
}

/**
 * Runs one generation over `prompt` (already formatted) and streams pieces into
 * `sink.onToken(String)`. Returns the whole generated text.
 *
 * `sink.onToken` returning false stops the loop immediately — that is how the
 * Kotlin side ends a turn on a stop marker or a user cancel without waiting for
 * the model to finish.
 */
JNIEXPORT jstring JNICALL
Java_com_corejbh_coradian_ai_LlamaBridge_nativeGenerate(JNIEnv * env, jobject, jlong handle,
                                                        jstring prompt, jint max_tokens,
                                                        jfloat temperature, jfloat top_p,
                                                        jobject sink) {
    Session * session = as_session(handle);
    if (session == nullptr) return to_jstring(env, "");

    bool expected = false;
    if (!session->busy.compare_exchange_strong(expected, true)) {
        return to_jstring(env, "");
    }
    session->cancel.store(false);

    // The turn owns the context until this function returns, and the busy flag
    // has to come back on every path out — including the exception path, or one
    // failed Vulkan decode would leave the engine permanently "busy".
    struct BusyGuard {
        Session * session;
        ~BusyGuard() { session->busy.store(false); }
    } busy_guard{session};

    std::string output;
    std::string error;

    // A driver failure inside llama_decode throws out of vulkan.hpp; uncaught it
    // would reach std::terminate() and take the app down with it. Here it ends
    // the turn instead: the reason is kept for the settings screen, and
    // DECODE_FAILED is the marker Kotlin already handles — on a model loaded with
    // GPU layers it frees the handle, reloads the same file on the CPU, and asks
    // again, so the question is answered rather than failed.
    try {
        jclass sink_class = sink != nullptr ? env->GetObjectClass(sink) : nullptr;
        jmethodID on_token = nullptr;
        if (sink_class != nullptr) {
            on_token = env->GetMethodID(sink_class, "onToken", "(Ljava/lang/String;)Z");
        }

        std::vector<llama_token> tokens;
        if (!tokenize(session->vocab, to_string(env, prompt), tokens)) {
            return to_jstring(env, "");
        }

        const int32_t room = session->n_ctx - 16;
        if (static_cast<int32_t>(tokens.size()) >= room) {
            // Signal "the conversation no longer fits" to the caller.
            return to_jstring(env, "\u0001CONTEXT_FULL");
        }

        llama_synchronize(session->ctx);
        llama_memory_clear(llama_get_memory(session->ctx), true);

        const int32_t n_batch = static_cast<int32_t>(llama_n_batch(session->ctx));
        for (size_t offset = 0; offset < tokens.size();) {
            if (session->cancel.load()) break;
            const int32_t chunk = static_cast<int32_t>(
                std::min<size_t>(static_cast<size_t>(n_batch), tokens.size() - offset));
            llama_batch batch = llama_batch_get_one(tokens.data() + offset, chunk);
            if (llama_decode(session->ctx, batch) != 0) {
                error = "DECODE_FAILED";
                break;
            }
            offset += static_cast<size_t>(chunk);
        }

        if (error.empty()) {
            llama_sampler_chain_params sparams = llama_sampler_chain_default_params();
            sparams.no_perf = true;
            llama_sampler * chain = llama_sampler_chain_init(sparams);
            // The chain is freed however this block ends, so a decode that throws
            // mid-answer does not leak a sampler chain per failed turn.
            struct SamplerGuard {
                llama_sampler * chain;
                ~SamplerGuard() {
                    if (chain != nullptr) llama_sampler_free(chain);
                }
            } sampler_guard{chain};
            // Penalties come first: a small model that repeats a token drifts into
            // Chinese characters and then loops on them. 256 tokens of history at
            // 1.1 breaks the loop without flattening ordinary Korean vocabulary.
            llama_sampler_chain_add(chain, llama_sampler_init_penalties(
                llama_vocab_n_tokens(session->vocab), 256, 1.1f, 0.0f, 0.0f));
            llama_sampler_chain_add(chain, llama_sampler_init_top_k(40));
            llama_sampler_chain_add(chain, llama_sampler_init_top_p(top_p > 0.f ? top_p : 0.95f, 1));
            llama_sampler_chain_add(chain,
                llama_sampler_init_temp(temperature > 0.f ? temperature : 0.7f));
            llama_sampler_chain_add(chain, llama_sampler_init_dist(LLAMA_DEFAULT_SEED));

            std::string scratch;
            // Bytes of the last token that did not end on a codepoint boundary. They
            // wait here for the rest of the character instead of becoming '?'.
            std::string pending;
            bool stopped = false;
            for (int32_t generated = 0; generated < max_tokens; ++generated) {
                if (session->cancel.load()) break;

                const llama_token id = llama_sampler_sample(chain, session->ctx, -1);
                if (llama_vocab_is_eog(session->vocab, id)) break;
                llama_sampler_accept(chain, id);

                const char * piece = piece_of(session->vocab, id, scratch);
                if (piece == nullptr) break;
                const size_t piece_len = scratch.size();
                if (piece_len > 0) {
                    pending.append(piece, piece_len);
                    // A Korean syllable is three bytes and the tokenizer may hand it
                    // over in pieces. Only a prefix that ends on a codepoint boundary
                    // is decoded and streamed; the rest waits for the next token.
                    const size_t complete = coradian::utf8::complete_prefix(pending);
                    if (complete > 0) {
                        const std::string ready = pending.substr(0, complete);
                        pending.erase(0, complete);
                        output.append(ready);
                        if (on_token != nullptr) {
                            jstring java_piece = to_jstring(env, ready);
                            jboolean keep_going = env->CallBooleanMethod(sink, on_token, java_piece);
                            env->DeleteLocalRef(java_piece);
                            if (env->ExceptionCheck()) {
                                env->ExceptionClear();
                                stopped = true;
                            }
                            if (keep_going == JNI_FALSE) stopped = true;
                        }
                        if (stopped) break;
                    }
                }

                llama_token next = id;
                llama_batch batch = llama_batch_get_one(&next, 1);
                if (llama_decode(session->ctx, batch) != 0) break;
            }
            // `pending` can only hold the start of a character the model never
            // finished (a stop token in the middle of a syllable). There is no text
            // to show for it, so it is dropped rather than shown as a replacement
            // mark — and `output` is trimmed too, so both sides agree.
        }
    } catch (const std::exception & e) {
        note_problem(std::string("Vulkan decode failed: ") + e.what());
        error = "DECODE_FAILED";
    } catch (...) {
        note_problem("Vulkan decode failed: unknown native error");
        error = "DECODE_FAILED";
    }

    if (!error.empty()) {
        return to_jstring(env, std::string("\u0001") + error);
    }
    return to_jstring(env, output);
}

}  // extern "C"
