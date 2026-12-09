# Coradian v1.1.10

**A `⚡ Fast` switch in the chat bar. On, one turn costs less: the answer is capped at 384
tokens with a one-or-two-sentence instruction, the vault excerpt shrinks to a short page,
the DuckDuckGo lookup is left out of the turn, and the engine may take up to six threads.
Off, nothing about the app has changed.**

Full answers stay the default. The switch is a per-turn trade the user makes on purpose —
it is not inferred from the phone, the battery or the model.

## What changed

**1. The chat's `Fast` toggle** (`HomeScreen.kt`, `Glyphs.kt`, `Strings.kt`)

- A 26 dp capsule beside the sidebar mark, top left of the chat bar: a thin bolt, the word
  `Fast`, and a hairline border. Off it is the dimmest thing in the bar (`Ink.Dim`); on,
  it fills with 12% cyan and its border and text go `Ink.Cyan`. It is not a full-width
  pill and not a settings switch — it is a mode of the next answer, one tap away from the
  question it shortens. The capsule is only 26 dp tall so it reads as a label, but the
  area a thumb taps is the bar's full 48 dp: v1.1.5 already learned that a small mark
  alone is half a target.
- The bolt is a new drawn glyph (`Glyph.BOLT`), a six-point zigzag on the same 24-unit
  grid as the rest, so the APK gains no icon font or vector asset. `GlyphIcon` gained an
  `iconSize` parameter so the same glyph can sit at 11 dp inside the capsule.
- The chip only exists while `AI ON`: with the assistant off there is no answer to make
  fast, and the bar returns to its three glyphs.
- Tapping it posts a banner in the user's language (`Fast mode on · one or two sentences,
  no web lookup` / `빠른 모드 켜짐 · 한두 문장, 웹 검색 없음` / `高速モード オン · 一、二文、
  ウェブ検索なし`), because a 26 dp control has no room to explain itself.

**2. The mode is remembered** (`SettingsStore.kt`, `CoradianViewModel.kt`)

`fast_mode` in the existing `coradian.settings` preferences, default `false`. Read once
when the view model is built, written on every tap, so a restart comes back in the mode
the user left. `CoradianUiState.fastMode` carries it to the screen.

**3. A Fast turn is cheaper** (`AiEngine.kt`, `Prompt.kt`)

- **Token ceiling.** `FAST_MAX_NEW_TOKENS = 384` (`MAX_NEW_TOKENS = 1024` unchanged). The
  number is used for the answer cap and for the context reservation, so fitting the
  conversation reserves the smaller answer it will actually write.
- **Instruction.** `Prompt.system(..., fast = true)` adds one line:
  `FAST MODE: answer in one or two short sentences from what you already have. Do not use
  web_search, and read no more than one note.`
- **Vault RAG, lighter.** The local search still runs and its hits still travel with the
  question; the excerpt budgets are `1200 / 600 / 0` characters instead of
  `3000 / 1600 / 800 / 0`, and the tool-result reserve drops from 400 to 280 tokens. On
  the same 4096-token context that is a much shorter prefill.
- **No web in the turn.** `webAllowed(webEnabled, fast) = webEnabled && !fast`: in Fast
  mode the `web_search` tool refuses at `AgentTools` before any request is made, and the
  prompt says the web is unavailable instead of offering a lookup that would wait. The
  standing `Web` switch in Settings is not touched. (v1.1.9 had no automatic snippet
  injection — a lookup only ever happened when the model called the tool — so refusing
  the tool is the whole of the network saving.)

**4. More threads, without a reload** (`AiEngine.kt`, `LlamaBridge.kt`, `coradian_llama.cpp`)

- `FAST_CPU_THREADS_MAX = 6`; `CPU_THREADS_MAX = 4` stays the default ceiling for every
  turn with Fast off. `threadsFor(cores, fast) = (cores - 1).coerceIn(2, ceiling)` — one
  core stays with the UI, and a four-core phone still gets three.
- The thread count is fixed when a llama context starts, so the mode is pushed into the
  loaded context with a new JNI call, `nativeSetThreads` → `llama_set_n_threads`, instead
  of freeing and reloading a gigabyte of weights to change one number. The call is a no-op
  while a generation owns the context, and `applyFastMode()` at the view model stands
  aside (try-lock) when a turn is in flight; the turn itself applies its own mode at the
  next round.
- The JNI ABI marker is bumped to **6** (`coradian_abi.c`, `NativeLoader.COARDIAN_ABI`)
  because the bridge gained a function: a stale v1.1.9 library beside v1.1.10 Kotlin is
  reported as an ABI mismatch instead of failing at the first question.

**What was deliberately kept, unchanged:** `try`/`catch` on every path across the JNI
boundary, `BusyGuard` and `SamplerGuard`, the `\u0001CONTEXT_FULL` / `\u0001DECODE_FAILED`
markers, `ThinkingMode` and `ThinkFilter`, the tool loop (`MAX_TOOL_ROUNDS = 3`), the model
lifecycle (`AI OFF` still frees the model), and `CPU_THREADS_MAX = 4` as the default path.

**5. Version**

`versionCode 12`, `versionName 1.1.10`. README badge and build notes follow.

## Verified

- `:app:testDebugUnitTest` — **287 tests, 0 failures** (v1.1.9: 279). The 8 new ones are
  `ai/FastModeTest.kt`: the 384-token cap, the six/four thread ceilings and the two-thread
  floor, the lighter budgets, `webAllowed` in all four combinations, a refused `web_search`
  making zero lookups, and the prompt line being present only in Fast mode.
- `:app:lintDebug` — **0 errors, 25 warnings** (v1.1.9: 24; the extra one is the same
  `UseKtx` note the other `SharedPreferences` setters already carry).
- `:app:assembleDebug` — builds `libcoradian_llama.so`, `libcoradian_whisper.so` and the
  new `nativeSetThreads` symbol; the packaged `lib/arm64-v8a/libcoradian_llama.so` carries
  `Java_com_corejbh_coradian_ai_LlamaBridge_nativeSetThreads`.
- Debug APK: `coradian-v1.1.10-debug.apk` — **23,023,461 bytes**, SHA-256
  `a08d7fdfc1ecf66796178f5aec55a000304521349f3e6ff2a54c0df1730a6521`,
  `aapt2 dump badging`: `versionCode='12' versionName='1.1.10'`.

## Honest limits

- **No arm64 phone or emulator was available to this build**, so the toggle was not tapped
  on a device here. The wiring is the same code path a question already took, plus one
  native call that is a no-op when the engine is busy; the thread change itself was not
  re-observed on hardware.
- **Fast is a trade, not an upgrade.** A six-thread turn is the heat the v1.1.9 notes
  warned about, which is why it is opt-in and why the default ceiling stays four. On a
  phone that throttles, Fast can be slower than the default after the first minute.
- **No speed number is claimed.** The saving is structural (384 instead of 1024 tokens,
  a shorter prompt, no web wait, more threads); measuring it needs the phone.
- The debug APK is debug-signed and is not the release artifact. A signed release needs
  the release key on the builder's side (`keystore/keystore.properties` or the
  `CORADIAN_*` variables), which this build host does not hold.
