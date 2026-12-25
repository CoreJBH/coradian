# Coradian v1.1.14

**Made to run cooler and answer sooner on newer phones, and to read the part of a note your
question is about. No one has tried this version on a phone yet.**

## What changed

**1. The engine uses the phone's matrix instructions** (`CMakeLists.txt`, `CpuProfile.kt`)

- Every release until now ran the plain code that any arm64 phone understands. The app now
  carries three engines and loads the fastest one the phone supports. The chips of the Galaxy
  Z Flip6 and S24+ support the fastest.
- It works on the fast cores only, with up to four threads for reading and three for writing,
  and with fewer when Android says the phone is getting hot. `Fast` no longer takes six.

**2. What was read once is not read again** (`coradian_llama.cpp`, `prefix_cache.h`)

- The next question in a chat, and each step with a tool, starts where the last one ended.
- The line under an answer says how long reading took and how fast it wrote.

**3. The right part of the right note** (`NotePassage.kt`, `VaultContext.kt`, `Prompt.kt`)

- The model sees the passages that share words with your question. It used to see a note's
  first lines, so an answer further down was missed.
- When no note matches, it is told so and may answer a general question from what it knows.
- "그럼 그건 언제야?" is looked up together with the question before it.
- A long attached document is cut to fit instead of failing.

**4. Settings of the model** (`Sampling.kt`, `AiEngine.kt`)

- Qwen3.5 runs close to the numbers its makers give for it. The chat window is 8,192 tokens
  instead of 4,096.
- The summary of a voice memo no longer holds the model's own thoughts.

**5. Version**

`versionCode 16`, `versionName 1.1.14`. Installs over v1.1.13. Your notes and the model you
downloaded stay.

## Honest limits

- **Not tried on a phone before this release.** Heat, speed and the answers of the real model
  were not measured. Unit tests, lint and the release build pass on GitHub, and the engine was
  checked on a PC with two small random models: it gave the same answers as from a fresh start.
- The larger window takes more memory: about 48 MB by calculation with Qwen3.5-2B, more with
  other models. The saved reading states take some more.
- The search still needs a shared word. A note that says "임대료" is not found by asking for
  "월세".
- If something is worse than before, please say which phone, and what the line under the
  answer says.
