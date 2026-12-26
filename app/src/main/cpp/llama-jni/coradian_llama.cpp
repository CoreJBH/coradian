// JNI bridge to llama.cpp for Coradian's on-device agent.
//
// The Kotlin side owns all policy — which model is loaded, what the prompt
// looks like, which tools exist, when to unload. This file does exactly six
// things: read a GGUF header, load a GGUF, apply the model's own chat template,
// keep the part of a prompt that comes back, run a token loop that streams pieces
// back to Kotlin, and free everything. No
// prompt text and no generated text is ever written to a file or a log here.
//
// v1.1.1 replaced llama.cpp b6300, which could not read the Qwen3.5 family: its
// GGUF declares `general.architecture = qwen35`, an architecture b6300 had never
// heard of, so llama_model_load_from_file() returned NULL for a file that was
// downloaded perfectly. The bundled tree is now llama.cpp v1.1.1 (qwen35,
// qwen35moe and qwen3next included), and a failed load now returns the engine's
// own reason — bad magic, unknown architecture, or out of memory — instead of a
// single opaque NULL.
//
// v1.1.9 removed the Vulkan GPU backend. On a Galaxy device it computed slower
// than the CPU, kept the phone warm, and produced broken tokens; nothing in
// v1.1.8's guard rails made it worth the size. The engine is CPU only now: the
// library no longer registers a GPU device, no weights are offloaded, and the
// settings screen has no GPU switch to flip.

#include <jni.h>

#include <algorithm>
#include <atomic>
#include <chrono>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <memory>
#include <mutex>
#include <string>
#include <vector>
#include <sched.h>
#include <unistd.h>

#include "ggml-cpu.h"
#include "llama.h"
#include "prefix_cache.h"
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
 * The log callback only sees what ggml prints; a C++ exception thrown out of the
 * engine never reaches it, so the catch blocks below put the exception's own
 * words here instead. Kotlin reads this with nativeLastError().
 */
void note_problem(const std::string & text) {
    std::lock_guard<std::mutex> lock(g_problem_mutex);
    g_last_problem = text.size() > 400 ? text.substr(0, 400) : text;
}

/** Frees whatever a failed load already allocated.
 *
 * Never throws: this runs inside a catch block, and an exception escaping it
 * would reach std::terminate() — the exact crash these catch blocks exist to
 * prevent. The engine can fail again while the buffers are torn down.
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

/** The running state of the model after `tokens` tokens of the prompt. */
struct Checkpoint {
    // STABLE: after the rules that never change. RULES: after the system message, with the
    // day in it. HISTORY: where the next question begins. PROMPT: before the answer.
    enum class Kind { STABLE, RULES, HISTORY, PROMPT };
    Kind kind = Kind::RULES;
    size_t tokens = 0;
    std::vector<uint8_t> state;
};

struct Session {
    llama_model * model = nullptr;
    llama_context * ctx = nullptr;
    const llama_vocab * vocab = nullptr;
    ggml_threadpool * threads = nullptr;
    std::atomic<bool> cancel{false};
    std::atomic<bool> busy{false};
    int32_t n_ctx = 0;

    // Asked for by the app at any time, applied by the turn between two decodes.
    std::atomic<int32_t> want_write{4};
    std::atomic<int32_t> want_read{4};
    int32_t max_threads = 4;
    uint64_t cores = 0;

    // What the context holds. Touched only by the turn that owns the context.
    std::vector<llama_token> read;
    // The same as text, or empty when that is not known. What the model wrote need not come
    // apart into the tokens it wrote it in, so a prompt that goes on from here is compared as
    // text, and the tokens stay what they are.
    std::string said;
    bool intact = true;
    bool can_trim = false;
    std::vector<Checkpoint> checkpoints;

    // The last generation, for the line under an answer.
    std::atomic<int64_t> prompt_tokens{0};
    std::atomic<int64_t> kept_tokens{0};
    std::atomic<int64_t> read_micros{0};
    std::atomic<int64_t> written_tokens{0};
    std::atomic<int64_t> write_micros{0};
};

/**
 * Keeps the calling thread off the slow cores while it lives, then puts it back.
 *
 * The thread that asks for a decode does a share of the work itself, and it belongs to
 * Kotlin's pool: other jobs run on it afterwards, so what is changed here is undone.
 * With `cores` 0 it only does the undoing, for a call that may change the affinity.
 */
class OnFastCores {
public:
    explicit OnFastCores(uint64_t cores) {
        saved_ = sched_getaffinity(0, sizeof(before_), &before_) == 0;
        if (!saved_ || cores == 0) return;
        cpu_set_t wanted;
        CPU_ZERO(&wanted);
        for (int core = 0; core < 64; ++core) {
            if ((cores >> core) & 1u) CPU_SET(core, &wanted);
        }
        // Refused is fine: the system then places the thread itself, as it always did.
        sched_setaffinity(0, sizeof(wanted), &wanted);
    }
    ~OnFastCores() {
        if (saved_) sched_setaffinity(0, sizeof(before_), &before_);
    }
    OnFastCores(const OnFastCores &) = delete;
    OnFastCores & operator=(const OnFastCores &) = delete;

private:
    cpu_set_t before_{};
    bool saved_ = false;
};

int64_t now_micros() {
    return std::chrono::duration_cast<std::chrono::microseconds>(
        std::chrono::steady_clock::now().time_since_epoch()).count();
}

/** Moves the context to the thread counts asked for last. Cheap: two integers. */
void apply_threads(Session * session) {
    const int32_t most = session->max_threads;
    llama_set_n_threads(session->ctx,
                        std::clamp(session->want_write.load(), 1, most),
                        std::clamp(session->want_read.load(), 1, most));
}

void forget(Session * session) {
    llama_memory_clear(llama_get_memory(session->ctx), true);
    session->read.clear();
    session->said.clear();
    session->intact = true;
}

/**
 * Saves the running state after the tokens read so far.
 *
 * One of each kind is kept: after the rules, before the newest question, and at the
 * end of the prompt. For Qwen3.5-2B each is about 20 MB.
 */
void save_checkpoint(Session * session, Checkpoint::Kind kind) {
    if (session->can_trim) return;
    auto & all = session->checkpoints;
    all.erase(std::remove_if(all.begin(), all.end(), [&](const Checkpoint & c) {
        return c.kind == kind;
    }), all.end());
    const size_t size = llama_state_seq_get_size_ext(session->ctx, 0, LLAMA_STATE_SEQ_FLAGS_PARTIAL_ONLY);
    if (size == 0) return;
    Checkpoint point;
    point.kind = kind;
    point.tokens = session->read.size();
    point.state.resize(size);
    if (llama_state_seq_get_data_ext(session->ctx, point.state.data(), size, 0,
                                     LLAMA_STATE_SEQ_FLAGS_PARTIAL_ONLY) != size) return;
    all.push_back(std::move(point));
}

/** Brings the context to the longest part of `next` it can keep; returns its length. */
size_t rewind_to_shared(Session * session, const std::vector<llama_token> & next) {
    std::vector<size_t> points;
    for (const auto & point : session->checkpoints) points.push_back(point.tokens);
    const auto plan = coradian::prefix::plan(session->read, session->intact, next,
                                             session->can_trim, points);
    using Way = coradian::prefix::Plan::Way;
    const llama_memory_t memory = llama_get_memory(session->ctx);
    const auto position = static_cast<llama_pos>(plan.keep);
    bool ready = false;
    if (plan.way == Way::CONTINUE) {
        ready = true;
    } else if (plan.way == Way::TRIM) {
        ready = llama_memory_seq_rm(memory, 0, position, -1);
    } else if (plan.way == Way::RESTORE) {
        for (const auto & point : session->checkpoints) {
            if (point.tokens != plan.keep) continue;
            ready = llama_state_seq_set_data_ext(session->ctx, point.state.data(), point.state.size(), 0,
                                                 LLAMA_STATE_SEQ_FLAGS_PARTIAL_ONLY) == point.state.size() &&
                    llama_memory_seq_rm(memory, 0, position, -1);
            break;
        }
    }
    // Believe the engine, not the plan: a wrong position would be a silent wrong answer.
    if (ready && llama_memory_seq_pos_max(memory, 0) != position - 1) ready = false;
    if (!ready) {
        forget(session);
        session->checkpoints.clear();
        return 0;
    }
    if (plan.keep != session->read.size()) session->said.clear();
    session->read.resize(plan.keep);
    session->intact = true;
    // A point past the shared part belongs to a conversation that is gone.
    auto & all = session->checkpoints;
    all.erase(std::remove_if(all.begin(), all.end(), [&](const Checkpoint & c) {
        return c.tokens > plan.keep;
    }), all.end());
    return plan.keep;
}

enum class Reading { DONE, CANCELLED, FAILED };

/**
 * Reads what the context does not hold yet of `tokens`, and saves the state after the
 * rules and after the history on the way; 0 or a place already passed for neither.
 */
Reading read_rest(Session * session, std::vector<llama_token> & tokens, size_t rules_end, size_t history_end) {
    const std::vector<size_t> marks = {rules_end, history_end};
    const size_t n_batch = llama_n_batch(session->ctx);
    if (session->read.size() < tokens.size()) session->said.clear();
    while (session->read.size() < tokens.size()) {
        if (session->cancel.load()) return Reading::CANCELLED;
        apply_threads(session);
        const size_t offset = session->read.size();
        const size_t stop = coradian::prefix::next_stop(offset, tokens.size(), n_batch, marks);
        llama_batch batch = llama_batch_get_one(tokens.data() + offset, static_cast<int32_t>(stop - offset));
        // Until it returns, the context is neither here nor there.
        session->intact = false;
        if (llama_decode(session->ctx, batch) != 0) {
            // A cancelled decode returns non-zero too, and is no failure.
            return session->cancel.load() ? Reading::CANCELLED : Reading::FAILED;
        }
        session->intact = true;
        session->read.insert(session->read.end(), tokens.begin() + static_cast<std::ptrdiff_t>(offset),
                             tokens.begin() + static_cast<std::ptrdiff_t>(stop));
        if (stop == rules_end) save_checkpoint(session, Checkpoint::Kind::RULES);
        if (stop == history_end && history_end != rules_end) {
            save_checkpoint(session, Checkpoint::Kind::HISTORY);
        }
    }
    return Reading::DONE;
}

/** What opens a saved state. The file is this app's own and is read by the build that wrote it. */
struct StateHeader {
    uint64_t magic;
    uint64_t tokens;
    uint64_t bytes;
    uint64_t sum;
};
constexpr uint64_t STATE_MAGIC = 0x3153454c55524f43ull;  // "CORULES1"

/** A sum that a file cut short or damaged does not match. Not a protection against anyone. */
uint64_t sum_of(const void * data, size_t size, uint64_t sum = 0xcbf29ce484222325ull) {
    const auto * bytes = static_cast<const uint8_t *>(data);
    for (size_t i = 0; i < size; i += sizeof(uint64_t)) {
        uint64_t word = 0;
        std::memcpy(&word, bytes + i, std::min(sizeof(word), size - i));
        sum = (sum ^ word) * 0x100000001b3ull;
        sum ^= sum >> 32;
    }
    return sum;
}

struct FileCloser {
    void operator()(std::FILE * file) const { std::fclose(file); }
};
using File = std::unique_ptr<std::FILE, FileCloser>;

/**
 * Puts the context where it was after reading `tokens`, from a file written then.
 *
 * The engine's own reader ends the whole app over a file that was cut short, so nothing
 * reaches it before the length, the sum and the words have been checked here.
 */
bool recall(Session * session, const std::vector<llama_token> & tokens, const std::string & path) {
    if (path.empty()) return false;
    const File file(std::fopen(path.c_str(), "rb"));
    if (file == nullptr) return false;
    const auto refuse = [&]() {
        forget(session);
        unlink(path.c_str());
        return false;
    };
    StateHeader header{};
    if (std::fread(&header, sizeof(header), 1, file.get()) != 1 || header.magic != STATE_MAGIC ||
        header.tokens != tokens.size()) return refuse();
    std::vector<llama_token> held(tokens.size());
    if (std::fread(held.data(), sizeof(llama_token), held.size(), file.get()) != held.size() ||
        held != tokens) return refuse();
    const long start = std::ftell(file.get());
    if (start < 0 || std::fseek(file.get(), 0, SEEK_END) != 0) return refuse();
    const long end = std::ftell(file.get());
    if (end <= start || static_cast<uint64_t>(end - start) != header.bytes ||
        std::fseek(file.get(), start, SEEK_SET) != 0) return refuse();
    std::vector<uint8_t> state(static_cast<size_t>(header.bytes));
    if (std::fread(state.data(), 1, state.size(), file.get()) != state.size() ||
        sum_of(state.data(), state.size()) != header.sum) return refuse();

    forget(session);
    if (llama_state_seq_set_data(session->ctx, state.data(), state.size(), 0) != state.size() ||
        llama_memory_seq_pos_max(llama_get_memory(session->ctx), 0) !=
            static_cast<llama_pos>(tokens.size()) - 1) return refuse();
    session->read = tokens;
    session->intact = true;
    session->checkpoints.clear();
    save_checkpoint(session, Checkpoint::Kind::STABLE);
    return true;
}

/** Writes the state after `tokens` beside `path` and moves it there whole, or not at all. */
void remember(Session * session, const std::vector<llama_token> & tokens, const std::string & path) {
    if (path.empty()) return;
    std::vector<uint8_t> state(llama_state_seq_get_size(session->ctx, 0));
    if (state.empty() || llama_state_seq_get_data(session->ctx, state.data(), state.size(), 0) != state.size()) return;
    const StateHeader header{STATE_MAGIC, tokens.size(), state.size(), sum_of(state.data(), state.size())};
    const std::string draft = path + ".part";
    bool whole = false;
    {
        File file(std::fopen(draft.c_str(), "wb"));
        if (file == nullptr) return;
        whole = std::fwrite(&header, sizeof(header), 1, file.get()) == 1 &&
            std::fwrite(tokens.data(), sizeof(llama_token), tokens.size(), file.get()) == tokens.size() &&
            std::fwrite(state.data(), 1, state.size(), file.get()) == state.size() &&
            std::fflush(file.get()) == 0;
    }
    if (!whole || std::rename(draft.c_str(), path.c_str()) != 0) unlink(draft.c_str());
}

/**
 * Asked by the engine between the steps of a decode, so a cancel also stops a
 * long prompt in the middle: a 512-token batch takes many seconds on a phone,
 * and the token loop looks at the flag only between batches.
 */
bool should_abort(void * data) {
    return static_cast<Session *>(data)->cancel.load();
}

Session * as_session(jlong handle) {
    return reinterpret_cast<Session *>(static_cast<intptr_t>(handle));
}

void install_log_callback() {
    llama_log_set(log_callback, nullptr);
}

// Tokenizes into `out`; returns false when the prompt does not fit.
/** `opens` is true for a text a context begins with: some models want a token of their own there. */
bool tokenize(const llama_vocab * vocab, const std::string & text, std::vector<llama_token> & out,
              bool opens = true) {
    int32_t needed = llama_tokenize(vocab, text.c_str(), static_cast<int32_t>(text.size()),
                                    nullptr, 0, opens, true);
    if (needed == INT32_MIN) return false;
    if (needed < 0) needed = -needed;
    if (needed <= 0) return true;
    out.resize(static_cast<size_t>(needed) + 8);
    int32_t written = llama_tokenize(vocab, text.c_str(), static_cast<int32_t>(text.size()),
                                     out.data(), static_cast<int32_t>(out.size()), opens, true);
    if (written < 0) return false;
    out.resize(static_cast<size_t>(written));
    return true;
}

/** `text` as tokens, those the context already holds first when `text` goes on from them. */
bool tokens_of(const Session * session, const std::string & text, std::vector<llama_token> & out) {
    const std::string & said = session->said;
    if (session->intact && !said.empty() && text.size() >= said.size() &&
        text.compare(0, said.size(), said) == 0) {
        std::vector<llama_token> rest;
        if (text.size() > said.size() && !tokenize(session->vocab, text.substr(said.size()), rest, false)) return false;
        out = session->read;
        out.insert(out.end(), rest.begin(), rest.end());
        return true;
    }
    return tokenize(session->vocab, text, out);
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
    llama_backend_init();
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
                                                    jint n_ctx, jint read_threads, jint write_threads,
                                                    jlong cores, jint n_batch, jboolean repack) {
    const std::string model_path = to_string(env, path);
    if (model_path.empty()) return 0;

    // Nothing below may throw across the JNI boundary.
    //
    // A C++ exception leaving a JNI method calls std::terminate() — the app
    // dies with SIGABRT before Kotlin sees anything, which is how v1.1.7 "just
    // closed" when a question was asked with the GPU on. The Vulkan backend is
    // gone in v1.1.9, but the engine is third-party C++ and the boundary rule
    // is the same: every path out of this function is inside a catch, so a
    // failed load is 0 with the exception's words kept in g_last_problem for
    // AiEngine, which reports them instead of the process dying.
    llama_model * model = nullptr;
    llama_context * ctx = nullptr;
    try {
        // The threads that lay out the weights are started from here and stay where this
        // one is, so it goes to the fast cores for the time of the load.
        const OnFastCores while_loading(static_cast<uint64_t>(cores));
        install_log_callback();
        llama_backend_init();
        clear_problem();

        llama_model_params mparams = llama_model_default_params();
        // No weights leave the CPU. The GPU backend is not compiled in, and an
        // explicit empty device list keeps llama.cpp from choosing a device of
        // its own if one is ever registered again: with `devices == nullptr` it
        // picks every backend it has, and v1.1.8 learned the hard way that a
        // device picked for you changes the arithmetic whether or not layers
        // are offloaded to it.
        static ggml_backend_dev_t cpu_only_devices[] = { nullptr };
        mparams.devices = cpu_only_devices;
        mparams.n_gpu_layers = 0;
        mparams.load_mode = LLAMA_LOAD_MODE_MMAP;
        mparams.check_tensors = false;
        // Repacking lays the weights out for the phone's matrix instructions, which
        // is most of the speed they bring. The copy is ordinary memory instead of a
        // mapped file the system can drop, so the app asks for it only with room.
        mparams.use_extra_bufts = repack == JNI_TRUE;

        model = llama_model_load_from_file(model_path.c_str(), mparams);
        if (model == nullptr) return 0;

        llama_context_params cparams = llama_context_default_params();
        cparams.n_ctx = static_cast<uint32_t>(n_ctx > 0 ? n_ctx : 4096);
        cparams.n_batch = static_cast<uint32_t>(n_batch > 0 ? n_batch : 512);
        cparams.n_ubatch = static_cast<uint32_t>(n_batch > 0 ? n_batch : 512);
        const int32_t reading = read_threads > 0 ? read_threads : 4;
        const int32_t writing = write_threads > 0 ? write_threads : reading;
        cparams.n_threads = writing;
        cparams.n_threads_batch = reading;
        cparams.embeddings = false;
        // The KV cache stays in system memory: there is nowhere else for it to
        // go on a CPU-only engine.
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
        session->want_read.store(reading);
        session->want_write.store(writing);
        session->max_threads = std::max(reading, writing);
        session->can_trim = !llama_model_is_recurrent(model) && !llama_model_is_hybrid(model) &&
                            llama_model_n_swa(model) == 0;

        // One set of threads for the life of the model. Without it ggml starts and
        // ends a set for every single token, and the ones waiting between two tokens
        // spin at full clock; `poll = 0` lets them sleep. `cores` leaves out the slow
        // cores: the threads finish each step together, so one of them on a slow core
        // makes all the others wait, spinning. No pool is not an error, only slower.
        const OnFastCores restore_after(0);
        session->cores = static_cast<uint64_t>(cores);
        ggml_threadpool_params pool = ggml_threadpool_params_default(session->max_threads);
        pool.poll = 0;
        for (int core = 0; core < 64; ++core) {
            if ((static_cast<uint64_t>(cores) >> core) & 1u) pool.cpumask[core] = true;
        }
        session->threads = ggml_threadpool_new(&pool);
        if (session->threads != nullptr) {
            llama_attach_threadpool(ctx, session->threads, session->threads);
        }
        llama_set_abort_callback(ctx, should_abort, session);
        return static_cast<jlong>(reinterpret_cast<intptr_t>(session));
    } catch (const std::exception & e) {
        note_problem(std::string("native load failed: ") + e.what());
        free_partial(ctx, model);
        return 0;
    } catch (...) {
        note_problem("native load failed: unknown native error");
        free_partial(ctx, model);
        return 0;
    }
}

/**
 * Asks for other thread counts. A running turn picks them up before its next decode,
 * which is what lets a phone that is getting hot slow down in the middle of an answer.
 */
JNIEXPORT void JNICALL
Java_com_corejbh_coradian_ai_LlamaBridge_nativeSetThreads(JNIEnv *, jobject, jlong handle,
                                                         jint read_threads, jint write_threads) {
    Session * session = as_session(handle);
    if (session == nullptr) return;
    if (read_threads > 0) session->want_read.store(read_threads);
    if (write_threads > 0) session->want_write.store(write_threads);
}

/**
 * The last generation as five numbers: prompt tokens, how many of them were kept from
 * before, microseconds reading the rest, tokens written, microseconds writing them.
 */
JNIEXPORT jlongArray JNICALL
Java_com_corejbh_coradian_ai_LlamaBridge_nativeStats(JNIEnv * env, jobject, jlong handle) {
    Session * session = as_session(handle);
    jlong values[5] = {0, 0, 0, 0, 0};
    if (session != nullptr) {
        values[0] = session->prompt_tokens.load();
        values[1] = session->kept_tokens.load();
        values[2] = session->read_micros.load();
        values[3] = session->written_tokens.load();
        values[4] = session->write_micros.load();
    }
    jlongArray out = env->NewLongArray(5);
    if (out != nullptr) env->SetLongArrayRegion(out, 0, 5, values);
    return out;
}

JNIEXPORT void JNICALL
Java_com_corejbh_coradian_ai_LlamaBridge_nativeFree(JNIEnv *, jobject, jlong handle) {
    Session * session = as_session(handle);
    if (session == nullptr) return;
    // A generation running on another thread owns the context, so it has to be
    // over first, however long that takes: this used to give up after two
    // seconds and free the context under a prompt that was still being read.
    // Kotlin frees only between turns (ModelSlot), so this is the second lock.
    // The flag is set each time round because a generation clears it as it starts.
    while (session->busy.load()) {
        session->cancel.store(true);
        usleep(5000);
    }
    // Teardown talks to the same driver that may have just thrown, so it is
    // caught too: this session is being discarded either way.
    try {
        if (session->ctx != nullptr) llama_free(session->ctx);
        if (session->threads != nullptr) ggml_threadpool_free(session->threads);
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
 * Reads what will open the next prompt, before there is a question: the rules, the day and
 * the chat so far.
 *
 * `stable` is the part of `text` at its front that is the same every day. `state` is where
 * the result of reading that part is kept between two starts of the app; "" for nowhere.
 * With `may_read` false nothing of the stable part is read that is neither here nor in the
 * file, so the caller can decide what to do with a question that is waiting.
 *
 * Returns 0 when it was stopped, failed or would have had to read, 1 when all of it stood in
 * the context, 2 when the stable part came from the file, 3 when the stable part was read,
 * and 4 when only what follows it was.
 */
JNIEXPORT jint JNICALL
Java_com_corejbh_coradian_ai_LlamaBridge_nativeReadAhead(JNIEnv * env, jobject, jlong handle,
                                                         jstring text, jstring stable,
                                                         jstring state, jboolean may_read) {
    Session * session = as_session(handle);
    if (session == nullptr) return 0;
    bool expected = false;
    if (!session->busy.compare_exchange_strong(expected, true)) return 0;
    session->cancel.store(false);
    struct BusyGuard {
        Session * session;
        ~BusyGuard() { session->busy.store(false); }
    } busy_guard{session};

    try {
        const std::string whole = to_string(env, text);
        std::vector<llama_token> tokens;
        if (!tokens_of(session, whole, tokens) || tokens.empty()) return 0;
        if (static_cast<int32_t>(tokens.size()) >= session->n_ctx - 16) return 0;
        if (session->intact && session->read == tokens) {
            session->said = whole;
            return 1;
        }

        const OnFastCores while_reading(session->cores);
        llama_synchronize(session->ctx);

        // Only a front that comes apart the same way alone and in the whole can be kept.
        std::vector<llama_token> front;
        if (!tokenize(session->vocab, to_string(env, stable), front) || front.size() > tokens.size() ||
            !std::equal(front.begin(), front.end(), tokens.begin())) front.clear();

        int how = 4;
        const size_t kept = rewind_to_shared(session, tokens);
        if (front.empty() && kept == 0 && may_read != JNI_TRUE) return 0;
        const std::string path = to_string(env, state);
        if (kept == front.size() && kept > 0) {
            // Read as the end of something longer; from now on it has a file of its own.
            if (!path.empty() && access(path.c_str(), F_OK) != 0) remember(session, front, path);
        } else if (kept < front.size()) {
            if (recall(session, front, path)) {
                how = 2;
            } else {
                if (may_read != JNI_TRUE) return 0;
                session->checkpoints.clear();
                forget(session);
                if (read_rest(session, front, 0, 0) != Reading::DONE) return 0;
                save_checkpoint(session, Checkpoint::Kind::STABLE);
                remember(session, front, path);
                how = 3;
            }
        }
        const size_t rules_end = coradian::prefix::message_start(tokens, tokens.front(), 1);
        if (read_rest(session, tokens, rules_end, 0) != Reading::DONE) return 0;
        save_checkpoint(session, Checkpoint::Kind::HISTORY);
        session->said = whole;
        return how;
    } catch (const std::exception & e) {
        note_problem(std::string("native read ahead failed: ") + e.what());
    } catch (...) {
        note_problem("native read ahead failed: unknown native error");
    }
    session->intact = false;
    return 0;
}

/**
 * Runs one generation over `prompt` (already formatted) and streams pieces into
 * `sink.onToken(String)`. Returns the whole generated text.
 *
 * `sink.onToken` returning false stops the loop immediately — that is how the
 * Kotlin side ends a turn on a stop marker or a user cancel without waiting for
 * the model to finish.
 *
 * `settled` is how many messages at the front of the prompt will be there again, word
 * for word, next time. The state after them is saved, so that the next question starts
 * there instead of at the first word.
 */
JNIEXPORT jstring JNICALL
Java_com_corejbh_coradian_ai_LlamaBridge_nativeGenerate(JNIEnv * env, jobject, jlong handle,
                                                        jstring prompt, jint settled,
                                                        jint max_tokens,
                                                        jfloat temperature, jfloat top_p,
                                                        jint top_k, jfloat repeat_penalty,
                                                        jfloat presence_penalty,
                                                        jstring tool_grammar,
                                                        jobject sink) {
    Session * session = as_session(handle);
    if (session == nullptr) return to_jstring(env, "");

    bool expected = false;
    if (!session->busy.compare_exchange_strong(expected, true)) {
        return to_jstring(env, "");
    }
    session->cancel.store(false);
    session->prompt_tokens.store(0);
    session->kept_tokens.store(0);
    session->read_micros.store(0);
    session->written_tokens.store(0);
    session->write_micros.store(0);

    // The turn owns the context until this function returns, and the busy flag
    // has to come back on every path out — including the exception path, or one
    // failed decode would leave the engine permanently "busy".
    struct BusyGuard {
        Session * session;
        ~BusyGuard() { session->busy.store(false); }
    } busy_guard{session};

    std::string output;
    std::string error;

    // A failure inside llama_decode would otherwise throw through the JNI
    // boundary and reach std::terminate(), taking the app down with it. Here it
    // ends the turn instead: the reason is kept for the settings screen, and
    // DECODE_FAILED is the marker Kotlin already handles.
    try {
        jclass sink_class = sink != nullptr ? env->GetObjectClass(sink) : nullptr;
        jmethodID on_token = nullptr;
        if (sink_class != nullptr) {
            on_token = env->GetMethodID(sink_class, "onToken", "(Ljava/lang/String;)Z");
        }

        const std::string asked = to_string(env, prompt);
        std::vector<llama_token> tokens;
        if (!tokens_of(session, asked, tokens)) {
            return to_jstring(env, "");
        }

        if (tokens.empty()) return to_jstring(env, "");

        const int32_t room = session->n_ctx - 16;
        if (static_cast<int32_t>(tokens.size()) >= room) {
            // Signal "the conversation no longer fits" to the caller.
            return to_jstring(env, "\u0001CONTEXT_FULL");
        }

        const OnFastCores while_generating(session->cores);
        llama_synchronize(session->ctx);
        const int64_t read_started = now_micros();
        const size_t kept = rewind_to_shared(session, tokens);
        session->prompt_tokens.store(static_cast<int64_t>(tokens.size()));
        session->kept_tokens.store(static_cast<int64_t>(kept));

        // Where the state is worth saving: after the rules, which open every prompt,
        // and before the newest question, where the next prompt will part from this one.
        const size_t rules_end = coradian::prefix::message_start(tokens, tokens.front(), 1);
        const size_t history_end = settled > 0
            ? coradian::prefix::message_start(tokens, tokens.front(), static_cast<size_t>(settled)) : 0;
        const Reading reading = read_rest(session, tokens, rules_end, history_end);
        if (reading == Reading::CANCELLED) return to_jstring(env, "");
        if (reading == Reading::FAILED) error = "DECODE_FAILED";
        if (error.empty()) {
            save_checkpoint(session, Checkpoint::Kind::PROMPT);
            session->said = asked;
        }
        session->read_micros.store(now_micros() - read_started);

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
            // Silent until the model opens a tool call; from there on only a well-formed
            // one can be written. A grammar that does not parse leaves the model free.
            const std::string grammar = to_string(env, tool_grammar);
            if (!grammar.empty()) {
                const char * trigger = "[\\s\\S]*?(<tool_call>[\\s\\S]*)";
                llama_sampler * rules = llama_sampler_init_grammar_lazy_patterns(
                    session->vocab, grammar.c_str(), "root", &trigger, 1, nullptr, 0);
                if (rules != nullptr) llama_sampler_chain_add(chain, rules);
                else note_problem("the tool grammar did not parse");
            }
            // Penalties come first: a small model that repeats a token drifts into
            // Chinese characters and then loops on them. They look back 256 tokens; how
            // hard they push is the model's own setting (Sampling.kt).
            llama_sampler_chain_add(chain, llama_sampler_init_penalties(
                llama_vocab_n_tokens(session->vocab), 256,
                repeat_penalty > 0.f ? repeat_penalty : 1.0f, 0.0f, presence_penalty));
            llama_sampler_chain_add(chain, llama_sampler_init_top_k(top_k > 0 ? top_k : 40));
            llama_sampler_chain_add(chain, llama_sampler_init_top_p(top_p > 0.f ? top_p : 0.95f, 1));
            llama_sampler_chain_add(chain,
                llama_sampler_init_temp(temperature > 0.f ? temperature : 0.7f));
            llama_sampler_chain_add(chain, llama_sampler_init_dist(LLAMA_DEFAULT_SEED));

            std::string scratch;
            // Bytes of the last token that did not end on a codepoint boundary. They
            // wait here for the rest of the character instead of becoming '?'.
            std::string pending;
            bool stopped = false;
            const int64_t write_started = now_micros();
            for (int32_t generated = 0; generated < max_tokens; ++generated) {
                if (session->cancel.load()) break;

                const llama_token id = llama_sampler_sample(chain, session->ctx, -1);
                // The call above has told the chain which token it was. Telling it again
                // halved the penalties' window, and a grammar would fail on it.
                if (llama_vocab_is_eog(session->vocab, id)) break;
                session->written_tokens.store(generated + 1);
                session->write_micros.store(now_micros() - write_started);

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
                apply_threads(session);
                session->intact = false;
                if (llama_decode(session->ctx, batch) != 0) break;
                session->intact = true;
                session->read.push_back(id);
                if (!session->said.empty()) session->said.append(scratch, 0, piece_len);
            }
            // `pending` can only hold the start of a character the model never
            // finished (a stop token in the middle of a syllable). There is no text
            // to show for it, so it is dropped rather than shown as a replacement
            // mark — and `output` is trimmed too, so both sides agree.
        }
    } catch (const std::exception & e) {
        note_problem(std::string("native decode failed: ") + e.what());
        error = "DECODE_FAILED";
    } catch (...) {
        note_problem("native decode failed: unknown native error");
        error = "DECODE_FAILED";
    }

    if (!error.empty()) {
        return to_jstring(env, std::string("\u0001") + error);
    }
    return to_jstring(env, output);
}

}  // extern "C"
