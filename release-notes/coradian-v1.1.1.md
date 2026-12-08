# Coradian v1.1.1

**The model that could not load now loads.**

v1.1.0 shipped with llama.cpp `b6300`, which knows the `qwen`, `qwen2`, `qwen3` and
`qwen3moe` architectures — but not `qwen35`. The model the shop recommends,
`unsloth/Qwen3.5-2B-GGUF`, declares `general.architecture = qwen35`, so the app
downloaded 1.2 GB correctly and then answered the first question with
`모델을 불러오지 못했습니다. 파일이 불완전하거나 GGUF가 아닐 수 있습니다.` The file was
fine; the engine was a year behind it.

This release puts the engine on **llama.cpp v1.1.1**, which reads `qwen35`,
`qwen35moe` and `qwen3next`, and makes a load failure say what actually happened
instead of guessing.

## Loading

- **llama.cpp v1.1.1** replaces b6300 in `app/src/main/cpp/llama`. `Qwen3.5-2B-Q4_K_M`
  (GGUF v3, 320 tensors, `qwen35`) now loads as it should, and so do Qwen2.5 models.
- **A failure names its cause.** The engine's last warning/error is read through a
  log callback and returned to Kotlin: an empty file, a saved web page instead of a
  model, an architecture this build cannot read, or a model too large for the
  phone's memory each get their own message, and the generic one appends the
  engine's own words. Nothing from a prompt or a note ever reaches that callback's
  output.
- **The header is read before the weights are.** A GGUF's magic and
  `general.architecture` are parsed out of a 256 KiB window first, so a broken
  download is refused in milliseconds rather than after a gigabyte is mapped.
- **Downloads are checked.** `Accept: application/octet-stream`, an HTML/JSON
  response is refused, a short body is refused, and a `.gguf` is only renamed into
  place after its first four bytes are `GGUF`.
- **JNI ABI 3** — the engine layer's marker is bumped, so a stale `.so` is caught
  instead of crashing at the first question.

## The mark, the launch, the drawer

- **The hypercube is a hypercube again.** Sixteen corners, thirty-two struts, a
  rotation in x–w with a slow y–w drift, `d4 = 2.8` and `d3 = 4.0`, and a gentle
  tilt that keeps breathing. The old projection's numbers (3.15 − 0.55·w, fixed
  tilt) collapsed the sixteen corners into four and drew a flat square with an X
  through it once every revolution; a unit test now sweeps a full turn and refuses
  any angle that does that.
- **Bright, calm, always moving.** `#00E5FF` far strokes, `#2CEBFF` near ones,
  0.75–0.95 alpha, ~1.9 dp. It drifts at 0.26 rad/s while idle and 0.34 rad/s while
  a model is answering — the mark says "working" with a breath of glow, not by
  spinning.
- **Splash = the app icon.** Two solid cards (`#168296` behind, `#00D8EB` in front,
  the gap cut out) upright on `#000000`, then `CORADIAN` and a hairline, 820 ms, and
  a straight fade into the home screen whose cube is already drawing underneath it.
- **The welcome line types itself** — 28 ms a character, once per launch, starting
  as the splash goes.
- **The input pill is just an input**: placeholder, attach, mic, send. The `웹 켜짐`
  pill is gone; `Web` lives in Settings, still ON by default.
- **Drag to reorder** — long-list order in the drawer is now the user's: drag a note
  by its handle within its folder, or a folder within its parent, and the order is
  kept (`coradian.note-order` preferences, per folder). Notes and folders the saved
  order does not mention fall in alphabetically after it, so nothing disappears.
- **A new note opens in the editor**, not the preview, and with the draft ready.
- **Refresh the chat** with the `↻` in the top bar: cancels the turn, clears the
  transcript and the model's context, and returns to the empty mark and welcome line.
- **The graph screen is gone.** `[[WikiLinks]]`, backlink counts and `#tags` stay —
  only the full-screen force-directed picture and its button were removed.

## Honest limits

- Still arm64-v8a only, still CPU only, still one model at a time.
- `Qwen3.5-2B` is a vision-capable model; the shop's GGUF is used as a text model
  and the `mmproj` vision projector is not downloaded.
- Ordering is per folder and local to the device: it is a view, not a note, so it
  does not travel in an exported `.zip`.
