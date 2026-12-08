package com.corejbh.coradian.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class VaultStoreTest {

    @get:Rule
    val temporary = TemporaryFolder()

    private fun store(): VaultStore = VaultStore(File(temporary.root, "vault"))

    @Test
    fun `creates a real markdown file and derives its title`() {
        val store = store()
        val note = store.create("First Note", "# First Note\n\nHello.")
        assertEquals("First Note.md", note.fileName)
        assertEquals("First Note", note.title)
        assertTrue(File(store.root, "First Note.md").isFile)
        assertEquals("# First Note\n\nHello.", File(store.root, "First Note.md").readText())
    }

    @Test
    fun `creates a heading when the content is empty`() {
        val note = store().create("Empty", "")
        assertEquals("# Empty\n", note.content)
    }

    @Test
    fun `gives duplicate titles distinct file names`() {
        val store = store()
        store.create("Same", "# Same\n")
        val second = store.create("Same", "# Same again\n")
        assertEquals("Same-2.md", second.fileName)
        assertEquals(2, store.listNotes().size)
    }

    @Test
    fun `saves content and picks up a changed heading`() {
        val store = store()
        store.create("Old", "# Old\n\nbody")
        val saved = store.save("Old.md", "# New heading\n\nbody")
        assertNotNull(saved)
        assertEquals("New heading", saved!!.title)
        assertTrue(store.existsTitle("New heading"))
    }

    @Test
    fun `deletes a note and its file`() {
        val store = store()
        store.create("Gone", "# Gone\n")
        assertTrue(store.delete("Gone.md"))
        assertFalse(File(store.root, "Gone.md").exists())
        assertNull(store.read("Gone.md"))
    }

    @Test
    fun `rejects paths that are not plain markdown file names`() {
        val store = store()
        val outside = File(temporary.root, "outside.md")
        outside.writeText("# Outside")
        assertNull(store.read("../outside.md"))
        assertNull(store.read("outside.txt"))
        assertFalse(store.delete("../outside.md"))
        assertTrue(outside.exists())
    }

    @Test
    fun `renames the file updates the heading and rewrites inbound links`() {
        val store = store()
        store.create("Old Title", "# Old Title\n\nbody")
        store.create("Alpha", "# Alpha\n\nSee [[Old Title]] and [[Old Title|the old one]].")

        val renamed = store.rename("Old Title.md", "New Title")

        assertNotNull(renamed)
        assertEquals("New Title", renamed!!.title)
        assertTrue(File(store.root, "New Title.md").isFile)
        assertFalse(File(store.root, "Old Title.md").exists())

        val alpha = store.read("Alpha.md")!!
        assertTrue(alpha.content.contains("[[New Title]]"))
        assertTrue(alpha.content.contains("[[New Title|the old one]]"))
        assertFalse(alpha.content.contains("[[Old Title"))
    }

    @Test
    fun `rename keeps a unique name when the target title already exists`() {
        val store = store()
        store.create("One", "# One\n")
        store.create("Two", "# Two\n")
        val renamed = store.rename("One.md", "Two")
        assertEquals("Two-2.md", renamed!!.fileName)
    }

    @Test
    fun `search requires every term in title or content`() {
        val store = store()
        store.create("Bitcoin", "# Bitcoin\n\nproof of work and schnorr")
        store.create("Cooking", "# Cooking\n\nbread and butter")
        assertEquals(listOf("Bitcoin.md"), store.search("proof schnorr").map { it.fileName })
        assertTrue(store.search("bread schnorr").isEmpty())
        assertEquals(2, store.search("").size)
    }

    @Test
    fun `finds a note by file name even when the heading differs`() {
        val store = store()
        store.create("Readme", "# Something Else\n")
        assertEquals("Readme.md", store.findByTitle("readme")?.fileName)
    }

    @Test
    fun `supports unicode titles in file names`() {
        val store = store()
        val note = store.create("한글 노트 / 테스트", "# 한글 노트 / 테스트\n")
        assertEquals("한글 노트 - 테스트.md", note.fileName)
        assertTrue(File(store.root, note.fileName).isFile)
        assertEquals("한글 노트 / 테스트", note.title)
    }

    @Test
    fun `sanitizes forbidden characters and keeps the name readable`() {
        assertEquals("A-B-C", VaultStore.sanitizeFileStem("A/B:C"))
        assertEquals("Untitled", VaultStore.sanitizeFileStem("   "))
        assertEquals("dots", VaultStore.sanitizeFileStem("...dots..."))
    }

    @Test
    fun `derives a title from the file name when no heading exists`() {
        val store = store()
        val file = File(store.root, "My-Plain-Note.md")
        file.writeText("just text")
        assertEquals("My Plain Note", store.read("My-Plain-Note.md")?.title)
    }

    @Test
    fun `a heading inside a code fence is not the title`() {
        val store = store()
        File(store.root, "Fenced.md").writeText("```\n# Not a title\n```\n\n# Real Title\n")
        assertEquals("Real Title", store.read("Fenced.md")?.title)
    }

    @Test
    fun `ignores non markdown files in the vault`() {
        val store = store()
        File(store.root, "notes.txt").writeText("not a note")
        store.create("Real", "# Real\n")
        assertEquals(1, store.listNotes().size)
    }
}
