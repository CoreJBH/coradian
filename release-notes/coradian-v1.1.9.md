# Coradian v1.1.9

**The GPU acceleration is gone: the engine is CPU only, and the APK went from 28 MB to
8 MB. Nothing about the way you ask a question changed — the model loads the same way,
answers on the same four threads, and the settings screen has one switch fewer.**

The decision came from the phone, not from a benchmark table. On a Galaxy device,
v1.1.8's Vulkan offload was slower than the CPU, made the UI stutter and the phone warm,
and produced broken tokens when a driver path went wrong. It was paying 20 MB of APK and
a class of crash for a slower answer.

## What changed

**1. The Vulkan backend is not in the build any more** (`llama-jni/CMakeLists.txt`)

The whole `CORADIAN_VULKAN` block is deleted, along with the host shader-generator
toolchain it needed. `GGML_VULKAN` is forced `OFF` rather than left at its default,
because a build directory configured by v1.1.8 still carries `GGML_VULKAN:BOOL=ON` in its
CMake cache — a default would have been overridden by that stale entry and the backend
would have come back silently.

`app/src/main/cpp/third_party/` (18 MB of Vulkan C++ headers and SPIR-V headers, vendored
only for that backend) is removed from the repository. The build no longer needs `glslc`
from the NDK's `shader-tools/`, and no longer needs a host `g++`/`clang++` or zig to build
ggml's shader generator: the engine now configures with the Android toolchain alone.

**2. The JNI bridge lost its GPU half** (`coradian_llama.cpp`)

- `ensure_vulkan_safe_math()` — the four `GGML_VK_DISABLE_*` environment variables — is
  gone. There is no Vulkan device registration left for them to guard.
- `nativeGpuDevice()` is gone, and so is the `ggml-backend.h` include that only it used.
- `nativeLoad()` no longer takes a layer count. It sets `mparams.n_gpu_layers = 0` and an
  explicit CPU-only device list, so no weights leave the CPU and llama.cpp cannot choose a
  device on its own even if one is ever registered again. `cparams.offload_kqv` stays
  `false`; on a CPU engine there is nowhere else for the KV cache to go.
- The failure text is now `native load failed: …` / `native decode failed: …` instead of
  the Vulkan-specific wording.

**What was deliberately kept, unchanged:** the `try`/`catch` around `nativeLoad()`,
`nativeGenerate()` and `nativeFree()`, the `BusyGuard` and `SamplerGuard` scope guards,
and the `\u0001DECODE_FAILED` / `\u0001CONTEXT_FULL` markers. The backend that motivated
them is gone, but the JNI boundary rule is not: a C++ exception crossing it still calls
`std::terminate()`, and the engine is still third-party C++.

**3. The setting is gone from the app** (`SettingsScreen.kt`, `Strings.kt`,
`SettingsStore.kt`, `CoradianViewModel.kt`, `AiEngine.kt`, `LlamaBridge.kt`)

- The **GPU acceleration** section, its toggle, the `gpuEnabled` preference and its
  `gpu_enabled` key, the `GpuState` enum (`OFF`/`ACTIVE`/`FALLBACK`/`UNSUPPORTED`), the
  device-name line, and the `reloadOnCpu()` retry path are removed.
- Six strings (`gpuLabel`, `gpuDetail`, `gpuActive`, `gpuCpuOnly`, `gpuFallback`,
  `gpuNoDevice`) are removed from all three tables, so no screen can show a GPU state.
- `CPU_THREADS_MAX = 4` is unchanged: the thread ceiling was a heat fix, not a GPU one.
- The JNI ABI marker is bumped to **5** (`coradian_abi.c`, `NativeLoader.COARDIAN_ABI`),
  because `nativeLoad()` and the removed `nativeGpuDevice()` both changed signatures. A
  stale v1.1.8 `libcoradian_llama.so` next to v1.1.9 Kotlin is reported as an ABI
  mismatch instead of crashing at the first question.

**4. Version and public face**

`versionCode 11`, `versionName 1.1.9`. README badges and build instructions now describe
a CPU-only engine, and the settings screen's "About" line reports `Coradian 1.1.9`.

## Verified

- `:app:testDebugUnitTest` — 279 tests, 0 failures (same suite as v1.1.8; there were no
  GPU-only tests to change)
- `:app:lintDebug` — 0 errors, 24 warnings (v1.1.8: 25; the GPU source strings are gone)
- `:app:assembleRelease`, signed with the same key as v1.0.0–v1.1.8: certificate SHA-256
  `1a5e1aec517513901bbee5683f7ae4bc500ca7e3567c95bf9eacdfa8a6d59e6e`
- `lib/arm64-v8a/libcoradian_llama.so` — **4,307,152 bytes** (v1.1.8: 24,624,264). The
  library contains no `ggml_backend_vk`, no `GGML_VK_DISABLE_*` and no `nativeGpuDevice`
  string or symbol. The single `vulkan` literal left in the file is ggml's backend-name
  table; the vendored `ggml-vulkan.cpp` is still in the source tree but is not compiled
  and contributes no bytes.
- APK: `coradian-v1.1.9.apk` — **8,010,512 bytes** (v1.1.8: 28,326,672)
- SHA-256: `916677f96dd4c8c469494bf54c0c5ca53fc98a34c1fea66106c8ef9032e53bc8`
- `apksigner verify --print-certs`: verifies, APK Signature Scheme v2, one signer, DN
  `CN=Coradian, OU=Mobile, O=Coradian, L=Gumi, C=KR`, RSA 4096

## Honest limits

- **No arm64 device was available to this build.** That the phone now asks and answers
  without a GPU is the same code path it already ran whenever the GPU switch was off in
  v1.1.8, and the built library contains no GPU backend; the removal itself was not
  re-observed on hardware here.
- **Only the v2 signature scheme is used**, as in every previous release: `minSdk 26`
  verifies v2, and a JAR signature would add a second, weaker digest over the same files.
- **Smaller, not faster.** Removing Vulkan does not speed the CPU path up; the gain is
  the 20 MB and the crash class that came with the GPU backend.
- Still arm64-v8a only, still Android 8.0+, still one model at a time.
