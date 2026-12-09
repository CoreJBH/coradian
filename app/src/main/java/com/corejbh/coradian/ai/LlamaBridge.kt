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
     * The engine runs on the CPU, always: v1.1.9 removed the GPU backend, so
     * there is no layer count to pass and nothing to offload. [threads] is the
     * only performance choice the caller makes.
     */
    fun load(
        path: String,
        contextSize: Int,
        threads: Int,
        batch: Int = 512
    ): Long = nativeLoad(path, contextSize, threads, batch)

    fun backendInit() {
        if (available()) nativeBackendInit()
    }

    fun free(handle: Long) {
        if (handle != 0L) nativeFree(handle)
    }

    /**
     * Changes how many CPU threads the context uses.
     *
     * `Fast` mode takes one core's worth more than the default ceiling. The
     * count is fixed when a context starts, and reloading a gigabyte of weights
     * to change a number would cost more than the threads save, so the loaded
     * context is moved instead. A turn that is generating owns the context, and
     * the engine leaves the count alone until that turn ends.
     */
    fun setThreads(handle: Long, threads: Int) {
        if (handle != 0L && threads > 0) nativeSetThreads(handle, threads)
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
        batch: Int
    ): Long
    private external fun nativeBackendInit()
    private external fun nativeLastError(): String
    private external fun nativeInspectModel(path: String): String
    private external fun nativeFree(handle: Long)
    private external fun nativeSetThreads(handle: Long, threads: Int)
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

    const val COARDIAN_ABI = 6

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
