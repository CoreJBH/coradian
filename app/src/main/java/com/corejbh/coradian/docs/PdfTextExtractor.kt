package com.corejbh.coradian.docs

import java.io.ByteArrayOutputStream
import java.util.zip.Inflater

/**
 * A small, dependency-free PDF text-layer extractor.
 *
 * It reads the file as bytes, inflates every `/FlateDecode` stream, and pulls
 * the text out of the content streams with the text operators (`Tj`, `TJ`, `'`,
 * `"`). A `ToUnicode` CMap found anywhere in the file is used as a global code
 * table, which is what makes a CID font — the usual way Korean and Japanese
 * text is embedded — come out as characters instead of bytes.
 *
 * What this deliberately does not do: render, decrypt, follow object
 * cross-references, or handle a font with no `ToUnicode` CMap and a non-Latin
 * encoding. In those cases the text is either missing or garbled, and the app
 * says the document had no readable text rather than inventing some. A scanned
 * PDF has no text layer at all and is refused the same way.
 */
object PdfTextExtractor {

    private const val MAX_STREAM_BYTES = 12 * 1024 * 1024

    fun extract(bytes: ByteArray): String {
        val cmap = CMap()
        val contentStreams = collectStreams(bytes, cmap)
        val out = StringBuilder()
        // Text is pulled out only after every stream has been read, because a
        // ToUnicode CMap usually sits after the content that needs it.
        contentStreams.forEach { stream ->
            if (looksLikeContent(stream)) {
                val text = contentToText(stream, cmap)
                if (text.isNotBlank()) out.append(text).append('\n')
            }
        }
        return out.toString().replace(Regex("[ \\t]+\\n"), "\n")
            .replace(Regex("\\n{3,}"), "\n\n")
            .trim()
    }

    // ------------------------------------------------------------------ streams

    class CMap {
        val single = HashMap<Int, String>()
        val ranges = ArrayList<Triple<Int, Int, Int>>()
        val wide = HashMap<Int, String>()

        val isEmpty: Boolean get() = single.isEmpty() && wide.isEmpty() && ranges.isEmpty()

        fun lookup(code: Int): String? {
            wide[code]?.let { return it }
            single[code]?.let { return it }
            ranges.forEach { (from, to, start) ->
                if (code in from..to) {
                    return String(Character.toChars(start + (code - from)))
                }
            }
            return null
        }
    }

    private fun collectStreams(bytes: ByteArray, cmap: CMap): List<String> {
        val out = ArrayList<String>()
        val text = String(bytes, Charsets.ISO_8859_1)
        var index = 0
        while (true) {
            val marker = text.indexOf("stream", index)
            if (marker < 0) break
            var dataStart = marker + "stream".length
            if (dataStart < text.length && text[dataStart] == '\r') dataStart++
            if (dataStart < text.length && text[dataStart] == '\n') dataStart++
            val end = text.indexOf("endstream", dataStart)
            if (end < 0) break
            val dictionary = text.substring(maxOf(0, marker - 900), marker)
            val raw = bytes.copyOfRange(dataStart, minOf(end, bytes.size))
            val decoded = if (dictionary.contains("/FlateDecode")) inflate(raw) else raw
            index = end + "endstream".length
            if (decoded == null || decoded.size > MAX_STREAM_BYTES) continue
            val body = String(decoded, Charsets.ISO_8859_1)
            if (dictionary.contains("/ToUnicode") || body.contains("beginbfchar") || body.contains("beginbfrange")) {
                parseCMap(body, cmap)
                continue
            }
            out += body
        }
        return out
    }

    private fun inflate(raw: ByteArray): ByteArray? = try {
        val inflater = Inflater()
        inflater.setInput(raw)
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(16384)
        while (!inflater.finished()) {
            val read = inflater.inflate(buffer)
            if (read == 0) {
                if (inflater.needsInput() || inflater.needsDictionary()) break
            } else {
                out.write(buffer, 0, read)
            }
            if (out.size() > MAX_STREAM_BYTES) break
        }
        inflater.end()
        out.toByteArray()
    } catch (_: Exception) {
        null
    }

    // ------------------------------------------------------------------ cmap

    fun parseCMap(body: String, cmap: CMap) {
        Regex("beginbfchar(.*?)endbfchar", RegexOption.DOT_MATCHES_ALL).findAll(body).forEach { block ->
            Regex("<([0-9A-Fa-f]+)>\\s*<([0-9A-Fa-f]+)>").findAll(block.groupValues[1]).forEach { pair ->
                val code = pair.groupValues[1].toIntOrNull(16) ?: return@forEach
                val target = hexToText(pair.groupValues[2])
                if (target.isNotEmpty()) {
                    if (pair.groupValues[1].length <= 2) cmap.single[code] = target else cmap.wide[code] = target
                }
            }
        }
        Regex("beginbfrange(.*?)endbfrange", RegexOption.DOT_MATCHES_ALL).findAll(body).forEach { block ->
            Regex("<([0-9A-Fa-f]+)>\\s*<([0-9A-Fa-f]+)>\\s*<([0-9A-Fa-f]+)>")
                .findAll(block.groupValues[1]).forEach { triple ->
                    val from = triple.groupValues[1].toIntOrNull(16) ?: return@forEach
                    val to = triple.groupValues[2].toIntOrNull(16) ?: return@forEach
                    val start = triple.groupValues[3].toIntOrNull(16) ?: return@forEach
                    if (to >= from && to - from <= 4096) cmap.ranges += Triple(from, to, start)
                }
        }
    }

    private fun hexToText(hex: String): String {
        val clean = hex.filter { it.isLetterOrDigit() }
        if (clean.length % 4 != 0 && clean.length % 2 != 0) return ""
        val bytes = ByteArray(clean.length / 2) { i ->
            clean.substring(i * 2, i * 2 + 2).toIntOrNull(16)?.toByte() ?: 0
        }
        if (clean.length % 4 == 0) {
            return try {
                String(bytes, Charsets.UTF_16BE)
            } catch (_: Exception) {
                String(bytes, Charsets.ISO_8859_1)
            }
        }
        return String(bytes, Charsets.ISO_8859_1)
    }

    // ------------------------------------------------------------------ content

    private fun looksLikeContent(stream: String): Boolean =
        stream.contains(" BT") || stream.startsWith("BT") ||
            stream.contains("Tj") || stream.contains("TJ")

    /**
     * Walks one content stream and returns its text.
     *
     * The tokenizer is intentionally small: parentheses strings with escapes,
     * hex strings, operators, and arrays inside `TJ`. Positioning operators only
     * contribute a line break, because the order of the text, not its layout, is
     * what a reader needs.
     */
    fun contentToText(stream: String, cmap: CMap): String {
        val out = StringBuilder()
        var index = 0
        val length = stream.length
        var inText = false
        var pendingString = StringBuilder()

        fun flushString(bytes: ByteArray) {
            val decoded = decodePdfString(bytes, cmap)
            if (decoded.isEmpty()) return
            if (pendingString.isEmpty() && out.isNotEmpty() && !out.endsWith('\n') && !out.endsWith(' ')) {
                pendingString.append(' ')
            }
            pendingString.append(decoded)
        }

        while (index < length) {
            val char = stream[index]
            when {
                char == '(' -> {
                    val (raw, next) = readLiteralString(stream, index)
                    flushString(raw)
                    index = next
                }
                char == '<' && index + 1 < length && stream[index + 1] != '<' -> {
                    val close = stream.indexOf('>', index)
                    if (close < 0) break
                    flushString(hexString(stream.substring(index + 1, close)))
                    index = close + 1
                }
                char == '[' -> {
                    // TJ array: strings separated by kerning numbers. Large
                    // negative kerning is a word gap in the original layout.
                    index++
                    while (index < length && stream[index] != ']') {
                        val c = stream[index]
                        if (c == '(') {
                            val (raw, next) = readLiteralString(stream, index)
                            flushString(raw)
                            index = next
                        } else if (c == '<' && index + 1 < length && stream[index + 1] != '<') {
                            val close = stream.indexOf('>', index)
                            if (close < 0) { index = length; break }
                            flushString(hexString(stream.substring(index + 1, close)))
                            index = close + 1
                        } else if (c == '-' || c.isDigit()) {
                            val start = index
                            index++
                            while (index < length && (stream[index].isDigit() || stream[index] == '.')) index++
                            val kern = stream.substring(start, index).toDoubleOrNull() ?: 0.0
                            if (kern < -220 && pendingString.isNotEmpty() && !pendingString.endsWith(' ')) {
                                pendingString.append(' ')
                            }
                        } else {
                            index++
                        }
                    }
                }
                char.isLetter() -> {
                    val start = index
                    while (index < length && (stream[index].isLetter() || stream[index] == '*')) index++
                    val operator = stream.substring(start, index)
                    when (operator) {
                        "BT" -> {
                            inText = true
                            if (pendingString.isNotEmpty()) {
                                out.append(pendingString); pendingString = StringBuilder()
                            }
                        }
                        "ET" -> {
                            inText = false
                            out.append(pendingString).append('\n')
                            pendingString = StringBuilder()
                        }
                        "Td", "TD", "T*", "TL", "Tm" -> {
                            out.append(pendingString)
                            pendingString = StringBuilder()
                            if (out.isNotEmpty() && !out.endsWith('\n')) out.append('\n')
                        }
                        "Tj", "'", "\"" -> {
                            out.append(pendingString).append('\n')
                            pendingString = StringBuilder()
                        }
                        "TJ" -> {
                            out.append(pendingString)
                            pendingString = StringBuilder()
                        }
                        else -> Unit
                    }
                }
                char == '\'' || char == '"' -> {
                    out.append(pendingString).append('\n')
                    pendingString = StringBuilder()
                    index++
                }
                else -> index++
            }
            if (!inText && pendingString.length > 256) {
                out.append(pendingString)
                pendingString = StringBuilder()
            }
        }
        if (pendingString.isNotEmpty()) out.append(pendingString)
        return out.toString()
    }

    private fun readLiteralString(stream: String, start: Int): Pair<ByteArray, Int> {
        val out = ByteArrayOutputStream()
        var depth = 1
        var index = start + 1
        while (index < stream.length && depth > 0) {
            val char = stream[index]
            when (char) {
                '\\' -> {
                    if (index + 1 >= stream.length) break
                    val next = stream[index + 1]
                    when (next) {
                        'n' -> out.write('\n'.code)
                        'r' -> out.write('\r'.code)
                        't' -> out.write('\t'.code)
                        'b' -> out.write('\b'.code)
                        'f' -> out.write(12)
                        '(', ')', '\\' -> out.write(next.code)
                        '\r' -> {
                            if (index + 2 < stream.length && stream[index + 2] == '\n') {
                                index += 3
                                continue
                            }
                        }
                        '\n' -> Unit
                        in '0'..'7' -> {
                            var value = 0
                            var consumed = 0
                            while (consumed < 3 && index + 1 + consumed < stream.length) {
                                val digit = stream[index + 1 + consumed]
                                if (digit !in '0'..'7') break
                                value = value * 8 + (digit - '0')
                                consumed++
                            }
                            out.write(value and 0xFF)
                            index += consumed
                        }
                        else -> out.write(next.code)
                    }
                    index += 2
                }
                '(' -> {
                    depth++
                    out.write('('.code)
                    index++
                }
                ')' -> {
                    depth--
                    if (depth > 0) out.write(')'.code)
                    index++
                }
                else -> {
                    out.write(char.code)
                    index++
                }
            }
        }
        return out.toByteArray() to index
    }

    private fun hexString(hex: String): ByteArray {
        val clean = hex.filter { !it.isWhitespace() }
        val bytes = ByteArray(clean.length / 2)
        for (i in bytes.indices) {
            bytes[i] = clean.substring(i * 2, i * 2 + 2).toIntOrNull(16)?.toByte() ?: 0
        }
        return bytes
    }

    private fun decodePdfString(bytes: ByteArray, cmap: CMap): String {
        if (bytes.isEmpty()) return ""
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
        }
        if (!cmap.isEmpty && bytes.size % 2 == 0) {
            val out = StringBuilder()
            var matched = 0
            var i = 0
            while (i < bytes.size) {
                val code = ((bytes[i].toInt() and 0xFF) shl 8) or (bytes[i + 1].toInt() and 0xFF)
                val mapped = cmap.lookup(code)
                if (mapped != null) {
                    out.append(mapped)
                    matched++
                } else {
                    out.append(' ')
                }
                i += 2
            }
            if (matched > 0) return out.toString()
        }
        return String(bytes, Charsets.ISO_8859_1)
    }
}
