<p align="center">
  <img src="docs/icon.png" width="120" alt="Coradian: two cyan cards, one behind the other, on a dark field">
</p>

<h1 align="center">Coradian</h1>

<p align="center"><b>An offline Markdown vault with an agent that runs on your phone.</b><br>
Your notes are <code>.md</code> files you can open with any editor. The model that answers questions about them
is loaded from a file you choose and runs on the phone's CPU. Web lookups are off until you turn them on.</p>

<p align="center">
  <img alt="Release v1.1.17" src="https://img.shields.io/badge/release-v1.1.17-00D8EB?style=flat-square">
  <img alt="CPU only" src="https://img.shields.io/badge/engine-CPU%20only-00D8EB?style=flat-square">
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
  ☰  ⚡ Fast                            +    ⋮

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
  GGUF model you download or import, on the phone's CPU. There is no GPU backend and no
  GPU switch: v1.1.9 removed Vulkan after it measured slower than the CPU on a phone,
  ran hot, and turned a small model's answers into repeated tokens. The engine is
  built three times and the phone gets the build for its processor: the dot-product and
  matrix instructions of newer phones do most of the work where they exist. It reads
  with up to six threads and writes with up to three, on the fast cores only, and with
  fewer when Android says the phone is getting hot. The line under an answer says how long
  loading, waiting, the first word and reading took, and how fast it wrote.
* **Everything but the question is read before you ask.** A phone reads 15 to 40 tokens a
  second, so what is still unread when you press send is the wait. While the chat is on the
  screen the app loads the model and has it read its rules, the day and the chat so far, and
  it does so again after every answer. Your question is then the only thing left: 12 tokens
  for one word, 20 to 30 for a sentence. The rules' state is kept in the cache directory
  (rules and date only, never a note or a chat) so that later starts do not read it again.
  A question about your notes still brings a short piece of them along, which takes seconds;
  the notes found are shown at once meanwhile, and a tap opens them. A phone that is really
  hot or short of memory waits until you ask, and the line under the answer says so
  (`Preload.kt`, `Transcript.kt`).
* **Three models to choose from**, in Settings: Qwen3.5 2B for quick answers, Qwen3.5 4B for
  the best ones, and Bonsai 2 4B, the 4B with every weight brought down to -1, 0 or 1, in a
  file the size of the 2B. The engine has its own code for such weights on phones with the
  matrix instructions (`ggml-cpu/repack.cpp`, checked by `tools/ternary_kernel_test.cpp`).
  Bonsai 2 2B stands last in the list, for comparison only: it knows less than the 2B.
* **`Fast` mode.** One tap in the chat bar (the `⚡ Fast` capsule) trades the full answer
  for a quicker one: the reply is capped at 384 tokens with a one-or-two-sentence
  instruction, the vault excerpt shrinks to a short page, and the DuckDuckGo lookup is
  left out of the turn entirely. It takes no extra cores: until v1.1.13 it did, and that
  only made the phone hot. Off by default and saved with the other settings.
* **The right part of the right note.** The app searches the vault before the model writes a
  word, and shows it the parts of the notes that share words with the question, not their
  first lines. When no note matches it says so, and the model may answer a general question
  from what it knows. A follow-up such as "그럼 그건 언제야?" is looked up with the question
  before it. An attached document is cut to what fits; the question never is.
* **Five tools, no more.** `search_notes`, `read_note`, `create_note`, `append_note`,
  `web_search`. The first four touch only the vault; the fifth sends a search string to
  DuckDuckGo and nothing else, and only while `Web` is on, which it is not until you
  turn it on. The model writes the search string after reading your notes. It is told to
  keep note text out of it and a long query is refused, but no code can rule out a word
  from a note, so leave `Web` off for a vault that must never leave the phone.
* **Tidying, with you deciding.** The AI looks at the notes that have no real title, no
  folder or no tags, one at a time, and suggests what is missing; notes that say nearly the
  same are found by comparing them. Suggestions wait on a screen of their own until you pick
  them. Links follow a note that gets a new name or folder, nothing is ever deleted, and one
  button takes the last tidying back. With `Look while charging` on, the app does the reading
  while the phone charges and lies unused, and stops when it gets warm.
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
* It does not run a vision model or an embedding index, and nothing runs in the background
  but the look through the notes while charging, which can be turned off. There is no
  semantic search: `search_notes` is a case-insensitive text match over titles and
  bodies.
* It does not extract text from a scanned PDF. A PDF with no text layer is reported as
  having no readable text rather than guessed at.

## Building

Requires JDK 17, Android SDK 36, NDK `30.0.16248370` and CMake 3.22.1.

```bash
./gradlew :app:testDebugUnitTest   # the unit tests, JVM only
./gradlew :app:lintDebug
./gradlew :app:assembleDebug       # builds libcoradian_llama.so + libcoradian_whisper.so
./gradlew :app:assembleRelease -Pcoradian.unsignedRelease=true
```

The native engines are built from source in `app/src/main/cpp`, for arm64 only and
for the CPU only:

```
cpp/
  CMakeLists.txt        one Gradle entry point; configures the two engine projects
  llama-jni/            llama.cpp + ggml + the JNI bridge  -> libcoradian_llama.so
  whisper-jni/          whisper.cpp + ggml + the JNI bridge -> libcoradian_whisper.so
  llama/ whisper/       vendored sources at their pinned upstream commits
  coradian_abi.c        the JNI ABI marker Gradle describes and packages
```

`llama-jni/` is configured three times and gives three libraries:
`libcoradian_llama.so` for every arm64 phone, `_dotprod` for ARMv8.2 phones with the
dot-product instructions, and `_i8mm` for phones that also have the 8-bit matrix
instructions. `CpuProfile.kt` reads `/proc/cpuinfo` and loads exactly one.

To try a change on a phone without touching the installed app and its notes, build the
`preview` type: `./gradlew :app:assemblePreview`. It is the release build under another
application id, signed with the debug key. Every pull request has one among its files.

`GGML_VULKAN` is forced `OFF` in `llama-jni/CMakeLists.txt`, so the engine builds
without a GPU backend, without Vulkan/SPIR-V headers to vendor, and without the host
compiler that ggml's shader generator used to need. That is most of the difference
between v1.1.8's 28 MB APK and v1.1.9's 8 MB one.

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
