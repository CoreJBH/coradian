package com.corejbh.coradian.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WebSearchTest {

    @Test
    fun `parses the html endpoint result list`() {
        val html = """
            <div class="result">
              <a rel="nofollow" class="result__a" href="//duckduckgo.com/l/?uddg=https%3A%2F%2Fexample.com%2Fone&amp;rut=1">First result</a>
              <a class="result__snippet" href="#">The first snippet.</a>
            </div>
            <div class="result">
              <a rel="nofollow" class="result__a" href="https://example.org/two">Second result</a>
              <a class="result__snippet" href="#">Second <b>snippet</b>.</a>
            </div>
        """.trimIndent()
        val hits = WebSearch.parse(html)
        assertEquals(2, hits.size)
        assertEquals("First result", hits[0].title)
        assertEquals("https://example.com/one", hits[0].url)
        assertEquals("The first snippet.", hits[0].snippet)
        assertEquals("Second result", hits[1].title)
        assertEquals("Second snippet .", hits[1].snippet)
    }

    @Test
    fun `parses the lite endpoint`() {
        val html = """
            <a class="result-link" href="https://example.net/a">Lite title</a>
            <td class="result-snippet">Lite snippet</td>
        """.trimIndent()
        val hits = WebSearch.parse(html)
        assertEquals(1, hits.size)
        assertEquals("Lite title", hits[0].title)
        assertEquals("Lite snippet", hits[0].snippet)
    }

    @Test
    fun `unwraps the duckduckgo redirect`() {
        assertEquals(
            "https://news.example.com/a?b=1",
            WebSearch.decodeRedirect("//duckduckgo.com/l/?uddg=https%3A%2F%2Fnews.example.com%2Fa%3Fb%3D1&rut=x")
        )
        assertEquals("https://plain.example", WebSearch.decodeRedirect("https://plain.example"))
    }

    @Test
    fun `cleans entities and tags`() {
        assertEquals("a < b & c", WebSearch.clean("a <b>&lt; b</b> &amp; c"))
        assertEquals("two spaces", WebSearch.clean("  two \n spaces "))
    }

    @Test
    fun `returns nothing for an empty page`() {
        assertTrue(WebSearch.parse("").isEmpty())
        assertFalse(WebSearch.parse("<html><body>nothing</body></html>").isNotEmpty())
    }

    @Test
    fun `renders a hit with its url and snippet`() {
        val rendered = WebSearch.Hit("Title", "https://e.com", "Snippet").render()
        assertTrue(rendered.startsWith("- Title"))
        assertTrue(rendered.contains("https://e.com"))
        assertTrue(rendered.contains("Snippet"))
    }
}
