package com.corejbh.coradian.ui

import com.corejbh.coradian.data.Note
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TreeModelTest {

    private fun note(path: String) = Note(
        path = path,
        title = path.substringAfterLast('/').removeSuffix(".md"),
        content = "# ${path.substringAfterLast('/').removeSuffix(".md")}",
        modifiedAt = 0,
        sizeBytes = 0
    )

    @Test
    fun `lists folders before notes and indents children`() {
        val notes = listOf(note("root.md"), note("Work/plan.md"))
        val rows = VaultTree.rows(notes, listOf("Work"), emptySet())
        assertEquals(listOf("Work", "root.md"), rows.map { it.name })
        assertEquals(0, rows[0].depth)
        assertEquals(true, rows[0].isFolder)
        assertEquals(0, rows[1].depth)
    }

    @Test
    fun `expanding a folder reveals its notes one level deeper`() {
        val notes = listOf(note("Work/plan.md"), note("Work/2026/roadmap.md"))
        val collapsed = VaultTree.rows(notes, listOf("Work", "Work/2026"), emptySet())
        assertEquals(listOf("Work"), collapsed.map { it.name })

        val expanded = VaultTree.rows(notes, listOf("Work", "Work/2026"), setOf("Work"))
        assertEquals(listOf("Work", "2026", "plan.md"), expanded.map { it.name })
        assertEquals(1, expanded[1].depth)
        assertEquals(1, expanded[2].depth)
    }

    @Test
    fun `fully expanded tree shows every level`() {
        val notes = listOf(note("A/B/C/deep.md"), note("A/top.md"))
        val rows = VaultTree.rows(notes, listOf("A", "A/B", "A/B/C"), setOf("A", "A/B", "A/B/C"))
        assertEquals(listOf("A", "B", "C", "deep.md", "top.md"), rows.map { it.name })
        assertEquals(3, rows.first { it.name == "deep.md" }.depth)
    }

    @Test
    fun `keeps an empty folder visible`() {
        val rows = VaultTree.rows(emptyList(), listOf("Empty"), emptySet())
        assertEquals(1, rows.size)
        assertEquals("Empty", rows[0].name)
        assertEquals(false, rows[0].hasChildren)
    }

    @Test
    fun `marks a folder with children`() {
        val rows = VaultTree.rows(listOf(note("Filled/a.md")), listOf("Filled"), emptySet())
        assertTrue(rows[0].hasChildren)
    }

    @Test
    fun `builds ancestor paths for expanding to a note`() {
        assertEquals(listOf("A", "A/B", "A/B/C"), VaultTree.ancestors("A/B/C/note.md"))
        assertTrue(VaultTree.ancestors("note.md").isEmpty())
    }

    @Test
    fun `sorts folders and notes alphabetically, ignoring case`() {
        val notes = listOf(note("b.md"), note("A.md"))
        val rows = VaultTree.rows(notes, listOf("zeta", "Alpha"), emptySet())
        assertEquals(listOf("Alpha", "zeta", "A.md", "b.md"), rows.map { it.name })
    }

    @Test
    fun `rows carry the note they point at`() {
        val notes = listOf(note("Work/plan.md"))
        val rows = VaultTree.rows(notes, listOf("Work"), setOf("Work"))
        val row = rows.first { it.name == "plan.md" }
        assertEquals("Work/plan.md", row.note?.path)
        assertEquals("Work/plan.md", row.path)
    }
}
