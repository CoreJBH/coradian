package com.corejbh.coradian.graph

import com.corejbh.coradian.data.Note
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LinkIndexTest {

    private fun note(title: String, content: String, fileName: String? = null): Note =
        Note(
            fileName = fileName ?: title.replace(' ', '-') + ".md",
            title = title,
            content = "# $title\n\n$content",
            modifiedAt = 0,
            sizeBytes = content.length.toLong()
        )

    @Test
    fun `builds outgoing edges and backlinks`() {
        val notes = listOf(
            note("A", "See [[B]] and [[C|alias]]."),
            note("B", "Back to [[A]]."),
            note("C", "Nothing.")
        )
        val index = LinkIndex.build(notes)

        assertEquals(3, index.edges.size)
        assertEquals(setOf("B", "C"), index.outgoing.getValue("A").toSet())
        assertEquals(listOf("A"), index.backlinks.getValue("B"))
        assertEquals(listOf("A"), index.backlinks.getValue("C"))
        assertEquals(listOf("B"), index.backlinks.getValue("A"))
        assertTrue(index.dangling.isEmpty())
    }

    @Test
    fun `records dangling links without creating edges`() {
        val index = LinkIndex.build(listOf(note("A", "[[Ghost Note]] and [[B]]"), note("B", "")))
        assertEquals(listOf("Ghost Note"), index.dangling.getValue("A"))
        assertEquals(1, index.edges.size)
        assertEquals("B", index.edges.single().to)
    }

    @Test
    fun `ignores self links`() {
        val index = LinkIndex.build(listOf(note("A", "[[A]]")))
        assertTrue(index.edges.isEmpty())
        assertTrue(index.backlinks.isEmpty())
        assertEquals(0, index.outgoingCount("A"))
    }

    @Test
    fun `deduplicates repeated links and counts one backlink`() {
        val index = LinkIndex.build(listOf(note("A", "[[B]] [[B|again]] [[b]]"), note("B", "")))
        assertEquals(1, index.edges.size)
        assertEquals(1, index.backlinks.getValue("B").size)
    }

    @Test
    fun `resolves a link against a file name when the title differs`() {
        val notes = listOf(
            note("Source", "[[My Note]]"),
            note("Untitled", "", fileName = "My-Note.md")
        )
        val index = LinkIndex.build(notes)
        assertEquals("Source", index.edges.single().from)
        assertEquals("My-Note", index.edges.single().to)
    }

    @Test
    fun `empty vault has an empty index`() {
        val index = LinkIndex.build(emptyList())
        assertTrue(index.edges.isEmpty())
        assertTrue(index.backlinks.isEmpty())
        assertTrue(index.dangling.isEmpty())
    }
}
