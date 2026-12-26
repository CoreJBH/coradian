# Coradian v1.1.16

**Made to have the first word on the screen about a second after a short question. The times
below are calculated from speeds measured with v1.1.15. This version itself has not been
measured on a phone yet.**

## What changed

**1. Only your question is left to read** (`Transcript.kt`, `AiEngine.kt`, `coradian_llama.cpp`)

- In v1.1.15 one letter, "마", took 15 to 34 seconds to answer on a phone. The app put 380 to
  440 tokens of note names and advice in front of every question, and switching `Fast` or the
  web made the phone read all of its rules again.
- Now the rules, the day and the chat so far are read while you are not waiting: when the chat
  opens, and again after every answer. When you press send, the phone reads your question:
  12 tokens for one word, about 20 to 30 for a sentence.
- What was read of the rules and the date is kept in a file for the next start. The file never
  holds a note or a chat.

**2. Found notes are shown at once** (`HomeScreen.kt`, `VaultContext.kt`)

- When your question matches notes, their names appear before the answer. A tap opens one.
- Less of a note is put in front of the model, so there is less to wait for. It can still open
  the whole note itself. A question that matches nothing brings nothing along.

**3. Quick is the first choice again** (`ModelCatalog.kt`)

- Qwen3.5 2B stands first in Settings, and answers when no model was chosen. On a phone it
  read almost twice as fast as Bonsai 2 4B.
- **A model you chose stays chosen.** To change from Bonsai, tap Quick in Settings.

**4. The line under an answer** says how long the question waited before the phone began to
read it, and names the model that wrote that answer.

**5. Version**

`versionCode 18`, `versionName 1.1.16`. Installs over v1.1.15. Your notes, settings and the
models you downloaded stay.

## How long the first word should take

Calculated, not measured: tokens to read, divided by the reading speed of v1.1.15 on a phone.

| Question | Quick (2B) | Compressed (Bonsai 2 4B) |
|---|---|---|
| One word or a greeting | about 0.4 s | about 0.7 s |
| An ordinary sentence | 0.6 to 1 s | 1 to 2 s |
| One that finds notes, `Fast` on | about 7 s | 11 to 14 s |
| One that finds notes, `Fast` off | about 16 s | 26 to 33 s |

## Honest limits

- **More than a second** remains for a question about your notes, an attached document, a web
  lookup, a question sent while the model is still loading (2 to 3 seconds), the first start
  after this update, and a hot phone.
- **Writing is not faster.** The first word comes sooner, but the 2B writes about 8 tokens a
  second, so a long answer still takes a while to finish.
- **Not measured on a phone.** Unit tests, lint and the release build pass on GitHub. The engine
  was checked on a PC with two small random models: its answers were the same as when
  everything is read from the beginning.
- The model does a little work after each answer, to have it read for the next question.
- The answers are not smarter. That is up to the model.
