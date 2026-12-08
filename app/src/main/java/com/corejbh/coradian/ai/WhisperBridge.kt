package com.corejbh.coradian.ai

/**
 * The whisper.cpp engine, as seen from Kotlin.
 *
 * The same rules as [LlamaBridge]: nothing loads until a file is actually being
 * transcribed, the handle is freed straight after, and while idle this object
 * holds no model memory. Audio is passed in as 16 kHz mono float PCM that the
 * app decoded locally; no audio or text is written to disk by the native side.
 */
object WhisperBridge {

    const val DETECT_LANGUAGE: String = ""

    fun available(): Boolean = NativeLoader.whisper

    fun load(path: String): Long = nativeLoad(path)

    fun free(handle: Long) {
        if (handle != 0L) nativeFree(handle)
    }

    /**
     * Transcribes [pcm]. The result starts with `lang:xx` on its own line, then
     * the transcript, one segment per line.
     */
    fun transcribe(handle: Long, pcm: FloatArray, language: String, threads: Int): String =
        nativeTranscribe(handle, pcm, language, threads)

    /** Splits the native result into the detected language and the text. */
    fun splitResult(raw: String): Pair<String, String> {
        if (!raw.startsWith("lang:")) return "" to raw.trim()
        val newline = raw.indexOf('\n')
        if (newline < 0) return raw.removePrefix("lang:").trim() to ""
        val language = raw.substring(5, newline).trim()
        return language to raw.substring(newline + 1).trim()
    }

    private external fun nativeLoad(path: String): Long
    private external fun nativeFree(handle: Long)
    private external fun nativeTranscribe(handle: Long, pcm: FloatArray, language: String, threads: Int): String
}
