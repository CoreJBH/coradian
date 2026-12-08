package com.corejbh.coradian.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolCallParserTest {

    @Test
    fun `parses a plain call`() {
        val call = ToolCallParser.parse("""<tool>{"name":"search_notes","args":{"query":"meeting"}}</tool>""")
        assertEquals("search_notes", call?.name)
        assertEquals("meeting", call?.argument("query"))
    }

    @Test
    fun `parses a call surrounded by prose`() {
        val text = """Let me look. <tool>{"name":"read_note","args":{"path":"A/B.md"}}</tool>"""
        assertEquals("B.md", ToolCallParser.parse(text)?.argument("path")?.substringAfterLast('/'))
        assertEquals("Let me look.", ToolCallParser.textBeforeTool(text))
    }

    @Test
    fun `accepts arguments written as an alias key`() {
        val call = ToolCallParser.parse("""<tool>{"name":"web_search","arguments":{"query":"bitcoin"}}</tool>""")
        assertEquals("web_search", call?.name)
        assertEquals("bitcoin", call?.argument("query"))
    }

    @Test
    fun `accepts a bare query string as args`() {
        val call = ToolCallParser.parse("""<tool>{"name":"search_notes","args":"q4 models"}</tool>""")
        assertEquals("q4 models", call?.argument("query"))
    }

    @Test
    fun `rejects a tool that is not one of the five`() {
        assertNull(ToolCallParser.parse("""<tool>{"name":"delete_everything","args":{}}</tool>"""))
    }

    @Test
    fun `rejects broken json`() {
        assertNull(ToolCallParser.parse("""<tool>{"name":"search_notes","args":{</tool>"""))
    }

    @Test
    fun `rejects an unterminated call`() {
        assertNull(ToolCallParser.parse("""<tool>{"name":"search_notes","args":{"query":"x"}}"""))
        assertFalse(ToolCallParser.hasCompleteCall("""<tool>{"name":"search_notes"}"""))
    }

    @Test
    fun `recognises a complete call for streaming`() {
        assertTrue(ToolCallParser.hasCompleteCall("""<tool>{"name":"read_note"}</tool>"""))
        assertFalse(ToolCallParser.hasCompleteCall("no tools here"))
    }

    @Test
    fun `finds the json inside a function style wrapper`() {
        val call = ToolCallParser.parseBody("""search_notes({"name":"search_notes","args":{"query":"x"}})""")
        assertEquals("search_notes", call?.name)
    }

    @Test
    fun `strips calls from text`() {
        val text = """Answer first. <tool>{"name":"read_note","args":{}}</tool>"""
        assertEquals("Answer first.", ToolCallParser.stripCalls(text))
    }

    @Test
    fun `knows the five tools`() {
        assertEquals(
            listOf("search_notes", "read_note", "create_note", "append_note", "web_search"),
            ToolCallParser.TOOL_NAMES
        )
        assertTrue(ToolCallParser.isAllowed("create_note"))
        assertFalse(ToolCallParser.isAllowed("shell"))
    }

    @Test
    fun `describes a call for the transcript`() {
        val call = ToolCallParser.parse("""<tool>{"name":"search_notes","args":{"query":"회의"}}</tool>""")!!
        assertTrue(ToolCallParser.describe(call).startsWith("search_notes("))
    }
}
