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
        val note = store.create("First Note")
        assertEquals("First Note.md", note.path)
        assertEquals("First Note", note.title)
        assertTrue(File(store.root, "First Note.md").isFile)
        assertEquals("# First Note\n", File(store.root, "First Note.md").readText())
    }

    @Test
    fun `creates a note inside a folder, creating the folder`() {
        val store = store()
        val note = store.create("Plan", "Projects/2026")
        assertEquals("Projects/2026/Plan.md", note.path)
        assertEquals("Projects/2026", note.folder)
        assertEquals("Plan.md", note.fileName)
        assertTrue(File(store.root, "Projects/2026/Plan.md").isFile)
        assertTrue(store.folders().contains("Projects/2026"))
    }

    @Test
    fun `lists folders parents first`() {
        val store = store()
        store.createFolder("A")
        store.createFolder("A/B")
        store.createFolder("A/B/C")
        store.createFolder("D")
        assertEquals(listOf("A", "A/B", "A/B/C", "D"), store.folders())
    }

    @Test
    fun `gives duplicate titles distinct file names`() {
        val store = store()
        store.create("Same")
        val second = store.create("Same")
        assertEquals("Same-2.md", second.path)
        val third = store.create("Same", "Archive")
        assertEquals("Archive/Same.md", third.path)
        assertEquals(3, store.listNotes().size)
    }

    @Test
    fun `saves content and picks up a changed heading`() {
        val store = store()
        val note = store.create("Old")
        val saved = store.save(note.path, "# New heading\n\nbody")
        assertNotNull(saved)
        assertEquals("New heading", saved!!.title)
        assertTrue(store.existsTitle("New heading"))
    }

    @Test
    fun `deletes a note and its file`() {
        val store = store()
        val note = store.create("Gone")
        assertTrue(store.delete(note.path))
        assertFalse(File(store.root, "Gone.md").exists())
        assertNull(store.read(note.path))
    }

    @Test
    fun `renames the file, the heading and inbound links`() {
        val store = store()
        val target = store.create("Alpha")
        val source = store.create("Source")
        store.save(source.path, "# Source\n\nSee [[Alpha]] and [[Alpha|the plan]].")

        val renamed = store.rename(target.path, "Beta")
        assertNotNull(renamed)
        assertEquals("Beta.md", renamed!!.path)
        assertFalse(File(store.root, "Alpha.md").exists())
        assertEquals("# Beta\n", renamed.content)

        val updated = store.read(source.path)!!.content
        assertTrue(updated.contains("[[Beta]]"))
        assertTrue(updated.contains("[[Beta|the plan]]"))
    }

    @Test
    fun `moves a note between folders and back`() {
        val store = store()
        val note = store.create("Movable")
        val moved = store.move(note.path, "Inbox")
        assertNotNull(moved)
        assertEquals("Inbox/Movable.md", moved!!.path)
        assertFalse(File(store.root, "Movable.md").exists())
        val back = store.move(moved.path, "")
        assertEquals("Movable.md", back!!.path)
    }

    @Test
    fun `moving into a folder that holds the same name keeps both`() {
        val store = store()
        store.create("Note", "A")
        val other = store.create("Note", "B")
        val moved = store.move(other.path, "A")
        assertNotNull(moved)
        assertEquals("A/Note-2.md", moved!!.path)
        assertTrue(File(store.root, "A/Note.md").isFile)
    }

    @Test
    fun `renames a folder and keeps the notes inside`() {
        val store = store()
        val note = store.create("Inside", "Old")
        val renamed = store.renameFolder("Old", "New")
        assertEquals("New", renamed)
        assertTrue(File(store.root, "New/Inside.md").isFile)
        assertFalse(File(store.root, "Old").exists())
        assertEquals("New/Inside.md", store.read("New/Inside.md")?.path)
        assertNotNull(note)
    }

    @Test
    fun `refuses to rename a folder onto an existing one`() {
        val store = store()
        store.createFolder("One")
        store.createFolder("Two")
        assertNull(store.renameFolder("One", "Two"))
    }

    @Test
    fun `deletes only empty folders without recursion`() {
        val store = store()
        store.createFolder("Empty")
        store.create("Note", "Full")
        assertTrue(store.deleteFolder("Empty"))
        assertFalse(store.deleteFolder("Full"))
        assertTrue(store.deleteFolder("Full", recursive = true))
        assertFalse(File(store.root, "Full").exists())
    }

    @Test
    fun `rejects paths that would escape the vault`() {
        val store = store()
        assertNull(store.read("../outside.md"))
        assertNull(store.read("/absolute.md"))
        assertNull(store.read("a/../../b.md"))
        assertNull(store.fileFor("C:/windows.md"))
        assertNull(VaultStore.normalizeRelative("bad\u0000name.md"))
        assertFalse(store.createFolder("../escape"))
    }

    @Test
    fun `keeps a note with an aliased title resolvable by path`() {
        val store = store()
        store.create("Same", "A")
        store.create("Same", "B")
        assertEquals("A/Same.md", store.findByTitle("A/Same")?.path)
    }

    @Test
    fun `searches titles, paths and contents`() {
        val store = store()
        store.create("Meeting", "Notes")
        val note = store.findByTitle("Meeting")!!
        store.save(note.path, "# Meeting\n\nwallet backup checklist")
        assertEquals(1, store.search("wallet").size)
        assertEquals(1, store.search("Notes").size)
        assertEquals(1, store.search("meeting wallet").size)
        assertEquals(0, store.search("nothing here").size)
    }

    @Test
    fun `sanitises file names`() {
        assertEquals("a-b", VaultStore.sanitizeFileStem("a/b"))
        assertEquals("Untitled", VaultStore.sanitizeFileStem("   "))
        assertEquals("Plan", VaultStore.sanitizeFileStem("Plan"))
        assertEquals(60, VaultStore.sanitizeFileStem("x".repeat(120)).length)
    }

    @Test
    fun `derives a title from the first heading outside code fences`() {
        assertEquals("Real", VaultStore.deriveTitle("```\n# Not\n```\n# Real\n", "file.md"))
        assertEquals("my note", VaultStore.deriveTitle("no heading", "my-note.md"))
    }

    @Test
    fun `counts bytes and notes across folders`() {
        val store = store()
        store.create("A", "One")
        store.create("B", "Two")
        assertEquals(2, store.mdFiles().size)
        assertTrue(store.totalBytes() > 0)
    }

    @Test
    fun `ignores hidden files and non markdown files`() {
        val store = store()
        store.create("Visible")
        File(store.root, ".hidden.md").writeText("# hidden")
        File(store.root, "notes.txt").writeText("text")
        assertEquals(1, store.listNotes().size)
    }
}
