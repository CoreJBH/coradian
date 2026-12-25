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

    /** The part of the instructions that says which tools there are and how to call one. */
    fun instructions(webEnabled: Boolean): String = when (this) {
        TAG -> buildString {
            appendLine("You can use these tools. To call one, write exactly one tag and nothing after it:")
            appendLine("<tool>{\"name\":\"TOOL\",\"args\":{...}}</tool>")
            appendLine()
            appendLine("search_notes {\"query\":\"words\"} — find notes by title or content.")
            appendLine("read_note {\"path\":\"folder/name.md\"} — read one note.")
            appendLine("create_note {\"title\":\"...\",\"content\":\"...\",\"folder\":\"optional\"} — write a new note.")
            appendLine("append_note {\"path\":\"...\",\"content\":\"...\"} — add to an existing note.")
            append(
                "web_search {\"query\":\"words\"} — search the web. " +
                    if (webEnabled) "Available now." else "Unavailable: web is off, so answer without it."
            )
        }
        QWEN -> buildString {
            appendLine("# Tools")
            appendLine()
            appendLine("You have access to the following functions:")
            appendLine()
            appendLine("<tools>")
            offered(webEnabled).forEach { appendLine(json(it)) }
            appendLine("</tools>")
            appendLine()
            appendLine("If you choose to call a function ONLY reply in the following format with NO suffix:")
            appendLine()
            appendLine("<tool_call>")
            appendLine("<function=example_function_name>")
            appendLine("<parameter=example_parameter_1>")
            appendLine("value_1")
            appendLine("</parameter>")
            appendLine("</function>")
            appendLine("</tool_call>")
            append(if (webEnabled) "" else "\nweb_search is unavailable: web is off, so answer without it.")
        }.trimEnd()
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

        private fun offered(webEnabled: Boolean) = TOOLS.filter { webEnabled || it.name != "web_search" }

        private fun rule(tool: String) = tool.replace('_', '-')

        private fun json(tool: Tool): String {
            val properties = tool.parameters.joinToString(", ") { (key, does) ->
                "\"$key\": {\"type\": \"string\", \"description\": \"$does\"}"
            }
            val required = tool.parameters.take(tool.required).joinToString(", ") { "\"${it.first}\"" }
            return "{\"type\": \"function\", \"function\": {\"name\": \"${tool.name}\", \"description\": \"${tool.does}\", " +
                "\"parameters\": {\"type\": \"object\", \"properties\": {$properties}, \"required\": [$required]}}}"
        }
    }
}
