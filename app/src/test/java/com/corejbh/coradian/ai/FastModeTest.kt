package com.corejbh.coradian.ai

import com.corejbh.coradian.data.AppLanguage
import com.corejbh.coradian.data.Note
import com.corejbh.coradian.data.NoteVault
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The chat's `Fast` switch, as numbers rather than as a screen.
 *
 * Everything the mode changes is decided here — the token ceiling, the threads,
 * the size of the vault excerpt, and whether a turn may reach the network — so
 * a turn cannot quietly keep the full budget after the user asked for speed.
 */
class FastModeTest {

    private class EmptyVault : NoteVault {
        override fun search(query: String): List<Note> = emptyList()
        override fun note(path: String): Note? = null
        override fun create(title: String, folder: String?): Note? = null
        override fun save(path: String, content: String): Note? = null
    }

    @Test
    fun `fast mode answers within a shorter token budget`() {
        assertEquals(1024, AiEngine.MAX_NEW_TOKENS)
        assertEquals(384, AiEngine.FAST_MAX_NEW_TOKENS)
        assertEquals(384, AiEngine.tokenBudget(fast = true))
        assertEquals(AiEngine.MAX_NEW_TOKENS, AiEngine.tokenBudget(fast = false))
        assertTrue(AiEngine.tokenBudget(fast = true) < AiEngine.tokenBudget(fast = false))
    }

    @Test
    fun `fast mode may take six threads and the default path still four`() {
        assertEquals(4, AiEngine.CPU_THREADS_MAX)
        assertEquals(6, AiEngine.FAST_CPU_THREADS_MAX)
        // An eight-core phone: seven for the engine, capped by the mode.
        assertEquals(4, AiEngine.threadsFor(8, fast = false))
        assertEquals(6, AiEngine.threadsFor(8, fast = true))
        // Four cores: three either way, because one stays with the UI.
        assertEquals(3, AiEngine.threadsFor(4, fast = false))
        assertEquals(3, AiEngine.threadsFor(4, fast = true))
        // The floor is two threads, never one.
        assertEquals(2, AiEngine.threadsFor(2, fast = true))
        assertEquals(2, AiEngine.threadsFor(1, fast = false))
    }

    @Test
    fun `fast mode carries a lighter page of notes`() {
        val fast = AiEngine.contextBudgets(fast = true)
        val normal = AiEngine.contextBudgets(fast = false)
        assertTrue(fast.first() < normal.first())
        assertEquals(VaultContext.DEFAULT_BUDGET, normal.first())
        assertEquals(0, fast.last())
        // They are tried largest first, and a mode never asks for more than the
        // one before it.
        assertEquals(fast.toList().sortedDescending(), fast.toList())
        assertEquals(normal.toList().sortedDescending(), normal.toList())
        assertTrue(AiEngine.toolReserve(fast = true) < AiEngine.toolReserve(fast = false))
    }

    @Test
    fun `fast mode takes the web out of the turn`() {
        assertTrue(AiEngine.webAllowed(webEnabled = true, fast = false))
        assertFalse(AiEngine.webAllowed(webEnabled = true, fast = true))
        assertFalse(AiEngine.webAllowed(webEnabled = false, fast = false))
        assertFalse(AiEngine.webAllowed(webEnabled = false, fast = true))
    }

    @Test
    fun `the refused web tool makes no lookup`() {
        var lookups = 0
        val tools = AgentTools(
            vault = EmptyVault(),
            webEnabled = { AiEngine.webAllowed(webEnabled = true, fast = true) },
            webSearch = {
                lookups++
                emptyList()
            }
        )
        val result = tools.execute(ToolCall("web_search", mapOf("query" to "bitcoin")))
        assertFalse(result.ok)
        assertEquals(0, lookups)
        assertTrue(result.text.contains("Web is off"))
    }

    @Test
    fun `fast mode asks the model to be brief and to skip the web`() {
        val fast = Prompt.system(
            language = AppLanguage.EN,
            today = "2026-12-09",
            noteCount = 3,
            folderCount = 1,
            webEnabled = AiEngine.webAllowed(webEnabled = true, fast = true),
            fast = true
        )
        assertTrue(fast.contains("FAST MODE"))
        assertTrue(fast.contains("one or two short sentences"))
        assertTrue(fast.contains("web is off"))
    }

    @Test
    fun `the ordinary prompt says nothing about fast mode`() {
        val normal = Prompt.system(
            language = AppLanguage.EN,
            today = "2026-12-09",
            noteCount = 3,
            folderCount = 1,
            webEnabled = true
        )
        assertFalse(normal.contains("FAST MODE"))
        assertTrue(normal.contains("one to four short sentences"))
    }

    @Test
    fun `fast mode is not a fourth language or a vendor name`() {
        val korean = Prompt.system(
            language = AppLanguage.KO,
            today = "2026-12-09",
            noteCount = 0,
            folderCount = 0,
            webEnabled = false,
            fast = true
        )
        assertTrue(korean.contains("한국어로만"))
        assertFalse(korean.contains("corejbh", ignoreCase = true))
        // The Korean rule against Hanja is still there; Fast does not replace it
        // with an instruction written in another language.
        assertTrue(korean.contains("한자"))
    }
}
