package com.corejbh.coradian.ai

/**
 * Keeps a reasoning block out of the answer the user sees.
 *
 * Qwen3-family models (and the `qwen35` model the app ships against) open a turn
 * with `think` / `/think` tags and put their thinking in English inside them
 * before writing the answer. That block is for the model, not for the reader:
 * shown literally it is a wall of English reasoning in the middle of a Korean
 * answer.
 *
 * This filter removes it while the tokens are still arriving. It holds back the
 * smallest tail that could still become either tag - "thi" must not be printed
 * before "nk>" arrives - emits everything outside the block immediately, and
 * reports [thinking] so the screen can show the spinning mark instead of raw
 * reasoning. Once the closing tag arrives, only the answer that follows is
 * emitted.
 *
 * The block may also be opened by the chat template rather than by the model
 * (llama.cpp's thinking templates append the opening tag to the generation
 * prompt); [startInsideThink] begins the filter already in that state.
 *
 * Edge cases are deliberately quiet rather than surprising: an empty block
 * produces nothing, a block that never closes is dropped entirely at [flush]
 * (reasoning is never the answer), and text with no tags passes through
 * unchanged.
 */
class ThinkFilter(private val startInsideThink: Boolean = false) {

    private val pending = StringBuilder()
    private var inside = startInsideThink
    private var sawOpen = startInsideThink
    private var sawClose = false

    /** True while the tokens being consumed belong to the reasoning block. */
    val thinking: Boolean get() = inside

    /** True once a reasoning block has started, whether or not it has ended. */
    val sawThink: Boolean get() = sawOpen

    /** True once the closing tag has arrived, so what follows is the answer. */
    val answered: Boolean get() = sawClose && !inside

    /** Feeds one piece and returns the text that is safe to display right now. */
    fun push(piece: String): String {
        if (piece.isEmpty()) return ""
        pending.append(piece)
        val out = StringBuilder()
        while (pending.isNotEmpty()) {
            if (inside) {
                val index = pending.indexOf(CLOSE)
                if (index >= 0) {
                    pending.delete(0, index + CLOSE.length)
                    inside = false
                    sawClose = true
                    continue
                }
                // Keep only the tail that could still be a split closing tag.
                val keep = longestPrefixSuffix(pending, CLOSE)
                if (pending.length > keep) pending.delete(0, pending.length - keep)
                break
            }
            val index = pending.indexOf(OPEN)
            if (index >= 0) {
                out.append(pending, 0, index)
                pending.delete(0, index + OPEN.length)
                inside = true
                sawOpen = true
                continue
            }
            // No complete opening tag: emit everything except a tail that could
            // still become one.
            val keep = longestPrefixSuffix(pending, OPEN)
            val emit = pending.length - keep
            if (emit > 0) {
                out.append(pending, 0, emit)
                pending.delete(0, emit)
            }
            break
        }
        return out.toString()
    }

    /**
     * Any held-back text at the end of a generation.
     *
     * An unclosed reasoning block is dropped, not shown: half a thought is not
     * an answer, and the screen already has [thinking] for that moment.
     */
    fun flush(): String {
        if (inside) {
            pending.setLength(0)
            return ""
        }
        val rest = pending.toString()
        pending.setLength(0)
        return rest
    }

    private fun longestPrefixSuffix(buffer: StringBuilder, tag: String): Int {
        val max = minOf(tag.length - 1, buffer.length)
        for (length in max downTo 1) {
            var matches = true
            for (index in 0 until length) {
                if (buffer[buffer.length - length + index] != tag[index]) {
                    matches = false
                    break
                }
            }
            if (matches) return length
        }
        return 0
    }

    companion object {
        const val OPEN = "<think>"
        const val CLOSE = "</think>"

        /** The visible part of [text], with every reasoning block removed. */
        fun strip(text: String, startInsideThink: Boolean = false): String {
            if (!startInsideThink && text.indexOf(OPEN) < 0 && text.indexOf(CLOSE) < 0) return text
            val filter = ThinkFilter(startInsideThink)
            return filter.push(text) + filter.flush()
        }
    }
}
