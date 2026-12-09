# Coradian v1.1.4

**The model can use the phone's GPU — and the screen stopped stuttering.**

Three things a phone should do and v1.1.3 did not: put the model on the GPU when there
is one, open the sidebar with a swipe instead of only a button, and keep the hypercube
turning without a hitch every twenty-four seconds. Plus two fixes that were visible
every day: a new note now opens in the editor, and a note you just created is opened
instead of being dropped back on the home screen.

## Vulkan GPU, with the CPU behind it

- **The Vulkan backend is compiled into the engine.** `GGML_VULKAN=ON` builds ggml's
  Vulkan backend into `libcoradian_llama.so`; the compute shaders are compiled at build
  time by the NDK's own `glslc` and travel inside the library, so nothing is compiled or
  downloaded on the phone.
- **The weights are placed when the model is loaded.** With the GPU switch on (default)
  and a Vulkan device present, the whole model is offloaded (`n_gpu_layers = 99`, which
  llama.cpp clamps to the model's layer count) and KQV is offloaded with it.
- **A GPU that cannot take it does not fail the question.** If the load fails — a driver
  out of memory, a quantisation the shaders do not cover — the model is loaded again with
  the weights on the CPU, and the answer is computed there.
- **The screen says which one is working.** Settings → GPU acceleration shows
  `Vulkan · <device>` when the GPU has the weights, `GPU failed — running on the CPU`
  after a fallback, and `No Vulkan GPU — running on the CPU` when the phone has none.
  The switch is remembered; turning it off releases the model so it is reloaded on the
  CPU at the next question.
- **Android 8 and 9 keep working.** `vkGetPhysicalDeviceFeatures2` is the one Vulkan 1.1
  function the backend called directly and the one the NDK's API-26 loader does not
  export: linked directly, it would have kept the whole engine library — CPU backend
  included — from loading on those phones. It now goes through the dynamic dispatcher
  the backend already builds, and a driver without it answers with the 1.0 feature set,
  which reads as "not supported" and keeps that device on the CPU.
- **On a Vulkan 1.2 driver it runs; below that it declines.** The backend requires
  Vulkan 1.2, and a phone below it registers no GPU device at all — the app then runs on
  the CPU as before.
- The JNI ABI is 4: `nativeLoad` takes the layer count, and `nativeGpuDevice()` reports
  the device.

## The sidebar opens with a swipe

v1.1.3's drawer was an `AnimatedVisibility` over a boolean: it could appear and it could
disappear, but there was nothing to drag, so a left-to-right swipe on the home screen did
nothing. The drawer is now one surface whose position is a single value — the finger moves
it, a release settles it to open or closed, the scrim follows it, and dragging left on the
drawer puts it back. The edge swipe lives on the home screen only; a note keeps its own
horizontal gestures.

## A hypercube that keeps turning

The mark jumped once per revolution and restarted when the composable was rebuilt. Two
causes, both fixed:

- **The tilt was not periodic.** The angle wrapped at 2π while the tilt ran at 0.7, 0.5 and
  0.35 times it, so the slow drift never returned to where it started and the figure
  snapped to a new tilt every 24 seconds. Every motion is now a whole multiple of a quarter
  turn and the phase wraps at 8π, where the projection closes on itself.
- **Each mark owned its angle.** Thinking line and speaking line are different composables,
  so the swap back and forth reset the cube mid-turn. One shared phase now advances once
  per frame and every mark reads it, so a mark that is rebuilt continues the motion.
- The chat list also stopped re-measuring on every token: the follow-the-answer scroll is
  keyed to a coarse step instead of each character.

## A new note opens in the editor

- **It always did in the code, and never in practice.** The editor route resolves its note
  out of the vault snapshot, and v1.1.3 fired the "open it" callback while the snapshot was
  still being rebuilt: the route found no note, gave up, and dropped the user back on the
  home screen. The snapshot is now rebuilt before the callback runs, from the drawer and
  from the top bar alike, and the drawer closes as the editor opens.
- **The folder is not carried over.** A note created from the top bar no longer lands in
  the folder the drawer happened to be showing.
- `NoteOpening` holds the two decisions (a created note opens; a note the vault does not
  hold does not) and is covered by unit tests.

## Smaller

- The vault snapshot and the ranked note search for a question run on
  `Dispatchers.Default` instead of the caller's thread, so asking a question no longer
  freezes the main thread while every note is scored (the v1.1.3 review's Medium).

Verified: `:app:testDebugUnitTest` (261 tests, 0 failures), `:app:lintDebug` (0 errors),
`:app:assembleRelease`, `tools/utf8_test.cpp`, `apksigner` — certificate SHA-256
`1a5e1aec517513901bbee5683f7ae4bc500ca7e3567c95bf9eacdfa8a6d59e6e`, the same key as
v1.0.0–v1.1.3.

## Honest limits

- **No arm64 device was available for a runtime check.** The APK builds, signs and
  installs, and the Vulkan backend is in the library (`ggml_backend_vk` symbols and the
  compiled shaders are present), but "a phone's GPU actually answers a question faster"
  is not something this build could observe. The CPU path is unchanged and is what runs
  if the GPU path declines.
- **The NDK's `glslc` is shaderc v2022.3.** Cooperative-matrix, integer-dot-product,
  bf16 and fp4 shader variants are therefore not generated for this build; the baseline
  Vulkan shaders are. The probe reports each of those as unsupported, exactly as it would
  for a phone without the extension.
- Still arm64-v8a only, still one model at a time, still no vision or embeddings.
