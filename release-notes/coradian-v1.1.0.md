# Coradian v1.1.0

**The offline Markdown vault now has an agent that runs on the phone.**

Everything v1.0.0 did still works: notes are plain `.md` files in a folder tree,
`[[WikiLinks]]` and `#tags` connect them, and the graph is drawn from those links.
What is new is that the app can read those notes for you — with a model that lives on
the device, loads only when you ask something, and can be freed again from the drawer.

## What is in this release

- **On-device agent (llama.cpp, arm64-v8a)** — a GGUF model runs on the phone's CPU.
  Nothing is loaded while you browse notes; the first question loads it, `AI OFF`
  unloads it, and the home screen's 4D hypercube only turns while it is working.
- **Model shop** — Hugging Face GGUF repositories are ranked against the device's free
  RAM, `Q4_K_M`, Korean/Japanese/English support, parameter count and recency. The top
  row carries `★ RECOMMENDED` and the reason it won. One-tap download with progress,
  plus import of a `.gguf` you already have. Default: `Qwen3.5-2B-Q4_K_M` (~1.2 GB).
- **Five tools** — `search_notes`, `read_note`, `create_note`, `append_note`,
  `web_search`. A tool call is one line in the transcript, and a note the model writes
  is a normal `.md` file you can open, rename and delete.
- **`Web` switch (default ON)** — DuckDuckGo lookups through the no-JavaScript endpoint.
  Only the query leaves the phone; the tool never receives note text, titles or paths.
- **Left drawer** — folder tree with create/rename/move/delete for folders and notes,
  search, graph, settings, and `.zip` vault export/import. Long-press a row for its
  actions.
- **Documents in** — `.md`, `.txt`, `.csv` and source code as UTF-8; `.docx`, `.xlsx`,
  `.pptx` and `.hwpx` through `ZipInputStream` + `XmlPullParser`; PDF text layers with a
  built-in extractor (including `ToUnicode` CMaps used by Korean/Japanese fonts).
- **Voice notes (whisper.cpp)** — pick an `.m4a`, `.mp3` or `.wav`; it is decoded with
  `MediaExtractor`/`MediaCodec` to 16 kHz mono float, transcribed locally, summarised by
  the local model, and saved as a note. The transcript is kept even if summarising fails.
- **English · 한국어 · 日本語** — UI, assistant language and tool descriptions.
- **New look** — pure `#000000`, cyan-only type and icons, no grids, no statistics bar,
  no tag chips, no floating `+`. One line of welcome text under the cube, a slim input
  pill at the bottom, and a hairline top bar.
- **Launcher icon** — the v1.0.0 dual-card mark, redrawn at 82% inside the adaptive
  canvas so it sits at the same weight as the sibling apps.

## Honest limits

- **Runtime is untested on a physical device.** The two native libraries build, are
  packaged stripped (`libcoradian_llama.so` 1.93 MB, `libcoradian_whisper.so` 0.90 MB)
  and export exactly the JNI symbols the Kotlin side calls, verified with `llvm-nm` on
  the release APK. No arm64 phone was available in the build container, so first-token
  latency, memory pressure and thermal behaviour are unmeasured.
- **arm64-v8a only.** There is no x86_64 build, so the app does not install on an x86
  emulator or an Intel Chromebook.
- **Baseline NEON, not dotprod.** ggml is compiled for `armv8-a` so the APK runs on every
  arm64 device from Android 8 up; a tune-to-device build would be faster but would fault
  on older cores.
- **PDF is text-layer only.** A scanned PDF, an encrypted one, or a CID font with no
  `ToUnicode` map comes back empty or garbled and the app says the document has no
  readable text instead of inventing one.
- **No semantic search.** `search_notes` is a case-insensitive substring match.
- **No chat persistence.** A conversation lives in memory and ends with the app.

## Build facts

| | |
|---|---|
| Package | `com.corejbh.coradian` |
| Version | 1.1.0 (versionCode 2) |
| Min / target SDK | 26 / 36 |
| ABI | `arm64-v8a` |
| Engines | llama.cpp `b6300` (2025-08-27), whisper.cpp `v1.7.6` |
| Unit tests | 190 passed, 0 failed, 0 skipped (`:app:testDebugUnitTest`) |
| Lint | 0 errors (full `:app:lintDebug`) |
| Debug APK | `app-debug.apk`, 17.4 MB |
| Release APK (unsigned) | `app-release-unsigned.apk`, 5.6 MB |
| Signature | none in this repository — the release key is held by the maintainer |

## Upgrading from v1.0.0

The vault is untouched: same folder, same `.md` files, same links. Notes seeded by
v1.0.0 are still there and are not re-seeded or removed. The new version adds folders,
so an existing flat vault appears at the root of the drawer.
