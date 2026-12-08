package com.corejbh.coradian.markdown

/**
 * The Markdown Coradian renders.
 *
 * A deliberately small subset, parsed into blocks and styled runs instead of
 * HTML: headings, paragraphs, quotes, bulleted/numbered/task lists, fenced code,
 * horizontal rules, and inline bold, italic, strikethrough, code, links,
 * `[[WikiLinks]]` and `#tags`. Nothing is fetched to render a note, and no
 * renderer library is involved, so the preview is deterministic and offline.
 */
sealed interface MdBlock {
    data class Heading(val level: Int, val runs: List<MdRun>) : MdBlock
    data class Paragraph(val runs: List<MdRun>) : MdBlock
    data class Quote(val runs: List<MdRun>) : MdBlock
    data class ListItem(
        val depth: Int,
        val ordered: Boolean,
        val number: Int,
        val checked: Boolean?,
        val runs: List<MdRun>
    ) : MdBlock

    data class Code(val language: String?, val text: String) : MdBlock
    data object Rule : MdBlock
}

/**
 * A styled piece of one line of text.
 *
 * [wiki] holds the link target, while [text] holds what is displayed; if the
 * target note does not exist the renderer offers to create it. [tag] holds the
 * lowercase tag without `#`.
 */
data class MdRun(
    val text: String,
    val bold: Boolean = false,
    val italic: Boolean = false,
    val code: Boolean = false,
    val strike: Boolean = false,
    val link: String? = null,
    val wiki: String? = null,
    val tag: String? = null
)

object Markdown {

    private val HEADING = Regex("""^(#{1,6})\s+(.*?)\s*#*\s*$""")
    private val RULE = Regex("""^\s*([-*_])(?:\s*\1){2,}\s*$""")
    private val LIST = Regex("""^(\s*)([-*+]|\d{1,3}[.)])\s+(.*)$""")
    private val QUOTE = Regex("""^\s*>\s?(.*)$""")
    private val FENCE = Regex("""^\s*(```|~~~)\s*([\p{L}\p{N}_+#.\-]{0,24})\s*$""")
    private val TASK = Regex("""^\[([ xX])]\s+(.*)$""")

    fun parse(source: String): List<MdBlock> {
        val lines = source.replace("\r\n", "\n").replace('\r', '\n').split('\n')
        val blocks = ArrayList<MdBlock>(lines.size / 3 + 2)
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            if (line.isBlank()) {
                i++
                continue
            }

            val fence = FENCE.find(line)
            if (fence != null) {
                val marker = fence.groupValues[1]
                val language = fence.groupValues[2].ifBlank { null }
                val body = StringBuilder()
                i++
                while (i < lines.size) {
                    val inner = lines[i]
                    if (inner.trimStart().startsWith(marker)) {
                        i++
                        break
                    }
                    if (body.isNotEmpty()) body.append('\n')
                    body.append(inner)
                    i++
                }
                blocks += MdBlock.Code(language, body.toString())
                continue
            }

            val heading = HEADING.find(line)
            if (heading != null) {
                blocks += MdBlock.Heading(heading.groupValues[1].length, parseInline(heading.groupValues[2]))
                i++
                continue
            }

            if (RULE.matches(line)) {
                blocks += MdBlock.Rule
                i++
                continue
            }

            if (QUOTE.find(line) != null) {
                val quoted = StringBuilder()
                while (i < lines.size) {
                    val match = QUOTE.find(lines[i]) ?: break
                    if (quoted.isNotEmpty()) quoted.append('\n')
                    quoted.append(match.groupValues[1].trim())
                    i++
                }
                blocks += MdBlock.Quote(parseInline(quoted.toString()))
                continue
            }

            val list = LIST.find(line)
            if (list != null) {
                blocks += listItem(list)
                i++
                continue
            }

            // A paragraph runs until a blank line or the start of another
            // block. Inside it, a single newline is a line break, the way
            // Obsidian's mobile editor shows a note: what the user typed in the
            // editor is what the preview shows, line for line. A blank line is
            // what separates two paragraphs.
            val paragraph = StringBuilder()
            while (i < lines.size) {
                val current = lines[i]
                if (current.isBlank() || isBlockStart(current)) break
                if (paragraph.isNotEmpty()) paragraph.append('\n')
                paragraph.append(current.trim())
                i++
            }
            if (paragraph.isEmpty()) {
                // Defensive: never leave a line unconsumed, which would loop.
                blocks += MdBlock.Paragraph(parseInline(line.trim()))
                i++
            } else {
                blocks += MdBlock.Paragraph(parseInline(paragraph.toString()))
            }
        }
        return blocks
    }

    private fun isBlockStart(line: String): Boolean =
        FENCE.find(line) != null || HEADING.find(line) != null || RULE.matches(line) ||
            QUOTE.find(line) != null || LIST.find(line) != null

    private fun listItem(match: MatchResult): MdBlock.ListItem {
        val indent = match.groupValues[1].replace("\t", "  ").length
        val marker = match.groupValues[2]
        val ordered = marker.first().isDigit()
        val number = if (ordered) marker.dropLast(1).toIntOrNull() ?: 1 else 0
        var body = match.groupValues[3]
        var checked: Boolean? = null
        TASK.find(body)?.let { task ->
            checked = task.groupValues[1] != " "
            body = task.groupValues[2]
        }
        return MdBlock.ListItem(
            depth = (indent / 2).coerceIn(0, 4),
            ordered = ordered,
            number = number,
            checked = checked,
            runs = parseInline(body)
        )
    }

    // ------------------------------------------------------------------ inline

    fun parseInline(text: String): List<MdRun> = inline(text, Style(), 0)

    private data class Style(
        val bold: Boolean = false,
        val italic: Boolean = false,
        val strike: Boolean = false
    ) {
        fun run(
            text: String,
            code: Boolean = false,
            link: String? = null,
            wiki: String? = null,
            tag: String? = null
        ) = MdRun(text, bold = bold, italic = italic, strike = strike, code = code, link = link, wiki = wiki, tag = tag)
    }

    private fun inline(text: String, style: Style, depth: Int): List<MdRun> {
        if (text.isEmpty()) return emptyList()
        if (depth > 3) return listOf(style.run(text))

        val out = ArrayList<MdRun>()
        val plain = StringBuilder()
        fun flush() {
            if (plain.isNotEmpty()) {
                out += style.run(plain.toString())
                plain.clear()
            }
        }

        var i = 0
        val n = text.length
        while (i < n) {
            val c = text[i]

            if (c == '\\' && i + 1 < n) {
                plain.append(text[i + 1])
                i += 2
                continue
            }

            if (c == '`') {
                val end = text.indexOf('`', i + 1)
                if (end > i + 1) {
                    flush()
                    out += MdRun(text.substring(i + 1, end), code = true)
                    i = end + 1
                    continue
                }
            }

            if (c == '[' && i + 1 < n && text[i + 1] == '[') {
                val end = text.indexOf("]]", i + 2)
                if (end > i + 2) {
                    val inner = text.substring(i + 2, end)
                    val bar = inner.indexOf('|')
                    val target = (if (bar >= 0) inner.substring(0, bar) else inner).trim()
                    val display = (if (bar >= 0) inner.substring(bar + 1) else inner).trim().ifBlank { target }
                    if (target.isNotEmpty() && !inner.contains('[') && !inner.contains('\n')) {
                        flush()
                        out += style.run(display, wiki = target)
                        i = end + 2
                        continue
                    }
                }
            }

            if (c == '[') {
                val close = text.indexOf(']', i + 1)
                if (close > i + 1 && close + 1 < n && text[close + 1] == '(') {
                    val urlEnd = text.indexOf(')', close + 2)
                    if (urlEnd > close + 2) {
                        val label = text.substring(i + 1, close)
                        val url = text.substring(close + 2, urlEnd).trim()
                        if (url.isNotEmpty() && !label.contains('\n')) {
                            flush()
                            out += style.run(label.ifBlank { url }, link = url)
                            i = urlEnd + 1
                            continue
                        }
                    }
                }
            }

            if ((c == '*' || c == '_') && i + 1 < n && text[i + 1] == c) {
                val marker = if (c == '*') "**" else "__"
                val end = text.indexOf(marker, i + 2)
                if (end > i + 2) {
                    val inner = text.substring(i + 2, end)
                    if (inner.isNotBlank()) {
                        flush()
                        out += inline(inner, style.copy(bold = true), depth + 1)
                        i = end + 2
                        continue
                    }
                }
            }

            if (c == '~' && i + 1 < n && text[i + 1] == '~') {
                val end = text.indexOf("~~", i + 2)
                if (end > i + 2) {
                    flush()
                    out += inline(text.substring(i + 2, end), style.copy(strike = true), depth + 1)
                    i = end + 2
                    continue
                }
            }

            if (c == '*' || c == '_') {
                val prev = if (i == 0) ' ' else text[i - 1]
                val next = if (i + 1 < n) text[i + 1] else ' '
                if (!prev.isLetterOrDigit() && !next.isWhitespace() && !next.isDigit()) {
                    val end = text.indexOf(c, i + 1)
                    if (end > i + 1) {
                        val inner = text.substring(i + 1, end)
                        val after = if (end + 1 < n) text[end + 1] else ' '
                        if (inner.isNotBlank() && !after.isLetterOrDigit()) {
                            flush()
                            out += inline(inner, style.copy(italic = true), depth + 1)
                            i = end + 1
                            continue
                        }
                    }
                }
            }

            if (c == 'h' && (i == 0 || !text[i - 1].isLetterOrDigit()) &&
                (text.startsWith("https://", i, ignoreCase = true) || text.startsWith("http://", i, ignoreCase = true))
            ) {
                var end = i
                while (end < n && !text[end].isWhitespace() && text[end] != ')' && text[end] != ']') end++
                var stop = end
                while (stop > i && (text[stop - 1] == '.' || text[stop - 1] == ',' || text[stop - 1] == ';')) stop--
                if (stop > i + 8) {
                    flush()
                    val url = text.substring(i, stop)
                    out += style.run(url, link = url)
                    i = stop
                    continue
                }
            }

            if (c == '#' && (i == 0 || (!text[i - 1].isLetterOrDigit() && text[i - 1] != '#' && text[i - 1] != '/'))) {
                var j = i + 1
                if (j < n && text[j].isLetter()) {
                    while (j < n && (text[j].isLetterOrDigit() || text[j] == '_' || text[j] == '-' || text[j] == '/')) j++
                    flush()
                    out += style.run(text.substring(i, j), tag = text.substring(i + 1, j).lowercase())
                    i = j
                    continue
                }
            }

            plain.append(c)
            i++
        }
        flush()
        return out
    }
}
