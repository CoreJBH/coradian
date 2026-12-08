package com.corejbh.coradian.docs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.Deflater

class PdfTextExtractorTest {

    @get:Rule
    val temporary = TemporaryFolder()

    private fun pdf(streams: List<Pair<String, Boolean>>, cmap: String? = null): ByteArray {
        val out = ByteArrayOutputStream()
        out.write("%PDF-1.4\n".toByteArray())
        var objectNumber = 1
        streams.forEach { (text, flate) ->
            val body = if (flate) deflate(text.toByteArray(Charsets.ISO_8859_1)) else text.toByteArray(Charsets.ISO_8859_1)
            val dictionary = if (flate) "<< /Length ${body.size} /Filter /FlateDecode >>" else "<< /Length ${body.size} >>"
            out.write("$objectNumber 0 obj\n$dictionary\nstream\n".toByteArray())
            out.write(body)
            out.write("\nendstream\nendobj\n".toByteArray())
            objectNumber++
        }
        if (cmap != null) {
            out.write("$objectNumber 0 obj\n<< /Length ${cmap.length} >>\nstream\n".toByteArray())
            out.write(cmap.toByteArray(Charsets.ISO_8859_1))
            out.write("\nendstream\nendobj\n".toByteArray())
        }
        out.write("trailer\n<< /Root 1 0 R >>\n%%EOF\n".toByteArray())
        return out.toByteArray()
    }

    private fun deflate(bytes: ByteArray): ByteArray {
        val deflater = Deflater()
        deflater.setInput(bytes)
        deflater.finish()
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(4096)
        while (!deflater.finished()) {
            val read = deflater.deflate(buffer)
            out.write(buffer, 0, read)
        }
        deflater.end()
        return out.toByteArray()
    }

    @Test
    fun `reads an uncompressed text layer`() {
        val bytes = pdf(listOf("BT /F1 12 Tf 72 720 Td (Hello Coradian PDF) Tj ET" to false))
        val text = PdfTextExtractor.extract(bytes)
        assertTrue(text.contains("Hello Coradian PDF"))
    }

    @Test
    fun `reads a flate compressed text layer`() {
        val bytes = pdf(listOf("BT /F1 10 Tf (Compressed words here) Tj ET" to true))
        val text = PdfTextExtractor.extract(bytes)
        assertTrue(text.contains("Compressed words here"))
    }

    @Test
    fun `joins a TJ array and keeps word gaps`() {
        val bytes = pdf(listOf("BT [(Corad) -280 (ian) -40 ( vault)] TJ ET" to false))
        val text = PdfTextExtractor.extract(bytes)
        assertTrue(text.contains("Corad"))
        assertTrue(text.contains("ian"))
        assertTrue(text.contains("vault"))
    }

    @Test
    fun `decodes escaped parentheses and octal escapes`() {
        val bytes = pdf(listOf("BT (a \\(b\\) c\\101) Tj ET" to false))
        val text = PdfTextExtractor.extract(bytes)
        assertTrue(text.contains("a (b) cA"))
    }

    @Test
    fun `uses a ToUnicode cmap that appears after the content`() {
        val cmap = """
            /CIDInit /ProcSet findresource begin
            1 begincodespacerange
            <0000> <FFFF>
            endcodespacerange
            2 beginbfchar
            <0001> <AC00>
            <0002> <D55C>
            endbfchar
            endcmap
        """.trimIndent()
        val bytes = pdf(listOf("BT <00010002> Tj ET" to false), cmap = cmap)
        val text = PdfTextExtractor.extract(bytes)
        assertTrue(text.contains("가한"))
    }

    @Test
    fun `parses bfrange mappings`() {
        val cmap = PdfTextExtractor.CMap()
        PdfTextExtractor.parseCMap("beginbfrange\n<0000> <0002> <0041>\nendbfrange", cmap)
        assertEquals("A", cmap.lookup(0))
        assertEquals("C", cmap.lookup(2))
    }

    @Test
    fun `returns nothing for a scanned pdf with no text`() {
        val bytes = pdf(listOf("/DeviceRGB cs 0 0 0 sc /Im0 Do" to false))
        assertEquals("", PdfTextExtractor.extract(bytes))
    }

    @Test
    fun `document reader extracts a pdf by extension`() {
        val file = File(temporary.root, "report.pdf")
        file.writeBytes(pdf(listOf("BT (Quarterly note) Tj ET" to false)))
        val document = DocumentReader.read(file)
        assertTrue(document.ok)
        assertTrue(document.text.contains("Quarterly note"))
    }
}
