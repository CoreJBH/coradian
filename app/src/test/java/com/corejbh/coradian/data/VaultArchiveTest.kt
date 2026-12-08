package com.corejbh.coradian.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class VaultArchiveTest {

    @get:Rule
    val temporary = TemporaryFolder()

    private fun folder(name: String): File = temporary.newFolder(name)

    @Test
    fun `export and import round-trip every note with its name and content`() {
        val source = folder("source")
        val target = folder("target")
        val store = VaultStore(source)
        store.create("Alpha", "# Alpha\n\nSee [[Beta]] and #tag.\n")
        store.create("Beta", "# Beta\n\nSecond note.\n")
        store.create("Korean 제목", "# Korean 제목\n\n본문.\n")

        val zip = File(temporary.root, "vault.zip")
        assertEquals(3, VaultArchive.exportZip(source, zip))
        assertTrue(VaultArchive.isZip(zip))

        val result = VaultArchive.importZip(zip, target)
        assertEquals(3, result.count)
        assertTrue(result.skipped.isEmpty())

        val imported = VaultStore(target).listNotes().associateBy { it.fileName }
        assertEquals(setOf("Alpha.md", "Beta.md", "Korean 제목.md"), imported.keys)
        assertEquals(store.read("Alpha.md")!!.content, imported.getValue("Alpha.md").content)
        assertEquals("Korean 제목", imported.getValue("Korean 제목.md").title)
    }

    @Test
    fun `import into a vault with the same note keeps both`() {
        val source = folder("source")
        val target = folder("target")
        VaultStore(source).create("Alpha", "# Alpha\n\nnew\n")
        VaultStore(target).create("Alpha", "# Alpha\n\nold\n")

        val zip = File(temporary.root, "vault.zip")
        VaultArchive.exportZip(source, zip)
        val result = VaultArchive.importZip(zip, target)

        assertEquals(listOf("Alpha-2.md"), result.imported)
        assertEquals("# Alpha\n\nold\n", VaultStore(target).read("Alpha.md")!!.content)
        assertTrue(VaultStore(target).read("Alpha-2.md")!!.content.contains("new"))
    }

    @Test
    fun `skips zip entries that would escape the vault`() {
        val target = folder("target")
        val zip = File(temporary.root, "evil.zip")
        ZipOutputStream(zip.outputStream()).use { output ->
            listOf("../evil.md", "/absolute.md", "nested/../../escape.md", "safe.md").forEach { name ->
                output.putNextEntry(ZipEntry(name))
                output.write("# $name".toByteArray())
                output.closeEntry()
            }
            output.putNextEntry(ZipEntry("notes.txt"))
            output.write("ignored".toByteArray())
            output.closeEntry()
        }

        val result = VaultArchive.importZip(zip, target)
        assertEquals(listOf("safe.md"), result.imported)
        assertTrue(result.skipped.contains("../evil.md"))
        assertTrue(result.skipped.contains("/absolute.md"))
        assertTrue(result.skipped.contains("nested/../../escape.md"))
        // Non-Markdown entries are ignored rather than reported as failures.
        assertFalse(result.skipped.contains("notes.txt"))
        assertFalse(File(temporary.root, "evil.md").exists())
        assertFalse(File(temporary.root.parentFile, "evil.md").exists())
        assertTrue(File(target, "safe.md").isFile)
    }

    @Test
    fun `imports a single markdown file under its own name`() {
        val target = folder("target")
        val md = File(temporary.root, "Imported Note.md")
        md.writeText("# Imported Note\n\nfrom a single file\n")

        val result = VaultArchive.importMarkdown(md, target)

        assertEquals(listOf("Imported Note.md"), result.imported)
        assertEquals("Imported Note", VaultStore(target).read("Imported Note.md")!!.title)
    }

    @Test
    fun `imports markdown text with a suggested title`() {
        val target = folder("target")
        val result = VaultArchive.importMarkdownText("# Walkthrough\n\nsteps", "Walkthrough", target)
        assertEquals(listOf("Walkthrough.md"), result.imported)
    }

    @Test
    fun `detects zip by magic bytes rather than by extension`() {
        val zip = File(temporary.root, "vault.bin")
        VaultArchive.exportZip(folder("empty"), zip)
        assertTrue(VaultArchive.isZip(zip))

        val text = File(temporary.root, "notes.zip")
        text.writeText("# Not a zip")
        assertFalse(VaultArchive.isZip(text))
    }

    @Test
    fun `an empty vault exports a valid empty zip`() {
        val zip = File(temporary.root, "empty.zip")
        assertEquals(0, VaultArchive.exportZip(folder("empty"), zip))
        assertTrue(VaultArchive.isZip(zip))
        assertEquals(0, VaultArchive.importZip(zip, folder("target")).count)
    }
}
