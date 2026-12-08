package com.corejbh.coradian.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ThinkFilterTest {

    @Test
    fun `text with no reasoning block passes straight through`() {
        val filter = ThinkFilter()
        assertEquals("Answer ", filter.push("Answer "))
        assertEquals("only", filter.push("only"))
        assertEquals("", filter.flush())
        assertFalse(filter.thinking)
    }

    @Test
    fun `a complete block is removed and only the answer is kept`() {
        val filter = ThinkFilter()
        val visible = StringBuilder()
        visible.append(filter.push("<think>\nThe user greeted me.\n</"))
        visible.append(filter.push("think>\n\n안녕하세요!"))
        assertEquals("안녕하세요!", visible.toString().trim())
        assertFalse(filter.thinking)
        assertTrue(filter.answered)
    }

    @Test
    fun `an empty block produces nothing`() {
        val filter = ThinkFilter()
        assertEquals("", filter.push("<think></think>"))
        assertTrue(filter.answered)
        assertEquals("", filter.flush())
    }

    @Test
    fun `a split opening tag is held back until it is known`() {
        val filter = ThinkFilter()
        assertEquals("Hidden", filter.push("Hidden<thi"))
        assertFalse(filter.thinking)
        assertEquals("", filter.push("nk>reasoning"))
        assertTrue(filter.thinking)
        assertEquals("", filter.flush())
    }

    @Test
    fun `the closing tag may arrive in pieces and ends the block`() {
        val filter = ThinkFilter()
        filter.push("<think>thinking")
        assertEquals("", filter.push("</thi"))
        assertEquals("The answer", filter.push("nk>The answer"))
        assertFalse(filter.thinking)
        assertTrue(filter.answered)
    }

    @Test
    fun `a block that never closes is dropped, never shown`() {
        val filter = ThinkFilter()
        assertEquals("", filter.push("<think>step 1, step 2"))
        assertTrue(filter.thinking)
        assertEquals("", filter.flush())
        assertFalse(filter.answered)
    }

    @Test
    fun `text before and after the block is kept`() {
        val filter = ThinkFilter()
        val out = filter.push("한 줄. <think>internal</think> 두 줄.")
        assertEquals("한 줄.  두 줄.", out)
    }

    @Test
    fun `a block opened by the prompt starts the filter inside`() {
        val filter = ThinkFilter(startInsideThink = true)
        assertTrue(filter.thinking)
        assertEquals("", filter.push("reasoning the model writes first"))
        assertEquals("답변", filter.push("</think>답변"))
        assertFalse(filter.thinking)
    }

    @Test
    fun `strip removes reasoning from a finished turn`() {
        assertEquals(
            "정리했습니다.",
            ThinkFilter.strip("<think>I should summarise the note.\n</think>\n\n정리했습니다.").trim()
        )
        assertEquals("no tags at all", ThinkFilter.strip("no tags at all"))
        assertEquals("", ThinkFilter.strip("<think>unfinished"))
        assertEquals("answer", ThinkFilter.strip("</think>answer", startInsideThink = true))
    }

    @Test
    fun `the reasoning block does not swallow a tool call`() {
        // The tool tag follows the answer, and the gate for it is composed after
        // this filter: reasoning is dropped, the answer and the call survive.
        val filter = ThinkFilter()
        val gate = TagStreamFilter()
        val visible = StringBuilder()
        val pieces = listOf("<think>plan: search the vault</think>Let me look.<tool>", "{\"name\":\"search_notes\"}</tool>")
        pieces.forEach { piece -> visible.append(gate.push(filter.push(piece))) }
        visible.append(gate.push(filter.flush())).append(gate.flush())
        assertEquals("Let me look.", visible.toString())
        assertTrue(gate.complete)
    }
}
