# Coradian v1.1.7

**The phone's GPU is found again: the settings screen names the Adreno instead of saying
there is no Vulkan GPU.**

One fix from the phone. On a Galaxy device with v1.1.6, Settings → GPU acceleration read
`No Vulkan GPU — running on the CPU` while the phone's Adreno was registered with the Vulkan
backend all along. The engine did offload when asked; only the line that names the device
looked at the wrong list.

## What the screen was reading

`nativeGpuDevice()` walked the backends `llama_backend_init()` registered and accepted a
device only when it was `GGML_BACKEND_DEVICE_TYPE_GPU`. ggml-vulkan classifies a device by
where its memory lives (`ggml-vulkan.cpp`, `ggml_backend_vk_device_get_type`): a discrete
card is `GGML_BACKEND_DEVICE_TYPE_GPU`, and an integrated GPU — every Adreno, Mali and
Xclipse a phone carries, sharing host memory with the CPU — is
`GGML_BACKEND_DEVICE_TYPE_IGPU`. On the hardware this app ships to, the loop matched nothing
and returned `""`, which the settings screen renders as "No Vulkan GPU".

The fix accepts both types:

```cpp
const enum ggml_backend_dev_type type = ggml_backend_dev_type(device);
if (type != GGML_BACKEND_DEVICE_TYPE_GPU && type != GGML_BACKEND_DEVICE_TYPE_IGPU) continue;
```

## What the screen says now

The name it shows is the device **description** — `Adreno (TM) 730`, the model the phone's
driver reports — rather than the backend's own `Vulkan0`, which tells the user nothing about
the hardware in their hand. `LlamaBridge.gpuDevice()` already documented this shape
(`Adreno (TM) 740`, `Mali-G715`), and the settings line is `Vulkan · %1$s`. When a driver
offers no description, the backend device name is the fallback; the result is never empty
when a GPU exists, and the string is only chosen when it is non-empty.

Nothing else moved. `ensure_vulkan_safe_math()` still sets `GGML_VK_DISABLE_F16`,
`GGML_VK_DISABLE_INTEGER_DOT_PRODUCT` and `GGML_VK_DISABLE_COOPMAT` before the backend
registers its devices, `nativeLoad()` still keeps the Vulkan device out of a nonzero-layer
load by passing an empty device list, the JNI ABI (4), the vault, the agent and the
arm64-only packaging are as they were in v1.1.6. GPU acceleration stays on by default.

Verified: `:app:testDebugUnitTest` (279 tests, 0 failures), `:app:lintDebug` (0 errors,
25 warnings), `:app:assembleRelease`, `apksigner` — certificate SHA-256
`1a5e1aec517513901bbee5683f7ae4bc500ca7e3567c95bf9eacdfa8a6d59e6e`, the same key as
v1.0.0–v1.1.6. The `libcoradian_llama.so` in this APK is rebuilt (24,620,960 bytes in the
APK, different from v1.1.6's 24,620,784), and its `nativeGpuDevice` compares the device type
against both GPU and integrated GPU before reading the description.

- APK: `coradian-v1.1.7.apk` — 28,326,672 bytes
- SHA-256: `81af7d7ab3734dfd2070dbc9d566e415d1d3b6d5ba0d8fc3cc8df757f25161ab`

## Honest limits

- **No arm64 device was available to this build.** The type test and the name choice are
  fixed in code and confirmed in the shipped `.so`; whether a particular phone's Adreno
  description string reads well on screen was not observed here.
- Still arm64-v8a only, still Android 8.0+, still one model at a time.
