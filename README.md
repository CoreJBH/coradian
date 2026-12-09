<p align="center">
  <img src="docs/icon.png" width="120" alt="Coradian: two cyan cards, one behind the other, on a dark field">
</p>

<h1 align="center">Coradian</h1>

<p align="center"><b>An offline Markdown vault with an agent that runs on your phone.</b><br>
Your notes are <code>.md</code> files you can open with any editor. The model that answers questions about them
is loaded from a file you choose, runs on the phone's CPU — or its Vulkan GPU — and never sends a note anywhere.</p>

<p align="center">
  <img alt="Release v1.1.8" src="https://img.shields.io/badge/release-v1.1.8-00D8EB?style=flat-square">
  <img alt="Vulkan" src="https://img.shields.io/badge/GPU-Vulkan%20with%20CPU%20fallback-00D8EB?style=flat-square">
  <img alt="Android 8.0+" src="https://img.shields.io/badge/Android-8.0%2B-3ddc84?style=flat-square">
  <img alt="arm64-v8a" src="https://img.shields.io/badge/ABI-arm64--v8a-00D8EB?style=flat-square">
  <img alt="Kotlin 2.0.21" src="https://img.shields.io/badge/Kotlin-2.0.21-7f52ff?style=flat-square">
  <img alt="llama.cpp" src="https://img.shields.io/badge/llama.cpp-v1.1.1-00D8EB?style=flat-square">
  <img alt="whisper.cpp" src="https://img.shields.io/badge/whisper.cpp-v1.7.6-00D8EB?style=flat-square">
  <img alt="MIT License" src="https://img.shields.io/badge/license-MIT-00D8EB?style=flat-square">
</p>

```
coradian://home
──────────────────────────────────────────────
  ☰                                    +    ⋮

                 ◇  the cube turns while
                    the model is thinking

              무엇을 도와드릴까요?

  ┌────────────────────────────────────────┐
  │ Ask, or search your notes    ⧉  ◌  ↑  │
  └────────────────────────────────────────┘
```

## What it is

A vault of plain Markdown files, plus a local agent that can read them.

* **The vault is a folder.** Notes are `.md` files in the app's private storage, in
  folders you create. `[[WikiLink]]` links notes, `#tag` files them, and a drawer shows
  the folder tree — pulled out with a rightward swipe anywhere on the page, or pushed
  back with the same swipe.
  Renaming a note rewrites the links that point at it. A note you create opens in the
  editor straight away, not on the screen you started from.
* **The links are the vault.** `[[WikiLink]]` resolves a note by title or file name,
  renaming rewrites the links that point at it, and a note shows its backlink count.
  A drawer lists the tree in the order you dragged it into.
* **The agent is local.** `llama.cpp` (v1.1.1 — `qwen35`, `qwen3next`, `qwen2`) runs a
  GGUF model you download or import. The weights go to the phone's Vulkan GPU when it
  has one and the switch is on, and to the CPU otherwise — the fallback happens at load
  time, silently, and the settings screen says which one is in use. Vulkan runs in FP32
  with the mobile-driver fast paths (FP16, integer dot product, cooperative matrices)
  off, because on Adreno and Mali those turn a small model's logits into broken tokens.
  Nothing is loaded until you ask the first question, and `AI OFF` frees it again — 0 MB
  of model memory while you are only reading notes.
* **Five tools, no more.** `search_notes`, `read_note`, `create_note`, `append_note`,
  `web_search`. The first four touch only the vault; the fifth sends a search string to
  DuckDuckGo and nothing else. Note text is never put in a web query — the prompt says
  so, and the tool's only input is the query.
* **Documents in.** `.md`, `.txt`, `.csv`, source code, `.docx`, `.xlsx`, `.pptx`,
  `.hwpx` and PDF text layers can be attached to a question or opened as text.
* **Voice notes.** Pick an `.m4a`, `.mp3` or `.wav`; it is decoded to 16 kHz PCM on the
  device, transcribed by `whisper.cpp`, summarised by the local model, and saved as a
  `.md` note — with the transcript kept even if the summary fails.
* **Three languages.** English, 한국어, 日本語. The UI, the assistant's answer language
  and the tool descriptions all follow the setting.

## What it does not do

* It does not sync, sign in, or upload. The only permission the app declares is
  `INTERNET`, and it is used for exactly two things: downloading a model you asked for,
  and a web lookup while the `Web` switch is on.
* It does not run a vision model, an embedding index, or a background service. There is
  no semantic search: `search_notes` is a case-insensitive text match over titles and
  bodies.
* It does not extract text from a scanned PDF. A PDF with no text layer is reported as
  having no readable text rather than guessed at.

## Building

Requires JDK 17, Android SDK 36, NDK `30.0.16248370` and CMake 3.22.1.

```bash
./gradlew :app:testDebugUnitTest   # 261 unit tests, JVM only
./gradlew :app:lintDebug
./gradlew :app:assembleDebug       # builds libcoradian_llama.so + libcoradian_whisper.so
./gradlew :app:assembleRelease -Pcoradian.unsignedRelease=true
```

The native engines are built from source in `app/src/main/cpp`:

```
cpp/
  CMakeLists.txt        one Gradle entry point; configures the two engine projects
  llama-jni/            llama.cpp + ggml + the JNI bridge  -> libcoradian_llama.so
  whisper-jni/          whisper.cpp + ggml + the JNI bridge -> libcoradian_whisper.so
  llama/ whisper/       vendored sources at their pinned upstream commits
  third_party/          Vulkan headers + spirv.hpp, at the NDK's own header version
  coradian_abi.c        the JNI ABI marker Gradle describes and packages
```

The Vulkan backend is compiled into `libcoradian_llama.so` (`GGML_VULKAN=ON`). It needs
three things an Android build does not have on its own, and all three are handled by
`llama-jni/CMakeLists.txt`: the C++ Vulkan headers (vendored under `third_party/vulkan`,
same tag as the NDK's C headers), the SPIR-V headers (`third_party/spirv`), and `glslc`,
which the NDK ships in `shader-tools/`. The compute shaders are compiled at build time by
ggml's own generator, a program that runs on the *build machine*, so a host C++ compiler
is required: a `g++`/`clang++` on PATH, or a zig binary in `$ZIG` or `-DCORADIAN_ZIG=`.
`-DCORADIAN_VULKAN=OFF` builds a CPU-only engine.

`llama.cpp` and `whisper.cpp` each define a target named `ggml` and each needs its own
copy, so the two engines are configured as separate CMake projects and linked static
(`--exclude-libs,ALL`), which leaves five exported symbols per library and no chance of
one engine interposing on the other.

A release artifact is signed only with real release material (`keystore/keystore.properties`
or the `CORADIAN_*` environment variables). Without it, a release build fails instead of
producing something unsigned that looks shippable; pass `-Pcoradian.unsignedRelease=true`
to get an unsigned APK for inspection.

## Models

The shop ranks Hugging Face GGUF repositories against the device's free memory: Q4_K_M,
Korean/Japanese/English tags, parameter count and recency decide the `RECOMMENDED` row.
The default is `Qwen3.5-2B-Q4_K_M` (~1.2 GB). Whisper needs a second file — `ggml-base.bin`
(148 MB) or `ggml-small.bin` (488 MB).

## License

MIT. `llama.cpp` and `whisper.cpp` are MIT-licensed and keep their own notices under
`app/src/main/cpp/*/LICENSE`.
