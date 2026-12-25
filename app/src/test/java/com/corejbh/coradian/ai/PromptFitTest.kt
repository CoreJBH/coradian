package com.corejbh.coradian.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** One token per character: the arithmetic is what is tested, not a tokenizer. */
class PromptFitTest {

    private val count: (String) -> Int = { it.length }
    private val rules = AiMessage("system", "rules")
    private fun user(n: Int) = AiMessage("user", "question $n")
    private fun assistant(n: Int) = AiMessage("assistant", "answer $n")

    private fun chat(turns: Int) = listOf(rules) + (1..turns).flatMap { listOf(user(it), assistant(it)) }

    @Test
    fun `a chat that fits is left alone`() {
        val chat = chat(3) + user(4)
        assertEquals(chat, PromptFit.dropOldest(chat, user(4), 10_000, count))
    }

    @Test
    fun `the oldest exchanges go, two at a time`() {
        val chat = chat(5) + user(6)
        val limit = count(PromptFit.render(chat)) - 1
        val fitted = PromptFit.dropOldest(chat, user(6), limit, count)
        assertEquals(rules, fitted.first())
        assertEquals(user(3), fitted[1])
        assertEquals(user(6), fitted.last())
    }

    @Test
    fun `the question survives a long note`() {
        // What went wrong before: the note stayed and the question was dropped for it.
        val call = AiMessage("assistant", "<tool>…</tool>")
        val note = AiMessage("tool", "가".repeat(6000))
        val fitted = PromptFit.dropOldest(chat(2) + user(3) + call + note, user(3), 1000, count)
        assertEquals(listOf(rules, user(3), call, note), fitted)
    }

    @Test
    fun `with no question to protect nothing is dropped`() {
        val chat = chat(2)
        assertEquals(chat, PromptFit.dropOldest(chat, null, 1, count))
    }

    @Test
    fun `a long text is cut on a line and says so`() {
        val text = (1..200).joinToString("\n") { "줄 $it 내용입니다" }
        val cut = PromptFit.shorten(text, 500, count)
        assertTrue(cut.length <= 500)
        assertTrue(cut.length > 250)
        assertTrue(cut.endsWith(PromptFit.CUT_MARK))
        assertTrue(text.startsWith(cut.removeSuffix(PromptFit.CUT_MARK)))
        assertTrue(cut.removeSuffix(PromptFit.CUT_MARK).endsWith("내용입니다"))
    }

    @Test
    fun `a text that fits is not touched, and no room leaves only the mark`() {
        assertEquals("짧다", PromptFit.shorten("짧다", 10, count))
        assertEquals(PromptFit.CUT_MARK.trim(), PromptFit.shorten("가".repeat(100), 1, count))
    }
}
