// Host test for app/src/main/cpp/llama-jni/prefix_cache.h.
//
//   g++ -std=c++17 -Wall -Wextra -Iapp/src/main/cpp/llama-jni tools/prefix_cache_test.cpp -o /tmp/t && /tmp/t
//
// What the engine keeps between two questions decides how long the phone works before
// the first word, and a wrong decision is not slow but wrong: the model would answer a
// prompt it was never shown. So the decision is checked here, without a model.
#include "prefix_cache.h"

#include <cstdio>
#include <vector>

using namespace coradian::prefix;
using Tokens = std::vector<int>;
using Way = Plan::Way;

static int failures = 0;

static void check(bool ok, const char * what) {
    std::printf("%s  %s\n", ok ? "ok  " : "FAIL", what);
    if (!ok) ++failures;
}

int main() {
    const Tokens rules = {1, 10, 11, 12};               // 1 opens a message
    const Tokens first = {1, 10, 11, 12, 1, 20, 21, 1};  // rules, question, answer header
    const Tokens grown = {1, 10, 11, 12, 1, 20, 21, 1, 30, 31, 1, 40, 1};
    const Tokens other = {1, 10, 11, 12, 1, 90, 91, 1};
    const Tokens foreign = {7, 8, 9};

    check(plan(Tokens{}, true, first, false, {}) == Plan{}, "an empty context keeps nothing");
    check(plan(first, true, Tokens{}, false, {4}) == Plan{}, "an empty prompt keeps nothing");
    check(plan(first, true, foreign, false, {4}) == Plan{}, "a different prompt keeps nothing");

    check(plan(first, true, grown, false, {4}) == Plan{8, Way::CONTINUE}, "a longer prompt goes on where the last ended");
    check(plan(first, false, grown, false, {4}) == Plan{4, Way::RESTORE}, "after a stopped decode it goes back to a saved point");
    check(plan(first, false, grown, false, {}) == Plan{}, "after a stopped decode with no saved point it starts over");

    check(plan(first, true, other, false, {4, 8}) == Plan{4, Way::RESTORE}, "another question goes back to the rules, not past them");
    check(plan(first, true, other, true, {}) == Plan{5, Way::TRIM}, "a cache that can be cut is cut where the two part");
    check(plan(first, true, other, false, {6}) == Plan{}, "a saved point after the shared part is no use");

    check(plan(first, true, first, false, {4, 7}) == Plan{7, Way::RESTORE}, "the same prompt again still reads its last token");
    check(plan(first, true, first, true, {}) == Plan{7, Way::TRIM}, "the same prompt again, cut one short");
    check(plan(first, true, rules, false, {4}) == Plan{}, "a saved point at the very end leaves nothing to read");

    check(message_start(first, 1, 0) == 0, "the first message starts at 0");
    check(message_start(first, 1, 1) == 4, "the second message starts after the rules");
    check(message_start(first, 1, 2) == 7, "the answer header is a message too");
    check(message_start(first, 1, 3) == 0, "a message that is not there is 0");
    check(message_start(foreign, 1, 1) == 0, "a template without the opener is 0");

    check(next_stop(0, 100, 512, {4, 0}) == 4, "reading stops at a mark");
    check(next_stop(4, 100, 512, {4, 0}) == 100, "and goes on past it");
    check(next_stop(0, 2000, 512, {600}) == 512, "a batch is never longer than allowed");
    check(next_stop(512, 2000, 512, {600}) == 600, "a mark inside the next batch shortens it");

    std::printf("%s\n", failures == 0 ? "ALL PASSED" : "FAILED");
    return failures == 0 ? 0 : 1;
}
