package com.corejbh.coradian.ai

/**
 * Makes a conversation fit the model's window, and says what may go.
 *
 * Two things must not go: the rules at the front, and the question being answered. Until
 * v1.1.13 the oldest message was dropped whatever it was, and after a tool call the oldest
 * message is the question: the model then read a note and no longer knew what it was asked.
 *
 * [count] is the model's own tokenizer, passed in so this can be tested without a model.
 */
object PromptFit {

    /**
     * Messages dropped at a time: two exchanges. Dropping just enough would move the start
     * of the chat with every question, and a moved start has to be read again.
     */
    const val DROP_STEP = 4

    const val CUT_MARK = "\n… (truncated)"

    /** The text the tokens are counted on. */
    fun render(messages: List<AiMessage>): String =
        messages.joinToString("\n") { "${it.role}: ${it.content}" }

    /**
     * [messages] without its oldest turns, so that it fits [limit] tokens.
     *
     * The first message and everything from [question] on stay, so the result can still be
     * too long; what comes after the question is shortened with [shorten] instead.
     */
    fun dropOldest(
        messages: List<AiMessage>,
        question: AiMessage?,
        limit: Int,
        count: (String) -> Int
    ): List<AiMessage> {
        var working = messages
        while (count(render(working)) > limit) {
            val older = working.indexOf(question) - 1
            if (older <= 0) break
            working = listOf(working.first()) + working.drop(1 + minOf(DROP_STEP, older))
        }
        return working
    }

    /** [text] cut to at most [limit] tokens, on a line's end where there is one nearby. */
    fun shorten(text: String, limit: Int, count: (String) -> Int): String {
        if (count(text) <= limit) return text
        var kept = text
        repeat(MAX_CUTS) {
            val tokens = count(kept + CUT_MARK)
            if (tokens <= limit) return kept + CUT_MARK
            val target = (kept.length.toLong() * limit / tokens * 9 / 10).toInt()
            if (target <= 0) return CUT_MARK.trim()
            val cut = kept.take(target)
            val line = cut.lastIndexOf('\n')
            kept = (if (line >= target / 2) cut.substring(0, line) else cut).trimEnd()
        }
        return CUT_MARK.trim()
    }

    private const val MAX_CUTS = 12
}
