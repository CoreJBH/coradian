package com.corejbh.coradian.ai

import com.corejbh.coradian.data.Note
import com.corejbh.coradian.data.NoteVault
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentToolsTest {

    private class FakeVault(initial: List<Note> = emptyList()) : NoteVault {
        val notes = initial.toMutableList()
        var created = 0
        var saved = 0

        override fun search(query: String): List<Note> {
            val terms = query.lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
            return notes.filter { note ->
                val haystack = (note.title + "\n" + note.path + "\n" + note.content).lowercase()
                terms.all { haystack.contains(it) }
            }
        }

        override fun note(path: String): Note? = notes.firstOrNull { it.path == path }

        override fun create(title: String, folder: String?): Note {
            created++
            val path = if (folder.isNullOrBlank()) "$title.md" else "$folder/$title.md"
            val note = Note(path, title, "# $title\n", 0, 0)
            notes += note
            return note
        }

        override fun save(path: String, content: String): Note? {
            saved++
            val index = notes.indexOfFirst { it.path == path }
            if (index < 0) return null
            notes[index] = notes[index].copy(content = content)
            return notes[index]
        }
    }

    private fun note(path: String, title: String, body: String) =
        Note(path, title, "# $title\n\n$body", 0, body.length.toLong())

    private fun tools(vault: NoteVault, web: Boolean = true, hits: List<WebSearch.Hit> = emptyList()) =
        AgentTools(vault, webEnabled = { web }, webSearch = { hits })

    @Test
    fun `search_notes returns matching paths`() {
        val vault = FakeVault(listOf(note("Work/meeting.md", "Meeting", "wallet backup checklist")))
        val result = tools(vault).execute(ToolCall("search_notes", mapOf("query" to "wallet")))
        assertTrue(result.ok)
        assertTrue(result.text.contains("Work/meeting.md"))
        assertTrue(result.text.contains("1 note(s) matched"))
    }

    @Test
    fun `search_notes says so when nothing matches`() {
        val result = tools(FakeVault()).execute(ToolCall("search_notes", mapOf("query" to "absent")))
        assertTrue(result.ok)
        assertTrue(result.text.startsWith("No note matched"))
    }

    @Test
    fun `read_note returns the body and marks the note as opened`() {
        val vault = FakeVault(listOf(note("A.md", "Alpha", "body text")))
        val result = tools(vault).execute(ToolCall("read_note", mapOf("path" to "A.md")))
        assertTrue(result.ok)
        assertTrue(result.text.contains("body text"))
        assertEquals("A.md", result.openedNote)
    }

    @Test
    fun `read_note resolves a title when no path is given`() {
        val vault = FakeVault(listOf(note("A.md", "Alpha", "body text")))
        val result = tools(vault).execute(ToolCall("read_note", mapOf("title" to "Alpha")))
        assertTrue(result.ok)
        assertEquals("A.md", result.openedNote)
    }

    @Test
    fun `read_note fails honestly for an unknown note`() {
        val result = tools(FakeVault()).execute(ToolCall("read_note", mapOf("path" to "ghost.md")))
        assertFalse(result.ok)
        assertTrue(result.text.contains("No note named"))
    }

    @Test
    fun `create_note writes a heading and the content`() {
        val vault = FakeVault()
        val result = tools(vault).execute(
            ToolCall("create_note", mapOf("title" to "Plan", "content" to "step one", "folder" to "Inbox"))
        )
        assertTrue(result.ok)
        assertEquals("Inbox/Plan.md", result.createdNote)
        assertTrue(vault.notes.first().content.contains("# Plan"))
        assertTrue(vault.notes.first().content.contains("step one"))
    }

    @Test
    fun `create_note needs a title`() {
        val result = tools(FakeVault()).execute(ToolCall("create_note", emptyMap()))
        assertFalse(result.ok)
    }

    @Test
    fun `append_note adds to the end of an existing note`() {
        val vault = FakeVault(listOf(note("A.md", "Alpha", "first")))
        val result = tools(vault).execute(
            ToolCall("append_note", mapOf("path" to "A.md", "content" to "second line"))
        )
        assertTrue(result.ok)
        val content = vault.notes.first().content
        assertTrue(content.indexOf("first") < content.indexOf("second line"))
    }

    @Test
    fun `append_note finds a note by its title, file name or link`() {
        for (name in listOf("Alpha", "alpha", "2026-a", "2026-a.md", "[[Alpha]]", "Work/2026-a")) {
            val vault = FakeVault(listOf(note("Work/2026-a.md", "Alpha", "first")))
            val result = tools(vault).execute(ToolCall("append_note", mapOf("title" to name, "content" to "second")))
            assertTrue(name, result.ok)
            assertTrue(name, vault.notes.first().content.contains("second"))
        }
    }

    @Test
    fun `append_note never writes to a note that only mentions the name`() {
        val vault = FakeVault(listOf(note("diary.md", "Diary", "bought milk, shopping took an hour")))
        val result = tools(vault).execute(
            ToolCall("append_note", mapOf("title" to "Shopping", "content" to "- eggs"))
        )
        assertFalse(result.ok)
        assertEquals(0, vault.saved)
        assertTrue(result.text.contains("Nothing was written"))
    }

    @Test
    fun `append_note asks for the path when two notes share a name`() {
        val vault = FakeVault(listOf(note("Work/Plan.md", "Plan", "a"), note("Home/Plan.md", "Plan", "b")))
        val result = tools(vault).execute(
            ToolCall("append_note", mapOf("title" to "Plan", "content" to "c"))
        )
        assertFalse(result.ok)
        assertEquals(0, vault.saved)
        assertTrue(result.text.contains("Work/Plan.md") && result.text.contains("Home/Plan.md"))
    }

    @Test
    fun `web_search refuses while the toggle is off`() {
        val result = tools(FakeVault(), web = false)
            .execute(ToolCall("web_search", mapOf("query" to "bitcoin")))
        assertFalse(result.ok)
        assertTrue(result.text.contains("Web is off"))
    }

    @Test
    fun `web_search returns titled hits`() {
        val hits = listOf(WebSearch.Hit("Title", "https://example.com", "Snippet"))
        val result = tools(FakeVault(), hits = hits)
            .execute(ToolCall("web_search", mapOf("query" to "bitcoin")))
        assertTrue(result.ok)
        assertTrue(result.text.contains("https://example.com"))
        assertTrue(result.text.contains("Cite these"))
    }

    @Test
    fun `web_search refuses a paragraph instead of search words`() {
        var asked = 0
        val tools = AgentTools(FakeVault(), webEnabled = { true }, webSearch = { asked++; emptyList() })
        val result = tools.execute(ToolCall("web_search", mapOf("query" to "my private words ".repeat(20))))
        assertFalse(result.ok)
        assertEquals(0, asked)
    }

    @Test
    fun `the web is off until the user turns it on`() {
        assertFalse(com.corejbh.coradian.data.SettingsStore.WEB_ENABLED_DEFAULT)
    }

    @Test
    fun `web_search sends the query as the model wrote it`() {
        var received: String? = null
        val tools = AgentTools(
            FakeVault(listOf(note("secret.md", "Secret", "my private words"))),
            webEnabled = { true },
            webSearch = { query -> received = query; emptyList() }
        )
        tools.execute(ToolCall("web_search", mapOf("query" to "public topic")))
        assertEquals("public topic", received)
    }

    @Test
    fun `the tool cap keeps results short`() {
        val notes = (1..20).map { note("n$it.md", "Note $it", "common word") }
        val result = tools(FakeVault(notes)).execute(ToolCall("search_notes", mapOf("query" to "common")))
        assertTrue(result.text.lines().size <= AgentTools.MAX_SEARCH_HITS + 2)
    }

    @Test
    fun `an unknown tool is rejected`() {
        val result = tools(FakeVault()).execute(ToolCall("rm_rf", emptyMap()))
        assertFalse(result.ok)
        assertTrue(result.text.contains("unknown tool"))
    }

    @Test
    fun `a long note is truncated before it reaches the model`() {
        val vault = FakeVault(listOf(note("big.md", "Big", "x".repeat(20_000))))
        val result = tools(vault).execute(ToolCall("read_note", mapOf("path" to "big.md")))
        assertTrue(result.text.endsWith(NotePassage.GAP))
        assertTrue(result.text.length < 3_000)
    }

    @Test
    fun `a long note is read where the question is answered`() {
        val body = "아침 회의에서 일정만 확인했다.\n\n".repeat(400) + "## 결정\n\n계약금은 320만원으로 확정했다."
        val tools = AgentTools(FakeVault(listOf(note("big.md", "Big", body))), webEnabled = { false }, question = "계약금 얼마야?")
        val result = tools.execute(ToolCall("read_note", mapOf("path" to "big.md")))
        assertTrue(result.text.contains("320만원"))
    }

    @Test
    fun `the same call is not made twice`() {
        val vault = FakeVault(listOf(note("a.md", "A", "우유")))
        val tools = tools(vault)
        val call = ToolCall("append_note", mapOf("path" to "a.md", "content" to "달걀"))
        assertTrue(tools.execute(call).ok)
        val again = tools.execute(call.copy(raw = "written differently"))
        assertFalse(again.ok)
        assertTrue(again.text.contains("already made this call"))
        assertEquals(1, vault.saved)
        assertTrue(tools.execute(ToolCall("append_note", mapOf("path" to "a.md", "content" to "빵"))).ok)
    }
}
