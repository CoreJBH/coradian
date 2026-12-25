// What of the last prompt can be kept, as plain arithmetic.
//
// Reading a prompt is the hottest and slowest part of a short answer: every token
// of it goes through the whole model before the first word appears. Two turns of a
// chat share most of their prompt (the instructions, the older messages), so the
// engine keeps what it has read and reads only the part that is new.
//
// How far back it can go depends on the model. A plain attention cache can be cut
// at any token. A model with a running state (Qwen3.5 mixes one in) cannot be
// rewound, only put back to a point that was saved on the way; those points are the
// checkpoints. This header decides, and coradian_llama.cpp does. It includes
// nothing of llama.cpp, so tools/prefix_cache_test.cpp can check it on any computer.
#pragma once

#include <algorithm>
#include <cstddef>
#include <cstdint>
#include <vector>

namespace coradian::prefix {

/** Where reading starts again, and how the context gets there. */
struct Plan {
    /** Tokens of the new prompt that are already in the context. */
    size_t keep = 0;

    enum class Way {
        CLEAR,     // nothing can be kept
        CONTINUE,  // the context already ends exactly at `keep`
        TRIM,      // cut the attention cache back to `keep`
        RESTORE    // put the checkpoint at `keep` back
    } way = Way::CLEAR;

    bool operator==(const Plan & other) const { return keep == other.keep && way == other.way; }
};

template <typename Token>
size_t common_prefix(const std::vector<Token> & a, const std::vector<Token> & b) {
    const size_t limit = std::min(a.size(), b.size());
    size_t i = 0;
    while (i < limit && a[i] == b[i]) ++i;
    return i;
}

/**
 * @param read        the tokens the context holds, in order
 * @param intact      false after a stopped or failed decode: what follows the last
 *                    checkpoint is then in an unknown state
 * @param next        the prompt to answer
 * @param can_trim    the model's memory can be cut at any token
 * @param checkpoints token counts at which the state was saved
 */
template <typename Token>
Plan plan(const std::vector<Token> & read, bool intact, const std::vector<Token> & next,
          bool can_trim, const std::vector<size_t> & checkpoints) {
    Plan none;
    if (next.empty()) return none;
    // The last token is always read again: its output is what the answer starts from.
    const size_t shared = std::min(common_prefix(read, next), next.size() - 1);
    if (shared == 0) return none;
    if (intact && shared == read.size()) return {shared, Plan::Way::CONTINUE};
    if (can_trim) return {shared, Plan::Way::TRIM};
    size_t best = 0;
    for (const size_t point : checkpoints) {
        if (point <= shared && point > best) best = point;
    }
    if (best == 0) return none;
    return {best, Plan::Way::RESTORE};
}

/**
 * The token count at which message `index` begins, 0 when it is not found.
 *
 * Chat templates open every message with the same control token (`<|im_start|>`), so
 * messages are counted by it. A template that begins with anything else gives 0,
 * and the caller then simply has fewer points to come back to.
 */
template <typename Token>
size_t message_start(const std::vector<Token> & tokens, Token opener, size_t index) {
    if (tokens.empty() || tokens.front() != opener) return 0;
    size_t seen = 0;
    for (size_t i = 0; i < tokens.size(); ++i) {
        if (tokens[i] != opener) continue;
        if (seen == index) return i;
        ++seen;
    }
    return 0;
}

/** The next place reading has to stop: a batch's end, or a point to be saved. */
inline size_t next_stop(size_t position, size_t end, size_t batch, const std::vector<size_t> & marks) {
    size_t stop = std::min(end, position + batch);
    for (const size_t mark : marks) {
        if (mark > position && mark < stop) stop = mark;
    }
    return stop;
}

}  // namespace coradian::prefix
