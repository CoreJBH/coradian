// Host test for app/src/main/cpp/llama-jni/utf8.h.
//
// The JNI bridge cannot be run without a phone, but the byte handling that
// produced `?鏡?` in the chat is plain C++ and can be: this compiles the header
// on the build host and checks that a Korean syllable split across tokens is
// held back instead of turned into a replacement mark, that the round trip
// through UTF-16 keeps Korean, Hanja and emoji intact, and that an unpaired
// surrogate degrades to U+FFFD rather than breaking the string.
//
//   g++ -std=c++17 -Wall -Wextra -I app/src/main/cpp/llama-jni \
//       tools/utf8_test.cpp -o /tmp/utf8_test && /tmp/utf8_test

#include <cstdio>
#include <string>

#include "utf8.h"

namespace {

int failures = 0;

void check(bool ok, const char * what, int line) {
    if (ok) return;
    std::printf("FAIL line %d: %s\n", line, what);
    ++failures;
}

#define CHECK(expression) check((expression), #expression, __LINE__)

const char * HAN = "\xED\x95\x9C";        // 한
const char * NA = "\xEB\x82\x98";         // 나
const char * GYEONG = "\xEA\xB2\xBD";     // 경
const char * MIRROR = "\xE9\x8F\xA1";     // 鏡 (the Hanja that leaked in)
const char * GRIN = "\xF0\x9F\x98\x80";   // 😀

}  // namespace

int main() {
    const std::string han(HAN);
    CHECK(han.size() == 3);

    // A whole character, and every partial prefix of it, ends where it should.
    CHECK(coradian::utf8::complete_prefix(han) == 3);
    CHECK(coradian::utf8::complete_prefix(han.substr(0, 1)) == 0);
    CHECK(coradian::utf8::complete_prefix(han.substr(0, 2)) == 0);

    // "한" split 1|2 across two tokens, then "나": the first token emits nothing,
    // the second completes 한 and emits it plus the whole of 나.
    std::string stream = han.substr(0, 1);
    CHECK(coradian::utf8::complete_prefix(stream) == 0);
    stream += han.substr(1) + NA;
    CHECK(coradian::utf8::complete_prefix(stream) == 6);

    // The same split 2|1.
    stream = han.substr(0, 2);
    CHECK(coradian::utf8::complete_prefix(stream) == 0);
    stream += han.substr(2);
    CHECK(coradian::utf8::complete_prefix(stream) == 3);

    // ASCII is never held back, and mixed text ends on the Korean boundary.
    CHECK(coradian::utf8::complete_prefix("abc") == 3);
    std::string mixed = std::string("ab") + han.substr(0, 1);
    CHECK(coradian::utf8::complete_prefix(mixed) == 2);
    mixed += han.substr(1) + GYEONG;
    CHECK(coradian::utf8::complete_prefix(mixed) == 2 + 3 + 3);

    // A four-byte character waits for all four bytes.
    const std::string grin(GRIN);
    CHECK(grin.size() == 4);
    for (size_t kept = 0; kept < 3; ++kept) {
        CHECK(coradian::utf8::complete_prefix(grin.substr(0, kept)) == 0);
    }
    CHECK(coradian::utf8::complete_prefix(grin) == 4);

    // UTF-8 -> UTF-16 keeps Korean, Hanja and an emoji (as a surrogate pair).
    const std::string text = std::string(HAN) + NA + " " + GYEONG + " " + MIRROR + " " + GRIN;
    const std::u16string units = coradian::utf8::to_utf16(text);
    CHECK(units.size() == 9);  // 한 나 space 경 space 鏡 space 😀(2)
    CHECK(units[0] == 0xD55C);   // 한
    CHECK(units[1] == 0xB098);   // 나
    CHECK(units[3] == 0xACBD);   // 경
    CHECK(units[5] == 0x93E1);   // 鏡
    CHECK(units[7] == 0xD83D);   // 😀 high surrogate
    CHECK(units[8] == 0xDE00);   // 😀 low surrogate

    // ... and back, byte for byte.
    CHECK(coradian::utf8::to_utf16(text).size() == units.size());
    CHECK(coradian::utf8::from_utf16(units.data(), units.size()) == text);

    // A partial character at the end of a buffer stops the decode at the last
    // full character instead of producing a mark.
    CHECK(coradian::utf8::to_utf16(std::string("한") + han.substr(0, 2)).size() == 1);

    // An unpaired surrogate becomes U+FFFD (EF BF BD), not a crash or a stray.
    const char16_t lone = 0xD800;
    const std::string replaced = coradian::utf8::from_utf16(&lone, 1);
    CHECK(replaced == "\xEF\xBF\xBD");

    if (failures == 0) {
        std::printf("utf8_test: all checks passed\n");
        return 0;
    }
    std::printf("utf8_test: %d check(s) failed\n", failures);
    return 1;
}
