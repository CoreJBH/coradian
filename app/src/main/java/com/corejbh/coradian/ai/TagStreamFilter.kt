package com.corejbh.coradian.ai

/**
 * Keeps a tool tag out of the text the user sees while it is still streaming.
 *
 * Tokens arrive a few characters at a time, so `<tool>` can be split across
 * three of them and `{"name":…}` can be half written when the frame is drawn.
 * This filter holds back the smallest tail that could still become an opening
 * tag, emits everything else immediately, and once the tag has started it stays
 * silent until the closing tag arrives — after which it reports [complete] and
 * the generator can stop.
 */
class TagStreamFilter(
    private val open: String = ToolCallParser.OPEN,
    private val close: String = ToolCallParser.CLOSE
) {
    private val pending = StringBuilder()
    private var insideTag = false
    private var sawOpen = false
    private var sawClose = false

    val complete: Boolean get() = sawOpen && sawClose
    val hasTag: Boolean get() = sawOpen

    /** Feeds one piece and returns the text that is safe to display right now. */
    fun push(piece: String): String {
        if (piece.isEmpty()) return ""
        pending.append(piece)
        if (!sawOpen) {
            val index = pending.indexOf(open)
            if (index >= 0) {
                val visible = pending.substring(0, index)
                pending.delete(0, index + open.length)
                sawOpen = true
                insideTag = true
                return visible
            }
            // Keep the longest tail that is a prefix of the opening tag.
            val keep = longestPrefixSuffix(pending, open)
            if (pending.length <= keep) return ""
            val visible = pending.substring(0, pending.length - keep)
            pending.delete(0, pending.length - keep)
            return visible
        }
        if (insideTag) {
            val index = pending.indexOf(close)
            if (index >= 0) {
                pending.delete(0, index + close.length)
                insideTag = false
                sawClose = true
            }
            return ""
        }
        val rest = pending.toString()
        pending.setLength(0)
        return rest
    }

    /** Any held-back text, for the end of a generation. */
    fun flush(): String {
        if (insideTag) {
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
}
