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

    private fun vault(): File = File(temporary.root, "vault").apply { mkdirs() }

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
    fun `exports the tree with folder paths intact`() {
        val root = vault()
        val store = VaultStore(root)
        store.create("Root note")
        store.create("Nested", "A/B")

        val out = File(temporary.root, "export.zip")
        assertEquals(2, VaultArchive.exportZip(root, out))
        assertTrue(VaultArchive.isZip(out))

        val names = java.util.zip.ZipFile(out).use { zip ->
            zip.entries().toList().map { it.name }.sorted()
        }
        assertEquals(listOf("A/B/Nested.md", "Root note.md"), names)
    }

    @Test
    fun `imports a nested zip and recreates folders`() {
        val root = vault()
        val zip = zip("in.zip", mapOf("Projects/Plan.md" to "# Plan\n", "Loose.md" to "# Loose\n"))
        val result = VaultArchive.importZip(zip, root)
        assertEquals(2, result.count)
        assertTrue(File(root, "Projects/Plan.md").isFile)
        assertTrue(File(root, "Loose.md").isFile)
    }

    @Test
    fun `skips entries that would escape the vault`() {
        val root = vault()
        val zip = zip(
            "evil.zip",
            mapOf(
                "../escape.md" to "# escape",
                "/absolute.md" to "# absolute",
                "ok.md" to "# ok"
            )
        )
        val result = VaultArchive.importZip(zip, root)
        assertEquals(listOf("ok.md"), result.imported)
        assertEquals(2, result.skipped.size)
        assertFalse(File(root.parentFile, "escape.md").exists())
    }

    @Test
    fun `keeps both files when a name already exists`() {
        val root = vault()
        File(root, "Note.md").writeText("# Original\n")
        val zip = zip("again.zip", mapOf("Note.md" to "# Imported\n"))
        val result = VaultArchive.importZip(zip, root)
        assertEquals(listOf("Note-2.md"), result.imported)
        assertEquals("# Original\n", File(root, "Note.md").readText())
    }

    @Test
    fun `ignores non markdown entries and directories`() {
        val root = vault()
        val zip = zip(
            "mixed.zip",
            mapOf(
                "image.png" to "not really a png",
                "folder/" to "",
                "note.md" to "# note"
            )
        )
        val result = VaultArchive.importZip(zip, root)
        assertEquals(1, result.count)
        assertEquals(listOf("note.md"), result.imported)
    }

    @Test
    fun `imports a single markdown file with a fallback title`() {
        val root = vault()
        val file = File(temporary.root, "downloaded.md")
        file.writeText("# Downloaded\n\nbody")
        val result = VaultArchive.importMarkdown(file, root, "Downloaded note")
        assertEquals(listOf("Downloaded note.md"), result.imported)
        assertEquals("# Downloaded\n\nbody", File(root, "Downloaded note.md").readText())
    }

    @Test
    fun `detects a zip by its header, not its name`() {
        val root = vault()
        val zip = zip("weird.dat", mapOf("a.md" to "# a"))
        assertTrue(VaultArchive.isZip(zip))
        val text = File(temporary.root, "plain.dat")
        text.writeText("PK but not really")
        assertFalse(VaultArchive.isZip(text))
    }

    @Test
    fun `round trips a vault through export and import`() {
        val source = File(temporary.root, "source").apply { mkdirs() }
        val store = VaultStore(source)
        store.create("One")
        store.create("Two", "Sub/Deep")

        val zip = File(temporary.root, "round.zip")
        VaultArchive.exportZip(source, zip)

        val target = File(temporary.root, "target").apply { mkdirs() }
        val result = VaultArchive.importZip(zip, target)
        assertEquals(2, result.count)
        assertTrue(File(target, "Sub/Deep/Two.md").isFile)
        assertEquals(2, VaultStore(target).listNotes().size)
    }

    @Test
    fun `sanitises imported file names`() {
        val root = vault()
        val zip = zip("names.zip", mapOf("bad:name*.md" to "# Bad"))
        val result = VaultArchive.importZip(zip, root)
        assertEquals(1, result.count)
        assertTrue(result.imported.first().endsWith(".md"))
        assertFalse(result.imported.first().contains(':'))
        assertFalse(result.imported.first().contains('*'))
    }
}

private fun <T> java.util.Enumeration<T>.toList(): List<T> {
    val out = ArrayList<T>()
    while (hasMoreElements()) out += nextElement()
    return out
}
