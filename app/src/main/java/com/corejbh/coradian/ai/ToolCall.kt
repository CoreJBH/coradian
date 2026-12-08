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
 * The one protocol the agent speaks.
 *
 * A model cannot call a function, so the app asks it to write the call in a tag:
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
        val index = text.indexOf(OPEN)
        return (if (index < 0) text else text.substring(0, index)).trim()
    }

    /** True once a complete call has arrived, so streaming can stop there. */
    fun hasCompleteCall(text: String): Boolean =
        text.contains(OPEN) && text.contains(CLOSE) && text.indexOf(CLOSE) > text.indexOf(OPEN)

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
        val open = text.indexOf(OPEN)
        if (open < 0) return null
        val close = text.indexOf(CLOSE, open)
        if (close < 0) return null
        val body = text.substring(open + OPEN.length, close).trim()
        if (body.isEmpty()) return null
        return parseBody(body)
    }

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
        text.replace(Regex("$OPEN[\\s\\S]*?$CLOSE"), "").trim()

    fun describe(call: ToolCall): String = buildString {
        append(call.name)
        append('(')
        append(call.arguments.entries.take(3).joinToString(", ") { "${it.key}=\"${it.value.take(60)}\"" })
        append(')')
    }
}
