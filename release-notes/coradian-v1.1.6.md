# Coradian v1.1.6

**The drawer opens from anywhere on the page, the top-right menu opens under its own
button, and the GPU stops corrupting the answer.**

Three fixes from the phone. The drawer could only be pulled out from a 24 dp strip on the
very left edge, and that strip sat on top of the sidebar button; `⋮` unfolded its menu at
the top-left corner instead of under the button; and a question asked with GPU acceleration
on came back as `lasazine … 12-12-12-12-…` for 76 seconds instead of an answer.

## The drawer and its button

- **The pull strip was in the way.** `VaultDrawer` laid a transparent `24.dp` box down the
  full left edge whenever the drawer was closed. It was the only place a swipe could start,
  and the sidebar button in the top bar — a 24 dp glyph with 8 dp of padding — sat under it,
  so most of the button's touch went to an invisible drag surface instead of the button.
- **The pull strip was also in the wrong place.** For a phone, the first ~20–30 dp of the
  left edge belongs to the system back gesture. On a One UI device the system takes a swipe
  that starts there before the app sees it.
- **The drawer wraps the page instead of covering it.** `VaultDrawer` now takes the page as
  `content` and lays the drawer out after it, so the gesture that opens it has the whole
  screen to start from. The 24 dp strip is gone.
- **A rightward swipe anywhere on the home screen pulls the drawer out**, from the first
  pixel of movement. The gesture claims nothing until a finger crosses the touch slop, so
  taps still reach the button under them; a mostly vertical drag is abandoned unconsumed, so
  the note list and the chat still scroll; a drag another gesture already took ends it, and
  text fields keep their cursor drag.
- **A short pull is enough.** About a fifth of the drawer's width — roughly 64 dp — opens it,
  and a flick opens it from less. Closing works the same from the other end, and while it is
  open a leftward swipe anywhere — the drawer or the scrim — closes it. The threshold and the
  flick speed live in `DrawerMotion`, covered by unit tests.
- **The sidebar button is a 48 × 48 dp target** with the same 24 dp mark in the same place.

## The `⋮` menu

`DropdownMenu` sat in a `Box` at the start of the screen's `Column`, outside the top bar, so
Material anchored the popup to the left edge: tapping `⋮` in the top-right corner opened the
menu at the top-left. The menu now lives in the `Box` that wraps the `⋮` glyph, so it opens
under the button that was touched.

## The answer that came out as tokens

A Qwen3.5-2B asked `마` answered with 76 seconds of `lasazine the 2-possibility … 12-12-12-12-…`.
The model was not the problem and the sampler was not either — the arithmetic under it was.
Three fast paths in ggml-vulkan are wrong on mobile Adreno/Mali drivers, and each one turns a
small model's numbers into noise rather than into a crash:

- **FP16 storage and compute**, which the backend picks on mobile when it can. A small model's
  logits overrun half precision.
- **The 4×8 integer dot product**, whose layout some of these drivers execute wrongly.
- **Cooperative matrices**, which they support only partially.

The engine now sets `GGML_VK_DISABLE_F16`, `GGML_VK_DISABLE_INTEGER_DOT_PRODUCT` and
`GGML_VK_DISABLE_COOPMAT` before `llama_backend_init()`, while ggml-vulkan registers its
devices — the only moment it reads them. The Vulkan path then computes in FP32 on the plain
shaders: slower than half precision, and an answer instead of a token loop. The settings
screen says so.

There was a second, quieter path to the same noise. With `n_gpu_layers = 0` llama.cpp still
took **every** registered backend when `model_params.devices` was null, and kept the Vulkan
device for the model's host buffers and graph. So turning GPU acceleration off in the app did
not keep the model off the GPU driver — a CPU turn ran through Vulkan anyway. `nativeLoad`
now passes an empty, null-terminated device list when no layer is offloaded, which leaves the
model built and run on the CPU backend alone. GPU acceleration stays **on by default**; it now
means the same thing it says.

Nothing else moved: the JNI ABI (4), the vault, the agent and the arm64-only packaging are as
they were in v1.1.5.

Verified: `:app:testDebugUnitTest` (279 tests, 0 failures), `:app:lintDebug` (0 errors,
25 warnings), `:app:assembleRelease`, `apksigner` — certificate SHA-256
`1a5e1aec517513901bbee5683f7ae4bc500ca7e3567c95bf9eacdfa8a6d59e6e`, the same key as
v1.0.0–v1.1.5.

- APK: `coradian-v1.1.6.apk` — 28,326,668 bytes
- SHA-256: `15dcb6c2d8d7a41296363538a6cb36879758b0a9363774d9f37e713a5f79eb9a`

## Honest limits

- **No arm64 device was available for a runtime check.** The composition, the gesture
  arithmetic and the menu's anchor are fixed in code and the gesture logic is tested on the
  JVM; the three Vulkan variables and the empty device list are set where ggml-vulkan and
  llama.cpp read them, and the rebuilt `libcoradian_llama.so` is in this APK. Whether the
  phone now answers instead of looping was not observed by this build.
- The FP32 path is slower than the FP16 one it replaces. That is the trade: correct numbers
  first.
- The system back gesture still owns the left edge of the screen; the drawer no longer depends
  on touching it.
- Still arm64-v8a only, still Android 8.0+, still one model at a time.
