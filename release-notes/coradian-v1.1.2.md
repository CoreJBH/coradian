# Coradian v1.1.2

**The model answers instead of thinking out loud.**

On the phone, the question `회사 비밀번호좀` produced 42 seconds of English reasoning
and no answer. `Qwen3.5-2B` opens every turn with a reasoning block, and the turn
stopped when the 512-token budget ran out — inside the block, before a tool call or a
single Korean word. The chat also printed the raw tags: `<think>`, `Thinking Process:`,
`</think>`, all of it in the bubble.

This release closes the block before the model writes its first token, filters it if a
model opens one anyway, and gives an answer room to finish.

## Answering

- **Thinking is turned off at the prompt.** llama.cpp applies a GGUF's template through
  `llama_chat_apply_template`, which reads the Qwen3.5 template as plain ChatML
  (`<|im_start|>assistant\n`) — it never asks the template for
  `enable_thinking=false`. So the app ends the prompt with an empty, already-closed
  reasoning block, the same thing Qwen's own template writes in non-thinking mode. The
  model starts on the tool call or the answer. The decision comes from the model file's
  header (`qwen3`, `qwen35`, `qwen3next`, `qwen3moe`, `qwen3vl`), not from a name list.
- **A reasoning block is never shown.** `ThinkFilter` drops `<think> … </think>` while
  the tokens are still arriving — including tags split across pieces — and drops a block
  that never closes instead of printing half a thought. It runs as the second line of
  defence behind the prompt, so even a model that ignores the prefill cannot put English
  reasoning in the bubble.
- **1024 tokens per turn** (was 512): enough for a tool call and the reply, or a long
  answer, without truncating mid-sentence.
- **An empty turn says so** in one line ("모델이 답을 쓰지 못하고 끝났습니다…") rather than
  leaving a blank bubble.

## Look

- **The mark is slimmer.** The welcome tesseract is `108.dp` (was `176.dp`) and its
  strokes are `1.05.dp` (were `1.9.dp`), with the halo, the glow pass and the vertex
  dots toned down. On `#000000` it reads as a line drawing instead of a lit cage.
- **The mark is in the conversation.** While the model has the question and has not
  spoken, the assistant row shows a 26 dp version of the same 4D hypercube, turning,
  with `생각 중` beside it. While the answer streams, a 22 dp one turns under the text
  with `답변 중`. The three dots are gone. A model that is loading says
  `모델 불러오는 중` for that moment, and only that moment.
- Both small marks are the same projection as the welcome mark — sixteen corners,
  thirty-two struts — with a `0.85.dp` pen and the halo switched off.

## Build

- **Native engines rebuild when their sources change.** `ExternalProject_Add` for
  `llama-jni` and `whisper-jni` now runs with `BUILD_ALWAYS ON`: Ninja inside still
  rebuilds only what changed, but a Gradle native build can no longer package the
  previous `libcoradian_*.so` because an old stamp file said there was nothing to do.
  Verified by touching `coradian_llama.cpp` and watching the packaged `.so` be
  relinked.

Verified: `:app:testDebugUnitTest` (220 tests, 0 failures), `:app:lintDebug`,
`:app:assembleDebug`.

## Honest limits

- Still arm64-v8a only, still CPU only, still one model at a time.
- Thinking is closed for the Qwen3 family only. A model with a different reasoning
  protocol would still be filtered in the chat, but its budget is not redirected.
