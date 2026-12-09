package com.corejbh.coradian.ui

import com.corejbh.coradian.data.Note
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The rule that makes a new note open in the editor.
 *
 * v1.1.3 asked for the editor while the vault snapshot was still being rebuilt,
 * so the route resolved to no note and the app dropped back to the home screen.
 * These tests pin both halves: a note that was created is opened, and a note the
 * vault does not hold is not.
 */
class NoteOpeningTest {

    private fun note(path: String, title: String = path.substringAfterLast('/').removeSuffix(".md")) =
        Note(
            path = path,
            title = title,
            content = "# $title\n",
            modifiedAt = 0L,
            sizeBytes = 4L
        )

    @Test
    fun `a created note opens the editor`() {
        assertEquals(NoteOpening.ROUTE_NOTE, NoteOpening.routeFor(note("Plan.md")))
        assertEquals("note", NoteOpening.routeFor(note("Work/Plan.md")))
    }

    @Test
    fun `a failed creation leaves the screen where it was`() {
        assertNull(NoteOpening.routeFor(null))
    }

    @Test
    fun `the editor route finds the note the snapshot holds`() {
        val vault = listOf(note("Plan.md"), note("Work/Plan.md"))
        val resolved = NoteOpening.resolve(vault, "Work/Plan.md")
        assertNotNull(resolved)
        assertEquals("Plan", resolved?.title)
        assertEquals("Work", resolved?.folder)
    }

    @Test
    fun `a note created and then refreshed is what the route resolves`() {
        // The order the view model keeps: the snapshot is rebuilt first, then the
        // route is set. A route whose note is not in the list is exactly the bug
        // this pins.
        val beforeRefresh = listOf(note("Existing.md"))
        assertNull(NoteOpening.resolve(beforeRefresh, "Plan.md"))

        val created = note("Plan.md")
        val afterRefresh = listOf(created) + beforeRefresh
        assertEquals("Plan.md", NoteOpening.resolve(afterRefresh, "Plan.md")?.path)
    }

    @Test
    fun `a deleted note sends the screen home`() {
        val remaining = listOf(note("Plan.md"))
        assertNull(NoteOpening.resolve(remaining, "Gone.md"))
    }

    @Test
    fun `no path means no note`() {
        assertNull(NoteOpening.resolve(listOf(note("Plan.md")), null))
    }
}
