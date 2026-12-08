package com.corejbh.coradian.ui

import com.corejbh.coradian.data.Note
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The sidebar's hand-made ordering: what a drag produces, and how it is applied
 * back to the tree.
 */
class NoteOrderingTest {

    private fun note(path: String) = Note(
        path = path,
        title = path.substringAfterLast('/').removeSuffix(".md"),
        content = "",
        modifiedAt = 0,
        sizeBytes = 0
    )

    @Test
    fun `without a saved order notes stay alphabetical`() {
        val notes = listOf(note("F/c.md"), note("F/a.md"), note("F/b.md"))
        val ordered = NoteOrdering.apply(notes, emptyList())
        assertEquals(listOf("a.md", "b.md", "c.md"), ordered.map { it.fileName })
    }

    @Test
    fun `a saved order wins over the alphabet`() {
        val notes = listOf(note("F/a.md"), note("F/b.md"), note("F/c.md"))
        val ordered = NoteOrdering.apply(notes, listOf("c.md", "a.md", "b.md"))
        assertEquals(listOf("c.md", "a.md", "b.md"), ordered.map { it.fileName })
    }

    @Test
    fun `a note missing from the saved order falls in after it, alphabetically`() {
        val notes = listOf(note("F/a.md"), note("F/b.md"), note("F/new.md"), note("F/aaa.md"))
        val ordered = NoteOrdering.apply(notes, listOf("b.md", "a.md"))
        assertEquals(listOf("b.md", "a.md", "aaa.md", "new.md"), ordered.map { it.fileName })
    }

    @Test
    fun `a saved name that no longer exists is ignored`() {
        val notes = listOf(note("F/a.md"), note("F/b.md"))
        val ordered = NoteOrdering.apply(notes, listOf("gone.md", "b.md", "a.md"))
        assertEquals(listOf("b.md", "a.md"), ordered.map { it.fileName })
    }

    @Test
    fun `moving a note down shifts the ones it passed up`() {
        val order = listOf("a.md", "b.md", "c.md", "d.md")
        assertEquals(listOf("b.md", "c.md", "a.md", "d.md"), NoteOrdering.move(order, 0, 2))
    }

    @Test
    fun `moving a note up shifts the ones it passed down`() {
        val order = listOf("a.md", "b.md", "c.md", "d.md")
        assertEquals(listOf("a.md", "d.md", "b.md", "c.md"), NoteOrdering.move(order, 3, 1))
    }

    @Test
    fun `moving past either end clamps to the nearest slot`() {
        val order = listOf("a.md", "b.md", "c.md")
        assertEquals(listOf("b.md", "c.md", "a.md"), NoteOrdering.move(order, 0, 99))
        assertEquals(listOf("c.md", "a.md", "b.md"), NoteOrdering.move(order, 2, -5))
    }

    @Test
    fun `moving onto itself changes nothing`() {
        val order = listOf("a.md", "b.md", "c.md")
        assertEquals(order, NoteOrdering.move(order, 1, 1))
    }

    @Test
    fun `folders follow their saved order too`() {
        val names = listOf("alpha", "beta", "gamma")
        assertEquals(listOf("gamma", "alpha", "beta"), NoteOrdering.arrange(names, listOf("gamma", "alpha", "beta")))
        assertEquals(listOf("alpha", "beta", "gamma"), NoteOrdering.arrange(names, emptyList()))
        assertEquals(listOf("beta", "alpha", "gamma"), NoteOrdering.arrange(names, listOf("beta")))
    }

    @Test
    fun `the tree draws folders in the saved order at the root and inside folders`() {
        val rows = VaultTree.rows(
            notes = listOf(note("Zeta/a.md"), note("Alpha/b.md"), note("Zeta/one.md")),
            folders = listOf("Zeta", "Alpha"),
            expanded = emptySet(),
            folderOrder = mapOf("" to listOf("Zeta", "Alpha"))
        )
        assertEquals(listOf("Zeta", "Alpha"), rows.map { it.name })

        val nested = VaultTree.rows(
            notes = emptyList(),
            folders = listOf("Parent/one", "Parent/two"),
            expanded = setOf("Parent"),
            folderOrder = mapOf("Parent" to listOf("two", "one"))
        )
        assertEquals(listOf("Parent", "two", "one"), nested.map { it.name })
    }

    @Test
    fun `the tree draws notes in the saved order`() {
        val notes = listOf(note("Work/a.md"), note("Work/b.md"), note("Work/c.md"))
        val rows = VaultTree.rows(
            notes = notes,
            folders = listOf("Work"),
            expanded = setOf("Work"),
            order = mapOf("Work" to listOf("c.md", "b.md", "a.md"))
        )
        assertEquals(
            listOf("c.md", "b.md", "a.md"),
            rows.filter { !it.isFolder }.map { it.name }
        )
    }

    @Test
    fun `dragging a note in the drawer and saving it keeps that order`() {
        // What the drawer does on drop: take the folder's current note list,
        // move the dragged one, store the result.
        val folder = listOf("a.md", "b.md", "c.md")
        val dropped = NoteOrdering.move(folder, from = 0, to = 2)
        val notes = listOf(note("F/a.md"), note("F/b.md"), note("F/c.md"))
        assertEquals(
            listOf("b.md", "c.md", "a.md"),
            NoteOrdering.apply(notes, dropped).map { it.fileName }
        )
    }
}
