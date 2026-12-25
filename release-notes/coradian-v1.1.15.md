# Coradian v1.1.15

**Made to have the AI ready before you ask, to understand your question better, and to let you
choose which AI answers. No one has tried this version on a phone yet.**

## What changed

**1. Ready before you ask** (`Preload.kt`, `AiEngine.kt`, `coradian_llama.cpp`)

- The model is loaded while the chat is on the screen, by several threads at once. Until now it
  was loaded when you sent the first question.
- What it has read of the app's own rules is kept in a file and put back at the next start. The
  file holds those rules only, never a note or a chat.
- A warm phone, battery saver or little free memory puts loading off until you ask. The model
  goes five minutes after you leave the app, or sooner when Android runs short of memory.
- If the app ever ends while loading ahead, it stops loading ahead until an answer has worked.
- The line under an answer now shows loading, the first word, reading and writing separately.

**2. Choose which AI answers** (`Settings`, `ModelCatalog.kt`)

- **Compressed:** Bonsai 2 4B, 1.21 GB. A 4B model with every weight brought down to -1, 0 or 1.
- **Quick:** Qwen3.5 2B, 1.28 GB. The one from before.
- **Smart:** Qwen3.5 4B, 2.74 GB. More work for the phone, so slower and warmer.
- **For comparison:** Bonsai 2 2B, 0.55 GB. It knows less than Quick.
- The engine has new code for Bonsai on phones with the matrix instructions, such as the
  Galaxy Z Flip6 and S24+ (`ggml-cpu/repack.cpp`).
- The model you use now stays in use. A new one is downloaded once, when you choose it.

**3. It understands more of the question** (`Clock.kt`, `NoteSearch.kt`, `AgentTools.kt`)

- It knows the day, so "내일" and "다음 주 화요일" mean something, and it sees when a note was changed.
- A rare word in your question counts more than a common one when notes are searched.
- A question that goes on from the one before is looked up with that one.
- A greeting no longer brings up notes.

**4. Tools in the model's own words** (`ToolFormat.kt`, `ToolCall.kt`)

- Qwen3.5 and Bonsai are asked for a search or a note in the form they were trained on.
- The last step is kept for the answer, so a turn no longer ends in a search with no answer.

**5. Version**

`versionCode 17`, `versionName 1.1.15`. Installs over v1.1.14. Your notes, settings and the
models you downloaded stay.

## Honest limits

- **Not tried on a phone before this release.** Loading time, speed, heat and answers were not
  measured. Unit tests, lint and the release build pass on GitHub. The engine was checked on a
  PC with two small random models, and the new Bonsai code on an emulated ARM processor.
- **Bonsai and the 4B were never run here.** If Bonsai writes nonsense, go back to Quick in
  Settings, and please report it with the name of your phone.
- Opening the chat and asking nothing now costs a load, and some battery. `AI OFF` stops that.
- On phones without the matrix instructions Bonsai is slow.
- The search still needs a shared word. A note that says "임대료" is not found by asking for
  "월세".
