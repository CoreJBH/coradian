# Coradian v1.1.8

**The phone stops closing when the GPU is on, and it stops getting hot: a driver
error is now a failed turn instead of a dead process, the Vulkan offload is a small
one, and the CPU runs four threads instead of six.**

Everything here came from a Galaxy device with v1.1.7 on it: with GPU acceleration
on, asking a question closed the app at once; with it off, the answer arrived fine
but the phone got hot enough that the turn slowed down in the middle of it.

## Why the app died

Nothing on the Kotlin side had a chance to react. ggml-vulkan is written against
`vulkan.hpp`'s throwing API, and a pipeline an Adreno driver refuses surfaces as a
C++ exception rather than a return code:

```cpp
// ggml-vulkan.cpp:829
pipeline->pipeline = device->device.createComputePipeline(VK_NULL_HANDLE, compute_pipeline_create_info).value;
```

`v1.1.7` called `nativeLoad()` and `nativeGenerate()` without a `try`. The
`vk::SystemError` from that line left the JNI method, and a C++ exception crossing
the JNI boundary calls `std::terminate()` — the app disappeared with `SIGABRT`
before `AiEngine`'s CPU fallback (`fellBack`) could ever run. The fallback was
written; it was simply never reached.

## What changed

**1. No native call can end the process any more** (`coradian_llama.cpp`)

`nativeGpuDevice()`, `nativeLoad()`, `nativeGenerate()` and `nativeFree()` are each
wrapped in `catch (const std::exception &)` plus a `catch (...)`:

- `nativeLoad()` records the exception's words in `g_last_problem` (visible in the
  settings screen through `nativeLastError()`), frees any `llama_model`/`llama_context`
  it had already allocated — the cleanup itself is caught, since a driver that just
  failed can fail again on the way down — and returns `0`. `0` is the value
  `AiEngine.load()` already treats as "the GPU refused it, load again on the CPU";
  that path is what now runs.
- `nativeGenerate()` returns the existing `\u0001DECODE_FAILED` marker, and its
  `busy` flag and sampler chain are released by scope guards on every path, so a
  throw mid-answer neither leaks nor leaves the engine permanently busy.
- `nativeGpuDevice()` answers `""` when the driver throws, which the app reads as
  "no GPU here" and loads on the CPU.
- `nativeFree()` catches too: a context is being discarded either way, and teardown
  talks to the same driver.

**2. A Vulkan model that loads and then fails is reloaded on the CPU** (`AiEngine.kt`)

A driver builds compute pipelines lazily, per shape, so a model can load onto the
GPU and fail on the first `llama_decode`. If that happens, nothing has been shown
to the user yet, and `gpuState` is `ACTIVE`, the engine frees the handle
(`reloadOnCpu()` — not `unload()`, which would cancel the very turn asking for the
retry), loads the same file with zero GPU layers, and runs the same round again,
once per turn. The settings line then reads "GPU unavailable, running on the CPU"
instead of the answer being an error.

**3. Fewer driver paths on the way in** (`coradian_llama.cpp`, `AiEngine.kt`)

- `GGML_VK_DISABLE_FUSION=1` joins the other three driver workarounds in
  `ensure_vulkan_safe_math()`, set before `llama_backend_init()`. ggml reads it at
  `ggml-vulkan.cpp:5916` into `device->disable_fusion`; a fused pipeline is built
  from the shapes of two tensors, which is where the Adreno rejected one.
- `GPU_LAYERS` is `8` instead of `99`. "All layers" exercised the full shader set
  of a Q4_K_M; eight exercises a fraction of it, and the layers left on the CPU are
  the ones the phone ran fine with the GPU switched off.
- `cparams.offload_kqv = false`: a phone's GPU shares the phone's RAM, so moving
  the KV cache onto it buys no memory and is one more allocation that can fail
  while the model already occupies the same heap.

**4. The heat: four threads, not six** (`AiEngine.kt`)

`(availableProcessors() - 1).coerceIn(2, 6)` pinned every big core on a modern
Galaxy. The ceiling is now `CPU_THREADS_MAX = 4`, which still leaves one core to
the UI and keeps prefill quick without holding the cluster at full clock for the
whole answer. Six threads throttling mid-turn is slower, not faster.

## Verified

- `:app:testDebugUnitTest` — 279 tests, 0 failures
- `:app:lintDebug` — 0 errors, 25 warnings (same set as v1.1.7)
- `:app:assembleRelease`, signed with the same key as v1.0.0–v1.1.7: certificate
  SHA-256 `1a5e1aec517513901bbee5683f7ae4bc500ca7e3567c95bf9eacdfa8a6d59e6e`
- `lib/arm64-v8a/libcoradian_llama.so` is rebuilt — 24,624,264 bytes (v1.1.7:
  24,620,960) — and carries the new strings `GGML_VK_DISABLE_FUSION`,
  `Vulkan load failed: ` and `Vulkan decode failed: `.

- APK: `coradian-v1.1.8.apk` — 28,326,672 bytes
- SHA-256: `02f17a457f9561d57c3acf032732863bad2a72e794e2f4a1e62b367643dcf1ac`

## Honest limits

- **No arm64 device was available to this build.** The exception handling, the
  fusion switch, the eight layers and the thread ceiling are in the shipped code
  and `.so`; that a particular Adreno now completes a GPU turn was not observed
  here. What is certain is the failure mode: if it still refuses, the exception is
  caught and the turn is answered on the CPU.
- **The GPU offload is deliberately small now.** Eight layers off a Qwen3.5-class
  model leave most of the arithmetic on the CPU, so GPU mode is not dramatically
  faster than v1.1.7 was meant to be; the gain that matters here is a crashless
  and cooler phone.
- **Heat was not measured with a thermometer.** The thread ceiling is the change
  that removes the six-core burn; how warm the back of the phone gets in a long
  session is the user's observation, not a number from this build host.
- Still arm64-v8a only, still Android 8.0+, still one model at a time.
