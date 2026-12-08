# Coradian v1.1.3

**The answer now comes from your notes — and in your own script.**

`회사 비밀번호좀` and `음속측정기 사용법좀` were answered from nowhere. The note that
held the answer was in the vault, but the model made zero tool calls and wrote a
plausible paragraph instead, with a Hanja (`鏡`) and two `?` where a character should
have been. Two separate faults: the vault was never searched before the answer, and
half a Korean character that arrived at a token boundary was turned into a replacement
mark on its way to the screen.

This release searches the vault before the model speaks, puts the matching notes in
front of it, and makes the byte stream whole.

## Reading the vault

- **The search runs before the answer.** For every question, the app searches the vault
  on the phone and injects the top matching notes — path and text — into the prompt,
  plus a compact list of the rest of the vault's paths. The model no longer has to
  decide to call `search_notes`; it starts with the note in front of it and can still
  call `read_note`, `search_notes`, `create_note`, `append_note` and `web_search` as
  before.
- **Search understands how Korean is typed.** `NoteSearch` matches with spaces removed
  (`음속측정기사용법` finds `음속측정기 사용법`), strips the particle or filler on the end
  of a word (`비밀번호좀`, `비밀번호는`, `사용법은`), and ranks by exact title, then a
  substring in title/path/body, then shared character 2-grams for a reordered question.
  Terms are weighted by length, so `오늘 회사에서 음속측정기 사용법을 물어봤는데` still
  finds the note although the conversational words are not in it.
- **The same matcher serves the tool.** `search_notes` and the proactive context go
  through one `VaultStore.search`, so a query that finds a note for the prompt finds it
  for the model too.
- **The budget is measured, not guessed.** The injected text starts at ~3,000 characters
  across up to three notes and is re-fitted with the model's own tokenizer (down to 1,600,
  800, then a path list) until the prompt leaves room for a 1,024-token answer and a tool
  result inside the 4,096-token window.

## Saying it honestly

- **Korean answers stay Korean.** The system prompt now forbids Chinese characters
  (漢字) and Chinese words in a Korean answer, and asks for a plain Korean paraphrase
  when a word does not come to mind.
- **No invented notes.** With notes in hand the model is told to answer from their text,
  to add nothing they do not say, and never to claim it searched or read something it
  did not — if the vault does not cover the question, it says so.

## Whole characters

- **Half a character is held, not printed.** Korean is three bytes per syllable and a
  byte-level tokenizer may hand one over in pieces. `complete_prefix()` in the JNI
  bridge holds back an unfinished sequence until the next token finishes it, so no
  `?` appears mid-word; a character the model never finished is dropped rather than
  shown as a mark.
- **Strings cross JNI as UTF-16.** `NewStringUTF` expects modified UTF-8 and mangles any
  4-byte character (emoji included); the bridge now decodes UTF-8 to UTF-16 itself and
  back, with an unpaired surrogate degraded to `U+FFFD`.
- **Repetition penalty 1.1 over the last 256 tokens.** A small model that repeats a
  token drifts into Chinese characters and loops there; the penalty breaks the loop
  before that happens.
- `tools/utf8_test.cpp` compiles the same header on the build host and checks split
  syllables, split emoji, the UTF-8/UTF-16 round trip and the unpaired surrogate.

Verified: `:app:testDebugUnitTest` (251 tests, 0 failures), `:app:lintDebug`,
`:app:assembleDebug`, and the host UTF-8 test.

## Honest limits

- Still arm64-v8a only, still CPU only, still one model at a time.
- The proactive search matches on words, not meaning: a question that never shares a
  word or a character pair with the note it is about (a synonym only) will still miss.
- `?鏡?` can have a second cause the app cannot remove — a model that genuinely writes
  Hanja. The prompt rule and the repetition penalty make it much less likely; only the
  byte fix guarantees the `?`.
