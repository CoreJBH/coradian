package com.corejbh.coradian.docs

import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.File
import java.io.InputStream
import java.util.zip.ZipInputStream

/**
 * Text out of ZIP + XML office and Hangul documents.
 *
 * `.docx`, `.xlsx`, `.pptx` and `.hwpx` are all ZIP archives of XML parts, so
 * one reader covers them: open the archive with `ZipInputStream`, pick the part
 * that holds the content, and walk it with `XmlPullParser`, collecting text
 * runs. Formatting, images, comments and revisions are dropped — the goal is
 * the words, in reading order.
 *
 * The parser is namespace-agnostic and compares element names by their local
 * part, so `w:t`, `a:t` and `hp:t` all match without a namespace table.
 */
object OfficeXml {

    enum class Kind { DOCX, XLSX, PPTX, HWPX }

    private const val MAX_ENTRY_BYTES = 24 * 1024 * 1024

    fun extract(file: File, kind: Kind): String = when (kind) {
        Kind.DOCX -> extractDocx(file)
        Kind.PPTX -> extractPptx(file)
        Kind.XLSX -> extractXlsx(file)
        Kind.HWPX -> extractHwpx(file)
    }

    // ------------------------------------------------------------------ docx

    private fun extractDocx(file: File): String {
        val body = entryBytes(file, "word/document.xml") ?: return ""
        return parseLines(body) { local ->
            local == "p" || local == "br" || local == "tab"
        }
    }

    // ------------------------------------------------------------------ pptx

    private fun extractPptx(file: File): String {
        val slideNames = entryNames(file)
            .filter { it.startsWith("ppt/slides/slide") && it.endsWith(".xml") }
            .sortedBy { slideNumber(it) }
        val out = StringBuilder()
        slideNames.forEachIndexed { index, name ->
            val bytes = entryBytes(file, name) ?: return@forEachIndexed
            val text = parseLines(bytes) { local -> local == "p" || local == "br" }
            if (text.isBlank()) return@forEachIndexed
            out.append("## Slide ").append(index + 1).append('\n')
            out.append(text.trim()).append("\n\n")
        }
        return out.toString()
    }

    // ------------------------------------------------------------------ xlsx

    private fun extractXlsx(file: File): String {
        val shared = entryBytes(file, "xl/sharedStrings.xml")?.let { parseSharedStrings(it) }.orEmpty()
        val sheets = entryNames(file)
            .filter { it.startsWith("xl/worksheets/") && it.endsWith(".xml") }
            .sortedBy { slideNumber(it) }
        val out = StringBuilder()
        sheets.forEachIndexed { index, name ->
            val bytes = entryBytes(file, name) ?: return@forEachIndexed
            val text = parseSheet(bytes, shared)
            if (text.isBlank()) return@forEachIndexed
            out.append("## Sheet ").append(index + 1).append('\n')
            out.append(text.trim()).append("\n\n")
        }
        return out.toString()
    }

    fun parseSharedStrings(bytes: ByteArray): List<String> {
        val out = ArrayList<String>()
        val parser = newParser(bytes)
        var current: StringBuilder? = null
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> if (local(parser.name) == "si") current = StringBuilder()
                XmlPullParser.TEXT -> current?.append(parser.text ?: "")
                XmlPullParser.END_TAG -> if (local(parser.name) == "si") {
                    out += (current ?: StringBuilder()).toString().trim()
                    current = null
                }
            }
            event = parser.next()
        }
        return out
    }

    /**
     * One line per spreadsheet row, cells separated by a tab. A cell that points
     * into the shared string table (`t="s"`) is resolved through [shared].
     */
    fun parseSheet(bytes: ByteArray, shared: List<String>): String {
        val parser = newParser(bytes)
        val out = StringBuilder()
        val row = StringBuilder()
        var cellType: String? = null
        var inValue = false
        var cellIndex = 0
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> when (local(parser.name)) {
                    "c" -> {
                        cellType = parser.getAttributeValue(null, "t")
                        cellIndex = columnIndex(parser.getAttributeValue(null, "r"))
                        inValue = false
                    }
                    "v", "t" -> inValue = true
                }
                XmlPullParser.TEXT -> if (inValue) {
                    val raw = parser.text ?: ""
                    if (raw.isNotBlank()) {
                        while (row.isNotEmpty() && row.count { it == '\t' } < cellIndex) row.append('\t')
                        val value = if (cellType == "s") {
                            raw.trim().toIntOrNull()?.let { shared.getOrNull(it) } ?: raw
                        } else {
                            raw
                        }
                        if (row.isNotEmpty() && !row.endsWith('\t')) row.append('\t')
                        row.append(value.trim().replace('\n', ' '))
                    }
                }
                XmlPullParser.END_TAG -> when (local(parser.name)) {
                    "v", "t" -> inValue = false
                    "row" -> {
                        val line = row.toString().trimEnd('\t')
                        if (line.isNotBlank()) out.append(line).append('\n')
                        row.setLength(0)
                        cellIndex = 0
                    }
                }
            }
            event = parser.next()
        }
        return out.toString()
    }

    // ------------------------------------------------------------------ hwpx

    private fun extractHwpx(file: File): String {
        val sections = entryNames(file)
            .filter { it.startsWith("Contents/section") && it.endsWith(".xml") }
            .sortedBy { slideNumber(it) }
        val out = StringBuilder()
        sections.forEach { name ->
            val bytes = entryBytes(file, name) ?: return@forEach
            out.append(parseLines(bytes) { local -> local == "p" || local == "br" || local == "lineBreak" })
            out.append('\n')
        }
        return out.toString()
    }

    // ------------------------------------------------------------------ shared

    /** Every text run in a part, one line per paragraph-level element. */
    fun parseLines(bytes: ByteArray, isLineBreak: (String) -> Boolean): String {
        val parser = newParser(bytes)
        val out = StringBuilder()
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.TEXT -> out.append(parser.text ?: "")
                XmlPullParser.END_TAG -> if (isLineBreak(local(parser.name))) {
                    if (out.isNotEmpty() && !out.endsWith('\n')) out.append('\n')
                }
            }
            event = parser.next()
        }
        return out.toString()
    }

    fun entryNames(file: File): List<String> = try {
        val names = ArrayList<String>()
        ZipInputStream(file.inputStream().buffered()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                names += entry.name
                zip.closeEntry()
            }
        }
        names
    } catch (_: Exception) {
        emptyList()
    }

    fun entryBytes(file: File, name: String): ByteArray? = try {
        var found: ByteArray? = null
        ZipInputStream(file.inputStream().buffered()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (entry.name == name) {
                    found = readCapped(zip, MAX_ENTRY_BYTES)
                    zip.closeEntry()
                    break
                }
                zip.closeEntry()
            }
        }
        found
    } catch (_: Exception) {
        null
    }

    fun entryBytes(stream: InputStream, name: String): ByteArray? = try {
        var found: ByteArray? = null
        ZipInputStream(stream.buffered()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (entry.name == name) {
                    found = readCapped(zip, MAX_ENTRY_BYTES)
                    zip.closeEntry()
                    break
                }
                zip.closeEntry()
            }
        }
        found
    } catch (_: Exception) {
        null
    }

    fun newParser(bytes: ByteArray): XmlPullParser {
        val factory = XmlPullParserFactory.newInstance()
        factory.isNamespaceAware = false
        val parser = factory.newPullParser()
        parser.setInput(bytes.inputStream().bufferedReader(Charsets.UTF_8))
        return parser
    }

    private fun readCapped(zip: ZipInputStream, cap: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var total = 0
        while (true) {
            val read = zip.read(buffer)
            if (read < 0) break
            total += read
            if (total > cap) break
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    private fun local(name: String?): String {
        if (name == null) return ""
        val colon = name.lastIndexOf(':')
        return if (colon >= 0) name.substring(colon + 1) else name
    }

    private fun slideNumber(name: String): Int =
        Regex("(\\d+)").findAll(name).lastOrNull()?.groupValues?.get(1)?.toIntOrNull() ?: 0

    /** Column index from a cell reference like `C7` (0-based). */
    fun columnIndex(reference: String?): Int {
        if (reference == null) return 0
        var index = 0
        var letters = 0
        for (char in reference) {
            if (char in 'A'..'Z') {
                index = index * 26 + (char - 'A' + 1)
                letters++
            } else {
                break
            }
        }
        return if (letters == 0) 0 else index - 1
    }
}
