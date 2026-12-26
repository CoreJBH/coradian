package com.corejbh.coradian.ai

/**
 * The words in which a model asks for a tool.
 *
 * A model learns one way of writing a call while it is trained. Until v1.1.13 every model
 * was asked for the app's own `<tool>{json}</tool>`, which Qwen3.5 has never seen, and
 * writing correct JSON around a Korean text full of quotes is hard for a 2B model. [QWEN]
 * is the form that model was trained on: no JSON, each value on lines of its own.
 *
 * With [grammar] the engine also makes a wrong call impossible: from the opening tag on,
 * only a call to one of the tools, with its own parameters, can be written.
 */
enum class ToolFormat(val open: String, val close: String) {

    /** The app's own form, for every model that has no better one here. */
    TAG("<tool>", "</tool>"),

    /** Qwen3.5 and Qwen3-Coder: `<tool_call><function=name><parameter=key>value`. */
    QWEN("<tool_call>", "</tool_call>");

    /** One tool: what it does, and its parameters; the ones after [required] may be left out. */
    data class Tool(val name: String, val does: String, val parameters: List<Pair<String, String>>, val required: Int)

    /**
     * The part of the rules that says which tools there are and how to call one. The web is
     * not in it, because it comes and goes with a switch; see [web].
     */
    fun instructions(): String = when (this) {
        TAG -> buildString {
            appendLine("You can use these tools. To call one, write exactly one tag and nothing after it:")
            appendLine("<tool>{\"name\":\"TOOL\",\"args\":{...}}</tool>")
            LOCAL.forEach { appendLine(signature(it)) }
        }.trimEnd()
        QWEN -> buildString {
            appendLine("# Tools")
            appendLine()
            appendLine("<tools>")
            LOCAL.forEach { appendLine(json(it)) }
            appendLine("</tools>")
            appendLine()
            appendLine("To call a function, reply ONLY in this form, with nothing after it:")
            appendLine("<tool_call>")
            appendLine("<function=search_notes>")
            appendLine("<parameter=query>")
            appendLine("words")
            appendLine("</parameter>")
            appendLine("</function>")
            append("</tool_call>")
        }
    }

    /** One line on the web, under the rules. */
    fun web(enabled: Boolean): String = when {
        !enabled -> "The web is off: there is no web_search, so answer without it."
        this == TAG -> "One more tool: " + signature(WEB)
        else -> "One more function: " + json(WEB)
    }

    /** What a tool gave back, as the model expects to read it: the role, and the text. */
    fun result(text: String): AiMessage = when (this) {
        TAG -> AiMessage("tool", text)
        QWEN -> AiMessage("user", "<tool_response>\n$text\n</tool_response>")
    }

    /** Said when a call could not be read. */
    val correction: String
        get() = when (this) {
            TAG -> "That tool call was not valid. Use exactly <tool>{\"name\":\"...\",\"args\":{...}}</tool>, or answer directly."
            QWEN -> "That tool call was not valid. Use one of the functions in the format given, or answer directly."
        }

    /** The only calls that can be written, in llama.cpp's GBNF; "" leaves the model free. */
    fun grammar(webEnabled: Boolean): String = when (this) {
        TAG -> ""
        QWEN -> buildString {
            val tools = offered(webEnabled)
            appendLine("root ::= \"<tool_call>\\n<function=\" (${tools.joinToString(" | ") { rule(it.name) }}) \"</function>\\n</tool_call>\"")
            tools.forEach { tool ->
                val parameters = tool.parameters.mapIndexed { index, (key, _) ->
                    val one = "\"<parameter=$key>\\n\" value \"\\n</parameter>\\n\""
                    if (index < tool.required) one else "($one)?"
                }
                appendLine("${rule(tool.name)} ::= \"${tool.name}>\\n\" ${parameters.joinToString(" ")}")
            }
            // Lines of anything, as long as none of them begins like the end of the value.
            appendLine("value ::= line (\"\\n\" line)*")
            append("line ::= ([^<\\n] [^\\n]* | \"<\" ([^/\\n] [^\\n]*)?)?")
        }
    }

    companion object {

        fun forModel(architecture: String?): ToolFormat =
            if (architecture?.trim()?.lowercase()?.startsWith("qwen35") == true) QWEN else TAG

        val TOOLS = listOf(
            Tool("search_notes", "Find notes by title or content.", listOf("query" to "a few words to look for"), 1),
            Tool("read_note", "Read one note.", listOf("path" to "path of the note, like folder/name.md"), 1),
            Tool(
                "create_note", "Write a new note.",
                listOf("title" to "title of the note", "content" to "its text in Markdown", "folder" to "folder to put it in"), 2
            ),
            Tool(
                "append_note", "Add text to the end of an existing note.",
                listOf("path" to "path of the note", "content" to "the text to add"), 2
            ),
            Tool("web_search", "Search the web.", listOf("query" to "a few words to look for"), 1)
        )

        private val WEB = TOOLS.first { it.name == "web_search" }
        private val LOCAL = TOOLS - WEB

        private fun offered(webEnabled: Boolean) = if (webEnabled) TOOLS else LOCAL

        private fun signature(tool: Tool): String = tool.name +
            tool.parameters.joinToString(",", " {", "}") { (key, does) -> "\"$key\":\"$does\"" } + " - ${tool.does}"

        private fun rule(tool: String) = tool.replace('_', '-')

        /** Short on purpose: the kinds are all text, and the grammar knows what is required. */
        private fun json(tool: Tool): String {
            val parameters = tool.parameters.withIndex().joinToString(", ") { (index, parameter) ->
                "\"${parameter.first}\": \"${parameter.second}${if (index < tool.required) "" else ", optional"}\""
            }
            return "{\"name\": \"${tool.name}\", \"description\": \"${tool.does}\", \"parameters\": {$parameters}}"
        }
    }
}
