package com.corejbh.coradian.docs

import java.io.File

/**
 * Turns a file the user picked into plain text for the agent.
 *
 * Three kinds of input are understood locally, with no network call and no
 * library that renders anything:
 *
 *  * text and code (`.md`, `.txt`, `.csv`, `.py`, `.kt`, `.json`, `.yaml`, …)
 *    decoded as UTF-8, with a BOM and a Latin-1 fallback;
 *  * ZIP + XML documents (`.docx`, `.xlsx`, `.pptx`, `.hwpx`) read with
 *    `ZipInputStream` + `XmlPullParser` ([OfficeXml]);
 *  * `.pdf` text layers ([PdfTextExtractor]).
 *
 * Extraction is capped: a document is truncated at [MAX_TEXT_CHARS] so one huge
 * attachment cannot fill the model's context, and the caller is told that it
 * was cut. Files over [MAX_DOCUMENT_BYTES] are refused before they are read.
 */
object DocumentReader {

    const val MAX_DOCUMENT_BYTES: Long = 32L * 1024 * 1024
    const val MAX_TEXT_CHARS = 60_000

    data class Document(
        val name: String,
        val text: String,
        val error: String? = null,
        val truncated: Boolean = false
    ) {
        val ok: Boolean get() = error == null && text.isNotBlank()
    }

    private val TEXT_EXTENSIONS = setOf(
        "md", "markdown", "txt", "text", "csv", "tsv", "log", "ini", "conf", "cfg", "properties",
        "py", "kt", "kts", "java", "js", "jsx", "ts", "tsx", "c", "h", "cc", "cpp", "hpp",
        "rs", "go", "rb", "swift", "sh", "bash", "zsh", "sql", "json", "yaml", "yml", "toml",
        "xml", "html", "htm", "css", "gradle", "mk", "dockerfile", "env", "srt", "vtt"
    )

    fun extensionOf(name: String): String =
        name.substringAfterLast('.', "").lowercase()

    fun read(file: File, name: String = file.name): Document {
        if (!file.isFile) return Document(name, "", "file not found")
        if (file.length() > MAX_DOCUMENT_BYTES) {
            return Document(name, "", "file larger than ${MAX_DOCUMENT_BYTES / (1024 * 1024)} MB")
        }
        val ext = extensionOf(name.ifBlank { file.name })
        return try {
            when (ext) {
                "pdf" -> fromText(name, PdfTextExtractor.extract(file.readBytes()))
                "docx" -> fromText(name, OfficeXml.extract(file, OfficeXml.Kind.DOCX))
                "xlsx" -> fromText(name, OfficeXml.extract(file, OfficeXml.Kind.XLSX))
                "pptx" -> fromText(name, OfficeXml.extract(file, OfficeXml.Kind.PPTX))
                "hwpx" -> fromText(name, OfficeXml.extract(file, OfficeXml.Kind.HWPX))
                "hwp", "doc", "xls", "ppt" ->
                    Document(name, "", "binary Office/Hangul formats are not supported; save as .docx/.hwpx")
                else -> {
                    if (ext in TEXT_EXTENSIONS || ext.isEmpty()) {
                        fromText(name, decodeText(file.readBytes()))
                    } else {
                        // Unknown extension: try text, and say so plainly if it is not.
                        val text = decodeText(file.readBytes())
                        if (text.count { it.code in 0..8 || it.code in 14..31 } > text.length / 50) {
                            Document(name, "", "not a text document")
                        } else {
                            fromText(name, text)
                        }
                    }
                }
            }
        } catch (error: Exception) {
            Document(name, "", "could not read this file: ${error.javaClass.simpleName}")
        }
    }

    fun fromText(name: String, raw: String): Document {
        val text = raw.trim()
        if (text.isEmpty()) return Document(name, "", "no text found in this file")
        if (text.length <= MAX_TEXT_CHARS) return Document(name, text)
        return Document(
            name = name,
            text = text.take(MAX_TEXT_CHARS),
            truncated = true
        )
    }

    /** UTF-8, honouring a BOM; Latin-1 when the bytes are not valid UTF-8. */
    fun decodeText(bytes: ByteArray): String {
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
            return String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
        }
        val utf8 = runCatching { Charsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes)).toString() }
        return utf8.getOrElse { String(bytes, Charsets.ISO_8859_1) }
    }
}
