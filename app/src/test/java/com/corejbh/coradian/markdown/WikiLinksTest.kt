package com.corejbh.coradian.markdown

import com.corejbh.coradian.data.Note
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class WikiLinksTest {

    @Test
    fun `finds plain and aliased links in order`() {
        val text = "See [[Welcome to Coradian]] and [[Bitcoin Research|the research trail]]."
        assertEquals(
            listOf("Welcome to Coradian", "Bitcoin Research"),
            WikiLinks.targetsIn(text)
        )
    }

    @Test
    fun `deduplicates targets case-insensitively`() {
        assertEquals(
            listOf("Alpha"),
            WikiLinks.targetsIn("[[Alpha]] [[alpha]] [[ALPHA|alias]]")
        )
    }

    @Test
    fun `ignores malformed empty and multiline links`() {
        assertEquals(
            emptyList<String>(),
            WikiLinks.targetsIn("[[ ]] [[unclosed [[a\nb]] [[]]")
        )
    }

    @Test
    fun `extracts tags and rejects headings hex colours and mid-word hashes`() {
        val text = "# Title\n#bitcoin #research/quantum #00E5FF email a#b # # "
        assertEquals(listOf("bitcoin", "research/quantum"), WikiLinks.tagsIn(text))
    }

    @Test
    fun `ignores tags inside fenced and inline code`() {
        val text = """
            ```text
            #secret
            ```
            Keep `#code` out, but #real in.
        """.trimIndent()
        assertEquals(listOf("real"), WikiLinks.tagsIn(text))
    }

    @Test
    fun `an unclosed fence hides every later tag`() {
        assertEquals(emptyList<String>(), WikiLinks.tagsIn("intro\n```\n#hidden"))
    }

    @Test
    fun `resolves by title first then by file name`() {
        val notes = listOf(
            Note("Markdown-Syntax.md", "Markdown Syntax", "# Markdown Syntax", 0, 0),
            Note("Other.md", "Other", "# Other", 0, 0)
        )
        assertNotNull(WikiLinks.resolve("markdown syntax", notes))
        assertNotNull(WikiLinks.resolve("  Markdown-Syntax ", notes))
        assertNull(WikiLinks.resolve("Missing", notes))
    }

    @Test
    fun `a title match wins over another file name`() {
        val notes = listOf(
            Note("Note-A.md", "Shared", "# Shared", 0, 0),
            Note("Shared.md", "Different", "# Different", 0, 0)
        )
        assertEquals("Note-A.md", WikiLinks.resolve("Shared", notes)?.fileName)
    }
}
