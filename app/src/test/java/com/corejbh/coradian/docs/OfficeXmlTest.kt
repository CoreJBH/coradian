package com.corejbh.coradian.docs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class OfficeXmlTest {

    @get:Rule
    val temporary = TemporaryFolder()

    private fun zip(name: String, entries: Map<String, String>): File {
        val file = File(temporary.root, name)
        ZipOutputStream(file.outputStream()).use { zip ->
            entries.forEach { (path, text) ->
                zip.putNextEntry(ZipEntry(path))
                zip.write(text.toByteArray())
                zip.closeEntry()
            }
        }
        return file
    }

    @Test
    fun `reads paragraphs from a docx`() {
        val docx = zip(
            "doc.docx",
            mapOf(
                "word/document.xml" to """
                    <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
                      <w:body>
                        <w:p><w:r><w:t>First para</w:t></w:r></w:p>
                        <w:p><w:r><w:t xml:space="preserve">Second </w:t></w:r><w:r><w:t>para</w:t></w:r></w:p>
                      </w:body>
                    </w:document>
                """.trimIndent()
            )
        )
        val text = OfficeXml.extract(docx, OfficeXml.Kind.DOCX)
        assertTrue(text.contains("First para"))
        assertTrue(text.contains("Second para"))
    }

    @Test
    fun `reads slide text in order`() {
        val pptx = zip(
            "deck.pptx",
            mapOf(
                "ppt/slides/slide2.xml" to """<p:sld xmlns:p="p" xmlns:a="a"><a:p><a:r><a:t>Slide two</a:t></a:r></a:p></p:sld>""",
                "ppt/slides/slide1.xml" to """<p:sld xmlns:p="p" xmlns:a="a"><a:p><a:r><a:t>Slide one</a:t></a:r></a:p></p:sld>"""
            )
        )
        val text = OfficeXml.extract(pptx, OfficeXml.Kind.PPTX)
        assertTrue(text.indexOf("Slide one") < text.indexOf("Slide two"))
        assertTrue(text.contains("## Slide 1"))
    }

    @Test
    fun `resolves shared strings in a sheet`() {
        val xlsx = zip(
            "book.xlsx",
            mapOf(
                "xl/sharedStrings.xml" to """
                    <sst><si><t>Name</t></si><si><t>Alice</t></si><si><t>Bob</t></si></sst>
                """.trimIndent(),
                "xl/worksheets/sheet1.xml" to """
                    <worksheet><sheetData>
                      <row><c r="A1" t="s"><v>0</v></c><c r="B1" t="s"><v>1</v></c></row>
                      <row><c r="A2" t="s"><v>0</v></c><c r="B2" t="s"><v>2</v></c></row>
                    </sheetData></worksheet>
                """.trimIndent()
            )
        )
        val text = OfficeXml.extract(xlsx, OfficeXml.Kind.XLSX)
        assertTrue(text.contains("Name\tAlice"))
        assertTrue(text.contains("Name\tBob"))
    }

    @Test
    fun `reads hwpx section text`() {
        val hwpx = zip(
            "doc.hwpx",
            mapOf(
                "Contents/section0.xml" to """
                    <hs:sec xmlns:hs="s" xmlns:hp="hp">
                      <hp:p><hp:run><hp:t>안녕하세요</hp:t></hp:run></hp:p>
                      <hp:p><hp:run><hp:t>코라디언 문서</hp:t></hp:run></hp:p>
                    </hs:sec>
                """.trimIndent()
            )
        )
        val text = OfficeXml.extract(hwpx, OfficeXml.Kind.HWPX)
        assertTrue(text.contains("안녕하세요"))
        assertTrue(text.contains("코라디언 문서"))
    }

    @Test
    fun `returns empty text when the part is missing`() {
        val empty = zip("empty.docx", mapOf("word/styles.xml" to "<styles/>"))
        assertTrue(OfficeXml.extract(empty, OfficeXml.Kind.DOCX).isBlank())
    }

    @Test
    fun `lists entries and reads one by name`() {
        val file = zip("a.zip", mapOf("one.txt" to "1", "dir/two.txt" to "2"))
        assertEquals(setOf("one.txt", "dir/two.txt"), OfficeXml.entryNames(file).toSet())
        assertEquals("2", OfficeXml.entryBytes(file, "dir/two.txt")?.toString(Charsets.UTF_8))
    }

    @Test
    fun `maps cell references to column indexes`() {
        assertEquals(0, OfficeXml.columnIndex("A1"))
        assertEquals(1, OfficeXml.columnIndex("B12"))
        assertEquals(25, OfficeXml.columnIndex("Z1"))
        assertEquals(26, OfficeXml.columnIndex("AA3"))
    }

    @Test
    fun `parses shared strings with rich runs`() {
        val strings = OfficeXml.parseSharedStrings(
            "<sst><si><r><t>Ri</t></r><r><t>ch</t></r></si><si><t>Plain</t></si></sst>".toByteArray()
        )
        assertEquals(listOf("Rich", "Plain"), strings)
    }

    @Test
    fun `parses a sheet without a shared string table`() {
        val text = OfficeXml.parseSheet(
            """<worksheet><sheetData><row><c r="A1"><v>42</v></c></row></sheetData></worksheet>""".toByteArray(),
            emptyList()
        )
        assertNotNull(text)
        assertTrue(text.contains("42"))
    }

    @Test
    fun `document reader dispatches on extension`() {
        val docx = zip(
            "note.docx",
            mapOf("word/document.xml" to "<d><w:p><w:t>Hello docx</w:t></w:p></d>")
        )
        val document = DocumentReader.read(docx, "note.docx")
        assertTrue(document.ok)
        assertTrue(document.text.contains("Hello docx"))

        val txt = File(temporary.root, "plain.txt").apply { writeText("plain text") }
        assertEquals("plain text", DocumentReader.read(txt).text)
    }

    @Test
    fun `refuses binary office formats with a clear message`() {
        val doc = File(temporary.root, "old.doc").apply { writeText("binary") }
        val document = DocumentReader.read(doc)
        assertFalse(document.ok)
        assertNotNull(document.error)
    }
}
