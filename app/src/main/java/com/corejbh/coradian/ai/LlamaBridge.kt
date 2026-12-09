package com.corejbh.coradian.ai

/**
 * The llama.cpp engine, as seen from Kotlin.
 *
 * A handle is one loaded model plus one context. Loading is expensive (seconds
 * and the model's full size in RAM), so nothing here loads on its own: the app
 * calls [nativeLoad] the first time a question is asked and [nativeFree] when
 * the user turns AI off or picks another model. Between those two moments this
 * object holds no memory at all.
 *
 * Generation runs on a background thread and streams pieces back through
 * [TokenSink]. Returning `false` from [TokenSink.onToken] stops the loop on the
 * spot, which is how a stop marker or a cancel ends a turn without waiting for
 * the model to finish.
 */
object LlamaBridge {

    const val CONTEXT_FULL: String = "\u0001CONTEXT_FULL"
    const val DECODE_FAILED: String = "\u0001DECODE_FAILED"

    interface TokenSink {
        /** @return false to stop generating immediately. */
        fun onToken(piece: String): Boolean
    }

    fun available(): Boolean = NativeLoader.llama

    /**
     * Loads a model.
     *
     * [gpuLayers] is how many transformer layers are handed to the GPU: a large
     * number (99) means "all of them", 0 means the CPU only. The engine itself
     * decides whether it can honour that: a build with the Vulkan backend and a
     * device that reports one offloads, and anything else keeps the weights on
     * the CPU instead of failing the load.
     */
    fun load(
        path: String,
        contextSize: Int,
        threads: Int,
        batch: Int = 512,
        gpuLayers: Int = 0
    ): Long = nativeLoad(path, contextSize, threads, batch, gpuLayers)

    /**
     * The GPU the engine can offload to (`Adreno (TM) 740`, `Mali-G715`), or an
     * empty string when this build has no Vulkan backend or the device has no
     * Vulkan GPU. Asked after [nativeBackendInit]; it never loads a model.
     */
    fun gpuDevice(): String = if (available()) nativeGpuDevice() else ""

    fun backendInit() {
        if (available()) nativeBackendInit()
    }

    fun free(handle: Long) {
        if (handle != 0L) nativeFree(handle)
    }

    fun formatChat(handle: Long, messages: List<Pair<String, String>>, addAssistant: Boolean): String =
        nativeFormatChat(
            handle,
            messages.map { it.first }.toTypedArray(),
            messages.map { it.second }.toTypedArray(),
            addAssistant
        )

    fun generate(
        handle: Long,
        prompt: String,
        maxTokens: Int,
        temperature: Float,
        topP: Float,
        sink: TokenSink
    ): String = nativeGenerate(handle, prompt, maxTokens, temperature, topP, sink)

    fun cancel(handle: Long) {
        if (handle != 0L) nativeCancel(handle)
    }

    fun contextSize(handle: Long): Int = if (handle == 0L) 0 else nativeContextSize(handle)

    fun countTokens(handle: Long, text: String): Int = if (handle == 0L) -1 else nativeCountTokens(handle, text)

    /**
     * The engine's own words for the last failed load: `unknown model
     * architecture: 'qwen35'`, `invalid magic`, `failed to allocate ...`. Empty
     * when the engine never complained.
     */
    fun lastError(): String = if (available()) nativeLastError() else ""

    /**
     * Reads a GGUF's declared architecture (`qwen35`, `llama`, ...) without
     * loading the weights, or one of the markers below when the file is not a
     * usable GGUF.
     */
    fun inspect(path: String): String = if (available()) nativeInspectModel(path) else "ENGINE_MISSING"

    const val FILE_MISSING: String = "FILE_MISSING"
    const val FILE_EMPTY: String = "FILE_EMPTY"
    const val NOT_GGUF: String = "NOT_GGUF"

    private external fun nativeLoad(
        path: String,
        contextSize: Int,
        threads: Int,
        batch: Int,
        gpuLayers: Int
    ): Long
    private external fun nativeBackendInit()
    private external fun nativeGpuDevice(): String
    private external fun nativeLastError(): String
    private external fun nativeInspectModel(path: String): String
    private external fun nativeFree(handle: Long)
    private external fun nativeCancel(handle: Long)
    private external fun nativeContextSize(handle: Long): Int
    private external fun nativeCountTokens(handle: Long, text: String): Int
    private external fun nativeFormatChat(
        handle: Long,
        roles: Array<String>,
        contents: Array<String>,
        addAssistant: Boolean
    ): String
    private external fun nativeGenerate(
        handle: Long,
        prompt: String,
        maxTokens: Int,
        temperature: Float,
        topP: Float,
        sink: TokenSink
    ): String
}

/**
 * Loads the two native libraries once, and remembers whether each one is there.
 *
 * A device whose ABI is not arm64-v8a, or a build where the native step was
 * skipped, gets `false` instead of a crash: the app then says the on-device
 * engine is unavailable rather than failing at the first question.
 */
object NativeLoader {
    val llama: Boolean by lazy { load("coradian_llama") }
    val whisper: Boolean by lazy { load("coradian_whisper") }

    /**
     * The engine layer's JNI ABI, or -1 when the marker library is missing.
     * The bridges are written against [COARDIAN_ABI]; a mismatch means the
     * packaged .so files and this Kotlin code were built from different sources.
     */
    val abi: Int by lazy {
        if (!load("coradian_abi")) return@lazy -1
        try {
            NativeAbi.nativeAbiVersion()
        } catch (_: Throwable) {
            -1
        }
    }

    const val COARDIAN_ABI = 4

    private fun load(name: String): Boolean = try {
        System.loadLibrary(name)
        true
    } catch (_: Throwable) {
        false
    }
}

/** The marker library's one function. */
object NativeAbi {
    external fun nativeAbiVersion(): Int
}
