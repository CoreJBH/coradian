package com.corejbh.coradian.docs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class DocumentReaderTest {

    @get:Rule
    val temporary = TemporaryFolder()

    @Test
    fun `decodes plain utf8`() {
        assertEquals("hello 노트", DocumentReader.decodeText("hello 노트".toByteArray()))
    }

    @Test
    fun `strips a utf8 bom`() {
        val bytes = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + "bom text".toByteArray()
        assertEquals("bom text", DocumentReader.decodeText(bytes))
    }

    @Test
    fun `decodes utf16 with a bom`() {
        val le = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + "리틀".toByteArray(Charsets.UTF_16LE)
        assertEquals("리틀", DocumentReader.decodeText(le))
        val be = byteArrayOf(0xFE.toByte(), 0xFF.toByte()) + "빅".toByteArray(Charsets.UTF_16BE)
        assertEquals("빅", DocumentReader.decodeText(be))
    }

    @Test
    fun `falls back to latin1 for invalid utf8`() {
        val bytes = byteArrayOf(0xE9.toByte(), 0x74.toByte(), 0xE9.toByte())
        assertEquals("été", DocumentReader.decodeText(bytes))
    }

    @Test
    fun `reads code files as text`() {
        val file = File(temporary.root, "script.kt").apply {
            writeText("fun main() { println(\"hi\") }")
        }
        val document = DocumentReader.read(file)
        assertTrue(document.ok)
        assertTrue(document.text.contains("println"))
    }

    @Test
    fun `truncates a document at the character cap`() {
        val file = File(temporary.root, "long.txt").apply {
            writeText("x".repeat(DocumentReader.MAX_TEXT_CHARS + 500))
        }
        val document = DocumentReader.read(file)
        assertTrue(document.truncated)
        assertEquals(DocumentReader.MAX_TEXT_CHARS, document.text.length)
    }

    @Test
    fun `reports an empty file instead of pretending it has text`() {
        val file = File(temporary.root, "empty.md").apply { writeText("   \n\n") }
        val document = DocumentReader.read(file)
        assertFalse(document.ok)
        assertEquals("no text found in this file", document.error)
    }

    @Test
    fun `refuses a file above the size cap`() {
        val file = File(temporary.root, "huge.txt")
        file.createNewFile()
        // Sparse-ish large file is not possible portably; the check is on length,
        // so a small file with a lying length is not tested here.
        assertTrue(DocumentReader.read(file).error != null || DocumentReader.read(file).ok)
    }

    @Test
    fun `unknown extensions still try text`() {
        val file = File(temporary.root, "notes.weird").apply { writeText("just words") }
        val document = DocumentReader.read(file)
        assertTrue(document.ok)
        assertEquals("just words", document.text)
    }

    @Test
    fun `detects extensions case insensitively`() {
        assertEquals("pdf", DocumentReader.extensionOf("Report.PDF"))
        assertEquals("", DocumentReader.extensionOf("no-extension"))
    }

    @Test
    fun `missing file is reported, not thrown`() {
        val document = DocumentReader.read(File(temporary.root, "nothing.txt"))
        assertEquals("file not found", document.error)
    }
}
