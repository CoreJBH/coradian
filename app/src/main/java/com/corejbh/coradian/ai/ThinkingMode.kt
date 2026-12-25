package com.corejbh.coradian.ai

/**
 * Turns a thinking model into a model that answers.
 *
 * Qwen3-family GGUFs (`qwen3`, `qwen35`, `qwen3next`, ...) open every turn with
 * a reasoning block and only write the answer after it. On a phone that is a
 * bad trade: a 2B model spent 42 s and all 512 tokens inside
 * `Thinking Process: ...` on the question "회사 비밀번호좀" and never reached the
 * tool call or the Korean answer. The block is also not for the user to read.
 *
 * The fix is the one Qwen's own chat template uses when thinking is off: the
 * generation prompt closes the block before the first generated token, so the
 * model starts its answer immediately. llama.cpp applies GGUF templates through
 * `llama_chat_apply_template`, which reads a Qwen3 template as plain ChatML -
 * `<|im_start|>assistant\n` and nothing else - so the closing block has to be
 * added here rather than by asking the template for `enable_thinking=false`.
 *
 * The block is written closed and empty (`think` open, blank line, `think`
 * closed): a model that thinks about empty thinking still sees a finished one,
 * and if it echoes the tags the stream filter drops them instead of printing a
 * stray closing tag. [ThinkFilter] then runs over whatever the model writes
 * anyway, as the second line of defence.
 */
object ThinkingMode {

    /** The closed, empty reasoning block appended to the assistant header. */
    const val CLOSED_BLOCK = "<think>\n\n</think>\n\n"

    /**
     * Architectures whose GGUF reasons before answering. Read from the model
     * file's header, so it is the model itself that decides, not a list of
     * downloadable names that could drift.
     */
    private val REASONING_ARCHES = listOf("qwen3", "qwen35", "qwen3moe", "qwen3next", "qwen3vl")

    /** True when [architecture] (or, failing that, [modelName]) reasons out loud. */
    fun reasons(architecture: String?, modelName: String?): Boolean {
        val arch = architecture?.trim()?.lowercase().orEmpty()
        if (arch.isNotEmpty()) {
            return REASONING_ARCHES.any { arch.startsWith(it) }
        }
        val name = modelName?.lowercase().orEmpty()
        return name.contains("qwen3")
    }

    /**
     * What the model wrote in this turn, the way it stands in the context: after the
     * closed block that [prepare] put in front of it. Qwen's own template keeps the block
     * for the turn that is still going on, and with it the next round continues the text
     * the engine already holds instead of reading the whole prompt again.
     */
    fun asWritten(text: String, reasoningModel: Boolean): String =
        if (reasoningModel) CLOSED_BLOCK + text else text

    /**
     * [prompt] with the reasoning block already closed when [reasoningModel] is
     * true. A prompt that already closes its block, or that does not end on an
     * assistant header, is returned untouched.
     */
    fun prepare(prompt: String, reasoningModel: Boolean): String {
        if (!reasoningModel || prompt.isBlank()) return prompt
        val trimmed = prompt.trimEnd()
        val block = CLOSED_BLOCK
        return when {
            // Already closed: the template did this itself.
            trimmed.endsWith(ThinkFilter.CLOSE) -> prompt
            // A thinking template left the block open; close it.
            trimmed.endsWith(ThinkFilter.OPEN) -> prompt + "\n" + ThinkFilter.CLOSE + "\n\n"
            // ChatML's assistant header: open and close the block before the
            // model writes a single token.
            trimmed.endsWith("<|im_start|>assistant") -> trimmed + "\n" + block
            else -> prompt
        }
    }
}
