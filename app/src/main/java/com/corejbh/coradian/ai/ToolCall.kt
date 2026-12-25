package com.corejbh.coradian.ai

import org.json.JSONObject

/**
 * One call the model asked the app to make.
 *
 * [raw] is the JSON as the model wrote it, kept so a failure can be shown and
 * fed back without re-parsing. [id] is optional: models that emit several calls
 * in one turn tend to number them.
 */
data class ToolCall(
    val name: String,
    val arguments: Map<String, String>,
    val raw: String = ""
) {
    fun argument(key: String): String? = arguments[key]?.takeIf { it.isNotBlank() }
}

/**
 * Reads the calls a model writes.
 *
 * A model cannot call a function, so the app asks it to write the call in a tag, in one of
 * the two forms of [ToolFormat]. Both are read here, whichever was asked for. The app's own:
 *
 * ```
 * <tool>{"name":"search_notes","args":{"query":"meeting"}}</tool>
 * ```
 *
 * Everything here is pure string handling, which is why it is tested: a model
 * that wraps the object differently, forgets the closing tag, writes `args` as a
 * nested object, or adds prose around the tag still has to produce a call the
 * app can read, or be rejected without touching the vault.
 */
object ToolCallParser {

    const val OPEN = "<tool>"
    const val CLOSE = "</tool>"

    val TOOL_NAMES = listOf("search_notes", "read_note", "create_note", "append_note", "web_search")

    /** Everything the model said before its first tool tag. */
    fun textBeforeTool(text: String): String {
        val index = opening(text)
        return (if (index < 0) text else text.substring(0, index)).trim()
    }

    /** True once a complete call has arrived, so streaming can stop there. */
    fun hasCompleteCall(text: String): Boolean =
        text.contains(OPEN) && text.contains(CLOSE) && text.indexOf(CLOSE) > text.indexOf(OPEN)

    /** Where the first call starts, in either form, or -1. */
    fun opening(text: String): Int =
        ToolFormat.entries.map { text.indexOf(it.open) }.filter { it >= 0 }.minOrNull() ?: -1

    fun isAllowed(name: String): Boolean = name in TOOL_NAMES

    /**
     * Reads the first complete call out of [text].
     *
     * Returns null when there is no complete tag, when the JSON does not parse,
     * when the tool is not one of the five, or when the arguments are not
     * strings (a nested object is flattened one level, which is how several
     * models emit them).
     */
    fun parse(text: String): ToolCall? {
        parseQwen(text)?.let { return it }
        val open = text.indexOf(OPEN)
        if (open < 0) return null
        val close = text.indexOf(CLOSE, open)
        if (close < 0) return null
        val body = text.substring(open + OPEN.length, close).trim()
        if (body.isEmpty()) return null
        return parseBody(body)
    }

    /** `<tool_call><function=name><parameter=key>value</parameter></function></tool_call>`. */
    private fun parseQwen(text: String): ToolCall? {
        val body = QWEN_CALL.find(text)?.groupValues?.get(1) ?: return null
        val function = QWEN_FUNCTION.find(body)
            // The older Qwen3 form is JSON inside the same tag.
            ?: return parseBody(body.trim())
        val name = function.groupValues[1].trim()
        if (!isAllowed(name)) return null
        val arguments = QWEN_PARAMETER.findAll(function.groupValues[2]).associate { match ->
            match.groupValues[1].trim() to match.groupValues[2].removePrefix("\n").removeSuffix("\n")
        }
        return ToolCall(name, arguments, body.trim())
    }

    private val QWEN_CALL = Regex("<tool_call>([\\s\\S]*?)</tool_call>")
    private val QWEN_FUNCTION = Regex("<function=([^>\\n]+)>([\\s\\S]*)</function>")
    private val QWEN_PARAMETER = Regex("<parameter=([^>\\n]+)>([\\s\\S]*?)</parameter>")

    fun parseBody(body: String): ToolCall? {
        val json = try {
            JSONObject(body)
        } catch (_: Exception) {
            // A model may write a bare function-call style line; take the JSON
            // object out of it if there is one.
            val first = body.indexOf('{')
            val last = body.lastIndexOf('}')
            if (first < 0 || last <= first) return null
            try {
                JSONObject(body.substring(first, last + 1))
            } catch (_: Exception) {
                return null
            }
        }
        val name = json.optString("name", "").ifBlank { json.optString("tool", "") }.trim()
        if (!isAllowed(name)) return null
        val arguments = HashMap<String, String>()
        val args = json.opt("args") ?: json.opt("arguments") ?: json.opt("parameters")
        when (args) {
            is JSONObject -> {
                val keys = args.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val value = args.opt(key)
                    arguments[key] = when (value) {
                        null -> ""
                        is JSONObject, is org.json.JSONArray -> value.toString()
                        else -> value.toString()
                    }
                }
            }
            is String -> arguments["query"] = args
            null -> Unit
            else -> arguments["query"] = args.toString()
        }
        return ToolCall(name, arguments, body)
    }

    /** Removes every tool tag, for a transcript that should not show them. */
    fun stripCalls(text: String): String =
        text.replace(Regex("$OPEN[\\s\\S]*?$CLOSE"), "").replace(QWEN_CALL, "").trim()

    fun describe(call: ToolCall): String = buildString {
        append(call.name)
        append('(')
        append(call.arguments.entries.take(3).joinToString(", ") { "${it.key}=\"${it.value.take(60)}\"" })
        append(')')
    }
}
