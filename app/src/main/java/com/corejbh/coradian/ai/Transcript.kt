package com.corejbh.coradian.ai

/**
 * The chat the way the model has it, next to the chat the way the screen has it.
 *
 * The screen keeps a question and an answer. The model was given more: the notes that were
 * looked up, a tool's result, the empty reasoning block. As long as the next prompt repeats
 * all of that to the letter, the engine goes on from where it stands and reads the new
 * question alone. So what was sent is kept here, and put back in place of what is shown.
 *
 * That would grow until the window is full, and starting over then costs a minute. So past
 * [LIMIT] tokens the chat is cut to its last exchanges as shown, without their notes. That
 * happens after an answer, while nobody waits.
 */
class Transcript {

    /** One question and its answer: [shown] on the screen, [sent] to the model. */
    private data class Exchange(val shown: List<AiMessage>, val sent: List<AiMessage>)

    /** By the place of the question in the chat as shown. */
    private val exchanges = HashMap<Int, Exchange>()

    /** What comes before this place in the chat is no longer told to the model. */
    private var start = 0

    /**
     * [history], a chat as shown up to but without the newest question, as the model has it.
     * [written] says how an answer stands in the context when what was sent is not known.
     */
    fun messages(history: List<AiMessage>, written: (String) -> String = { it }): List<AiMessage> {
        if (history.size < start || history.isEmpty()) clear()
        val out = ArrayList<AiMessage>()
        var at = start
        while (at < history.size) {
            val exchange = exchanges[at]
            if (exchange != null && history.size >= at + exchange.shown.size &&
                history.subList(at, at + exchange.shown.size) == exchange.shown
            ) {
                out += exchange.sent
                at += exchange.shown.size
            } else {
                val message = history[at++]
                out += if (message.role == "assistant") message.copy(content = written(message.content)) else message
            }
        }
        return out
    }

    /** Remembers what was [sent] for the question that came after [history]. */
    fun add(history: List<AiMessage>, question: String, answer: String, sent: List<AiMessage>) {
        // An answer that is not shown, or not finished, does not come back in the chat.
        if (answer.isBlank() || sent.lastOrNull()?.role != "assistant") return
        exchanges[history.size] = Exchange(listOf(AiMessage("user", question), AiMessage("assistant", answer)), sent)
    }

    /** Forgets what was sent, and all of [history] but its last [KEPT] messages. */
    fun cut(history: List<AiMessage>) {
        exchanges.clear()
        start = (history.size - KEPT).coerceAtLeast(0)
        // The chat goes on from a question, not from the answer to a lost one.
        while (start < history.size && history[start].role != "user") start++
    }

    fun clear() {
        exchanges.clear()
        start = 0
    }

    companion object {
        /** Tokens of chat above which it is cut. */
        const val LIMIT = 4000

        /** Messages that stay: three questions with their answers. */
        const val KEPT = 6
    }
}
