package com.corejbh.coradian.ai

import java.io.File

/**
 * The llama.cpp engine, as seen from Kotlin.
 *
 * A handle is one loaded model plus one context. Loading is expensive (seconds
 * and the model's full size in RAM), so nothing here loads on its own: [AiEngine]
 * decides when to call [load] and [free], and [Preload] whether that may be before
 * there is a question.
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
     * there is no layer count to pass and nothing to offload.
     *
     * @param threads how many threads read the prompt and how many write the answer
     * @param cores the cores they may run on, as a bit mask; 0 for any
     * @param repack lay the weights out for the matrix instructions, which takes a copy
     *   of them in memory (see [CpuProfile.mayRepack])
     */
    fun load(
        path: String,
        contextSize: Int,
        threads: CpuProfile.ThreadPlan,
        cores: Long,
        repack: Boolean,
        batch: Int = 512
    ): Long = nativeLoad(path, contextSize, threads.read, threads.write, cores, batch, repack)

    fun backendInit() {
        if (available()) nativeBackendInit()
    }

    fun free(handle: Long) {
        if (handle != 0L) nativeFree(handle)
    }

    /**
     * Asks for other thread counts. A turn that is running takes them up before its next
     * token, so a phone that is getting hot is relieved in the middle of an answer.
     * Never more than the model was loaded with.
     */
    fun setThreads(handle: Long, threads: CpuProfile.ThreadPlan) {
        if (handle != 0L) nativeSetThreads(handle, threads.read, threads.write)
    }

    /** What the last [generate] cost, or null when there was none. */
    fun lastCost(handle: Long): AnswerCost? {
        if (handle == 0L) return null
        val values = nativeStats(handle)
        if (values.size < 5 || values[0] <= 0L) return null
        return AnswerCost(
            promptTokens = values[0],
            keptTokens = values[1],
            readMicros = values[2],
            writtenTokens = values[3],
            writeMicros = values[4]
        )
    }

    fun formatChat(handle: Long, messages: List<Pair<String, String>>, addAssistant: Boolean): String =
        nativeFormatChat(
            handle,
            messages.map { it.first }.toTypedArray(),
            messages.map { it.second }.toTypedArray(),
            addAssistant
        )

    /**
     * Reads [text], the front of the next prompt, so that a question finds it read.
     *
     * [stable] is the part of it that is the same every day, and [state] the file what was
     * read of that part is kept in between two starts of the app. Reading it takes seconds,
     * and putting it back takes a moment. Without [mayRead] it is only put back.
     */
    fun readAhead(handle: Long, text: String, stable: String, state: File?, mayRead: Boolean): Warmth =
        if (handle == 0L || text.isEmpty()) Warmth.FAILED
        else Warmth.entries.getOrElse(
            nativeReadAhead(handle, text, stable, state?.absolutePath.orEmpty(), mayRead)
        ) { Warmth.FAILED }

    /** How [readAhead] went; the order is the engine's. FOLLOWED: only what comes after the rules was read. */
    enum class Warmth { FAILED, STANDING, RESTORED, READ, FOLLOWED }

    /**
     * Writes an answer to [prompt].
     *
     * The engine keeps what it has read. A prompt that begins like the last one is read
     * only from where it differs, and [settledMessages], the number of messages at the
     * front that will stand there unchanged next time, tells it where that will be.
     */
    fun generate(
        handle: Long,
        prompt: String,
        settledMessages: Int,
        maxTokens: Int,
        sampling: Sampling,
        toolGrammar: String,
        sink: TokenSink
    ): String = nativeGenerate(
        handle, prompt, settledMessages, maxTokens,
        sampling.temperature, sampling.topP, sampling.topK,
        sampling.repeatPenalty, sampling.presencePenalty,
        toolGrammar, sink
    )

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
        readThreads: Int,
        writeThreads: Int,
        cores: Long,
        batch: Int,
        repack: Boolean
    ): Long
    private external fun nativeBackendInit()
    private external fun nativeLastError(): String
    private external fun nativeInspectModel(path: String): String
    private external fun nativeFree(handle: Long)
    private external fun nativeSetThreads(handle: Long, readThreads: Int, writeThreads: Int)
    private external fun nativeStats(handle: Long): LongArray
    private external fun nativeCancel(handle: Long)
    private external fun nativeContextSize(handle: Long): Int
    private external fun nativeCountTokens(handle: Long, text: String): Int
    private external fun nativeFormatChat(
        handle: Long,
        roles: Array<String>,
        contents: Array<String>,
        addAssistant: Boolean
    ): String
    private external fun nativeReadAhead(
        handle: Long,
        text: String,
        stable: String,
        state: String,
        mayRead: Boolean
    ): Int
    private external fun nativeGenerate(
        handle: Long,
        prompt: String,
        settledMessages: Int,
        maxTokens: Int,
        temperature: Float,
        topP: Float,
        topK: Int,
        repeatPenalty: Float,
        presencePenalty: Float,
        toolGrammar: String,
        sink: TokenSink
    ): String
}

/** What one generation cost: tokens and time, for reading and for writing. */
data class AnswerCost(
    val promptTokens: Long,
    /** Prompt tokens that did not have to be read again. */
    val keptTokens: Long,
    val readMicros: Long,
    val writtenTokens: Long,
    val writeMicros: Long
) {
    val readTokens: Long get() = (promptTokens - keptTokens).coerceAtLeast(0L)
    val readSeconds: Double get() = readMicros / 1_000_000.0
    val writtenPerSecond: Double
        get() = if (writeMicros <= 0L) 0.0 else writtenTokens * 1_000_000.0 / writeMicros

    /** Two rounds of the same answer, as one. */
    operator fun plus(other: AnswerCost) = AnswerCost(
        promptTokens + other.promptTokens,
        keptTokens + other.keptTokens,
        readMicros + other.readMicros,
        writtenTokens + other.writtenTokens,
        writeMicros + other.writeMicros
    )
}

/**
 * What the person waited for, on the clock and not in the engine.
 *
 * [loadMillis] is there on the first answer after a load only, and [loadedAhead] says that
 * the load was over, or under way, before the question came.
 */
data class AnswerTiming(
    val loadMillis: Long?,
    val loadedAhead: Boolean,
    /** From the question to the first word on the screen, a load in between included. */
    val firstWordMillis: Long?,
    /** The part of that which was neither loading nor reading the question. */
    val waitedMillis: Long = 0,
    /** Why the model was not loaded ahead, when this answer had to load it. */
    val notAhead: Preload.Reason? = null,
    val threads: CpuProfile.ThreadPlan? = null,
    val thermalStatus: Int = CpuProfile.THERMAL_NONE
)

/**
 * Loads the native libraries once, and remembers whether each one is there.
 *
 * A device whose ABI is not arm64-v8a, or a build where the native step was
 * skipped, gets `false` instead of a crash: the app then says the on-device
 * engine is unavailable rather than failing at the first question.
 */
object NativeLoader {
    /**
     * The engine build that is loaded, or null when none could be.
     *
     * The best build this processor can run is tried first. Exactly one is loaded: they
     * export the same names.
     */
    val engine: CpuProfile.Engine? by lazy {
        CpuProfile.engines.firstOrNull { load(it.library) }
    }

    val llama: Boolean get() = engine != null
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

    const val COARDIAN_ABI = 11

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
